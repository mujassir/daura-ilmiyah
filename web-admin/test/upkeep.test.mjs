import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { readFileSync } from "node:fs";
import { start, wait } from "./harness.mjs";

let app;
before(async () => { app = await start(); });
after(() => app.stop());

test("answers go after 30 days, idle players after 6 months, and people who just played leave nothing", async () => {
  const { db } = app, old = Date.now() - 31 * 86_400_000, run = (sql, ...values) => db.prepare(sql).bind(...values).run();
  await run("INSERT INTO rounds (id, starts_at, state, players, created_at) VALUES ('old', ?, 'finished', 2, 0)", old);
  await run("INSERT INTO players VALUES ('p1', 'kept@example.com', 'Kept', 0, ?), ('p2', 'idle@example.com', 'Idle', 0, ?)", old, Date.now() - 200 * 86_400_000);
  for (const [entry, player, place] of [["e1", "p1", 1], ["e2", null, null], ["e3", "p2", 2]]) {
    await run("INSERT INTO results VALUES ('old', ?, ?, 'k', 'Name', 'ios', 1, 1, 10, 1, 0, 500, ?, '[]', 0)", entry, player, place);
  }
  const worker = await app.mf.getWorker();
  await worker.scheduled({ cron: "*/5 * * * *", scheduledTime: new Date() });
  await wait(100);
  const rows = (await db.prepare("SELECT entry_id, name, player_id, answers, key_hash FROM results ORDER BY entry_id").all()).results;
  assert.deepEqual(rows, [{ entry_id: "e1", name: "Name", player_id: "p1", answers: null, key_hash: null }, { entry_id: "e3", name: "Deleted player", player_id: null, answers: null, key_hash: null }]);
  assert.deepEqual((await db.prepare("SELECT id FROM players").all()).results, [{ id: "p1" }]);
});

test("two quizzes are locked in turn, each with its own settings, even if an alarm was lost", async () => {
  const { db } = app, worker = await app.mf.getWorker(), now = Date.now();
  await app.date("2099-01-02");
  await app.round({ in: 3600 }); // fills in the made-up questions
  await db.prepare("UPDATE rounds SET state = 'skipped' WHERE pinned = 1").run();
  for (const [id, title, seconds, maxQuestions] of [["one", "First", 200, 5], ["two", "Second", 1200, 7]]) {
    await db.prepare("INSERT INTO rounds (id, starts_at, state, plan, created_at) SELECT ?, ?, 'open', json_set(plan, '$.title', ?, '$.maxQuestions', ?), 1 FROM rounds WHERE plan IS NOT NULL LIMIT 1").bind(id, now + seconds * 1000, title, maxQuestions).run();
  }
  const locked = async () => (await db.prepare("SELECT id, config FROM rounds WHERE state = 'locked' ORDER BY starts_at").all()).results.map((row) => [row.id, JSON.parse(row.config).title, JSON.parse(row.config).questions]);
  const run = async () => { await worker.scheduled({ cron: "*/5 * * * *", scheduledTime: new Date() }); await wait(300); };
  await run();
  assert.deepEqual(await locked(), [["one", "First", 5]]);
  await db.prepare("UPDATE rounds SET starts_at = ? WHERE id = 'two'").bind(Date.now() + 250_000).run();
  await run();
  assert.deepEqual(await locked(), [["one", "First", 5], ["two", "Second", 7]]);
});

test("a quiz with chosen questions asks those and no others, without one that is no longer approved", async () => {
  const { db } = app, worker = await app.mf.getWorker();
  await db.prepare("UPDATE rounds SET state = 'skipped' WHERE state IN ('open', 'locked')").run();
  const ids = (await db.prepare("SELECT id FROM questions WHERE state = 'approved' ORDER BY chapter DESC, id LIMIT 7").all()).results.map((one) => one.id);
  const lock = async (key, picked) => {
    await db.prepare("INSERT INTO rounds (id, starts_at, state, plan, created_at) SELECT ?, ?, 'open', json_set(plan, '$.maxQuestions', 5, '$.picked', json(?)), 1 FROM rounds WHERE id = 'one'").bind(key, Date.now() + 200_000, JSON.stringify(picked)).run();
    const shown = (await app.call("GET", "/v1/next")).body.round.questions;
    await worker.scheduled({ cron: "*/5 * * * *", scheduledTime: new Date() });
    await wait(300);
    const row = await db.prepare("SELECT state, config, questions FROM rounds WHERE id = ?").bind(key).first();
    await db.prepare("UPDATE rounds SET state = 'skipped' WHERE id = ?").bind(key).run();
    return { shown, state: row.state, total: JSON.parse(row.config ?? "{}").questions, ids: JSON.parse(row.questions ?? "[]").map((one) => one.id).sort() };
  };
  assert.deepEqual(await lock("chosen", ids), { shown: 7, state: "locked", total: 7, ids: [...ids].sort() });
  await db.prepare("UPDATE questions SET state = 'waiting' WHERE id = ?").bind(ids[0]).run();
  assert.deepEqual(await lock("fewer", ids), { shown: 6, state: "locked", total: 6, ids: ids.slice(1).sort() });
  assert.equal((await lock("none", [ids[0]])).state, "cancelled");
});

test("a quiz planned before each had its own settings keeps those it was planned with", async () => {
  const old = await start({ migrate: false }), { db } = old;
  const apply = async (name) => { for (const part of readFileSync(new URL(`../migrations/${name}`, import.meta.url), "utf8").replace(/--.*$/gm, "").split(";").map((one) => one.trim()).filter(Boolean)) await db.prepare(part).run(); };
  await apply("0001_init.sql"); await apply("0002_roles.sql");
  await db.prepare("INSERT INTO settings VALUES (1, ?, 0)").bind(JSON.stringify({ on: true, title: "Before", date: "2099-01-02", time: "21:00", zone: "UTC", maxQuestions: 9, answerSeconds: 11, joinSeconds: 60, points: 4, maxPlayers: 50, languages: ["ur"], rules: { en: "Rules" } })).run();
  await db.prepare("INSERT INTO rounds (id, starts_at, state, created_at) VALUES ('before', ?, 'open', 0)").bind(Date.parse("2099-01-02T21:00:00Z")).run();
  await apply("0003_quizzes.sql");
  const { body } = await old.call("GET", "/v1/next");
  assert.deepEqual([body.title, body.round.id, body.round.answerSeconds, body.round.points, body.round.languages, body.rules], ["Before", "before", 11, 4, ["ur"], { en: "Rules" }]);
  assert.deepEqual(Object.keys(JSON.parse((await db.prepare("SELECT plan FROM rounds").first()).plan)).filter((key) => key === "on" || key === "rules"), []);
  await old.stop();
});
