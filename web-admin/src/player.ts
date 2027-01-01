// What the apps call, apart from the live round itself (room.ts). The contract is in API.md.

import { randomKey, sha256 } from "./crypto";
import { approveDue, approveWait, mailRegistered, tellRounds } from "./approvals";
import { type Certificate, ensure, keyOf, personIn, rulesFor, said } from "./certificates";
import { canSend, sendCertificateCode, sendCode } from "./email";
import { approvals, type Env, isLocal, room } from "./env";
import { bearer, clientAddress, conflict, deviceId, emailAddress, empty, type Fields, HttpError, invalid, json, notFound, platformName, readJson, unauthorized } from "./http";
import { limit, newCode, useCode } from "./limits";
import { playerName } from "./names";
import { orderIn } from "./order";
import { type Asked, type Config, currentRounds, findRound, planned, type Round, rulesOf, usableCount } from "./rounds";
import { readSettings, type Settings } from "./settings";

export interface Player { id: string; email: string; name: string }

export async function playerOf(request: Request, env: Env): Promise<Player | null> {
  const token = bearer(request);
  if (!token) return null;
  return env.DB.prepare("SELECT players.id, players.email, players.name FROM player_tokens JOIN players ON players.id = player_tokens.player_id WHERE player_tokens.hash = ?1").bind(await sha256(token)).first<Player>();
}

/** The round phones show. A cancelled one is shown until its time, and then the one after it is shown too. */
export const upcoming = (rounds: Round[]) => {
  const [first = null, ...rest] = rounds;
  return { first, following: first?.state === "cancelled" ? rest.find((one) => one.state !== "cancelled") ?? null : null };
};

/** What a phone is told about its player. `rounds` are the current ones, earliest first. */
async function me(env: Env, player: Player, rounds: Round[], settings: Settings) {
  const { first, following } = upcoming(rounds);
  const [rows, listed] = await Promise.all([
    env.DB.prepare("SELECT round_id, enrolled, approve_at FROM registrations WHERE player_id = ?1").bind(player.id).all<{ round_id: string; enrolled: number; approve_at: number | null }>(),
    // Somebody an admin took out of the quiz that is shown is not invited to it.
    env.DB.prepare("SELECT 1 FROM auto_approve WHERE email = ?1 AND NOT EXISTS (SELECT 1 FROM kept_out WHERE round_id = ?2 AND player_id = ?3)").bind(player.email, first?.id ?? "", player.id).first(),
  ]);
  const mine = new Map(rows.results.map((row) => [row.round_id, { enrolled: !!row.enrolled, approvesAt: row.enrolled ? null : row.approve_at }]));
  const shown = first ? mine.get(first.id) : undefined;
  return {
    // `registered`: shown as enrolled. `enrolled`: approved for the prize round.
    name: player.name, email: player.email, registered: !!shown, enrolled: !!shown?.enrolled, followingRegistered: !!following && mine.has(following.id),
    // Whether they are on the auto-approve list, and may be approved for the quiz that is shown. Said only to the player who confirmed that email.
    invited: !!listed, approvesAt: first?.state === "cancelled" ? null : shown?.approvesAt ?? null,
    // The apps keep their reminders by this list, so it has every one of them, also those after the round that is shown.
    rounds: settings.on ? rounds.filter((one) => one.state !== "cancelled" && mine.has(one.id)).map((one) => ({
      id: one.id, title: titleOf(one, settings), startsAt: one.starts_at, joinOpensAt: joinOpensAt(one, settings), ...mine.get(one.id)!,
    })) : [],
  };
}

/** Approves this player if that should have happened by now: the timer may be late, and it must be done before the start. */
async function catchUp(env: Env, ctx: ExecutionContext, player: Player, rounds: Round[], settings: Settings, now: number): Promise<void> {
  try {
    const waiting = (await env.DB.prepare("SELECT round_id, approve_at FROM registrations WHERE player_id = ?1 AND approve_at IS NOT NULL").bind(player.id).all<{ round_id: string; approve_at: number }>()).results;
    if (!waiting.length) return;
    const joining = rounds.find((one) => one.state !== "cancelled" && now >= joinOpensAt(one, settings) && waiting.some((row) => row.round_id === one.id));
    if (!joining && !waiting.some((row) => row.approve_at <= now)) return;
    const done = await approveDue(env, now, { emails: [player.email], round: joining?.id });
    ctx.waitUntil(tellRounds(env, done.rounds).catch((error) => console.error("approved, but not told", error instanceof Error ? error.message : error)));
  } catch (error) {
    console.error("approval not caught up", error instanceof Error ? error.message : error);
  }
}

const joinOpensAt = (round: Round, settings: Settings) => round.starts_at - rulesOf(round, settings).joinSeconds * 1000;

const titleOf = (round: Round | null, settings: Settings) => (round ? rulesOf(round, settings).title : settings.title);

export async function next(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  const now = Date.now(), settings = await readSettings(env);
  const [rounds, player, last] = await Promise.all([
    settings.on ? planned(env, settings, now) : [],
    playerOf(request, env),
    env.DB.prepare("SELECT id, starts_at FROM rounds WHERE state = 'finished' AND players > 0 ORDER BY starts_at DESC LIMIT 1").first<{ id: string; starts_at: number }>(),
  ]);
  if (player) await catchUp(env, ctx, player, rounds, settings, now);
  const { first, following } = upcoming(rounds);
  let round = null;
  if (first) {
    const config = rulesOf(first, settings), opens = joinOpensAt(first, settings);
    const state = first.state === "cancelled" ? "cancelled" : now >= first.starts_at ? "running" : now >= opens ? "joining" : "open";
    // Until the round is locked, fewer usable questions than the setting means a shorter round.
    const questions = first.state === "locked" ? config.questions : Math.min(config.questions, (await usableCount(env, config.languages, first.plan?.picked)) || config.questions);
    const live = state === "joining" || state === "running" ? await room(env, first.id).status() : null;
    round = {
      id: first.id, startsAt: first.starts_at, joinOpensAt: opens, registerClosesAt: opens, state, questions,
      answerSeconds: config.answerSeconds, points: config.points,
      joined: live?.joined ?? 0, current: state === "cancelled" ? null : live?.current ?? { index: 0, opensAt: first.starts_at },
      languages: config.languages,
    };
  }
  return json({
    serverTime: Date.now(), on: settings.on, title: titleOf(first, settings), rules: settings.rules, round,
    following: following && { id: following.id, startsAt: following.starts_at, languages: rulesOf(following, settings).languages },
    lastResults: last?.id ?? null, lastResultsStartsAt: last?.starts_at ?? null, me: player && (await me(env, player, rounds, settings)),
  });
}

export async function code(request: Request, env: Env): Promise<Response> {
  const body = await readJson(request), email = emailAddress(body.email), device = deviceId(body.device), now = Date.now();
  if (!canSend(env)) throw new HttpError(503, "not_configured", "Enrolling is not available yet.");
  // Per phone and per address first, so that nobody can fill a stranger's inbox.
  const loose = isLocal(env) && env.ENVIRONMENT === "local" ? 100 : 1;
  await limit(env, `code-device:${device}`, 5 * loose, now);
  await limit(env, `code-address:${clientAddress(request)}`, 20 * loose, now);
  await limit(env, `code-email:${email}`, 5 * loose, now);
  if (body.for === "certificates") {
    await sendCertificateCode(env, email, await newCode(env, "player", email, now));
    return empty();
  }
  const [settings, rounds] = await Promise.all([readSettings(env), currentRounds(env, now)]);
  await sendCode(env, email, await newCode(env, "player", email, now), titleOf(rounds.find((one) => one.state !== "cancelled") ?? null, settings));
  return empty();
}

export async function register(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  const body = await readJson(request), now = Date.now();
  const [settings, rounds] = await Promise.all([readSettings(env), currentRounds(env, now)]);
  const round = rounds.find((one) => one.id === body.roundId);
  let player = await playerOf(request, env);
  if (bearer(request) && !player) throw unauthorized();

  if (body.cancel === true) {
    if (!player) throw unauthorized();
    if (typeof body.roundId !== "string") throw notFound();
    // From the start to the end, who is in the prize round is fixed, so there is nothing left to cancel.
    if (!round || round.state === "cancelled" || now < round.starts_at) {
      await env.DB.prepare("DELETE FROM registrations WHERE round_id = ?1 AND player_id = ?2").bind(body.roundId, player.id).run();
      if (round) await room(env, round.id).forget(player.id);
    }
    return json({ me: await me(env, player, rounds, settings) });
  }

  const name = playerName(body.name), device = deviceId(body.device), platform = platformName(body.platform);
  if (!settings.on || !round || round.state === "cancelled" || now >= joinOpensAt(round, settings)) throw conflict("closed", "Enrolling for this round has closed. You can still join in the last minute and just play.");

  // Checked before the code is used up, so that a player can try again with the same code.
  const email = player?.email ?? emailAddress(body.email);
  const other = await env.DB.prepare("SELECT 1 FROM registrations JOIN players ON players.id = registrations.player_id WHERE round_id = ?1 AND device = ?2 AND players.email <> ?3").bind(round.id, device, email).first();
  if (other) throw conflict("already_registered", "Somebody else is enrolled on this phone for this round.");
  const max = rulesOf(round, settings).maxPlayers;
  const room_ = await env.DB.prepare("SELECT COUNT(*) AS n, MAX(CASE WHEN players.email = ?2 THEN 1 ELSE 0 END) AS mine FROM registrations JOIN players ON players.id = registrations.player_id WHERE round_id = ?1").bind(round.id, email).first<{ n: number; mine: number | null }>();
  const full = conflict("full", "This round is full. You can enroll for the next one.");
  if (room_!.n >= max && !room_!.mine) throw full;

  let token = bearer(request);
  if (!player) {
    await limit(env, `verify-address:${clientAddress(request)}`, env.ENVIRONMENT === "local" ? 4000 : 40, now);
    await useCode(env, "player", email, body.code, now);
    player = (await env.DB.prepare("INSERT INTO players (id, email, name, created_at, active_at) VALUES (?1, ?2, ?3, ?4, ?4) ON CONFLICT (email) DO UPDATE SET active_at = excluded.active_at RETURNING id, email, name")
      .bind(crypto.randomUUID(), email, name, now).first<Player>())!;
    await adopt(env, player);
    token = randomKey("q");
    await env.DB.prepare("INSERT INTO player_tokens (hash, player_id, created_at) VALUES (?1, ?2, ?3)").bind(await sha256(token), player.id, now).run();
  }
  // Without a whole minute left before joining opens, someone on the auto-approve list is approved at once.
  const later = now + approveWait(env), approveAt = later >= joinOpensAt(round, settings) ? now : later;
  let entry: { registered_at: number; approve_at: number | null } | undefined;
  try {
    const [, added] = await env.DB.batch<{ registered_at: number; approve_at: number | null }>([
      env.DB.prepare("UPDATE players SET name = ?2, active_at = ?3 WHERE id = ?1").bind(player.id, name, now),
      env.DB.prepare(`INSERT INTO registrations (round_id, player_id, device, platform, registered_at, approve_at, told) SELECT ?1, ?2, ?3, ?4, ?5, planned, CASE WHEN planned IS NULL THEN 0 ELSE 2 END
        FROM (SELECT CASE WHEN EXISTS (SELECT 1 FROM auto_approve WHERE email = ?7) AND NOT EXISTS (SELECT 1 FROM kept_out WHERE round_id = ?1 AND player_id = ?2) THEN ?8 END AS planned)
        WHERE EXISTS (SELECT 1 FROM registrations WHERE round_id = ?1 AND player_id = ?2) OR (SELECT COUNT(*) FROM registrations WHERE round_id = ?1) < ?6
        ON CONFLICT (round_id, player_id) DO UPDATE SET device = excluded.device, platform = excluded.platform RETURNING registered_at, approve_at`).bind(round.id, player.id, device, platform, now, max, email, approveAt),
    ]);
    entry = added!.results[0];
    if (!entry) throw full;
  } catch (error) {
    if (error instanceof Error && /UNIQUE constraint failed: registrations/.test(error.message)) throw conflict("already_registered", "Somebody else is enrolled on this phone for this round.");
    throw error;
  }
  // Only a new registration: a changed name neither starts the minute again nor sends anything.
  if (entry.registered_at === now) await registered(env, ctx, { ...player, name }, round, settings, entry.approve_at, now);
  return json({ token, me: await me(env, { ...player, name }, rounds, settings) });
}

/**
 * An enrollment with a name only, so that admins see who means to come. It holds no place in the quiz, and joining does not need it.
 * The phone sends it again for another name.
 */
export async function named(request: Request, env: Env): Promise<Response> {
  const body = await readJson(request), device = deviceId(body.device), now = Date.now();
  if (typeof body.roundId !== "string") throw invalid("The quiz is missing.");
  await limit(env, `named-device:${device}`, 30, now);
  await limit(env, `named-address:${clientAddress(request)}`, 200, now);
  // Always possible, also when the quiz is over: it is their name.
  if (body.cancel === true) {
    await env.DB.prepare("DELETE FROM named WHERE round_id = ?1 AND device = ?2").bind(body.roundId, device).run();
    return empty();
  }
  const name = playerName(body.name), platform = platformName(body.platform);
  const [settings, rounds] = await Promise.all([readSettings(env), currentRounds(env, now)]);
  const round = rounds.find((one) => one.id === body.roundId);
  if (!settings.on || !round || round.state === "cancelled" || now >= joinOpensAt(round, settings)) throw conflict("closed", "Enrolling for this round has closed. You can still join and just play.");
  const kept = await env.DB.prepare(`INSERT INTO named (round_id, device, name, platform, at) SELECT ?1, ?2, ?3, ?4, ?5
    WHERE EXISTS (SELECT 1 FROM named WHERE round_id = ?1 AND device = ?2) OR (SELECT COUNT(*) FROM named WHERE round_id = ?1) < ?6
    ON CONFLICT (round_id, device) DO UPDATE SET name = excluded.name, platform = excluded.platform RETURNING at`).bind(round.id, device, name, platform, now, rulesOf(round, settings).maxPlayers).first();
  if (!kept) throw conflict("full", "The list of this round is full. You can still join and just play.");
  return empty();
}

/** What follows a new registration. The player is registered by now, so nothing here may fail the request. */
async function registered(env: Env, ctx: ExecutionContext, player: Player, round: Round, settings: Settings, approveAt: number | null, now: number): Promise<void> {
  let decided: string[] = [];
  try {
    if (approveAt !== null && approveAt <= now) decided = (await approveDue(env, now, { emails: [player.email] })).rounds;
    else if (approveAt !== null) await approvals(env).plan(approveAt);
  } catch (error) {
    // Whatever is still waiting is found by the timer in upkeep.ts.
    console.error("approval not planned", error instanceof Error ? error.message : error);
  }
  ctx.waitUntil((async () => {
    // With an approval planned or done they get one email, about that; see `tellPlayers`.
    if (approveAt === null) await mailRegistered(env, round, settings, player);
    await tellRounds(env, decided);
  })().catch((error) => console.error("email after registering not sent", error instanceof Error ? error.message : error)));
}

/** Removes a player's email, name and answers everywhere. Only the points of past rounds stay, without a name. */
export async function erase(env: Env, playerId: string, now: number): Promise<void> {
  const { DB } = env;
  const player = await DB.prepare("SELECT email FROM players WHERE id = ?1").bind(playerId).first<{ email: string }>();
  await DB.batch([
    DB.prepare("DELETE FROM player_tokens WHERE player_id = ?1").bind(playerId),
    // The same phones, before what links them to the player is gone.
    DB.prepare("DELETE FROM named WHERE device IN (SELECT device FROM registrations WHERE player_id = ?1)").bind(playerId),
    DB.prepare("DELETE FROM registrations WHERE player_id = ?1").bind(playerId),
    DB.prepare("DELETE FROM codes WHERE purpose = 'player' AND email = ?1").bind(player?.email ?? ""),
    DB.prepare("DELETE FROM certificates WHERE player_id = ?1 OR email = ?2").bind(playerId, player?.email ?? ""),
    DB.prepare("DELETE FROM kept_out WHERE player_id = ?1").bind(playerId),
    DB.prepare("DELETE FROM auto_approve WHERE email = ?1").bind(player?.email ?? ""),
    DB.prepare("DELETE FROM reports WHERE EXISTS (SELECT 1 FROM results WHERE results.round_id = reports.round_id AND results.name = reports.name AND results.player_id = ?1)").bind(playerId),
    DB.prepare("UPDATE results SET name = 'Deleted player', player_id = NULL, key_hash = NULL, answers = NULL WHERE player_id = ?1").bind(playerId),
    DB.prepare("UPDATE changes SET player_id = NULL WHERE player_id = ?1").bind(playerId),
    DB.prepare("DELETE FROM players WHERE id = ?1").bind(playerId),
  ]);
  for (const round of await currentRounds(env, now)) if (round.state === "locked") await room(env, round.id).forget(playerId);
}

export async function remove(request: Request, env: Env): Promise<Response> {
  const player = await playerOf(request, env);
  if (!player) throw unauthorized();
  await erase(env, player.id, Date.now());
  return empty();
}

interface ResultRow { entry_id: string; name: string; registered: number; enrolled: number; points: number; right_count: number; total_ms: number; place: number | null; answers: string | null; /** The position of the first question they got. */ first: number }

export interface Shown { place: number; name: string; points: number; /** In the prize round. False: only shown, because fewer than three prize players had a point. */ prize: boolean }

/**
 * The top three as everyone who played sees them. The prize players with a place come first, whatever anyone else scored. Spots that
 * are left go to the best of the others, who just played or were not approved: shown, but without a place of their own and without a
 * prize. Nobody is shown with 0 points. Players equal in points and time share a spot, so there can be more than three.
 */
export async function topThree(env: Env, roundId: string): Promise<Shown[]> {
  const { DB } = env;
  // Nobody wins with no right answer at all.
  const winners = await DB.prepare("SELECT place, name, points FROM results WHERE round_id = ?1 AND place <= 3 AND points > 0 ORDER BY place, name").bind(roundId).all<{ place: number; name: string; points: number }>();
  const shown: Shown[] = winners.results.map((row) => ({ ...row, prize: true })), free = 3 - shown.length;
  if (free <= 0) return shown;
  const others = await DB.prepare("SELECT name, points, total_ms AS ms FROM results WHERE round_id = ?1 AND enrolled = 0 AND points > 0 ORDER BY points DESC, total_ms, name LIMIT 50").bind(roundId).all<{ name: string; points: number; ms: number }>();
  let before: { points: number; ms: number; place: number } | null = null;
  for (const [index, row] of others.results.entries()) {
    const same: boolean = before !== null && before.points === row.points && before.ms === row.ms;
    if (index >= free && !same) break;
    before = { points: row.points, ms: row.ms, place: same ? before!.place : winners.results.length + index + 1 };
    shown.push({ place: before.place, name: row.name, points: row.points, prize: false });
  }
  return shown;
}

export async function results(request: Request, env: Env, roundId: string): Promise<Response> {
  const given = bearer(request);
  if (!given) throw unauthorized();
  const round = await findRound(env, roundId);
  if (!round || round.state === "cancelled" || round.state === "skipped") throw notFound();
  if (round.state !== "finished") throw conflict("not_ready", "The results are not ready yet.");
  const { DB } = env, player = await playerOf(request, env);
  const columns = "entry_id, name, registered, enrolled, points, right_count, total_ms, place, answers, first";
  const mine = player
    ? await DB.prepare(`SELECT ${columns} FROM results WHERE round_id = ?1 AND player_id = ?2`).bind(roundId, player.id).first<ResultRow>()
    : await DB.prepare(`SELECT ${columns} FROM results WHERE round_id = ?1 AND key_hash = ?2`).bind(roundId, await sha256(given)).first<ResultRow>();
  if (!player && !mine) throw unauthorized();
  const [winners, prize, kept, certificate] = await Promise.all([
    topThree(env, roundId),
    DB.prepare("SELECT COUNT(*) AS n FROM results WHERE round_id = ?1 AND enrolled = 1").bind(roundId).first<{ n: number }>(),
    DB.prepare("SELECT questions FROM rounds WHERE id = ?1").bind(roundId).first<{ questions: string | null }>(),
    keyOf(env, roundId, player?.id ?? null, given).then((key) => (key ? certificateOf(env, round, key) : null)),
  ]);
  const questions: Asked[] = JSON.parse(kept?.questions ?? "[]"), choices: ([string, number] | null)[] = JSON.parse(mine?.answers ?? "[]");
  return json({
    roundId, title: round.config!.title, startsAt: round.starts_at, questions: questions.length, prizePlayers: prize!.n, languages: round.config!.languages, winners, certificate,
    me: mine && {
      name: mine.name, registered: !!mine.registered, enrolled: !!mine.enrolled, points: mine.points, right: mine.right_count, total: questions.length - mine.first, first: mine.first,
      averageMs: mine.right_count ? Math.round(mine.total_ms / mine.right_count) : null, place: mine.place,
    },
    // In the order this player had them, without those from before they joined. Someone who did not play has the round's order.
    // Once the answers are deleted there is no review: it would call every question missed.
    review: mine && mine.answers === null ? [] : orderIn(mine ? round.config!.mixed : false, mine?.entry_id ?? "", questions.length).map((question, index) => {
      const { text, options, correct, chapter, lesson } = questions[question]!;
      return { index, text, options, correct, yourChoice: choices[question]?.[0] ?? null, chapter, lesson };
    }).slice(mine?.first ?? 0),
  });
}

// Certificates

/** What an admin added under an email belongs to the player once the email is confirmed. */
const adopt = (env: Env, player: Player) => env.DB.prepare("UPDATE OR IGNORE certificates SET player_id = ?1, email = NULL WHERE email = ?2 AND player_id IS NULL").bind(player.id, player.email).run();

async function certificateOf(env: Env, round: Round, key: string): Promise<Certificate | null> {
  const [rules, settings] = await Promise.all([rulesFor(env, round.id), readSettings(env)]);
  const person = rules.given ? await personIn(env, round.id, key, rules) : null;
  return person && said(round, settings, rules, person);
}

/** Confirms an email without enrolling for a quiz, for someone who has a certificate or was a player before. */
export async function signIn(request: Request, env: Env): Promise<Response> {
  const body = await readJson(request), email = emailAddress(body.email), now = Date.now();
  await limit(env, `verify-address:${clientAddress(request)}`, env.ENVIRONMENT === "local" ? 4000 : 40, now);
  await useCode(env, "player", email, body.code, now);
  let player = await env.DB.prepare("UPDATE players SET active_at = ?2 WHERE email = ?1 RETURNING id, email, name").bind(email, now).first<Player>();
  if (!player) {
    const added = await env.DB.prepare("SELECT name FROM certificates WHERE email = ?1 ORDER BY created_at DESC LIMIT 1").bind(email).first<{ name: string }>();
    if (!added) throw new HttpError(404, "no_certificate", "There is no quiz or certificate for this email. Check the address, or ask the organiser.");
    player = (await env.DB.prepare("INSERT INTO players (id, email, name, created_at, active_at) VALUES (?1, ?2, ?3, ?4, ?4) ON CONFLICT (email) DO UPDATE SET active_at = excluded.active_at RETURNING id, email, name")
      .bind(crypto.randomUUID(), email, [...added.name].slice(0, 20).join("").trim(), now).first<Player>())!;
  }
  await adopt(env, player);
  const token = randomKey("q");
  await env.DB.prepare("INSERT INTO player_tokens (hash, player_id, created_at) VALUES (?1, ?2, ?3)").bind(await sha256(token), player.id, now).run();
  return json({ token, name: player.name, email: player.email });
}

/** Every certificate of a confirmed email, the latest quiz first. Someone who just played finds theirs in the results. */
/** The quizzes the player took part in, the latest first. The points stay when the answers are deleted. */
export async function quizzes(request: Request, env: Env): Promise<Response> {
  const player = await playerOf(request, env);
  if (!player) throw unauthorized();
  const { results: rows } = await env.DB.prepare(
    `SELECT rounds.id, rounds.starts_at, rounds.config, json_array_length(rounds.questions) - results.first AS total, results.points, results.right_count, results.place
     FROM results JOIN rounds ON rounds.id = results.round_id WHERE results.player_id = ?1 AND rounds.state = 'finished' ORDER BY rounds.starts_at DESC LIMIT 100`,
  ).bind(player.id).all<{ id: string; starts_at: number; config: string; total: number; points: number; right_count: number; place: number | null }>();
  return json({ quizzes: rows.map((row) => ({ roundId: row.id, title: JSON.parse(row.config).title, startsAt: row.starts_at, points: row.points, right: row.right_count, total: row.total, place: row.place })) });
}

export async function certificates(request: Request, env: Env): Promise<Response> {
  const player = await playerOf(request, env);
  if (!player) throw unauthorized();
  const rows = await env.DB.prepare(`SELECT id FROM rounds WHERE id IN (SELECT round_id FROM results WHERE player_id = ?1 UNION SELECT round_id FROM certificates WHERE player_id = ?1) ORDER BY starts_at DESC LIMIT 30`).bind(player.id).all<{ id: string }>();
  const list: Certificate[] = [];
  for (const { id } of rows.results) {
    const round = await findRound(env, id), one = round && (await certificateOf(env, round, `p:${player.id}`));
    if (one) list.push(one);
  }
  return json({ certificates: list });
}

/** The person says how their name is written on it. Once, as it cannot be changed after that; an admin still can. */
export async function nameCertificate(request: Request, env: Env, roundId: string): Promise<Response> {
  const given = bearer(request), round = await findRound(env, roundId), now = Date.now();
  if (!given) throw unauthorized();
  if (!round) throw notFound();
  await limit(env, `certificate-name:${clientAddress(request)}`, 200, now);
  const player = await playerOf(request, env), key = await keyOf(env, roundId, player?.id ?? null, given);
  if (!key) throw unauthorized();
  const name = playerName((await readJson(request)).name, 40), rules = await rulesFor(env, roundId), person = await personIn(env, roundId, key, rules);
  if (!person?.certificate || person.certificate.state === "withdrawn") throw notFound();
  // An approved name is the one the admin saw.
  const done = person.fixed ? null : await env.DB.prepare("UPDATE certificates SET name = ?2, fixed = 1 WHERE id = ?1 AND fixed = 0").bind(await ensure(env, roundId, person, now), name).run();
  if (!done?.meta.changes) throw conflict("fixed", "The name on this certificate can no longer be changed here. Ask the organiser.");
  return json({ certificate: await certificateOf(env, round, key) });
}

export async function report(request: Request, env: Env): Promise<Response> {
  const body: Fields = await readJson(request), device = deviceId(body.device), now = Date.now();
  if (typeof body.name !== "string" || typeof body.roundId !== "string") throw notFound();
  await limit(env, `report-device:${device}`, 10, now);
  await limit(env, `report-address:${clientAddress(request)}`, 30, now);
  // Only a name others really were shown, so nobody can send admins text of their own.
  const shown = (await topThree(env, body.roundId)).some((one) => one.name === body.name);
  if (shown) await env.DB.prepare("INSERT INTO reports (id, round_id, name, device, at) VALUES (?1, ?2, ?3, ?4, ?5) ON CONFLICT DO NOTHING").bind(crypto.randomUUID(), body.roundId, body.name, device, now).run();
  return empty();
}

export async function play(request: Request, env: Env, roundId: string): Promise<Response> {
  if (request.headers.get("upgrade")?.toLowerCase() !== "websocket") throw new HttpError(426, "websocket_needed", "This address is for the live connection.");
  // Only rounds that exist get an object of their own.
  if (!(await findRound(env, roundId))) throw notFound();
  return room(env, roundId).fetch(request);
}
