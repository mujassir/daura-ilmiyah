// Only on a developer's computer and in the tests: index.ts sends nothing here in production.
// The questions are nonsense on purpose. Real ones never belong in this repository, which is public.

import { type Env, room } from "./env";
import { type Fields, invalid, json, notFound, readJson } from "./http";
import { SHARES } from "./draw";
import { type Config, configOf, currentRounds, lockLead, rulesOf, plannedEnd, type Asked } from "./rounds";
import { languagesIn, LANGUAGES, readSettings, type Texts, writeSettings } from "./settings";

/** Three made-up questions for each chapter. Every text names its question and answer, so that a mix-up shows; which answer is right is only in /dev/answers.
 * They are numbered from 1 to 33: nothing may show a question's chapter while a quiz runs, so its own text does not either. */
function placeholders() {
  return SHARES.flatMap((_, chapter) => [1, 2, 3].map((n) => {
    const number = chapter * 3 + n, all = (en: string, ur: string, roman: string): Texts => ({ en, ur, roman });
    return {
      id: `placeholder-${chapter + 1}-${n}`, chapter: chapter + 1, lesson: ["3.0", "14.0", "15.3", "22.3", "26.0", "31.0", "34.0", "39.0", "41.4", "43.3", "47.2"][chapter]!, correct: (chapter * 3 + n) % 4,
      text: all(`Placeholder question ${number}: which answer is right?`, `نمونہ سوال ${number}: کون سا جواب درست ہے؟`, `Namoona sawal ${number}: kaun sa jawab durust hai?`),
      options: [0, 1, 2, 3].map((index) => all(`Answer ${index + 1} of question ${number}`, `سوال ${number} کا جواب ${index + 1}`, `Sawal ${number} ka jawab ${index + 1}`)),
    };
  }));
}

const count = (value: unknown, otherwise: number) => (typeof value === "number" && value > 0 ? value : otherwise);

/** Before new test rounds are made, and when none should be planned. */
async function stopTestRound(env: Env): Promise<void> {
  const before = await env.DB.prepare("SELECT id FROM rounds WHERE pinned = 1 AND state IN ('open', 'locked')").all<{ id: string }>();
  for (const { id } of before.results) {
    await env.DB.prepare("UPDATE rounds SET state = 'skipped' WHERE id = ?1").bind(id).run();
    await room(env, id).cancel();
  }
}

export async function dev(request: Request, env: Env, path: string[]): Promise<Response> {
  const { DB } = env, now = Date.now();

  if (request.method === "GET" && path[1] === "mail") {
    const to = new URL(request.url).searchParams.get("to");
    const rows = await DB.prepare("SELECT at, recipient AS 'to', subject, body FROM local_mail WHERE ?1 IS NULL OR recipient = ?1 ORDER BY id DESC LIMIT 20").bind(to).all();
    return json(rows.results);
  }

  // The right answers of the test round, which phones only learn from its results.
  if (request.method === "GET" && path[1] === "answers") {
    const wanted = new URL(request.url).searchParams.get("round");
    const row = await DB.prepare("SELECT id, questions FROM rounds WHERE pinned = 1 AND state IN ('open', 'locked', 'finished') AND (?1 IS NULL OR id = ?1) ORDER BY created_at DESC LIMIT 1").bind(wanted).first<{ id: string; questions: string | null }>();
    if (!row) throw notFound();
    const questions: Asked[] = JSON.parse(row.questions ?? "[]");
    return json({ roundId: row.id, answers: questions.map(({ text, options, correct }, index) => ({ index, correct, question: text, answer: options.find((option) => option.id === correct)!.text })) });
  }

  if (request.method === "POST" && path[1] === "round") {
    const body: Fields = await readJson(request), settings = await readSettings(env);
    const languages = body.languages === undefined ? settings.languages : languagesIn(body.languages);
    if (!languages.length) throw invalid(`languages is a list of ${LANGUAGES.join(", ")}.`);
    const wait = count(body.in, 90);
    const config: Config = {
      ...configOf(settings), questions: count(body.questions, 5), answerSeconds: count(body.answer, settings.answerSeconds),
      languages, joinSeconds: count(body.join, settings.joinSeconds), maxPlayers: count(body.max, settings.maxPlayers),
    };
    const startsAt = now + wait * 1000;
    // A second one, this long after the start of the first. It must begin after the first has ended.
    const later = body.then === undefined ? null : startsAt + count(body.then, 600) * 1000;
    if (later !== null && later - config.joinSeconds * 1000 < plannedEnd(startsAt, config)) throw invalid(`The first round takes ${Math.ceil((plannedEnd(startsAt, config) - startsAt) / 1000)} seconds, and joining the second opens ${config.joinSeconds} seconds before its start. Make then longer.`);
    // The ones planned before stay, with who registered for them, and this one is planned beside them.
    if (body.keep === true) {
      if (later !== null) throw invalid("Use keep or then, not both.");
      const busy = (await currentRounds(env, now)).find((one) => {
        const rules = rulesOf(one, settings);
        return one.state !== "cancelled" && startsAt - config.joinSeconds * 1000 < plannedEnd(one.starts_at, rules) && plannedEnd(startsAt, config) > one.starts_at - rules.joinSeconds * 1000;
      });
      if (busy) throw invalid(`It would run into the round that starts ${Math.round((busy.starts_at - now) / 1000)} seconds from now. Joining opens ${config.joinSeconds} seconds before a start, and this one takes ${Math.ceil((plannedEnd(startsAt, config) - startsAt) / 1000)} seconds.`);
      config.title = "Added quiz";
    }
    if (body.seed !== false) {
      // A local server may have older words: they are replaced, unless somebody edited the question.
      await DB.batch(placeholders().map((one) => DB.prepare(`INSERT INTO questions (id, chapter, lesson, text, options, correct, languages, state, created_at, updated_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6, 'en,ur,roman', 'approved', ?7, ?7)
        ON CONFLICT (id) DO UPDATE SET text = excluded.text, options = excluded.options WHERE questions.updated_at = questions.created_at`)
        .bind(one.id, one.chapter, one.lesson, JSON.stringify(one.text), JSON.stringify(one.options), one.correct, now)));
    }
    await writeSettings(env, { ...settings, on: true }, now);
    if (body.keep !== true) await stopTestRound(env);
    const add = async (startsAt: number, rules: Config, createdAt: number) => {
      const id = crypto.randomUUID(), lead = lockLead(rules.joinSeconds);
      await DB.prepare("INSERT INTO rounds (id, starts_at, state, pinned, config, created_at) VALUES (?1, ?2, 'open', 1, ?3, ?4)").bind(id, startsAt, JSON.stringify(rules), createdAt).run();
      if (startsAt - lead <= now) await room(env, id).lockNow(id);
      else await room(env, id).schedule(id, startsAt - lead);
      return { id, startsAt };
    };
    if (later === null) return json({ ...(await add(startsAt, config, now)), config });
    // Older than the first, so that /dev/answers is still about the first.
    return json({ ...(await add(startsAt, config, now)), config, then: await add(later, { ...config, title: "Second quiz" }, now - 1) });
  }

  // The quiz is on, but none is planned. With `results: false` it is also as if none was ever held.
  if (request.method === "POST" && path[1] === "none") {
    const body = await readJson(request);
    await writeSettings(env, { ...(await readSettings(env)), on: true }, now);
    await stopTestRound(env);
    await DB.prepare("UPDATE rounds SET state = 'skipped' WHERE state IN ('open', 'cancelled') OR (?1 = 1 AND state = 'finished')").bind(body.results === false ? 1 : 0).run();
    return json({});
  }

  // Puts everyone registered with this email in the prize round of the next round, as an admin would.
  if (request.method === "POST" && path[1] === "enroll") {
    const body = await readJson(request);
    await DB.prepare("DELETE FROM kept_out WHERE player_id IN (SELECT id FROM players WHERE email = ?1)").bind(typeof body.email === "string" ? body.email.toLowerCase() : "").run();
    const done = await DB.prepare(`UPDATE registrations SET enrolled = 1, approve_at = NULL WHERE player_id IN (SELECT id FROM players WHERE email = ?1)
      AND round_id = (SELECT id FROM rounds WHERE state IN ('open', 'locked') AND starts_at > ?2 ORDER BY starts_at LIMIT 1)`).bind(typeof body.email === "string" ? body.email.toLowerCase() : "", now).run();
    return json({ enrolled: done.meta.changes });
  }
  throw notFound();
}
