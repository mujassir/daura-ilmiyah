// The association's certificate of attendance. Its design is a PDF that an admin adds to a quiz; the admin page writes the names on it
// (public/admin/attendance.js). It leaves the service only together with the names of people who completed the course.

import { LONGEST_NAME, type Person, type Rules } from "./certificates";
import type { Env } from "./env";
import { conflict, invalid, json } from "./http";
import { playerName } from "./names";

/** D1 keeps up to 2 MB in a row, and base64 is a third longer than the file. */
const LARGEST = 1024 * 1024;
/** Where the lines for the name start. The places of the names are made for this one design, so another PDF is refused. */
const DESIGN = ["/MediaBox [0 0 419.25 595.5]", "/Count 1 ", "1 0 0 1 95.08 458.7 Tm", "1 0 0 1 142.12 234.13 Tm"];

export const hasDesign = async (env: Env, roundId: string) => !!(await env.DB.prepare("SELECT 1 FROM attendance_designs WHERE round_id = ?1").bind(roundId).first());

export async function saveDesign(env: Env, roundId: string, pdf: unknown, now: number): Promise<void> {
  if (typeof pdf !== "string" || !pdf) throw invalid("Choose the PDF of the certificate.");
  let file: string;
  try {
    file = atob(pdf);
  } catch {
    throw invalid("The PDF could not be read.");
  }
  if (!file.startsWith("%PDF-")) throw invalid("This file is not a PDF.");
  if (file.length > LARGEST) throw invalid("The PDF can be up to 1 MB.");
  if (!DESIGN.every((part) => file.includes(part))) throw invalid("This is not the certificate of attendance that the names are placed for. Choose the original PDF, not a copy saved by another program.");
  await env.DB.prepare("INSERT INTO attendance_designs (round_id, pdf, added_at) VALUES (?1, ?2, ?3) ON CONFLICT (round_id) DO UPDATE SET pdf = excluded.pdf, added_at = excluded.added_at").bind(roundId, pdf, now).run();
}

export const removeDesign = (env: Env, roundId: string) => env.DB.prepare("DELETE FROM attendance_designs WHERE round_id = ?1").bind(roundId).run();

/** The name in Arabic letters, or "" to take it away. */
export function arabicName(value: unknown): string {
  if (typeof value === "string" && !value.trim()) return "";
  const name = playerName(value, LONGEST_NAME);
  if (!/\p{Script=Arabic}/u.test(name)) throw invalid("Write this name in Arabic letters.");
  return name;
}

/** All or nothing: with one person among them who did not complete the course, nobody's is given. */
export async function attendance(env: Env, roundId: string, rules: Rules, people: Person[]): Promise<Response> {
  if (!rules.given) throw conflict("off", "This quiz gives no certificates.");
  if (!people.every((one) => one.completed)) throw conflict("not_completed", "Only people marked as having completed the course get the certificate of attendance.");
  const design = await env.DB.prepare("SELECT pdf FROM attendance_designs WHERE round_id = ?1").bind(roundId).first<{ pdf: string }>();
  if (!design) throw conflict("no_design", "Add the PDF of the certificate of attendance first.");
  return json({ pdf: design.pdf, people: people.map((one) => ({ name: one.name, arabicName: one.arabicName ?? one.name })) });
}
