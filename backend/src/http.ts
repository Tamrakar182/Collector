export interface Env {
  CANVASES: DurableObjectNamespace<import("./canvas").SharedCanvas>;
  LEDGER: DurableObjectNamespace<import("./ledger").Ledger>;
  PACE: RateLimit;
  MAX_SHARE_MIB: string;
  MAX_TOTAL_MIB: string;
  MAX_SHARES_PER_VISITOR_PER_DAY: string;
  MAX_SHARES_PER_DAY: string;
  MAX_ROOM_LOG_MIB: string;
  MAX_VISITOR_MIB_PER_DAY: string;
  MAX_ROOM_EDITS: string;
  MAX_ROOM_OBJECTS_MIB: string;
  MAX_ROOM_PEOPLE: string;
}

export type Problem =
  | "bad_request" | "not_found" | "not_allowed" | "too_large" | "wrong_size" | "incomplete" | "already_published" | "replaced" | "trimmed" | "too_many" | "full" | "unavailable";

const Status: Record<Problem, number> = {
  bad_request: 400, not_allowed: 403, not_found: 404, wrong_size: 400, incomplete: 409, already_published: 409, replaced: 409, trimmed: 410,
  too_large: 413, too_many: 429, unavailable: 503, full: 507,
};

const Private = { "cache-control": "no-store", "x-content-type-options": "nosniff", "referrer-policy": "no-referrer" };

export const json = (body: unknown, status = 200) => Response.json(body, { status, headers: Private });

export const refuse = (problem: Problem) => json({ error: problem }, Status[problem]);

export const bytes = (body: ArrayBuffer) =>
  new Response(body, { headers: { ...Private, "content-type": "application/octet-stream", "content-length": String(body.byteLength) } });

const PAGE_PROTOCOL = "collector.1";
const offersOf = (request: Request) => (request.headers.get("sec-websocket-protocol") ?? "").split(",").map((offer) => offer.trim());

export const isPageSocket = (request: Request) =>
  request.headers.get("upgrade")?.toLowerCase() === "websocket" && offersOf(request).includes(PAGE_PROTOCOL);

export function editToken(request: Request): string | undefined {
  const given = request.headers.get("authorization") ?? (isPageSocket(request) ? offersOf(request).find((offer) => offer.startsWith("bearer."))?.replace(".", " ") : undefined);
  return given === undefined ? undefined : given.match(/^bearer ([0-9a-f]{64})$/i)?.[1] ?? "";
}

export const answerSocket = (request: Request, socket: WebSocket) =>
  new Response(null, { status: 101, webSocket: socket, headers: isPageSocket(request) ? { "sec-websocket-protocol": PAGE_PROTOCOL } : {} });

export function closeSocket(request: Request, status: number): Response {
  const { 0: theirs, 1: ours } = new WebSocketPair();
  ours.accept();
  ours.close(4000 + status);
  return answerSocket(request, theirs);
}

export const mebibytes = (value: string) => Number(value) * 1024 * 1024;

export async function readUpTo(request: Request, limit: number): Promise<Uint8Array | null> {
  if (Number(request.headers.get("content-length") ?? 0) > limit || !request.body) return null;
  const parts: Uint8Array[] = [];
  let size = 0;
  for await (const part of request.body as ReadableStream<Uint8Array>) {
    size += part.byteLength;
    if (size > limit) return null;
    parts.push(part);
  }
  const all = new Uint8Array(size);
  let at = 0;
  for (const part of parts) {
    all.set(part, at);
    at += part.byteLength;
  }
  return all;
}

export const sha256 = async (value: string) => new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value)));

export const hex = (value: Uint8Array) => value.toHex();
