import assert from "node:assert/strict";
import { describe, test } from "node:test";
import { id, start, wait } from "./harness.mjs";

/** Only one test round runs on a server at a time, so each test has its own, and they run side by side. */
const live = (name, work) => test(name, async () => {
  const app = await start();
  try { await work(app); } finally { await app.stop(); }
});

describe("live rounds", { concurrency: 4 }, () => {
live("when a round ends and no other is planned, there is no round, and its results stay", async (app) => {
  const round = await app.round({ in: 3, join: 2, questions: 1 }), next = async () => (await app.call("GET", "/v1/next")).body;
  await wait(round.startsAt - 1800 - Date.now());
  const phone = await app.connect(round.id, { name: "Omar" });
  await phone.until("finished");
  let now = await next();
  assert.deepEqual([now.on, now.round, now.following, now.lastResults, now.lastResultsStartsAt], [true, null, null, round.id, round.startsAt]);
  await app.round({ in: 3600 });
  await app.call("POST", "/dev/none", { body: {} });
  now = await next();
  assert.deepEqual([now.on, now.round, now.lastResults], [true, null, round.id]);
  await app.call("POST", "/dev/none", { body: { results: false } });
  now = await next();
  assert.deepEqual([now.on, now.round, now.lastResults, now.lastResultsStartsAt], [true, null, null, null]);
});

live("a whole round: enrolled players take the places, a better player who is not enrolled takes none", async (app) => {
  const round = await app.round({ in: 4, join: 2 });
  const maryam = await app.register(round.id, "Maryam", { enroll: true }), yusuf = await app.register(round.id, "Yusuf", { enroll: true, platform: "android" });
  const bilal = await app.register(round.id, "Bilal");

  const { right, wrong } = await app.key(round.id);
  const early = await app.connect(round.id, { name: "Early" });
  assert.equal((await early.until("error")).code, "not_open");

  let next = (await app.call("GET", "/v1/next", { token: maryam.token })).body;
  assert.equal(next.round.id, round.id);
  assert.equal(next.round.state, "open");
  assert.equal(next.round.joined, 0);
  assert.deepEqual(next.me, { name: "Maryam", email: "maryam@example.com", registered: true, enrolled: true, followingRegistered: false, invited: false, approvesAt: null, rounds: [{ id: round.id, title: "Daura Live Quiz", startsAt: round.startsAt, joinOpensAt: round.startsAt - 2000, enrolled: true, approvesAt: null }] });
  assert.equal(next.following, null);

  await wait(next.round.joinOpensAt - Date.now() + 60);
  assert.equal((await app.call("GET", "/v1/next")).body.round.state, "joining");
  const join = (player) => app.connect(round.id, { token: player.token, device: player.device, platform: player.platform });
  const phones = { maryam: await join(maryam), yusuf: await join(yusuf), bilal: await join(bilal), omar: await app.connect(round.id, { name: "Omar" }) };
  const welcome = await phones.maryam.until("welcome");
  assert.deepEqual(welcome.me, { name: "Maryam", registered: true, enrolled: true });
  assert.equal(welcome.total, 2);
  assert.deepEqual(welcome.languages, ["en", "ur", "roman"]);
  assert.equal(welcome.startsAt, round.startsAt);
  const omar = await phones.omar.until("welcome");
  assert.deepEqual(omar.me, { name: "Omar", registered: false, enrolled: false });
  await phones.maryam.until("count", (message) => message.joined === 4);
  assert.equal((await app.call("GET", "/v1/next")).body.round.joined, 4);
  assert.equal((await app.call("GET", `/v1/rounds/${round.id}/results`, { token: maryam.token })).body.error.code, "not_ready");

  // Everyone gets a question at the same time, each their own, and it does not give the answer away.
  const first = await phones.maryam.until("question");
  const same = await phones.omar.until("question");
  const mine = Object.fromEntries(await Promise.all(Object.entries(phones).map(async ([name, phone]) => [name, await phone.until("question")])));
  assert.deepEqual([same.index, same.opensAt, same.closesAt], [first.index, first.opensAt, first.closesAt]);
  assert.equal(first.index, 0);
  assert.ok(first.opensAt >= round.startsAt);
  assert.deepEqual(Object.keys(first).sort(), ["at", "closesAt", "index", "opensAt", "options", "serverTime", "text", "total", "type", "yourChoice"]);
  assert.ok(first.options.every((option) => /^\d{6}$/.test(option.id) && Object.keys(option).length === 2));
  assert.equal((await app.call("GET", `/v1/rounds/${round.id}/results`, { token: maryam.token })).body.error.code, "not_ready");
  const state = (await app.call("GET", "/v1/next")).body.round;
  assert.equal(state.state, "running");

  // Bilal is the fastest; Maryam and Yusuf are right too, Maryam sooner. Omar is wrong.
  phones.bilal.send({ type: "answer", index: 0, choice: right(mine.bilal) });
  await wait(100);
  phones.maryam.send({ type: "answer", index: 0, choice: right(first) });
  await wait(200);
  phones.yusuf.send({ type: "answer", index: 0, choice: right(mine.yusuf) });
  phones.omar.send({ type: "answer", index: 0, choice: wrong(same) });
  assert.equal((await phones.omar.until("accepted")).choice, wrong(same));
  // It can be changed while the question is open, and changed back.
  phones.omar.send({ type: "answer", index: 0, choice: right(same) });
  phones.omar.send({ type: "answer", index: 0, choice: wrong(same) });
  await wait(50);
  assert.deepEqual(phones.omar.messages.filter((message) => message.type === "accepted").map((message) => message.choice), [wrong(same), right(same), wrong(same)]);
  assert.ok(!phones.maryam.messages.some((message) => message.type === "closed"), "open for the whole time, although everyone has answered");

  const closed = await phones.maryam.until("closed");
  assert.ok(closed.serverTime >= first.closesAt);
  assert.deepEqual([closed.yourChoice, closed.until], [right(first), first.closesAt + 2000]);
  assert.equal((await phones.omar.until("closed")).yourChoice, wrong(same));

  // Late for the first question, whatever is chosen.
  phones.maryam.send({ type: "answer", index: 0, choice: wrong(first) });
  phones.omar.close();
  const second = await phones.bilal.until("question", (message) => message.index === 1);
  assert.equal(second.opensAt, closed.until);
  phones.bilal.send({ type: "answer", index: 1, choice: right(second) });
  phones.maryam.send({ type: "answer", index: 1, choice: wrong(await phones.maryam.until("question", (message) => message.index === 1)) });
  const end = await phones.maryam.until("finished", (message) => message.roundId === round.id);
  assert.ok(end.at >= second.closesAt + 2000 && end.at < second.closesAt + 2500, "the end comes after the same 2 seconds");

  const seen = (await app.call("GET", `/v1/rounds/${round.id}/results`, { token: maryam.token })).body;
  // Two prize players had a point, so the spot that is left shows the best of the others: after them, though he has more points.
  const top = [{ place: 1, name: "Maryam", points: 10, prize: true }, { place: 2, name: "Yusuf", points: 10, prize: true }, { place: 3, name: "Bilal", points: 20, prize: false }];
  assert.deepEqual(seen.winners, top);
  assert.equal(seen.me.place, 1);
  assert.equal(seen.me.right, 1);
  assert.equal(seen.me.total, 2);
  assert.ok(seen.me.averageMs >= 100 && seen.me.averageMs < 1000);
  assert.deepEqual([seen.prizePlayers, seen.languages, seen.questions], [2, ["en", "ur", "roman"], 2]);
  assert.equal(seen.review.length, 2);
  for (const one of seen.review) assert.ok(typeof one.lesson === "string" && one.chapter >= 1 && one.chapter <= 11 && typeof one.correct === "string");
  assert.equal(seen.review[0].yourChoice, right(first));
  assert.equal(seen.review[0].correct, right(first));

  const best = (await app.call("GET", `/v1/rounds/${round.id}/results`, { token: bilal.token })).body;
  assert.equal(best.me.points, 20);
  assert.equal(best.me.place, null);
  assert.deepEqual(best.winners, top, "shown, but without a place of his own");
  // A name that is shown can be reported, and no other.
  for (const name of ["Bilal", "Omar"]) assert.equal((await app.call("POST", "/v1/report", { body: { roundId: round.id, name, device: id() } })).status, 204);
  assert.deepEqual((await app.db.prepare("SELECT name FROM reports WHERE round_id = ?").bind(round.id).all()).results, [{ name: "Bilal" }]);
  // Someone who just played uses the key from the round.
  const guest = (await app.call("GET", `/v1/rounds/${round.id}/results`, { token: omar.key })).body;
  assert.deepEqual([guest.me.name, guest.me.points, guest.me.averageMs, guest.me.place], ["Omar", 0, null, null]);
  assert.equal((await app.call("GET", `/v1/rounds/${round.id}/results`, { token: "k_other" })).status, 401);
  next = (await app.call("GET", "/v1/next")).body;
  assert.deepEqual([next.lastResults, next.lastResultsStartsAt], [round.id, round.startsAt]);
});

live("every player has the same questions in an order of their own, and is marked on the one they were shown", async (app) => {
  const round = await app.round({ in: 2, join: 2, questions: 6 }), { right, wrong } = await app.key(round.id);
  const phones = await Promise.all(["Ali", "Bilal", "Dawud", "Esa", "Faris"].map((name) => app.connect(round.id, { name })));
  const keys = await Promise.all(phones.map(async (phone) => (await phone.until("welcome")).key));
  // Each answers right at even positions and wrong at odd ones, whatever question is there.
  const shown = phones.map(() => []);
  for (let index = 0; index < 6; index++) {
    await Promise.all(phones.map(async (phone, who) => {
      const asked = await phone.until("question", (message) => message.index === index);
      shown[who].push(asked);
      phone.send({ type: "answer", index, choice: index % 2 ? wrong(asked) : right(asked) });
    }));
    const times = shown.map((list) => [list[index].opensAt, list[index].closesAt, list[index].total]);
    assert.deepEqual(times, phones.map(() => times[0]), "the same moment for everyone");
  }
  const words = shown.map((list) => list.map((asked) => asked.text.en));
  for (const list of words) assert.deepEqual([...list].sort(), [...words[0]].sort(), "the same six questions");
  assert.ok(new Set(words.map((list) => list.join())).size > 1, "but not in the same order");
  assert.ok(words.some((list) => list[0] !== words[0][0]), "and not the same first question");

  await phones[0].until("finished");
  const kept = (await app.call("GET", `/dev/answers?round=${round.id}`)).body.answers.map((one) => one.question.en);
  for (const [who, phone] of phones.entries()) {
    const { me, review } = (await app.call("GET", `/v1/rounds/${round.id}/results`, { token: keys[who] })).body;
    assert.deepEqual([me.right, me.points, me.total], [3, 30, 6]);
    assert.deepEqual(review.map((one) => [one.index, one.text.en, one.yourChoice]), shown[who].map((asked, index) => [index, asked.text.en, index % 2 ? wrong(asked) : right(asked)]), "See all answers is in their own order");
    // Coming back, a phone gets its own question again.
    assert.deepEqual(phone.messages.filter((message) => message.type === "next").map((message) => message.text.en), words[who]);
  }
  // Saved by question, so the admin page compares like with like.
  const rows = (await app.db.prepare("SELECT answers FROM results WHERE round_id = ?").bind(round.id).all()).results.map((row) => JSON.parse(row.answers));
  for (const [who, list] of words.entries()) {
    const expected = kept.map((text) => { const index = list.indexOf(text); return index % 2 ? wrong(shown[who][index]) : right(shown[who][index]); });
    assert.ok(rows.some((answers) => answers.map((one) => one[0]).join() === expected.join()));
  }
});

live("with fewer than three prize players the top three is filled with others, and never with 0 points", async (app) => {
  const round = await app.round({ in: 4, join: 2, questions: 1, answer: 2 }), { right, wrong } = await app.key(round.id);
  const prize = await app.register(round.id, "Prize", { enroll: true }), waiting = await app.register(round.id, "Waiting");
  await wait(Math.max(0, round.startsAt - 1900 - Date.now()));
  const phones = { prize: await app.connect(round.id, { token: prize.token, device: prize.device }), waiting: await app.connect(round.id, { token: waiting.token, device: waiting.device }) };
  for (const name of ["Fast", "Slow", "Wrong", "Silent"]) phones[name] = await app.connect(round.id, { name });
  const keys = {};
  for (const [name, phone] of Object.entries(phones)) keys[name] = (await phone.until("welcome")).key;
  const answer = async (name, isRight) => { const asked = await phones[name].until("question"); phones[name].send({ type: "answer", index: 0, choice: (isRight ? right : wrong)(asked) }); await phones[name].until("accepted"); };
  await answer("Fast", true);
  await wait(150);
  await answer("waiting", true);
  await wait(150);
  await answer("Slow", true);
  await answer("prize", false);
  await answer("Wrong", false);
  await phones.prize.until("finished");
  const seen = (await app.call("GET", `/v1/rounds/${round.id}/results`, { token: keys.Fast })).body;
  // The prize player had no point, so nobody won; the three best of the others are shown, the fastest first.
  assert.deepEqual(seen.winners, [{ place: 1, name: "Fast", points: 10, prize: false }, { place: 2, name: "Waiting", points: 10, prize: false }, { place: 3, name: "Slow", points: 10, prize: false }]);
  assert.deepEqual([seen.me.name, seen.me.place, seen.prizePlayers], ["Fast", null, 1], "shown first, but still without a place");
  assert.equal((await app.db.prepare("SELECT COUNT(*) AS n FROM results WHERE round_id = ? AND place IS NOT NULL").bind(round.id).first()).n, 0, "and the admin's places stay as they are");
});

live("the test questions are numbered from 1 to 33 in every language, and keep their chapter and lesson", async (app) => {
  const old = JSON.stringify({ en: "Older words" });
  await app.round({ in: 3600 });
  await app.db.prepare("UPDATE questions SET text = ? WHERE id = 'placeholder-6-1'").bind(old).run();
  await app.db.prepare("UPDATE questions SET text = ?, updated_at = updated_at + 1 WHERE id = 'placeholder-6-2'").bind(old).run();
  await app.round({ in: 3600 });
  const rows = (await app.db.prepare("SELECT id, chapter, lesson, text, options FROM questions WHERE id LIKE 'placeholder-%'").all()).results.map((row) => ({ ...row, text: JSON.parse(row.text), options: JSON.parse(row.options) }));
  assert.equal(rows.length, 33);
  assert.deepEqual(rows.find((row) => row.id === "placeholder-6-2").text, { en: "Older words" }, "one that somebody edited stays");
  for (const { id, chapter, lesson, text, options } of rows) {
    const [, of, n] = id.split("-").map(Number), number = String((of - 1) * 3 + n);
    assert.equal(chapter, of);
    assert.match(lesson, /^\d+\.\d+$/);
    if (id !== "placeholder-6-2") for (const key of ["en", "ur", "roman"]) assert.deepEqual(text[key].match(/[\d.]+/g), [number], text[key]);
    options.forEach((option, index) => { for (const key of ["en", "ur", "roman"]) assert.deepEqual(option[key].match(/[\d.]+/g).sort(), [number, String(index + 1)].sort(), option[key]); });
  }
});

live("nothing tells the right answer, right or wrong, or points before the end", async (app) => {
  const round = await app.round({ in: 3, join: 2 }), { right, wrong } = await app.key(round.id);
  const player = await app.register(round.id, "Good", { enroll: true });
  await wait(round.startsAt - 1900 - Date.now());
  const good = await app.connect(round.id, { token: player.token, device: player.device }), bad = await app.connect(round.id, { name: "Bad" });
  const { key } = await bad.until("welcome"), http = [], phones = [good, bad];
  let now = bad;
  const look = async () => {
    for (const token of [player.token, key]) for (const path of ["/v1/next", `/v1/rounds/${round.id}/results`]) http.push((await app.call("GET", path, { token })).body);
  };
  await look();
  for (const index of [0, 1]) {
    const asked = await good.until("question", (message) => message.index === index);
    good.send({ type: "answer", index, choice: right(asked) });
    now.send({ type: "answer", index, choice: wrong(await now.until("question", (message) => message.index === index)) });
    await now.until("accepted", (message) => message.index === index);
    await look();
    await now.until("closed", (message) => message.index === index);
    phones.push(now = await app.connect(round.id, { key })); // coming back tells no more either
    await now.until("closed", (message) => message.index === index);
    await look();
  }
  await good.until("finished");

  const allowed = {
    welcome: ["first", "firstOpensAt", "joined", "key", "languages", "me", "serverTime", "startsAt", "total", "type"], count: ["joined", "type"], accepted: ["choice", "index", "type"],
    question: ["closesAt", "index", "opensAt", "options", "serverTime", "text", "total", "type", "yourChoice"], next: ["closesAt", "index", "opensAt", "options", "serverTime", "text", "total", "type"], closed: ["index", "serverTime", "type", "until", "yourChoice"], finished: ["roundId", "type"],
  };
  for (const { at, ...message } of phones.flatMap((phone) => phone.messages)) {
    assert.deepEqual(Object.keys(message).sort(), allowed[message.type], message.type);
    for (const option of message.options ?? []) assert.deepEqual(Object.keys(option).sort(), ["id", "text"]);
    // Nor the chapter, also not in the words of the test questions, like "question 6.1".
    if (message.type !== "finished") assert.doesNotMatch(JSON.stringify(message), /chapter|lesson|\d\.\d/i);
  }
  for (const body of http) {
    if (body.error) assert.deepEqual([body.error.code, Object.keys(body)], ["not_ready", ["error"]]);
    if (body.round) delete body.round.points; // what a right answer is worth, for the rules
    assert.doesNotMatch(JSON.stringify(body), /"(correct|right|wrong|points|place|winners|review|chapter|lesson)"/);
  }
  assert.ok(http.filter((body) => body.error).length >= 10);

  // The coming question goes ahead, but only in the pause, or 2 seconds before the start.
  const ahead = good.messages.filter((message) => message.type === "next");
  assert.deepEqual(ahead.map((message) => message.index), [0, 1]);
  for (const message of ahead) {
    const asked = good.messages.find((one) => one.type === "question" && one.index === message.index);
    assert.deepEqual([message.text, message.options, message.opensAt, message.closesAt], [asked.text, asked.options, asked.opensAt, asked.closesAt]);
    assert.ok(message.serverTime >= message.opensAt - 2000 && message.at < message.opensAt, "ahead, but no more than 2 seconds");
  }
  const types = good.messages.map((message) => `${message.type}${message.index ?? ""}`);
  assert.ok(types.indexOf("closed0") < types.indexOf("next1") && types.indexOf("next1") < types.indexOf("question1"));
  assert.ok(phones.slice(2).some((phone) => phone.messages.some((message) => message.type === "next")), "also after coming back in the pause");
});

live("one, two and three languages: phones get only those", async (app) => {
  for (const languages of [["en"], ["ur", "en"], undefined]) {
    const round = await app.round({ in: 1, join: 1, questions: 1, languages }), expected = languages ? [...languages].sort() : ["en", "ur", "roman"];
    const phone = await app.connect(round.id, { name: "Ali" }), { key, languages: told } = await phone.until("welcome"), asked = await phone.until("question");
    assert.deepEqual(told, expected);
    for (const text of [asked.text, ...asked.options.map((option) => option.text)]) {
      assert.deepEqual(Object.keys(text), expected);
      assert.equal(new Set(Object.values(text)).size, expected.length, "each language has its own words");
    }
    await phone.until("finished");
    const { review, languages: listed } = (await app.call("GET", `/v1/rounds/${round.id}/results`, { token: key })).body;
    assert.deepEqual([listed, Object.keys(review[0].text), Object.keys(review[0].options[3].text)], [expected, expected, expected]);
  }
});

live("an answer sent again, also after reconnecting, counts once with its first time", async (app) => {
  const round = await app.round({ in: 4, join: 2, questions: 1, answer: 3 }), { right } = await app.key(round.id);
  await wait(round.startsAt - 1800 - Date.now());
  const device = id(), phone = await app.connect(round.id, { name: "Omar", device }), { key } = await phone.until("welcome"), asked = await phone.until("question");
  await wait(asked.opensAt + 200 - Date.now());
  phone.send({ type: "answer", index: 0, choice: right(asked) });
  const first = await phone.until("accepted");
  await wait(600);
  phone.send({ type: "answer", index: 0, choice: right(asked) });
  await wait(600);
  phone.close();
  const back = await app.connect(round.id, { key, device });
  assert.equal((await back.until("question")).yourChoice, right(asked));
  back.send({ type: "answer", index: 0, choice: right(asked) });
  assert.equal((await back.until("accepted")).choice, right(asked));
  assert.equal(phone.messages.filter((message) => message.type === "accepted").length, 2);
  await back.until("finished");
  const { me } = (await app.call("GET", `/v1/rounds/${round.id}/results`, { token: key })).body;
  assert.deepEqual([me.points, me.right], [10, 1]);
  // A timer here can ring a few milliseconds early.
  assert.ok(me.averageMs >= 190 && me.averageMs <= first.at - asked.opensAt, `${me.averageMs} is the first time`);
});

live("a late answer is refused, one within the half second is taken", async (app) => {
  const round = await app.round({ in: 1, join: 1, questions: 2 }), { right } = await app.key(round.id);
  const phone = await app.connect(round.id, { name: "Hamza" });
  const { key } = await phone.until("welcome");
  const first = await phone.until("question");
  await wait(first.closesAt + 700 - Date.now());
  phone.send({ type: "answer", index: 0, choice: right(first) });
  assert.equal((await phone.until("late")).index, 0);
  const second = await phone.until("question", (message) => message.index === 1);
  await wait(second.closesAt + 150 - Date.now());
  phone.send({ type: "answer", index: 1, choice: right(second) });
  await phone.until("accepted", (message) => message.index === 1);
  assert.equal((await phone.until("closed", (message) => message.index === 1)).yourChoice, right(second));
  await phone.until("finished");
  const { me } = (await app.call("GET", `/v1/rounds/${round.id}/results`, { token: key })).body;
  assert.deepEqual([me.points, me.right, me.averageMs], [10, 1, 1000], "the late one is missed, and the time stops at the end");
});

live("a player who lost connection comes back to the right place, others cannot join once the last question is on", async (app) => {
  const round = await app.round({ in: 1, join: 1, questions: 2, answer: 1 }), { right } = await app.key(round.id);
  const device = id(), phone = await app.connect(round.id, { name: "Zainab", device });
  const { key } = await phone.until("welcome");
  const first = await phone.until("question");
  phone.send({ type: "answer", index: 0, choice: right(first) });
  await phone.until("accepted");
  phone.close();

  const back = await app.connect(round.id, { key, device });
  const again = await back.until("question");
  assert.equal(again.index, 0);
  assert.equal(again.yourChoice, right(first));
  assert.equal((await back.until("welcome")).key, key);
  assert.equal(back.messages.filter((message) => message.type === "closed").length, 0);
  await back.until("closed");

  // In the pause: the question, and then that it is closed.
  const third = await app.connect(round.id, { key, device });
  await third.until("closed");
  assert.deepEqual(third.messages.map((message) => message.type).slice(0, 3), ["welcome", "question", "closed"]);
  assert.equal(third.messages[2].yourChoice, right(first));

  await third.until("question", (message) => message.index === 1);
  assert.equal((await (await app.connect(round.id, { name: "Late" })).until("error")).code, "closed");
  assert.equal((await (await app.connect(round.id, { key: "k_wrong" })).until("error")).code, "unknown_player");
  assert.equal((await (await app.connect(round.id, { token: "q_wrong" })).until("error")).code, "unknown_player");
  third.send("ping");
  await third.until("pong");
  await third.until("finished");
  assert.equal((await app.connect(round.id, { key, device }).then((late) => late.until("finished"))).roundId, round.id);
});

live("one entry for each phone and each email, and a full round", async (app) => {
  const round = await app.round({ in: 5, join: 3, max: 3, questions: 1 });
  const player = await app.register(round.id, "Aisha");
  await wait(2100);
  const device = id(), one = await app.connect(round.id, { name: "Ali", device });
  await one.until("welcome");
  const two = await app.connect(round.id, { name: "Ali", device });
  assert.equal((await two.until("welcome")).joined, 1);
  await (await app.connect(round.id, { name: "Noor" })).until("welcome");
  // One place is left, and it is Aisha's.
  assert.equal((await (await app.connect(round.id, { name: "Sara" })).until("error")).code, "full");
  await (await app.connect(round.id, { token: player.token, device: player.device })).until("welcome");
  const moved = await app.connect(round.id, { token: player.token, device: id() });
  assert.equal((await moved.until("welcome")).joined, 3);
  assert.equal((await (await app.connect(round.id, { name: "www.spam.com" })).until("error")).code, "bad_name");
});

live("whoever joins late gets the questions that are left, from the next one on, and is scored on those", async (app) => {
  const round = await app.round({ in: 4, join: 2, questions: 4, answer: 2 }), { right, wrong } = await app.key(round.id);
  const player = await app.register(round.id, "Maryam", { enroll: true }), now = async () => (await app.call("GET", "/v1/next")).body.round;
  assert.deepEqual((await now()).current, { index: 0, opensAt: round.startsAt }, "planned, before the start");
  await wait(Math.max(0, round.startsAt - 1800 - Date.now()));
  const early = await app.connect(round.id, { name: "Early" }), first = await early.until("question");
  assert.deepEqual((await now()).current, { index: 0, opensAt: first.opensAt });

  // While the first question is open: the second is theirs, with its whole time.
  const device = id(), late = await app.connect(round.id, { name: "Late", device }), hello = await late.until("welcome");
  assert.deepEqual([hello.first, hello.firstOpensAt, hello.total, hello.joined], [1, first.closesAt + 2000, 4, 2]);
  // Answering what they were not asked does nothing, and coming back keeps their place.
  late.send({ type: "answer", index: 0, choice: right(first) });
  assert.equal((await late.until("late")).index, 0);
  late.close();
  const back = await app.connect(round.id, { key: hello.key, device });
  assert.deepEqual([(await back.until("welcome")).first, back.messages.length], [1, 1]);

  // In the pause: the same question, sent ahead at once.
  await early.until("closed");
  const prize = await app.connect(round.id, { token: player.token, device: player.device });
  const { first: from, firstOpensAt, key } = await prize.until("welcome");
  assert.deepEqual([from, firstOpensAt], [1, first.closesAt + 2000]);
  assert.equal((await prize.until("next")).index, 1);
  const seen = [];
  for (const index of [1, 2, 3]) {
    const [asked, his] = await Promise.all([prize, back].map((phone) => phone.until("question", (message) => message.index === index)));
    assert.equal(asked.closesAt - asked.opensAt, 2000);
    seen.push(asked);
    prize.send({ type: "answer", index, choice: index === 3 ? wrong(asked) : right(asked) });
    if (index === 1) back.send({ type: "answer", index, choice: right(his) });
  }
  assert.equal((await (await app.connect(round.id, { name: "Too late" })).until("error")).code, "closed");
  await prize.until("finished");
  for (const phone of [prize, back]) assert.ok(!phone.messages.some((message) => ["question", "next", "closed"].includes(message.type) && message.index === 0), "nothing of the question before");

  const results = async (token) => (await app.call("GET", `/v1/rounds/${round.id}/results`, { token })).body;
  const mine = await results(key), his = await results(hello.key);
  assert.deepEqual([mine.me.first, mine.me.total, mine.me.right, mine.me.points, mine.me.place, mine.questions], [1, 3, 2, 20, 1, 4], "approved, so still in the prize round");
  assert.deepEqual(mine.review.map((one) => [one.index, one.text.en]), seen.map((asked) => [asked.index, asked.text.en]));
  assert.deepEqual([his.me.total, his.me.right, his.review.filter((one) => one.yourChoice === null).length], [3, 1, 2]);
  assert.deepEqual((await app.db.prepare("SELECT name, first, missed FROM results WHERE round_id = ? ORDER BY name").bind(round.id).all()).results,
    [{ name: "Early", first: 0, missed: 4 }, { name: "Late", first: 1, missed: 2 }, { name: "Maryam", first: 1, missed: 0 }]);
  const { asked } = await app.db.prepare("SELECT SUM(asked) AS asked FROM questions").first();
  assert.equal(asked, 4 + 3 + 3, "a question counts as asked only for who got it");
});

live("a full round takes nobody late, and one that nobody joined in time can still be joined", async (app) => {
  const round = await app.round({ in: 1, join: 1, max: 1, questions: 2 });
  await wait(round.startsAt + 300 - Date.now());
  const phone = await app.connect(round.id, { name: "Ali" });
  assert.equal((await phone.until("welcome")).first, 1);
  assert.equal((await (await app.connect(round.id, { name: "Noor" })).until("error")).code, "full");
  await phone.until("finished");
  assert.equal((await app.db.prepare("SELECT players FROM rounds WHERE id = ?").bind(round.id).first()).players, 1);
});

live("a round nobody joined ends quietly, and a cancelled one tells the phones", async (app) => {
  const quiet = await app.round({ in: 1, join: 1, questions: 1 });
  await wait(4800);
  const row = await app.db.prepare("SELECT state, players FROM rounds WHERE id = ?").bind(quiet.id).first();
  assert.deepEqual(row, { state: "finished", players: 0 });
  assert.notEqual((await app.call("GET", "/v1/next")).body.lastResults, quiet.id);

  const round = await app.round({ in: 3, join: 3 });
  const phone = await app.connect(round.id, { name: "Ali" });
  await phone.until("welcome");
  await app.round({ in: 60 }); // takes its place
  await phone.until("cancelled");
});

live("two quizzes: when the first ends the next is shown at once, and whoever played the first still gets its results", async (app) => {
  const kept = await app.round({ in: 3600 });
  assert.equal((await app.call("POST", "/dev/round", { body: { in: 3, questions: 2, answer: 1, join: 2, then: 5 } })).status, 400, "not while the first runs");
  assert.equal((await app.call("GET", "/v1/next")).body.round.id, kept.id, "and then nothing is changed");
  const first = await app.round({ in: 3, then: 600 }), { then } = first;
  assert.equal(then.startsAt - first.startsAt, 600_000);
  const player = await app.register(first.id, "Ruqayyah"), now = async () => (await app.call("GET", "/v1/next", { token: player.token })).body;
  assert.deepEqual([(await now()).round.id, (await now()).following], [first.id, null]);
  await wait(Math.max(0, first.startsAt - 1900 - Date.now()));
  const phone = await app.connect(first.id, { token: player.token, device: player.device });
  await phone.until("question", ({ index }) => index === 1);
  assert.equal((await now()).round.id, first.id, "until it has ended");
  await phone.until("finished");
  const after = await now();
  assert.deepEqual([after.round.id, after.round.state, after.title, after.me.registered, after.lastResults], [then.id, "open", "Second quiz", false, first.id]);
  assert.equal((await app.call("GET", `/v1/rounds/${first.id}/results`, { token: player.token })).status, 200);
  assert.equal((await app.call("POST", "/v1/register", { token: player.token, body: { roundId: then.id, name: "Ruqayyah", device: player.device, platform: "ios" } })).body.me.registered, true);
  await app.call("POST", "/dev/none", { body: {} });
  assert.equal((await now()).round, null, "both are gone");
});

live("a quiz planned earlier than the one a player registered for: the later one stays in their list, through the end of the earlier one", async (app) => {
  const late = await app.round({ in: 3600 }), player = await app.register(late.id, "Ruqayyah", { enroll: true });
  const now = async (token = player.token) => (await app.call("GET", "/v1/next", { token })).body, ids = ({ me }) => me.rounds.map((one) => one.id);
  const lateOne = { id: late.id, title: "Daura Live Quiz", startsAt: late.startsAt, joinOpensAt: late.startsAt - 2000, enrolled: true, approvesAt: null };
  assert.deepEqual((await now()).me.rounds, [lateOne]);
  assert.equal((await app.call("POST", "/dev/round", { body: { in: 3601, keep: true } })).status, 400, "not at the same time");

  const early = await app.round({ in: 4, questions: 1, keep: true });
  let seen = await now();
  assert.deepEqual([seen.round.id, seen.following, seen.me.registered, seen.me.rounds], [early.id, null, false, [lateOne]], "shown is the earlier one, and the later one is still theirs");
  const { me } = (await app.call("POST", "/v1/register", { token: player.token, body: { roundId: early.id, name: "Ruqayyah", device: player.device, platform: "ios" } })).body;
  assert.deepEqual(me.rounds, [{ id: early.id, title: "Added quiz", startsAt: early.startsAt, joinOpensAt: early.startsAt - 2000, enrolled: false, approvesAt: null }, lateOne], "the earliest first, and the same after registering");
  assert.deepEqual((await now()).me, me);
  assert.equal((await app.call("GET", "/v1/next")).body.me, null, "nothing without a token");

  await wait(Math.max(0, early.startsAt - 1900 - Date.now()));
  const phone = await app.connect(early.id, { token: player.token, device: player.device });
  await phone.until("question");
  assert.deepEqual(ids(await now()), [early.id, late.id], "also while it runs");
  await phone.until("finished");
  seen = await now();
  assert.deepEqual([seen.round.id, seen.me.registered, seen.me.enrolled, seen.me.rounds], [late.id, true, true, [lateOne]]);
});

});
