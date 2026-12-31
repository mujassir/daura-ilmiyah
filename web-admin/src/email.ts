import { type Env, isLocal } from "./env";
import { HttpError } from "./http";

export const canSend = (env: Env) => isLocal(env) || (!!env.EMAIL && !!env.EMAIL_FROM);

const escape = (value: string) => value.replace(/[&<>"]/g, (sign) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[sign]!);

/** What an email says, once for apps that show plain text only and once with its looks. */
interface Mail { text: string; html: string }

/** Sends one email, with Cloudflare's email sending. Locally it is kept in `local_mail` instead. */
async function send(env: Env, to: string, subject: string, { text, html }: Mail): Promise<void> {
  if (isLocal(env)) {
    await env.DB.prepare("INSERT INTO local_mail (at, recipient, subject, body) VALUES (?1, ?2, ?3, ?4)").bind(Date.now(), to, subject, text).run();
    if (env.ENVIRONMENT === "local") console.log(`[email kept, not sent] to ${to}: ${subject}`);
    return;
  }
  if (!env.EMAIL || !env.EMAIL_FROM) throw new HttpError(503, "not_configured", "Sending emails is not set up yet.");
  try {
    await env.EMAIL.send({ from: { name: env.EMAIL_FROM_NAME || "Daura-e-Ilmiyah", email: env.EMAIL_FROM }, to, subject, text, html });
  } catch (error) {
    // Never the address: it can be in what the sending service says.
    console.error("email failed", String(error instanceof Error ? error.message : error).replace(/[^\s@<>"'(]+@[^\s@<>"')]+/g, "(address)"));
    throw new HttpError(502, "email_failed", "The email could not be sent. Check the address and try again.");
  }
}

/** Simple paragraphs, with a button before the last one if there is one. */
function plain(lines: string[], button?: { label: string; url: string }): Mail {
  const paragraph = (line: string) => `<p style="margin:0 0 16px">${escape(line)}</p>`;
  return {
    text: [...lines.slice(0, -1), ...(button ? [`${button.label}: ${button.url}`] : []), ...lines.slice(-1)].join("\n\n"),
    html: `<div style="font:16px/1.5 ${FONT};color:#232930;max-width:520px">${lines.slice(0, -1).map(paragraph).join("")}${
      button ? `<p style="margin:0 0 16px"><a href="${escape(button.url)}" style="display:inline-block;padding:12px 20px;border-radius:10px;background:#1F6438;color:#fff;font-weight:600;text-decoration:none">${escape(button.label)}</a></p>` : ""
    }${lines.slice(-1).map(paragraph).join("")}</div>`,
  };
}

const FONT = "-apple-system,'Segoe UI',Roboto,Arial,sans-serif", FIXED = "ui-monospace,Menlo,Consolas,'Courier New',monospace";
/** Background and text of each part, in light and in dark mode. */
const COLORS = {
  page: ["#F2F4F3", "#232930", "#14181B", "#E8EAED"], card: ["#FFFFFF", "#232930", "#1E2327", "#E8EAED"], mark: ["#1F6438", "#FFFFFF", "#2F7D4C", "#FFFFFF"],
  gray: ["#F0F2F4", "#232930", "#2B3137", "#E8EAED"], amber: ["#FFF3D3", "#5A4100", "#40330F", "#F8DF9F"], green: ["#E1F3E7", "#17492A", "#173A25", "#BCE8CA"],
} as const;
type Tone = keyof typeof COLORS;
/** The inline colors are the light ones; `class` lets dark mode change them, in the apps that can. */
const colored = (tone: Tone) => `class="${tone}" bgcolor="${COLORS[tone][0]}" style="background-color:${COLORS[tone][0]};color:${COLORS[tone][1]};`;
const DARK = Object.entries(COLORS).map(([tone, [, , back, front]]) => `.${tone}{background-color:${back}!important;color:${front}!important}`).join("") + ".small{color:#A9B1BA!important;border-color:#3A4148!important}.code{color:#7FD49B!important}.codebox{border-color:#3E9A60!important}";

/** A paragraph; a box with a bold line and a normal one; a code in a box; or numbered steps. */
type Part = string | { tone: "gray" | "amber" | "green"; bold: string; then: string } | { code: string } | { steps: string[] };
/** Mail apps look for these words right before a code, to offer to copy it. */
const CODE_LABEL = "Your verification code";
const asText = (one: Part) => typeof one === "string" ? one : "code" in one ? `${CODE_LABEL}\n${one.code}` : "steps" in one ? one.steps.map((step, index) => `${index + 1}. ${step}`).join("\n") : `${one.bold}\n${one.then}`;

/** The look of the emails: the quiz's name with a mark (left out for codes), a heading, the parts, and a small note under a line. Tables and inline styles, because mail apps ignore much else. */
function layout(title: string | null, heading: string, parts: Part[], note: string): Mail {
  const table = (inside: string, more = "") => `<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0"${more}>${inside}</table>`;
  const gap = `<div style="height:16px;line-height:16px;font-size:16px">&nbsp;</div>`;
  const part = (one: Part) => {
    if (typeof one === "string") return `<p style="margin:0 0 16px;font:16px/1.5 ${FONT}">${escape(one)}</p>`;
    // The code stays one piece of text, so that it can be recognized and copied: only letter-spacing sets the digits apart.
    if ("code" in one) return table(`<tr><td class="codebox" align="center" style="padding:16px 8px;border:2px solid #1F6438;border-radius:12px;text-align:center"><div class="small" style="color:#5F6872;font:14px/20px ${FONT}">${CODE_LABEL}</div><div class="code" style="padding-left:6px;color:#1F6438;font:700 40px/52px ${FIXED};letter-spacing:6px;white-space:nowrap;-webkit-user-select:all;user-select:all">${escape(one.code)}</div></td></tr>`) + gap;
    if ("steps" in one) return table(one.steps.map((step, index) => `<tr><td width="28" valign="top" style="width:28px;padding-bottom:8px;font:600 16px/1.5 ${FONT}">${index + 1}.</td><td valign="top" style="padding-bottom:8px;font:16px/1.5 ${FONT}">${escape(step)}</td></tr>`).join("")) + `<div style="height:8px;line-height:8px;font-size:8px">&nbsp;</div>`;
    return table(`<tr><td ${colored(one.tone)}padding:14px 16px;border-radius:10px;font:16px/1.5 ${FONT}"><strong>${escape(one.bold)}</strong><br>${escape(one.then)}</td></tr>`) + gap;
  };
  const html = `<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="color-scheme" content="light dark"><meta name="supported-color-schemes" content="light dark"><meta name="format-detection" content="telephone=no,date=no,address=no,email=no"><title>${escape(heading)}</title><style>:root{color-scheme:light dark;supported-color-schemes:light dark}@media (prefers-color-scheme:dark){${DARK}}</style></head><body ${colored("page")}margin:0;padding:0">${
    table(`<tr><td align="center" ${colored("page")}padding:20px 12px"><!--[if mso]><table role="presentation" width="520" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->${
      table(`<tr><td align="left" ${colored("card")}padding:24px 20px;border-radius:14px;overflow-wrap:anywhere">${
        title === null ? "" : `<table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" width="28" height="28" ${colored("mark")}width:28px;height:28px;border-radius:8px;font:16px/28px ${FONT}" aria-hidden="true">★</td><td style="padding-left:10px;font:600 14px/20px ${FONT}">${escape(title)}</td></tr></table>`
      }<h1 style="margin:${title === null ? 0 : 16}px 0 16px;font:700 24px/1.25 ${FONT}">${escape(heading)}</h1>${parts.map(part).join("")
      }<p class="small" style="margin:4px 0 0;padding-top:16px;border-top:1px solid #DDE1E5;color:#5F6872;font:13px/1.5 ${FONT}">${escape(note)}</p></td></tr>`, ` style="max-width:520px"`)
    }<!--[if mso]></td></tr></table><![endif]--></td></tr>`)
  }</body></html>`;
  // On lines of their own: mail servers may break a line that is longer than 998 characters.
  return { text: [...(title === null ? [] : [title]), heading, ...parts.map(asText), note].join("\n\n"), html: html.replace(/></g, ">\n<") };
}

const SECRET = "Never share this code. If you did not ask for it, you can ignore this email.";
/** No other long number may be in these two, or a mail app could offer to copy the wrong one. */
export const sendCode = (env: Env, to: string, code: string, title: string) => send(env, to, `${code} is your ${title} code`, layout(null, "Confirm your email", [
  { code },
  { steps: ["Go back to Daura-e-Ilmiyah.", "Enter the code within 10 minutes.", "You’re enrolled. An admin then approves players for the prize round."] },
], SECRET));

export const sendAdminCode = (env: Env, to: string, code: string, title: string) => send(env, to, `${code} is your ${title} admin code`, layout(null, "Sign in to the admin page", [
  { code },
  "Enter this code on the admin page to sign in. It works for 10 minutes.",
], SECRET));

/** To someone who only wants their certificates in the app. */
export const sendCertificateCode = (env: Env, to: string, code: string) => send(env, to, `${code} is your Daura-e-Ilmiyah code`, layout(null, "Confirm your email", [
  { code },
  { steps: ["Go back to Daura-e-Ilmiyah.", "Enter the code within 10 minutes.", "Your quizzes and certificates are then in the app."] },
], SECRET));

export const sendCertificate = (env: Env, to: string, name: string, course: string, url: string) => send(env, to, `Your certificate: ${course}`, plain([
  `Assalamu alaikum ${name},`,
  `Your certificate for ${course} is ready. Open it to print it or save it as a PDF. Save it soon: the link does not stay for ever.`,
  "It is also in the Daura-e-Ilmiyah app, under My certificates, once you confirm this email address there. If your name is not right, tell the organiser.",
], { label: "Open your certificate", url }));

/** The gray box with the day, and under it like "3:00 PM, Riyadh time (GMT+3)". An email cannot know where it is read, so the zone is named. */
function dayAndTime(at: number, zone: string): Part {
  const say = (language: string, options: Intl.DateTimeFormatOptions) => new Intl.DateTimeFormat(language, { timeZone: zone, ...options });
  const day = say("en-GB", { weekday: "long", day: "numeric", month: "long", year: "numeric" }).format(at).replace(",", "");
  const time = say("en-US", { hour: "numeric", minute: "2-digit" }).format(at).replace(/\s/g, " ");
  const ahead = say("en-US", { timeZoneName: "shortOffset" }).formatToParts(at).find((part) => part.type === "timeZoneName")!.value;
  return { tone: "gray", bold: day, then: `${time}, ${zone === "UTC" ? "UTC" : `${zone.split("/").at(-1)!.replaceAll("_", " ")} time (${ahead})`}` };
}

const NEXT = "If you win, we contact you at this address. Open Daura-e-Ilmiyah and tap Join when joining opens, just before the start.";
const NOTE = "The app shows the day and time where you are. You get this email because you enrolled with this address.";

/**
 * After signing up. In the code, the database and the API `registered` is what people read as "enrolled", and `enrolled` is "approved
 * for the prize round". Not for someone whose approval is planned: they get only the next one, once it has happened.
 */
export const sendRegistered = (env: Env, to: string, name: string, title: string, startsAt: number, zone: string) => send(env, to, `You’re enrolled for ${title}`, layout(title, "You’re enrolled", [
  `Assalamu alaikum ${name},`,
  `You are enrolled for ${title}.`,
  dayAndTime(startsAt, zone),
  { tone: "amber", bold: "Waiting for approval", then: "You are not in the prize round yet: an admin approves players before the quiz, and we email you when you are approved." },
  NEXT,
], `${NOTE} You can cancel or delete your enrollment in the app.`));

/** After an approval for the prize round, which the code calls `enrolled`. */
export const sendEnrolled = (env: Env, to: string, name: string, title: string, startsAt: number, zone: string) => send(env, to, `You’re in the prize round of ${title}`, layout(title, "You’re in the prize round", [
  `Assalamu alaikum ${name},`,
  `You are approved for the prize round of ${title}.`,
  dayAndTime(startsAt, zone),
  { tone: "green", bold: "Approved for the prize round", then: "You can win 1st, 2nd or 3rd place." },
  NEXT,
], `${NOTE} You can delete your enrollment in the app.`));

export const sendInvite = (env: Env, to: string, name: string, from: string, title: string) => send(env, to, `You’re invited to manage ${title}`, plain([
  `Assalamu alaikum ${name},`,
  `${from} invited you to the ${title} admin page. Sign in with this email address. We will send you a code each time, so there is no password.`,
  "The invite works for 7 days. If you did not expect it, you can ignore this email.",
], { label: "Open the admin page", url: `${env.PUBLIC_URL}/admin/` }));
