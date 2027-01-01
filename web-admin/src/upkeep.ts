// What runs on a timer.

import { runApprovals } from "./approvals";
import { type Env, room } from "./env";
import { DAY } from "./limits";
import { erase } from "./player";
import { lockLead, planned, rulesOf } from "./rounds";
import { readSettings } from "./settings";

/** Answers are kept this long, for the players' reviews and for admins. */
export const ANSWER_DAYS = 30;
/** About 6 months without registering or playing. */
export const IDLE_DAYS = 183;

export async function upkeep(env: Env, now: number): Promise<void> {
  const settings = await readSettings(env);
  for (const round of await planned(env, settings, now)) {
    // Its own alarm should have woken it; this is in case the alarm was lost.
    if (round.state === "cancelled") continue;
    const { joinSeconds } = rulesOf(round, settings);
    if (round.starts_at - lockLead(joinSeconds) <= now) await room(env, round.id).nudge(round.id, now);
    if (round.starts_at - joinSeconds * 1000 <= now) await runApprovals(env, now, round.id);
  }
  // The same for the timer of the auto-approve list.
  await runApprovals(env, now);
  await sweep(env, now);
}

export async function sweep(env: Env, now: number): Promise<void> {
  const { DB } = env, old = now - ANSWER_DAYS * DAY;
  await DB.batch([
    DB.prepare("DELETE FROM codes WHERE expires_at <= ?1").bind(now),
    DB.prepare("DELETE FROM hits WHERE until <= ?1").bind(now),
    DB.prepare("DELETE FROM admin_sessions WHERE expires_at <= ?1").bind(now),
    // People who just played leave nothing behind; registered players keep their points, without the answers.
    DB.prepare("DELETE FROM results WHERE player_id IS NULL AND place IS NULL AND round_id IN (SELECT id FROM rounds WHERE starts_at < ?1)").bind(old),
    DB.prepare("UPDATE results SET answers = NULL, key_hash = NULL WHERE answers IS NOT NULL AND round_id IN (SELECT id FROM rounds WHERE starts_at < ?1)").bind(old),
    // With the results of someone who just played goes their certificate: the phone has kept its own. One for an email nobody confirmed goes later.
    DB.prepare("DELETE FROM certificates WHERE entry_id IS NOT NULL AND round_id IN (SELECT id FROM rounds WHERE starts_at < ?1)").bind(old),
    DB.prepare("DELETE FROM certificates WHERE player_id IS NULL AND entry_id IS NULL AND created_at < ?1").bind(now - IDLE_DAYS * DAY),
    DB.prepare("DELETE FROM reports WHERE at < ?1").bind(old),
    DB.prepare("DELETE FROM kept_out WHERE round_id IN (SELECT id FROM rounds WHERE starts_at < ?1)").bind(old),
    DB.prepare("DELETE FROM named WHERE round_id IN (SELECT id FROM rounds WHERE starts_at < ?1)").bind(old),
    DB.prepare("DELETE FROM registrations WHERE round_id IN (SELECT id FROM rounds WHERE starts_at < ?1)").bind(old),
  ]);
  const idle = await DB.prepare("SELECT id FROM players WHERE active_at < ?1 LIMIT 50").bind(now - IDLE_DAYS * DAY).all<{ id: string }>();
  for (const { id } of idle.results) await erase(env, id, now);
}
