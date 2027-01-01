// The admin page's API, under /admin/api. Every route but the three for signing in needs a session, checked in one place.

import { randomKey, sha256 } from "./crypto";
import { approveDue, AUTOMATIC, tellPlayers, tellRounds } from "./approvals";
import { certificates } from "./admin-certificates";
import { canSend, sendAdminCode, sendInvite } from "./email";
import { type Env, room } from "./env";
import { clientAddress, conflict, emailAddress, empty, type Fields, HttpError, invalid, isObject, json, notFound, readJson, text, unauthorized, whole } from "./http";
import { DAY, limit, newCode, useCode } from "./limits";
import { orderIn } from "./order";
import { upcoming } from "./player";
import { type Asked, clash, type Config, configOf, currentRounds, findRound, isLocked, lastPlan, lockLead, pastRounds, planned, type Round, type RoundState, rulesOf, savePlan, startOf, usableCount } from "./rounds";
import { KEEP_AFTER_END } from "./room";
import { ANSWER_DAYS } from "./upkeep";
import { checkPlan, checkShared, type Language, LANGUAGES, type Plan, readSettings, type Settings, type Texts, writeSettings, writtenIn } from "./settings";

const SESSION = 7 * DAY, INVITE = 7 * DAY;

interface Admin { id: string; name: string; email: string }

/** A system admin may do everything. An admin too, except change or make system admins. An editor sees no users at all. */
const ROLES = ["system_admin", "admin", "editor"] as const;
type Role = (typeof ROLES)[number];
interface Me extends Admin { role: Role }
const ROLE_NAMES: Record<Role, string> = { system_admin: "system admin", admin: "admin", editor: "editor" };

const forbidden = (message: string) => new HttpError(403, "forbidden", message);
/** Whether someone may give this role, or change a user who has it. */
const mayManage = (me: Me, role: Role) => me.role === "system_admin" || (me.role === "admin" && role !== "system_admin");

export async function admin(request: Request, env: Env, ctx: ExecutionContext, path: string[]): Promise<Response> {
  const now = Date.now(), { method } = request;
  if (method !== "GET") {
    // A change only comes from this page itself: the cookie is never sent from other sites, and this checks it again.
    const origin = request.headers.get("origin");
    if (origin && new URL(origin).host !== new URL(request.url).host && origin !== env.PUBLIC_URL) throw new HttpError(403, "forbidden", "This is not allowed.");
    if (!request.headers.get("content-type")?.startsWith("application/json")) throw invalid("The request must be JSON.");
  }
  const on = (verb: string, ...pattern: string[]) => method === verb && pattern.length === path.length && pattern.every((part, index) => part === "*" || part === path[index]);

  if (on("POST", "code")) return askCode(request, env, ctx, now);
  if (on("POST", "signin")) return signIn(request, env, now);

  const me = await signedIn(request, env, now);
  if (!me) throw unauthorized();
  const a = path[1];

  if (on("GET", "me")) return json({ ...me, title: (await readSettings(env)).title });
  if (on("POST", "signout")) return signOut(request, env);

  if (on("GET", "quizzes")) return listQuizzes(env, now);
  if (on("POST", "quizzes")) return saveQuiz(request, env, me, now, null);
  if (on("GET", "quizzes", "*")) return showQuiz(env, now, a!, a === "new" ? new URL(request.url).searchParams.get("from") : null);
  if (on("GET", "quizzes", "*", "questions")) return drawnFor(env, a!);
  if (on("GET", "quizzes", "*", "live")) return liveQuiz(env, now, a!);
  if (on("PUT", "quizzes", "*")) return saveQuiz(request, env, me, now, a!);
  if (on("POST", "quizzes", "*", "cancel")) return cancelQuiz(env, me, now, a!);
  if (on("PUT", "settings")) return saveShared(request, env, me, now);

  if (on("GET", "players")) return listPlayers(request, env, now);
  if (on("POST", "players", "enroll")) return enroll(request, env, ctx, me, now);
  if (on("POST", "players", "enroll-last")) return enrollLast(request, env, ctx, me, now);
  if (on("POST", "players", "remove")) return removePlayer(request, env, me, now);
  if (on("GET", "auto-approve")) return json(await listAuto(env));
  if (on("POST", "auto-approve")) return addAuto(request, env, ctx, me, now);
  if (on("POST", "auto-approve", "remove")) return removeAuto(request, env, ctx, me, now);
  if (on("POST", "reports", "*")) return settleReport(request, env, me, now, path[1]!);

  if (on("GET", "questions")) return listQuestions(env);
  if (on("POST", "questions")) return saveQuestion(request, env, me, now, null);
  if (on("POST", "questions", "approve")) return settleQuestions(request, env, me, now, true);
  if (on("POST", "questions", "decline")) return settleQuestions(request, env, me, now, false);
  if (on("POST", "questions", "import")) return importQuestions(request, env, me, now);
  if (on("PUT", "questions", "*")) return saveQuestion(request, env, me, now, a!);
  if (on("POST", "questions", "*", "state")) return setState(request, env, me, now, a!);

  if (path[0] === "certificates") return certificates(request, env, me, now, path.slice(1));

  if (on("GET", "results")) return listResults(request, env);
  if (on("GET", "results", "*", "csv")) return download(env, a!);
  if (on("GET", "results", "*", "*")) return oneResult(env, a!, path[2]!);

  if (path[0] === "users" && me.role === "editor") throw forbidden("Editors cannot manage users.");
  if (on("GET", "users")) return listUsers(env, me);
  if (on("POST", "users")) return inviteUser(request, env, me, now);
  if (on("POST", "users", "*", "resend")) return resendInvite(env, me, now, a!);
  if (on("POST", "users", "*", "role")) return changeRole(request, env, me, now, a!);
  if (on("DELETE", "users", "*")) return removeUser(env, me, now, a!);

  if (on("GET", "history")) return history(request, env);
  throw notFound();
}

const log = (env: Env, me: Admin, now: number, what: string, playerId: string | null = null) =>
  env.DB.prepare("INSERT INTO changes (at, admin_id, text, player_id) VALUES (?1, ?2, ?3, ?4)").bind(now, me.id, what, playerId);

// MARK: Signing in

const COOKIE = "quiz_admin";
const cookie = (env: Env, value: string, seconds: number) =>
  ({ "set-cookie": `${COOKIE}=${value}; Path=/admin; Max-Age=${seconds}; HttpOnly; SameSite=Strict${env.ENVIRONMENT === "local" ? "" : "; Secure"}` });
const sessionKey = (request: Request) => new RegExp(`(?:^|;\\s*)${COOKIE}=([\\w-]+)`).exec(request.headers.get("cookie") ?? "")?.[1] ?? null;

async function signedIn(request: Request, env: Env, now: number): Promise<Me | null> {
  const key = sessionKey(request);
  if (!key) return null;
  return env.DB.prepare("SELECT admins.id, admins.name, admins.email, admins.role FROM admin_sessions JOIN admins ON admins.id = admin_sessions.admin_id WHERE hash = ?1 AND expires_at > ?2 AND admins.state = 'active'")
    .bind(await sha256(key), now).first<Me>();
}

/** Someone who may sign in: a user, or a person invited in the last 7 days. */
const mayEnter = (env: Env, email: string, now: number) =>
  env.DB.prepare("SELECT id, name, email FROM admins WHERE email = ?1 AND (state = 'active' OR (state = 'invited' AND invited_at > ?2))").bind(email, now - INVITE).first<Admin>();

/** The first user, a system admin, from the secret set when the service was installed. It does nothing once there is any user. */
async function firstAdmin(env: Env, email: string, now: number): Promise<void> {
  if (!env.FIRST_ADMIN_EMAIL || env.FIRST_ADMIN_EMAIL.trim().toLowerCase() !== email) return;
  await env.DB.prepare("INSERT INTO admins (id, name, email, state, invited_at, role) SELECT ?1, ?2, ?3, 'invited', ?4, 'system_admin' WHERE NOT EXISTS (SELECT 1 FROM admins)")
    .bind(crypto.randomUUID(), env.FIRST_ADMIN_NAME?.trim() || "First user", email, now).run();
}

async function askCode(request: Request, env: Env, ctx: ExecutionContext, now: number): Promise<Response> {
  const email = emailAddress((await readJson(request)).email);
  if (!canSend(env)) throw new HttpError(503, "not_configured", "Sending emails is not set up yet, so nobody can sign in.");
  await limit(env, `admin-address:${clientAddress(request)}`, 20, now);
  await limit(env, `admin-email:${email}`, 10, now);
  // The answer is the same, and as fast, whoever asks: nobody can find out who the admins are.
  ctx.waitUntil((async () => {
    await firstAdmin(env, email, now);
    if (!(await mayEnter(env, email, now))) return;
    await sendAdminCode(env, email, await newCode(env, "admin", email, now), (await readSettings(env)).title);
  })().catch((error) => console.error("admin code not sent", error instanceof Error ? error.message : error)));
  return empty();
}

async function signIn(request: Request, env: Env, now: number): Promise<Response> {
  const body = await readJson(request), email = emailAddress(body.email);
  await limit(env, `admin-verify:${clientAddress(request)}`, 40, now);
  await useCode(env, "admin", email, body.code, now);
  const user = await mayEnter(env, email, now);
  if (!user) throw unauthorized();
  const key = randomKey("a");
  await env.DB.batch([
    env.DB.prepare("UPDATE admins SET state = 'active', signed_in_at = ?2 WHERE id = ?1").bind(user.id, now),
    env.DB.prepare("INSERT INTO admin_sessions (hash, admin_id, expires_at) VALUES (?1, ?2, ?3)").bind(await sha256(key), user.id, now + SESSION),
  ]);
  return json(user, 200, cookie(env, key, SESSION / 1000));
}

async function signOut(request: Request, env: Env): Promise<Response> {
  await env.DB.prepare("DELETE FROM admin_sessions WHERE hash = ?1").bind(await sha256(sessionKey(request)!)).run();
  return json({}, 200, cookie(env, "", 0));
}

// MARK: Quizzes

/** Only from then on does the page show which questions were drawn for a quiz: whoever sees them earlier could tell a player. */
const ENDED: readonly RoundState[] = ["finished", "cancelled"];

/** The questions drawn for a quiz that has ended, as they were asked, also if they were changed or turned off since. */
async function drawnFor(env: Env, id: string): Promise<Response> {
  const row = await env.DB.prepare("SELECT state, starts_at, config, questions FROM rounds WHERE id = ?1").bind(id).first<{ state: RoundState; starts_at: number; config: string | null; questions: string | null }>();
  if (!row?.config || !row.questions || !ENDED.includes(row.state)) throw notFound();
  const { title, languages } = JSON.parse(row.config) as Config;
  return json({
    title, startsAt: row.starts_at, languages,
    questions: (JSON.parse(row.questions) as Asked[]).map(({ chapter, text, options, correct }) => ({ chapter, text, options: options.map((one) => one.text), correct: options.findIndex((one) => one.id === correct) })),
  });
}

/** The numbers of a quiz from when it locks until a day after its end, for the live screen. Only numbers and names: the questions come at the end. */
async function liveQuiz(env: Env, now: number, id: string): Promise<Response> {
  const round = await findRound(env, id), over = round && ["finished", "cancelled"].includes(round.state);
  // Not of an older one: it is no longer kept, and asking for it would make an empty one.
  const live = round && (round.state === "locked" || (over && (round.ends_at ?? 0) > now - KEEP_AFTER_END)) ? await room(env, round.id).watch() : null;
  if (!live) throw notFound();
  return json(live);
}

/** Who enrolled with a name only. Whoever enrolled with an email too, on the same phone, is among the registrations, and is not counted twice. */
const NAME_ONLY = "FROM named WHERE NOT EXISTS (SELECT 1 FROM registrations WHERE registrations.round_id = named.round_id AND registrations.device = named.device)";

/** Every quiz, the latest first, and what they share. `registered` is by email, `named` with a name only: the page adds them up. */
async function listQuizzes(env: Env, now: number): Promise<Response> {
  const settings = await readSettings(env), current = await planned(env, settings, now);
  const [rounds, winners, { zone }, approved, reports] = await Promise.all([
    env.DB.prepare(`SELECT id, starts_at AS startsAt, state, players, json_extract(COALESCE(config, plan), '$.title') AS title, config, plan, questions IS NOT NULL AS drawn,
      (SELECT COUNT(*) FROM registrations WHERE round_id = rounds.id) AS registered, (SELECT COUNT(*) ${NAME_ONLY} AND round_id = rounds.id) AS named,
      (SELECT COUNT(*) FROM registrations WHERE round_id = rounds.id AND enrolled = 1) AS approved, (SELECT COUNT(*) FROM results WHERE round_id = rounds.id AND enrolled = 1) AS prizePlayers FROM rounds ORDER BY starts_at DESC LIMIT 500`).all<{ id: string; startsAt: number; state: RoundState; players: number; title: string | null; config: string | null; plan: string | null; drawn: number; registered: number; named: number; approved: number; prizePlayers: number }>(),
    env.DB.prepare("SELECT round_id AS round, place, name, points FROM results WHERE place <= 3 AND points > 0 ORDER BY place, name").all<{ round: string; place: number; name: string; points: number }>(),
    lastPlan(env, settings),
    approvedByLanguage(env),
    env.DB.prepare("SELECT COUNT(DISTINCT round_id || name) AS n FROM reports").first<{ n: number }>(),
  ]);
  // Of a quiz with chosen questions, only those count.
  const chosenReady = new Map(await Promise.all(current.filter((one) => one.state === "open" && one.plan?.picked).map(async (one) => [one.id, await usableCount(env, one.plan!.languages, one.plan!.picked)] as const)));
  const won = new Map<string, object[]>();
  for (const { round, ...winner } of winners.results) won.set(round, [...(won.get(round) ?? []), winner]);
  return json({
    on: settings.on, rules: settings.rules, zone, reports: reports!.n, locked: current.some((one) => isLocked(one, settings, now)),
    quizzes: rounds.results.map(({ config, plan, drawn, ...round }) => ({
      ...round, drawn: !!drawn && ENDED.includes(round.state), questions: chosenReady.get(round.id) ?? questionsOf(round.state, config, plan, approved), state: stateOf(round.state, round.startsAt, now),
      // Registrations, and the results of some players, are deleted after 30 days, so then nobody knows how many there were.
      ...(round.startsAt < now - ANSWER_DAYS * DAY && { registered: null, named: null, approved: null, prizePlayers: null }),
      // Joining has opened, and it has not ended.
      live: round.state === "locked" && !!config && round.startsAt - (JSON.parse(config) as Config).joinSeconds * 1000 <= now,
      winners: won.get(round.id) ?? [],
    })),
  });
}

interface Approved { languages: string[]; n: number }
/** How many questions are approved, by the languages they are complete in, so that the page can count again as languages are ticked. */
async function approvedByLanguage(env: Env): Promise<Approved[]> {
  const rows = await env.DB.prepare("SELECT languages, COUNT(*) AS n FROM questions WHERE state = 'approved' GROUP BY languages").all<{ languages: string; n: number }>();
  return rows.results.map((row) => ({ languages: row.languages.split(","), n: row.n }));
}

/** How many questions a quiz has: those drawn for it, or before that, as many as it would get now. Null if none were ever drawn. */
function questionsOf(state: RoundState, config: string | null, plan: string | null, approved: Approved[]): number | null {
  if (state !== "open" || (!config && !plan)) return config ? (JSON.parse(config) as Config).questions : null;
  const { questions, languages } = config ? (JSON.parse(config) as Config) : configOf(JSON.parse(plan!) as Plan);
  return Math.min(questions, approved.filter((one) => languages.every((key) => one.languages.includes(key))).reduce((sum, one) => sum + one.n, 0));
}

/** The settings of a quiz that was held or cancelled, to run it again as a new one, with other questions. Those locked before quizzes had plans of their own have only their rules. */
function planAgain(round: Round, last: Omit<Plan, "date">): Omit<Plan, "date"> {
  if (round.plan) return { ...round.plan, picked: undefined };
  if (!round.config) return last;
  const { title, questions, answerSeconds, joinSeconds, points, maxPlayers, languages } = round.config;
  return { ...last, title, maxQuestions: questions, answerSeconds, joinSeconds, points, maxPlayers, languages };
}

/** One quiz, or what a new one starts from: the quiz created last, or the one it runs again, always without its date. */
async function showQuiz(env: Env, now: number, id: string, from: string | null = null): Promise<Response> {
  const settings = await readSettings(env), round = id === "new" ? null : await findRound(env, id);
  const again = from === null ? null : await findRound(env, from);
  if ((id !== "new" && !round) || (from !== null && !again)) throw notFound();
  const last = await lastPlan(env, settings);
  const plan = round?.plan ?? { ...(again ? planAgain(again, last) : last), date: null }, config = round ? rulesOf(round, settings) : configOf(plan);
  const [approved, ready, people] = await Promise.all([
    approvedByLanguage(env),
    usableCount(env, config.languages, round?.plan?.picked),
    env.DB.prepare(`SELECT COUNT(*) AS registered, COALESCE(SUM(enrolled), 0) AS enrolled, (SELECT COUNT(*) ${NAME_ONLY} AND round_id = ?1) AS named FROM registrations WHERE round_id = ?1`).bind(round?.id ?? "").first<{ registered: number; enrolled: number; named: number }>(),
  ]);
  return json({
    serverTime: now, on: settings.on, plan, email: canSend(env), rules: LANGUAGES.filter((key) => settings.rules?.[key]),
    approved,
    again: again && { id: again.id, startsAt: again.starts_at },
    // Only one that is planned can be changed.
    locked: !!round && (round.state !== "open" || isLocked(round, settings, now)),
    round: round && {
      // Its own title: an old quiz has no plan, and `plan` is then that of the last one.
      id: round.id, title: config.title, startsAt: round.starts_at, state: stateOf(round.state, round.starts_at, now),
      questions: round.state === "open" ? Math.min(config.questions, ready) : config.questions, ...people,
      // Of one that is still to lock too, so that the page can turn to it by itself.
      joinsAt: round.state === "open" || round.state === "locked" ? round.starts_at - config.joinSeconds * 1000 : null,
    },
  });
}

/** What the page calls the state of a quiz. */
const stateOf = (state: RoundState, startsAt: number, now: number) => (state === "open" ? "planned" : state === "locked" ? (now >= startsAt ? "running" : "starting") : state);

const LANGUAGE_NAMES: Record<Language, string> = { en: "English", ur: "Urdu", roman: "Roman Urdu" };
const NAMES: [keyof Plan, string, ((value: never) => string)?][] = [
  ["title", "the title"], ["date", "the date"], ["time", "the time"], ["zone", "the time zone"],
  ["picked", "the questions", (value?: string[]) => (value ? `${value.length} chosen ones` : "ones drawn from the pool")], ["maxQuestions", "max questions"], ["answerSeconds", "the answer time"], ["joinSeconds", "when joining opens"], ["points", "the points"], ["maxPlayers", "max players"],
  ["languages", "the allowed languages", (value: Language[]) => value.map((key) => LANGUAGE_NAMES[key]).join(", ")],
];

/** How long before its start a quiz can still be saved. */
const SOONEST = 30_000;

async function saveQuiz(request: Request, env: Env, me: Admin, now: number, id: string | null): Promise<Response> {
  const after = checkPlan(await readJson(request)), settings = await readSettings(env), before = id ? await findRound(env, id) : null;
  if (id && !before) throw notFound();
  const late = conflict("locked", "This quiz is about to start, or has started or ended, so it can no longer be changed.");
  if (before && (before.state !== "open" || before.pinned || isLocked(before, settings, now))) throw late;

  // The next minute on the clock is fine, unless it is almost there: the questions must be drawn and phones must hear of it.
  const at = startOf(after);
  if (at - now < SOONEST) throw invalid("Choose a date and time at least 1 minute from now.");
  // A quiz this close locks as it is saved, and one that locks while quizzes are off is not held.
  if (!settings.on && at - lockLead(after.joinSeconds) <= now) throw invalid("Turn quizzes on first: a quiz that starts this soon is not held while they are off.");
  const other = clash(await planned(env, settings, now), id, at, after, settings);
  if (other) throw conflict("taken", other.state === "cancelled" ? "A cancelled quiz is still shown on phones at that time. Choose another time." : `That is too close to “${rulesOf(other, settings).title}”. Leave time for one quiz to end before the next.`);

  if (after.picked) {
    const gone = after.picked.length - (await usableCount(env, after.languages, after.picked));
    if (gone) throw invalid(`${gone} of the chosen questions ${gone === 1 ? "is" : "are"} not approved, or not complete in every allowed language. Take ${gone === 1 ? "it" : "them"} out first.`);
  }
  const saved = await savePlan(env, id, after, at, now);
  if (!saved) throw id ? late : conflict("taken", "A quiz is already planned at that time.");
  const old = before?.plan, day = dayText(at, after.zone);
  const changes = !id ? [`Created “${after.title}”, ${day}, ${after.time}${after.picked ? `, with ${after.picked.length} chosen questions` : ""}`]
    : NAMES.filter(([key]) => String(old?.[key]) !== String(after[key])).map(([key, name, show = String as (value: never) => string]) => `Changed ${name}${old ? ` from ${show(old[key] as never)}` : ""} to ${show(after[key] as never)}, for the quiz of ${day}`);
  if (changes.length) await env.DB.batch(changes.map((what) => log(env, me, now, what)));
  return showQuiz(env, now, saved);
}

/** Whether the quiz is on, and the prize rules. */
async function saveShared(request: Request, env: Env, me: Admin, now: number): Promise<Response> {
  const after = checkShared(await readJson(request, 64 * 1024)), before = await readSettings(env);
  if ((await currentRounds(env, now)).some((one) => isLocked(one, before, now))) throw conflict("locked", "A quiz is about to start or is running. This can be changed when it has ended.");
  const changes: string[] = [];
  if (before.on !== after.on) changes.push(after.on ? "Turned the quiz on" : "Turned the quiz off");
  if (JSON.stringify(before.rules) !== JSON.stringify(after.rules)) changes.push(after.rules ? "Changed the prize rules" : "Removed the prize rules");
  if (changes.length) {
    await writeSettings(env, { ...before, ...after }, now);
    await env.DB.batch(changes.map((what) => log(env, me, now, what)));
  }
  return listQuizzes(env, now);
}

async function roundIn(env: Env, body: Fields): Promise<Round> {
  const round = typeof body.roundId === "string" ? await findRound(env, body.roundId) : null;
  if (!round) throw notFound();
  return round;
}

async function cancelQuiz(env: Env, me: Admin, now: number, id: string): Promise<Response> {
  const round = await roundIn(env, { roundId: id });
  const done = await env.DB.prepare("UPDATE rounds SET state = 'cancelled', ends_at = ?2 WHERE id = ?1 AND state IN ('open', 'locked')").bind(round.id, Math.max(round.starts_at, now)).run();
  if (!done.meta.changes) throw conflict("closed", "This quiz has already ended.");
  await room(env, round.id).cancel();
  await log(env, me, now, `Cancelled the quiz of ${dayText(round.starts_at, round.plan?.zone ?? (await readSettings(env)).zone)}`).run();
  return showQuiz(env, now, round.id);
}

const dayText = (at: number, zone: string) => new Intl.DateTimeFormat("en-GB", { timeZone: zone, weekday: "long", day: "numeric", month: "long" }).format(at);

// MARK: Players

async function listPlayers(request: Request, env: Env, now: number): Promise<Response> {
  const settings = await readSettings(env), all = await planned(env, settings, now), open = all.filter((one) => one.state !== "cancelled");
  const wanted = new URL(request.url).searchParams.get("round"), past = await pastRounds(env);
  // The next one, unless another is asked for. With none planned, the one held last.
  const round = (wanted === null ? null : [...all, ...past].find((one) => one.id === wanted) ?? await findRound(env, wanted)) ?? open[0] ?? all[0] ?? past[0] ?? null;
  const offered = [...open, ...past];
  // Also one that nobody is on the list of, if that is the one shown.
  if (round && !offered.some((one) => one.id === round.id)) offered.push(round);
  const [players, reports, last, named] = await Promise.all([
    env.DB.prepare(`SELECT players.id, COALESCE(certificates.name, players.name) AS name, players.name AS quizName, arabic_name AS arabicName, players.email, platform, enrolled, registered_at AS registeredAt FROM registrations JOIN players ON players.id = registrations.player_id
      LEFT JOIN certificates ON certificates.player_id = players.id AND certificates.round_id = registrations.round_id WHERE registrations.round_id = ?1 ORDER BY registered_at DESC`).bind(round?.id ?? "").all(),
    env.DB.prepare("SELECT MIN(reports.id) AS id, reports.name, COUNT(*) AS count, MAX(reports.at) AS at, rounds.starts_at AS startsAt FROM reports JOIN rounds ON rounds.id = reports.round_id GROUP BY reports.round_id, reports.name ORDER BY at DESC").all(),
    round ? lastEnrolled(env, round) : { ids: [], keptOut: 0 },
    env.DB.prepare(`SELECT name, platform, at ${NAME_ONLY} AND round_id = ?1 ORDER BY at DESC`).bind(round?.id ?? "").all(),
  ]);
  return json({
    round: round && { id: round.id, startsAt: round.starts_at, open: (round.state === "open" || round.state === "locked") && now < round.starts_at },
    rounds: offered.map((one) => ({ id: one.id, startsAt: one.starts_at, title: rulesOf(one, settings).title, state: stateOf(one.state, one.starts_at, now) })),
    players: players.results.map((row) => ({ ...row, enrolled: !!row.enrolled })), named: named.results, reports: reports.results, last: last.ids.length, lastKeptOut: last.keptOut,
  });
}

/** Players who were in the prize round last time, are registered now, and are not enrolled yet. Those an admin took out of this one are only counted. */
async function lastEnrolled(env: Env, round: Round): Promise<{ ids: string[]; keptOut: number }> {
  const rows = await env.DB.prepare(`SELECT player_id AS id, EXISTS (SELECT 1 FROM kept_out WHERE kept_out.round_id = ?1 AND kept_out.player_id = registrations.player_id) AS out FROM registrations WHERE round_id = ?1 AND enrolled = 0 AND player_id IN (
    SELECT player_id FROM registrations WHERE enrolled = 1 AND round_id = (SELECT id FROM rounds WHERE state = 'finished' AND starts_at < ?2 ORDER BY starts_at DESC LIMIT 1))`).bind(round.id, round.starts_at).all<{ id: string; out: number }>();
  const ids = rows.results.filter((row) => !row.out).map((row) => row.id);
  return { ids, keptOut: rows.results.length - ids.length };
}

const notStarted = (round: Round, now: number) => {
  if (round.state === "cancelled" || round.state === "finished" || round.state === "skipped" || now >= round.starts_at) throw conflict("closed", "This round has started or ended, so its list can no longer change.");
};

/** `enrolled` is approved for the prize round. What people read as "enrolled" is `registered` here. */
async function setEnrolled(env: Env, ctx: ExecutionContext, me: Admin, round: Round, ids: string[], enrolled: boolean, now: number): Promise<number> {
  const changed: string[] = [];
  const list = JSON.stringify(ids);
  const [rows] = await env.DB.batch<{ player_id: string }>([
    env.DB.prepare("UPDATE registrations SET enrolled = ?3 WHERE round_id = ?1 AND enrolled <> ?3 AND player_id IN (SELECT value FROM json_each(?2)) RETURNING player_id").bind(round.id, list, enrolled ? 1 : 0),
    // Somebody decided, so the auto-approve timer has nothing left to do for these: taken out stays out, until an admin enrolls them.
    env.DB.prepare("UPDATE registrations SET approve_at = NULL WHERE round_id = ?1 AND player_id IN (SELECT value FROM json_each(?2))").bind(round.id, list),
    env.DB.prepare(enrolled
      ? "DELETE FROM kept_out WHERE round_id = ?1 AND player_id IN (SELECT player_id FROM registrations WHERE round_id = ?1 AND player_id IN (SELECT value FROM json_each(?2)))"
      : "INSERT INTO kept_out (round_id, player_id) SELECT round_id, player_id FROM registrations WHERE round_id = ?1 AND player_id IN (SELECT value FROM json_each(?2)) ON CONFLICT DO NOTHING").bind(round.id, list),
  ]);
  changed.push(...rows!.results.map((row) => row.player_id));
  for (let from = 0; from < changed.length; from += 50) {
    await env.DB.batch(changed.slice(from, from + 50).map((id) => log(env, me, now, enrolled ? "Approved a player for the prize round" : "Took a player out of the prize round", id)));
  }
  // Also when nothing changed: someone still waiting to be approved automatically may just have been taken out.
  ctx.waitUntil(tellPlayers(env, round));
  return changed.length;
}

async function enroll(request: Request, env: Env, ctx: ExecutionContext, me: Admin, now: number): Promise<Response> {
  const body = await readJson(request), round = await roundIn(env, body);
  notStarted(round, now);
  if (typeof body.playerId !== "string" || typeof body.enrolled !== "boolean") throw invalid("The player is missing.");
  return json({ changed: await setEnrolled(env, ctx, me, round, [body.playerId], body.enrolled, now) });
}

async function enrollLast(request: Request, env: Env, ctx: ExecutionContext, me: Admin, now: number): Promise<Response> {
  const round = await roundIn(env, await readJson(request));
  notStarted(round, now);
  const { ids, keptOut } = await lastEnrolled(env, round);
  return json({ changed: await setEnrolled(env, ctx, me, round, ids, true, now), keptOut });
}

async function removePlayer(request: Request, env: Env, me: Admin, now: number): Promise<Response> {
  const body = await readJson(request), round = await roundIn(env, body);
  notStarted(round, now);
  if (typeof body.playerId !== "string") throw invalid("The player is missing.");
  const [, done] = await env.DB.batch([
    // They may register again, but are not approved automatically for this quiz any more.
    env.DB.prepare("INSERT INTO kept_out (round_id, player_id) SELECT round_id, player_id FROM registrations WHERE round_id = ?1 AND player_id = ?2 ON CONFLICT DO NOTHING").bind(round.id, body.playerId),
    env.DB.prepare("DELETE FROM registrations WHERE round_id = ?1 AND player_id = ?2").bind(round.id, body.playerId),
  ]);
  if (!done!.meta.changes) throw notFound();
  await room(env, round.id).forget(body.playerId);
  await log(env, me, now, "Removed a player from the round", body.playerId).run();
  return json({});
}

// The auto-approve list

const MOST_AT_ONCE = 500;

const listAuto = async (env: Env) => ({
  people: (await env.DB.prepare(`SELECT auto_approve.email, added_at AS addedAt, admins.name AS admin, players.name FROM auto_approve
    LEFT JOIN admins ON admins.id = admin_id LEFT JOIN players ON players.email = auto_approve.email ORDER BY added_at DESC, auto_approve.email`).all()).results,
});

/** The addresses in a pasted text: one on each line, or with commas, semicolons or spaces between them, also as "Name <address>". */
function addresses(value: unknown): string[] {
  const parts = typeof value === "string" ? value.split(/[,;\r\n]+/).flatMap((part) => /<([^<>]*)>/.exec(part)?.[1] ?? part.split(/\s+/)).map((part) => part.trim()).filter(Boolean) : [];
  if (!parts.length) throw invalid("Write at least one email address.");
  const good = new Set<string>(), bad = new Set<string>();
  for (const part of parts) {
    try { good.add(emailAddress(part)); } catch { bad.add(part.length > 60 ? `${part.slice(0, 60)}…` : part); }
  }
  if (bad.size) {
    const named = [...bad].slice(0, 10).join(", "), rest = bad.size - 10;
    throw invalid(`Nothing was added. ${bad.size === 1 ? "This is not an email address" : "These are not email addresses"}: ${named}${rest > 0 ? ` and ${rest} more` : ""}.`);
  }
  if (good.size > MOST_AT_ONCE) throw invalid(`Nothing was added. Add up to ${MOST_AT_ONCE} addresses at a time.`);
  return [...good];
}

/** Whoever is new on the list and already registered is enrolled at once. One who was on it before is left as they are: an admin may have taken them out. */
async function addAuto(request: Request, env: Env, ctx: ExecutionContext, me: Admin, now: number): Promise<Response> {
  const emails = addresses((await readJson(request, 256 * 1024)).emails), list = JSON.stringify(emails), { DB } = env;
  const before = (await DB.prepare("SELECT COUNT(*) AS n FROM auto_approve WHERE email IN (SELECT value FROM json_each(?1))").bind(list).first<{ n: number }>())!.n;
  const fresh = "email IN (SELECT value FROM json_each(?1)) AND email NOT IN (SELECT email FROM auto_approve)";
  const { players, rounds } = await approveDue(env, now, { by: me.id, emails, first: [
    DB.prepare(`UPDATE registrations SET approve_at = ?2 WHERE enrolled = 0 AND player_id IN (SELECT id FROM players WHERE ${fresh})`).bind(list, now),
    // An address is never written in the history: it would stay there after the player is deleted.
    DB.prepare(`INSERT INTO changes (at, admin_id, text, player_id) SELECT ?2, ?3, 'Put a player on the auto-approve list', id FROM players WHERE ${fresh}`).bind(list, now, me.id),
    DB.prepare(`INSERT INTO changes (at, admin_id, text) SELECT ?2, ?3, 'Put ' || CASE n WHEN 1 THEN 'an email' ELSE n || ' emails' END || ' on the auto-approve list, not enrolled before'
      FROM (SELECT COUNT(*) AS n FROM json_each(?1) WHERE value NOT IN (SELECT email FROM auto_approve) AND value NOT IN (SELECT email FROM players)) WHERE n > 0`).bind(list, now, me.id),
    DB.prepare("INSERT INTO auto_approve (email, added_at, admin_id) SELECT value, ?2, ?3 FROM json_each(?1) WHERE true ON CONFLICT DO NOTHING").bind(list, now, me.id),
  ] });
  if (rounds.length) ctx.waitUntil(tellRounds(env, rounds));
  return json({ ...(await listAuto(env)), added: emails.length - before, already: before, enrolled: players });
}

/** From now on. Whoever is enrolled already keeps the place. */
async function removeAuto(request: Request, env: Env, ctx: ExecutionContext, me: Admin, now: number): Promise<Response> {
  const email = emailAddress((await readJson(request)).email), { DB } = env;
  const [, waited] = await DB.batch<{ round_id: string }>([
    DB.prepare(`INSERT INTO changes (at, admin_id, text, player_id) SELECT ?2, ?3, CASE WHEN players.id IS NULL THEN 'Took an email off the auto-approve list' ELSE 'Took a player off the auto-approve list' END, players.id
      FROM auto_approve LEFT JOIN players ON players.email = auto_approve.email WHERE auto_approve.email = ?1`).bind(email, now, me.id),
    DB.prepare("UPDATE registrations SET approve_at = NULL WHERE approve_at IS NOT NULL AND player_id IN (SELECT id FROM players WHERE email = ?1) RETURNING round_id").bind(email),
    DB.prepare("DELETE FROM auto_approve WHERE email = ?1").bind(email),
  ]);
  // Whoever was waiting got no email yet, because of the planned approval.
  if (waited!.results.length) ctx.waitUntil(tellRounds(env, waited!.results.map((row) => row.round_id)));
  return json(await listAuto(env));
}

const HIDDEN = "Player";

/** A reported name is either fine, or hidden in the results and for the player from now on. */
async function settleReport(request: Request, env: Env, me: Admin, now: number, id: string): Promise<Response> {
  const { action } = await readJson(request);
  if (action !== "hide" && action !== "dismiss") throw invalid("Choose what to do with the report.");
  const report = await env.DB.prepare("SELECT round_id, name FROM reports WHERE id = ?1").bind(id).first<{ round_id: string; name: string }>();
  if (!report) throw notFound();
  const { DB } = env;
  if (action === "hide") {
    const owners = await DB.prepare("SELECT player_id FROM results WHERE round_id = ?1 AND name = ?2 AND place <= 3 AND player_id IS NOT NULL").bind(report.round_id, report.name).all<{ player_id: string }>();
    await DB.batch([
      DB.prepare("UPDATE players SET name = ?3 WHERE name = ?2 AND id IN (SELECT player_id FROM results WHERE round_id = ?1 AND name = ?2 AND place <= 3)").bind(report.round_id, report.name, HIDDEN),
      DB.prepare("UPDATE results SET name = ?3 WHERE round_id = ?1 AND name = ?2 AND place <= 3").bind(report.round_id, report.name, HIDDEN),
      // On the certificate too, also if they wrote another name there.
      DB.prepare("UPDATE certificates SET name = NULL, arabic_name = NULL, fixed = 1 WHERE round_id = ?1 AND player_id IN (SELECT value FROM json_each(?2))").bind(report.round_id, JSON.stringify(owners.results.map((row) => row.player_id))),
      ...owners.results.map((row) => log(env, me, now, "Hid a reported name", row.player_id)),
    ]);
  } else await log(env, me, now, "Dismissed a report about a name").run();
  await DB.prepare("DELETE FROM reports WHERE round_id = ?1 AND name = ?2").bind(report.round_id, report.name).run();
  return json({});
}

// MARK: Questions

interface QuestionRow { id: string; chapter: number; lesson: string | null; text: string; options: string; correct: number; languages: string; state: string; asked: number; answered_right: number; updated_at: number }

/** The text to call a question by, in the first language that has it. */
const said = (words: Texts) => LANGUAGES.map((key) => words[key]).find(Boolean) ?? "";
const short = (words: Texts) => (said(words).length > 80 ? `${said(words).slice(0, 80)}…` : said(words));

const shown = ({ text: words, options, answered_right, languages, updated_at, ...row }: QuestionRow) => ({ ...row, updatedAt: updated_at, languages: languages ? languages.split(",") : [], right: answered_right, text: JSON.parse(words), options: JSON.parse(options) });
const COLUMNS = "id, chapter, lesson, text, options, correct, languages, state, asked, answered_right, updated_at";

async function listQuestions(env: Env): Promise<Response> {
  const rows = await env.DB.prepare(`SELECT ${COLUMNS} FROM questions ORDER BY chapter, created_at, id`).all<QuestionRow>();
  return json({ questions: rows.results.map(shown) });
}

function texts(value: unknown, name: string, max: number): Texts {
  if (!isObject(value)) throw invalid(`${name} is missing.`);
  const read = (key: string) => {
    const words = typeof value[key] === "string" ? (value[key] as string).trim() : "";
    if (words.length > max) throw invalid(`${name} can have up to ${max} characters.`);
    return words;
  };
  return { en: read("en"), ur: read("ur"), roman: read("roman") };
}

const incomplete = () => invalid("Write the question and all four answers in at least one language before approving it.");

/** A question as the page sent it, checked, and the languages it is complete in. */
function readQuestion(body: Fields) {
  const chapter = whole(body.chapter, "The chapter", 1, 11), correct = whole(body.correct, "The right answer", 0, 3);
  const lesson = body.lesson === null || body.lesson === "" || body.lesson === undefined ? null : text(body.lesson, "The lesson", 10);
  if (lesson && !/^\d{1,2}\.\d{1,2}$/.test(lesson)) throw invalid("Choose the lesson from the list.");
  if (!Array.isArray(body.options) || body.options.length !== 4) throw invalid("A question has four answers.");
  const question = { text: texts(body.text, "The question", 300), options: body.options.map((option, index) => texts(option, `Answer ${"ABCD"[index]}`, 160)) };
  if (!said(question.text)) throw invalid("Write the question in at least one language.");
  for (const key of LANGUAGES) {
    const written = question.options.map((option) => option[key]!.toLowerCase()).filter(Boolean);
    if (new Set(written).size < written.length) throw invalid("Two answers are the same.");
  }
  return { ...question, chapter, lesson, correct, languages: writtenIn(question).join(",") };
}

async function saveQuestion(request: Request, env: Env, me: Admin, now: number, id: string | null): Promise<Response> {
  const body = await readJson(request), question = readQuestion(body), { chapter, lesson, correct, languages } = question;
  if (body.approve === true && !languages) throw incomplete();

  const words = JSON.stringify(question.text), options = JSON.stringify(question.options), called = short(question.text);
  if (!id) {
    id = crypto.randomUUID();
    await env.DB.batch([
      env.DB.prepare("INSERT INTO questions (id, chapter, lesson, text, options, correct, languages, state, created_at, updated_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?9, ?7, ?8, ?8)").bind(id, chapter, lesson, words, options, correct, body.approve === true ? "approved" : "waiting", now, languages),
      log(env, me, now, `Added${body.approve === true ? " and approved" : ""} a question: ${called}`),
    ]);
  } else {
    const before = await env.DB.prepare(`SELECT ${COLUMNS} FROM questions WHERE id = ?1`).bind(id).first<QuestionRow>();
    if (!before) throw notFound();
    const changed = before.text !== words || before.options !== options || before.correct !== correct;
    // What was approved is the exact words, so other words need approving again.
    const state = body.approve === true ? "approved" : changed && before.state === "approved" ? "waiting" : before.state;
    await env.DB.batch([
      // A question with other words starts its count again.
      env.DB.prepare(`UPDATE questions SET chapter = ?2, lesson = ?3, text = ?4, options = ?5, correct = ?6, languages = ?9, state = ?7, updated_at = ?8${changed ? ", asked = 0, answered_right = 0" : ""} WHERE id = ?1`).bind(id, chapter, lesson, words, options, correct, state, now, languages),
      log(env, me, now, `Changed${state === "approved" && before.state !== "approved" ? " and approved" : ""} a question: ${called}`),
    ]);
  }
  return json(shown((await env.DB.prepare(`SELECT ${COLUMNS} FROM questions WHERE id = ?1`).bind(id).first<QuestionRow>())!));
}

const IMPORT = 500;

/**
 * Adds and changes the questions of an Excel file, which the page has read: all of them, or none if one is not right. With
 * `check` it changes nothing and says what is wrong with which row. Nothing is approved here, and as in the editor, an
 * approved question with other words needs approval again.
 */
async function importQuestions(request: Request, env: Env, me: Admin, now: number): Promise<Response> {
  // Under what D1 takes as one value, 2 MB, also with every quote mark escaped once more.
  const body = await readJson(request, 900 * 1024), list = body.questions;
  if (!Array.isArray(list) || !list.length || list.length > IMPORT) throw invalid(`Import 1 to ${IMPORT} questions at a time.`);
  const bank = (await env.DB.prepare(`SELECT ${COLUMNS} FROM questions`).all<QuestionRow>()).results;
  const byId = new Map(bank.map((one) => [one.id, one])), known = new Set(bank.map((one) => one.text + one.options)), seen = new Set<string>();
  const problems: { row: unknown; message: string }[] = [], add: Fields[] = [], change: Fields[] = [];
  for (const one of list) {
    if (!isObject(one)) throw invalid("A question is missing.");
    try {
      const { text: named, options: four, ...rest } = readQuestion(one), words = JSON.stringify(named), options = JSON.stringify(four);
      if (one.id === null || one.id === undefined) {
        // The same words again, as when an import is sent twice, add nothing.
        if (known.has(words + options)) continue;
        known.add(words + options);
        // One millisecond apart, so that they stay in the order of the file.
        add.push({ ...rest, id: crypto.randomUUID(), text: words, options, at: now + add.length, log: `Added a question from Excel: ${short(named)}` });
        continue;
      }
      const before = byId.get(String(one.id));
      if (!before || seen.has(before.id)) throw invalid("Its ID is not in the question bank, or is there twice.");
      seen.add(before.id);
      if (before.updated_at !== one.updatedAt) throw conflict("changed", "Someone changed this question just now. Choose the file again.");
      const changed = before.text !== words || before.options !== options || before.correct !== rest.correct;
      change.push({ ...rest, id: before.id, text: words, options, changed, state: changed && before.state === "approved" ? "waiting" : before.state, log: `Changed a question from Excel: ${short(named)}` });
    } catch (error) {
      if (!(error instanceof HttpError)) throw error;
      problems.push({ row: one.row ?? null, message: error.message });
    }
  }
  if (body.check === true) return json({ problems });
  if (problems.length) throw invalid(`Row ${problems[0]!.row}: ${problems[0]!.message} Nothing was imported.`);
  const history = "INSERT INTO changes (at, admin_id, text) SELECT ?2, ?3, value ->> 'log' FROM json_each(?1)";
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO questions (id, chapter, lesson, text, options, correct, languages, state, created_at, updated_at)
      SELECT value ->> 'id', value ->> 'chapter', value ->> 'lesson', value ->> 'text', value ->> 'options', value ->> 'correct', value ->> 'languages', 'waiting', value ->> 'at', ?2 FROM json_each(?1)`).bind(JSON.stringify(add), now),
    env.DB.prepare(history).bind(JSON.stringify(add), now, me.id),
    env.DB.prepare(`UPDATE questions SET chapter = one.value ->> 'chapter', lesson = one.value ->> 'lesson', text = one.value ->> 'text', options = one.value ->> 'options', correct = one.value ->> 'correct',
      languages = one.value ->> 'languages', state = one.value ->> 'state', updated_at = ?2, asked = CASE WHEN one.value ->> 'changed' THEN 0 ELSE asked END, answered_right = CASE WHEN one.value ->> 'changed' THEN 0 ELSE answered_right END
      FROM json_each(?1) AS one WHERE questions.id = one.value ->> 'id'`).bind(JSON.stringify(change), now),
    env.DB.prepare(history).bind(JSON.stringify(change), now, me.id),
  ]);
  const rows = await env.DB.prepare(`SELECT ${COLUMNS} FROM questions ORDER BY chapter, created_at, id`).all<QuestionRow>();
  return json({ added: add.length, changed: change.length, questions: rows.results.map(shown) });
}

async function setState(request: Request, env: Env, me: Admin, now: number, id: string): Promise<Response> {
  const { state } = await readJson(request);
  if (state !== "approved" && state !== "waiting" && state !== "off") throw invalid("The state is missing.");
  const row = await env.DB.prepare(`SELECT ${COLUMNS} FROM questions WHERE id = ?1`).bind(id).first<QuestionRow>();
  if (!row) throw notFound();
  const question = shown(row);
  if (state === "approved" && !question.languages.length) throw incomplete();
  const did = state === "approved" ? "Approved" : state === "off" ? "Turned off" : row.state === "approved" ? "Disapproved" : "Turned on, waiting for approval,";
  await env.DB.batch([
    env.DB.prepare("UPDATE questions SET state = ?2, updated_at = ?3 WHERE id = ?1").bind(id, state, now),
    log(env, me, now, `${did} a question: ${short(question.text)}`),
  ]);
  return json({ ...question, state, updatedAt: now });
}

/**
 * Approves several that need approval, or disapproves several approved ones, which then need approval again. Each comes with
 * the `updatedAt` the admin saw: one that was changed since then has other words than they read, so it is left alone. One that
 * is off or complete in no language is never approved here.
 */
async function settleQuestions(request: Request, env: Env, me: Admin, now: number, approve: boolean): Promise<Response> {
  const { questions } = await readJson(request, 64 * 1024);
  if (!Array.isArray(questions) || !questions.length || questions.length > 500) throw invalid("Choose 1 to 500 questions.");
  const seen = JSON.stringify(questions.map((one) => {
    if (!isObject(one) || typeof one.id !== "string" || !Number.isInteger(one.updatedAt)) throw invalid("Choose the questions from the list.");
    return { id: one.id, updatedAt: one.updatedAt };
  }));
  const these = `${approve ? "state = 'waiting' AND languages <> ''" : "state = 'approved'"} AND EXISTS (SELECT 1 FROM json_each(?1) WHERE value ->> 'id' = questions.id AND value ->> 'updatedAt' = questions.updated_at)`;
  const [, done] = await env.DB.batch([
    // One line for each in the history, as when they are approved one by one.
    env.DB.prepare(`INSERT INTO changes (at, admin_id, text) SELECT ?2, ?3, '${approve ? "Approved" : "Disapproved"} a question: ' || CASE WHEN length(called) > 80 THEN substr(called, 1, 80) || '…' ELSE called END
      FROM (SELECT COALESCE(NULLIF(text ->> 'en', ''), NULLIF(text ->> 'ur', ''), text ->> 'roman') AS called FROM questions WHERE ${these} ORDER BY chapter, created_at, id)`).bind(seen, now, me.id),
    env.DB.prepare(`UPDATE questions SET state = '${approve ? "approved" : "waiting"}', updated_at = ?2 WHERE ${these}`).bind(seen, now),
  ]);
  const rows = await env.DB.prepare(`SELECT ${COLUMNS} FROM questions ORDER BY chapter, created_at, id`).all<QuestionRow>();
  return json({ done: done!.meta.changes, questions: rows.results.map(shown) });
}

// MARK: Results

interface ResultRow { id: string; name: string; email: string | null; platform: string; registered: number; enrolled: number; points: number; right: number; missed: number; ms: number; place: number | null; answers: string | null; /** The position of the first question they got: more than 0 for someone who joined late. */ first: number }

const RESULTS = `SELECT entry_id AS id, results.name, players.email, platform, registered, enrolled, points, right_count AS right, missed, total_ms AS ms, place, answers, first FROM results
  LEFT JOIN players ON players.id = results.player_id WHERE round_id = ?1`;

/** Whether a question had been before this player joined, so that they never got it. */
const isBefore = (row: ResultRow, config: Config, total: number) => {
  const before = new Set(orderIn(config.mixed, row.id, total).slice(0, row.first));
  return (question: number) => before.has(question);
};

const played = async (env: Env, id: string) => {
  const row = await env.DB.prepare("SELECT id, starts_at, config, questions FROM rounds WHERE id = ?1 AND state = 'finished'").bind(id).first<{ id: string; starts_at: number; config: string; questions: string }>();
  if (!row) throw notFound();
  return { id: row.id, startsAt: row.starts_at, config: JSON.parse(row.config) as Config, questions: JSON.parse(row.questions) as Asked[] };
};

async function listResults(request: Request, env: Env): Promise<Response> {
  const rounds = (await env.DB.prepare("SELECT id, starts_at AS startsAt, players FROM rounds WHERE state = 'finished' AND players > 0 ORDER BY starts_at DESC LIMIT 60").all<{ id: string; startsAt: number }>()).results;
  const id = new URL(request.url).searchParams.get("round") ?? rounds[0]?.id;
  if (!id) return json({ rounds, round: null, results: [] });
  const round = await played(env, id);
  const rows = await env.DB.prepare(`${RESULTS} ORDER BY points DESC, place IS NULL, place, total_ms`).bind(id).all<ResultRow>();
  return json({
    rounds, round: { id: round.id, startsAt: round.startsAt, title: round.config.title, questions: round.questions.length },
    results: rows.results.map(({ answers, ...row }) => ({ ...row, wrong: round.questions.length - row.first - row.right - row.missed, registered: !!row.registered, enrolled: !!row.enrolled, kept: answers !== null })),
  });
}

async function oneResult(env: Env, roundId: string, entry: string): Promise<Response> {
  const round = await played(env, roundId), row = await env.DB.prepare(`${RESULTS} AND entry_id = ?2`).bind(roundId, entry).first<ResultRow>();
  if (!row) throw notFound();
  const answers: ([string, number] | null)[] | null = row.answers ? JSON.parse(row.answers) : null;
  const before = isBefore(row, round.config, round.questions.length);
  return json({
    name: row.name,
    answers: answers && round.questions.map((question, index) => {
      const [choice, ms] = answers[index] ?? [null, null], option = question.options.find((one) => one.id === choice);
      return { question: said(question.text), correct: said(question.options.find((one) => one.id === question.correct)!.text), choice: option ? said(option.text) : null, right: choice === question.correct, ms, before: before(index) };
    }),
  });
}

/** One value of a CSV file. Text that a spreadsheet would run as a formula is kept as text. */
const cell = (value: string | number | null) => {
  const words = value === null ? "" : String(value);
  const safe = typeof value === "string" && /^[=+\-@\t\r]/.test(words) ? `'${words}` : words;
  return /[",\r\n]/.test(safe) ? `"${safe.replace(/"/g, '""')}"` : safe;
};

async function download(env: Env, roundId: string): Promise<Response> {
  const round = await played(env, roundId), rows = await env.DB.prepare(`${RESULTS} ORDER BY points DESC, place IS NULL, place, total_ms`).bind(roundId).all<ResultRow>();
  const lines = [["Place", "Name", "Email", "Prize round", "Phone", "Points", "Right", "Wrong", "Missed", "Questions", "Average seconds", "Total seconds", ...round.questions.map((_, index) => `Q${index + 1}`)]] as (string | number | null)[][];
  for (const row of rows.results) {
    const answers: ([string, number] | null)[] | null = row.answers ? JSON.parse(row.answers) : null;
    const before = isBefore(row, round.config, round.questions.length);
    lines.push([
      row.place, row.name, row.email, row.enrolled ? "Approved" : row.registered ? "Not approved" : "Just playing", row.platform === "ios" ? "iPhone" : "Android", row.points, row.right, round.questions.length - row.first - row.right - row.missed, row.missed, round.questions.length - row.first,
      row.right ? (row.ms / row.right / 1000).toFixed(1) : null, (row.ms / 1000).toFixed(1),
      ...round.questions.map((question, index) => (!answers ? null : before(index) ? "not asked" : !answers[index] ? "missed" : answers[index]![0] === question.correct ? "right" : "wrong")),
    ]);
  }
  // The mark at the start tells Excel that names are UTF-8.
  return new Response(`\uFEFF${lines.map((line) => line.map(cell).join(",")).join("\r\n")}\r\n`, {
    headers: { "content-type": "text/csv; charset=utf-8", "cache-control": "no-store", "content-disposition": `attachment; filename="quiz-${new Date(round.startsAt).toISOString().slice(0, 10)}.csv"` },
  });
}

// MARK: Users

async function listUsers(env: Env, me: Me): Promise<Response> {
  const rows = await env.DB.prepare("SELECT id, name, email, role, state, invited_at AS invitedAt, signed_in_at AS signedInAt FROM admins WHERE state <> 'removed' ORDER BY state, name").all<{ id: string; role: Role; state: string; invitedAt: number }>();
  return json({ roles: ROLES.filter((role) => mayManage(me, role)), users: rows.results.map((row) => ({ ...row, me: row.id === me.id, mayChange: row.id !== me.id && mayManage(me, row.role), expired: row.state === "invited" && row.invitedAt <= Date.now() - INVITE })), email: canSend(env) });
}

const roleIn = (me: Me, value: unknown): Role => {
  const role = ROLES.find((one) => one === value);
  if (!role) throw invalid("Choose a role.");
  if (!mayManage(me, role)) throw forbidden("Only a system admin can make someone a system admin.");
  return role;
};

/** The user someone wants to change, if they may. */
async function managed(env: Env, me: Me, id: string): Promise<Me> {
  const user = await env.DB.prepare("SELECT id, name, email, role FROM admins WHERE id = ?1 AND state <> 'removed'").bind(id).first<Me>();
  if (!user) throw notFound();
  if (!mayManage(me, user.role)) throw forbidden("Only a system admin can change or remove a system admin.");
  return user;
}
/** Asked again inside each change, in case a role changed in the meantime: ?1 is the user, ?2 whoever is changing them. */
const STILL_MAY = "id = ?1 AND state <> 'removed' AND EXISTS (SELECT 1 FROM admins AS mine WHERE mine.id = ?2 AND mine.state = 'active' AND (mine.role = 'system_admin' OR (mine.role = 'admin' AND admins.role <> 'system_admin')))";

async function changeRole(request: Request, env: Env, me: Me, now: number, id: string): Promise<Response> {
  const role = roleIn(me, (await readJson(request)).role);
  if (id === me.id) throw conflict("yourself", "You cannot change your own role. Ask another user to do it.");
  const user = await managed(env, me, id);
  if (user.role !== role) {
    const done = await env.DB.prepare(`UPDATE admins SET role = ?3 WHERE ${STILL_MAY}`).bind(id, me.id, role).run();
    if (!done.meta.changes) throw notFound();
    await log(env, me, now, `Changed ${user.name} from ${ROLE_NAMES[user.role]} to ${ROLE_NAMES[role]}`).run();
  }
  return listUsers(env, me);
}

async function inviteUser(request: Request, env: Env, me: Me, now: number): Promise<Response> {
  const body = await readJson(request), name = text(body.name, "The full name", 80), email = emailAddress(body.email), role = roleIn(me, body.role);
  if (/[\p{Cc}<>]/u.test(name)) throw invalid("The full name has signs that are not allowed.");
  if (!canSend(env)) throw new HttpError(503, "not_configured", "Sending emails is not set up yet, so nobody can be invited.");
  // Someone removed before can be invited again.
  const added = await env.DB.prepare(`INSERT INTO admins (id, name, email, state, invited_at, role) VALUES (?1, ?2, ?3, 'invited', ?4, ?5)
    ON CONFLICT (email) DO UPDATE SET name = excluded.name, role = excluded.role, state = 'invited', invited_at = excluded.invited_at, signed_in_at = NULL WHERE admins.state = 'removed'`).bind(crypto.randomUUID(), name, email, now, role).run();
  if (!added.meta.changes) throw conflict("already_user", "This email is already in the list.");
  await log(env, me, now, `Invited ${name} as ${ROLE_NAMES[role]}`).run();
  await sendInvite(env, email, name, me.name, (await readSettings(env)).title);
  return listUsers(env, me);
}

async function resendInvite(env: Env, me: Me, now: number, id: string): Promise<Response> {
  await managed(env, me, id);
  await limit(env, `invite:${id}`, 5, now);
  const user = await env.DB.prepare("UPDATE admins SET invited_at = ?2 WHERE id = ?1 AND state = 'invited' RETURNING id, name, email").bind(id, now).first<Admin>();
  if (!user) throw notFound();
  await sendInvite(env, user.email, user.name, me.name, (await readSettings(env)).title);
  return listUsers(env, me);
}

async function removeUser(env: Env, me: Me, now: number, id: string): Promise<Response> {
  if (id === me.id) throw conflict("yourself", "You cannot remove yourself. Ask another user to do it.");
  await managed(env, me, id);
  // Whoever is still a user when this runs: two people removing each other at once cannot both succeed.
  const user = await env.DB.prepare(`UPDATE admins SET state = 'removed' WHERE ${STILL_MAY} RETURNING name, email`).bind(id, me.id).first<Admin>();
  if (!user) throw notFound();
  await env.DB.batch([
    env.DB.prepare("DELETE FROM admin_sessions WHERE admin_id = ?1").bind(id),
    env.DB.prepare("DELETE FROM codes WHERE purpose = 'admin' AND email = ?1").bind(user.email),
    log(env, me, now, `Removed ${user.name} from the users`),
  ]);
  return listUsers(env, me);
}

// MARK: History

/** Older lines say "enrolled" for approved and "registered" for enrolled. They stay as they were saved, and are shown in today's words. */
const inTodaysWords = (text: string) => text
  .replace(/^Enrolled a player for the prize(?=$|, from the auto-approve list$)/, "Approved a player for the prize round")
  .replace(/ on the auto-approve list, not registered before$/, " on the auto-approve list, not enrolled before");

async function history(request: Request, env: Env): Promise<Response> {
  const before = Number(new URL(request.url).searchParams.get("before")) || Number.MAX_SAFE_INTEGER;
  const changes = await env.DB.prepare(`SELECT changes.id, at, CASE admin_id WHEN '${AUTOMATIC}' THEN 'Automatic' ELSE admins.name END AS admin, text, players.email AS player FROM changes LEFT JOIN admins ON admins.id = admin_id LEFT JOIN players ON players.id = player_id WHERE changes.id < ?1 ORDER BY changes.id DESC LIMIT 101`).bind(before).all<{ id: number; text: string }>();
  return json({ changes: changes.results.slice(0, 100).map((one) => ({ ...one, text: inTodaysWords(one.text) })), more: changes.results.length > 100 });
}
