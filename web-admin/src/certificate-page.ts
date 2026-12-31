// The page of one certificate, for whoever has no app: it shows it, and prints it or saves it as a PDF. The picture under the words is in
// public/certificate, the same as in the apps; the places of the words are the same there too.

import { type Certificate, type Result, RESULT_WORDS, said, rulesFor, personIn } from "./certificates";
import type { Env } from "./env";
import { findRound } from "./rounds";
import { readSettings } from "./settings";

const escape = (value: string) => value.replace(/[&<>"]/g, (sign) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[sign]!);
/** 2027-01-29 as 29 January 2027. */
export const dayWords = (day: string) => new Intl.DateTimeFormat("en-GB", { timeZone: "UTC", day: "numeric", month: "long", year: "numeric" }).format(Date.parse(`${day}T00:00:00Z`));
/** "Sifat Salat an-Nabi ﷺ Course" is a course on "Sifat Salat an-Nabi ﷺ". */
export const topicOf = (course: string) => course.replace(/\s+course$/i, "");

/** The words of a certificate. A part in ** is bold. */
export function sentence({ kind, course, quizDate }: Certificate): string[] {
  if (kind === "course") return ["has successfully completed the", `**${course}**.`];
  if (kind === "both") return [`has completed the **${course}**`, `and passed its quiz on **${dayWords(quizDate!)}**.`];
  return [`has passed the quiz on **${topicOf(course)}**.`];
}

const units = (n: number) => `calc(${n} / 1123 * 100cqw)`;

/** One line, with its middle at x and y of the picture. */
function words(text: string, x: number, y: number, size: number, width: number, weight = 400, white = false) {
  const plain = text.replaceAll("**", "");
  // About how wide it is, so that a long name gets smaller letters and stays in its box.
  const fits = Math.min(size, width / ([...plain].length * 0.53));
  // The sign as a picture: fonts draw it at very different sizes. Its measures are those of the picture.
  const sign = `<img src="/certificate/saw${white ? "-white" : ""}.png" alt="ﷺ">`;
  const parts = text.split("**").map((part, index) => { const inside = escape(part).replaceAll("ﷺ", sign); return index % 2 ? `<b>${inside}</b>` : inside; }).join("");
  return `<div class="line" dir="auto" style="left:${units(x)};top:${units(y)};font-size:${units(fits)};font-weight:${weight}${white ? ";color:#fff" : ""}">${parts}</div>`;
}

function drawing(one: Certificate): string {
  const seal = one.result && "123".includes(one.result) ? `<img class="seal" src="/certificate/seal${one.result}.png" alt="">` : "";
  const lines = sentence(one), [size, at] = one.kind === "course" ? [27, [538, 579]] : one.kind === "both" ? [25, [500, 541]] : [27, [516]];
  return `<div class="certificate" role="img" aria-label="${escape(spoken(one))}"><img class="under" src="/certificate/${one.kind}.png" alt="">${seal}${words(one.course, 561.5, 203, 36, 540, 700, true)}${words(one.name, 622, 425, 31, 590, 600)}${
    lines.map((line, index) => words(line, 561.5, at[index]!, size, 900)).join("")}${one.result ? words(RESULT_WORDS[one.result as Result], 622, one.kind === "both" ? 615 : 608, 26, 200, 600) : ""}${
    one.instructor ? words(one.instructor, 561.5, 699, 25, 320, 700) : words(`Quiz date **${dayWords(one.quizDate!)}**`, 561.5, 690, 18, 400)}</div>`;
}

const spoken = (one: Certificate) => [`${one.kind === "quiz" ? "Quiz Certificate" : "Certificate of Completion"}. This is to certify that ${one.name}`, ...sentence(one)].join(" ").replaceAll("**", "")
  + (one.result ? ` Result: ${RESULT_WORDS[one.result]}.` : "") + (one.instructor ? ` ${one.instructor}, Course Instructor.` : ` Quiz date: ${dayWords(one.quizDate!)}.`);

const page = (title: string, inside: string, status = 200) => new Response(`<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${escape(title)}</title><style>
@page{size:A4 landscape;margin:0}
body{margin:0;background:#F2F4F3;color:#232930;font:16px/1.5 -apple-system,'Segoe UI',Roboto,Arial,sans-serif;text-align:center}
main{max-width:1123px;margin:0 auto;padding:16px}
.certificate{position:relative;container-type:inline-size;aspect-ratio:1123/794;color:#07514E;line-height:1.2;font-family:ui-serif,Cambria,'Noto Serif','Times New Roman',serif;font-variant-numeric:lining-nums}
.under{position:absolute;inset:0;width:100%;height:100%}.seal{position:absolute;left:82.1%;top:17.38%;width:12.47%;height:23.43%}
.line{position:absolute;transform:translate(-50%,-50%);white-space:nowrap}.line img{height:.965em;vertical-align:-.147em}
button{margin:20px 0 8px;min-height:48px;padding:0 24px;border:0;border-radius:12px;background:#1F6438;color:#fff;font:600 17px/1 inherit;font-size:17px;cursor:pointer}
button:focus-visible{outline:3px solid #C99A3B;outline-offset:2px}
@media print{body{background:none}main{max-width:none;padding:0}.off{display:none}.certificate{width:100vw}img,.certificate{print-color-adjust:exact;-webkit-print-color-adjust:exact}}
</style></head><body><main>${inside}</main></body></html>`, {
  status,
  headers: {
    "content-type": "text/html; charset=utf-8", "cache-control": "no-store", "referrer-policy": "no-referrer", "x-robots-tag": "noindex", "x-content-type-options": "nosniff",
    "content-security-policy": "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; script-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
  },
});

export const show = (one: Certificate) => page(`Certificate of ${one.name}`, `${drawing(one)}<div class="off"><button id="print" type="button">Print or save as PDF</button><p>In the print window, choose “Save as PDF” to keep it.</p></div><script src="/certificate/print.js"></script>`);
export const nothing = () => page("Certificate", "<h1>This certificate is not here</h1><p>It may not be approved yet, or it was taken back. Ask the organiser.</p>", 404);

/** By its secret address, from an email or the app. */
export async function open(env: Env, id: string): Promise<Response> {
  const row = await env.DB.prepare("SELECT round_id, player_id, entry_id FROM certificates WHERE id = ?1").bind(id).first<{ round_id: string; player_id: string | null; entry_id: string | null }>();
  const round = row && (await findRound(env, row.round_id));
  if (!row || !round) return nothing();
  const rules = await rulesFor(env, round.id), person = await personIn(env, round.id, row.player_id ? `p:${row.player_id}` : row.entry_id ? `e:${row.entry_id}` : `c:${id}`, rules);
  const one = person && said(round, await readSettings(env), rules, person);
  return one?.state === "ready" ? show(one) : nothing();
}
