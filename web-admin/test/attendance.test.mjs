// The certificate of attendance: who gets it, and the PDF with the names. The real design is private, so a small PDF built the same way stands for it.

import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { after, before, test } from "node:test";
import { place, written } from "../public/admin/attendance.js";
import { start } from "./harness.mjs";

/** With the same page size and lines as the design, and no picture. */
function sample() {
  const words = "BT 3 Tr /F0 14.25 Tf 1 0 0 1 95.08 458.7 Tm <002e> Tj 1 0 0 1 142.12 234.13 Tm <002e> Tj ET";
  const objects = ["<< /Type /Catalog /Pages 2 0 R >>", "<< /Type /Pages /Kids [4 0 R] /Count 1 >>", "<< /Title (Sample) >>",
    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 419.25 595.5] /Resources << /XObject << /Im0 6 0 R >> /Font << /F0 7 0 R >> >> /Contents 5 0 R /StructParents 0 /Tabs /S >>",
    `<< /Length ${words.length} >>\nstream\n${words}\nendstream`, "<< /Type /XObject /Subtype /Form /BBox [0 0 1 1] /Length 0 >>\nstream\n\nendstream", "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"];
  let file = "%PDF-1.7\n";
  const at = objects.map((one, index) => { const from = file.length; file += `${index + 1} 0 obj\n${one}\nendobj\n`; return from; }), table = file.length;
  file += `xref\n0 8\n0000000000 65535 f \n${at.map((from) => `${String(from).padStart(10, "0")} 00000 n \n`).join("")}trailer\n<< /Size 8 /Root 1 0 R /Info 3 0 R >>\nstartxref\n${table}\n%%EOF\n`;
  return Buffer.from(file, "latin1");
}
const base64 = sample().toString("base64");

let app, cookie, round, people;
before(async () => {
  app = await start();
  await app.call("POST", "/admin/api/code", { body: { email: "first@example.com" } });
  let code;
  for (let i = 0; i < 100 && !(code = await app.code("first@example.com")); i++) await new Promise((r) => setTimeout(r, 20));
  cookie = (await app.call("POST", "/admin/api/signin", { body: { email: "first@example.com", code } })).headers.get("set-cookie").split(";")[0];
  round = randomUUID();
  await app.db.prepare("INSERT INTO rounds (id, starts_at, state, plan, config, questions, players, created_at) VALUES (?, 0, 'finished', ?, ?, '[]', 0, 0)").bind(round, JSON.stringify({ zone: "Asia/Riyadh" }), JSON.stringify({ title: "Quiz" })).run();
  for (const name of ["Ali", "Bano"]) {
    const player = randomUUID();
    await app.db.prepare("INSERT INTO players (id, email, name, created_at, active_at) VALUES (?, ?, ?, 0, 0)").bind(player, `${name}@example.com`.toLowerCase(), name).run();
    await app.db.prepare("INSERT INTO registrations (round_id, player_id, platform, device, registered_at) VALUES (?, ?, 'ios', ?, 0)").bind(round, player, randomUUID()).run();
  }
  people = Object.fromEntries((await admin("GET", "")).body.people.map((one) => [one.name, one.key]));
});
after(() => app.stop());
const admin = (method, what, body) => app.call(method, `/admin/api/certificates/${round}${what && `/${what}`}`, { cookie, ...(body && { body }) });

test("only people marked as completed get it, and only from an admin", async () => {
  const { Ali, Bano } = people, ask = (...keys) => admin("POST", "attendance", { keys });
  assert.equal((await ask(Ali)).body.error.code, "not_completed");
  await admin("POST", "complete", { keys: [Ali], completed: true });
  assert.equal((await ask(Ali)).body.error.code, "no_design");
  assert.equal((await admin("GET", "")).body.design, false);
  assert.equal((await admin("POST", "design", { pdf: base64 })).body.design, true);
  assert.deepEqual((await ask(Ali)).body, { pdf: base64, people: [{ name: "Ali", arabicName: "Ali" }] });
  // One without the mark is enough to refuse all, and nothing of the design is in the answer.
  for (const refused of [await ask(Bano), await ask(Ali, Bano)]) assert.deepEqual([refused.status, refused.body.error.code, refused.body.pdf], [409, "not_completed", undefined]);
  assert.equal((await app.call("POST", `/admin/api/certificates/${round}/attendance`, { body: { keys: [Ali] } })).status, 401);
  // Taking the mark back takes this away too.
  await admin("POST", "complete", { keys: [Ali], completed: false });
  assert.equal((await ask(Ali)).body.error.code, "not_completed");
  await admin("POST", "complete", { keys: [Ali, Bano], completed: true });
  assert.equal((await ask(Ali, Bano)).body.people.length, 2);
  // The other certificates are as they were.
  assert.deepEqual((await admin("GET", "")).body.people[0].certificate, { kind: "course", result: null, state: "ready" });
});

test("the name in Arabic", async () => {
  const { Ali } = people, set = (arabicName) => admin("POST", "name", { keys: [Ali], arabicName });
  assert.equal((await set("Ali Khan")).status, 400);
  // Nothing is saved when one of the two is wrong, and the Arabic one alone leaves the other to the person.
  assert.equal((await admin("POST", "name", { keys: [Ali], name: "Other", arabicName: "Latin" })).status, 400);
  assert.equal((await admin("POST", "name", { keys: [Ali] })).status, 400);
  await set("علي خان");
  assert.deepEqual((await admin("POST", "attendance", { keys: [Ali] })).body.people, [{ name: "Ali", arabicName: "علي خان" }]);
  assert.equal((await app.db.prepare("SELECT fixed FROM certificates WHERE arabic_name IS NOT NULL").first()).fixed, 0);
  await set("");
  assert.equal((await admin("POST", "attendance", { keys: [Ali] })).body.people[0].arabicName, "Ali");
  const history = (await app.db.prepare("SELECT text FROM changes").all()).results.map((row) => row.text).join("\n");
  assert.ok(!/Ali|علي/.test(history), history);
});

test("the list of players has both names, and the one they play with", async () => {
  const { Bano } = people, list = async () => (await app.call("GET", `/admin/api/players?round=${round}`, { cookie })).body.players.find((one) => `p:${one.id}` === Bano);
  assert.deepEqual([(await list()).name, (await list()).arabicName], ["Bano", null]);
  await admin("POST", "name", { keys: [Bano], name: "Bano Bibi", arabicName: "بانو بي بي" });
  const { name, quizName, arabicName, email, enrolled } = await list();
  assert.deepEqual([name, quizName, arabicName, email, enrolled], ["Bano Bibi", "Bano", "بانو بي بي", "bano@example.com", false]);
});

test("another file is refused, and the design can be removed", async () => {
  for (const pdf of ["", 5, "***", btoa("hello"), btoa("%PDF-1.7 another one"), Buffer.concat([sample(), Buffer.alloc(1024 * 1024)]).toString("base64")]) assert.equal((await admin("POST", "design", { pdf })).status, 400);
  assert.equal((await admin("POST", "design", { pdf: null })).body.design, false);
});

test("names keep to their lines", () => {
  assert.deepEqual(place("english", 200), { left: 827, scale: 1, width: 200 });
  // In Arabic it stands beside the words before it, also when it is short.
  assert.deepEqual(place("arabic", 200), { left: 813, scale: 1, width: 200 });
  // Longer than the dots: it starts where they start, or in Arabic ends where they end.
  assert.deepEqual(place("english", 600), { left: 748, scale: 1, width: 600 });
  assert.deepEqual(place("arabic", 700), { left: 313, scale: 1, width: 700 });
  const long = place("english", 1464);
  assert.deepEqual([long.left, long.scale, long.width], [748, 0.5, 732]);
});

test("the PDF keeps the design as it is and has a page for each person", async () => {
  const design = sample(), one = (name, line) => ({ name, line, mask: new Uint8Array(4).fill(255), across: 2, down: 2, x: 800, y: 1376, width: 100, height: 104 });
  const file = Buffer.from(await written(new Uint8Array(design), [[one("علي", "arabic"), one("Ali", "english")], [one("Bano", "arabic"), one("Bano", "english")]]));
  assert.ok(file.subarray(0, design.length).equals(design));
  const added = file.subarray(design.length).toString("latin1");
  assert.match(added, /\/Type \/Pages \/Kids \[4 0 R \d+ 0 R\] \/Count 2/);
  assert.equal(added.match(/\/Contents \[5 0 R \d+ 0 R\]/g).length, 2);
  // The unseen words are in the order they are drawn, like the others of the design.
  assert.ok(added.includes("<064a06440639>") && added.includes("<0041006c0069>"));
  // Every place in the new table is where that object starts.
  const table = Number(/startxref\n(\d+)\n%%EOF\n$/.exec(added)[1]), whole = file.toString("latin1");
  assert.ok(whole.startsWith("xref\n", table));
  const rows = [...whole.slice(table).matchAll(/(\d+) 1\n(\d{10}) 00000 n \n/g)];
  assert.ok(rows.length >= 10);
  for (const [, id, from] of rows) assert.ok(whole.startsWith(`${id} 0 obj\n`, Number(from)), id);
  await assert.rejects(written(new TextEncoder().encode("%PDF-1.7"), []), /could not be read/);
});
