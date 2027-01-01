// The Certificates tab of a quiz in the admin page.

import { arabicName, attendance, hasDesign, removeDesign, saveDesign } from "./attendance";
import { nothing, show } from "./certificate-page";
import { ensure, LONGEST_NAME, peopleOf, type Person, personIn, type Rules, rulesFor, said } from "./certificates";
import { randomKey } from "./crypto";
import { canSend, sendCertificate } from "./email";
import type { Env } from "./env";
import { conflict, emailAddress, type Fields, HttpError, invalid, json, notFound, readJson, text, whole } from "./http";
import { playerName } from "./names";
import { findRound, type Round } from "./rounds";
import { readSettings } from "./settings";

/** Emails sent for one press of the button. The page asks again until none are left. */
const AT_ONCE = 25;
interface Admin { id: string }

const log = (env: Env, me: Admin, now: number, what: string, playerId: string | null = null) =>
  env.DB.prepare("INSERT INTO changes (at, admin_id, text, player_id) VALUES (?1, ?2, ?3, ?4)").bind(now, me.id, what, playerId);

/** What the last email to this person should have been about. */
const about = (one: Person) => `${one.certificate!.kind}:${one.certificate!.result ?? ""}`;
const toMail = (one: Person) => one.email !== null && one.certificate?.state === "ready" && one.mailed !== about(one);

async function list(env: Env, round: Round, rules: Rules): Promise<Response> {
  const [people, design] = await Promise.all([peopleOf(env, round.id, rules), hasDesign(env, round.id)]);
  return json({
    rules, design, finished: round.state === "finished", toMail: people.filter(toMail).length,
    people: people.map((one) => ({
      key: one.key, name: one.name, arabicName: one.arabicName, email: one.email, completed: one.completed, place: one.played?.place ?? null, percent: one.percent, passed: one.percent === null ? null : one.percent >= rules.passMark && one.played!.right > 0,
      certificate: one.certificate, mailed: !!one.certificate && one.mailed === about(one), added: one.key.startsWith("c:"),
    })),
  });
}

export async function certificates(request: Request, env: Env, me: Admin, now: number, path: string[]): Promise<Response> {
  const [id, what, person] = path, round = id ? await findRound(env, id) : null, { method } = request;
  if (!round) throw notFound();
  const rules = await rulesFor(env, round.id);
  if (method === "GET" && path.length === 1) return list(env, round, rules);
  if (method === "GET" && path.length === 3 && what === "page") return preview(env, round, rules, decodeURIComponent(person!));
  if (method === "PUT" && path.length === 1) return saveRules(env, me, now, round, rules, await readJson(request));
  if (method !== "POST" || path.length !== 2) throw notFound();
  if (what === "mail") return mail(env, me, now, round, rules);
  if (what === "design") {
    const { pdf } = await readJson(request, 1536 * 1024);
    await (pdf === null ? removeDesign(env, round.id) : saveDesign(env, round.id, pdf, now));
    await log(env, me, now, pdf === null ? "Removed the attendance certificate of a quiz" : "Added the attendance certificate of a quiz").run();
    return list(env, round, rules);
  }
  const body = await readJson(request, 256 * 1024);
  if (what === "attendance") return attendance(env, round.id, rules, await chosen(env, round, rules, body));
  if (what === "add") await add(env, me, now, round, body);
  else if (what === "remove") await remove(env, me, now, round, body);
  else if (what === "complete") {
    if (typeof body.completed !== "boolean") throw invalid("Choose whether the course is completed.");
    await decide(env, me, now, round, await chosen(env, round, rules, body), "completed = ?2", body.completed ? 1 : 0, body.completed ? "Marked the course as completed for" : "Took back the course completion of");
  } else if (what === "approve") {
    const waiting = (await chosen(env, round, rules, body)).filter((one) => one.certificate?.state === "waiting");
    if (!waiting.length) throw conflict("nothing", "There is nothing to approve here any more.");
    await decide(env, me, now, round, waiting, "fixed = 1, approved_at = ?2", now, "Approved the certificate of");
  } else if (what === "withdraw") {
    if (typeof body.withdrawn !== "boolean") throw invalid("Choose whether the certificate is taken back.");
    await decide(env, me, now, round, await chosen(env, round, rules, body), "withdrawn = ?2", body.withdrawn ? 1 : 0, body.withdrawn ? "Took back the certificate of" : "Gave back the certificate of");
  } else if (what === "name") {
    // Both are checked before one is saved.
    const name = body.name === undefined ? null : playerName(body.name, LONGEST_NAME), arabic = body.arabicName === undefined ? null : arabicName(body.arabicName);
    if (name === null && arabic === null) throw invalid("Enter a name.");
    const person = (await chosen(env, round, rules, body)).slice(0, 1);
    if (name !== null) await decide(env, me, now, round, person, "fixed = 1, name = ?2", name, "Changed the name on the certificate of");
    if (arabic !== null) await decide(env, me, now, round, person, "arabic_name = NULLIF(?2, '')", arabic, "Changed the Arabic name on the certificate of");
  } else throw notFound();
  return list(env, round, rules);
}

/** The people a request is about, by their keys in the list. */
async function chosen(env: Env, round: Round, rules: Rules, { keys }: Fields): Promise<Person[]> {
  if (!Array.isArray(keys) || !keys.length || keys.length > 5000 || !keys.every((key) => typeof key === "string")) throw invalid("Choose at least one person.");
  const wanted = new Set(keys as string[]), found = keys.length === 1 ? [await personIn(env, round.id, keys[0] as string, rules)] : (await peopleOf(env, round.id, rules)).filter((one) => wanted.has(one.key));
  const people = found.filter((one) => one !== null);
  if (!people.length) throw notFound();
  return people;
}

async function decide(env: Env, me: Admin, now: number, round: Round, people: Person[], change: string, value: string | number, words: string): Promise<void> {
  const { DB } = env, one = people.length === 1 ? people[0]! : null;
  const fresh = people.filter((person) => !person.id);
  const make = fresh.map((person) => DB.prepare("INSERT INTO certificates (id, round_id, player_id, entry_id, created_at) VALUES (?1, ?2, ?3, ?4, ?5) ON CONFLICT DO NOTHING").bind(randomKey("c"), round.id, person.playerId, person.entryId, now));
  for (let from = 0; from < make.length; from += 50) await DB.batch(make.slice(from, from + 50));
  const list = JSON.stringify(people.map((person) => person.playerId ?? person.entryId ?? person.id));
  await DB.batch([
    // Ids of players, entries and certificates are all random, so none stands for two people.
    DB.prepare(`UPDATE certificates SET ${change} WHERE round_id = ?1 AND COALESCE(player_id, entry_id, id) IN (SELECT value FROM json_each(?3))`).bind(round.id, value, list),
    // Never a name: it would stay in the history after the player is deleted.
    log(env, me, now, `${words} ${one ? "a player" : `${people.length} people`}`, one?.playerId ?? null),
  ]);
}

/** Someone who completed the course and is not in the list: they did not enroll, or enrolled with a name only and did not play. */
async function add(env: Env, me: Admin, now: number, round: Round, body: Fields): Promise<void> {
  const name = playerName(body.name, LONGEST_NAME), email = typeof body.email === "string" && body.email.trim() ? emailAddress(body.email) : null, { DB } = env;
  const player = email === null ? null : await DB.prepare("SELECT id FROM players WHERE email = ?1").bind(email).first<{ id: string }>();
  if (player || email) {
    const there = await DB.prepare("SELECT 1 FROM certificates WHERE round_id = ?1 AND (player_id = ?2 OR email = ?3) UNION SELECT 1 FROM registrations WHERE round_id = ?1 AND player_id = ?2 UNION SELECT 1 FROM results WHERE round_id = ?1 AND player_id = ?2")
      .bind(round.id, player?.id ?? null, email).first();
    if (there) throw conflict("there", "Somebody with this email is in the list already.");
  }
  await DB.batch([
    DB.prepare("INSERT INTO certificates (id, round_id, player_id, email, name, fixed, completed, created_at) VALUES (?1, ?2, ?3, ?4, ?5, 1, 1, ?6)").bind(randomKey("c"), round.id, player?.id ?? null, player ? null : email, name, now),
    log(env, me, now, "Added a person who completed the course", player?.id ?? null),
  ]);
}

/** Only for someone an admin added by hand. */
async function remove(env: Env, me: Admin, now: number, round: Round, { keys }: Fields): Promise<void> {
  const key = Array.isArray(keys) && typeof keys[0] === "string" ? keys[0] : "";
  if (!key.startsWith("c:")) throw invalid("Only people added by hand can be removed.");
  const done = await env.DB.prepare("DELETE FROM certificates WHERE id = ?1 AND round_id = ?2 AND player_id IS NULL AND entry_id IS NULL").bind(key.slice(2), round.id).run();
  if (!done.meta.changes) throw notFound();
  await log(env, me, now, "Removed a person who completed the course").run();
}

async function saveRules(env: Env, me: Admin, now: number, round: Round, before: Rules, body: Fields): Promise<Response> {
  if (typeof body.given !== "boolean") throw invalid("Choose whether this quiz gives certificates.");
  const rules: Rules = { given: body.given, course: text(body.course, "The course", 40), instructor: text(body.instructor, "The instructor", 40), passMark: whole(body.passMark, "The pass mark", 1, 100) };
  if (JSON.stringify(rules) !== JSON.stringify(before)) {
    await env.DB.batch([
      env.DB.prepare(`INSERT INTO certificate_rules (round_id, given, course, instructor, pass_mark) VALUES (?1, ?2, ?3, ?4, ?5)
        ON CONFLICT (round_id) DO UPDATE SET given = excluded.given, course = excluded.course, instructor = excluded.instructor, pass_mark = excluded.pass_mark`).bind(round.id, rules.given ? 1 : 0, rules.course, rules.instructor, rules.passMark),
      log(env, me, now, before.given === rules.given ? "Changed the certificates of a quiz" : rules.given ? "Turned certificates on for a quiz" : "Turned certificates off for a quiz"),
    ]);
  }
  return list(env, round, rules);
}

/** As it is now, also while it waits to be approved. */
async function preview(env: Env, round: Round, rules: Rules, key: string): Promise<Response> {
  const person = await personIn(env, round.id, key, rules), one = person && said(round, await readSettings(env), rules, person);
  return one ? show(one) : nothing();
}

/** Emails everyone whose certificate is ready and who was not yet told of this one. */
async function mail(env: Env, me: Admin, now: number, round: Round, rules: Rules): Promise<Response> {
  if (!canSend(env)) throw new HttpError(503, "not_configured", "Sending emails is not set up yet.");
  const all = (await peopleOf(env, round.id, rules)).filter(toMail);
  let sent = 0, failed = 0;
  for (const one of all.slice(0, AT_ONCE)) {
    const id = await ensure(env, round.id, one, now);
    // Whoever changes `mailed` sends it, so two admins at the same time send one.
    const mine = await env.DB.prepare("UPDATE certificates SET mailed = ?2 WHERE id = ?1 AND mailed IS NOT ?2").bind(id, about(one)).run();
    if (!mine.meta.changes) continue;
    try {
      await sendCertificate(env, one.email!, one.name, rules.course, `${env.PUBLIC_URL}/certificate/${id}`);
      sent++;
    } catch {
      failed++;
      await env.DB.prepare("UPDATE certificates SET mailed = ?2 WHERE id = ?1").bind(id, one.mailed).run();
    }
  }
  if (sent) await log(env, me, now, `Emailed ${sent} certificate${sent === 1 ? "" : "s"}`).run();
  return json({ sent, failed, left: Math.max(0, all.length - AT_ONCE) });
}
