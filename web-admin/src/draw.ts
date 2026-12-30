// Picks the questions of a round, with a fixed share from every chapter.

import { randomDigits, shuffled } from "./crypto";
import type { Env } from "./env";
import { type Asked, CHOSEN, chosen, usable } from "./rounds";
import { type Language, only } from "./settings";

/** Questions from chapters 1 to 11 in a round of 25. Other sizes keep the same proportions. */
export const SHARES = [1, 1, 3, 3, 3, 2, 4, 2, 2, 3, 1];

/** Shares of `total`, by the largest remainders, never more than a chapter has; what is missing comes from the others. */
export function split(total: number, available: number[]): number[] {
  const all = SHARES.reduce((sum, share) => sum + share, 0), wanted = SHARES.map((share) => (share * total) / all);
  const counts = wanted.map((want, chapter) => Math.min(Math.floor(want), available[chapter] ?? 0));
  const goal = Math.min(total, available.reduce((sum, have) => sum + have, 0));
  for (let picked = counts.reduce((sum, count) => sum + count, 0); picked < goal; picked++) {
    let best = -1;
    for (let chapter = 0; chapter < SHARES.length; chapter++) {
      if (counts[chapter]! >= (available[chapter] ?? 0)) continue;
      if (best < 0 || wanted[chapter]! - counts[chapter]! > wanted[best]! - counts[best]!) best = chapter;
    }
    counts[best]!++;
  }
  return counts;
}

type Row = { id: string; chapter: number; lesson: string | null; text: string; options: string; correct: number; used_at: number | null };

/** With `picked`, only those are used: one that is no longer approved is left out, and nothing takes its place. */
export async function draw(env: Env, total: number, languages: Language[], picked?: string[]): Promise<Asked[]> {
  const rows = (await env.DB.prepare(`SELECT id, chapter, lesson, text, options, correct, used_at FROM questions WHERE ${usable(languages)} AND ${CHOSEN}`).bind(chosen(picked)).all<Row>()).results;
  // Those asked in the last three rounds come last, the oldest of them first.
  const recent = (await env.DB.prepare("SELECT starts_at FROM rounds WHERE state = 'finished' AND players > 0 ORDER BY starts_at DESC LIMIT 3").all<{ starts_at: number }>()).results;
  const since = recent.at(-1)?.starts_at ?? Infinity;
  const isRecent = (row: Row) => row.used_at !== null && row.used_at >= since;
  const chapters = SHARES.map((_, index) => {
    const mine = shuffled(rows.filter((row) => row.chapter === index + 1));
    return [...mine.filter((row) => !isRecent(row)), ...mine.filter(isRecent).sort((a, b) => a.used_at! - b.used_at!)];
  });
  const counts = split(total, chapters.map((list) => list.length));
  return shuffled(chapters.flatMap((list, index) => list.slice(0, counts[index]))).map((row) => {
    const ids = new Set<string>();
    while (ids.size < 4) ids.add(randomDigits(6));
    const names = [...ids], options = (JSON.parse(row.options) as Asked["text"][]).map((text, index) => ({ id: names[index]!, text: only(text, languages) }));
    return { id: row.id, chapter: row.chapter, lesson: row.lesson, text: only(JSON.parse(row.text), languages), correct: names[row.correct]!, options: shuffled(options) };
  });
}
