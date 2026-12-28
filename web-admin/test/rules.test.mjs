// The rules that need no server: places, the draw, the schedule, and what is deleted when.
import assert from "node:assert/strict";
import { build } from "esbuild";
import { test } from "node:test";
import { fileURLToPath } from "node:url";

const load = async (names) => {
  const { outputFiles } = await build({ stdin: { contents: names.map((name) => `export * from "./src/${name}";`).join("\n"), resolveDir: fileURLToPath(new URL("..", import.meta.url)) }, bundle: true, format: "esm", write: false, external: ["cloudflare:*"] });
  return import(`data:text/javascript;base64,${Buffer.from(outputFiles[0].text).toString("base64")}`);
};
const { places, split, SHARES, moment, nextAt } = await load(["places.ts", "draw.ts", "schedule.ts", "settings.ts", "rounds.ts"]);

test("the next question is always 2 seconds after closing", () => assert.equal(nextAt(10_000), 12_000));

test("places, worked out by hand", () => {
  const player = (points, totalMs, enrolled = true) => ({ points, totalMs, enrolled });
  // As in the mock-up of the results: Bilal has the most points and the least time, but is not enrolled.
  assert.deepEqual(places([player(240, 177_600), player(240, 163_200, false), player(230, 158_700), player(230, 186_300), player(220, 169_400), player(200, 180_000, false)]), [1, null, 2, 3, 4, null]);
  // Equal in points and time: they share the place, and the next is third.
  assert.deepEqual(places([player(100, 5000), player(100, 5000), player(90, 1000), player(100, 5001)]), [1, 1, 4, 3]);
  assert.deepEqual(places([player(50, 1, false)]), [null]);
  assert.deepEqual(places([player(0, 0), player(0, 0)]), [null, null], "nobody takes a place with 0 points");
  assert.deepEqual(places([player(0, 0), player(10, 900), player(0, 0, false)]), [null, 1, null]);
});

test("every chapter gets its share, also with few questions", () => {
  const plenty = SHARES.map(() => 50), sum = (list) => list.reduce((a, b) => a + b, 0);
  assert.deepEqual(split(25, plenty), SHARES);
  assert.deepEqual(split(50, plenty), SHARES.map((share) => share * 2));
  for (const total of [5, 7, 12, 33]) assert.equal(sum(split(total, plenty)), total);
  // A chapter without enough questions is made up for by the others.
  const short = split(25, [6, 0, 18, 18, 1, 12, 24, 12, 12, 18, 6]);
  assert.equal(sum(short), 25);
  assert.deepEqual([short[1], short[4]], [0, 1]);
  assert.equal(sum(split(25, SHARES.map(() => 1))), 11);
});

test("a date and time follow the time zone and summer time", () => {
  const at = (date, time, zone) => new Date(moment(date, time, zone)).toISOString().slice(0, 16);
  assert.equal(at("2027-01-08", "21:00", "Asia/Karachi"), "2027-01-08T16:00");
  assert.equal(at("2027-03-26", "21:00", "Europe/London"), "2027-03-26T21:00");
  assert.equal(at("2027-04-02", "21:00", "Europe/London"), "2027-04-02T20:00");
  assert.equal(new Date(moment("2027-03-28", "01:30", "Europe/London")).toISOString().slice(0, 16), "2027-03-28T01:30", "a time the clocks skip is held an hour later");
});
