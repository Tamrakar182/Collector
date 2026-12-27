import { bytes, json, readUpTo, refuse } from "./http";

export const CHUNK = 1024 * 1024;
export const SEAL = 12 + 16;
const Asset = /^[0-9a-f]{64}$/;
const SnapshotNumber = /^[1-9]\d{0,11}$/;
const KEPT_SNAPSHOTS = 2;

export type Budget = { largest: number; all: number; spend: (bytes: number) => Promise<boolean> };
type Stored = { name: string; bytes: number; chunks: number; attempt: number; ready: number };

export const chunksOf = (size: number) => Math.ceil(size / (CHUNK + SEAL));

export function isSealedSize(size: unknown): size is number {
  return typeof size === "number" && Number.isSafeInteger(size) && size > SEAL && size - (chunksOf(size) - 1) * (CHUNK + SEAL) > SEAL;
}

export const chunkSize = (size: number, position: number) =>
  position < chunksOf(size) - 1 ? CHUNK + SEAL : size - (chunksOf(size) - 1) * (CHUNK + SEAL);

export function positionOf(text: string | undefined): number | null {
  return text !== undefined && /^\d{1,5}$/.test(text) ? Number(text) : null;
}

export class RoomObjects {
  constructor(
    private readonly sql: SqlStorage,
    private readonly budget: Budget,
    private readonly lastEdit: () => number,
    private readonly trim: (number: number) => void,
  ) {}

  static create(sql: SqlStorage): void {
    sql.exec("CREATE TABLE object (name TEXT PRIMARY KEY, bytes INTEGER NOT NULL, chunks INTEGER NOT NULL, attempt INTEGER NOT NULL, ready INTEGER NOT NULL)");
  }

  read(kind: string, id: string | undefined, position: string | undefined): Response {
    if (kind === "snapshot" && id === undefined) {
      const newest = this.snapshots()[0];
      return newest ? json({ number: newest.number, bytes: newest.bytes, chunks: newest.chunks }) : refuse("not_found");
    }
    const stored = this.find(`${kind}/${id}`);
    if (!stored?.ready) return refuse("not_found");
    if (position === undefined) return json({ bytes: stored.bytes, chunks: stored.chunks });
    const at = positionOf(position);
    const row = at === null ? undefined : this.sql.exec<{ data: ArrayBuffer }>("SELECT data FROM chunk WHERE object = ? AND position = ?", stored.name, at).toArray()[0];
    return row ? bytes(row.data) : refuse("not_found");
  }

  async write(request: Request, kind: string, id: string | undefined, position: string | undefined): Promise<Response> {
    if (id === undefined || !(kind === "asset" ? Asset : SnapshotNumber).test(id)) return refuse("bad_request");
    if (request.method === "POST" && position === undefined) return this.begin(request, kind, id);
    if (request.method === "PUT") return this.store(request, kind, id, position);
    return refuse("bad_request");
  }

  private async begin(request: Request, kind: string, id: string): Promise<Response> {
    let size: unknown;
    try {
      size = (JSON.parse(new TextDecoder().decode((await readUpTo(request, 1024)) ?? new Uint8Array())) as { bytes?: unknown } | null)?.bytes;
    } catch {
      return refuse("bad_request");
    }
    if (!isSealedSize(size)) return refuse("bad_request");
    if (size > this.budget.largest) return refuse("too_large");
    const name = `${kind}/${id}`;
    if (this.find(name)?.ready) return json({ ready: true });
    if (kind === "snapshot" && (Number(id) > this.lastEdit() || Number(id) <= (this.snapshots()[0]?.number ?? 0))) return refuse("bad_request");

    const growth = size - (this.find(name)?.bytes ?? 0);
    if (this.used() + growth > this.budget.all) return refuse("full");
    const chunks = chunksOf(size);
    const attempt = (this.find(name)?.attempt ?? 0) + 1;
    this.sql.exec("DELETE FROM chunk WHERE object = ?", name);
    this.sql.exec("INSERT OR REPLACE INTO object VALUES (?, ?, ?, ?, 0)", name, size, chunks, attempt);
    if (!(await this.budget.spend(this.used()))) {
      this.sql.exec("DELETE FROM object WHERE name = ? AND attempt = ?", name, attempt);
      return refuse("full");
    }
    return json({ ready: false, attempt, chunks }, 201);
  }

  private async store(request: Request, kind: string, id: string, position: string | undefined): Promise<Response> {
    const name = `${kind}/${id}`;
    const at = positionOf(position);
    const attempt = Number(new URL(request.url).searchParams.get("attempt"));
    const planned = this.find(name);
    if (!planned || at === null || at >= planned.chunks) return refuse("bad_request");
    const expected = chunkSize(planned.bytes, at);
    const data = await readUpTo(request, expected);
    if (data?.byteLength !== expected) return refuse("wrong_size");
    const stored = this.find(name);
    if (stored?.ready) return json({ ready: true });
    if (stored?.attempt !== attempt) return refuse("replaced");
    this.sql.exec("INSERT OR REPLACE INTO chunk VALUES (?, ?, ?)", name, at, data.buffer);
    const { count } = this.sql.exec<{ count: number }>("SELECT COUNT(*) AS count FROM chunk WHERE object = ?", name).one();
    if (count < stored.chunks) return json({ ready: false });
    this.sql.exec("UPDATE object SET ready = 1 WHERE name = ?", name);
    if (kind === "snapshot") {
      this.tidySnapshots(Number(id));
      await this.budget.spend(this.used());
    }
    return json({ ready: true });
  }

  private tidySnapshots(newest: number): void {
    const kept = this.snapshots().slice(0, KEPT_SNAPSHOTS);
    for (const { name, number, ready } of this.snapshots(false)) {
      if (kept.some((k) => k.number === number) || (!ready && number > newest)) continue;
      this.sql.exec("DELETE FROM chunk WHERE object = ?", name);
      this.sql.exec("DELETE FROM object WHERE name = ?", name);
    }
    const oldest = kept[KEPT_SNAPSHOTS - 1];
    if (oldest) this.trim(oldest.number);
  }

  private snapshots(isReady = true): (Stored & { number: number })[] {
    return this.sql.exec<Stored>("SELECT * FROM object WHERE name >= 'snapshot/' AND name < 'snapshot0'").toArray()
      .filter((o) => !isReady || o.ready).map((o) => ({ ...o, number: Number(o.name.slice("snapshot/".length)) })).sort((a, b) => b.number - a.number);
  }

  private find(name: string): Stored | undefined {
    return this.sql.exec<Stored>("SELECT * FROM object WHERE name = ?", name).toArray()[0];
  }

  used(): number {
    return this.sql.exec<{ total: number }>("SELECT COALESCE(SUM(bytes), 0) AS total FROM object").one().total;
  }
}
