import { font, isFont } from "./fonts";
import { closeSocket, type Env, isPageSocket, json, mebibytes, readUpTo, refuse } from "./http";
import { chunksOf, isSealedSize } from "./objects";
import { UNUSED_DAYS } from "./canvas";
import { firstLogSpace } from "./room";

export { SharedCanvas } from "./canvas";
export { Ledger } from "./ledger";

const DAY = 24 * 60 * 60 * 1000;
export const LIFETIMES = [1, 7, 30, UNUSED_DAYS];

const encode = (id: DurableObjectId) => Uint8Array.fromHex(id.toString()).toBase64({ alphabet: "base64url", omitPadding: true });

function decode(env: Env, text: string): DurableObjectId | null {
  if (!/^[\w-]{43}$/.test(text)) return null;
  try {
    return env.CANVASES.idFromString(Uint8Array.fromBase64(text, { alphabet: "base64url" }).toHex());
  } catch {
    return null;
  }
}

export function networkOf(address: string): string {
  if (!address.includes(":")) return address;
  const [head = "", tail] = address.split("::");
  const start = head ? head.split(":") : [];
  const end = tail ? tail.split(":") : [];
  const full = tail === undefined ? start : [...start, ...Array(Math.max(0, 8 - start.length - end.length)).fill("0"), ...end];
  return full.slice(0, 4).map((part) => part.replace(/^0+(?=.)/, "").toLowerCase()).join(":");
}

const visitorOf = (request: Request) => networkOf(request.headers.get("cf-connecting-ip") ?? "unknown");

async function create(request: Request, env: Env): Promise<Response> {
  const body = await readUpTo(request, 1024);
  let wish: { bytes?: unknown; days?: unknown; editors?: unknown };
  try {
    wish = JSON.parse(new TextDecoder().decode(body ?? new Uint8Array()));
  } catch {
    return refuse("bad_request");
  }
  const { bytes, days, editors } = wish ?? {};
  if (!isSealedSize(bytes) || !LIFETIMES.includes(days as number)) return refuse("bad_request");
  if (editors !== undefined && !(typeof editors === "string" && /^[0-9a-f]{64}$/.test(editors))) return refuse("bad_request");
  if (bytes > mebibytes(env.MAX_SHARE_MIB)) return refuse("too_large");
  const chunks = chunksOf(bytes);

  const unique = env.CANVASES.newUniqueId();
  const id = encode(unique);
  const expires = Date.now() + (days as number) * DAY;
  const ledger = env.LEDGER.getByName("ledger");
  const reserved = await ledger.reserve(id, bytes + (editors ? firstLogSpace : 0), expires, visitorOf(request));
  if (reserved !== "ok") return refuse(reserved);
  try {
    const owner = await env.CANVASES.get(unique).open(id, { bytes, chunks, expires, renews: days === UNUSED_DAYS, editors: editors as string | undefined });
    return json({ id, owner, expires, chunks }, 201);
  } catch (error) {
    await ledger.release(id);
    throw error;
  }
}

export default {
  async fetch(request, env): Promise<Response> {
    const answer = await respond(request, env);
    return answer.status >= 400 && isPageSocket(request) ? closeSocket(request, answer.status) : answer;
  },
} satisfies ExportedHandler<Env>;

async function respond(request: Request, env: Env): Promise<Response> {
  const path = new URL(request.url).pathname;
  try {
    if (!(await env.PACE.limit({ key: visitorOf(request) })).success) return refuse("too_many");
    if (isFont(path)) return request.method === "GET" ? await font(path) : refuse("bad_request");
    if (path === "/api/limits" && request.method === "GET") return json({ bytes: mebibytes(env.MAX_SHARE_MIB), days: LIFETIMES });
    if (path === "/api/shares") return request.method === "POST" ? await create(request, env) : refuse("bad_request");
    const id = path.startsWith("/api/shares/") ? decode(env, path.split("/")[3] ?? "") : null;
    if (id) return await env.CANVASES.get(id).fetch(request);
    return refuse("not_found");
  } catch {
    return refuse("unavailable");
  }
}
