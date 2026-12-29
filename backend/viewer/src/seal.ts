export const CHUNK = 1024 * 1024;
export const PACKAGE = "np.com.manjultamrakar.collector";
const NONCE = 12;
const TAG = 16;

export type ShareKey = { id: string; secret: Uint8Array<ArrayBuffer> };

const text = new TextEncoder();

function fromBase64Url(value: string): Uint8Array<ArrayBuffer> {
  const raw = atob(value.replaceAll("-", "+").replaceAll("_", "/"));
  return Uint8Array.from(raw, (c) => c.charCodeAt(0));
}

export function parseLink(path: string, fragment: string): ShareKey | null {
  const id = path.match(/^\/c\/([\w-]{43})\/?$/)?.[1];
  const key = fragment.match(/^#?1\.([\w-]{43})$/)?.[1];
  return id && key ? { id, secret: fromBase64Url(key) } : null;
}

export function appAddress(path: string, fragment: string): string | null {
  const id = path.match(/^\/c\/([\w-]{43})\/?$/)?.[1];
  const key = fragment.match(/^#?([12]\.[\w-]{43})$/)?.[1];
  return id && key ? `/app/#/c/${id}/${key}` : null;
}

export type PageAddress = { protocol: string; host: string; pathname: string; hash: string };

export const nativeAddress = ({ protocol, host, pathname, hash }: PageAddress) =>
  `intent://${host}${pathname}${hash}#Intent;scheme=${protocol.slice(0, -1)};package=${PACKAGE};end`;

export async function objectKey({ id, secret }: ShareKey, object: string): Promise<CryptoKey> {
  const material = await crypto.subtle.importKey("raw", secret, "HKDF", false, ["deriveKey"]);
  return crypto.subtle.deriveKey(
    { name: "HKDF", hash: "SHA-256", salt: text.encode(id), info: text.encode(`collector/1/${object}`) },
    material, { name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"],
  );
}

const label = (object: string, position: number, last: boolean) => text.encode(`${object}/${position}/${last ? "last" : "more"}`);

export async function openChunk(key: CryptoKey, object: string, position: number, last: boolean, sealed: Uint8Array<ArrayBuffer>): Promise<ArrayBuffer> {
  if (sealed.byteLength <= NONCE + TAG) throw new Error("short");
  return crypto.subtle.decrypt(
    { name: "AES-GCM", iv: sealed.subarray(0, NONCE), additionalData: label(object, position, last), tagLength: TAG * 8 }, key, sealed.subarray(NONCE),
  );
}

export async function sealChunk(key: CryptoKey, object: string, position: number, last: boolean, plain: Uint8Array<ArrayBuffer>, nonce = crypto.getRandomValues(new Uint8Array(NONCE))) {
  const sealed = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv: nonce, additionalData: label(object, position, last), tagLength: TAG * 8 }, key, plain));
  const all = new Uint8Array(NONCE + sealed.length);
  all.set(nonce);
  all.set(sealed, NONCE);
  return all;
}
