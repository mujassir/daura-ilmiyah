// One round: who joined, which question is open, and every answer. All phones of a round talk to this one object, so there
// is one clock and one score list. Everything is written to its storage as it happens, so a restart loses nothing.

import { DurableObject } from "cloudflare:workers";
import { approveDue, runApprovals, tellRounds } from "./approvals";
import { randomKey, sha256 } from "./crypto";
import { draw } from "./draw";
import type { Env } from "./env";
import { HttpError, isObject, isUuid, type Fields } from "./http";
import { playerName } from "./names";
import { orderIn } from "./order";
import { places } from "./places";
import { type Asked, type Config, findRound, GRACE, lockLead, nextAt, PAUSE, plannedEnd, rulesOf } from "./rounds";
import { readSettings } from "./settings";
import { Tally } from "./tally";

/** planned -> ready (locked, questions drawn) -> question <-> pause -> saving -> done; or cancelled. */
type Phase = "planned" | "ready" | "question" | "pause" | "saving" | "done" | "cancelled";

interface State { id: string; phase: Phase; startsAt: number; config: Config | null; questions: Asked[]; index: number; opensAt: number; closesAt: number; until: number; /** While `ready`: joining has opened. */ opened?: boolean; /** While `ready`: the first question has been sent ahead. */ ahead?: boolean; /** Once `done`: how many were still connected at the end. */ stayed?: number }

interface Entry { id: string; keyHash: string; playerId: string | null; device: string; name: string; platform: string; registered: boolean; enrolled: boolean; /** The position of the first question they get: 0, or later for someone who joined late. */ first: number }

type Problem = "not_open" | "closed" | "full" | "bad_name" | "unknown_player";
const MESSAGES: Record<Problem, string> = {
  not_open: "Joining is not open yet.",
  closed: "Joining has closed.",
  full: "This round is full. You can enroll for the next one.",
  bad_name: "Please choose another name.",
  unknown_player: "You are not enrolled on this phone. Join with your name.",
};
class Refused extends Error {
  constructor(readonly code: Problem, message = MESSAGES[code]) { super(message); }
}

const LONGEST_MESSAGE = 4096;
/** How long a round is kept here after its end, for phones that come back late and for the admin's live screen. */
export const KEEP_AFTER_END = 24 * 3600_000;
/** The admin's live screen shows how many joined in each of the last slots of this long. */
const SLOT = 5000, SLOTS = 12;

export class Room extends DurableObject<Env> {
  private readonly sql = this.ctx.storage.sql;
  private state: State | null = null;
  private readonly entries = new Map<string, Entry>();
  /** The connection of each entry, so that finding it does not mean going through all of them. */
  private readonly live = new Map<string, WebSocket>();
  private places: { max: number; registered: number } | null = null;
  private countSentAt = 0;
  private countWaiting = false;
  private timer: ReturnType<typeof setTimeout> | null = null;
  private saving: Promise<void> | null = null;
  private readonly orders = new Map<string, number[]>();
  /** For the admin's live screen. All three can be worked out again from what is stored. */
  private tally: Tally | null = null;
  private answered: { index: number; n: number } | null = null;
  private pool: { at: number; registered: string[]; enrolled: Set<string> } | null = null;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.open();
    for (const socket of ctx.getWebSockets()) {
      const id = socket.deserializeAttachment() as string | null;
      if (id) this.live.set(id, socket);
    }
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  private open(): void {
    this.sql.exec("CREATE TABLE IF NOT EXISTS state (id INTEGER PRIMARY KEY, value TEXT NOT NULL)");
    this.sql.exec("CREATE TABLE IF NOT EXISTS entries (id TEXT PRIMARY KEY, key_hash TEXT NOT NULL, player_id TEXT, device TEXT NOT NULL, name TEXT NOT NULL, platform TEXT NOT NULL, registered INTEGER NOT NULL, enrolled INTEGER NOT NULL)");
    // `question` is the position in the player's own order, not the place in the round's list.
    this.sql.exec("CREATE TABLE IF NOT EXISTS answers (question INTEGER NOT NULL, entry TEXT NOT NULL, choice TEXT NOT NULL, correct INTEGER NOT NULL, ms INTEGER NOT NULL, PRIMARY KEY (question, entry)) WITHOUT ROWID");
    // A round planned before late joining has the table without this column.
    if (!this.sql.exec<{ name: string }>("PRAGMA table_info(entries)").toArray().some((column) => column.name === "first")) this.sql.exec("ALTER TABLE entries ADD COLUMN first INTEGER NOT NULL DEFAULT 0");
    this.sql.exec("CREATE TABLE IF NOT EXISTS arrivals (slot INTEGER PRIMARY KEY, n INTEGER NOT NULL)");
    const kept = this.sql.exec<{ value: string }>("SELECT value FROM state WHERE id = 1").toArray()[0];
    this.state = kept ? JSON.parse(kept.value) : null;
    this.entries.clear();
    this.orders.clear();
    this.tally = this.answered = this.pool = null;
    const rows = this.sql.exec<{ id: string; key_hash: string; player_id: string | null; device: string; name: string; platform: string; registered: number; enrolled: number; first: number }>("SELECT * FROM entries");
    for (const row of rows) {
      this.entries.set(row.id, { id: row.id, keyHash: row.key_hash, playerId: row.player_id, device: row.device, name: row.name, platform: row.platform, registered: !!row.registered, enrolled: !!row.enrolled, first: row.first });
    }
    this.arm();
  }

  private keep(state: State): void {
    this.state = state;
    this.sql.exec("INSERT INTO state (id, value) VALUES (1, ?) ON CONFLICT (id) DO UPDATE SET value = excluded.value", JSON.stringify(state));
    this.arm();
  }

  private keepEntry(entry: Entry): void {
    this.entries.set(entry.id, entry);
    this.sql.exec(`INSERT INTO entries (id, key_hash, player_id, device, name, platform, registered, enrolled, first) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT (id) DO UPDATE SET key_hash = excluded.key_hash, player_id = excluded.player_id, device = excluded.device, name = excluded.name, platform = excluded.platform, registered = excluded.registered, enrolled = excluded.enrolled`,
      entry.id, entry.keyHash, entry.playerId, entry.device, entry.name, entry.platform, entry.registered ? 1 : 0, entry.enrolled ? 1 : 0, entry.first);
  }

  /** Which of the round's questions this entry has at a position. Everywhere else `index` is a position, the same number for everyone. */
  private at(entry: Entry, index: number): number {
    const { config, questions } = this.state!;
    let order = this.orders.get(entry.id);
    if (order?.length !== questions.length) this.orders.set(entry.id, order = orderIn(config?.mixed, entry.id, questions.length));
    return order[index] ?? -1;
  }

  // MARK: Called by the Worker

  /** Plans when to lock the round, or plans it again after its time changed. */
  async schedule(id: string, lockAt: number): Promise<void> {
    if (this.state && this.state.phase !== "planned") return;
    this.keep({ id, phase: "planned", startsAt: 0, config: null, questions: [], index: -1, opensAt: 0, closesAt: 0, until: 0 });
    await this.ctx.storage.setAlarm(Math.max(Date.now(), lockAt));
  }

  /** Locks at once, without waiting for the alarm. For rounds made while testing. */
  async lockNow(id: string): Promise<void> {
    if (!this.state) this.keep({ id, phase: "planned", startsAt: 0, config: null, questions: [], index: -1, opensAt: 0, closesAt: 0, until: 0 });
    if (this.state!.phase === "planned") await this.lock();
  }

  /** A safety net, called every few minutes: sets the alarm again if it was lost. */
  async nudge(id: string, lockAt: number): Promise<void> {
    if (!this.state) return this.schedule(id, lockAt);
    if (["done", "cancelled"].includes(this.state.phase) || (await this.ctx.storage.getAlarm()) !== null) return;
    await this.ctx.storage.setAlarm(Date.now());
  }

  /** For the card of a phone that is not connected. In the pause it is still the question before. */
  status(): { joined: number; current: { index: number; opensAt: number } | null } {
    const state = this.state, isOn = state !== null && state.index >= 0;
    return { joined: this.entries.size, current: isOn ? { index: state.index, opensAt: state.opensAt } : null };
  }

  /** What an admin sees while the round runs. Null before it is locked, and when it is no longer kept here. */
  async watch() {
    if (!this.state || this.state.phase === "planned") return null;
    await this.readPool();
    // From here on nothing waits, so all the numbers are of one moment.
    const state = this.state as State | null, now = Date.now();
    if (!state) return null;
    const entries = [...this.entries.values()], total = state.questions.length;
    const inPool = (entry: Entry) => (this.pool ? entry.registered && entry.playerId !== null && this.pool.enrolled.has(entry.playerId) : entry.enrolled);
    const pool = entries.filter(inPool), phase = state.phase === "ready" && now < this.opensAt() ? "waiting" : state.phase === "ready" ? "joining" : state.phase;
    const common = {
      serverTime: now, phase, title: state.config?.title ?? "", startsAt: state.startsAt, joinsAt: this.opensAt(), total, joined: entries.length, inPool: pool.length, connected: this.connected(),
      index: state.index, opensAt: state.opensAt, closesAt: state.closesAt, nextAt: state.phase === "pause" ? state.until : null, answerSeconds: state.config?.answerSeconds ?? 0,
    };
    if (state.phase === "cancelled") return common;
    if (state.phase === "ready") {
      const here = new Set(entries.map((entry) => entry.playerId)), last = Math.floor(now / SLOT);
      const slots = new Map([...this.sql.exec<{ slot: number; n: number }>("SELECT slot, n FROM arrivals WHERE slot > ?", last - SLOTS)].map((row) => [row.slot, row.n]));
      return {
        ...common, ios: entries.filter((entry) => entry.platform === "ios").length,
        registered: this.pool?.registered.length ?? null, missing: this.pool?.registered.filter((player) => !here.has(player)).length ?? null,
        arrivals: Array.from({ length: SLOTS }, (_, index) => slots.get(last - SLOTS + 1 + index) ?? 0),
        latest: entries.slice(-3).reverse().map((entry) => ({ name: entry.name, inPool: inPool(entry) })),
      };
    }
    const tally = this.count();
    return {
      ...common, answered: state.phase === "question" ? this.answers(state.index) : null,
      // Without those who joined during this question: their first one is the next.
      asked: entries.filter((entry) => entry.first <= state.index).length,
      closed: tally.closed, top: tally.top(pool, state.config?.points ?? 0), news: tally.closed.length ? tally.news(pool, (id) => this.entries.get(id)?.name) : null,
      // The words of the questions only after the end: until then an admin could pass them on.
      ...(state.phase === "done" && { stayed: state.stayed ?? null, hardest: tally.hardest(state.questions) }),
    };
  }

  private connected(): number {
    return [...this.live.keys()].filter((id) => this.entries.has(id)).length;
  }

  /** Who enrolled, and who of them is in the prize pool. It changes until the start, and never after it. */
  private async readPool(): Promise<void> {
    const { id, startsAt } = this.state!, now = Date.now();
    if (this.pool && (this.pool.at >= startsAt || now - this.pool.at < 900)) return;
    try {
      const { results } = await this.env.DB.prepare("SELECT player_id AS player, enrolled FROM registrations WHERE round_id = ?1").bind(id).all<{ player: string; enrolled: number }>();
      this.pool = { at: now, registered: results.map((row) => row.player), enrolled: new Set(results.filter((row) => row.enrolled).map((row) => row.player)) };
    } catch (error) {
      console.error("the prize pool was not read", error instanceof Error ? error.message : error);
    }
  }

  /** The tally of every question that has closed. Usually only the last one is still to be added. */
  private count(): Tally {
    const { phase, index, questions } = this.state!, tally = (this.tally ??= new Tally(questions.length));
    const closed = phase === "question" ? index : phase === "ready" ? 0 : index + 1;
    for (let at = tally.closed.length; at < closed; at++) {
      const asked = [...this.entries.values()].filter((entry) => entry.first <= at).map((entry) => this.at(entry, at));
      tally.add(this.sql.exec<{ entry: string; choice: string; correct: number; ms: number }>("SELECT entry, choice, correct, ms FROM answers WHERE question = ?", at), (id) => {
        const entry = this.entries.get(id);
        return entry ? this.at(entry, at) : -1;
      }, asked);
    }
    return tally;
  }

  /** How many answered the open question. */
  private answers(index: number): number {
    if (this.answered?.index !== index) this.answered = { index, n: this.sql.exec<{ n: number }>("SELECT COUNT(*) AS n FROM answers WHERE question = ?", index).one().n };
    return this.answered!.n;
  }

  async cancel(): Promise<void> {
    if (!this.state || this.state.phase === "done") return;
    const until = Date.now() + KEEP_AFTER_END;
    this.keep({ ...this.state, phase: "cancelled", until });
    for (const socket of this.ctx.getWebSockets()) {
      this.send(socket, { type: "cancelled" });
      close(socket);
    }
    await this.ctx.storage.setAlarm(until);
  }

  /** Takes a player out: they deleted their data, or an admin removed them. */
  forget(playerId: string): void {
    this.tally = this.answered = null;
    for (const entry of [...this.entries.values()].filter((one) => one.playerId === playerId)) {
      this.entries.delete(entry.id);
      this.sql.exec("DELETE FROM answers WHERE entry = ?", entry.id);
      this.sql.exec("DELETE FROM entries WHERE id = ?", entry.id);
      const socket = this.live.get(entry.id);
      if (!socket) continue;
      this.send(socket, { type: "error", code: "unknown_player", message: "Your enrollment was removed." });
      this.drop(socket);
    }
  }

  // MARK: The clock

  // Two things wake the round at the same moment: the alarm, which is kept and survives a restart, and a timer, which is
  // on time even if the alarm comes late. Whichever is first does the work and moves the round on. The other then finds
  // that nothing is due yet, and only waits for the next moment.

  /** When the next step of a live round is due. */
  private due(): number | null {
    const state = this.state;
    if (!state) return null;
    if (state.phase === "ready" && !state.opened) return this.opensAt();
    if (state.phase === "ready") return state.ahead ? state.startsAt : state.startsAt - PAUSE;
    if (state.phase === "question") return state.closesAt + GRACE;
    return state.phase === "pause" ? state.until : null;
  }

  /** When joining opens. */
  private opensAt(): number {
    return this.state!.startsAt - (this.state!.config?.joinSeconds ?? 0) * 1000;
  }

  /** Approves whoever is due from the auto-approve list, and with `joining` everyone still waiting. The clock never waits for this, nor stops if it fails. */
  private approve(joining: boolean): void {
    this.ctx.waitUntil(runApprovals(this.env, Date.now(), joining ? this.state!.id : undefined).catch((error) => console.error("approvals failed", error instanceof Error ? error.message : error)));
  }

  /** Sets the timer for the next step, in place of the one before. */
  private arm(): void {
    clearTimeout(this.timer);
    const due = this.due();
    this.timer = due === null ? null : setTimeout(() => this.ctx.waitUntil(this.onTimer()), Math.max(0, due - Date.now()));
  }

  private async onTimer(): Promise<void> {
    if (this.due() === null) return;
    try {
      await this.alarm();
    } catch (error) {
      // Only alarms are tried again by themselves, so hand it to one.
      console.error("a step of the round failed", error instanceof Error ? error.stack : error);
      await this.ctx.storage.setAlarm(Date.now() + 1000);
    }
  }

  /** It is not time yet. */
  private async wait(): Promise<void> {
    this.arm();
    await this.ctx.storage.setAlarm(this.due()!);
  }

  override async alarm(): Promise<void> {
    const state = this.state;
    if (!state) return;
    switch (state.phase) {
      case "planned": return this.lock();
      case "ready": return this.start();
      case "question": return this.closeQuestion();
      case "pause": return this.goOn();
      case "saving": return this.finish();
      case "done": case "cancelled":
        // Everything worth keeping is in the database by now. An alarm from just before the end must not delete it early.
        if (Date.now() < state.until) return void (await this.ctx.storage.setAlarm(state.until));
        await this.ctx.storage.deleteAll();
        return this.open();
    }
  }

  /** Fixes the settings and draws the questions. */
  private async lock(): Promise<void> {
    const { id } = this.state!, now = Date.now();
    const [round, settings] = await Promise.all([findRound(this.env, id), readSettings(this.env)]);
    if (!round || round.state === "cancelled" || round.state === "skipped" || round.state === "finished") return;
    if (round.state === "open") {
      if (!settings.on && !round.pinned) {
        await this.env.DB.prepare("UPDATE rounds SET state = 'skipped' WHERE id = ?1 AND state = 'open'").bind(id).run();
        return;
      }
      const lead = lockLead(rulesOf(round, settings).joinSeconds);
      // The time was changed after this alarm was set.
      if (!round.pinned && round.starts_at - lead > now + 1000) return void (await this.ctx.storage.setAlarm(round.starts_at - lead));
    }

    const config = rulesOf(round, settings), questions = await draw(this.env, config.questions, config.languages, round.plan?.picked);
    if (!questions.length) {
      console.error("round cancelled: there are no approved questions in all of its languages");
      await this.env.DB.prepare("UPDATE rounds SET state = 'cancelled', ends_at = ?2 WHERE id = ?1").bind(id, Math.max(round.starts_at, now)).run();
      return this.cancel();
    }
    config.questions = questions.length;
    config.mixed = true;
    const locked = await this.env.DB.prepare("UPDATE rounds SET state = 'locked', config = ?2, questions = ?3, ends_at = ?4 WHERE id = ?1 AND state IN ('open', 'locked') AND starts_at = ?5")
      .bind(id, JSON.stringify(config), JSON.stringify(questions), plannedEnd(round.starts_at, config), round.starts_at).run();
    // Cancelled while the questions were being drawn.
    if ((this.state!.phase as Phase) !== "planned") return;
    // Moved in this very moment: look again.
    if (!locked.meta.changes) return void (await this.ctx.storage.setAlarm(now + 1000));
    this.keep({ id, phase: "ready", startsAt: round.starts_at, config, questions, index: -1, opensAt: 0, closesAt: 0, until: 0 });
    this.approve(false);
    await this.ctx.storage.setAlarm(this.due()!);
  }

  private async start(): Promise<void> {
    const now = Date.now();
    if (!this.state!.opened && now >= this.opensAt()) {
      this.keep({ ...this.state!, opened: true });
      this.approve(true);
    }
    const state = this.state!;
    if (now < state.startsAt) {
      if (!state.opened || state.ahead || now < state.startsAt - PAUSE) return this.wait();
      this.keep({ ...state, ahead: true });
      this.each((entry) => this.next(entry));
      return void (await this.ctx.storage.setAlarm(state.startsAt));
    }
    // Nothing is asked of the database here, so that it cannot hold up the first question. It runs with nobody in it too: people can still join.
    return this.ask(0, state.startsAt);
  }

  /** Opens a question at the moment that was planned, or now if that is long past, for example after a restart. */
  private async ask(index: number, planned: number): Promise<void> {
    const now = Date.now();
    this.show(index, now - planned < 500 ? planned : now);
    await this.ctx.storage.setAlarm(this.due()!);
  }

  private show(index: number, opensAt: number): void {
    const state = this.state!;
    this.keep({ ...state, phase: "question", index, opensAt, closesAt: opensAt + state.config!.answerSeconds * 1000, until: 0 });
    this.each((entry) => this.question(entry, null));
  }

  /** The question that phones have been sent ahead, and when it opens. */
  private coming(): { index: number; opensAt: number } | null {
    const state = this.state!;
    if (state.phase === "ready" && state.ahead) return { index: 0, opensAt: state.startsAt };
    return state.phase === "pause" && state.index + 1 < state.questions.length ? { index: state.index + 1, opensAt: state.until } : null;
  }

  /** Closes the question, however early everyone answered. Nothing here says who was right. */
  private async closeQuestion(): Promise<void> {
    const state = this.state!;
    if (Date.now() < state.closesAt + GRACE) return this.wait();
    const until = nextAt(state.closesAt);
    this.keep({ ...state, phase: "pause", until });
    const choices = new Map<string, string>();
    for (const row of this.sql.exec<{ entry: string; choice: string }>("SELECT entry, choice FROM answers WHERE question = ?", state.index)) choices.set(row.entry, row.choice);
    this.each((entry) => (entry.first > state.index ? null : this.closed(choices.get(entry.id) ?? null)));
    // The next one goes ahead only now, when nobody can answer this one any more.
    if (this.coming()) this.each((entry) => this.next(entry));
    await this.ctx.storage.setAlarm(until);
    // Now, while nobody is answering, and whatever happens here must not touch the round.
    try { this.count(); } catch (error) {
      this.tally = null;
      console.error("the tally failed", error instanceof Error ? error.message : error);
    }
  }

  private async goOn(): Promise<void> {
    const state = this.state!;
    if (Date.now() < state.until) return this.wait();
    return state.index + 1 < state.questions.length ? this.ask(state.index + 1, state.until) : this.finish();
  }

  /** Works out the places and saves the round. It can run again if saving fails halfway. */
  private finish(): Promise<void> {
    return (this.saving ??= this.save().finally(() => { this.saving = null; }));
  }

  private async save(): Promise<void> {
    const state = this.state!;
    if (state.phase !== "saving") this.keep({ ...state, phase: "saving" });
    // Who is in the prize round. Approving closed at the start, so the list is the same now as it was then.
    const list = await this.env.DB.prepare("SELECT player_id FROM registrations WHERE round_id = ?1 AND enrolled = 1").bind(state.id).all<{ player_id: string }>();
    if (this.state!.phase !== "saving") return;
    const enrolled = new Set(list.results.map((row) => row.player_id));
    const answers = new Map<string, ([string, number] | null)[]>();
    const scores = new Map<string, { right: number; ms: number }>();
    // Kept by position; saved by question, so that the results and the admin page see everyone's answers to one question together.
    const rightOf = state.questions.map(() => 0), askedOf = state.questions.map(() => 0);
    for (const entry of this.entries.values()) for (let index = entry.first; index < askedOf.length; index++) askedOf[this.at(entry, index)]!++;
    for (const row of this.sql.exec<{ question: number; entry: string; choice: string; correct: number; ms: number }>("SELECT question, entry, choice, correct, ms FROM answers")) {
      const entry = this.entries.get(row.entry), question = entry ? this.at(entry, row.question) : -1;
      if (question < 0) continue;
      const mine = answers.get(row.entry) ?? state.questions.map(() => null);
      mine[question] = [row.choice, row.ms];
      answers.set(row.entry, mine);
      if (!row.correct) continue;
      rightOf[question]!++;
      const score = scores.get(row.entry) ?? { right: 0, ms: 0 };
      scores.set(row.entry, { right: score.right + 1, ms: score.ms + row.ms });
    }
    const entries = [...this.entries.values()].map((entry) => {
      const { right, ms } = scores.get(entry.id) ?? { right: 0, ms: 0 };
      return { ...entry, enrolled: entry.registered && entry.playerId !== null && enrolled.has(entry.playerId), right, totalMs: ms, points: right * (state.config?.points ?? 0), answers: answers.get(entry.id) ?? state.questions.map(() => null) };
    });
    const ranks = places(entries);
    const rows = entries.map((entry, index) => ({
      id: entry.id, player: entry.playerId, key: entry.keyHash, name: entry.name, platform: entry.platform, registered: entry.registered ? 1 : 0, enrolled: entry.enrolled ? 1 : 0,
      points: entry.points, right: entry.right, first: entry.first, missed: entry.answers.filter((answer) => !answer).length - entry.first, ms: entry.totalMs, place: ranks[index], answers: entry.answers,
    }));
    const { DB } = this.env, statements: D1PreparedStatement[] = [];
    for (let from = 0; from < rows.length; from += 250) {
      statements.push(DB.prepare(`INSERT OR REPLACE INTO results (round_id, entry_id, player_id, key_hash, name, platform, registered, enrolled, points, right_count, missed, total_ms, place, answers, first)
        SELECT ?1, value ->> 'id', value ->> 'player', value ->> 'key', value ->> 'name', value ->> 'platform', value ->> 'registered', value ->> 'enrolled', value ->> 'points', value ->> 'right', value ->> 'missed', value ->> 'ms', value ->> 'place', value -> 'answers', value ->> 'first' FROM json_each(?2)`)
        .bind(state.id, JSON.stringify(rows.slice(from, from + 250))));
    }
    if (rows.length) {
      // Counted only the first time, in the same batch that marks the round as finished.
      state.questions.forEach((question, index) => statements.push(DB.prepare("UPDATE questions SET asked = asked + ?2, answered_right = answered_right + ?3, used_at = ?4 WHERE id = ?1 AND EXISTS (SELECT 1 FROM rounds WHERE id = ?5 AND state = 'locked')")
        .bind(question.id, askedOf[index], rightOf[index], state.startsAt, state.id)));
    }
    statements.push(DB.prepare("UPDATE rounds SET state = 'finished', players = ?2, ends_at = ?3 WHERE id = ?1 AND state = 'locked'").bind(state.id, rows.length, Date.now()));
    await DB.batch(statements);
    if (this.state!.phase !== "saving") return;
    const until = Date.now() + KEEP_AFTER_END;
    this.keep({ ...state, phase: "done", until, stayed: this.connected() });
    this.each(() => ({ type: "finished", roundId: state.id }));
    await this.ctx.storage.setAlarm(until);
  }

  // MARK: Messages to the phones

  // Until `finished`, nothing here may tell the right answer, whether an answer was right, or anyone's points.

  private question(entry: Entry, yourChoice: string | null) {
    const { index, questions, opensAt, closesAt } = this.state!, { text, options } = questions[this.at(entry, index)]!;
    return { type: "question", serverTime: Date.now(), index, total: questions.length, text, options, opensAt, closesAt, yourChoice };
  }

  /** The coming question, sent ahead so that a slow connection costs nobody time. The phone keeps it hidden until it opens. */
  private next(entry: Entry) {
    const { questions, config } = this.state!, { index, opensAt } = this.coming()!, { text, options } = questions[this.at(entry, index)]!;
    return { type: "next", serverTime: Date.now(), index, total: questions.length, text, options, opensAt, closesAt: opensAt + config!.answerSeconds * 1000 };
  }

  private closed(yourChoice: string | null) {
    const { index, until } = this.state!;
    return { type: "closed", serverTime: Date.now(), index, yourChoice, until };
  }

  private send(socket: WebSocket, message: unknown): void {
    try { socket.send(JSON.stringify(message)); } catch { /* it has gone; the phone comes back with its key */ }
  }

  /** null: nothing for this one. */
  private each(message: (entry: Entry) => object | null): void {
    for (const [id, socket] of this.live) {
      const entry = this.entries.get(id);
      const words = entry && message(entry);
      if (words) this.send(socket, words);
    }
  }

  private entryOf(socket: WebSocket): Entry | undefined {
    const id = socket.deserializeAttachment() as string | null;
    return id ? this.entries.get(id) : undefined;
  }

  private drop(socket: WebSocket): void {
    const id = socket.deserializeAttachment() as string | null;
    if (id && this.live.get(id) === socket) this.live.delete(id);
    close(socket);
  }

  /** Tells everyone how many have joined, at most once a second. */
  private tellCount(): void {
    if (this.countWaiting || !this.state || this.state.phase !== "ready") return;
    const wait = this.countSentAt + 1000 - Date.now();
    const tell = () => {
      this.countWaiting = false;
      this.countSentAt = Date.now();
      if (this.state?.phase === "ready") this.each(() => ({ type: "count", joined: this.entries.size }));
    };
    if (wait <= 0) return tell();
    this.countWaiting = true;
    setTimeout(tell, wait);
  }

  // MARK: The live connection

  override async fetch(request: Request): Promise<Response> {
    if (request.headers.get("upgrade")?.toLowerCase() !== "websocket") throw new Error("not a WebSocket");
    if (this.ctx.getWebSockets().length > (this.state?.config?.maxPlayers ?? 2000) * 2 + 100) return new Response(null, { status: 503 });
    const [client, server] = Object.values(new WebSocketPair()) as [WebSocket, WebSocket];
    this.ctx.acceptWebSocket(server);
    return new Response(null, { status: 101, webSocket: client });
  }

  override async webSocketMessage(socket: WebSocket, data: string | ArrayBuffer): Promise<void> {
    const at = Date.now();
    if (typeof data !== "string" || data.length > LONGEST_MESSAGE) return;
    let message: unknown;
    try { message = JSON.parse(data); } catch { return; }
    if (!isObject(message)) return;
    if (message.type === "answer") return this.answer(socket, message, at);
    if (message.type !== "join" || this.entryOf(socket)) return;
    try {
      await this.join(socket, message);
    } catch (error) {
      if (!(error instanceof Refused)) console.error("join failed", error instanceof Error ? error.stack : error);
      const { code, message: text } = error instanceof Refused ? error : { code: "server_error", message: "Something went wrong. Try again." };
      this.send(socket, { type: "error", code, message: text });
      close(socket);
    }
  }

  override webSocketClose(socket: WebSocket): void {
    this.drop(socket);
  }

  override webSocketError(socket: WebSocket): void {
    this.drop(socket);
  }

  /** Every answer of someone in the round gets `accepted` or `late`: a phone that hears neither sends it again. */
  private async answer(socket: WebSocket, message: Fields, at: number): Promise<void> {
    const entry = this.entryOf(socket), { index, choice } = message;
    if (!this.state || !entry || typeof index !== "number" || !Number.isInteger(index)) return;
    // A phone shows the coming question by itself when its time is here. If the clock of the round is a moment late, the first
    // answer opens it, at the time that phones were told. After its whole time, for example after a long stop, the clock does.
    const coming = this.coming(), opens = coming?.index === index && at >= coming.opensAt && at <= coming.opensAt + this.state.config!.answerSeconds * 1000 + GRACE;
    if (opens) this.show(coming.index, coming.opensAt);
    this.take(socket, entry, index, choice, at);
    if (opens) await this.ctx.storage.setAlarm(this.due()!);
  }

  /** The last choice counts, until the question closes, with the time it was made. */
  private take(socket: WebSocket, entry: Entry, index: number, choice: unknown, at: number): void {
    const kept = this.sql.exec<{ choice: string }>("SELECT choice FROM answers WHERE question = ? AND entry = ?", index, entry.id).toArray()[0];
    // Sent again, for example after a lost connection, it is confirmed as it was, with its first time.
    if (kept?.choice === choice) return this.send(socket, { type: "accepted", index, choice });
    const state = this.state!, open = state.phase === "question" && index === state.index && index >= entry.first && at <= state.closesAt + GRACE, question = state.questions[this.at(entry, index)];
    // Also for a question that has not opened, or a choice it does not have.
    // An answer that is there already stays, and the phone is told which.
    if (!open || !question?.options.some((option) => option.id === choice)) return this.send(socket, kept ? { type: "accepted", index, choice: kept.choice } : { type: "late", index });
    const ms = Math.max(0, Math.min(at, state.closesAt) - state.opensAt);
    this.sql.exec("INSERT OR REPLACE INTO answers (question, entry, choice, correct, ms) VALUES (?, ?, ?, ?, ?)", index, entry.id, choice as string, choice === question.correct ? 1 : 0, ms);
    if (!kept && this.answered?.index === index) this.answered.n++;
    this.send(socket, { type: "accepted", index, choice });
  }

  private async join(socket: WebSocket, message: Fields): Promise<void> {
    const state = this.state;
    if (state?.phase === "cancelled") {
      this.send(socket, { type: "cancelled" });
      return close(socket);
    }
    const keyHash = typeof message.key === "string" && message.key ? await sha256(message.key) : null;
    if (!state || state.phase === "done" || state.phase === "saving") {
      // Whoever played gets the results; the round itself is over.
      const mine = keyHash ? [...this.entries.values()].find((entry) => entry.keyHash === keyHash) : undefined;
      if (mine && state) return this.welcome(socket, mine, message.key as string);
      throw new Refused("closed", "This round is over.");
    }

    // Coming back with the key from before.
    if (keyHash) {
      const mine = [...this.entries.values()].find((entry) => entry.keyHash === keyHash);
      if (mine) return this.welcome(socket, mine, message.key as string);
    }
    const { token, name } = message;
    if (typeof token !== "string" && typeof name !== "string") throw new Refused("unknown_player");
    if (!isUuid(message.device) || (message.platform !== "ios" && message.platform !== "android")) throw new Refused("unknown_player", "Update the app, then try again.");
    const device = message.device.toLowerCase(), platform = message.platform;

    // Who they are. Everything that waits for the database is here, before anything is decided.
    const opensAt = this.opensAt();
    let player: { id: string; name: string; registered: boolean; enrolled: boolean } | null = null;
    if (typeof token === "string") {
      const hash = await sha256(token), look = () => this.env.DB.prepare(`SELECT players.id, players.name, players.email, registrations.player_id AS registered, registrations.enrolled, registrations.approve_at FROM player_tokens
        JOIN players ON players.id = player_tokens.player_id LEFT JOIN registrations ON registrations.player_id = players.id AND registrations.round_id = ?2 WHERE player_tokens.hash = ?1`)
        .bind(hash, state.id).first<{ id: string; name: string; email: string; registered: string | null; enrolled: number | null; approve_at: number | null }>();
      let row = await look();
      // Joining has opened, so nobody waits any longer to be approved, even if every timer was late.
      if (row && row.approve_at !== null && Date.now() >= opensAt) {
        try {
          const { rounds } = await approveDue(this.env, Date.now(), { emails: [row.email], round: state.id });
          this.ctx.waitUntil(tellRounds(this.env, rounds).catch(() => {}));
          row = await look();
        } catch (error) {
          console.error("approval failed while joining", error instanceof Error ? error.message : error);
        }
      }
      if (!row) throw new Refused("unknown_player");
      player = { id: row.id, name: row.name, registered: row.registered !== null, enrolled: !!row.enrolled };
    }
    if (state.phase === "ready" && Date.now() >= opensAt && !this.places) {
      // Registering has closed by now, so this number only goes down.
      const row = await this.env.DB.prepare("SELECT COUNT(*) AS n FROM registrations WHERE round_id = ?1").bind(state.id).first<{ n: number }>();
      this.places = { max: state.config!.maxPlayers, registered: row!.n };
    }
    const key = randomKey("k"), newHash = await sha256(key);

    // From here on nothing waits, so two people cannot take the same place.
    const now = this.state!, everyone = [...this.entries.values()];
    if (now.phase === "cancelled") {
      this.send(socket, { type: "cancelled" });
      return close(socket);
    }
    if (now.phase === "planned" || (now.phase === "ready" && Date.now() < opensAt)) throw new Refused("not_open");
    const mine = player && everyone.find((entry) => entry.playerId === player!.id), here = everyone.find((entry) => entry.device === device);
    if (mine) {
      // The same person, perhaps on another phone: one entry, which moves here.
      if (here && here !== mine) throw new Refused("closed", "Somebody else has joined on this phone.");
      const entry = { ...mine, keyHash: newHash, device, platform };
      this.keepEntry(entry);
      return this.welcome(socket, entry, key);
    }
    if (here) {
      if (here.playerId && !player) throw new Refused("closed", "Somebody else has joined on this phone.");
      if (player && (here.playerId || now.phase !== "ready")) throw new Refused("closed", "Somebody else has joined on this phone.");
      // Someone who just plays and lost the key, or a player who first joined with only a name.
      const entry = { ...here, keyHash: newHash, platform, ...(player ? { playerId: player.id, name: player.name, registered: player.registered, enrolled: player.enrolled } : {}) };
      this.keepEntry(entry);
      return this.welcome(socket, entry, key);
    }
    // Late: from the next question on, so that they have its whole time. With the last one open there is none left.
    const first = now.phase === "ready" ? 0 : now.index + 1;
    if (first >= now.questions.length) throw new Refused("closed");

    let shown = player?.name;
    if (!shown) {
      try { shown = playerName(name); } catch (error) { throw new Refused("bad_name", error instanceof HttpError ? error.message : undefined); }
    }
    if (now.phase !== "ready") {
      if (everyone.length >= now.config!.maxPlayers) throw new Refused("full");
    } else if (!player?.registered) {
      // Registered players keep their places until the start.
      const waiting = Math.max(0, this.places!.registered - everyone.filter((entry) => entry.registered).length);
      if (everyone.length + waiting >= this.places!.max) throw new Refused("full");
    }
    const entry: Entry = { id: crypto.randomUUID(), keyHash: newHash, playerId: player?.id ?? null, device, name: shown, platform, registered: !!player?.registered, enrolled: !!player?.enrolled, first };
    this.keepEntry(entry);
    this.sql.exec("INSERT INTO arrivals (slot, n) VALUES (?, 1) ON CONFLICT (slot) DO UPDATE SET n = n + 1", Math.floor(Date.now() / SLOT));
    this.welcome(socket, entry, key);
    this.tellCount();
  }

  /** When the first question of an entry opens, as far as it is planned. Null once it has. */
  private firstOpensAt(entry: Entry): number | null {
    const state = this.state!;
    if (state.phase === "ready") return state.startsAt;
    if (entry.first <= state.index) return null;
    return state.phase === "question" ? nextAt(state.closesAt) : state.phase === "pause" ? state.until : null;
  }

  /** Lets a phone in, and brings it to where the round is. */
  private welcome(socket: WebSocket, entry: Entry, key: string): void {
    const state = this.state!;
    const before = this.live.get(entry.id);
    socket.serializeAttachment(entry.id);
    this.live.set(entry.id, socket);
    if (before && before !== socket) {
      // What it still has to say is older than what comes from here: it must not change an answer back.
      before.serializeAttachment(null);
      close(before);
    }
    this.send(socket, { type: "welcome", serverTime: Date.now(), startsAt: state.startsAt, key, joined: this.entries.size, total: state.questions.length, languages: state.config?.languages ?? [], first: entry.first, firstOpensAt: this.firstOpensAt(entry), me: { name: entry.name, registered: entry.registered, enrolled: entry.enrolled } });
    // Someone who joined late waits for their first question, and is told nothing of the ones before.
    if ((state.phase === "question" || state.phase === "pause") && state.index >= entry.first) {
      const choice = this.sql.exec<{ choice: string }>("SELECT choice FROM answers WHERE question = ? AND entry = ?", state.index, entry.id).toArray()[0]?.choice ?? null;
      this.send(socket, this.question(entry, choice));
      if (state.phase === "pause") this.send(socket, this.closed(choice));
    }
    if (this.coming()) this.send(socket, this.next(entry));
    if (state.phase === "done") this.send(socket, { type: "finished", roundId: state.id });
  }
}

function close(socket: WebSocket): void {
  try { socket.close(1000); } catch { /* closed already */ }
}
