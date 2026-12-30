import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { build } from "esbuild";
import { fileURLToPath } from "node:url";
import { isDeepStrictEqual } from "node:util";
import { id, start, wait } from "./harness.mjs";

// Two servers. On the usual one the minute is 1.2 seconds, so its timer goes off by itself; a test there must not count on
// being quicker than that. On the slow one it is half an hour, for what happens while someone waits: there the minute is over
// only when a test calls `past`, however slow the computer is. Each test has a round and people of its own.
const WAIT = 1200, LONG = 1_800_000;
let app, cookie, slow;
before(async () => {
  const [quick, long] = await Promise.all([WAIT, LONG].map((ms) => start({ vars: { APPROVE_WAIT_MS: String(ms) } })));
  app = quick;
  slow = { app: long };
  [cookie, slow.cookie] = await Promise.all([signIn(quick), signIn(long)]);
});
after(() => Promise.all([app?.stop(), slow?.app.stop()]));
/** A test on the slow server: everything below that uses `app` uses that one meanwhile. */
const slowly = (name, run) => test(name, async () => {
  const usual = [app, cookie];
  [app, cookie] = [slow.app, slow.cookie];
  try { await run(); } finally { [app, cookie] = usual; }
});

async function signIn(on, email = "first@example.com") {
  await on.call("POST", "/admin/api/code", { body: { email } });
  await until(() => on.code(email), "the code to sign in");
  return (await on.call("POST", "/admin/api/signin", { body: { email, code: await on.code(email) } })).headers.get("set-cookie").split(";")[0];
}
const api = (method, path, body, as = cookie) => app.call(method, `/admin/api/${path}`, { cookie: as, body: method === "GET" ? undefined : body ?? {} });
const list = (emails) => api("POST", "auto-approve", { emails });
const unlist = (email) => api("POST", "auto-approve/remove", { email });
const me = async (player) => (await app.call("GET", "/v1/next", { token: player.token })).body.me;
const send = (player, roundId, more = {}) => app.call("POST", "/v1/register", { token: player.token, body: { roundId, name: player.name, device: player.device, platform: "ios", ...more } });
const mails = async (email, words) => (await app.db.prepare("SELECT COUNT(*) AS n FROM local_mail WHERE recipient = ? AND subject LIKE ?").bind(email, `%${words}%`).first()).n;
/** How many of the two emails someone got: approved, enrolled. */
const both = async ({ email }) => [await mails(email, "prize round"), await mails(email, "enrolled for")];
const row = (player, round) => app.db.prepare("SELECT enrolled, approve_at FROM registrations WHERE round_id = ? AND player_id = (SELECT id FROM players WHERE email = ?)").bind(round.id, player.email).first();
const playerId = async (player) => (await app.db.prepare("SELECT id FROM players WHERE email = ?").bind(player.email).first()).id;
const cron = async () => (await app.mf.getWorker()).scheduled({ cron: "*/5 * * * *", scheduledTime: new Date() });
/** The time is only for when something is broken: nothing waits that long otherwise. */
async function until(check, what, ms = 30_000) {
  for (const end = Date.now() + ms; Date.now() < end; await wait(20)) if (await check()) return;
  assert.fail(`not in time: ${what}`);
}
/** Waits until something is as expected, and then a little more, to see that it stays so: one email, and not a second one. */
async function stays(read, expected, what) {
  for (const end = Date.now() + 30_000; Date.now() < end && !isDeepStrictEqual(await read(), expected); ) await wait(20);
  await wait(300);
  assert.deepEqual(await read(), expected, what);
}
/** On the slow server: the minute is over for everyone waiting. The real timer goes off, and then the cron comes too. */
async function past() {
  assert.equal(app, slow.app, "only on the slow server");
  await app.db.prepare("UPDATE registrations SET approve_at = 1 WHERE approve_at IS NOT NULL").run();
  const timers = await app.mf.getDurableObjectNamespace("APPROVALS");
  await timers.get(timers.idFromName("all")).plan(Date.now());
  await until(async () => !(await app.db.prepare("SELECT 1 FROM registrations WHERE approve_at IS NOT NULL").first()), "the timer");
  await cron();
  await wait(300);
}

slowly("someone on the list is approved after the wait, not before, with one line in the history and only the approved email", async () => {
  const round = await app.round({ in: 3600 });
  await list("Amina@Example.com");
  const from = Date.now(), amina = await app.register(round.id, "Amina");
  assert.deepEqual([amina.me.invited, amina.me.registered, amina.me.enrolled], [true, true, false]);
  assert.ok(amina.me.approvesAt >= from + LONG && amina.me.approvesAt <= Date.now() + LONG);
  assert.equal(amina.me.rounds[0].approvesAt, amina.me.approvesAt);
  assert.equal((await both(amina)).join(), "0,0", "nothing yet");
  // Another name neither starts the wait again nor sends anything.
  assert.equal((await send(amina, round.id, { name: "Amina B" })).body.me.approvesAt, amina.me.approvesAt);
  await cron();
  assert.equal((await me(amina)).enrolled, false, "not before its time");
  await past();
  const now = await me(amina);
  assert.deepEqual([now.approvesAt, now.rounds[0].enrolled, now.rounds[0].approvesAt], [null, true, null]);
  await stays(() => both(amina), [1, 0]);
  const lines = (await api("GET", "history")).body.changes.filter((one) => one.player === amina.email);
  assert.deepEqual(lines.map((one) => [one.text, one.admin]), [["Approved a player for the prize round, from the auto-approve list", "Automatic"]]);
});

test("the timer goes off by itself, not early, without anything else asking", async () => {
  await list("alone@example.com");
  const round = await app.round({ in: 3600 }), alone = await app.register(round.id, "Alone");
  // Read before it is approved or after, it stays the same. Only the database is looked at, so nothing here helps it along.
  const { registered_at: from } = await app.db.prepare("SELECT registered_at FROM registrations WHERE round_id = ?").bind(round.id).first();
  await until(async () => (await row(alone, round)).enrolled === 1, "approved");
  const { at } = await app.db.prepare("SELECT at FROM changes WHERE player_id = ? AND text LIKE 'Approved a player%'").bind(await playerId(alone)).first();
  assert.ok(at >= from + WAIT, "not early");
  await stays(() => both(alone), [1, 0]);
});

test("someone not on the list gets the enrolled email, with the date, time and time zone, and is not approved", async () => {
  const plan = (await api("GET", "quizzes/new")).body.plan, quiz = (await api("POST", "quizzes", { ...plan, title: "Made-up quiz", date: "2099-01-02", time: "15:00", zone: "Asia/Riyadh" })).body.round;
  const bilal = await app.register(quiz.id, "Bilal");
  assert.deepEqual([bilal.me.invited, bilal.me.approvesAt, bilal.me.rounds[0].approvesAt], [false, null, null]);
  await until(() => mails(bilal.email, "enrolled for Made-up quiz"), "the email");
  const { body } = await app.db.prepare("SELECT body FROM local_mail WHERE recipient = ? ORDER BY id DESC LIMIT 1").bind(bilal.email).first();
  assert.match(body, /Friday 2 January 2099\n3:00 PM, Riyadh time \(GMT\+3\)/);
  assert.doesNotMatch(body, /\b\d{6}\b/, "nothing that looks like a code");
  // Cancelling and registering again sends no second one, nor does a new name.
  await send(bilal, quiz.id, { cancel: true });
  await send(bilal, quiz.id);
  await send(bilal, quiz.id, { name: "Bilal B" });
  await wait(300);
  assert.equal(await mails(bilal.email, "enrolled for"), 1);
  await api("POST", `quizzes/${quiz.id}/cancel`);
  // Phones show a cancelled quiz until its time, so it would be in the way of the next tests.
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE state = 'cancelled'").run();
});

slowly("too close to joining: approved at once, already in the answer, with only the approved email", async () => {
  await list("hamza@example.com");
  const round = await app.round({ in: 3 + LONG / 1000, join: 3 }), hamza = await app.register(round.id, "Hamza");
  assert.deepEqual([hamza.me.enrolled, hamza.me.approvesAt, hamza.me.rounds[0].enrolled], [true, null, true]);
  await stays(() => both(hamza), [1, 0]);
});

slowly("within the wait: cancelled, off the list, or the quiz cancelled, and nobody is approved", async () => {
  await list("one@example.com two@example.com three@example.com");
  const round = await app.round({ in: 3600 }), one = await app.register(round.id, "One"), two = await app.register(round.id, "Two");
  assert.equal((await send(one, round.id, { cancel: true })).body.me.approvesAt, null);
  assert.equal((await unlist(two.email)).status, 200);
  const off = await me(two);
  assert.deepEqual([off.invited, off.approvesAt, off.registered], [false, null, true]);
  await past();
  assert.deepEqual([(await me(one)).registered, (await me(two)).enrolled], [false, false]);

  const gone = await app.round({ in: 3600 }), three = await app.register(gone.id, "Three");
  assert.ok(three.me.approvesAt);
  await api("POST", `quizzes/${gone.id}/cancel`);
  assert.equal((await me(three)).approvesAt, null);
  await past();
  assert.deepEqual(await row(three, gone), { enrolled: 0, approve_at: null }, "let go, so the timer does not come back for it");
  await stays(() => Promise.all([one, two, three].map(both)), [[0, 0], [0, 1], [0, 0]], "only who is still enrolled is told, once");
  // Phones show a cancelled quiz until its time, so it would be in the way of the next tests.
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE state = 'cancelled'").run();
});

slowly("cancelling and registering again waits again, and still sends one email that day", async () => {
  await list("again@example.com");
  const round = await app.round({ in: 3600 }), again = await app.register(round.id, "Again");
  await past();
  assert.equal((await me(again)).enrolled, true);
  await send(again, round.id, { cancel: true });
  const second = (await send(again, round.id)).body.me;
  assert.deepEqual([second.enrolled, second.approvesAt > again.me.approvesAt], [false, true]);
  await past();
  assert.equal((await me(again)).enrolled, true, "approved again");
  await stays(() => both(again), [1, 0]);
});

slowly("the timer never undoes what an admin did by hand", async () => {
  await list("out@example.com, in@example.com");
  const round = await app.round({ in: 3600 }), out = await app.register(round.id, "Out"), inside = await app.register(round.id, "In");
  const enroll = async (player, enrolled) => (await api("POST", "players/enroll", { roundId: round.id, playerId: await playerId(player), enrolled })).body.changed;
  assert.equal(await enroll(inside, true), 1);
  assert.equal(await enroll(inside, false), 1);
  assert.equal(await enroll(out, false), 0, "only the waiting stops");
  assert.deepEqual([await row(out, round), await row(inside, round)], Array(2).fill({ enrolled: 0, approve_at: null }));
  await past();
  // Pasting the same addresses again does not either.
  assert.deepEqual((({ added, already, enrolled }) => [added, already, enrolled])((await list("out@example.com in@example.com")).body), [0, 2, 0]);
  assert.deepEqual([(await me(out)).enrolled, (await me(inside)).enrolled], [false, false]);
  await stays(() => Promise.all([out, inside].map(both)), [[0, 1], [1, 0]], "taken out while waiting: the enrolled email, then");
  assert.equal(await enroll(out, true), 1);
  await until(async () => (await mails(out.email, "prize round")) === 1, "approved after all");
});

test("many at once, and the cron at the same time: each approved once, told once, with one line", async () => {
  const names = ["Pa", "Pb", "Pc", "Pd", "Pe", "Pf"], round = await app.round({ in: 3600 });
  await list(names.map((name) => `${name}@example.com`).join("\n"));
  const players = await Promise.all(names.map((name) => app.register(round.id, name)));
  await wait(Math.max(0, Math.max(...players.map((one) => one.me.approvesAt)) - Date.now()));
  await Promise.all([cron(), cron(), cron()]);
  for (const player of players) await until(async () => (await me(player)).enrolled && (await mails(player.email, "prize round")), player.name);
  await wait(300);
  const { changes } = (await api("GET", "history")).body;
  for (const { email } of players) assert.deepEqual([await mails(email, "prize round"), await mails(email, "enrolled for"), changes.filter((one) => one.player === email && one.text.startsWith("Approved a player")).length], [1, 0, 1], email);
  // The same tap sent twice at once is one registration and one email.
  const next = await app.round({ in: 3600 });
  assert.deepEqual((await Promise.all([1, 2, 3].map(() => send(players[0], next.id)))).map((one) => one.status), [200, 200, 200]);
  await stays(() => both(players[0]), [2, 0], "one for each quiz");
});

test("the cron approves whoever the timer missed", async () => {
  const round = await app.round({ in: 3600 }), lost = await app.register(round.id, "Lost");
  await app.db.prepare("INSERT INTO auto_approve VALUES (?, 1, 'x')").bind(lost.email).run();
  await app.db.prepare("UPDATE registrations SET approve_at = 1 WHERE round_id = ?").bind(round.id).run();
  await cron();
  await until(async () => (await me(lost)).enrolled, "approved");
});

test("adding someone already registered enrolls them straight away, in every quiz that has not started", async () => {
  const round = await app.round({ in: 3600 }), noor = await app.register(round.id, "Noor"), other = await app.register(round.id, "Other");
  await app.db.prepare("INSERT INTO rounds (id, starts_at, state, created_at) VALUES ('begun', 1000, 'locked', 0)").run();
  await app.db.prepare("INSERT INTO registrations (round_id, player_id, device, platform, registered_at) VALUES ('begun', ?, 'd', 'ios', 1)").bind(await playerId(noor)).run();
  const { added, already, enrolled, people } = (await list("noor@example.com; new@example.com")).body;
  assert.deepEqual([added, already, enrolled], [2, 0, 1]);
  assert.deepEqual(people.filter((one) => ["noor@example.com", "new@example.com"].includes(one.email)).map((one) => [one.email, one.name, one.admin]), [["new@example.com", null, "First Admin"], ["noor@example.com", "Noor", "First Admin"]]);
  assert.deepEqual([(await row(noor, round)).enrolled, (await row(other, round)).enrolled, (await me(other)).invited], [1, 0, false]);
  assert.deepEqual(await row(noor, { id: "begun" }), { enrolled: 0, approve_at: null }, "that one has started");
  await until(() => mails(noor.email, "prize round"), "the email");
  const { changes } = (await api("GET", "history")).body, mine = changes.filter((one) => one.player === noor.email);
  assert.deepEqual(mine.map((one) => [one.text, one.admin]).sort(), [["Approved a player for the prize round, from the auto-approve list", "First Admin"], ["Put a player on the auto-approve list", "First Admin"]]);
  assert.ok(changes.some((one) => one.text === "Put an email on the auto-approve list, not enrolled before"));
  assert.ok(!JSON.stringify(changes).includes("new@example.com"));
  // Off the list again: the place stays.
  await unlist(noor.email);
  assert.deepEqual([(await row(noor, round)).enrolled, (await me(noor)).invited], [1, false]);
  assert.equal((await api("GET", "history")).body.changes[0].text, "Took a player off the auto-approve list");
  await app.db.prepare("DELETE FROM rounds WHERE id = 'begun'").run();
});

test("pasting: every usual way of writing addresses, bad ones are named, and then nothing is added", async () => {
  const emails = async () => (await api("GET", "auto-approve")).body.people.map((one) => one.email);
  const good = (await list("Zed <Z1@Example.com>, z2@example.com;z3@example.com\r\nz4@example.com z1@example.com")).body;
  assert.equal(good.added, 4);
  const before = await emails();
  assert.deepEqual(before.filter((one) => /^z\d@/.test(one)), ["z1@example.com", "z2@example.com", "z3@example.com", "z4@example.com"]);
  const bad = await list("z5@example.com, not-an-email, also@bad");
  assert.deepEqual([bad.status, bad.body.error.message], [400, "Nothing was added. These are not email addresses: not-an-email, also@bad."]);
  for (const wrong of ["", " , ", undefined, 5, ["z6@example.com"], Array.from({ length: 501 }, (_, n) => `m${n}@example.com`).join(" ")]) assert.equal((await list(wrong)).status, 400);
  assert.deepEqual(await emails(), before);
  assert.equal((await list(Array.from({ length: 500 }, (_, n) => `m${n}@example.com`).join(" "))).body.added, 500);
  assert.equal((await api("GET", "history")).body.changes[0].text, "Put 500 emails on the auto-approve list, not enrolled before");
  await app.db.prepare("DELETE FROM auto_approve WHERE email LIKE 'm%'").run();
});

test("who may see and change the list: editors yes, no session no, and a player only learns about themselves", async () => {
  await api("POST", "users", { name: "The editor", email: "editor@example.com", role: "editor" });
  const editor = await signIn(app, "editor@example.com");
  assert.equal((await api("POST", "auto-approve", { emails: "by-editor@example.com" }, editor)).body.people.find((one) => one.email === "by-editor@example.com").admin, "The editor");
  assert.equal((await api("POST", "auto-approve/remove", { email: "by-editor@example.com" }, editor)).status, 200);
  for (const [method, path] of [["GET", "auto-approve"], ["POST", "auto-approve"], ["POST", "auto-approve/remove"]]) {
    for (const as of [null, "quiz_admin=a_wrong"]) assert.equal((await api(method, path, { emails: "x@example.com", email: "x@example.com" }, as)).status, 401, `${method} ${path}`);
  }
  assert.equal((await app.call("GET", "/v1/next")).body.me, null);
});

slowly("deleting a player takes the email off the list", async () => {
  await list("leaver@example.com");
  const round = await app.round({ in: 3600 }), leaver = await app.register(round.id, "Leaver");
  assert.equal((await app.call("DELETE", "/v1/player", { token: leaver.token })).status, 204);
  assert.equal((await api("GET", "auto-approve")).body.people.some((one) => one.email === leaver.email), false);
  await past();
  assert.equal(await mails(leaver.email, "prize round"), 0);
});

test("a failed email does not fail the registration, and the wait is a minute wherever it is not shortened", async () => {
  const other = await start({ vars: { ENVIRONMENT: "test" } });
  try {
    const round = await other.round({ in: 3600 }), device = id(), email = "plain@example.com";
    await other.db.prepare("INSERT INTO auto_approve VALUES (?, 1, 'x')").bind(email).run();
    await other.call("POST", "/v1/code", { body: { email, device } });
    const code = await other.code(email);
    await other.db.prepare("DROP TABLE local_mail").run();
    const from = Date.now(), done = await other.call("POST", "/v1/register", { body: { roundId: round.id, name: "Plain", email, code, device, platform: "ios" } });
    assert.deepEqual([done.status, done.body.me.registered], [200, true]);
    assert.ok(done.body.me.approvesAt >= from + 60_000 && done.body.me.approvesAt <= Date.now() + 60_000);
  } finally { await other.stop(); }
});

const enroll = async (player, round, enrolled) => (await api("POST", "players/enroll", { roundId: round.id, playerId: await playerId(player), enrolled })).body.changed;

slowly("taken out or removed by an admin: never approved automatically for that quiz again, only by an admin's own Approve", async () => {
  await list("taken@example.com removed@example.com");
  const round = await app.round({ in: 3600 }), taken = await app.register(round.id, "Taken"), removed = await app.register(round.id, "Removed");
  await past();
  assert.deepEqual([(await me(taken)).enrolled, (await me(removed)).enrolled], [true, true]);
  await until(() => mails(taken.email, "prize round"), "the email");
  await enroll(taken, round, false);
  assert.equal((await api("POST", "players/remove", { roundId: round.id, playerId: await playerId(removed) })).status, 200);
  await send(taken, round.id, { cancel: true });
  for (const player of [taken, removed]) {
    const again = (await send(player, round.id)).body.me;
    assert.deepEqual([again.registered, again.enrolled, again.invited, again.approvesAt, again.rounds[0].approvesAt], [true, false, false, null, null], player.name);
  }
  // Off the list and on it again changes nothing.
  for (const { email } of [taken, removed]) await unlist(email);
  assert.deepEqual((({ added, enrolled }) => [added, enrolled])((await list("taken@example.com removed@example.com")).body), [2, 0]);
  await past();
  assert.deepEqual([(await me(taken)).enrolled, (await me(removed)).enrolled], [false, false]);

  // An admin's own Approve brings them back, also for the next time they register. The email came today already, so not again.
  assert.equal(await enroll(taken, round, true), 1);
  assert.deepEqual([(await me(taken)).enrolled, (await me(taken)).invited, (await me(removed)).invited], [true, true, false]);
  await send(taken, round.id, { cancel: true });
  assert.ok((await send(taken, round.id)).body.me.approvesAt);
  await past();
  assert.equal((await me(taken)).enrolled, true, "approved again");
  assert.equal(await mails(taken.email, "prize round"), 1);

  // It is about that quiz only, and goes with the player.
  const other = await app.round({ in: 3600 }), next = (await send(removed, other.id)).body.me;
  assert.deepEqual([next.invited, !!next.approvesAt], [true, true]);
  const kept = async () => (await app.db.prepare("SELECT COUNT(*) AS n FROM kept_out WHERE round_id = ?").bind(round.id).first()).n;
  assert.equal(await kept(), 1);
  await app.call("DELETE", "/v1/player", { token: removed.token });
  assert.equal(await kept(), 0);
});

slowly("taken out while still waiting, then registered again: not approved either", async () => {
  await list("early@example.com");
  const round = await app.round({ in: 3600 }), early = await app.register(round.id, "Early");
  assert.equal(await enroll(early, round, false), 0);
  await send(early, round.id, { cancel: true });
  assert.equal((await send(early, round.id)).body.me.approvesAt, null);
});

slowly("on the list and cancelled within the minute: no email at all", async () => {
  await list("nomail@example.com");
  const round = await app.round({ in: 3600 }), player = await app.register(round.id, "Nomail");
  await send(player, round.id, { cancel: true });
  await past();
  assert.equal((await app.db.prepare("SELECT COUNT(*) AS n FROM local_mail WHERE recipient = ? AND subject NOT LIKE '% code'").bind(player.email).first()).n, 0);
});

slowly("on the list and taken out by an admin within the minute: the enrolled email once, never the approved one", async () => {
  await list("takenout@example.com");
  const round = await app.round({ in: 3600 }), player = await app.register(round.id, "Takenout");
  await enroll(player, round, false);
  await until(() => mails(player.email, "enrolled for"), "the enrolled email, at that moment");
  await enroll(player, round, false);
  await past();
  assert.deepEqual([await both(player), (await me(player)).enrolled], [[0, 1], false]);
});

/** As if the timer were lost: someone who waits, got no email yet, and whose approval is only planned for an hour from now. */
const lose = (player, round) => app.db.prepare("UPDATE registrations SET enrolled = 0, told = 2, approve_at = ? WHERE round_id = ? AND player_id = (SELECT id FROM players WHERE email = ?)").bind(Date.now() + 3600_000, round.id, player.email).run();

test("with the timer lost: approved when joining opens, by reading the next quiz, and by joining, always before the start", async () => {
  // They register for a quiz far away, and are on the list only afterwards, so no other timer has anything to do with them.
  const far = await app.round({ in: 3600 }), people = [];
  for (const name of ["Late", "Reads", "Joins"]) people.push(await app.register(far.id, name));
  await until(async () => (await Promise.all(people.map(both))).every(([, enrolled]) => enrolled === 1), "the enrolled emails, as they are not on the list yet");
  await app.db.batch(people.map(({ email }) => app.db.prepare("INSERT INTO auto_approve VALUES (?, 1, 'x')").bind(email)));
  // Then that becomes one whose joining opens in 5 seconds.
  const [late, reads, joins] = people, round = await app.round({ in: 25, join: 20, questions: 1 }), opens = round.startsAt - 20_000;
  await app.db.prepare("UPDATE registrations SET round_id = ? WHERE round_id = ?").bind(round.id, far.id).run();
  await lose(late, round);
  // Only the database is looked at, so nothing here helps it along.
  await until(async () => (await row(late, round)).enrolled === 1, "approved when joining opens");
  assert.ok(Date.now() >= opens && Date.now() < round.startsAt, "not before joining opens, and before the start");

  await lose(reads, round);
  assert.equal((await me(reads)).enrolled, true, "already in the first answer");
  await lose(joins, round);
  const phone = await app.connect(round.id, { token: joins.token, device: joins.device });
  assert.equal((await phone.until("welcome")).me.enrolled, true);
  assert.ok(Date.now() < round.startsAt);
  phone.close();
  await until(async () => (await Promise.all(people.map(both))).every(([approved]) => approved), "the approved emails");
  await cron();
  await stays(() => Promise.all(people.map(both)), Array(3).fill([1, 1]), "one approved email each, and no second enrolled one");
});

slowly("a late timer: reading the next quiz approves what is due, but not before its time", async () => {
  await list("due@example.com");
  const round = await app.round({ in: 3600 }), due = await app.register(round.id, "Due");
  assert.equal((await me(due)).enrolled, false);
  await app.db.prepare("UPDATE registrations SET approve_at = 1 WHERE round_id = ?").bind(round.id).run();
  assert.equal((await me(due)).enrolled, true);
  await until(() => mails(due.email, "prize round"), "the email");
  await cron();
  await stays(() => both(due), [1, 0], "late, and still exactly one");
});

test("nobody is told before the approval is saved", async () => {
  const other = await start({ vars: { APPROVE_WAIT_MS: "300" } });
  try {
    const round = await other.round({ in: 3600 });
    await other.db.prepare("INSERT INTO auto_approve VALUES ('unsaved@example.com', 1, 'x')").run();
    // The line in the history cannot be written, so nothing of the approval is.
    await other.db.prepare("ALTER TABLE changes RENAME TO gone").run();
    const player = await other.register(round.id, "Unsaved"), told = async () => (await other.db.prepare("SELECT COUNT(*) AS n FROM local_mail WHERE subject LIKE '%prize round%'").first()).n;
    const enrolled = async () => (await other.call("GET", "/v1/next", { token: player.token })).body.me.enrolled;
    await wait(700);
    assert.deepEqual([await enrolled(), await told()], [false, 0]);
    await other.db.prepare("ALTER TABLE gone RENAME TO changes").run();
    await until(enrolled, "approved after all");
    await stays(told, 1);
  } finally { await other.stop(); }
});

/** The server's own code for emails, to see what is handed to the sending service. */
async function emails() {
  const { outputFiles } = await build({ entryPoints: [fileURLToPath(new URL("../src/email.ts", import.meta.url))], bundle: true, format: "esm", write: false });
  return import(`data:text/javascript;base64,${Buffer.from(outputFiles[0].text).toString("base64")}`);
}

/** The words of an email with its looks, as someone reads them. */
const shown = (html) => html.replace(/<head>.*<\/head>|<!--.*?-->/gs, "").replace(/★|&nbsp;/g, "").replace(/<[^>]+>/g, " ").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&quot;/g, '"').replace(/&amp;/g, "&").replace(/\s+/g, " ").trim();

test("both emails with their looks: the same words in the same order as the plain text, escaped, and nothing from the web", async () => {
  const { sendRegistered, sendEnrolled } = await emails(), sent = [];
  const env = { ENVIRONMENT: "production", EMAIL_FROM: "x@example.com", EMAIL: { send: async (mail) => sent.push(mail) } };
  for (const one of [sendRegistered, sendEnrolled]) await one(env, "looks@example.com", "<b>A&\"B", "Quiz <img src=x> & more", Date.parse("2027-01-01T12:00:00Z"), "Asia/Riyadh");
  assert.deepEqual(sent.map((mail) => mail.subject), ["You’re enrolled for Quiz <img src=x> & more", "You’re in the prize round of Quiz <img src=x> & more"]);
  for (const { text, html } of sent) {
    assert.ok(text.includes("Friday 1 January 2027\n3:00 PM, Riyadh time (GMT+3)"), text);
    assert.doesNotMatch(html, /<(img|a|script|link|iframe|b)\b|https?:|url\(|@import|@font-face/i);
    assert.ok(html.split("\n").every((line) => line.length < 900), "no line that a mail server may break");
    assert.equal(shown(html), text.replace(/\s+/g, " ").trim());
  }
  assert.ok(sent[0].text.includes("Waiting for approval") && !sent[1].text.includes("Waiting for approval"));
});

test("both code emails: the code in one piece in each version, right after its label, and only the player's has steps", async () => {
  const { sendCode, sendAdminCode } = await emails(), sent = [], title = "Quiz <img src=x> & more";
  const env = { ENVIRONMENT: "production", EMAIL_FROM: "x@example.com", EMAIL: { send: async (mail) => sent.push(mail) } };
  for (const one of [sendCode, sendAdminCode]) await one(env, "code@example.com", "012345", title);
  const [player, admin] = sent, note = "Never share this code. If you did not ask for it, you can ignore this email.";
  assert.deepEqual(sent.map((mail) => mail.subject), [`012345 is your ${title} code`, `012345 is your ${title} admin code`]);
  assert.equal(player.text, ["Confirm your email", "Your verification code\n012345", "1. Go back to Daura-e-Ilmiyah.\n2. Enter the code within 10 minutes.\n3. You’re enrolled. An admin then approves players for the prize round.", note].join("\n\n"));
  assert.equal(admin.text, ["Sign in to the admin page", "Your verification code\n012345", "Enter this code on the admin page to sign in. It works for 10 minutes.", note].join("\n\n"));
  for (const { text, html } of sent) {
    const words = shown(html);
    assert.equal(words, text.replace(/\s+/g, " "));
    assert.match(html, />012345</, "one piece, in one tag");
    for (const version of [text, words]) assert.deepEqual(version.match(/\d{3,}/g), ["012345"], "once, and no other long number");
    assert.doesNotMatch(html, /<(img|a|script|link|iframe)\b|https?:|url\(/i, "nothing from the web, and no title as markup");
    assert.ok(html.split("\n").every((line) => line.length < 900));
  }
});

test("privacy: addresses on the list are in no history text, no download and no log", async () => {
  await list("private@example.com");
  await app.db.prepare("INSERT INTO rounds (id, starts_at, state, config, questions, players, created_at) VALUES ('over', 1000, 'finished', ?, '[]', 1, 0)").bind(JSON.stringify({ title: "Over" })).run();
  await app.db.prepare("INSERT INTO results VALUES ('over', 'e', NULL, NULL, 'Guest', 'ios', 0, 0, 0, 0, 0, 0, NULL, NULL, 0)").run();
  const csv = await (await app.call("GET", "/admin/api/results/over/csv", { cookie, raw: true })).text();
  assert.match(csv, /Guest/);
  assert.ok(!csv.includes("private@example.com"));
  await unlist("private@example.com");
  assert.equal((await app.db.prepare("SELECT COUNT(*) AS n FROM auto_approve WHERE email = 'private@example.com'").first()).n, 0);
  assert.equal((await app.db.prepare("SELECT COUNT(*) AS n FROM changes WHERE text LIKE '%@%'").first()).n, 0);

  // What the sending service says about a failure can hold the address.
  const { sendEnrolled } = await emails();
  const lines = [], { error } = console;
  console.error = (...words) => lines.push(words.join(" "));
  try {
    await assert.rejects(sendEnrolled({ ENVIRONMENT: "production", EMAIL_FROM: "x@example.com", EMAIL: { send: async () => { throw new Error("rejected: <Private@example.com> is blocked"); } } }, "private@example.com", "Name", "Quiz", 0, "UTC"));
  } finally { console.error = error; }
  assert.deepEqual(lines, ["email failed rejected: <(address)> is blocked"]);
});

test("enrolling the last quiz's players leaves out whoever an admin took out of or removed from this one, and says so", async () => {
  const before = await app.round({ in: 3600 }), names = ["Lone", "Ltwo", "Lthree"], people = [];
  for (const name of names) people.push(await app.register(before.id, name, { enroll: true }));
  await app.db.prepare("UPDATE rounds SET state = 'finished', starts_at = ? WHERE id = ?").bind(Date.now() - 60_000, before.id).run();
  const round = await app.round({ in: 3600 }), [one, two, three] = people;
  for (const player of people) await send(player, round.id);
  const counts = async () => { const { last, lastKeptOut } = (await api("GET", `players?round=${round.id}`)).body; return [last, lastKeptOut]; };
  const enrolled = async () => (await Promise.all(people.map((player) => row(player, round)))).map((entry) => entry.enrolled);
  assert.deepEqual(await counts(), [3, 0]);
  await enroll(two, round, true);
  await enroll(two, round, false);
  await api("POST", "players/remove", { roundId: round.id, playerId: await playerId(three) });
  await send(three, round.id);
  assert.deepEqual(await counts(), [1, 2]);
  assert.deepEqual((await api("POST", "players/enroll-last", { roundId: round.id })).body, { changed: 1, keptOut: 2 });
  assert.deepEqual([await enrolled(), await counts()], [[1, 0, 0], [0, 2]]);
  assert.deepEqual((await api("POST", "players/enroll-last", { roundId: round.id })).body, { changed: 0, keptOut: 2 }, "again changes nothing");
  assert.equal(await enroll(two, round, true), 1, "by name still works");
  assert.deepEqual([await enrolled(), await counts()], [[1, 1, 0], [0, 1]]);
});

const YET = "You are not in the prize round yet: an admin approves players before the quiz, and we email you when you are approved.", WIN = "If you win, we contact you at this address.";
const mail = async (email, words) => {
  await until(() => mails(email, words), `the email “${words}”`);
  return app.db.prepare("SELECT subject, body FROM local_mail WHERE recipient = ? AND subject LIKE ?").bind(email, `%${words}%`).first();
};

slowly("the enrolled email says that an admin approves, also when it comes because an automatic approval did not happen", async () => {
  await list("mlisted@example.com");
  const round = await app.round({ in: 3600 }), unlisted = await app.register(round.id, "Munlisted"), listed = await app.register(round.id, "Mlisted");
  await wait(300);
  assert.deepEqual(await both(listed), [0, 0], "waiting: nothing yet");
  await unlist(listed.email);
  for (const player of [unlisted, listed]) {
    const { subject, body } = await mail(player.email, "enrolled for");
    assert.equal(subject, "You’re enrolled for Daura Live Quiz");
    assert.ok(body.includes("You are enrolled for Daura Live Quiz.\n\n") && body.includes(`Waiting for approval\n${YET}\n\n${WIN}`), body);
    assert.ok(body.endsWith("because you enrolled with this address. You can cancel or delete your enrollment in the app."), body);
    assert.doesNotMatch(subject + body, /chosen|regist|about a minute/i);
  }
});

test("the approved email names the day, time and time zone, for an admin's approval and an automatic one", async () => {
  await list("mauto@example.com");
  const plan = (await api("GET", "quizzes/new")).body.plan, quiz = (await api("POST", "quizzes", { ...plan, title: "Dated quiz", date: "2099-01-02", time: "15:00", zone: "Asia/Riyadh" })).body.round;
  const auto = await app.register(quiz.id, "Mauto"), hand = await app.register(quiz.id, "Mhand");
  await enroll(hand, quiz, true);
  for (const player of [auto, hand]) {
    const { subject, body } = await mail(player.email, "prize round");
    assert.equal(subject, "You’re in the prize round of Dated quiz");
    assert.equal(body, ["Dated quiz", "You’re in the prize round", `Assalamu alaikum ${player.name},`, "You are approved for the prize round of Dated quiz.", "Friday 2 January 2099\n3:00 PM, Riyadh time (GMT+3)",
      "Approved for the prize round\nYou can win 1st, 2nd or 3rd place.", `${WIN} Open Daura-e-Ilmiyah and tap Join when joining opens, just before the start.`,
      "The app shows the day and time where you are. You get this email because you enrolled with this address. You can delete your enrollment in the app."].join("\n\n"));
    assert.ok(!body.includes(YET));
    assert.doesNotMatch(subject + body, /regist/i);
  }
  await stays(() => Promise.all([auto, hand].map(both)), [[1, 0], [1, 1]]);
  await api("POST", `quizzes/${quiz.id}/cancel`);
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE state = 'cancelled'").run();
});

test("a new enrollment another day gets the approved email again; the same enrollment never does", async () => {
  await list("days@example.com");
  const round = await app.round({ in: 3600 }), listed = await app.register(round.id, "Days"), hand = await app.register(round.id, "Dhand");
  await enroll(hand, round, true);
  await stays(() => Promise.all([listed, hand].map(both)), [[1, 0], [1, 1]], "approved");
  const nextDay = () => app.db.prepare("UPDATE hits SET until = 1").run();

  // The same enrollment, on another day: out, in, and in once more.
  await nextDay();
  for (const player of [listed, hand]) for (const value of [false, true, true]) await enroll(player, round, value);
  await cron();
  await stays(() => Promise.all([listed, hand].map(both)), [[1, 0], [1, 1]]);

  const anew = async (what) => {
    for (const player of [listed, hand]) { await send(player, round.id, { cancel: true }); await send(player, round.id); }
    await enroll(hand, round, true);
    await until(async () => (await me(listed)).enrolled, "approved again");
    await stays(() => Promise.all([listed, hand].map(both)), [[2, 0], [2, 2]], what);
  };
  await anew("a new enrollment, another day");
  await anew("and one more the same day: no more emails");
});

slowly("nobody is left without an email if the service stops between a decision and telling them", async () => {
  await list("stopa@example.com stopb@example.com stopc@example.com");
  const round = await app.round({ in: 3600 }), players = [];
  for (const name of ["Stopa", "Stopb", "Stopc"]) players.push(await app.register(round.id, name));
  const set = async (player, values) => app.db.prepare(`UPDATE registrations SET ${values} WHERE round_id = ? AND player_id = ?`).bind(round.id, await playerId(player)).run();
  // Decided in the database, but nobody was told: approved, let go, and still waiting.
  await set(players[0], "enrolled = 1, approve_at = NULL");
  await set(players[1], "approve_at = NULL");
  await set(players[2], `approve_at = ${Date.now() + 3600_000}`);
  await Promise.all([cron(), cron(), cron()]);
  await until(async () => (await both(players[0]))[0] && (await both(players[1]))[1], "the emails");
  await cron();
  await stays(() => Promise.all(players.map(both)), [[1, 0], [0, 1], [0, 0]]);
});

test("older History lines are shown in today's words and stay as they were saved; other lines are left alone", async () => {
  const lines = [
    ["Enrolled a player for the prize", "Approved a player for the prize round"],
    ["Enrolled a player for the prize, from the auto-approve list", "Approved a player for the prize round, from the auto-approve list"],
    ["Put an email on the auto-approve list, not registered before", "Put an email on the auto-approve list, not enrolled before"],
    ["Took a player out of the prize round", "Took a player out of the prize round"],
    ["Enrolled a player for the prizes of a made-up line", "Enrolled a player for the prizes of a made-up line"],
  ];
  const { id: admin } = await app.db.prepare("SELECT id FROM admins WHERE email = 'first@example.com'").first();
  await app.db.batch(lines.map(([text]) => app.db.prepare("INSERT INTO changes (at, admin_id, text) VALUES (?, ?, ?)").bind(Date.now(), admin, text)));
  const seen = (await api("GET", "history")).body.changes.slice(0, lines.length).reverse();
  assert.deepEqual(seen.map((one) => one.text), lines.map(([, shown]) => shown));
  const saved = (await app.db.prepare("SELECT text FROM changes ORDER BY id DESC LIMIT ?").bind(lines.length).all()).results.reverse();
  assert.deepEqual(saved.map((one) => one.text), lines.map(([text]) => text));
});

test("signing up writes no line in History that reads like an approval", async () => {
  const count = async () => (await app.db.prepare("SELECT COUNT(*) AS n FROM changes WHERE text LIKE 'Enrolled%' OR text LIKE 'Approved a player%'").first()).n;
  const round = await app.round({ in: 3600 }), before = await count();
  await app.register(round.id, "Historical");
  assert.equal(await count(), before);
});

test("messages the apps show say enroll, never register", async () => {
  const round = await app.round({ in: 3600 }), one = await app.register(round.id, "Messenger"), two = await app.register(round.id, "Messenger two", { email: "messenger2@example.com" });
  const taken = await send({ ...two, device: one.device }, round.id);
  assert.deepEqual([taken.body.error.code, taken.body.error.message], ["already_registered", "Somebody else is enrolled on this phone for this round."]);
  const late = await app.round({ in: 1, join: 30 }), closed = await send(one, late.id);
  assert.deepEqual([closed.body.error.code, closed.body.error.message], ["closed", "Enrolling for this round has closed. You can still join in the last minute and just play."]);
});
