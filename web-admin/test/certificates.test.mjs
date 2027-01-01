// Who gets which certificate, what admins decide, and what phones and the certificate's page get.

import assert from "node:assert/strict";
import { randomBytes, createHash, randomUUID } from "node:crypto";
import { after, before, test } from "node:test";
import { start } from "./harness.mjs";

let app, cookie;
const hash = (text) => createHash("sha256").update(text).digest("hex");
before(async () => {
  app = await start();
  await app.call("POST", "/admin/api/code", { body: { email: "first@example.com" } });
  let code;
  for (let i = 0; i < 100 && !(code = await app.code("first@example.com")); i++) await new Promise((r) => setTimeout(r, 20));
  const done = await app.call("POST", "/admin/api/signin", { body: { email: "first@example.com", code } });
  cookie = done.headers.get("set-cookie").split(";")[0];
});
after(() => app.stop());

const admin = (method, path, body) => app.call(method, `/admin/api/certificates/${path}`, { cookie, ...(body && { body }) });

/** A quiz of ten questions that is over. players: [name, right, ms, "prize" | "email" | "name", first] */
async function quiz(players, { startsAt = Date.now() - 3600_000 } = {}) {
  const id = randomUUID(), config = { title: "Learn Salah", questions: 10, answerSeconds: 10, joinSeconds: 60, points: 10, maxPlayers: 100, languages: ["en"] };
  const questions = Array.from({ length: 10 }, (_, n) => ({ id: `q${n}`, chapter: 1, lesson: null, text: { en: `Q${n}` }, options: [{ id: "a", text: { en: "A" } }], correct: "a" }));
  await app.db.prepare("INSERT INTO rounds (id, starts_at, state, plan, config, questions, players, created_at) VALUES (?, ?, 'finished', ?, ?, ?, ?, 0)").bind(id, startsAt, JSON.stringify({ zone: "Asia/Karachi" }), JSON.stringify(config), JSON.stringify(questions), players.length).run();
  const people = {};
  const prize = players.filter((one) => one[3] === "prize").sort((a, b) => b[1] - a[1] || a[2] - b[2]);
  for (const one of players) {
    const [name, right, ms, how, first = 0] = one, entry = randomUUID(), key = `k_${randomBytes(8).toString("hex")}`;
    let player = null, token = null;
    if (how !== "name") {
      player = randomUUID(); token = `q_${randomBytes(8).toString("hex")}`;
      await app.db.prepare("INSERT INTO players (id, email, name, created_at, active_at) VALUES (?, ?, ?, 0, ?)").bind(player, `${name.toLowerCase()}-${id.slice(0, 6)}@example.com`, name, Date.now()).run();
      await app.db.prepare("INSERT INTO player_tokens (hash, player_id, created_at) VALUES (?, ?, 0)").bind(hash(token), player).run();
    }
    const place = how === "prize" && right > 0 ? prize.indexOf(one) + 1 : null;
    await app.db.prepare("INSERT INTO results (round_id, entry_id, player_id, key_hash, name, platform, registered, enrolled, points, right_count, missed, total_ms, place, answers, first) VALUES (?, ?, ?, ?, ?, 'ios', ?, ?, ?, ?, 0, ?, ?, '[]', ?)")
      .bind(id, entry, player, hash(key), name, how === "name" ? 0 : 1, how === "prize" ? 1 : 0, right * 10, right, ms, place, first).run();
    people[name] = { key: player ? `p:${player}` : `e:${entry}`, player, token: token ?? key, email: player && `${name.toLowerCase()}-${id.slice(0, 6)}@example.com` };
  }
  return { id, people };
}
const said = async (id, person) => (await app.call("GET", `/v1/rounds/${id}/results`, { token: person.token })).body.certificate;
const byName = (list) => Object.fromEntries(list.people.map((one) => [one.name, one]));

test("places are for prize players, the best five of everyone are top 5, and the rest who passed top 10", async () => {
  const { id, people } = await quiz([["Zara", 10, 100, "name"], ["Ali", 9, 100, "prize"], ["Bano", 9, 200, "prize"], ["Celia", 9, 300, "email"], ["Dawud", 9, 400, "prize"], ["Esa", 8, 100, "prize"],
    ["Fay", 7, 1, "name"], ["Gul", 6, 5, "name"], ["Hud", 5, 5, "name"], ["Isa", 0, 0, "prize"], ["Late", 3, 5, "name", 6]]);
  const { people: list } = (await admin("GET", id)).body, found = byName({ people: list });
  const short = (name) => found[name].certificate && `${found[name].certificate.kind} ${found[name].certificate.result} ${found[name].certificate.state}`;
  assert.deepEqual(Object.fromEntries(Object.keys(people).map((name) => [name, short(name)])), {
    Zara: "quiz top5 ready", Ali: "quiz 1 waiting", Bano: "quiz 2 waiting", Celia: "quiz top5 ready", Dawud: "quiz 3 waiting", Esa: "quiz top10 ready",
    Fay: "quiz top10 ready", Gul: "quiz top10 ready", Hud: null, Isa: null, Late: "quiz top10 ready",
  });
  assert.equal(list[0].name, "Zara");
  assert.deepEqual([found.Late.percent, found.Hud.percent], [75, 50]);
  // A phone hears the same as the list says.
  for (const name of Object.keys(people)) {
    const one = await said(id, people[name]);
    assert.equal(one && `${one.kind} ${one.result} ${one.state}`, short(name), name);
  }
});

test("equal scores share the top five, and a deleted player still counts", async () => {
  const { id, people } = await quiz([["A", 10, 1, "email"], ["B", 9, 1, "name"], ["C", 9, 2, "name"], ["D", 9, 3, "name"], ["E", 8, 1, "name"], ["F", 8, 1, "name"], ["G", 7, 1, "name"]]);
  await app.call("DELETE", "/v1/player", { token: people.A.token });
  const found = byName((await admin("GET", id)).body);
  assert.equal(found["Deleted player"], undefined);
  assert.deepEqual(["E", "F", "G"].map((name) => found[name].certificate.result), ["top5", "top5", "top10"]);
  assert.equal((await said(id, people.F)).result, "top5");
});

test("an admin marks the course, approves winners and takes a certificate back", async () => {
  const { id, people } = await quiz([["Ali", 9, 100, "prize"], ["Bano", 4, 100, "email"]]), { Ali, Bano } = people;
  assert.equal(await said(id, Bano), null);
  let list = byName((await admin("POST", `${id}/complete`, { keys: [Ali.key, Bano.key], completed: true })).body);
  assert.deepEqual(list.Ali.certificate, { kind: "both", result: "1", state: "waiting" });
  assert.deepEqual(list.Bano.certificate, { kind: "course", result: null, state: "ready" });
  assert.deepEqual(await said(id, Bano), { roundId: id, title: "Learn Salah", kind: "course", result: null, state: "ready", name: "Bano", nameFixed: false, course: "Sifat Salat an-Nabi ﷺ Course", instructor: "Shaikh Inam Ullah", quizDate: null });

  // The winner corrects the name first; once approved it stays.
  const name = (person, value) => app.call("POST", `/v1/certificates/${id}/name`, { token: person.token, body: { name: value } });
  assert.equal((await name(Ali, "Ali www.spam.com")).body.error.code, "bad_name");
  assert.equal((await name(Ali, "Muhammad Ali Khan of Lahore")).body.certificate.name, "Muhammad Ali Khan of Lahore");
  assert.equal((await name(Ali, "Other")).body.error.code, "fixed");
  list = (await admin("POST", `${id}/approve`, { keys: [Ali.key, Bano.key] })).body.people;
  assert.equal(list[0].certificate.state, "ready");
  assert.equal((await admin("POST", `${id}/approve`, { keys: [Ali.key] })).status, 409);

  await admin("POST", `${id}/withdraw`, { keys: [Bano.key], withdrawn: true });
  assert.equal(await said(id, Bano), null);
  assert.equal((await name(Bano, "Bano Bibi")).status, 404);
  await admin("POST", `${id}/withdraw`, { keys: [Bano.key], withdrawn: false });
  assert.equal((await said(id, Bano)).kind, "course");
  await admin("POST", `${id}/name`, { keys: [Bano.key], name: "Bano Bibi" });
  assert.deepEqual([(await said(id, Bano)).name, (await said(id, Bano)).nameFixed], ["Bano Bibi", true]);
  // No name is ever in the history.
  const history = (await app.db.prepare("SELECT text FROM changes").all()).results.map((row) => row.text).join("\n");
  assert.ok(!/Ali|Bano/.test(history), history);
});

test("the pass mark, the words and the switch", async () => {
  const { id, people } = await quiz([["Ali", 5, 100, "name"]]), rules = { given: true, course: "Tajweed Course", instructor: "Shaikh Sample", passMark: 50 };
  assert.equal(await said(id, people.Ali), null);
  assert.equal((await admin("PUT", id, { ...rules, passMark: 0 })).status, 400);
  assert.deepEqual((await admin("PUT", id, rules)).body.rules, rules);
  const one = await said(id, people.Ali);
  assert.deepEqual([one.course, one.instructor, one.result], ["Tajweed Course", null, "top5"]);
  assert.match(one.quizDate, /^\d{4}-\d{2}-\d{2}$/);
  await admin("PUT", id, { ...rules, given: false });
  assert.equal(await said(id, people.Ali), null);
  assert.equal((await app.call("GET", `/admin/api/certificates/${id}`)).status, 401);
});

test("someone added by an admin gets an email, a page, and the certificate in the app", async () => {
  const { id, people } = await quiz([["Ali", 9, 100, "prize"], ["Celia", 8, 100, "email"], ["Dan", 8, 200, "name"]]), email = `amina-${id.slice(0, 6)}@example.com`;
  assert.equal((await admin("POST", `${id}/add`, { name: "Amina", email: people.Celia.email })).status, 409);
  await admin("POST", `${id}/add`, { name: "Amina <b>Bint</b>", email }).then((bad) => assert.equal(bad.status, 400));
  const list = (await admin("POST", `${id}/add`, { name: "Amina bint Yusuf of Karachi", email })).body;
  assert.equal(list.toMail, 2);
  assert.equal((await admin("POST", `${id}/add`, { name: "Again", email })).status, 409);
  // Nobody is told of a certificate that waits, and nobody twice of the same.
  assert.deepEqual((await admin("POST", `${id}/mail`, {})).body, { sent: 2, failed: 0, left: 0 });
  assert.equal((await admin("POST", `${id}/mail`, {})).body.sent, 0);
  const { body } = await app.db.prepare("SELECT body FROM local_mail WHERE recipient = ?").bind(email).first(), path = /https:\/\/quiz\.test(\/certificate\/\S+)/.exec(body)[1];
  const page = await app.call("GET", path, { raw: true }), html = await page.text();
  assert.equal(page.status, 200);
  assert.ok(html.includes("Amina bint Yusuf of Karachi") && html.includes("course.png") && html.includes("Shaikh Inam Ullah"));
  assert.equal((await app.call("GET", "/certificate/c_unknown", { raw: true })).status, 404);
  // The waiting winner: an admin can look, the address itself shows nothing.
  assert.equal((await app.call("GET", `/admin/api/certificates/${id}/page/${encodeURIComponent(people.Ali.key)}`, { cookie, raw: true })).status, 200);
  await app.call("POST", `/v1/certificates/${id}/name`, { token: people.Ali.token, body: { name: "Ali" } });
  const own = await app.db.prepare("SELECT id FROM certificates WHERE player_id = ?").bind(people.Ali.player).first();
  assert.equal((await app.call("GET", `/certificate/${own.id}`, { raw: true })).status, 404);

  const sign = async (address) => {
    await app.call("POST", "/v1/code", { address, body: { email: address, device: randomUUID(), for: "certificates" } });
    return app.call("POST", "/v1/signin", { address, body: { email: address, code: await app.code(address) } });
  };
  assert.equal((await sign("nobody@example.com")).body.error.code, "no_certificate");
  const { token } = (await sign(email)).body, mine = (await app.call("GET", "/v1/certificates", { token })).body.certificates;
  assert.deepEqual(mine.map((one) => [one.kind, one.name]), [["course", "Amina bint Yusuf of Karachi"]]);
  assert.equal((await app.call("GET", path, { raw: true })).status, 200);
  assert.equal((await app.call("GET", "/v1/certificates")).status, 401);
  // Deleting the player ends the page too.
  await app.call("DELETE", "/v1/player", { token });
  assert.equal((await app.call("GET", path, { raw: true })).status, 404);
});

test("after 30 days the certificates of those who just played are deleted, others stay", async () => {
  const { id, people } = await quiz([["Celia", 8, 100, "email"], ["Dan", 8, 200, "name"]], { startsAt: Date.now() - 31 * 86_400_000 });
  await admin("POST", `${id}/complete`, { keys: [people.Celia.key, people.Dan.key], completed: true });
  await app.mf.getWorker().then((worker) => worker.scheduled({ cron: "*/5 * * * *" }));
  assert.deepEqual((await admin("GET", id)).body.people.map((one) => one.name), ["Celia"]);
  assert.equal((await app.call("GET", "/v1/certificates", { token: people.Celia.token })).body.certificates[0].kind, "both");
});

test("a player's previous quizzes, and results whose answers are deleted", async () => {
  const old = await quiz([["Nur", 7, 700, "prize"], ["Omar", 9, 100, "name"]], { startsAt: Date.now() - 40 * 86400_000 }), recent = await quiz([["Rana", 5, 500, "email", 2]]);
  const { token, player } = old.people.Nur;
  await app.db.prepare("UPDATE results SET player_id = ? WHERE round_id = ?").bind(player, recent.id).run();
  const { quizzes } = (await app.call("GET", "/v1/quizzes", { token })).body;
  assert.deepEqual(quizzes.map((one) => [one.roundId, one.title, one.right, one.total, one.points, one.place]), [[recent.id, "Learn Salah", 5, 8, 50, null], [old.id, "Learn Salah", 7, 10, 70, 1]]);
  assert.equal((await app.call("GET", "/v1/quizzes", { token: old.people.Omar.token })).status, 401);
  const before = (await app.call("GET", `/v1/rounds/${old.id}/results`, { token })).body;
  assert.equal(before.review.length, 10);
  await app.db.prepare("UPDATE results SET answers = NULL, key_hash = NULL WHERE round_id = ?").bind(old.id).run();
  const later = (await app.call("GET", `/v1/rounds/${old.id}/results`, { token })).body;
  assert.deepEqual([later.review, later.me.right, later.me.place, later.certificate.kind], [[], 7, 1, "quiz"]);
});
