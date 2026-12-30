import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { id, start } from "./harness.mjs";

let app, round;
before(async () => { app = await start(); await app.date("2099-01-02"); round = await app.round({ in: 3600, join: 60 }); });
after(() => app.stop());

const state = (one, to) => app.db.prepare("UPDATE rounds SET state = ?2, ends_at = starts_at WHERE id = ?1").bind(one.id, to).run();
const code = (email, more = {}) => app.call("POST", "/v1/code", { address: more.address ?? `a-${email}`, body: { email, device: more.device ?? id() } });

test("registering: the code works once, a wrong name does not use it up, and one tap is enough the next time", async () => {
  const device = id(), email = "Amina@Example.com";
  assert.equal((await code(email, { device })).status, 204);
  const given = await app.code("amina@example.com"), body = { roundId: round.id, name: "Amina", email, code: given, device, platform: "ios" };
  assert.equal((await app.call("POST", "/v1/register", { body: { ...body, name: "call 0300 1234567" } })).body.error.code, "bad_name");
  assert.equal((await app.call("POST", "/v1/register", { body: { ...body, code: given === "000000" ? "111111" : "000000" } })).body.error.code, "wrong_code");
  const done = await app.call("POST", "/v1/register", { body });
  assert.equal(done.status, 200);
  assert.deepEqual(done.body.me, { name: "Amina", email: "amina@example.com", registered: true, enrolled: false, followingRegistered: false, invited: false, approvesAt: null, rounds: [{ id: round.id, title: "Daura Live Quiz", startsAt: round.startsAt, joinOpensAt: round.startsAt - 60_000, enrolled: false, approvesAt: null }] });
  assert.equal((await app.call("POST", "/v1/register", { body })).status, 401);

  // Phones are given the one after it only while a cancelled one is shown.
  assert.equal((await app.call("GET", "/v1/next")).body.following, null);
  await state(round, "cancelled");
  const { following } = (await app.call("GET", "/v1/next")).body, token = done.body.token;
  const again = await app.call("POST", "/v1/register", { token, body: { roundId: following.id, name: "Umm Ali", device, platform: "ios" } });
  assert.equal(again.body.token, token);
  assert.deepEqual([again.body.me.name, again.body.me.followingRegistered, again.body.me.rounds.map((one) => one.id)], ["Umm Ali", true, [following.id]]);
  const cancelled = await app.call("POST", "/v1/register", { token, body: { roundId: round.id, cancel: true } });
  assert.deepEqual([cancelled.body.me.registered, cancelled.body.me.followingRegistered], [false, true]);
  await state(round, "open");
  assert.equal((await app.call("POST", "/v1/register", { token: "q_unknown", body: { roundId: round.id, name: "X", device, platform: "ios" } })).body.error.code, "unauthorized");

  // Only hashes of the key and the code are kept.
  assert.equal((await app.db.prepare("SELECT COUNT(*) AS n FROM player_tokens WHERE hash = ?").bind(token).first()).n, 0);
});

test("a code stops after five wrong tries, and codes are limited for an email, a phone and an address", async () => {
  await code("tries@example.com");
  const given = await app.code("tries@example.com"), attempt = (value) => app.call("POST", "/v1/register", { address: "tries", body: { roundId: round.id, name: "Try", email: "tries@example.com", code: value, device: id(), platform: "ios" } });
  for (let n = 0; n < 5; n++) assert.equal((await attempt(given === "000000" ? "111111" : "000000")).status, 401);
  assert.equal((await attempt(given)).status, 401);

  const statuses = async (make) => { const list = []; for (let n = 0; n < 6; n++) list.push((await make(n)).status); return list; };
  assert.deepEqual(await statuses((n) => code("many@example.com", { address: `m${n}` })), [204, 204, 204, 204, 204, 429]);
  const device = id();
  assert.deepEqual(await statuses((n) => code(`p${n}@example.com`, { device, address: `p${n}` })), [204, 204, 204, 204, 204, 429]);
  let last;
  for (let n = 0; n < 21; n++) last = await code(`q${n}@example.com`, { address: "one-address" });
  assert.equal(last.body.error.code, "too_many");
});

test("one registration for each phone, a full round, and no registering once joining opens", async () => {
  const device = id();
  await app.register(round.id, "Bilal", { device });
  await code("other@example.com");
  const other = await app.call("POST", "/v1/register", { body: { roundId: round.id, name: "Other", email: "other@example.com", code: await app.code("other@example.com"), device, platform: "ios" } });
  assert.equal(other.body.error.code, "already_registered");

  const small = await app.round({ in: 3600, max: 1 });
  await app.register(small.id, "Hamza");
  await assert.rejects(app.register(small.id, "Yusuf"), /full/);
  const soon = await app.round({ in: 20, join: 30 });
  await assert.rejects(app.register(soon.id, "Yusuf"), /closed/);
});

test("the next round: its languages, and the ids that phones keep are text", async () => {
  const one = await app.round({ in: 3600, languages: ["roman", "en"] }), next = (await app.call("GET", "/v1/next")).body;
  assert.deepEqual(next.round.languages, ["en", "roman"], "always in the same order");
  await state(one, "cancelled");
  assert.deepEqual((await app.call("GET", "/v1/next")).body.following.languages, ["en", "ur", "roman"]);
  assert.deepEqual([typeof next.round.id, next.round.id, next.lastResults, next.lastResultsStartsAt], ["string", one.id, null, null]);
  assert.deepEqual(Object.keys(next.round).sort(), ["answerSeconds", "current", "id", "joinOpensAt", "joined", "languages", "points", "questions", "registerClosesAt", "startsAt", "state"]);
});

test("deleting a player removes the email, the name and the registrations", async () => {
  const later = await app.round({ in: 3600 }), player = await app.register(later.id, "Zainab");
  assert.equal((await app.call("DELETE", "/v1/player", { token: player.token })).status, 204);
  assert.equal((await app.call("GET", "/v1/next", { token: player.token })).body.me, null);
  assert.equal((await app.call("DELETE", "/v1/player", { token: player.token })).status, 401);
  for (const [table, column] of [["players", "email"], ["codes", "email"]]) assert.equal((await app.db.prepare(`SELECT COUNT(*) AS n FROM ${table} WHERE ${column} = 'zainab@example.com'`).first()).n, 0);
});

test("names", async () => {
  const later = await app.round({ in: 3600 }), { token, device } = await app.register(later.id, "Noor");
  const name = async (value) => (await app.call("POST", "/v1/register", { token, body: { roundId: later.id, name: value, device, platform: "ios" } })).body;
  for (const good of ["Maryam", "مریم", "Abu Bakr 2", "O’Neil", "  Aisha  "]) assert.ok((await name(good)).me, good);
  for (const bad of ["", "   ", "a".repeat(21), "12345", "0300-1234567", "www.site.com", "me@site", "site.com", "f u c k", "\u202Ek", null]) {
    const answer = await name(bad);
    if (bad === "\u202Ek") assert.equal(answer.me.name, "k");
    else assert.equal(answer.error?.code, "bad_name", String(bad));
  }
});

test("without email set up nobody can register, and /dev is closed in production", async () => {
  const live = await start({ vars: { ENVIRONMENT: "production" } });
  try {
    assert.equal((await live.call("POST", "/v1/code", { body: { email: "a@example.com", device: id() } })).body.error.code, "not_configured");
    assert.equal((await live.call("POST", "/dev/round", { body: {} })).status, 404);
    assert.equal((await live.call("GET", "/dev/mail")).status, 404);
    const next = (await live.call("GET", "/v1/next")).body;
    assert.deepEqual([next.on, next.round, next.following], [false, null, null], "off until an admin turns it on");
  } finally { await live.stop(); }
});

test("enrolled with a name only: admins see it, once for each phone, until it is taken back", async () => {
  const round = await app.round({ in: 3600 });
  const [one, two] = [id(), id()], send = (body) => app.call("POST", "/v1/named", { body: { roundId: round.id, platform: "android", ...body } });
  const names = async () => (await app.db.prepare("SELECT name FROM named WHERE round_id = ? ORDER BY name").bind(round.id).all()).results.map((row) => row.name);
  assert.equal((await send({ device: one, name: "Hamza" })).status, 204);
  assert.equal((await send({ device: one, name: "Hamza B" })).status, 204);
  assert.equal((await send({ device: two, name: "Sara" })).status, 204);
  assert.deepEqual(await names(), ["Hamza B", "Sara"]);
  assert.equal((await send({ device: two, name: "www.example.com" })).body.error.code, "bad_name");
  assert.equal((await send({ device: two, name: "Sara", roundId: id() })).body.error.code, "closed");
  // It is nobody's registration.
  assert.equal((await app.call("GET", "/v1/next")).body.me, null);
  for (let n = 0; n < 2; n++) assert.equal((await send({ device: two, cancel: true })).status, 204);
  assert.deepEqual(await names(), ["Hamza B"]);
  // Deleting the player on the same phone deletes this too.
  const { token } = await app.register(round.id, "Hamza", { device: one, email: "hamza@example.com" });
  assert.equal((await app.call("DELETE", "/v1/player", { token })).status, 204);
  assert.deepEqual(await names(), []);
});
