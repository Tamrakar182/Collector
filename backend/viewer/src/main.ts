import { Archive } from "./archive";
import { type Bounds, Camera } from "./camera";
import { readCollection, type Piece } from "./collection";
import { css, isDark, Painter } from "./draw";
import { hasNativeApp, nativeAddress } from "./native";
import { appAddress, objectKey, openChunk, parseLink, type ShareKey } from "./seal";

class Refusal extends Error {}

const find = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;
const DOCUMENT = "document";
const AT_ONCE = 4;
const APP_LOCK = "collector";
const GARBAGE_COLLECTION = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 95, 1, 120, 0]);
const LARGEST = 512 * 1024 * 1024;

const Messages = {
  missing: "There is nothing at this address.",
  incomplete: "This link is incomplete. Ask for it again, and copy all of it, including the part after the #.",
  gone: "This link has expired, was turned off, or never existed.",
  sealed: "This collection can't be opened with this link. Part of the link may be missing or changed.",
  newer: "This collection was made with a newer version of Collector. Reload the page, or try again later.",
  busy: "Collector links are very busy right now. Try again in a while.",
  offline: "Couldn't reach the server. Check your connection and reload.",
  damaged: "This collection couldn't be shown.",
};

async function get(path: string): Promise<Response> {
  let response: Response;
  try {
    response = await fetch(path, { cache: "no-store", credentials: "omit" });
  } catch {
    throw new Refusal(Messages.offline);
  }
  if (response.status === 404) throw new Refusal(Messages.gone);
  if (!response.ok) throw new Refusal(Messages.busy);
  return response;
}

async function download(link: ShareKey, onProgress: (part: number) => void) {
  const share = (await (await get(`/api/shares/${link.id}`)).json()) as { bytes: number; chunks: number; expires: number; renews?: boolean };
  if (!(share.bytes <= LARGEST && share.chunks <= LARGEST / 1024)) throw new Refusal(Messages.damaged);
  const key = await objectKey(link, DOCUMENT);
  const parts: ArrayBuffer[] = [];
  let next = 0;
  let done = 0;
  const worker = async () => {
    while (next < share.chunks) {
      const i = next++;
      const sealed = new Uint8Array(await (await get(`/api/shares/${link.id}/${DOCUMENT}/${i}`)).arrayBuffer());
      try {
        parts[i] = await openChunk(key, DOCUMENT, i, i === share.chunks - 1, sealed);
      } catch {
        throw new Refusal(Messages.sealed);
      }
      onProgress(++done / share.chunks);
    }
  };
  await Promise.all(Array.from({ length: Math.min(AT_ONCE, share.chunks) }, worker));
  const file = new Uint8Array(parts.reduce((sum, part) => sum + part.byteLength, 0));
  let at = 0;
  for (const part of parts) {
    file.set(new Uint8Array(part), at);
    at += part.byteLength;
  }
  return { file, expires: share.renews ? null : share.expires };
}

function boundsOf(pieces: Piece[], origin: { x: number; y: number }): Bounds {
  const all = { left: Infinity, top: Infinity, right: -Infinity, bottom: -Infinity };
  for (const { transform: t } of pieces) {
    const turn = (t.rotation * Math.PI) / 180;
    const [c, s] = [Math.abs(Math.cos(turn)), Math.abs(Math.sin(turn))];
    const w = ((t.width * c + t.height * s) * t.scale) / 2;
    const h = ((t.width * s + t.height * c) * t.scale) / 2;
    all.left = Math.min(all.left, t.x - origin.x - w);
    all.right = Math.max(all.right, t.x - origin.x + w);
    all.top = Math.min(all.top, t.y - origin.y - h);
    all.bottom = Math.max(all.bottom, t.y - origin.y + h);
  }
  return pieces.length ? all : { left: -200, top: -200, right: 200, bottom: 200 };
}

function offerCopy(file: Uint8Array<ArrayBuffer>, title: string) {
  const name = title.replace(/[^\p{L}\p{N} _-]/gu, " ").replace(/\s+/g, " ").trim().slice(0, 50) || "Collection";
  find("save").addEventListener("click", () => {
    const link = document.createElement("a");
    link.href = URL.createObjectURL(new Blob([file], { type: "application/vnd.np.com.manjultamrakar.collector+zip" }));
    link.download = `${name}.collector`;
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 60_000);
  });
}

async function canOpenApp(): Promise<boolean> {
  try {
    if (!WebAssembly.validate(GARBAGE_COLLECTION)) return false;
    const { held = [] } = await navigator.locks.query();
    return !held.some((lock) => lock.name === APP_LOCK);
  } catch {
    return false;
  }
}

async function offerNativeApp() {
  const address = nativeAddress(location);
  find<HTMLAnchorElement>("native").href = address;
  const opening = find("message").textContent;
  find("message").textContent = "You have the Collector app. This canvas opens there.";
  document.body.dataset.state = "native";
  const stay = new Promise((done) => find("stay").addEventListener("click", done, { once: true }));
  location.assign(address);
  await stay;
  find("message").textContent = opening;
  document.body.dataset.state = "loading";
}

async function show() {
  const inApp = appAddress(location.pathname, location.hash);
  const link = parseLink(location.pathname, location.hash);
  if (inApp && (await hasNativeApp())) await offerNativeApp();
  if (inApp && (!link || (await canOpenApp()))) return location.replace(inApp);
  if (!link) throw new Refusal(location.pathname.startsWith("/c/") ? Messages.incomplete : Messages.missing);
  const { file, expires } = await download(link, (part) => { find<HTMLProgressElement>("progress").value = part; });
  const archive = new Archive(file);
  const collection = await readCollection(archive);
  const origin = collection.pieces[0]?.transform ?? { x: 0, y: 0 };
  const stage = find("stage");
  const world = find("world");
  if (collection.paper !== null) {
    stage.style.setProperty("--paper", css(collection.paper));
    stage.style.setProperty("--ink", isDark(collection.paper) ? "#fff" : "#1b1b1f");
  }
  stage.dataset.pattern = collection.pattern.toLowerCase();
  await document.fonts.load('700 20px "Google Sans Flex"').catch(() => undefined);
  const painter = new Painter(archive, collection);
  world.append(...(await Promise.all(collection.pieces.map((piece) => painter.draw(piece, origin)))));

  document.title = `${collection.title} · Collector`;
  find("title").textContent = collection.title;
  find("until").textContent = expires === null ? "Link works while it's in use" : `Link works until ${new Date(expires).toLocaleDateString(undefined, { day: "numeric", month: "long", year: "numeric" })}`;
  offerCopy(file, collection.title);
  find("edit").addEventListener("click", () => location.assign(inApp!));
  const camera = new Camera(stage, world, boundsOf(collection.pieces, origin));
  find("closer").addEventListener("click", () => camera.zoomBy(1.4));
  find("farther").addEventListener("click", () => camera.zoomBy(1 / 1.4));
  find("fit").addEventListener("click", () => camera.fit());
  document.body.dataset.state = "open";
}

addEventListener("hashchange", () => location.reload());
show().catch((error: unknown) => {
  const newer = error instanceof Error && error.message === "newer";
  find("message").textContent = error instanceof Refusal ? error.message : newer ? Messages.newer : Messages.damaged;
  document.body.dataset.state = "refused";
});
