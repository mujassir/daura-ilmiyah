// Which rounds there are, and when. An admin creates each quiz with its own date and settings.

import type { Env } from "./env";
import { room } from "./env";
import { moment } from "./schedule";
import type { Language, Plan, Settings, Texts } from "./settings";

export type RoundState = "open" | "locked" | "finished" | "cancelled" | "skipped";

/** The rules of one round, fixed when it is locked. */
export interface Config { title: string; questions: number; answerSeconds: number; joinSeconds: number; points: number; maxPlayers: number; languages: Language[]; /** Every player has the questions in an order of their own. Missing in rounds locked before there was such a thing. */ mixed?: boolean }

export interface Round { id: string; starts_at: number; state: RoundState; pinned: number; plan: Plan | null; config: Config | null; ends_at: number | null; players: number }

/** A question as one round asks it: its answers in the round's own order, under ids that say nothing, and only its languages. */
export interface Asked { id: string; chapter: number; lesson: string | null; text: Texts; options: { id: string; text: Texts }[]; correct: string }

const COLUMNS = "id, starts_at, state, pinned, plan, config, ends_at, players";
type Raw = Omit<Round, "config" | "plan"> & { config: string | null; plan: string | null };
const read = (row: Raw): Round => ({ ...row, plan: row.plan ? JSON.parse(row.plan) : null, config: row.config ? JSON.parse(row.config) : null });

/** How long after closing a question the server still takes an answer, for a slow network. */
export const GRACE = 500;
/** From closing a question to the next one, or to the end. Always the same, whenever anyone answered. The first question is sent ahead this long too. */
export const PAUSE = 2000;
export const nextAt = (closesAt: number) => closesAt + PAUSE;
/** Settings cannot change from here on. Joining may open earlier than that, and then they lock with it. */
export const lockLead = (joinSeconds: number) => Math.max(5 * 60, joinSeconds) * 1000;

export const configOf = (settings: Omit<Plan, "date">): Config => ({
  title: settings.title, questions: settings.picked?.length ?? settings.maxQuestions, answerSeconds: settings.answerSeconds,
  joinSeconds: settings.joinSeconds, points: settings.points, maxPlayers: settings.maxPlayers, languages: settings.languages,
});

/** The rules a round has now: fixed once it is locked, and from its plan until then. */
export const rulesOf = (round: Round, settings: Settings): Config => round.config ?? configOf(round.plan ?? settings);

/** About when a round ends, if everything runs on time. */
export const plannedEnd = (startsAt: number, config: Config) => startsAt + config.questions * (config.answerSeconds * 1000 + PAUSE);

export async function findRound(env: Env, id: string): Promise<Round | null> {
  const row = await env.DB.prepare(`SELECT ${COLUMNS} FROM rounds WHERE id = ?1`).bind(id).first<Raw>();
  return row && read(row);
}

/** Rounds that are running or still to come, the first one first. A cancelled one stays until it would have started. */
export async function currentRounds(env: Env, now: number): Promise<Round[]> {
  const rows = await env.DB.prepare(`SELECT ${COLUMNS} FROM rounds WHERE state IN ('open', 'locked') OR (state = 'cancelled' AND ends_at > ?1) ORDER BY starts_at`).bind(now).all<Raw>();
  return rows.results.map(read);
}

/** Rounds that ended and still have the people who registered for them, the latest first. Registrations are deleted after 30 days. */
export async function pastRounds(env: Env): Promise<Round[]> {
  const rows = await env.DB.prepare(`SELECT ${COLUMNS} FROM rounds WHERE state IN ('finished', 'cancelled', 'skipped') AND EXISTS (SELECT 1 FROM registrations WHERE round_id = rounds.id) ORDER BY starts_at DESC`).all<Raw>();
  return rows.results.map(read);
}

/** Whether a round can no longer be changed: it is about to start, or running. */
export const isLocked = (round: Round, settings: Settings, now: number) =>
  round.state === "locked" || (settings.on && round.state === "open" && !round.pinned && round.starts_at - lockLead(rulesOf(round, settings).joinSeconds) <= now);

/** Another round that is still going on, or already locked, while this one would be. Two cannot be live at once. */
export function clash(rounds: Round[], id: string | null, startsAt: number, plan: Plan, settings: Settings): Round | null {
  const from = startsAt - lockLead(plan.joinSeconds), to = plannedEnd(startsAt, configOf(plan));
  return rounds.find((one) => {
    if (one.id === id || one.pinned) return false;
    const rules = rulesOf(one, settings);
    // Phones show a cancelled one until it would have started.
    return from < (one.state === "cancelled" ? one.starts_at : plannedEnd(one.starts_at, rules)) && to > one.starts_at - lockLead(rules.joinSeconds);
  }) ?? null;
}

/** The current rounds, after closing those that were never held: their time went by while the quiz was off, or they could not be run at all. */
export async function planned(env: Env, settings: Settings, now: number): Promise<Round[]> {
  const rounds = await currentRounds(env, now), missed = rounds.filter((one) => one.state === "open" && one.starts_at < now - (settings.on ? 3600_000 : 0));
  if (!missed.length) return rounds;
  await env.DB.batch(missed.map((one) => env.DB.prepare("UPDATE rounds SET state = 'skipped' WHERE id = ?1 AND state = 'open'").bind(one.id)));
  return rounds.filter((one) => !missed.includes(one));
}

/** Creates a quiz, or changes one that is planned: it keeps its id and the people who registered. Null if that is too late. */
export async function savePlan(env: Env, id: string | null, plan: Plan, startsAt: number, now: number): Promise<string | null> {
  const key = id ?? crypto.randomUUID(), words = JSON.stringify(plan);
  const done = id
    ? await env.DB.prepare("UPDATE rounds SET starts_at = ?2, plan = ?3 WHERE id = ?1 AND state = 'open'").bind(key, startsAt, words).run()
    // Two requests can come here at once: only the first creates it.
    : await env.DB.prepare("INSERT INTO rounds (id, starts_at, state, plan, created_at) SELECT ?1, ?2, 'open', ?3, ?4 WHERE NOT EXISTS (SELECT 1 FROM rounds WHERE pinned = 0 AND state = 'open' AND starts_at = ?2)").bind(key, startsAt, words, now).run();
  if (!done.meta.changes) return null;
  await room(env, key).schedule(key, startsAt - lockLead(plan.joinSeconds));
  return key;
}

/** What a new quiz starts from: the one created last, without its date and the questions chosen for it. */
export async function lastPlan(env: Env, settings: Settings): Promise<Omit<Plan, "date">> {
  const row = await env.DB.prepare("SELECT plan FROM rounds WHERE plan IS NOT NULL ORDER BY created_at DESC LIMIT 1").first<{ plan: string }>();
  const { title, time, zone, maxQuestions, answerSeconds, joinSeconds, points, maxPlayers, languages } = row ? (JSON.parse(row.plan) as Plan) : settings;
  return { title, time, zone, maxQuestions, answerSeconds, joinSeconds, points, maxPlayers, languages };
}

/** The moment a plan is for. */
export const startOf = ({ date, time, zone }: Plan) => moment(date, time, zone);

/** Questions a round can use: approved, and complete in every language it allows. */
export const usable = (languages: readonly Language[]) => ["state = 'approved'", ...languages.map((key) => `instr(languages, '${key}') > 0`)].join(" AND ");

/** Only the questions chosen for the round, given as ?1, or all if that is null. */
export const CHOSEN = "(?1 IS NULL OR id IN (SELECT value FROM json_each(?1)))";
export const chosen = (picked: string[] | undefined) => (picked ? JSON.stringify(picked) : null);

/** How many of those there are. A round asks as many as the setting says, or all of these if there are fewer. */
export async function usableCount(env: Env, languages: readonly Language[], picked?: string[]): Promise<number> {
  return (await env.DB.prepare(`SELECT COUNT(*) AS n FROM questions WHERE ${usable(languages)} AND ${CHOSEN}`).bind(chosen(picked)).first<{ n: number }>())!.n;
}
