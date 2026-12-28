import type { Approvals } from "./approvals";
import type { Room } from "./room";

export interface Env {
  DB: D1Database;
  ROOMS: DurableObjectNamespace<Room>;
  APPROVALS: DurableObjectNamespace<Approvals>;
  EMAIL?: SendEmail;

  ENVIRONMENT: string;
  PUBLIC_URL: string;
  EMAIL_FROM: string;
  EMAIL_FROM_NAME?: string;

  FIRST_ADMIN_EMAIL?: string;
  FIRST_ADMIN_NAME?: string;

  /** Only read when local: a shorter wait before someone on the auto-approve list is approved. */
  APPROVE_WAIT_MS?: string;
}

/** On a developer's computer or in the tests: emails are kept, and the /dev routes are open. */
export const isLocal = (env: Env) => env.ENVIRONMENT === "local" || env.ENVIRONMENT === "test";

export const room = (env: Env, roundId: string) => env.ROOMS.get(env.ROOMS.idFromName(roundId));

/** There is one timer for all rounds. */
export const approvals = (env: Env) => env.APPROVALS.get(env.APPROVALS.idFromName("all"));
