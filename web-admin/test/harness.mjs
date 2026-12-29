// Runs the Worker as Cloudflare would, with its database and the live rounds, all local.

import { build } from "esbuild";
import { convertV4MiniflareOptions, Miniflare } from "miniflare";
import { randomUUID } from "node:crypto";
import { readdirSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const file = (path) => fileURLToPath(new URL(`../${path}`, import.meta.url));
let script;

export const id = () => randomUUID().toUpperCase(); // as iOS writes them
export const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

export async function start({ vars = {}, migrate = true } = {}) {
  script ??= (await build({ entryPoints: [file("src/index.ts")], bundle: true, format: "esm", target: "es2022", write: false, conditions: ["worker", "browser"], external: ["cloudflare:*"] })).outputFiles[0].text;
  const mf = new Miniflare(convertV4MiniflareOptions({
    modules: true, script, compatibilityDate: "2026-12-01", d1Databases: ["DB"],
    durableObjects: { ROOMS: { className: "Room", useSQLite: true }, APPROVALS: { className: "Approvals", useSQLite: true } },
    bindings: { ENVIRONMENT: "test", PUBLIC_URL: "https://quiz.test", EMAIL_FROM: "", FIRST_ADMIN_EMAIL: "first@example.com", FIRST_ADMIN_NAME: "First Admin", ...vars },
  }));
  const db = await mf.getD1Database("DB");
  if (migrate) {
    for (const name of readdirSync(file("migrations")).sort()) {
      const sql = readFileSync(file(`migrations/${name}`), "utf8").replace(/--.*$/gm, "");
      for (const statement of sql.split(";").map((part) => part.trim()).filter(Boolean)) await db.prepare(statement).run();
    }
  }

  const app = {
    mf, db,
    stop: () => mf.dispose(),

    async call(method, path, { token, cookie, body, raw, address = "192.0.2.1", headers = {} } = {}) {
      const response = await mf.dispatchFetch(`https://quiz.test${path}`, {
        method, redirect: "manual",
        headers: { "cf-connecting-ip": address, ...(token && { authorization: `Bearer ${token}` }), ...(cookie && { cookie }), ...(body !== undefined && { "content-type": "application/json" }), ...headers },
        body: body === undefined ? undefined : JSON.stringify(body),
      });
      if (raw) return response;
      const text = await response.text();
      return { status: response.status, body: text ? JSON.parse(text) : null, headers: response.headers };
    },

    async code(email) {
      const mail = await db.prepare("SELECT body FROM local_mail WHERE recipient = ? AND subject LIKE '% code' ORDER BY id DESC LIMIT 1").bind(email).first();
      return /\b(\d{6})\b/.exec(mail?.body ?? "")?.[1];
    },

    /** Plans a quiz on a date, as an admin does, and turns quizzes on. */
    async date(date) {
      const { FIRST } = await import(`data:text/javascript;base64,${Buffer.from((await build({ entryPoints: [file("src/settings.ts")], bundle: true, format: "esm", write: false })).outputFiles[0].text).toString("base64")}`);
      await db.prepare("INSERT INTO settings (id, value, updated_at) VALUES (1, ?, 0)").bind(JSON.stringify({ ...FIRST, on: true })).run();
      const { on, rules, ...plan } = FIRST;
      await db.prepare("INSERT INTO rounds (id, starts_at, state, plan, created_at) VALUES (?, ?, 'open', ?, 0)").bind(randomUUID(), Date.parse(`${date}T16:00:00Z`), JSON.stringify({ ...plan, date })).run();
    },

    /** Makes a test round and returns it. Times are in seconds. */
    round: async (options = {}) => (await app.call("POST", "/dev/round", { body: { in: 3, questions: 2, answer: 1, join: 2, ...options } })).body,

    /** Which answers are right, from the server itself: phones are never told during a round. */
    async key(roundId) {
      const { answers } = (await app.call("GET", `/dev/answers?round=${roundId}`)).body;
      // By its words: a question's `index` is its position for that phone, and every phone has an order of its own.
      const right = (question) => answers.find((one) => one.question.en === question.text.en && one.question.ur === question.text.ur).correct;
      return { right, wrong: (question) => question.options.find((option) => option.id !== right(question)).id };
    },

    /** Registers a player with a code, each from an address of their own. */
    async register(roundId, name, { email = `${name.toLowerCase()}@example.com`, device = id(), platform = "ios", enroll = false } = {}) {
      const address = `198.51.100.${Math.floor(Math.random() * 250)}-${randomUUID()}`;
      const sent = await app.call("POST", "/v1/code", { address, body: { email, device } });
      if (sent.status !== 204) throw new Error(JSON.stringify(sent.body));
      const done = await app.call("POST", "/v1/register", { address, body: { roundId, name, email, code: await app.code(email), device, platform } });
      if (done.status !== 200) throw new Error(JSON.stringify(done.body));
      if (enroll) await db.prepare("UPDATE registrations SET enrolled = 1 WHERE round_id = ? AND player_id = (SELECT id FROM players WHERE email = ?)").bind(roundId, email).run();
      return { token: done.body.token, device, platform, email, name, me: done.body.me };
    },

    /** A phone's live connection: every message it got, and `until` to wait for one. */
    async connect(roundId, join) {
      const response = await app.call("GET", `/v1/rounds/${roundId}/play`, { raw: true, headers: { upgrade: "websocket" } });
      const socket = response.webSocket;
      if (!socket) throw new Error(`no connection: ${response.status}`);
      const phone = {
        messages: [], closed: false,
        send: (message) => socket.send(typeof message === "string" ? message : JSON.stringify(message)),
        close: () => socket.close(1000),
        async until(type, test = () => true, ms = 8000) {
          for (const end = Date.now() + ms; Date.now() < end; await wait(5)) {
            const found = phone.messages.find((message) => message.type === type && test(message));
            if (found) return found;
          }
          throw new Error(`no ${type} in ${JSON.stringify(phone.messages).slice(0, 600)}`);
        },
      };
      socket.addEventListener("message", ({ data }) => phone.messages.push(data === "pong" ? { type: "pong" } : { ...JSON.parse(data), at: Date.now() }));
      socket.addEventListener("close", () => { phone.closed = true; });
      socket.accept();
      if (join) phone.send({ type: "join", device: id(), platform: "ios", ...join });
      return phone;
    },
  };
  return app;
}

