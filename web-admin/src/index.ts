// Daura Live Quiz. The apps use /v1 (API.md); the admin page in public/admin uses /admin/api.

import { admin } from "./admin";
import { open } from "./certificate-page";
import { dev } from "./dev";
import { type Env, isLocal } from "./env";
import { errorResponse, json, notFound } from "./http";
import * as player from "./player";
import { upkeep } from "./upkeep";

export { Approvals } from "./approvals";
export { Room } from "./room";

async function route(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  const { pathname } = new URL(request.url);
  const path = pathname.replace(/\/+$/, "").split("/").slice(1);
  const on = (method: string, ...pattern: string[]) =>
    request.method === method && pattern.length === path.length && pattern.every((part, index) => part === "*" || part === path[index]);

  if (on("GET") || pathname === "/" || on("GET", "health")) return json({ service: "daura-quiz", ok: true });
  if (path[0] === "admin" && path[1] === "api") return admin(request, env, ctx, path.slice(2));
  if (path[0] === "dev" && isLocal(env)) return dev(request, env, path);

  if (on("GET", "certificate", "*")) return open(env, path[1]!);

  if (on("GET", "v1", "next")) return player.next(request, env, ctx);
  if (on("POST", "v1", "code")) return player.code(request, env);
  if (on("POST", "v1", "register")) return player.register(request, env, ctx);
  if (on("POST", "v1", "named")) return player.named(request, env);
  if (on("DELETE", "v1", "player")) return player.remove(request, env);
  if (on("GET", "v1", "rounds", "*", "play")) return player.play(request, env, path[2]!);
  if (on("GET", "v1", "rounds", "*", "results")) return player.results(request, env, path[2]!);
  if (on("POST", "v1", "signin")) return player.signIn(request, env);
  if (on("GET", "v1", "quizzes")) return player.quizzes(request, env);
  if (on("GET", "v1", "certificates")) return player.certificates(request, env);
  if (on("POST", "v1", "certificates", "*", "name")) return player.nameCertificate(request, env, path[2]!);
  if (on("POST", "v1", "report")) return player.report(request, env);
  throw notFound();
}

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    try {
      return await route(request, env, ctx);
    } catch (error) {
      return errorResponse(error);
    }
  },

  async scheduled(controller: ScheduledController, env: Env): Promise<void> {
    await upkeep(env, controller.scheduledTime);
  },
} satisfies ExportedHandler<Env>;
