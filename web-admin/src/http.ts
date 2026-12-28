/** An error the app can show: a status, a code it can act on, and a sentence for people. */
export class HttpError extends Error {
  constructor(readonly status: number, readonly code: string, message: string) {
    super(message);
  }
}

export const invalid = (message: string) => new HttpError(400, "invalid", message);
export const unauthorized = () => new HttpError(401, "unauthorized", "Sign in again.");
export const notFound = () => new HttpError(404, "not_found", "Not found.");
export const conflict = (code: string, message: string) => new HttpError(409, code, message);
export const tooMany = () => new HttpError(429, "too_many", "Too many tries. Wait a while, then try again.");

export function json(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...headers },
  });
}

export const empty = () => new Response(null, { status: 204 });

export function errorResponse(error: unknown): Response {
  if (error instanceof HttpError) return json({ error: { code: error.code, message: error.message } }, error.status);
  console.error("unhandled", error instanceof Error ? error.stack ?? error.message : error);
  return json({ error: { code: "server_error", message: "Something went wrong. Try again." } }, 500);
}

export type Fields = Record<string, unknown>;

export function isObject(value: unknown): value is Fields {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** Reads a JSON object, refusing anything larger than the limit. */
export async function readJson(request: Request, limit = 32 * 1024): Promise<Fields> {
  const large = new HttpError(413, "too_large", "The request is too large.");
  if (Number(request.headers.get("content-length") ?? "0") > limit) throw large;
  const text = await request.text();
  if (text.length > limit) throw large;
  let value: unknown;
  try {
    value = text ? JSON.parse(text) : {};
  } catch {
    throw invalid("The request is not valid JSON.");
  }
  if (!isObject(value)) throw invalid("The request must be a JSON object.");
  return value;
}

export function text(value: unknown, name: string, max: number, min = 1): string {
  if (typeof value !== "string") throw invalid(`${name} is missing.`);
  const clean = value.trim();
  if (clean.length < min || clean.length > max) throw invalid(`${name} must be ${min} to ${max} characters.`);
  return clean;
}

export function whole(value: unknown, name: string, min: number, max: number): number {
  if (typeof value !== "number" || !Number.isInteger(value) || value < min || value > max) {
    throw invalid(`${name} must be a whole number from ${min} to ${max}.`);
  }
  return value;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

/** iOS writes ids in capitals; they are kept in lower case. */
export function isUuid(value: unknown): value is string {
  return typeof value === "string" && UUID.test(value.toLowerCase());
}

export function deviceId(value: unknown): string {
  if (!isUuid(value)) throw invalid("device is not a valid id.");
  return value.toLowerCase();
}

export function platformName(value: unknown): "ios" | "android" {
  if (value !== "ios" && value !== "android") throw invalid("platform must be ios or android.");
  return value;
}

export function emailAddress(value: unknown): string {
  const email = text(value, "The email address", 254, 3).toLowerCase();
  if (!/^[^\s@<>"',;]+@[^\s@<>"',;]+\.[^\s@<>"',;]+$/.test(email)) throw invalid("That is not an email address.");
  return email;
}

export function bearer(request: Request): string | null {
  return /^Bearer\s+(\S+)$/i.exec(request.headers.get("authorization") ?? "")?.[1] ?? null;
}

export const clientAddress = (request: Request) => request.headers.get("cf-connecting-ip") ?? "unknown";
