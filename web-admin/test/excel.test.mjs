import assert from "node:assert/strict";
import { test } from "node:test";
import { readBank, writeBank } from "../public/admin/bank.js";
import { readXlsx, writeXlsx } from "../public/admin/xlsx.js";

const words = (text) => ({ en: text, ur: `${text} سلام`, roman: "" });
const one = (n, more) => ({ id: `id-${n}`, chapter: 6, lesson: "31.0", correct: 1, state: "approved", updatedAt: 1_000 + n, text: words(`Question ${n} <&"' > =1+1`), options: ["a\nb", " 45.10", "=SUM(1)", "4"].map((text) => words(text.trim())), ...more });
const bank = [one(1), one(2, { chapter: 10, lesson: "45.10", state: "waiting" }), one(3, { lesson: null })];
const bytes = async (blob) => new Uint8Array(await blob.arrayBuffer());
const sheets = async () => readXlsx(await bytes(await writeBank(bank)));
const column = (sheet, label) => sheet.rows[0].cells.indexOf(label);

test("an exported file read back changes nothing", async () => {
  const file = await sheets();
  assert.deepEqual(file.map((sheet) => sheet.name), ["Questions", "Lists", "How to use"]);
  assert.deepEqual(readBank(file, bank).rows.map((row) => [row.number, row.kind]), [[2, "same"], [3, "same"], [4, "same"]]);
  assert.deepEqual(readBank(await readXlsx(await bytes(await writeBank([]))), bank).rows, []);
});

test("rows are new, changed, the same or a problem", async () => {
  const file = await sheets(), [sheet] = file, set = (row, label, value) => { sheet.rows[row].cells[column(sheet, label)] = value; };
  const copy = (from, more) => { const cells = [...sheet.rows[from].cells]; sheet.rows.push({ number: sheet.rows.length + 1, cells }); for (const [label, value] of Object.entries(more)) set(sheet.rows.length - 1, label, value); };
  copy(1, { ID: "" }); // the same words
  copy(1, { ID: "", "Question (English)": "Another", Chapter: "7", Lesson: "34", "Correct answer": "d" });
  copy(1, { ID: "", "Question (English)": "Another", Chapter: "7", Lesson: "34", "Correct answer": "d" });
  copy(1, {}); // the same ID
  copy(1, { ID: "unknown" });
  copy(1, { ID: "", "Question (English)": "Wrong", "Correct answer": "E" });
  copy(1, { ID: "", "Question (English)": "Wrong", Chapter: "12" });
  copy(1, { ID: "", "Question (English)": "Wrong", Chapter: "5" });
  set(1, "Answer B (Urdu)", "Other");
  set(2, "Lesson", "");
  set(2, "Last changed", new Date(5).toISOString());
  const { rows } = readBank(file, bank);
  assert.deepEqual(rows.map((row) => row.kind), ["change", "change", "same", "same", "new", "same", "problem", "problem", "problem", "problem", "problem"]);
  assert.deepEqual([rows[0].changes, rows[0].words, rows[0].older], [["Answer B (Urdu)"], true, false]);
  assert.deepEqual([rows[1].changes, rows[1].words, rows[1].older], [["Lesson"], false, true]);
  assert.deepEqual([rows[4].question.chapter, rows[4].question.lesson, rows[4].question.correct, rows[4].id], [7, "34.0", 3, null]);
});

test("a column that is missing changes nothing, and unknown headings are named", () => {
  const read = (...rows) => readBank([{ name: "Sheet1", rows: rows.map((cells, index) => ({ number: index + 1, cells })) }], bank);
  const { rows, ignored } = read(["ID", " question (english) ", "Notes"], ["id-1", "New words", "x"], ["", "", "only a note"]);
  assert.deepEqual([rows.length, rows[0].changes, ignored], [1, ["Question (English)"], ["Notes"]]);
  assert.equal(rows[0].question.text.ur, bank[0].text.ur);
  assert.throws(() => read(["Name", "Email"]), /headings/);
  assert.throws(() => read(["Question (English)", "Question (English)"]), /twice/);
});

test("other files are refused in words", async () => {
  await assert.rejects(readXlsx(new TextEncoder().encode("Question,Answer")), /not an Excel file/);
  const file = await bytes(await writeXlsx([{ name: "A", columns: [{ label: "x", width: 9 }], rows: [["y"]] }]));
  file.fill(0xff, 0, 1500);
  await assert.rejects(readXlsx(file), /could not be read|not an Excel file/);
});
