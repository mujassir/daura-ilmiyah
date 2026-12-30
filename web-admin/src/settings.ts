import type { Env } from "./env";
import { type Fields, invalid, isObject, text, whole } from "./http";

export const LANGUAGES = ["en", "ur", "roman"] as const;
export type Language = (typeof LANGUAGES)[number];
export type Texts = Partial<Record<Language, string>>;

/** Languages from a request, without repeats and always in the same order. */
export const languagesIn = (value: unknown): Language[] => (Array.isArray(value) ? LANGUAGES.filter((key) => value.includes(key)) : []);
/** Only these languages of a text. */
export const only = (texts: Texts, languages: readonly Language[]): Texts => Object.fromEntries(languages.map((key) => [key, texts[key] ?? ""]));
/** The languages in which a question and all of its answers are written. A partly written one does not count. */
export const writtenIn = (question: { text: Texts; options: Texts[] }): Language[] => LANGUAGES.filter((key) => question.text[key] && question.options.every((option) => option[key]));

/** What one quiz is like. Each has its own. */
export interface Plan {
  title: string;
  /** The day it is held, like 2027-01-08. */
  date: string;
  time: string;
  zone: string;
  maxQuestions: number;
  /** The ids of the questions an admin chose: all of them are asked, and Max questions does not count. Missing: drawn from the pool. */
  picked?: string[];
  answerSeconds: number;
  joinSeconds: number;
  points: number;
  maxPlayers: number;
  /** The languages players can choose from, at least one. */
  languages: Language[];
}

/** What all quizzes share. The rest is what the very first quiz starts from; a later one starts from the quiz made before it. */
export interface Settings extends Omit<Plan, "date"> {
  on: boolean;
  /** The prize rules, in the languages somebody wrote them in; null until somebody writes them. */
  rules: Texts | null;
}

export const FIRST: Settings = {
  on: false, title: "Daura Live Quiz", time: "21:00", zone: "Asia/Karachi",
  maxQuestions: 25, answerSeconds: 20, joinSeconds: 60, points: 10, maxPlayers: 2000, languages: [...LANGUAGES], rules: null,
};

export async function readSettings(env: Env): Promise<Settings> {
  const row = await env.DB.prepare("SELECT value FROM settings WHERE id = 1").first<{ value: string }>();
  return row ? { ...FIRST, ...JSON.parse(row.value) } : FIRST;
}

export async function writeSettings(env: Env, settings: Settings, now: number): Promise<void> {
  await env.DB.prepare("INSERT INTO settings (id, value, updated_at) VALUES (1, ?1, ?2) ON CONFLICT (id) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at")
    .bind(JSON.stringify(settings), now).run();
}

export function isDate(value: unknown): value is string {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const time = Date.parse(`${value}T00:00:00Z`);
  return !Number.isNaN(time) && new Date(time).toISOString().startsWith(value);
}

/** Checks what all quizzes share. */
export function checkShared(body: Fields): Pick<Settings, "on" | "rules"> {
  const { on, rules } = body;
  if (typeof on !== "boolean") throw invalid("The on or off switch is missing.");
  let kept: Texts | null = null;
  if (isObject(rules)) {
    const read = (key: string) => (typeof rules[key] === "string" ? (rules[key] as string).trim() : "");
    const texts: Texts = Object.fromEntries(LANGUAGES.map((key) => [key, read(key)]).filter(([, words]) => words));
    if (Object.values(texts).some((words) => words.length > 4000)) throw invalid("The prize rules can have up to 4,000 characters in each language.");
    if (Object.keys(texts).length) kept = texts;
  }
  return { on, rules: kept };
}

/** The questions chosen for a quiz, or undefined if they are to be drawn. As many as Max questions allows. */
function pickedIn(value: unknown): string[] | undefined {
  if (value === null || value === undefined) return undefined;
  const ids = Array.isArray(value) ? [...new Set(value)] : [];
  if (ids.length < 5 || ids.length > 50 || !ids.every((id) => typeof id === "string" && id.length <= 64)) throw invalid("Choose 5 to 50 questions, or let them be drawn from the pool.");
  return ids as string[];
}

/** Checks everything the admin page sends about one quiz, so that a mistake cannot break its round. */
export function checkPlan(body: Fields): Plan {
  const { time, zone, date } = body;
  if (!isDate(date)) throw invalid("Choose the date of the quiz.");
  if (typeof time !== "string" || !/^([01]\d|2[0-3]):[0-5]\d$/.test(time)) throw invalid("The time must be like 21:00.");
  try {
    if (typeof zone !== "string" || !zone) throw 0;
    new Intl.DateTimeFormat("en", { timeZone: zone });
  } catch {
    throw invalid("Choose a time zone from the list.");
  }
  const languages = languagesIn(body.languages);
  if (!languages.length) throw invalid("Allow at least one language.");
  const picked = pickedIn(body.picked);
  return {
    ...(picked && { picked }),
    title: text(body.title, "The quiz title", 30), date, time, zone, languages,
    maxQuestions: whole(body.maxQuestions, "Max questions", 5, 50),
    answerSeconds: whole(body.answerSeconds, "Max answer time", 10, 60),
    joinSeconds: whole(body.joinSeconds, "Joining opens", 30, 600),
    points: whole(body.points, "Points", 1, 100),
    maxPlayers: whole(body.maxPlayers, "Max players", 1, 2000),
  };
}
