// The clock of a live round, with a made-up time, so that an alarm can come late, twice, or never.
import assert from "node:assert/strict";
import { build } from "esbuild";
import { randomUUID } from "node:crypto";
import { DatabaseSync } from "node:sqlite";
import { test } from "node:test";
import { fileURLToPath } from "node:url";

const stub = { name: "stub", setup(it) {
  it.onResolve({ filter: /^cloudflare:workers$/ }, () => ({ path: "workers", namespace: "stub" }));
  it.onLoad({ filter: /.*/, namespace: "stub" }, () => ({ contents: "export class DurableObject { constructor(ctx, env) { this.ctx = ctx; this.env = env; } }" }));
} };
const { outputFiles } = await build({ entryPoints: [fileURLToPath(new URL("../src/room.ts", import.meta.url))], bundle: true, format: "esm", write: false, plugins: [stub] });
globalThis.WebSocketRequestResponsePair = class {};
const { Room } = await import(`data:text/javascript;base64,${Buffer.from(outputFiles[0].text).toString("base64")}`);

const START = 1_000_000, NAMES = ["Maryam", "Yusuf"];

/** A round of two questions of 10 seconds, with two phones. `alarms` is "on time", "never", or how late in milliseconds. */
async function world(t, alarms) {
  t.mock.timers.enable({ apis: ["setTimeout", "Date"], now: START - 30_000 });
  const db = new DatabaseSync(":memory:"), sockets = [], saved = [], waiting = [];
  const it = { enrolled: ["Maryam"], reads: 0, failures: 0, alarmAt: null, alarms, saved, held: null };
  const storage = {
    sql: { exec: (sql, ...values) => {
      const statement = db.prepare(sql), rows = /^\s*(SELECT|PRAGMA)/i.test(sql) ? statement.all(...values) : (statement.run(...values), []);
      return { toArray: () => rows, [Symbol.iterator]: () => rows[Symbol.iterator]() };
    } },
    setAlarm: async (at) => { it.alarmAt = at; }, getAlarm: async () => it.alarmAt,
    deleteAll: async () => { it.deleted = true; for (const table of ["state", "entries", "answers"]) db.exec(`DELETE FROM ${table}`); },
  };
  const ctx = { storage, getWebSockets: () => sockets, acceptWebSocket() {}, setWebSocketAutoResponse() {}, waitUntil: (work) => { waiting.push(work); } };
  const DB = {
    prepare: (sql) => ({ bind: (...values) => ({
      sql, values,
      all: async () => {
        assert.match(sql, /enrolled = 1/);
        it.reads++;
        it.readAt = Date.now();
        if (it.held) await it.held;
        if (it.failures-- > 0) throw new Error("the database is away");
        return { results: it.enrolled.map((name) => ({ player_id: name })) };
      },
    }) }),
    batch: async (statements) => { saved.push(JSON.parse(statements[0].values[1])); },
  };
  const config = { title: "Quiz", questions: 2, answerSeconds: 10, joinSeconds: 60, points: 10, maxPlayers: 10, languages: ["en"] };
  const questions = [1, 2].map((n) => ({ id: `q${n}`, chapter: 1, lesson: null, text: { en: `Question ${n}` }, options: ["1", "2", "3", "4"].map((id) => ({ id, text: { en: id } })), correct: "1" }));

  // The object as it is just before the start, with both phones in.
  it.restart = () => { t.mock.timers.setTime(Date.now()); if (it.room) clearTimeout(it.room.timer); it.room = new Room(ctx, { DB }); };
  it.restart();
  for (const name of NAMES) {
    const phone = { name, got: [], send: (text) => phone.got.push({ ...JSON.parse(text), now: Date.now() }), close() {}, attached: name, deserializeAttachment: () => phone.attached, serializeAttachment(id) { phone.attached = id; } };
    sockets.push(phone);
    it.room.keepEntry({ id: name, keyHash: name, playerId: name, device: randomUUID(), name, platform: "ios", registered: true, enrolled: false, first: 0 });
  }
  it.room.keep({ id: "round", phase: "ready", startsAt: START, config, questions, index: -1, opensAt: 0, closesAt: 0, until: 0, opened: true });
  await storage.setAlarm(START);
  it.restart();

  const settle = async () => { for (let n = 0; n < 20; n++) await new Promise((resolve) => setImmediate(resolve)); };
  const ring = async () => {
    it.alarmAt = null;
    // As Cloudflare does: tried again after 2 seconds.
    try { await it.room.alarm(); } catch { it.alarmAt = Date.now() + 2000; }
  };
  it.ring = ring;
  /** Moves the time on in steps of 100 ms, ringing the alarm when it is due, or later. */
  it.go = async (ms, each) => {
    for (const end = Date.now() + ms; Date.now() < end;) {
      t.mock.timers.tick(100);
      await settle();
      if (it.alarms !== "never" && it.alarmAt !== null && Date.now() >= it.alarmAt + (it.alarms === "on time" ? 0 : it.alarms)) { void ring(); await settle(); }
      await each?.();
    }
  };
  it.phones = sockets;
  it.answer = (index, choices) => sockets.forEach((phone, n) => it.room.webSocketMessage(phone, JSON.stringify({ type: "answer", index, choice: choices[n] })));
  it.seen = (phone = sockets[0]) => phone.got.filter((one) => one.type !== "accepted").map((one) => [one.type, one.index ?? null, one.now - START]);
  return it;
}

const WHOLE = [["next", 0, -2000], ["question", 0, 0], ["closed", 0, 10_500], ["next", 1, 10_500], ["question", 1, 12_000], ["closed", 1, 22_500], ["finished", null, 24_000]];

for (const [name, alarms] of [["alarms on time", "on time"], ["alarms 5 seconds late", 5000], ["alarms 200 ms late, while the timer has just worked", 200], ["no alarm at all", "never"]]) {
  test(`every question opens and closes once, on time: ${name}`, async (t) => {
    const it = await world(t, alarms);
    await it.go(31_000);
    await it.go(9_000);
    await it.answer(0, ["1", "2"]);
    await it.go(20_000);
    for (const phone of it.phones) assert.deepEqual(it.seen(phone), WHOLE);
    assert.equal(it.saved.length, 1, "saved once");
    assert.deepEqual(it.saved[0].map((row) => [row.right, row.missed]), [[1, 1], [0, 1]]);
    assert.ok(!it.deleted);
    assert.equal(it.room.state.phase, "done");
  });
}

test("the alarm and the timer in the same moment, in either order, move the round on once", async (t) => {
  const it = await world(t, "never");
  await it.go(30_000);
  for (let n = 0; n < 5; n++) await Promise.all([it.ring(), it.ring()]);
  assert.deepEqual(it.seen(), WHOLE.slice(0, 2));
  await it.go(9_000);
  await it.answer(0, ["1", "1"]);
  await it.go(1_500, () => it.ring());
  await it.go(20_000, () => it.ring());
  assert.deepEqual(it.seen(), WHOLE);
  assert.equal(it.saved.length, 1);
  assert.ok(!it.deleted, "an alarm just after the end does not delete the round");
  assert.equal(it.alarmAt, START + 24_000 + 24 * 3600_000);
  it.phones.length = 0;
  t.mock.timers.setTime(it.alarmAt);
  await it.ring();
  assert.ok(it.deleted, "a day later it does");
});

test("a restart in the middle goes on, with the timer or by the alarm alone", async (t) => {
  const it = await world(t, "on time");
  await it.go(33_000);
  await it.answer(0, ["1", "2"]);
  it.restart();
  clearTimeout(it.room.timer); // only the alarm is left for this step
  await it.go(8_000);
  assert.deepEqual(it.seen(), WHOLE.slice(0, 4));
  it.alarms = "never"; // and now only the timer, after another restart
  it.restart();
  await it.go(20_000);
  assert.deepEqual(it.seen(), WHOLE);
  assert.deepEqual(it.saved[0].map((row) => [row.name, row.right, row.missed]), [["Maryam", 1, 1], ["Yusuf", 0, 1]]);
});

test("the first question does not wait for the database, and the prize list is read after the last one", async (t) => {
  const it = await world(t, "on time");
  it.failures = 3;
  await it.go(30_000);
  assert.deepEqual(it.seen(), WHOLE.slice(0, 2));
  await it.go(23_000, () => assert.equal(it.reads, 0));
  await it.go(12_000);
  assert.ok(it.readAt >= START + 24_000 && it.reads === 4, `tried until it worked: ${it.reads}`);
  assert.equal(it.saved.length, 1);
  assert.deepEqual(it.seen().at(-1).slice(0, 2), ["finished", null]);
  assert.equal(it.phones[0].got.filter((one) => one.type === "finished").length, 1);
});

test("an answer sent again counts once, with its first time; the last change counts, with its own; and every answer gets a reply", async (t) => {
  const it = await world(t, "on time"), [phone] = it.phones;
  const send = async (index, choice) => { const before = phone.got.length; await it.room.webSocketMessage(phone, JSON.stringify({ type: "answer", index, choice })); return phone.got.slice(before).map((one) => [one.type, one.index, one.choice]); };
  assert.deepEqual(await send(0, "1"), [["late", 0, undefined]], "before the first question");
  await it.go(32_000);
  assert.deepEqual(await send(0, "9"), [["late", 0, undefined]], "a choice that is not there");
  assert.deepEqual(await send(1, "1"), [["late", 1, undefined]], "a question that has not opened");
  assert.deepEqual(await send(7, "1"), [["late", 7, undefined]]);
  assert.deepEqual(await send(-1, "1"), [["late", -1, undefined]]);
  assert.deepEqual(await send(0, "1"), [["accepted", 0, "1"]], "none of those used up the answer");
  await it.go(1_500);
  assert.deepEqual(await send(0, "1"), [["accepted", 0, "1"]]);
  it.restart();
  await it.go(1_500);
  assert.deepEqual(await send(0, "2"), [["accepted", 0, "2"]], "changed");
  assert.deepEqual(await send(0, "9"), [["accepted", 0, "2"]], "a choice that is not there takes nothing away");
  await it.go(1_000);
  assert.deepEqual(await send(0, "1"), [["accepted", 0, "1"]], "and back");
  await it.go(500);
  assert.deepEqual(await send(0, "1"), [["accepted", 0, "1"]]);
  await it.go(5_500); // the question has closed
  assert.deepEqual(await send(0, "1"), [["accepted", 0, "1"]], "still confirmed after closing");
  assert.deepEqual(await send(0, "2"), [["accepted", 0, "1"]], "and locked");
  await it.go(15_000);
  assert.deepEqual(it.saved[0][0].answers, [["1", 6000], null]);
  assert.deepEqual([it.saved[0][0].right, it.saved[0][0].ms], [1, 6000]);
});

test("what a replaced connection still says does not change an answer back", async (t) => {
  const it = await world(t, "on time"), [old] = it.phones, say = (phone, choice) => it.room.webSocketMessage(phone, JSON.stringify({ type: "answer", index: 0, choice }));
  await it.go(32_000);
  await say(old, "1");
  const back = { got: [], send: (text) => back.got.push(JSON.parse(text)), close() {}, attached: null, deserializeAttachment: () => back.attached, serializeAttachment(id) { back.attached = id; } };
  it.room.welcome(back, it.room.entries.get(NAMES[0]), "key");
  assert.equal(back.got.find((one) => one.type === "question").yourChoice, "1");
  it.phones.unshift(back); // the old one is still in the list, after it
  it.restart();
  await say(back, "2");
  await say(old, "1");
  assert.deepEqual([back.got.at(-1).type, back.got.at(-1).choice], ["accepted", "2"]);
  await it.go(10_000);
  assert.deepEqual([back.got.find((one) => one.type === "closed").yourChoice], ["2"]);
});

/** Only the alarm or an answer can move the round on now: its timer never comes. */
const noTimer = (it) => { it.alarms = "never"; clearTimeout(it.room.timer); };

test("the coming question is sent ahead with the times it will have, and never before the one before has closed for answers", async (t) => {
  const it = await world(t, "on time"), [phone] = it.phones, of = (type, index) => phone.got.find((one) => one.type === type && one.index === index);
  await it.go(27_900);
  assert.deepEqual(it.seen(), [], "the first not earlier than 2 seconds before the start");
  await it.go(12_500);
  assert.equal(of("next", 1), undefined, "10.4 seconds in, a late answer is still taken");
  await it.room.webSocketMessage(phone, JSON.stringify({ type: "answer", index: 0, choice: "1" }));
  assert.equal(phone.got.at(-1).type, "accepted");
  await it.go(20_000);
  assert.deepEqual(it.seen(), WHOLE, "and none after the last question");
  for (const index of [0, 1]) {
    const { type: _, serverTime: _a, now: _b, ...ahead } = of("next", index), { type: _c, serverTime: _d, now: _e, yourChoice, ...asked } = of("question", index);
    assert.deepEqual([ahead, yourChoice], [asked, null]);
  }
});

for (const index of [0, 1]) test(`an answer opens question ${index + 1} when its time is here and the clock is late`, async (t) => {
  const it = await world(t, "on time"), [phone, other] = it.phones, opensAt = START + index * 12_000;
  const send = async (one, choice) => { const from = one.got.length; await it.room.webSocketMessage(one, JSON.stringify({ type: "answer", index, choice })); return one.got.slice(from).map((message) => [message.type, message.index, message.opensAt ?? null]); };
  await it.go(opensAt - 1000 - Date.now());
  noTimer(it);
  await it.go(900);
  assert.deepEqual(await send(phone, "2"), [["late", index, null]], "too early");
  t.mock.timers.setTime(opensAt);
  assert.deepEqual(await send(phone, "1"), [["question", index, opensAt], ["accepted", index, null]], "at the very moment, and the early one was not used up");
  assert.deepEqual([other.got.at(-1).type, other.got.at(-1).opensAt, other.got.at(-1).closesAt], ["question", opensAt, opensAt + 10_000], "everyone gets it, with the times from before");
  t.mock.timers.setTime(opensAt + 700);
  assert.deepEqual(await send(other, "1"), [["accepted", index, null]]);
  await it.ring(); // the alarm that was late
  it.alarms = "on time";
  await it.go(40_000);
  assert.deepEqual(it.seen(other), WHOLE, "nothing comes twice, and everything after it is on time");
  assert.deepEqual(it.saved[0].map((row) => row.answers[index]), [["1", 0], ["1", 700]]);
});

test("after a stop longer than the question, an answer does not open it with no time left: it opens with its full time", async (t) => {
  const it = await world(t, "on time"), [phone] = it.phones;
  await it.go(41_000);
  noTimer(it);
  t.mock.timers.setTime(START + 12_000 + 10_501);
  await it.room.webSocketMessage(phone, JSON.stringify({ type: "answer", index: 1, choice: "1" }));
  assert.deepEqual([phone.got.at(-1).type, it.room.state.phase], ["late", "pause"]);
  await it.ring();
  assert.deepEqual([phone.got.at(-1).type, phone.got.at(-1).opensAt], ["question", START + 22_501]);
  await it.room.webSocketMessage(phone, JSON.stringify({ type: "answer", index: 1, choice: "1" }));
  assert.equal(phone.got.at(-1).type, "accepted", "the late one was not used up");
});

test("joining or coming back while the next question is on its way", async (t) => {
  const it = await world(t, "on time"), [phone] = it.phones;
  const back = () => { const from = phone.got.length; it.room.welcome(phone, it.room.entries.get(phone.name), "key"); return phone.got.slice(from).map((one) => [one.type, one.index ?? null]); };
  await it.go(27_000);
  assert.deepEqual(back(), [["welcome", null]]);
  await it.go(1_500);
  assert.deepEqual(back(), [["welcome", null], ["next", 0]], "in the last 2 seconds");
  it.restart();
  assert.deepEqual(back(), [["welcome", null], ["next", 0]]);
  await it.go(5_000);
  assert.deepEqual(back(), [["welcome", null], ["question", 0]], "nothing ahead while a question is open");
  await it.go(7_500);
  // A restart in the pause: the phone gets where the round is, and the round goes on by itself.
  it.restart();
  assert.deepEqual(back(), [["welcome", null], ["question", 0], ["closed", 0], ["next", 1]]);
  await it.go(12_000);
  assert.deepEqual(back(), [["welcome", null], ["question", 1], ["closed", 1]], "nothing after the last one");
  await it.go(5_000);
  assert.deepEqual(it.seen(it.phones[1]), WHOLE, "the other phone got everything once");
});

test("places go to who was enrolled by the start, also after they had joined", async (t) => {
  const it = await world(t, "on time");
  it.enrolled = ["Yusuf"]; // both had joined as not enrolled
  await it.go(31_000);
  await it.answer(0, ["1", "1"]);
  await it.go(25_000);
  assert.deepEqual(it.saved[0].map((row) => [row.name, row.enrolled, row.place, row.points]), [["Maryam", 0, null, 10], ["Yusuf", 1, 1, 10]]);
});

test("approving from the auto-approve list when joining opens never holds up the clock, even when it fails", async (t) => {
  const it = await world(t, "never"), { DB } = it.room.env, batch = DB.batch, asked = [];
  DB.batch = async (statements) => {
    if (!statements[0].sql.includes("auto_approve")) return batch(statements);
    asked.push([statements[0].values[2], Date.now() - START]);
    throw new Error("the database is away");
  };
  t.mock.method(console, "error", () => {});
  it.room.keep({ ...it.room.state, startsAt: START + 60_000, opened: false });
  await it.go(29_000);
  assert.deepEqual(asked, [], "not before joining opens");
  await it.go(61_000);
  await it.go(26_000);
  assert.deepEqual(asked, [["round", 0]], "once, for this round");
  assert.deepEqual(it.seen(), WHOLE.map(([type, index, at]) => [type, index, at + 60_000]));
});

test("a slow save is not started twice, and cancelling meanwhile wins", async (t) => {
  const it = await world(t, "on time");
  let release;
  it.held = new Promise((resolve) => { release = resolve; });
  await it.go(56_000, () => (Date.now() >= START + 24_000 ? void it.ring() : null));
  assert.equal(it.reads, 1);
  await it.room.cancel();
  release();
  await it.go(500);
  assert.equal(it.saved.length, 0);
  assert.equal(it.room.state.phase, "cancelled");
  assert.ok(!it.phones[0].got.some((one) => one.type === "finished"));
});
