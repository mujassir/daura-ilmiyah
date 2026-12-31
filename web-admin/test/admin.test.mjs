import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { id, start, wait } from "./harness.mjs";

let app, cookie;
before(async () => { app = await start(); cookie = await signIn("first@example.com"); });
after(() => app.stop());

const api = (method, path, body, as = cookie) => app.call(method, `/admin/api/${path}`, { cookie: as, body: method === "GET" ? undefined : body ?? {} });
async function signIn(email) {
  assert.equal((await api("POST", "code", { email }, null)).status, 204);
  await wait(60);
  const done = await api("POST", "signin", { email, code: (await app.code(email)) ?? "000000" }, null);
  return done.status === 200 ? done.headers.get("set-cookie").split(";")[0] : done.body.error.code;
}
const share = async (changes) => { const { on, rules } = (await api("GET", "quizzes")).body; return api("PUT", "settings", { on, rules, ...changes }); };
/** Creates a quiz from what the page offers for a new one, or changes one. */
const create = async (changes) => api("POST", "quizzes", { ...(await api("GET", "quizzes/new")).body.plan, ...changes });
const change = async (quiz, changes) => api("PUT", `quizzes/${quiz}`, { ...(await api("GET", `quizzes/${quiz}`)).body.plan, ...changes });
const next = async (token) => (await app.call("GET", "/v1/next", { token })).body;
const words = (text) => ({ en: text, ur: `${text} ur`, roman: `${text} ro` });
const question = (n, more = {}) => ({ chapter: 6, lesson: "31.0", correct: 1, text: words(`Made-up question ${n}`), options: ["one", "two", "three", "four"].map(words), ...more });

test("nothing works without signing in", async () => {
  for (const [method, path] of [["GET", "me"], ["PUT", "settings"], ["GET", "quizzes/new"], ["POST", "quizzes"], ["PUT", "quizzes/x"], ["POST", "quizzes/x/cancel"], ["GET", "players"], ["POST", "players/enroll"], ["POST", "players/enroll-last"], ["POST", "players/remove"], ["POST", "reports/x"], ["GET", "questions"], ["POST", "questions"], ["PUT", "questions/x"], ["POST", "questions/import"], ["POST", "questions/x/state"], ["GET", "results"], ["GET", "results/x/csv"], ["GET", "results/x/y"], ["GET", "users"], ["POST", "users"], ["POST", "users/x/resend"], ["POST", "users/x/role"], ["DELETE", "users/x"], ["GET", "history"], ["GET", "quizzes"], ["GET", "quizzes/x/live"], ["POST", "signout"]]) {
    for (const as of [null, "quiz_admin=a_wrong"]) assert.equal((await api(method, path, {}, as)).status, 401, `${method} ${path}`);
  }
  // A player's key is not an admin's.
  const round = await app.round({ in: 3600 }), player = await app.register(round.id, "Ali");
  assert.equal((await app.call("GET", "/admin/api/players", { token: player.token, cookie: `quiz_admin=${player.token}` })).status, 401);
});

test("signing in says nothing about who the admins are, and the first user is only made once", async () => {
  assert.equal(await signIn("stranger@example.com"), "wrong_code");
  assert.equal(await app.code("stranger@example.com"), undefined);
  assert.equal((await app.db.prepare("SELECT COUNT(*) AS n FROM admins").first()).n, 1);
  const response = await app.call("POST", "/admin/api/code", { body: { email: "first@example.com" }, headers: { origin: "https://evil.example" } });
  assert.equal(response.status, 403);
  // The code of a player is no use here.
  const device = id();
  await app.call("POST", "/v1/code", { body: { email: "first@example.com", device } });
  assert.equal((await api("POST", "signin", { email: "first@example.com", code: await app.code("first@example.com") }, null)).status, 401);
});

test("users: invite, sign in, remove", async () => {
  assert.equal((await api("POST", "users", { name: "Sana Malik", email: "sana@example.com", role: "admin" })).status, 200);
  assert.equal((await api("POST", "users", { name: "Sana Malik", email: "sana@example.com", role: "admin" })).body.error.code, "already_user");
  const mail = await app.db.prepare("SELECT subject, body FROM local_mail WHERE recipient = 'sana@example.com'").first();
  assert.match(mail.subject, /invited to manage/);
  assert.match(mail.body, /First Admin invited you[\s\S]*https:\/\/quiz\.test\/admin\//);
  const sana = await signIn("sana@example.com");
  const { users } = (await api("GET", "users", null, sana)).body, first = users.find((one) => one.email === "first@example.com"), mine = users.find((one) => one.me);
  assert.equal(mine.state, "active");
  assert.equal((await api("DELETE", `users/${mine.id}`, {}, sana)).body.error.code, "yourself");
  assert.equal((await api("DELETE", `users/${mine.id}`)).status, 200);
  assert.equal((await api("GET", "me", null, sana)).status, 401, "signed out at once");
  assert.equal(await signIn("sana@example.com"), "wrong_code");
  assert.ok(first);

  await api("POST", "users", { name: "Imran", email: "imran@example.com", role: "editor" });
  await app.db.prepare("UPDATE admins SET invited_at = invited_at - 8 * 86400000 WHERE email = 'imran@example.com'").run();
  assert.equal(await signIn("imran@example.com"), "wrong_code", "an invite works for 7 days");
  const imran = (await api("GET", "users")).body.users.find((one) => one.name === "Imran");
  assert.equal(imran.expired, true);
  await api("POST", `users/${imran.id}/resend`);
  assert.match(await signIn("imran@example.com"), /^quiz_admin=/);
});

test("roles: editors do not see users, and admins cannot touch system admins", async () => {
  const people = {}, list = async (as) => (await api("GET", "users", null, as)).body.users;
  for (const role of ["system_admin", "admin", "editor"]) {
    assert.equal((await api("POST", "users", { name: `The ${role}`, email: `${role}@example.com`, role })).status, 200);
    people[role] = { cookie: await signIn(`${role}@example.com`), id: (await list(cookie)).find((one) => one.email === `${role}@example.com`).id };
    assert.equal((await api("GET", "me", null, people[role].cookie)).body.role, role);
  }
  const { system_admin: system, admin, editor } = people, first = (await list(cookie)).find((one) => one.me);
  assert.equal(first.role, "system_admin");
  assert.equal((await api("POST", "users", { name: "No role", email: "none@example.com" })).status, 400);
  assert.equal((await api("POST", "users", { name: "Bad role", email: "none@example.com", role: "owner" })).status, 400);

  // An editor: nothing about users, everything else.
  for (const [method, path] of [["GET", "users"], ["POST", "users"], ["POST", `users/${admin.id}/resend`], ["POST", `users/${editor.id}/role`], ["DELETE", `users/${admin.id}`]]) {
    assert.equal((await api(method, path, { name: "X", email: "x@example.com", role: "editor" }, editor.cookie)).status, 403, `${method} ${path}`);
  }
  for (const path of ["quizzes/new", "players", "questions", "results", "quizzes", "history"]) assert.equal((await api("GET", path, null, editor.cookie)).status, 200, path);
  assert.equal((await api("PUT", "settings", { on: false, rules: null }, editor.cookie)).status, 200);
  assert.equal((await api("POST", "questions", question(77), editor.cookie)).status, 200);

  // An admin: users, but no system admin, neither to change nor to make.
  const seen = (await api("GET", "users", null, admin.cookie)).body;
  assert.deepEqual(seen.roles, ["admin", "editor"]);
  assert.deepEqual(Object.fromEntries(seen.users.filter((one) => people[one.role]?.id === one.id).map((one) => [one.role, one.mayChange])), { system_admin: false, admin: false, editor: true });
  for (const target of [system.id, first.id]) {
    assert.equal((await api("DELETE", `users/${target}`, {}, admin.cookie)).status, 403);
    assert.equal((await api("POST", `users/${target}/role`, { role: "editor" }, admin.cookie)).status, 403);
  }
  assert.equal((await api("POST", "users", { name: "Sneaky", email: "sneaky@example.com", role: "system_admin" }, admin.cookie)).status, 403);
  assert.equal((await api("POST", `users/${editor.id}/role`, { role: "system_admin" }, admin.cookie)).status, 403);
  assert.equal((await api("POST", `users/${admin.id}/role`, { role: "editor" }, admin.cookie)).body.error.code, "yourself");
  assert.equal((await api("POST", `users/${editor.id}/role`, { role: "admin" }, admin.cookie)).status, 200);
  assert.equal((await api("GET", "users", null, editor.cookie)).status, 200, "a new role counts at once");
  assert.ok((await api("GET", "history")).body.changes.some((change) => change.text === "Changed The editor from editor to admin"));
  assert.equal((await api("DELETE", `users/${editor.id}`, {}, admin.cookie)).status, 200);

  // A system admin may change another one, but not themselves.
  assert.equal((await api("POST", `users/${first.id}/role`, { role: "admin" })).body.error.code, "yourself");
  assert.equal((await api("POST", `users/${system.id}/role`, { role: "editor" })).status, 200);
  assert.equal((await api("GET", "users", null, system.cookie)).status, 403);
  for (const target of [system.id, admin.id]) assert.equal((await api("DELETE", `users/${target}`)).status, 200);
});

/** A date some days from now, in UTC. */
const day = (days) => new Date(Date.now() + days * 86_400_000).toISOString().slice(0, 10);

const LONG = "x".repeat(4001);
test("one quiz: wrong values are refused, and a new time keeps its id and who registered", async () => {
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE pinned = 1").run();
  for (const wrong of [{ title: "" }, { title: "x".repeat(36) }, { maxQuestions: 4 }, { maxQuestions: 51 }, { answerSeconds: 9 }, { answerSeconds: 20.5 }, { joinSeconds: 601 }, { points: 0 }, { maxPlayers: 2001 }, { time: "24:00" }, { zone: "Mars/Base" }, { date: "2027-02-30" }, { date: "2020-01-01" }, { date: null }, { date: "" }, { languages: [] }, { languages: ["fr"] }, { languages: null }]) {
    assert.equal((await create({ date: day(3), ...wrong })).status, 400, JSON.stringify(wrong));
  }
  assert.equal((await api("GET", "quizzes")).body.quizzes.filter((one) => one.state === "planned").length, 0);
  assert.equal((await api("GET", "quizzes/nothing")).status, 404);
  assert.equal((await api("PUT", "quizzes/nothing", { ...(await api("GET", "quizzes/new")).body.plan, date: day(3) })).status, 404);

  // The longest title there may be.
  const longest = await create({ date: day(3), title: "x".repeat(35) });
  assert.deepEqual([longest.status, longest.body.round.title], [200, "x".repeat(35)]);
  assert.equal((await api("POST", `quizzes/${longest.body.round.id}/cancel`)).status, 200);
  await app.db.prepare("DELETE FROM rounds WHERE id = ?").bind(longest.body.round.id).run();

  // What all quizzes share. Rules can be written in some languages only, and removed again.
  assert.equal((await share({ rules: { en: LONG } })).status, 400);
  assert.deepEqual((await share({ on: true, rules: { en: "Be fair", ur: " ", roman: "" } })).body.rules, { en: "Be fair" });
  assert.deepEqual((await next()).rules, { en: "Be fair" });
  assert.equal((await share({ rules: { en: "" } })).body.rules, null);
  const empty = await next();
  assert.deepEqual([empty.on, empty.round, empty.following], [true, null, null], "on, but nothing is planned");

  const first = (await create({ date: day(3), time: "18:00", zone: "UTC", answerSeconds: 15, title: "Friday Quiz" })).body, { id: quiz } = first.round;
  assert.equal(new Date(first.round.startsAt).toISOString().slice(0, 16), `${day(3)}T18:00`);
  const seen = await next();
  assert.deepEqual([seen.title, seen.round.id, seen.round.answerSeconds], ["Friday Quiz", quiz, 15]);
  const player = await app.register(quiz, "Khadija");
  assert.match((await app.db.prepare("SELECT subject || body AS text FROM local_mail WHERE recipient = 'khadija@example.com'").first()).text, /Friday Quiz/);
  const moved = (await change(quiz, { zone: "Asia/Karachi" })).body, later = (await change(quiz, { date: day(10) })).body;
  assert.deepEqual([moved.round.id, new Date(moved.round.startsAt).toISOString().slice(11, 16)], [quiz, "13:00"]);
  assert.deepEqual([later.round.id, later.round.startsAt - moved.round.startsAt, later.round.registered], [quiz, 7 * 86_400_000, 1]);
  assert.equal((await next(player.token)).me.registered, true);
  assert.ok((await api("GET", "history")).body.changes.some((one) => one.text.startsWith(`Changed the date from ${day(3)} to ${day(10)}, for the quiz of `)));
  assert.equal((await api("POST", `quizzes/${quiz}/cancel`)).body.round.state, "cancelled");
  assert.equal((await change(quiz, { date: day(11) })).body.error.code, "locked", "a cancelled quiz stays cancelled");
  assert.equal((await api("POST", `quizzes/${quiz}/cancel`)).body.error.code, "closed");
});

test("several quizzes: each with its own settings, never two at once, and phones see one after the other", async () => {
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE state IN ('open', 'cancelled')").run();
  const offered = (await api("GET", "quizzes/new")).body;
  assert.deepEqual([offered.plan.date, offered.plan.title, offered.plan.answerSeconds, offered.round], [null, "Friday Quiz", 15, null], "a new one starts from the last one");
  const common = { time: "18:00", zone: "UTC" };
  const late = (await create({ ...common, date: day(20), title: "Late", points: 5 })).body.round, early = (await create({ ...common, date: day(6), title: "Early", points: 7 })).body.round, middle = (await create({ ...common, date: day(9), title: "Middle", languages: ["en"] })).body.round;
  const planned = async () => (await api("GET", "quizzes")).body.quizzes.filter((one) => one.state === "planned").map((one) => one.title);
  assert.deepEqual(await planned(), ["Late", "Middle", "Early"]);

  let seen = await next();
  assert.deepEqual([seen.title, seen.round.id, seen.round.points, seen.following], ["Early", early.id, 7, null], "the next one, whichever was made first");
  await change(late.id, { points: 9 });
  assert.equal((await next()).round.points, 7, "changing one leaves the others alone");

  // At the same time, while another runs, or while it is locked: refused. After it has ended: fine.
  for (const time of ["18:00", "18:05", "17:55"]) assert.equal((await create({ ...common, date: day(6), time })).body.error.code, "taken", time);
  assert.equal((await change(middle.id, { date: day(6) })).body.error.code, "taken");
  assert.equal((await change(middle.id, { title: "Middle one" })).status, 200, "it does not clash with itself");
  const same = (await create({ ...common, date: day(6), time: "20:00", title: "Same day" })).body.round;
  const twice = await Promise.all([1, 2].map(() => create({ ...common, date: day(15), title: "Twice" })));
  assert.deepEqual(twice.map((one) => one.status).sort(), [200, 409], "a double click makes one");

  // Players of each quiz are kept apart.
  const ali = await app.register(early.id, "Aisha"), hamza = await app.register(middle.id, "Hamza");
  const names = async (round) => (await api("GET", `players${round ? `?round=${round}` : ""}`)).body;
  assert.deepEqual([(await names()).players.map((one) => one.name), (await names(middle.id)).players.map((one) => one.name)], [["Aisha"], ["Hamza"]]);
  assert.deepEqual((await names()).rounds.filter((one) => one.state === "planned").map((one) => one.title), ["Early", "Same day", "Middle one", "Twice", "Late"]);
  assert.deepEqual([(await next(ali.token)).me.registered, (await next(hamza.token)).me.registered], [true, false]);

  // Cancelled: phones show it until its time, with the one after it. Another cannot take its time.
  await api("POST", `quizzes/${early.id}/cancel`);
  seen = await next();
  assert.deepEqual([seen.round.state, seen.following.id], ["cancelled", same.id]);
  assert.equal((await create({ ...common, date: day(6) })).body.error.code, "taken");
  // Ended: the next one takes its place by itself.
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE state = 'cancelled'").run();
  await app.db.prepare("UPDATE rounds SET state = 'finished' WHERE id = ?").bind(same.id).run();
  seen = await next(hamza.token);
  assert.deepEqual([seen.title, seen.round.id, seen.round.languages, seen.me.registered], ["Middle one", middle.id, ["en"], true]);

  // Off: players see nothing, admins still see and change them all. One whose time goes by meanwhile is not held.
  await share({ on: false });
  assert.deepEqual([(await next()).round, (await planned()).length], [null, 3]);
  assert.equal((await change(middle.id, { points: 3 })).status, 200);
  await share({ on: true });
  assert.equal((await next()).round.points, 3);
  await share({ on: false });
  await app.db.prepare("UPDATE rounds SET starts_at = 1000 WHERE id = ?").bind(middle.id).run();
  assert.equal((await api("GET", "quizzes")).body.quizzes.find((one) => one.id === middle.id).state, "skipped");
  await share({ on: true });
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE state = 'open'").run();
});

test("a quiz that has ended runs again as a new one, with its settings to edit, and keeps its own results", async () => {
  const plan = { title: "Held before", date: "2026-01-02", time: "15:30", zone: "Asia/Riyadh", maxQuestions: 7, answerSeconds: 11, joinSeconds: 45, points: 3, maxPlayers: 12, languages: ["ur"] };
  const add = (key, at, planned, config) => app.db.prepare("INSERT INTO rounds (id, starts_at, state, plan, config, questions, players, created_at) VALUES (?, ?, 'finished', ?, ?, '[]', 4, 0)").bind(key, at, planned && JSON.stringify(planned), JSON.stringify(config)).run();
  const { date, maxQuestions, time, zone, ...rules } = plan;
  // The quiz had fewer questions than its plan allowed: the plan is what counts.
  await add("held", Date.parse("2026-01-02T12:30:00Z"), plan, { ...rules, questions: 5 });
  await add("held-early", Date.parse("2025-12-26T12:30:00Z"), null, { ...rules, title: "No plan", questions: 6 });

  const offered = (await api("GET", "quizzes/new?from=held")).body;
  assert.deepEqual([offered.plan, offered.round, offered.locked, offered.again], [{ ...plan, date: null }, null, false, { id: "held", startsAt: Date.parse("2026-01-02T12:30:00Z") }]);
  const early = (await api("GET", "quizzes/new?from=held-early")).body.plan;
  assert.deepEqual([early.title, early.maxQuestions, early.points, early.languages, early.date], ["No plan", 6, 3, ["ur"], null]);
  assert.equal((await api("GET", "quizzes/new?from=nothing")).status, 404);
  assert.equal((await api("GET", "quizzes/new")).body.again, null);

  const before = await app.db.prepare("SELECT * FROM rounds WHERE id = 'held'").first();
  const made = await api("POST", "quizzes", { ...offered.plan, title: "Held again", date: day(40) });
  assert.equal(made.status, 200);
  assert.notEqual(made.body.round.id, "held");
  assert.deepEqual([made.body.plan.title, made.body.plan.maxQuestions, made.body.round.registered], ["Held again", 7, 0]);
  assert.deepEqual(await app.db.prepare("SELECT * FROM rounds WHERE id = 'held'").first(), before);
  assert.equal((await change("held", { title: "Changed" })).body.error.code, "locked", "the one that was held never changes");

  await api("POST", `quizzes/${made.body.round.id}/cancel`);
  await app.db.prepare("DELETE FROM rounds WHERE id IN ('held', 'held-early', ?)").bind(made.body.round.id).run();
});

test("a player's list of quizzes follows what admins change: moved, cancelled, off, and players who leave", async () => {
  const common = { time: "18:00", zone: "UTC" }, late = (await create({ ...common, date: day(20), title: "On the 20th" })).body.round, player = await app.register(late.id, "Safiya");
  const mine = async () => (await next(player.token)).me.rounds.map((one) => [one.title, new Date(one.startsAt).toISOString().slice(0, 10)]);
  const early = (await create({ ...common, date: day(10), title: "On the 10th" })).body.round;
  assert.deepEqual([(await next(player.token)).round.id, await mine()], [early.id, [["On the 20th", day(20)]]]);
  const send = (roundId, more) => app.call("POST", "/v1/register", { token: player.token, body: { roundId, name: "Safiya", device: player.device, platform: "ios", ...more } });
  assert.deepEqual((await send(early.id)).body.me.rounds.map((one) => one.id), [early.id, late.id]);

  await change(late.id, { date: day(8) });
  assert.deepEqual(await mine(), [["On the 20th", day(8)], ["On the 10th", day(10)]], "moved: its new date, and in its new place");
  await change(late.id, { date: day(20), title: "Renamed", joinSeconds: 120 });
  const [, renamed] = (await next(player.token)).me.rounds;
  assert.deepEqual([renamed.title, renamed.startsAt - renamed.joinOpensAt], ["Renamed", 120_000]);

  assert.deepEqual((await send(early.id, { cancel: true })).body.me.rounds.map((one) => one.id), [late.id], "unregistered");
  await send(early.id);
  await share({ on: false });
  assert.deepEqual([await mine(), (await send(early.id, { cancel: true })).body.me.rounds], [[], []], "quizzes are off");
  await share({ on: true });
  await send(early.id);
  await api("POST", `quizzes/${early.id}/cancel`);
  const seen = await next(player.token);
  assert.deepEqual([seen.round.state, seen.me.registered, seen.following.id, seen.me.followingRegistered, seen.me.rounds.map((one) => one.id)], ["cancelled", true, late.id, true, [late.id]], "cancelled: shown, but no longer in the list");
  await api("POST", "players/remove", { roundId: late.id, playerId: (await api("GET", `players?round=${late.id}`)).body.players[0].id });
  assert.deepEqual(await mine(), [], "taken off by an admin");
  await app.call("DELETE", "/v1/player", { token: player.token });
  assert.equal((await next(player.token)).me, null);
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE state IN ('open', 'cancelled')").run();
});

test("a quiz can start 1 minute from now: it locks at once, and is held", async () => {
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE state IN ('open', 'locked', 'cancelled')").run();
  const minute = (at) => ({ date: new Date(at).toISOString().slice(0, 10), time: new Date(at).toISOString().slice(11, 16), zone: "UTC", joinSeconds: 30, title: "Very soon" });
  // The first whole minute that is at least 35 seconds away.
  const soon = Math.ceil((Date.now() + 35_000) / 60_000) * 60_000;
  assert.match((await create(minute(soon - 120_000))).body.error.message, /at least 1 minute from now/);
  await app.db.prepare("UPDATE questions SET state = 'approved' WHERE id = (SELECT id FROM questions WHERE languages = 'en,ur,roman' LIMIT 1)").run();
  await share({ on: false });
  assert.match((await create(minute(soon))).body.error.message, /^Turn quizzes on first/);
  await share({ on: true });
  const made = await create(minute(soon));
  assert.deepEqual([made.status, made.body.locked, made.body.round.startsAt], [200, true, soon]);
  await wait(500);
  const { state, questions } = await app.db.prepare("SELECT state, questions FROM rounds WHERE id = ?").bind(made.body.round.id).first();
  assert.equal(state, "locked");
  assert.ok(JSON.parse(questions).length > 0);
  assert.equal((await change(made.body.round.id, { title: "Too late" })).body.error.code, "locked");
  assert.equal((await next()).round.id, made.body.round.id, "phones see it");
  assert.equal((await api("POST", `quizzes/${made.body.round.id}/cancel`)).status, 200);
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE id = ?").bind(made.body.round.id).run();
});

test("a quiz is locked from 5 minutes before its start, while others can still change", async () => {
  const other = (await create({ date: day(5), title: "Other" })).body.round;
  await app.db.prepare("INSERT INTO rounds (id, starts_at, state, plan, created_at) SELECT 'soon', ?, 'open', json_set(plan, '$.title', 'Soon'), 1 FROM rounds WHERE id = ?").bind(Date.now() + 290_000, other.id).run();
  assert.equal((await api("GET", "quizzes/soon")).body.locked, true);
  assert.equal((await change("soon", { date: day(8) })).body.error.code, "locked");
  assert.equal((await share({ on: false })).body.error.code, "locked");
  assert.equal((await api("GET", "quizzes")).body.locked, true);
  assert.equal((await change(other.id, { points: 20 })).status, 200);
  assert.equal((await api("POST", "quizzes/soon/cancel")).status, 200);
  assert.equal((await share({ on: true })).status, 200);
  await api("POST", `quizzes/${other.id}/cancel`);
});

test("questions: only complete ones are approved, and changed words need approval again", async () => {
  // Complete in one language is enough; written only in part, in every language, is not.
  const partly = { text: { en: "Only the question", ur: "" }, options: [{ ur: "a" }, { ur: "b" }, { ur: "c" }, { ur: "d" }] };
  assert.equal((await api("POST", "questions", question(1, { ...partly, approve: true }))).status, 400);
  const draft = (await api("POST", "questions", question(1, partly))).body;
  assert.deepEqual([draft.state, draft.languages], ["waiting", []]);
  assert.equal((await api("POST", `questions/${draft.id}/state`, { state: "approved" })).status, 400);
  const urdu = (await api("PUT", `questions/${draft.id}`, question(1, { ...partly, text: { ur: "Sirf Urdu" }, approve: true }))).body;
  assert.deepEqual([urdu.state, urdu.languages], ["approved", ["ur"]]);
  // Adding a language, or emptying one, needs approval again.
  const both = { text: { ur: "Sirf Urdu", en: "Now English" }, options: ["a", "b", "c", "d"].map((one) => ({ ur: one, en: one })) };
  const added = (await api("PUT", `questions/${draft.id}`, question(1, both))).body;
  assert.deepEqual([added.state, added.languages], ["waiting", ["en", "ur"]]);
  await api("POST", `questions/${draft.id}/state`, { state: "approved" });
  const emptied = (await api("PUT", `questions/${draft.id}`, question(1, { ...both, text: { ur: "Sirf Urdu" } }))).body;
  assert.deepEqual([emptied.state, emptied.languages], ["waiting", ["ur"]]);
  assert.equal((await api("POST", "questions", question(1, { text: {} }))).status, 400);
  assert.equal((await api("POST", "questions", question(1, { options: ["one", "one", "three", "four"].map(words) }))).status, 400);
  const made = (await api("POST", "questions", question(1))).body;
  assert.equal(made.state, "waiting");
  const approved = (await api("POST", `questions/${made.id}/state`, { state: "approved" })).body;
  assert.equal(approved.state, "approved");
  assert.equal((await api("PUT", `questions/${made.id}`, question(1, { lesson: "32.0" }))).body.state, "approved", "another lesson is not another question");
  assert.equal((await api("PUT", `questions/${made.id}`, question(1, { correct: 2 }))).body.state, "waiting");
  assert.equal((await api("PUT", `questions/${made.id}`, question(1, { correct: 2, approve: true }))).body.state, "approved");
  assert.equal((await api("POST", `questions/${made.id}/state`, { state: "off" })).body.state, "off");
  assert.equal((await api("GET", "questions")).body.questions.find((one) => one.id === made.id).correct, 2);
});

test("approving several: only those that wait, as the admin saw them, each with a line in the history", async () => {
  const add = async (n, more) => (await api("POST", "questions", question(n, more))).body, approve = (questions) => api("POST", "questions/approve", { questions });
  const [one, two, changed, off] = await Promise.all([801, 802, 803, 804].map((n) => add(n))), already = await add(805, { approve: true });
  const partly = await add(806, { text: { ur: "Sirf sawal" }, options: ["1", "2", "3", ""].map((ur) => ({ ur })) }), long = await add(807, { text: { ur: "ا".repeat(90) }, options: ["1", "2", "3", "4"].map((ur) => ({ ur })) });
  await wait(5);
  await api("PUT", `questions/${changed.id}`, question(803, { text: words("Other words") }));
  const turned = (await api("POST", `questions/${off.id}/state`, { state: "off" })).body;
  assert.equal(turned.updatedAt, (await api("GET", "questions")).body.questions.find((row) => row.id === off.id).updatedAt);

  const seen = [one, two, changed, turned, already, partly, long].map(({ id, updatedAt }) => ({ id, updatedAt })), count = async () => (await app.db.prepare("SELECT COUNT(*) AS n FROM changes").first()).n, before = await count();
  const done = (await approve([...seen, { id: "nothing", updatedAt: 1 }])).body, state = (row) => done.questions.find((other) => other.id === row.id).state;
  assert.deepEqual([done.done, [one, two, changed, off, already, partly, long].map(state)], [3, ["approved", "approved", "waiting", "off", "approved", "waiting", "approved"]]);
  assert.deepEqual([(await approve(seen)).body.done, await count() - before], [0, 3], "again does nothing");
  const lines = (await api("GET", "history")).body.changes.slice(0, 3).map((row) => [row.text, row.admin]);
  assert.deepEqual(lines.sort(), [["Approved a question: Made-up question 801", "First Admin"], ["Approved a question: Made-up question 802", "First Admin"], [`Approved a question: ${"ا".repeat(80)}…`, "First Admin"]]);
  for (const wrong of [undefined, [], "all", [null], [{ id: one.id }], [{ id: 5, updatedAt: 1 }], Array(501).fill(seen[0])]) assert.equal((await approve(wrong)).status, 400);
  for (const path of ["approve", "decline"]) assert.equal((await app.call("POST", `/admin/api/questions/${path}`, { body: { questions: seen } })).status, 401);

  // Disapproving: approved ones need approval again; nothing else changes, nor what changed since it was seen.
  const now = done.questions, at = (row) => { const { id, updatedAt } = now.find((other) => other.id === row.id); return { id, updatedAt }; };
  await wait(5);
  await api("PUT", `questions/${two.id}`, question(802, { lesson: "32.0" }));
  const back = (await api("POST", "questions/decline", { questions: [one, two, changed, off, partly, already].map(at) })).body;
  assert.deepEqual([back.done, [one, two, changed, off, partly, already].map((row) => back.questions.find((other) => other.id === row.id).state)], [2, ["waiting", "approved", "waiting", "off", "waiting", "waiting"]]);
  const text = (await api("GET", "history")).body.changes.slice(0, 2).map((row) => row.text).sort();
  assert.deepEqual(text, ["Disapproved a question: Made-up question 801", "Disapproved a question: Made-up question 805"]);
  assert.equal((await approve([back.questions.find((row) => row.id === one.id)])).body.done, 1, "it can be approved again");
  assert.equal((await api("POST", `questions/${one.id}/state`, { state: "waiting" })).body.state, "waiting");
  assert.equal((await api("GET", "history")).body.changes[0].text, "Disapproved a question: Made-up question 801");
});

test("an Excel import adds and changes questions together, and approves none", async () => {
  const bring = (questions, more) => api("POST", "questions/import", { questions, ...more }), bank = async () => (await api("GET", "questions")).body.questions;
  const approved = (await api("POST", "questions", question(901, { approve: true }))).body, off = (await api("POST", "questions", question(902))).body, moved = (await api("POST", "questions", question(903, { approve: true }))).body;
  const turned = (await api("POST", `questions/${off.id}/state`, { state: "off" })).body;
  await app.db.prepare("UPDATE questions SET asked = 4, answered_right = 3 WHERE id IN (?, ?)").bind(approved.id, moved.id).run();
  const start = await bank(), at = (one, n, more) => ({ row: n, id: one.id, updatedAt: one.updatedAt, ...question(n, more) });

  const wrong = [{ row: 2, ...question(910) }, { row: 3, ...question(911, { options: ["one", "one", "three", "four"].map(words) }) }, { row: 4, ...question(912, { text: words("x".repeat(301)) }) }, at({ id: "nothing", updatedAt: 1 }, 5), { ...at(approved, 6), updatedAt: 1 }];
  const { problems } = (await bring(wrong, { check: true })).body;
  assert.deepEqual(problems.map((one) => one.row), [3, 4, 5, 6]);
  const refused = await bring(wrong);
  assert.deepEqual([refused.status, refused.body.error.message], [400, "Row 3: Two answers are the same. Nothing was imported."]);
  assert.deepEqual(await bank(), start, "a check, or an import with a problem, changes nothing");
  for (const none of [[], undefined, Array(501).fill(question(1))]) assert.equal((await bring(none)).status, 400);

  const file = [{ row: 2, ...question(921), approve: true, state: "approved" }, { row: 3, ...question(920, { lesson: null, text: { en: "It’s \"quoted\"", ur: "سلام" } }) }, at(approved, 930), at(turned, 931), at(moved, 903, { chapter: 7, lesson: "34.0" })];
  const done = (await bring(file)).body, find = (id) => done.questions.find((one) => one.id === id);
  assert.deepEqual([done.added, done.changed, done.questions.length], [2, 3, start.length + 2]);
  assert.deepEqual([find(approved.id), find(turned.id), find(moved.id)].map((one) => [one.state, one.asked, one.right, one.text.en]), [["waiting", 0, 0, "Made-up question 930"], ["off", 0, 0, "Made-up question 931"], ["approved", 4, 3, "Made-up question 903"]]);
  assert.deepEqual([find(moved.id).chapter, find(moved.id).lesson], [7, "34.0"]);
  const added = done.questions.filter((one) => !start.some((other) => other.id === one.id));
  assert.deepEqual(added.map((one) => [one.text, one.lesson, one.correct, one.state, one.languages]), [[words("Made-up question 921"), "31.0", 1, "waiting", ["en", "ur", "roman"]], [{ en: "It’s \"quoted\"", ur: "سلام", roman: "" }, null, 1, "waiting", ["en", "ur"]]]);
  assert.deepEqual((await app.db.prepare("SELECT text FROM changes ORDER BY id DESC LIMIT 5").all()).results.map((one) => one.text).filter((one) => one.includes("from Excel")).length, 5);

  const again = (await bring(file.slice(0, 2))).body;
  assert.deepEqual([again.added, again.changed, again.questions.length], [0, 0, done.questions.length], "sent twice, it adds nothing");
  const large = (await bring(Array.from({ length: 500 }, (_, n) => ({ row: n, ...question(2000 + n) })))).body;
  assert.equal(large.added, 500);
});

test("a round draws only questions that are complete in every allowed language", async () => {
  await app.db.prepare("UPDATE rounds SET state = 'skipped' WHERE state IN ('open', 'locked', 'cancelled')").run();
  await app.db.prepare("DELETE FROM questions").run();
  const inside = (keys, n) => ({ text: Object.fromEntries(keys.map((key) => [key, `${key} question ${n}`])), options: [1, 2, 3, 4].map((o) => Object.fromEntries(keys.map((key) => [key, `${key} ${o}`]))), approve: true });
  const all = (await api("POST", "questions", question(1, inside(["en", "ur", "roman"], 1)))).body, english = (await api("POST", "questions", question(2, inside(["en"], 2)))).body;
  await api("POST", "questions", question(3, { ...inside(["en", "ur", "roman"], 3), approve: false }));

  const made = (await create({ date: day(4), title: "Two languages", languages: ["en", "ur", "roman"], maxQuestions: 5 })).body.round.id, shown = (await change(made, { languages: ["ur", "en"] })).body;
  assert.deepEqual(shown.plan.languages, ["en", "ur"]);
  assert.equal(shown.round.questions, 1);
  assert.deepEqual(shown.approved.sort((a, b) => a.languages.length - b.languages.length), [{ languages: ["en"], n: 1 }, { languages: ["en", "ur", "roman"], n: 1 }]);
  const { round } = await next();
  const counted = async () => (await api("GET", "quizzes")).body.quizzes.find((one) => one.id === made).questions;
  assert.equal(await counted(), 1);
  await change(made, { languages: ["en"] });
  assert.equal(await counted(), 2, "as many as are ready in its languages");
  await change(made, { languages: ["en", "ur"] });
  assert.deepEqual([round.languages, round.questions], [["en", "ur"], 1]);
  assert.ok((await api("GET", "history")).body.changes.some((change) => change.text.startsWith("Changed the allowed languages from English, Urdu, Roman Urdu to English, Urdu, for the quiz of ")));

  const drawn = async (languages) => {
    const round = await app.round({ in: 60, questions: 5, seed: false, languages });
    const row = await app.db.prepare("SELECT state, questions, config FROM rounds WHERE id = ?").bind(round.id).first();
    return { state: row.state, ids: JSON.parse(row.questions ?? "[]").map((one) => one.id).sort(), languages: JSON.parse(row.config).languages };
  };
  assert.deepEqual(await drawn(["en", "ur"]), { state: "locked", ids: [all.id], languages: ["en", "ur"] });
  assert.deepEqual((await drawn(["en"])).ids, [all.id, english.id].sort());
  await api("POST", `questions/${all.id}/state`, { state: "off" });
  assert.equal((await drawn(["roman"])).state, "cancelled", "nothing to ask");

  // Chosen by hand: only questions the quiz can use, 5 to 50 of them.
  const ids = [];
  for (let n = 10; n < 16; n++) ids.push((await api("POST", "questions", question(n, inside(n === 15 ? ["en"] : ["en", "ur"], n)))).body.id);
  const five = ids.slice(0, 5);
  for (const wrong of [[], five.slice(1), [...five.slice(1), five[1]], [...five, 7], "all", [...five, "nothing"], ids, Array.from({ length: 51 }, (_, n) => String(n))]) assert.equal((await change(made, { picked: wrong })).status, 400, JSON.stringify(wrong));
  const chosen = (await change(made, { picked: [...five, five[0]] })).body;
  assert.deepEqual([chosen.plan.picked, chosen.round.questions, await counted()], [five, 5, 5]);
  await api("POST", `questions/${five[0]}/state`, { state: "waiting" });
  assert.deepEqual([(await api("GET", `quizzes/${made}`)).body.round.questions, await counted()], [4, 4]);
  assert.match((await change(made, { title: "Other" })).body.error.message, /^1 of the chosen questions is not approved/);
  for (const from of ["quizzes/new", `quizzes/new?from=${made}`]) assert.equal((await api("GET", from)).body.plan.picked, undefined, "a new quiz draws from the pool");
  const pool = (await change(made, { picked: null })).body;
  assert.deepEqual([pool.plan.picked, pool.round.questions], [undefined, 4]);
  const history = (await api("GET", "history")).body.changes.map((one) => one.text);
  for (const said of ["from ones drawn from the pool to 5 chosen ones", "from 5 chosen ones to ones drawn from the pool"]) assert.ok(history.some((one) => one.startsWith(`Changed the questions ${said}, for the quiz of `)), said);
  assert.ok(!JSON.stringify((await next())).includes(five[1]), "phones are not told which");
  assert.equal((await api("POST", `quizzes/${made}/cancel`)).status, 200);
});

test("players, results, the download and history", async () => {
  const round = await app.round({ in: 4, join: 2, questions: 1 });
  const one = await app.register(round.id, "Maryam"), two = await app.register(round.id, "Yusuf"), three = await app.register(round.id, "Removed");
  const { right, wrong } = await app.key(round.id);
  const list = (await api("GET", "players")).body, find = (name) => list.players.find((player) => player.name === name);
  assert.equal(list.players.length, 3);
  assert.equal((await api("POST", "players/enroll", { roundId: round.id, playerId: find("Maryam").id, enrolled: true })).body.changed, 1);
  await api("POST", "players/enroll", { roundId: round.id, playerId: find("Maryam").id, enrolled: false });
  await api("POST", "players/enroll", { roundId: round.id, playerId: find("Maryam").id, enrolled: true });
  assert.equal((await api("POST", "players/remove", { roundId: round.id, playerId: find("Removed").id })).status, 200);
  assert.equal((await app.call("GET", "/v1/next", { token: one.token })).body.me.enrolled, true);
  assert.equal((await app.call("GET", "/v1/next", { token: three.token })).body.me.registered, false);
  await wait(100);
  assert.equal((await app.db.prepare("SELECT COUNT(*) AS n FROM local_mail WHERE recipient = 'maryam@example.com' AND subject LIKE '%prize round%'").first()).n, 1, "told once");

  await wait(Math.max(0, round.startsAt - 1900 - Date.now()));
  const phones = [await app.connect(round.id, { token: one.token, device: one.device }), await app.connect(round.id, { token: two.token, device: two.device }), await app.connect(round.id, { name: "=1+1 A" }), await app.connect(round.id, { name: "Nobody" })];
  for (const phone of phones) await phone.until("welcome");
  const asked = await phones[0].until("question");
  for (const phone of phones.slice(0, 2)) phone.send({ type: "answer", index: 0, choice: right(await phone.until("question")) });
  phones[2].send({ type: "answer", index: 0, choice: wrong(await phones[2].until("question")) });
  await Promise.all(phones.slice(0, 3).map((phone) => phone.until("accepted").catch(() => assert.fail(`an answer was not taken: ${JSON.stringify(phone.messages.slice(-3))}`))));
  assert.equal((await api("POST", "players/enroll", { roundId: round.id, playerId: find("Yusuf").id, enrolled: true })).body.error.code, "closed", "the list is fixed at the start");
  assert.equal((await api("POST", "players/enroll", { roundId: round.id, playerId: find("Maryam").id, enrolled: false })).body.error.code, "closed", "also for taking someone out");
  assert.equal((await api("POST", "players/enroll-last", { roundId: round.id })).body.error.code, "closed");
  assert.equal((await api("POST", "players/remove", { roundId: round.id, playerId: find("Maryam").id })).body.error.code, "closed");
  assert.equal((await app.call("POST", "/v1/register", { token: one.token, body: { roundId: round.id, cancel: true } })).body.me.enrolled, true, "too late to cancel, so the place is kept");
  assert.equal((await app.call("POST", "/dev/enroll", { body: { email: "yusuf@example.com" } })).body.enrolled, 0);
  const listed = async () => (await api("GET", "quizzes")).body.quizzes.find((one) => one.id === round.id).drawn;
  assert.deepEqual([await listed(), (await api("GET", `quizzes/${round.id}/questions`)).status], [false, 404], "nobody sees what was drawn before the end");
  await phones[0].until("finished");

  // What was drawn stays as it was asked, whatever happens to the bank.
  const bank = (await app.db.prepare("SELECT id, state, text FROM questions").all()).results;
  await app.db.prepare("UPDATE questions SET state = 'off', text = '{\"en\":\"Changed\",\"ur\":\"\",\"roman\":\"\"}'").run();
  const drawn = (await api("GET", `quizzes/${round.id}/questions`)).body;
  await app.db.batch(bank.map((one) => app.db.prepare("UPDATE questions SET state = ?2, text = ?3 WHERE id = ?1").bind(one.id, one.state, one.text)));
  assert.equal(await listed(), true);
  assert.deepEqual([drawn.startsAt, drawn.questions.length, drawn.questions[0].options.length, drawn.questions[0].text], [round.startsAt, 1, 4, asked.text]);
  assert.deepEqual(drawn.questions[0].options[drawn.questions[0].correct], asked.options.find((one) => one.id === right(asked)).text);
  assert.equal((await app.call("GET", `/admin/api/quizzes/${round.id}/questions`)).status, 401);
  assert.equal((await api("GET", "quizzes/none/questions")).status, 404);

  const results = (await api("GET", "results")).body;
  assert.equal(results.round.id, round.id);
  assert.deepEqual(results.results.map((row) => [row.name, row.place, row.email]).sort(), [["=1+1 A", null, null], ["Maryam", 1, "maryam@example.com"], ["Nobody", null, null], ["Yusuf", null, "yusuf@example.com"]]);
  const answers = (await api("GET", `results/${round.id}/${results.results.find((row) => row.place === 1).id}`)).body.answers;
  assert.deepEqual([answers.length, answers[0].right, answers[0].choice], [1, true, answers[0].correct]);
  assert.deepEqual(Object.fromEntries(results.results.map((row) => [row.name, [row.right, row.wrong, row.missed]])), { Maryam: [1, 0, 0], Yusuf: [1, 0, 0], "=1+1 A": [0, 1, 0], Nobody: [0, 0, 1] });
  const csv = await app.call("GET", `/admin/api/results/${round.id}/csv`, { cookie, raw: true }), text = await csv.text();
  assert.match(csv.headers.get("content-disposition"), /attachment; filename="quiz-/);
  assert.match(text, /^\uFEFF?Place,Name,Email,Prize round,/);
  assert.doesNotMatch(text, /enrol|regist/i, "approved, not approved or just playing");
  assert.match(text, /1,Maryam,maryam@example\.com,Approved,iPhone,10,1,0,0,1,/);
  assert.match(text, /Nobody,,Just playing,iPhone,0,0,0,1,1,,0\.0,missed/);
  assert.match(text, /'=1\+1 A/, "not a formula");

  // A reported name, only one that was really shown.
  await app.call("POST", "/v1/report", { body: { roundId: round.id, name: "Maryam", device: id() } });
  await app.call("POST", "/v1/report", { body: { roundId: round.id, name: "Anything else", device: id() } });
  const { reports } = (await api("GET", "players")).body;
  assert.deepEqual(reports.map((report) => report.name), ["Maryam"]);
  await api("POST", `reports/${reports[0].id}`, { action: "hide" });
  assert.equal((await app.call("GET", `/v1/rounds/${round.id}/results`, { token: two.token })).body.winners[0].name, "Player");

  // The last prize round again.
  const again = await app.round({ in: 3600 });
  await app.call("POST", "/v1/register", { token: one.token, body: { roundId: again.id, name: "Maryam", device: one.device, platform: "ios" } });
  await app.call("POST", "/v1/register", { token: two.token, body: { roundId: again.id, name: "Yusuf", device: two.device, platform: "ios" } });
  assert.equal((await api("GET", "players")).body.last, 1);
  assert.equal((await api("POST", "players/enroll-last", { roundId: again.id })).body.changed, 1);

  // Deleting a player takes the email out of the results and the history.
  await app.call("DELETE", "/v1/player", { token: one.token });
  const past = (await api("GET", "history")).body;
  const { quizzes } = (await api("GET", "quizzes")).body, quiz = (one) => quizzes.find((row) => row.id === one.id);
  assert.deepEqual([quiz(round).state, quiz(round).players, quiz(round).questions, quiz(round).winners], ["finished", 4, 1, [{ place: 1, name: "Deleted player", points: 10 }]]);
  assert.deepEqual([quiz(again).state, quiz(again).registered, quiz(again).winners], ["planned", 1, []]);
  // Enrolled and played, and how many of them are in the prize pool. After 30 days nobody knows the parts.
  const parts = (one) => [one.registered, one.approved, one.players, one.prizePlayers], at = async () => parts((await api("GET", "quizzes")).body.quizzes.find((row) => row.id === round.id));
  const { n: played } = await app.db.prepare("SELECT COUNT(*) AS n FROM results WHERE round_id = ?").bind(round.id).first(), { n: prize } = await app.db.prepare("SELECT COUNT(*) AS n FROM results WHERE round_id = ? AND enrolled = 1").bind(round.id).first();
  const { n: on } = await app.db.prepare("SELECT COUNT(*) AS n FROM registrations WHERE round_id = ?").bind(round.id).first(), { n: approved } = await app.db.prepare("SELECT COUNT(*) AS n FROM registrations WHERE round_id = ? AND enrolled = 1").bind(round.id).first();
  assert.ok(prize > 0 && prize < played, "some of both");
  assert.deepEqual(await at(), [on, approved, played, prize]);
  await app.db.prepare("UPDATE rounds SET starts_at = starts_at - ? WHERE id = ?").bind(31 * 86_400_000, round.id).run();
  assert.deepEqual(await at(), [null, null, played, null]);
  await app.db.prepare("UPDATE rounds SET starts_at = starts_at + ? WHERE id = ?").bind(31 * 86_400_000, round.id).run();
  assert.ok(quizzes.some((row) => row.state === "cancelled") && quizzes.some((row) => row.state === "skipped"), "every quiz, also those not held");
  assert.deepEqual(quizzes.map((row) => row.startsAt), quizzes.map((row) => row.startsAt).sort((a, b) => b - a));
  assert.ok(past.changes.some((change) => change.text === "Approved a player for the prize round" && change.admin === "First Admin"));
  assert.ok(!JSON.stringify([past, quizzes]).includes("maryam@example.com"));
});

test("players: the list of any quiz, also one that has ended, for as long as it has people", async () => {
  const past = await app.db.prepare("SELECT id FROM rounds WHERE state = 'finished' AND EXISTS (SELECT 1 FROM registrations WHERE round_id = rounds.id) ORDER BY starts_at DESC").first();
  const quiz = (await create({ date: day(50), title: "Later quiz" })).body.round;
  const shown = (await api("GET", `players?round=${past.id}`)).body;
  assert.deepEqual([shown.round.id, shown.round.open], [past.id, false]);
  assert.deepEqual(shown.players.map((one) => one.name), ["Yusuf"], "Maryam deleted the account");
  assert.deepEqual(["finished", "planned"], [past.id, quiz.id].map((key) => shown.rounds.find((one) => one.id === key).state));
  const next = (await api("GET", "players")).body;
  const { id: soonest } = await app.db.prepare("SELECT id FROM rounds WHERE state IN ('open', 'locked') ORDER BY starts_at").first();
  assert.deepEqual([next.round.id, next.rounds[0].id], [soonest, soonest], "without a choice, the next quiz");

  await api("POST", `quizzes/${quiz.id}/cancel`);
  const empty = (await api("GET", `players?round=${quiz.id}`)).body;
  assert.deepEqual([empty.round.id, empty.round.open, empty.rounds.at(-1).id], [quiz.id, false, quiz.id], "one that nobody enrolled for can still be opened");
  assert.ok(!(await api("GET", `players?round=${past.id}`)).body.rounds.some((one) => one.id === quiz.id));
});

test("with 0 points nobody has a place: for the player, on the Results page and in the download", async () => {
  /** Two enrolled players; the first answers right only if told to, the second always wrong. */
  const play = async (win) => {
    const round = await app.round({ in: 3, join: 2, questions: 1 });
    const players = [await app.register(round.id, "Idris", { email: "idris@example.com", enroll: true }), await app.register(round.id, "Salma", { email: "salma@example.com", enroll: true })];
    await wait(Math.max(0, round.startsAt - 1700 - Date.now()));
    const phones = await Promise.all(players.map(({ token, device }) => app.connect(round.id, { token, device })));
    const asked = await phones[0].until("question"), key = await app.key(round.id);
    phones[0].send({ type: "answer", index: 0, choice: win ? key.right(asked) : key.wrong(asked) });
    phones[1].send({ type: "answer", index: 0, choice: key.wrong(await phones[1].until("question")) });
    await phones[0].until("finished");
    const seen = await Promise.all(players.map(async ({ token }) => (await app.call("GET", `/v1/rounds/${round.id}/results`, { token })).body));
    const listed = (await api("GET", `results?round=${round.id}`)).body.results.map((row) => [row.name, row.place]).sort();
    const file = await (await app.call("GET", `/admin/api/results/${round.id}/csv`, { cookie, raw: true })).text();
    return { winners: seen[0].winners, prize: seen[0].prizePlayers, places: seen.map(({ me }) => [me.enrolled, me.points, me.place]), listed, file: file.replace("\uFEFF", "").trim().split("\r\n").slice(1).map((line) => line.split(",").slice(0, 2)).sort() };
  };
  assert.deepEqual(await play(false), { winners: [], prize: 2, places: [[true, 0, null], [true, 0, null]], listed: [["Idris", null], ["Salma", null]], file: [["", "Idris"], ["", "Salma"]] });
  const { points, ...won } = await play(true).then((all) => ({ ...all, points: all.places[0][1] }));
  assert.ok(points > 0);
  assert.deepEqual(won, { winners: [{ place: 1, name: "Idris", points, prize: true }], prize: 2, places: [[true, points, 1], [true, 0, null]], listed: [["Idris", 1], ["Salma", null]], file: [["", "Salma"], ["1", "Idris"]] });
});

test("an admin sees a quiz live: joining, each question, and the end", async () => {
  const round = await app.round({ in: 4, join: 2.5, questions: 3, answer: 1 }), live = async () => (await api("GET", `quizzes/${round.id}/live`)).body;
  const early = await live();
  assert.deepEqual([early.phase, early.joined, early.total], ["waiting", 0, 3]);
  const listed = async () => (await api("GET", "quizzes")).body.quizzes.find((one) => one.id === round.id).live;
  assert.equal(await listed(), false);
  const [ana, bo] = [await app.register(round.id, "Ana", { enroll: true }), await app.register(round.id, "Bo", { enroll: true })];
  await app.register(round.id, "Absent");
  const { right, wrong } = await app.key(round.id);

  await wait(Math.max(0, round.startsAt - 2400 - Date.now()));
  const phones = { ana: await app.connect(round.id, { token: ana.token, device: ana.device }) };
  await phones.ana.until("welcome");
  phones.bo = await app.connect(round.id, { token: bo.token, device: bo.device, platform: "android" });
  await phones.bo.until("welcome");
  phones.guest = await app.connect(round.id, { name: "Guest" });
  await phones.guest.until("welcome");
  const joining = await live();
  assert.deepEqual([joining.phase, joining.joined, joining.inPool, joining.ios, joining.registered, joining.missing, joining.connected], ["joining", 3, 2, 2, 3, 1, 3]);
  assert.deepEqual(joining.latest, [{ name: "Guest", inPool: false }, { name: "Bo", inPool: true }, { name: "Ana", inPool: true }]);
  assert.equal(joining.arrivals.reduce((sum, one) => sum + one, 0), 3);
  assert.equal(await listed(), true);
  const shownNow = (await api("GET", `quizzes/${round.id}`)).body.round;
  assert.ok(shownNow.joinsAt <= Date.now());
  assert.equal(shownNow.title, (await api("GET", "quizzes")).body.quizzes.find((one) => one.id === round.id).title, "the title it has in the list");

  // Who answers what, at each question: true is right. Bo is slower, and the guest misses the second.
  const plan = [{ ana: true, bo: false, guest: true }, { ana: false, bo: true }, { ana: false, bo: true, guest: false }], seen = [];
  for (const [index, does] of plan.entries()) {
    const asked = Object.fromEntries(await Promise.all(Object.entries(phones).map(async ([name, phone]) => [name, await phone.until("question", (one) => one.index === index)])));
    const before = await live();
    assert.deepEqual([before.phase, before.index, before.answered, before.closed.length], ["question", index, 0, index]);
    for (const [name, well] of Object.entries(does)) {
      // The other way first, and then changed: only the last one is counted, and as one answer.
      for (const choice of [(well ? wrong : right)(asked[name]), (well ? right : wrong)(asked[name])]) {
        phones[name].send({ type: "answer", index, choice });
        await phones[name].until("accepted", (one) => one.index === index && one.choice === choice);
      }
    }
    const open = await live();
    assert.deepEqual([open.answered, open.closed, open.top], [Object.keys(does).length, before.closed, before.top], "nothing about the open question but how many answered");
    if (index === 1) phones.guest.close();
    if (index === 1) phones.guest = await app.connect(round.id, { key: (await phones.guest.until("welcome")).key });
    await phones.ana.until("closed", (one) => one.index === index);
    seen.push(await live());
    assert.ok(!/"text"|"options"|"correct"|hardest/.test(JSON.stringify([before, open, seen.at(-1)])), "no questions before the end");
  }
  assert.deepEqual(seen.map((one) => one.phase), ["pause", "pause", "pause"]);
  assert.deepEqual(seen[2].closed, [{ right: 2, wrong: 1, asked: 3 }, { right: 1, wrong: 1, asked: 3 }, { right: 1, wrong: 2, asked: 3 }]);
  const places = (one) => one.top.map(({ name, place, points, was }) => [name, place, points, was]);
  assert.deepEqual(places(seen[0]), [["Ana", 1, 10, null]], "the guest is not in the prize pool");
  assert.deepEqual(places(seen[2]), [["Bo", 1, 20, seen[1].top.find((one) => one.name === "Bo").place], ["Ana", 2, 10, seen[1].top.find((one) => one.name === "Ana").place]]);
  assert.deepEqual([seen[0].news.leader, seen[0].news.allRight, seen[2].news.allRight, seen[2].news.fastest.name], ["Ana", 2, 0, "Bo"]);

  await phones.ana.until("finished");
  const end = await live(), results = (await api("GET", `results?round=${round.id}`)).body.results;
  assert.deepEqual([end.phase, end.joined, end.stayed], ["done", 3, 3]);
  assert.deepEqual(end.top.map((one) => [one.name, one.place, one.points]), results.filter((one) => one.place).map((one) => [one.name, one.place, one.points]), "the same places as in the results");
  // Everyone has an order of their own, so all three may have had the same question right, and that one is not listed.
  assert.ok(end.hardest.length === 3 || end.hardest.length === 2, `${end.hardest.length} listed`);
  assert.equal(end.hardest.reduce((sum, one) => sum + one.right, 0) + 3 * (3 - end.hardest.length), 4);
  assert.ok(end.hardest[0].right <= end.hardest.at(-1).right && end.hardest[0].text.en);
  assert.equal(await listed(), false);

  // A day later it is gone, also for a quiz that was never held.
  await app.db.prepare("UPDATE rounds SET ends_at = ? WHERE id = ?").bind(Date.now() - 86_400_000, round.id).run();
  for (const id of [round.id, "none", (await app.round({ in: 3600 })).id]) assert.equal((await api("GET", `quizzes/${id}/live`)).status, 404);
});

test("an admin sees a quiz live that people join late: every share is of those who got the question", async () => {
  const round = await app.round({ in: 1, join: 1, questions: 3, answer: 2 }), live = async () => (await api("GET", `quizzes/${round.id}/live`)).body;
  const { right } = await app.key(round.id);
  await wait(round.startsAt + 300 - Date.now());
  const first = await app.connect(round.id, { name: "First" });
  assert.equal((await first.until("welcome")).first, 1);
  const alone = await live();
  assert.deepEqual([alone.phase, alone.joined, alone.asked, alone.closed], ["question", 1, 0, []]);

  const asked = await first.until("question", (one) => one.index === 1), second = await app.connect(round.id, { name: "Second" });
  assert.equal((await second.until("welcome")).first, 2);
  first.send({ type: "answer", index: 1, choice: right(asked) });
  await first.until("accepted");
  const open = await live();
  assert.deepEqual([open.joined, open.asked, open.answered, open.closed], [2, 1, 1, [{ right: 0, wrong: 0, asked: 0 }]]);

  await first.until("finished");
  const end = await live();
  assert.deepEqual(end.closed, [{ right: 0, wrong: 0, asked: 0 }, { right: 1, wrong: 0, asked: 1 }, { right: 0, wrong: 0, asked: 2 }]);
  assert.deepEqual([end.hardest.reduce((sum, one) => sum + one.asked - one.right, 0), end.hardest.every((one) => one.right < one.asked)], [2, true]);
});

test("the players of a quiz include those with a name only, unless the same phone enrolled with an email", async () => {
  const at = Date.now() + 86_400_000, add = (device, name) => app.db.prepare("INSERT INTO named VALUES ('named-round', ?, ?, 'ios', 1)").bind(device, name).run();
  await app.db.prepare("INSERT INTO rounds (id, starts_at, state, plan, created_at) SELECT 'named-round', ?, 'open', plan, 1 FROM rounds WHERE plan IS NOT NULL LIMIT 1").bind(at).run();
  await add("d1", "Sara");
  await add("d2", "Hamza");
  await app.db.prepare("INSERT INTO players VALUES ('named-player', 'hamza-n@example.com', 'Hamza', 0, 0)").run();
  await app.db.prepare("INSERT INTO registrations (round_id, player_id, device, platform, registered_at) VALUES ('named-round', 'named-player', 'd2', 'ios', 0)").run();
  const { body } = await api("GET", "players?round=named-round");
  assert.deepEqual([body.players.map((one) => one.name), body.named], [["Hamza"], [{ name: "Sara", platform: "ios", at: 1 }]]);
  // The numbers agree with that list. Hamza, on one phone both ways, counts once, and a name only is never in the prize pool.
  const listed = async () => (await api("GET", "quizzes")).body.quizzes.find((one) => one.id === "named-round");
  const { registered, named, approved } = await listed(), { round } = (await api("GET", "quizzes/named-round")).body;
  assert.deepEqual([registered, named, approved], [1, 1, 0]);
  assert.deepEqual([round.registered, round.named, round.enrolled], [1, 1, 0]);
  // After 30 days nobody knows either number.
  await app.db.prepare("UPDATE rounds SET starts_at = ? WHERE id = 'named-round'").bind(at - 40 * 86_400_000).run();
  const old = await listed();
  assert.deepEqual([old.registered, old.named], [null, null]);
  await app.db.prepare("UPDATE rounds SET starts_at = ? WHERE id = 'named-round'").bind(at).run();
});

test("signing out ends the session", async () => {
  await api("POST", "signout");
  assert.equal((await api("GET", "me")).status, 401);
});
