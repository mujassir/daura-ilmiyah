// Certificates: who gets which one, and what it says. Nothing is issued and kept: it is worked out from the results, and from what an
// admin decided in `certificates`. The rules are in DECISIONS.md, point 73.

import { randomKey, sha256 } from "./crypto";
import type { Env } from "./env";
import { type Asked, type Round, rulesOf } from "./rounds";
import type { Settings } from "./settings";

/** Names on certificates may be whole names, so they can be longer than a player's. */
export const LONGEST_NAME = 40;

export interface Rules { given: boolean; course: string; instructor: string; passMark: number }
export const USUAL: Rules = { given: true, course: "Sifat Salat an-Nabi ﷺ Course", instructor: "Shaikh Inam Ullah", passMark: 60 };

export async function rulesFor(env: Env, roundId: string): Promise<Rules> {
  const row = await env.DB.prepare("SELECT given, course, instructor, pass_mark AS passMark FROM certificate_rules WHERE round_id = ?1").bind(roundId).first<Omit<Rules, "given"> & { given: number }>();
  return row ? { ...row, given: !!row.given } : USUAL;
}

export interface Played { points: number; ms: number; right: number; /** The questions they got: fewer for someone who joined late. */ total: number; place: number | null }

export type Kind = "course" | "both" | "quiz";
/** The place of a winner; "top5" for the others among the best five of everyone; "top10" for all the rest. */
export type Result = "1" | "2" | "3" | "top5" | "top10";
export type State = "waiting" | "ready" | "withdrawn";
export interface Verdict { kind: Kind; result: Result | null; state: State }

/** A share of right answers in whole percent, never rounded up to the pass mark. */
export const percent = ({ right, total }: Pick<Played, "right" | "total">) => (total > 0 ? Math.floor((right * 100) / total) : 0);

export function verdict(rules: Rules, played: Played | null, ahead: number, decided: { completed: boolean; approved: boolean; withdrawn: boolean }): Verdict | null {
  if (!rules.given) return null;
  const passed = !!played && played.right > 0 && percent(played) >= rules.passMark;
  if (!passed && !decided.completed) return null;
  // Only prize players have a place at all.
  const wins = passed && played.place !== null && played.place <= 3;
  const result: Result | null = !passed ? null : wins ? (String(played.place) as Result) : ahead < 5 ? "top5" : "top10";
  return { kind: passed ? (decided.completed ? "both" : "quiz") : "course", result, state: decided.withdrawn ? "withdrawn" : wins && !decided.approved ? "waiting" : "ready" };
}

export const RESULT_WORDS: Record<Result, string> = { "1": "1st place", "2": "2nd place", "3": "3rd place", top5: "Top 5", top10: "Top 10" };

/** One line of a quiz's list. `key` names the person for the admin page. */
export interface Person {
  key: string; id: string | null; playerId: string | null; entryId: string | null; email: string | null; name: string; arabicName: string | null; fixed: boolean; completed: boolean; mailed: string | null;
  played: Played | null; percent: number | null; certificate: Verdict | null;
}

interface Row { id: string | null; player_id: string | null; entry_id: string | null; email: string | null; name: string; arabic_name: string | null; fixed: number | null; completed: number | null; approved_at: number | null; withdrawn: number | null; mailed: string | null; points: number | null; ms: number | null; right: number | null; first: number | null; place: number | null }

/** Everyone of a quiz: who enrolled with an email, who played, and whom an admin added. */
const PEOPLE = `WITH people AS (
  SELECT player_id, NULL AS entry_id, NULL AS cert FROM registrations WHERE round_id = ?1
  UNION SELECT player_id, NULL, NULL FROM results WHERE round_id = ?1 AND player_id IS NOT NULL
  UNION SELECT player_id, NULL, NULL FROM certificates WHERE round_id = ?1 AND player_id IS NOT NULL
  UNION SELECT NULL, entry_id, NULL FROM results WHERE round_id = ?1 AND player_id IS NULL AND name <> 'Deleted player'
  UNION SELECT NULL, NULL, id FROM certificates WHERE round_id = ?1 AND player_id IS NULL AND entry_id IS NULL)
SELECT c.id, people.player_id, people.entry_id, COALESCE(players.email, c.email) AS email, COALESCE(c.name, r.name, players.name) AS name, c.arabic_name, c.fixed, c.completed, c.approved_at, c.withdrawn, c.mailed,
  r.points, r.total_ms AS ms, r.right_count AS right, r.first, r.place
FROM people LEFT JOIN players ON players.id = people.player_id
  LEFT JOIN certificates c ON c.id = COALESCE(people.cert, (SELECT id FROM certificates WHERE player_id = people.player_id AND +round_id = ?1), (SELECT id FROM certificates WHERE round_id = ?1 AND entry_id = people.entry_id))
  LEFT JOIN results r ON r.round_id = ?1 AND r.entry_id = COALESCE(people.entry_id, (SELECT entry_id FROM results WHERE player_id = people.player_id AND +round_id = ?1))`;

const personOf = (row: Row, rules: Rules, questions: number, ahead: (one: Played) => number): Person => {
  const played = row.points === null ? null : { points: row.points, ms: row.ms!, right: row.right!, total: questions - row.first!, place: row.place };
  return {
    key: row.player_id ? `p:${row.player_id}` : row.entry_id ? `e:${row.entry_id}` : `c:${row.id}`,
    id: row.id, playerId: row.player_id, entryId: row.entry_id, email: row.email, name: row.name, arabicName: row.arabic_name, fixed: !!row.fixed, completed: !!row.completed, mailed: row.mailed, played, percent: played && percent(played),
    certificate: verdict(rules, played, played ? ahead(played) : 0, { completed: !!row.completed, approved: row.approved_at !== null, withdrawn: !!row.withdrawn }),
  };
};

const questionsIn = async (env: Env, roundId: string) =>
  (JSON.parse((await env.DB.prepare("SELECT questions FROM rounds WHERE id = ?1").bind(roundId).first<{ questions: string | null }>())?.questions ?? "[]") as Asked[]).length;

/** The best first, then those who did not play, by name. */
export async function peopleOf(env: Env, roundId: string, rules: Rules): Promise<Person[]> {
  const [rows, questions] = await Promise.all([env.DB.prepare(PEOPLE).bind(roundId).all<Row>(), questionsIn(env, roundId)]);
  const scores = rows.results.filter((row) => row.points !== null).map((row) => ({ points: row.points!, ms: row.ms! }));
  // Whoever asked to be deleted keeps their points without a name, and still counts here.
  const gone = await env.DB.prepare("SELECT points, total_ms AS ms FROM results WHERE round_id = ?1 AND player_id IS NULL AND name = 'Deleted player'").bind(roundId).all<{ points: number; ms: number }>();
  // In order, so that 2,000 players are not each compared with all others.
  const order = [...scores, ...gone.results].sort((a, b) => b.points - a.points || a.ms - b.ms), first = new Map<string, number>();
  order.forEach((one, index) => { const same = `${one.points}:${one.ms}`; if (!first.has(same)) first.set(same, index); });
  return rows.results.map((row) => personOf(row, rules, questions, (one) => first.get(`${one.points}:${one.ms}`) ?? 0))
    .sort((a, b) => Number(!a.played) - Number(!b.played) || (a.played && b.played ? b.played.points - a.played.points || a.played.ms - b.played.ms : 0) || a.name.localeCompare(b.name));
}

/** One person of a quiz, by the key of the list. Counts the better ones in the database instead of reading everyone. */
export async function personIn(env: Env, roundId: string, key: string, rules: Rules): Promise<Person | null> {
  const id = key.slice(2), where = key.startsWith("p:") ? "people.player_id = ?2" : key.startsWith("e:") ? "people.entry_id = ?2" : key.startsWith("c:") ? "people.cert = ?2" : "0 = ?2";
  const row = await env.DB.prepare(`${PEOPLE} WHERE ${where}`).bind(roundId, id).first<Row>();
  if (!row) return null;
  const [questions, ahead] = await Promise.all([
    questionsIn(env, roundId),
    row.points === null ? null : env.DB.prepare("SELECT COUNT(*) AS n FROM results WHERE round_id = ?1 AND (points > ?2 OR (points = ?2 AND total_ms < ?3))").bind(roundId, row.points, row.ms).first<{ n: number }>(),
  ]);
  return personOf(row, rules, questions, () => ahead?.n ?? 0);
}

/** The line that keeps what is decided about this person, made when it is first needed. Returns its id. */
export async function ensure(env: Env, roundId: string, person: Person, now: number): Promise<string> {
  if (person.id) return person.id;
  // Someone who just played may have been given one a moment ago, by another request.
  await env.DB.prepare("INSERT INTO certificates (id, round_id, player_id, entry_id, created_at) VALUES (?1, ?2, ?3, ?4, ?5) ON CONFLICT DO NOTHING").bind(randomKey("c"), roundId, person.playerId, person.entryId, now).run();
  return (await env.DB.prepare("SELECT id FROM certificates WHERE round_id = ?1 AND (player_id = ?2 OR entry_id = ?3)").bind(roundId, person.playerId, person.entryId).first<{ id: string }>())!.id;
}

/** The day of the quiz where it was planned, like 2027-01-29. */
const dayOf = (round: Round, settings: Settings) => new Intl.DateTimeFormat("en-CA", { timeZone: round.plan?.zone ?? settings.zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(round.starts_at);

/** What a phone and the certificate's page get. A certificate that waits has its place too: the results say it as well. */
export interface Certificate { roundId: string; title: string; kind: Kind; result: Result | null; state: "waiting" | "ready"; name: string; nameFixed: boolean; course: string; instructor: string | null; quizDate: string | null }

export function said(round: Round, settings: Settings, rules: Rules, person: Person): Certificate | null {
  const mine = person.certificate;
  if (!mine || mine.state === "withdrawn") return null;
  return {
    roundId: round.id, title: rulesOf(round, settings).title, kind: mine.kind, result: mine.result, state: mine.state, name: person.name, nameFixed: person.fixed, course: rules.course,
    // Not on one for the quiz alone, and no quiz date on one for the course alone.
    instructor: mine.kind === "quiz" ? null : rules.instructor, quizDate: mine.kind === "course" ? null : dayOf(round, settings),
  };
}

/** The person a phone speaks for in a quiz: by the token of a confirmed email, or by the key of someone who just played. */
export async function keyOf(env: Env, roundId: string, playerId: string | null, given: string): Promise<string | null> {
  if (playerId) return `p:${playerId}`;
  const row = await env.DB.prepare("SELECT entry_id, player_id FROM results WHERE round_id = ?1 AND key_hash = ?2").bind(roundId, await sha256(given)).first<{ entry_id: string; player_id: string | null }>();
  return row && (row.player_id ? `p:${row.player_id}` : `e:${row.entry_id}`);
}
