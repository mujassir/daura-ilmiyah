// The question bank as an Excel file, and back. What a row means is decided here; the server checks every question again.

import { CHAPTERS } from "./book.js";
import { FileProblem, writeXlsx } from "./xlsx.js";

const LANGUAGES = [["en", "English"], ["ur", "Urdu"], ["roman", "Roman Urdu"]], LETTERS = "ABCD";
const STATES = { approved: "Approved", waiting: "Needs approval", off: "Off" };
const chapterName = (number) => `${number}. ${CHAPTERS[number - 1].name}`;
const LESSONS = CHAPTERS.flatMap(({ lessons }, index) => lessons.map(([id, name]) => ({ id, name, chapter: index + 1 })));
const lessonName = (id) => { const one = LESSONS.find((lesson) => lesson.id === id); return one ? `${id} ${one.name}` : id ?? ""; };
const day = (at) => new Date(at).toISOString();

const WORDS = LANGUAGES.flatMap(([key, name]) => [
  { label: `Question (${name})`, language: key, part: "text", width: 48 },
  ...[...LETTERS].map((letter, index) => ({ label: `Answer ${letter} (${name})`, language: key, part: index, width: 26 })),
].map((one) => ({ ...one, look: key === "ur" ? "rtl" : "" })));
const COLUMNS = [
  { label: "Chapter", width: 30, list: `Lists!$A$2:$A$${CHAPTERS.length + 1}`, of: (one) => chapterName(one.chapter) },
  { label: "Lesson", width: 30, list: `Lists!$B$2:$B$${LESSONS.length + 1}`, of: (one) => lessonName(one.lesson) },
  { label: "Correct answer", width: 10, list: '"A,B,C,D"', of: (one) => LETTERS[one.correct] },
  ...WORDS.map((column) => ({ ...column, of: (one) => (column.part === "text" ? one.text : one.options[column.part])[column.language] })),
  { label: "State", width: 16, look: "quiet", of: (one) => STATES[one.state] },
  { label: "Last changed", width: 26, look: "quiet", of: (one) => day(one.updatedAt) },
  { label: "ID", width: 38, look: "quiet", of: (one) => one.id },
];

const HELP = [
  "One row is one question. To add a question, fill in a new row and leave State, Last changed and ID empty.",
  "To change a question, change its words and leave its ID as it is. If the words or the right answer of an approved question change, it needs approval again.",
  "A row that is taken out of the file is not deleted from the question bank.",
  "State cannot be changed here. New questions need approval in the admin page before a quiz can use them.",
  "A question can have up to 300 characters, and an answer up to 160. A language may be left empty, but then a quiz in that language cannot use the question.",
];

/** The bank as an Excel file. With no questions it is an empty form to fill in. */
export const writeBank = (questions) => writeXlsx([
  { name: "Questions", columns: COLUMNS, rows: questions.map((one) => COLUMNS.map((column) => column.of(one))) },
  { name: "Lists", columns: [{ label: "Chapters", width: 44 }, { label: "Lessons", width: 60 }, { label: "Chapter of the lesson", width: 44 }], rows: LESSONS.map((lesson, index) => [CHAPTERS[index] ? chapterName(index + 1) : "", lessonName(lesson.id), chapterName(lesson.chapter)]) },
  { name: "How to use", columns: [{ label: "How to use this file", width: 110 }], rows: HELP.map((line) => [line]) },
]);

const plain = (label) => String(label ?? "").trim().toLowerCase().replace(/\s+/g, " ");
const sameWords = (one) => JSON.stringify([one.text, ...one.options].map((words) => LANGUAGES.map(([key]) => words[key] ?? "")));

/**
 * What the sheets of a file would do to the bank.
 * Every row with something in it is one of: new, change (with what changes), same, or problem (with a message).
 */
export function readBank(sheets, bank) {
  const sheet = sheets.find((one) => plain(one.name) === "questions") ?? sheets[0], [top, ...rest] = sheet?.rows ?? [];
  const labels = Array.from(top?.cells ?? [], plain), at = new Map(COLUMNS.map((column) => [column.label, labels.indexOf(plain(column.label))]));
  const has = (label) => at.get(label) >= 0;
  if (!WORDS.some((column) => column.part === "text" && has(column.label))) throw new FileProblem("The first row must have the headings of the exported file, like “Question (English)”. Export the questions, or download the empty form, and use that file.");
  const twice = COLUMNS.find((column) => labels.indexOf(plain(column.label)) !== labels.lastIndexOf(plain(column.label)));
  if (twice) throw new FileProblem(`The heading “${twice.label}” is there twice. Keep one of them.`);
  const ignored = Array.from(top.cells, (label) => String(label ?? "").trim()).filter((label) => label && !COLUMNS.some((column) => plain(column.label) === plain(label)));

  const byId = new Map(bank.map((one) => [one.id, one])), known = new Set(bank.map(sameWords)), used = new Set();
  const rows = [];
  for (const { number, cells } of rest) {
    const value = (label) => (has(label) ? String(cells[at.get(label)] ?? "").replace(/\r\n?/g, "\n").trim() : "");
    // A row with only a chapter chosen, or only leftovers of a cleared one, is still an empty row if it has no words and no ID.
    if (!value("ID") && !WORDS.some((column) => value(column.label))) continue;
    const id = value("ID").toLowerCase(), before = byId.get(id);
    const row = { number, id: before?.id ?? null, before };
    rows.push(row);
    try {
      if (id && !before) throw new FileProblem("Its ID is not in the question bank. To add it as a new question, empty the ID.");
      if (id && used.has(id)) throw new FileProblem("Another row has the same ID. To add this one as a new question, empty its ID.");
      used.add(id);

      // A column that is not in the file changes nothing.
      const question = { chapter: before?.chapter ?? null, lesson: before?.lesson ?? null, correct: before?.correct ?? null, text: { ...before?.text }, options: [0, 1, 2, 3].map((index) => ({ ...before?.options[index] })) };
      for (const column of WORDS) if (has(column.label)) (column.part === "text" ? question.text : question.options[column.part])[column.language] = value(column.label);
      row.question = question;
      if (!before || has("Chapter")) question.chapter = chapterIn(value("Chapter"));
      if (has("Lesson")) question.lesson = lessonIn(value("Lesson"));
      if (question.lesson && (!before || question.lesson !== before.lesson || question.chapter !== before.chapter) && LESSONS.find((one) => one.id === question.lesson)?.chapter !== question.chapter) throw new FileProblem(`The lesson ${question.lesson} is not in chapter ${question.chapter}.`);
      if (!before || has("Correct answer")) question.correct = /^[A-D]$/i.test(value("Correct answer")) ? LETTERS.indexOf(value("Correct answer").toUpperCase()) : null;
      if (question.correct === null) throw new FileProblem("The correct answer must be A, B, C or D.");

      if (!before) {
        const words = sameWords(question);
        row.kind = known.has(words) ? "same" : "new";
        known.add(words);
        continue;
      }
      row.words = sameWords(question) !== sameWords(before) || question.correct !== before.correct;
      row.changes = [
        ...(question.chapter !== before.chapter ? ["Chapter"] : []), ...(question.lesson !== before.lesson ? ["Lesson"] : []), ...(question.correct !== before.correct ? ["Correct answer"] : []),
        ...WORDS.filter(({ part, language }) => ((part === "text" ? question.text : question.options[part])[language] ?? "") !== ((part === "text" ? before.text : before.options[part])[language] ?? "")).map((column) => column.label),
      ];
      row.kind = row.changes.length ? "change" : "same";
      // Someone changed it in the admin page after this file was made, and the row would undo that.
      row.older = row.kind === "change" && !!value("Last changed") && value("Last changed") !== day(before.updatedAt);
    } catch (error) {
      if (!(error instanceof FileProblem)) throw error;
      row.kind = "problem";
      row.message = error.message;
    }
  }
  return { rows, ignored };
}

function chapterIn(value) {
  const number = /^\d+/.exec(value)?.[0] ?? CHAPTERS.findIndex(({ name }) => plain(name) === plain(value)) + 1;
  if (!CHAPTERS[Number(number) - 1]) throw new FileProblem(value ? `“${value}” is not a chapter. Write its number, 1 to ${CHAPTERS.length}.` : "The chapter is missing.");
  return Number(number);
}

function lessonIn(value) {
  if (!value) return null;
  const id = value.split(/\s/)[0], one = LESSONS.find((lesson) => lesson.id === id || lesson.id === `${id}.0`);
  if (!one) throw new FileProblem(`“${value}” is not a lesson. Choose one from the list in the exported file.`);
  return one.id;
}
