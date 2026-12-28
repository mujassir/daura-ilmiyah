// The auto-approve list: whoever is on it and enrolls is approved for the prize round a minute later. In the code, the database and
// the API that reads: whoever registers (`registered`) is `enrolled` a minute later.

import { DurableObject } from "cloudflare:workers";
import { canSend, sendEnrolled, sendRegistered } from "./email";
import { approvals, type Env, isLocal } from "./env";
import { DAY, limit } from "./limits";
import { findRound, type Round, rulesOf } from "./rounds";
import { readSettings, type Settings } from "./settings";

/** From registering to being approved. Shorter only in tests. */
export const approveWait = (env: Env) => (isLocal(env) && Number(env.APPROVE_WAIT_MS)) || 60_000;

/** Stands in the history where an admin's id would, for what nobody did by hand. */
export const AUTOMATIC = "automatic";

/** ?1 is now; ?2 is a JSON list of emails to look at, or null for everyone; ?3 is a round where nobody waits any longer, or null. */
const DUE = `(approve_at <= ?1 OR (approve_at IS NOT NULL AND round_id = ?3)) AND enrolled = 0
  AND NOT EXISTS (SELECT 1 FROM kept_out WHERE kept_out.round_id = registrations.round_id AND kept_out.player_id = registrations.player_id)
  AND EXISTS (SELECT 1 FROM rounds WHERE rounds.id = round_id AND rounds.state IN ('open', 'locked') AND rounds.starts_at > ?1)
  AND EXISTS (SELECT 1 FROM players JOIN auto_approve ON auto_approve.email = players.email
    WHERE players.id = player_id AND (?2 IS NULL OR players.email IN (SELECT value FROM json_each(?2))))`;

/**
 * Enrolls everyone whose time has come: still registered, still on the list, not enrolled nor kept out by an admin, and the
 * quiz not cancelled or started. What is due but no longer right is let go. With `round`, whose joining has opened, nobody
 * waits out the minute there. `first` runs before it, all together or not at all. Says how many were
 * enrolled, and the rounds in which somebody was enrolled or let go; telling them is up to the caller, with `tellRounds`.
 */
export async function approveDue(env: Env, now: number, { by = AUTOMATIC, emails, round = null, first = [] }: { by?: string; emails?: string[]; round?: string | null; first?: D1PreparedStatement[] } = {}) {
  const { DB } = env, only = emails ? JSON.stringify(emails) : null;
  const done = await DB.batch<{ round_id: string; player_id: string }>([
    ...first,
    DB.prepare(`INSERT INTO changes (at, admin_id, text, player_id) SELECT ?1, ?4, 'Approved a player for the prize round, from the auto-approve list', player_id FROM registrations WHERE ${DUE}`).bind(now, only, round, by),
    DB.prepare(`UPDATE registrations SET enrolled = 1, approve_at = NULL WHERE ${DUE} RETURNING round_id, player_id`).bind(now, only, round),
    DB.prepare("UPDATE registrations SET approve_at = NULL WHERE approve_at IS NOT NULL AND (approve_at <= ?1 OR round_id = ?3) AND (?2 IS NULL OR player_id IN (SELECT id FROM players WHERE email IN (SELECT value FROM json_each(?2)))) RETURNING round_id, player_id").bind(now, only, round),
  ]);
  const enrolled = done[first.length + 1]!.results, letGo = done[first.length + 2]!.results;
  return { players: new Set(enrolled.map((row) => row.player_id)).size, rounds: [...new Set([...enrolled, ...letGo].map((row) => row.round_id))] };
}

export async function tellRounds(env: Env, ids: string[]): Promise<void> {
  for (const id of ids) {
    const round = await findRound(env, id);
    if (round) await tellPlayers(env, round);
  }
}

/**
 * Sends what each player is still owed. In `registrations.told`:
 * 0: the "approved" email was not sent. The "enrolled" one was, when they registered.
 * 1: the "approved" email was sent, so never again for this registration, even if they are taken out and enrolled again.
 * 2: neither was sent, because the approval was planned when they registered. They get "approved" when it happens, or "enrolled" if it does not.
 */
export async function tellPlayers(env: Env, round: Round): Promise<void> {
  if (!canSend(env) || (round.state !== "open" && round.state !== "locked") || round.starts_at <= Date.now()) return;
  const settings = await readSettings(env), { DB } = env;
  const rows = await DB.prepare(`SELECT players.id, players.email, players.name, enrolled FROM registrations JOIN players ON players.id = registrations.player_id
    WHERE round_id = ?1 AND ((enrolled = 1 AND told <> 1) OR (enrolled = 0 AND told = 2 AND approve_at IS NULL))`).bind(round.id).all<{ id: string; email: string; name: string; enrolled: number }>();
  for (const { id, email, name, enrolled } of rows.results) {
    // Whoever changes `told` sends the email, so two at the same time send one.
    const mine = await DB.prepare(enrolled
      ? "UPDATE registrations SET told = 1 WHERE round_id = ?1 AND player_id = ?2 AND enrolled = 1 AND told <> 1"
      : "UPDATE registrations SET told = 0 WHERE round_id = ?1 AND player_id = ?2 AND enrolled = 0 AND told = 2 AND approve_at IS NULL").bind(round.id, id).run();
    if (mine.meta.changes) await (enrolled ? mailEnrolled : mailRegistered)(env, round, settings, { email, name });
  }
}

/** The same email at most once a day for each quiz, its time and each person, however often someone cancels and registers again. */
const oncePerDay = (env: Env, kind: string, round: Round, email: string) => firstTime(env, `${kind}-mail:${round.id}:${round.starts_at}:${email}`, DAY);
const about = (round: Round, settings: Settings) => [rulesOf(round, settings).title, round.starts_at, round.plan?.zone ?? settings.zone] as const;
type Reader = { email: string; name: string };

// Where sending fails, it is logged there.
export async function mailRegistered(env: Env, round: Round, settings: Settings, { email, name }: Reader): Promise<void> {
  if (canSend(env) && (await oncePerDay(env, "registered", round, email))) await sendRegistered(env, email, name, ...about(round, settings)).catch(() => {});
}
async function mailEnrolled(env: Env, round: Round, settings: Settings, { email, name }: Reader): Promise<void> {
  if (await oncePerDay(env, "enrolled", round, email)) await sendEnrolled(env, email, name, ...about(round, settings)).catch(() => {});
}

/** Whether this is the first time within a span. */
export const firstTime = (env: Env, name: string, span: number) => limit(env, name, 1, Date.now(), span).then(() => true, () => false);

/** Approves what is due now, and everyone waiting for `round` if its joining has opened. Sets the timer for the next one, and tells who was approved. */
export async function runApprovals(env: Env, now: number, round?: string): Promise<void> {
  const { rounds } = await approveDue(env, now, { round });
  // Also whoever is still owed their only email, because the service stopped between a decision and telling them.
  const owed = await env.DB.prepare("SELECT DISTINCT round_id FROM registrations JOIN rounds ON rounds.id = round_id WHERE told = 2 AND (enrolled = 1 OR approve_at IS NULL) AND rounds.state IN ('open', 'locked') AND rounds.starts_at > ?1").bind(now).all<{ round_id: string }>();
  const next = await env.DB.prepare("SELECT MIN(approve_at) AS at FROM registrations WHERE approve_at IS NOT NULL").first<{ at: number | null }>();
  if (next?.at) await approvals(env).plan(next.at);
  await tellRounds(env, [...new Set([...rounds, ...owed.results.map((row) => row.round_id)])]);
}

/** The timer: one object, with its alarm at the earliest time somebody is to be approved. Who that is, only the database knows. */
export class Approvals extends DurableObject<Env> {
  async plan(at: number): Promise<void> {
    const set = await this.ctx.storage.getAlarm();
    if (set === null || at < set) await this.ctx.storage.setAlarm(at);
  }

  override async alarm(): Promise<void> {
    await runApprovals(this.env, Date.now());
  }
}
