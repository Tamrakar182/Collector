import { env } from "cloudflare:workers";
import { runInDurableObject, SELF } from "cloudflare:test";
import { afterEach, describe, expect, it } from "vitest";
import { CHUNK, SEAL } from "../src/objects";
import { Closed, Kind, LARGEST_EDIT, Refusal } from "../src/room";

type Room = { id: string; owner: string; token: string };
type Frame = { kind: number; number: number; id: string; data: Uint8Array };

let visitor = 0;
const made: { id: string; owner: string }[] = [];
const call = (path: string, init: RequestInit = {}) =>
  SELF.fetch(`https://collector.test${path}`, { ...init, headers: { "cf-connecting-ip": `203.0.114.${visitor % 250}`, ...init.headers } });
const sha256 = async (text: string) => new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text))).toHex();
const objectOf = (id: string) => env.CANVASES.get(env.CANVASES.idFromString(Uint8Array.fromBase64(id, { alphabet: "base64url" }).toHex()));

async function room(isPublished = true): Promise<Room> {
  visitor++;
  const token = crypto.getRandomValues(new Uint8Array(32)).toHex();
  const response = await call("/api/shares", { method: "POST", body: JSON.stringify({ bytes: 100, days: 1, editors: await sha256(token) }) });
  expect(response.status).toBe(201);
  const { id, owner } = (await response.json()) as { id: string; owner: string };
  made.push({ id, owner });
  if (isPublished) {
    const headers = { authorization: `Bearer ${owner}` };
    await call(`/api/shares/${id}/document/0`, { method: "PUT", body: new Uint8Array(100), headers });
    expect((await call(`/api/shares/${id}/publish`, { method: "POST", headers })).status).toBe(200);
  }
  return { id, owner, token };
}

const knock = (r: Room, after = 0, token: string | null = r.token) =>
  call(`/api/shares/${r.id}/live?after=${after}`, { headers: { upgrade: "websocket", ...(token && { authorization: `Bearer ${token}` }) } });

const knockFromPage = (r: Room, after = 0, ...offers: string[]) =>
  call(`/api/shares/${r.id}/live?after=${after}`, { headers: { upgrade: "websocket", "sec-websocket-protocol": ["collector.1", ...offers].join(", ") } });

class Person {
  readonly heard: Frame[] = [];
  closed: number | null = null;
  private wake = () => {};

  constructor(readonly socket: WebSocket) {
    socket.binaryType = "arraybuffer";
    socket.addEventListener("message", ({ data }) => {
      const all = new Uint8Array(data as ArrayBuffer);
      const id = all.slice(9, 25).toHex();
      this.heard.push({ kind: all[0]!, number: Number(new DataView(all.buffer).getBigUint64(1)), id, data: all.slice(25) });
      this.wake();
    });
    socket.addEventListener("close", ({ code }) => { this.closed = code; this.wake(); });
    socket.accept();
  }

  static async join(r: Room, after = 0, token: string | null = r.token) {
    const response = await knock(r, after, token);
    expect(response.status).toBe(101);
    return new Person(response.webSocket!);
  }

  async until(done: (p: Person) => boolean) {
    while (!done(this)) await new Promise<void>((resolve) => { this.wake = resolve; });
    return this;
  }

  hears = (count: number) => this.until((p) => p.heard.length >= count);
  edits = () => this.heard.filter((f) => f.kind === Kind.edit).map((f) => f.number);

  edit(id: string, size = 40, fill = 1) {
    const all = new Uint8Array(17 + size).fill(fill);
    all[0] = Kind.edit;
    all.set(Uint8Array.fromHex(id), 1);
    this.socket.send(all);
  }
}

const idOf = (n: number) => n.toString(16).padStart(32, "0");

describe("editing together", () => {
  afterEach(async () => {
    for (const { id, owner } of made.splice(0)) await call(`/api/shares/${id}`, { method: "DELETE", headers: { authorization: `Bearer ${owner}` } });
  });

  it("numbers edits, passes them on, and only confirms them to their sender", async () => {
    const r = await room();
    const [a, b] = [await Person.join(r), await Person.join(r)];
    await Promise.all([a.hears(1), b.hears(1)]);
    a.edit(idOf(1), 40, 7);
    await b.hears(2);
    b.edit(idOf(2));
    await Promise.all([a.hears(3), b.hears(3)]);
    expect(a.heard.map((f) => [f.kind, f.number])).toEqual([[Kind.caughtUp, 0], [Kind.accepted, 1], [Kind.edit, 2]]);
    expect(b.heard.map((f) => [f.kind, f.number])).toEqual([[Kind.caughtUp, 0], [Kind.edit, 1], [Kind.accepted, 2]]);
    expect(b.heard[1]).toEqual({ kind: Kind.edit, number: 1, id: idOf(1), data: new Uint8Array(40).fill(7) });
  });

  it("gives an edit sent twice its first number, and tells nobody else again", async () => {
    const r = await room();
    const [a, b] = [await Person.join(r), await Person.join(r)];
    a.edit(idOf(1)); a.edit(idOf(1)); a.edit(idOf(2));
    await Promise.all([a.hears(4), b.hears(3)]);
    expect(a.heard.slice(1).map((f) => f.number)).toEqual([1, 1, 2]);
    expect(b.edits()).toEqual([1, 2]);
  });

  it("catches up in pages without gaps while others keep editing", async () => {
    const r = await room();
    const a = await Person.join(r);
    for (let n = 1; n <= 7; n++) a.edit(idOf(n), 250_000);
    await a.hears(8);
    const late = await Person.join(r, 1);
    await late.until((p) => p.heard.some((f) => f.kind === Kind.caughtUp));
    expect(late.edits()).toEqual([2, 3, 4, 5, 6]);
    a.edit(idOf(8));
    await a.hears(9);
    late.socket.send(new Uint8Array([Kind.more]));
    await late.until((p) => p.edits().includes(8));
    a.edit(idOf(9));
    await late.until((p) => p.edits().includes(9));
    expect(late.edits()).toEqual([2, 3, 4, 5, 6, 7, 8, 9]);
  });

  it("lets people without the edit token watch, not write", async () => {
    const r = await room();
    const a = await Person.join(r);
    const watcher = await Person.join(r, 0, null);
    a.edit(idOf(1));
    await watcher.hears(2);
    expect(watcher.edits()).toEqual([1]);
    watcher.edit(idOf(2));
    await watcher.until((p) => p.closed !== null);
    expect(watcher.closed).toBe(Closed.notAllowed);
    expect((await knock(r, 0, "0".repeat(64))).status).toBe(403);
    expect((await knock(r, 0, r.owner)).status).toBe(403);
  });

  it("refuses to join copies, unfinished rooms, the future, and without a socket", async () => {
    const r = await room();
    expect((await knock(await room(false))).status).toBe(404);
    expect((await knock(r, 5)).status).toBe(400);
    expect((await call(`/api/shares/${r.id}/live?after=0`)).status).toBe(400);
    const copy = (await (await call("/api/shares", { method: "POST", body: JSON.stringify({ bytes: 100, days: 1 }) })).json()) as Room;
    await call(`/api/shares/${copy.id}/document/0`, { method: "PUT", body: new Uint8Array(100), headers: { authorization: `Bearer ${copy.owner}` } });
    await call(`/api/shares/${copy.id}/publish`, { method: "POST", headers: { authorization: `Bearer ${copy.owner}` } });
    expect((await knock({ ...copy, token: r.token })).status).toBe(404);
    expect((await call("/api/shares", { method: "POST", body: JSON.stringify({ bytes: 100, days: 1, editors: "short" }) })).status).toBe(400);
    expect(await (await call(`/api/shares/${r.id}`)).json()).toMatchObject({ live: true, bytes: 100 });
  });

  it("refuses edits that don't fit, and everything the sender sends after them", async () => {
    const r = await room();
    const [a, b] = [await Person.join(r), await Person.join(r)];
    b.edit(idOf(1), LARGEST_EDIT + 1); b.edit(idOf(2));
    await b.hears(3);
    expect(b.heard.slice(1).map((f) => [f.kind, f.number])).toEqual([[Kind.refused, Refusal.tooLarge], [Kind.refused, Refusal.tooLarge]]);
    a.edit(idOf(3), LARGEST_EDIT); a.edit(idOf(4), LARGEST_EDIT - 50); a.edit(idOf(5), 60); a.edit(idOf(6), 40);
    await a.hears(5);
    expect(a.heard.slice(1).map((f) => [f.kind, f.number])).toEqual([
      [Kind.accepted, 1], [Kind.accepted, 2], [Kind.refused, Refusal.full], [Kind.refused, Refusal.full],
    ]);
  });

  it("limits people, and disconnects those who flood or send nonsense", async () => {
    const r = await room();
    const people = await Promise.all([1, 2, 3, 4].map(() => Person.join(r)));
    expect((await knock(r)).status).toBe(429);
    for (let n = 0; n < 260; n++) people[0]!.edit(idOf(1));
    await people[0]!.until((p) => p.closed !== null);
    expect(people[0]!.closed).toBe(Closed.tooFast);
    people[1]!.socket.send("hello");
    people[2]!.socket.send(new Uint8Array([Kind.edit, 1, 2]));
    people[3]!.socket.send(new Uint8Array([Kind.more]));
    for (const p of people.slice(1)) expect((await p.until((q) => q.closed !== null)).closed).toBe(Closed.confused);
    await Person.join(r);
  });

  it("disconnects everyone when the owner ends it", async () => {
    const r = await room();
    const a = await Person.join(r);
    expect((await call(`/api/shares/${r.id}`, { method: "DELETE", headers: { authorization: `Bearer ${r.token}` } })).status).toBe(403);
    await call(`/api/shares/${r.id}`, { method: "DELETE", headers: { authorization: `Bearer ${r.owner}` } });
    expect((await a.until((p) => p.closed !== null)).closed).toBe(Closed.gone);
    expect((await knock(r)).status).toBe(404);
  });

  const put = (r: Room, name: string, body: Uint8Array, token = r.token) => {
    const headers = { authorization: `Bearer ${token}` };
    return {
      begin: () => call(`/api/shares/${r.id}/${name}`, { method: "POST", body: JSON.stringify({ bytes: body.length }), headers }),
      part: (n: number, attempt: number) =>
        call(`/api/shares/${r.id}/${name}/${n}?attempt=${attempt}`, { method: "PUT", body: body.slice(n * (CHUNK + SEAL), (n + 1) * (CHUNK + SEAL)), headers }),
    };
  };
  const store = async (r: Room, name: string, body: Uint8Array) => {
    const { begin, part } = put(r, name, body);
    const { attempt, chunks } = (await (await begin()).json()) as { attempt: number; chunks: number };
    for (let n = 0; n < chunks; n++) expect((await part(n, attempt)).status).toBe(200);
  };
  const photo = `asset/${"ab".repeat(32)}`;

  it("keeps photos once, in chunks, invisible until complete", async () => {
    const r = await room();
    const body = new Uint8Array(CHUNK + SEAL + 100).map((_, n) => n * 7);
    const { begin, part } = put(r, photo, body);
    expect(await (await begin()).json()).toEqual({ ready: false, attempt: 1, chunks: 2 });
    await part(0, 1);
    expect((await call(`/api/shares/${r.id}/${photo}`)).status).toBe(404);
    expect(await (await begin()).json()).toMatchObject({ attempt: 2 });
    expect((await part(1, 1)).status).toBe(409);
    await part(0, 2);
    expect(await (await part(1, 2)).json()).toEqual({ ready: true });
    expect(await (await begin()).json()).toEqual({ ready: true });
    expect(await (await call(`/api/shares/${r.id}/${photo}`)).json()).toEqual({ bytes: body.length, chunks: 2 });
    expect(new Uint8Array(await (await call(`/api/shares/${r.id}/${photo}/1`)).arrayBuffer())).toEqual(body.slice(CHUNK + SEAL));
  });

  it("takes photos only from editors, with proper names, and within the limits", async () => {
    const r = await room();
    const body = new Uint8Array(100);
    expect((await put(r, photo, body, "0".repeat(64)).begin()).status).toBe(403);
    expect((await put(r, photo, body, r.owner).begin()).status).toBe(403);
    for (const name of ["asset/short", "asset", "snapshot/0", "snapshot/1", "other/1"]) expect((await put(r, name, body).begin()).status).toBeGreaterThanOrEqual(400);
    expect((await put(r, photo, new Uint8Array(SEAL)).begin()).status).toBe(400);
    expect((await put(r, photo, new Uint8Array(4 * CHUNK)).begin()).status).toBe(413);
    await store(r, photo, new Uint8Array(2 * CHUNK));
    expect((await put(r, `asset/${"cd".repeat(32)}`, new Uint8Array(2 * CHUNK)).begin()).status).toBe(507);
    const unfinished = await room(false);
    expect((await put(unfinished, photo, body).begin()).status).toBe(403);
  });

  it("trims edits that two snapshots cover, and still knows their ids", async () => {
    const r = await room();
    const a = await Person.join(r);
    for (let n = 1; n <= 6; n++) a.edit(idOf(n), 300_000);
    await a.hears(7);
    expect((await put(r, "snapshot/7", new Uint8Array(100)).begin()).status).toBe(400);
    await store(r, "snapshot/2", new Uint8Array(100));
    expect((await knock(r, 0)).status).toBe(101);
    await store(r, "snapshot/4", new Uint8Array(200));
    expect((await put(r, "snapshot/3", new Uint8Array(100)).begin()).status).toBe(400);
    expect((await knock(r, 1)).status).toBe(410);
    expect(await (await call(`/api/shares/${r.id}/snapshot`)).json()).toEqual({ number: 4, bytes: 200, chunks: 1 });
    const late = await Person.join(r, 2);
    await late.until((p) => p.edits().includes(5));
    await store(r, "snapshot/6", new Uint8Array(300));
    expect((await call(`/api/shares/${r.id}/snapshot/2`)).status).toBe(404);
    a.edit(idOf(1), 300_000); a.edit(idOf(7), 900_000); a.edit(idOf(8), 300_000);
    const answers = (p: Person) => p.heard.filter((f) => f.kind === Kind.accepted).slice(6);
    await a.until((p) => answers(p).length === 3);
    expect(answers(a).map((f) => [f.kind, f.number])).toEqual([[Kind.accepted, 1], [Kind.accepted, 7], [Kind.accepted, 8]]);
  });

  it("sends someone who falls behind the trimmed edits away to a snapshot", async () => {
    const r = await room();
    const a = await Person.join(r);
    for (let n = 1; n <= 7; n++) a.edit(idOf(n), 280_000);
    await a.hears(8);
    const slow = await Person.join(r);
    await slow.until((p) => p.heard.some((f) => f.kind === Kind.caughtUp));
    expect(slow.edits()).toEqual([1, 2, 3, 4]);
    await store(r, "snapshot/6", new Uint8Array(100));
    await store(r, "snapshot/7", new Uint8Array(100));
    slow.socket.send(new Uint8Array([Kind.more]));
    expect((await slow.until((p) => p.closed !== null)).closed).toBe(Closed.trimmed);
  });

  it("shows editors who is here, and keeps nothing of it", async () => {
    const r = await room();
    const a = await Person.join(r);
    const b = await Person.join(r);
    const watcher = await Person.join(r, 0, null);
    for (const p of [a, b, watcher]) await p.hears(1);
    a.socket.send(new Uint8Array(60).fill(Kind.here));
    await b.hears(2);
    expect(b.heard[1]).toMatchObject({ kind: Kind.here, number: 1 });
    a.socket.close();
    await b.hears(3);
    expect(b.heard[2]).toMatchObject({ kind: Kind.left, number: 1 });
    b.edit(idOf(1));
    await watcher.hears(2);
    expect(watcher.heard.map((f) => f.kind)).toEqual([Kind.caughtUp, Kind.edit]);
    const late = await Person.join(r);
    await late.hears(2);
    expect(late.heard.map((f) => f.kind)).toEqual([Kind.edit, Kind.caughtUp]);
    b.socket.send(new Uint8Array(5000).fill(Kind.here));
    expect((await b.until((p) => p.closed !== null)).closed).toBe(Closed.confused);
    watcher.socket.send(new Uint8Array(60).fill(Kind.here));
    expect((await watcher.until((p) => p.closed !== null)).closed).toBe(Closed.confused);
  });

  it("reserves space for its edits only as they come", async () => {
    const r = await room();
    const space = () => runInDurableObject(env.LEDGER.getByName("ledger"), (_, state) => state.storage.sql.exec("SELECT bytes FROM reservation WHERE id = ?", r.id).one().bytes);
    expect(await space()).toBe(100 + CHUNK);
    const a = await Person.join(r);
    const b = await Person.join(r);
    for (let n = 1; n <= 6; n++) a.edit(idOf(n), 300_000);
    await a.hears(7);
    await b.hears(7);
    expect(a.heard.map((f) => f.number)).toEqual([0, 1, 2, 3, 4, 5, 6]);
    expect(b.edits()).toEqual([1, 2, 3, 4, 5, 6]);
    expect(await space()).toBe(100 + 2 * CHUNK);
  });

  it("stays while someone is connected when its time comes", async () => {
    visitor++;
    const token = crypto.getRandomValues(new Uint8Array(32)).toHex();
    const s = (await (await call("/api/shares", { method: "POST", body: JSON.stringify({ bytes: 100, days: 90, editors: await sha256(token) }) })).json()) as { id: string; owner: string };
    made.push(s);
    const headers = { authorization: `Bearer ${s.owner}` };
    await call(`/api/shares/${s.id}/document/0`, { method: "PUT", body: new Uint8Array(100), headers });
    await call(`/api/shares/${s.id}/publish`, { method: "POST", headers });
    const a = await Person.join({ ...s, token });
    await runInDurableObject(objectOf(s.id), async (canvas, state) => {
      state.storage.sql.exec("UPDATE share SET expires = ?", Date.now() - 1);
      await canvas.alarm!();
    });
    a.edit(idOf(1));
    await a.hears(2);
    expect(a.heard[1]).toMatchObject({ kind: Kind.accepted, number: 1 });
  });

  it("lets a web page edit without telling its token back", async () => {
    const r = await room();
    const response = await knockFromPage(r, 0, `bearer.${r.token}`);
    expect(response.status).toBe(101);
    expect(response.headers.get("sec-websocket-protocol")).toBe("collector.1");
    const page = new Person(response.webSocket!);
    const phone = await Person.join(r);
    page.edit(idOf(1));
    await phone.until((p) => p.edits().includes(1));
    expect((await page.hears(2)).heard.at(-1)).toMatchObject({ kind: Kind.accepted, number: 1 });
  });

  it("lets a web page without a token only watch", async () => {
    const r = await room();
    const page = new Person((await knockFromPage(r)).webSocket!);
    page.edit(idOf(1));
    expect((await page.until((p) => p.closed !== null)).closed).toBe(Closed.notAllowed);
  });

  it("tells a web page why it can't join by closing", async () => {
    const r = await room();
    const refusals: [Response, number][] = [
      [await knockFromPage(r, 0, `bearer.${"0".repeat(64)}`), 4403],
      [await knockFromPage(r, 0, "bearer.short"), 4403],
      [await knockFromPage(r, 5, `bearer.${r.token}`), 4400],
      [await knockFromPage(await room(false)), 4404],
      [await knockFromPage({ ...r, id: "A".repeat(43) }), 4404],
    ];
    for (const [response, code] of refusals) {
      expect(response.status).toBe(101);
      expect((await new Person(response.webSocket!).until((p) => p.closed !== null)).closed).toBe(code);
    }
    expect((await call(`/api/shares/${r.id}/asset/${"ab".repeat(32)}`, {
      method: "POST", body: JSON.stringify({ bytes: 100 }), headers: { "sec-websocket-protocol": `collector.1, bearer.${r.token}` },
    })).status).toBe(403);
  });

  it("costs few rows per edit, however long the log is", async () => {
    const r = await room();
    const a = await Person.join(r);
    for (let n = 1; n <= 150; n++) a.edit(idOf(n));
    await a.hears(151);
    const cost = await runInDurableObject(objectOf(r.id), (_, state) => {
      const write = state.storage.sql.exec("INSERT INTO edit VALUES (151, x'99', x'00', 1)");
      write.toArray();
      const read = state.storage.sql.exec("SELECT number, total FROM edit ORDER BY number DESC LIMIT 1");
      read.toArray();
      return { written: write.rowsWritten, read: read.rowsRead };
    });
    expect(cost).toEqual({ written: 2, read: 1 });
  });
});
