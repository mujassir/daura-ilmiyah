// The numbers an admin sees while a quiz runs. Phones never get any of this: until the end they are not told who was right.

import { places } from "./places";
import type { Asked } from "./rounds";

interface Score { right: number; ms: number }
interface Row { entry: string; choice: string; correct: number; ms: number }
export interface Person { id: string; name: string }

/** What is known about the questions that have closed. Each is added once, right after it closed, so that asking for it later costs little. */
export class Tally {
  /** How everyone did at each position. Players have the questions in orders of their own, so this is not about one question. `asked` leaves out
   * whoever joined later. */
  readonly closed: { right: number; wrong: number; asked: number }[] = [];
  /** How many had each of the round's questions right, and how many got it. */
  readonly rightOf: number[];
  private askedOf: number[];
  private scores = new Map<string, Score>();
  /** The scores one question ago, to see who moved. */
  private before = new Map<string, Score>();
  private fastest: { entry: string; ms: number } | null = null;

  constructor(total: number) {
    this.rightOf = Array.from({ length: total }, () => 0);
    this.askedOf = [...this.rightOf];
  }

  /** `asked` has, for everyone who got a question at this position, which of the round's questions it was. */
  add(rows: Iterable<Row>, questionOf: (entry: string) => number, asked: number[]): void {
    for (const question of asked) if (question >= 0) this.askedOf[question]!++;
    this.before = new Map(this.scores);
    this.fastest = null;
    let right = 0, wrong = 0;
    for (const row of rows) {
      const question = questionOf(row.entry);
      if (question < 0) continue;
      if (!row.correct) { wrong++; continue; }
      right++;
      this.rightOf[question]!++;
      const score = this.scores.get(row.entry) ?? { right: 0, ms: 0 };
      this.scores.set(row.entry, { right: score.right + 1, ms: score.ms + row.ms });
      if (!this.fastest || row.ms < this.fastest.ms) this.fastest = { entry: row.entry, ms: row.ms };
    }
    this.closed.push({ right, wrong, asked: asked.length });
  }

  /** Everyone of the prize pool who has a place, the first one first. */
  private ranked(people: Person[], scores: Map<string, Score>) {
    const list = people.map((one) => ({ ...one, ...(scores.get(one.id) ?? { right: 0, ms: 0 }) }));
    const ranks = places(list.map((one) => ({ enrolled: true, points: one.right, totalMs: one.ms })));
    return list.flatMap((one, index) => (ranks[index] ? [{ ...one, place: ranks[index]! }] : [])).sort((a, b) => a.place - b.place);
  }

  /** The first three of the prize pool. `was` is the place one question ago: null for someone who was not among the first three. */
  top(pool: Person[], points: number) {
    const was = new Map(this.ranked(pool, this.before).filter((one) => one.place <= 3).map((one) => [one.id, one.place]));
    return this.ranked(pool, this.scores).slice(0, 3).map((one) => ({ name: one.name, place: one.place, points: one.right * points, average: Math.round(one.ms / one.right), was: was.get(one.id) ?? null }));
  }

  /** What the question that closed last changed. */
  news(pool: Person[], nameOf: (entry: string) => string | undefined) {
    const first = (scores: Map<string, Score>) => { const [one, two] = this.ranked(pool, scores); return one && two?.place !== 1 ? one : null; };
    const now = first(this.scores), then = first(this.before), fastest = this.fastest && nameOf(this.fastest.entry);
    let all = 0;
    for (const score of this.scores.values()) if (score.right === this.closed.length) all++;
    return { leader: now && now.id !== then?.id ? now.name : null, fastest: fastest ? { name: fastest, ms: this.fastest!.ms } : null, allRight: all };
  }

  /** The questions that the fewest had right, of those who got them. Only for after the end. */
  hardest(questions: Asked[]) {
    return questions.map(({ text }, index) => ({ text, right: this.rightOf[index]!, asked: this.askedOf[index]! })).filter((one) => one.right < one.asked).sort((a, b) => a.right / a.asked - b.right / b.asked).slice(0, 3);
  }
}
