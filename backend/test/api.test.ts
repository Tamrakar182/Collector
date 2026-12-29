import { env } from "cloudflare:workers";
import { runDurableObjectAlarm, runInDurableObject, SELF } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import { networkOf } from "../src/index";
import { appAddress, nativeAddress, objectKey, openChunk, parseLink, sealChunk } from "../viewer/src/seal";

const CHUNK = 1024 * 1024 + 28;
let visitor = 0;

type Created = { id: string; owner: string; chunks: number; expires: number };

const call = (path: string, init: RequestInit = {}, address = "198.51.100.1") =>
  SELF.fetch(`https://collector.test${path}`, { ...init, headers: { "cf-connecting-ip": address, ...init.headers } });
const create = (body: unknown, address = `203.0.113.${++visitor}`) => call("/api/shares", { method: "POST", body: JSON.stringify(body) }, address);
const as = (owner: string) => ({ authorization: `Bearer ${owner}` });
const put = (s: Created, position: number, body: Uint8Array, owner = s.owner) =>
  call(`/api/shares/${s.id}/document/${position}`, { method: "PUT", body, headers: as(owner) });
const problem = async (response: Response) => [response.status, ((await response.json()) as { error: string }).error];
const objectOf = (s: Created) => env.CANVASES.get(env.CANVASES.idFromString(Uint8Array.fromBase64(s.id, { alphabet: "base64url" }).toHex()));

async function shared(bytes = 100): Promise<Created> {
  const response = await create({ bytes, days: 1 });
  expect(response.status).toBe(201);
  return response.json();
}

async function published(body = new Uint8Array(100).fill(7)) {
  const s = await shared(body.length);
  for (let i = 0; i < s.chunks; i++) expect((await put(s, i, body.slice(i * CHUNK, (i + 1) * CHUNK))).status).toBe(200);
  expect((await call(`/api/shares/${s.id}/publish`, { method: "POST", headers: as(s.owner) })).status).toBe(200);
  return s;
}

describe("sharing a copy", () => {
  it("gives back exactly what was uploaded, in several chunks", async () => {
    const body = new Uint8Array(CHUNK + 500);
    for (let i = 0; i < body.length; i++) body[i] = i * 31;
    const s = await published(body);
    expect(await (await call(`/api/shares/${s.id}`)).json()).toEqual({ bytes: body.length, chunks: 2, expires: s.expires });
    const parts = await Promise.all([0, 1].map(async (i) => new Uint8Array(await (await call(`/api/shares/${s.id}/document/${i}`)).arrayBuffer())));
    expect(parts[0]).toEqual(body.slice(0, CHUNK));
    expect(parts[1]).toEqual(body.slice(CHUNK));
  });

  it("is invisible until published, and fixed afterwards", async () => {
    const s = await shared();
    expect(await problem(await call(`/api/shares/${s.id}`))).toEqual([404, "not_found"]);
    expect(await problem(await call(`/api/shares/${s.id}/publish`, { method: "POST", headers: as(s.owner) }))).toEqual([409, "incomplete"]);
    await put(s, 0, new Uint8Array(100));
    expect(await problem(await call(`/api/shares/${s.id}/document/0`))).toEqual([404, "not_found"]);
    await call(`/api/shares/${s.id}/publish`, { method: "POST", headers: as(s.owner) });
    expect(await problem(await put(s, 0, new Uint8Array(100)))).toEqual([409, "already_published"]);
  });

  it("only lets the owner write, publish or revoke", async () => {
    const s = await shared();
    const wrong = "0".repeat(64);
    expect(await problem(await put(s, 0, new Uint8Array(100), wrong))).toEqual([403, "not_allowed"]);
    expect(await problem(await call(`/api/shares/${s.id}`, { method: "DELETE" }))).toEqual([403, "not_allowed"]);
    expect(await problem(await call(`/api/shares/${s.id}/publish`, { method: "POST", headers: as(wrong) }))).toEqual([403, "not_allowed"]);
  });

  it("refuses chunks of the wrong size or place", async () => {
    const s = await shared(CHUNK + 500);
    expect(await problem(await put(s, 0, new Uint8Array(10)))).toEqual([400, "wrong_size"]);
    expect(await problem(await put(s, 1, new Uint8Array(501)))).toEqual([400, "wrong_size"]);
    expect(await problem(await put(s, 2, new Uint8Array(500)))).toEqual([400, "bad_request"]);
  });

  it("disappears when revoked and gives its space back", async () => {
    const s = await published();
    expect((await call(`/api/shares/${s.id}`, { method: "DELETE", headers: as(s.owner) })).status).toBe(200);
    expect(await problem(await call(`/api/shares/${s.id}/document/0`))).toEqual([404, "not_found"]);
    await runInDurableObject(objectOf(s), (_, state) => {
      expect(state.storage.sql.exec("SELECT name FROM sqlite_master WHERE name IN ('share', 'chunk')").toArray()).toEqual([]);
    });
    await runInDurableObject(env.LEDGER.getByName("ledger"), (_, state) => {
      expect(state.storage.sql.exec("SELECT id FROM reservation WHERE id = ?", s.id).toArray()).toEqual([]);
    });
  });

  it("disappears when it expires, even before the alarm runs", async () => {
    const s = await published();
    await runInDurableObject(objectOf(s), (_, state) => { state.storage.sql.exec("UPDATE share SET expires = ?", Date.now() - 1); });
    expect(await problem(await call(`/api/shares/${s.id}`))).toEqual([404, "not_found"]);
    expect(await runDurableObjectAlarm(objectOf(s))).toBe(true);
    await runInDurableObject(objectOf(s), (_, state) => {
      expect(state.storage.sql.exec("SELECT name FROM sqlite_master WHERE name = 'chunk'").toArray()).toEqual([]);
    });
  });
});

describe("limits", () => {
  it("lasts while someone opens it now and then", async () => {
    const day = 24 * 60 * 60 * 1000;
    const s = (await (await create({ bytes: 100, days: 90 })).json()) as Created;
    await put(s, 0, new Uint8Array(100));
    await call(`/api/shares/${s.id}/publish`, { method: "POST", headers: as(s.owner) });
    const age = (left: number) => runInDurableObject(objectOf(s), (_, state) => { state.storage.sql.exec("UPDATE share SET expires = ?", Date.now() + left); });
    await age(5 * day);
    const seen = (await (await call(`/api/shares/${s.id}`)).json()) as { expires: number; renews: boolean };
    expect(seen.renews).toBe(true);
    expect(seen.expires).toBeGreaterThan(Date.now() + 89 * day);
    await runInDurableObject(env.LEDGER.getByName("ledger"), (_, state) => {
      expect(state.storage.sql.exec("SELECT expires FROM reservation WHERE id = ?", s.id).one().expires).toBe(seen.expires);
    });
    await runDurableObjectAlarm(objectOf(s));
    expect((await call(`/api/shares/${s.id}`)).status).toBe(200);
    await age(-1);
    expect((await call(`/api/shares/${s.id}`)).status).toBe(404);
    await runDurableObjectAlarm(objectOf(s));
    await runInDurableObject(env.LEDGER.getByName("ledger"), (_, state) => {
      expect(state.storage.sql.exec("SELECT 1 FROM reservation WHERE id = ?", s.id).toArray()).toEqual([]);
    });

    const fixed = await published();
    await runInDurableObject(objectOf(fixed), (_, state) => { state.storage.sql.exec("UPDATE share SET expires = ?", Date.now() + 1000 * 60); });
    expect(((await (await call(`/api/shares/${fixed.id}`)).json()) as { expires: number }).expires).toBeLessThan(Date.now() + day);
    await call(`/api/shares/${fixed.id}`, { method: "DELETE", headers: as(fixed.owner) });
  });

  it("limits how much one visitor stores in a day", async () => {
    const address = "192.0.2.78";
    const made = [];
    for (let i = 0; i < 2; i++) made.push((await (await create({ bytes: 2.5 * 1024 * 1024, days: 1 }, address)).json()) as Created);
    expect(await problem(await create({ bytes: 2.5 * 1024 * 1024, days: 1 }, address))).toEqual([429, "too_many"]);
    for (const s of made) await call(`/api/shares/${s.id}`, { method: "DELETE", headers: as(s.owner) });
  });

  it("refuses what is too large, malformed or too long-lived", async () => {
    expect(await problem(await create({ bytes: 4 * 1024 * 1024, days: 1 }))).toEqual([413, "too_large"]);
    for (const bad of [{ bytes: 100, days: 365 }, { bytes: -1, days: 1 }, { bytes: 1.5, days: 1 }, { bytes: 28, days: 1 }, { bytes: CHUNK + 5, days: 1 }, null, "x"]) {
      expect(await problem(await create(bad))).toEqual([400, "bad_request"]);
    }
  });

  it("limits shares per visitor and stores no address", async () => {
    const address = "192.0.2.77";
    for (let i = 0; i < 4; i++) expect((await create({ bytes: 100, days: 1 }, address)).status).toBe(201);
    expect(await problem(await create({ bytes: 100, days: 1 }, address))).toEqual([429, "too_many"]);
    await runInDurableObject(env.LEDGER.getByName("ledger"), (_, state) => {
      expect(JSON.stringify(state.storage.sql.exec("SELECT * FROM visitor").toArray())).not.toContain(address);
    });
  });

  it("stops when the whole allowance is reserved", async () => {
    const size = 3 * 1024 * 1024;
    const made: Created[] = [];
    let last = await create({ bytes: size, days: 1 });
    while (last.status === 201 && made.length < 5) {
      made.push(await last.json());
      last = await create({ bytes: size, days: 1 });
    }
    expect(await problem(last)).toEqual([507, "full"]);
    await Promise.all(made.map((s) => call(`/api/shares/${s.id}`, { method: "DELETE", headers: as(s.owner) })));
    expect((await create({ bytes: size, days: 1 })).status).toBe(201);
  });

  it("slows down one visitor without affecting others", async () => {
    const statuses = await Promise.all(Array.from({ length: 301 }, () => call("/api/limits", {}, "192.0.2.200").then((r) => r.status)));
    expect(statuses).toContain(429);
    expect((await call("/api/limits", {}, "192.0.2.201")).status).toBe(200);
  });

  it("treats one IPv6 network as one visitor", () => {
    expect(networkOf("2001:db8:0:7::1")).toBe(networkOf("2001:0db8:0000:0007:aaaa:bbbb:cccc:dddd"));
    expect(networkOf("2001:db8:0:8::1")).not.toBe(networkOf("2001:db8:0:7::1"));
    expect(networkOf("::1")).toBe("0:0:0:0");
    expect(networkOf("198.51.100.4")).toBe("198.51.100.4");
  });

  it("fetches only Noto fonts for the web app", async () => {
    for (const name of ["", "roboto/v1/a.woff2", "notosans/v1/../../x.woff2", "notosans/v1/a.js", "notosans/v1/a.woff2/b", "notosans/v1/a%2F.woff2"]) {
      expect((await call(`/app/fonts/${name}`)).status).toBe(404);
    }
    expect((await call("/app/fonts/notosans/v1/a.woff2", { method: "POST" })).status).toBe(400);
  });

  it("knows made-up ids without waking anything", async () => {
    for (const id of ["x", "A".repeat(43), "../..", "%00"]) expect((await call(`/api/shares/${id}`)).status).toBe(404);
  });
});

describe("the seal", () => {
  it("sends editing links to the web app, and only whole ones", () => {
    const [id, key] = ["i".repeat(43), "k".repeat(43)];
    expect(appAddress(`/c/${id}`, `#2.${key}`)).toBe(`/app/#/c/${id}/2.${key}`);
    expect(appAddress(`/c/${id}`, `#1.${key}`)).toBe(`/app/#/c/${id}/1.${key}`);
    expect(parseLink(`/c/${id}`, `#2.${key}`)).toBeNull();
    for (const [path, part] of [[`/c/${id}`, `#3.${key}`], [`/c/${id}`, "#2.short"], [`/x/${id}`, `#2.${key}`]] as const) expect(appAddress(path, part)).toBeNull();
  });

  it("keeps the whole link when handing it to the Android app", () => {
    expect(nativeAddress({ protocol: "https:", host: "collector.test", pathname: "/c/id", hash: "#2.key" }))
      .toBe("intent://collector.test/c/id#2.key#Intent;scheme=https;package=np.com.manjultamrakar.collector;end");
  });

  it("opens only the right chunk, in the right place, with the right key", async () => {
    const link = parseLink(`/c/${"A".repeat(43)}`, `#1.${"B".repeat(42)}A`)!;
    const key = await objectKey(link, "document");
    const plain = new TextEncoder().encode("Namaste");
    const sealed = await sealChunk(key, "document", 0, true, plain);
    expect(new Uint8Array(await openChunk(key, "document", 0, true, sealed))).toEqual(plain);
    await expect(openChunk(key, "document", 1, true, sealed)).rejects.toThrow();
    await expect(openChunk(key, "document", 0, false, sealed)).rejects.toThrow();
    const other = await objectKey({ ...link, id: "C".repeat(43) }, "document");
    await expect(openChunk(other, "document", 0, true, sealed)).rejects.toThrow();
    sealed[20]! ^= 1;
    await expect(openChunk(key, "document", 0, true, sealed)).rejects.toThrow();
  });
});
