import { randomDigits, sameText, sha256 } from "./crypto";
import type { Env } from "./env";
import { HttpError, tooMany } from "./http";

export const DAY = 86_400_000;
const HOUR = 3600_000, CODE_LIFE = 10 * 60_000, TRIES = 5;

/** Counts one use of something within an hour, or another span, and refuses it past the limit. Names are hashed, so no email or address is kept. */
export async function limit(env: Env, name: string, most: number, now: number, span = HOUR): Promise<void> {
  const row = await env.DB.prepare(`INSERT INTO hits (name, n, until) VALUES (?1, 1, ?2)
    ON CONFLICT (name) DO UPDATE SET n = CASE WHEN until <= ?3 THEN 1 ELSE n + 1 END, until = CASE WHEN until <= ?3 THEN ?2 ELSE until END RETURNING n`)
    .bind(await sha256(name), now + span, now).first<{ n: number }>();
  if ((row?.n ?? 0) > most) throw tooMany();
}

type Purpose = "player" | "admin";

/** Makes a code for an email address. A new one replaces the one before. */
export async function newCode(env: Env, purpose: Purpose, email: string, now: number): Promise<string> {
  const code = randomDigits(6);
  await env.DB.prepare(`INSERT INTO codes (purpose, email, hash, tries, expires_at) VALUES (?1, ?2, ?3, 0, ?4)
    ON CONFLICT (purpose, email) DO UPDATE SET hash = excluded.hash, tries = 0, expires_at = excluded.expires_at`)
    .bind(purpose, email, await sha256(`${purpose}:${email}:${code}`), now + CODE_LIFE).run();
  return code;
}

/** Uses up the code for an email address, or fails: it works once, for 10 minutes, and stops after 5 wrong tries. */
export async function useCode(env: Env, purpose: Purpose, email: string, given: unknown, now: number): Promise<void> {
  const wrong = new HttpError(401, "wrong_code", "That code is not right, or it has run out. Ask for a new one.");
  const code = typeof given === "string" ? given.replace(/\D/g, "") : "";
  const kept = await env.DB.prepare("UPDATE codes SET tries = tries + 1 WHERE purpose = ?1 AND email = ?2 AND expires_at > ?3 AND tries < ?4 RETURNING hash")
    .bind(purpose, email, now, TRIES).first<{ hash: string }>();
  if (!kept || !sameText(kept.hash, await sha256(`${purpose}:${email}:${code}`))) throw wrong;
  // Only one of two requests with the same code gets past this.
  const used = await env.DB.prepare("DELETE FROM codes WHERE purpose = ?1 AND email = ?2 AND hash = ?3").bind(purpose, email, kept.hash).run();
  if (!used.meta.changes) throw wrong;
}
