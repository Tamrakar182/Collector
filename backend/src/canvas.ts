import { DurableObject } from "cloudflare:workers";
import { bytes, type Env, json, mebibytes, readUpTo, refuse, sha256 } from "./http";
import { chunkSize, positionOf, RoomObjects } from "./objects";
import { Closed, logSpace, Room } from "./room";

const DAY = 24 * 60 * 60 * 1000;
export const UNUSED_DAYS = 90;
const FINISH_WITHIN = 60 * 60 * 1000;

export type Plan = { bytes: number; chunks: number; expires: number; renews?: boolean; editors?: string };

type Share = { kind: string; owner: ArrayBuffer; bytes: number; chunks: number; expires: number; published: number };

const DOCUMENT = "document";

export class SharedCanvas extends DurableObject<Env> {
  private readonly room = new Room(this.ctx, {
    bytes: mebibytes(this.env.MAX_ROOM_LOG_MIB), edits: Number(this.env.MAX_ROOM_EDITS), people: Number(this.env.MAX_ROOM_PEOPLE),
  });

  private readonly objects = new RoomObjects(
    this.ctx.storage.sql,
    { largest: mebibytes(this.env.MAX_SHARE_MIB), all: mebibytes(this.env.MAX_ROOM_OBJECTS_MIB), spend: (bytes) => this.spend(bytes) },
    () => this.room.last,
    (number) => this.room.trim(number),
  );

  private spend(objects: number): Promise<boolean> {
    const { id, bytes } = this.ctx.storage.sql.exec<{ id: string; bytes: number }>("SELECT id, bytes FROM share").one();
    return this.env.LEDGER.getByName("ledger").resize(id, bytes + logSpace(this.room.logBytes) + objects);
  }

  private hasTable(name: string): boolean {
    return this.ctx.storage.sql.exec("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", name).toArray().length > 0;
  }

  private async renew(): Promise<void> {
    const sql = this.ctx.storage.sql;
    const { id, expires } = sql.exec<{ id: string; expires: number }>("SELECT id, expires FROM share").one();
    const next = Date.now() + UNUSED_DAYS * DAY;
    if (next - expires < DAY || !this.hasTable("renewing")) return;
    try {
      await this.env.LEDGER.getByName("ledger").renew(id, next);
    } catch {
      return;
    }
    if (!this.share()) return;
    sql.exec("UPDATE share SET expires = ?", next);
    await this.ctx.storage.setAlarm(next);
  }

  private share(): Share | null {
    const sql = this.ctx.storage.sql;
    if (!this.hasTable("share")) return null;
    const share = sql.exec<Share>("SELECT kind, owner, bytes, chunks, expires, published FROM share").toArray()[0];
    return share && share.expires > Date.now() ? share : null;
  }

  async open(id: string, plan: Plan): Promise<string> {
    const token = crypto.getRandomValues(new Uint8Array(32)).toHex();
    const owner = await sha256(token);
    this.ctx.storage.transactionSync(() => {
      const sql = this.ctx.storage.sql;
      sql.exec(`
        CREATE TABLE share (one INTEGER PRIMARY KEY CHECK (one = 1), id TEXT NOT NULL, kind TEXT NOT NULL, owner BLOB NOT NULL,
          bytes INTEGER NOT NULL, chunks INTEGER NOT NULL, expires INTEGER NOT NULL, published INTEGER NOT NULL);
        CREATE TABLE chunk (object TEXT NOT NULL, position INTEGER NOT NULL, data BLOB NOT NULL, PRIMARY KEY (object, position));
      `);
      sql.exec("INSERT INTO share VALUES (1, ?, ?, ?, ?, ?, ?, 0)", id, plan.editors ? "room" : "copy", owner.buffer, plan.bytes, plan.chunks, plan.expires);
      if (plan.renews) sql.exec("CREATE TABLE renewing (one INTEGER PRIMARY KEY)");
      if (plan.editors) {
        this.room.create(plan.editors);
        RoomObjects.create(sql);
      }
    });
    await this.ctx.storage.setAlarm(Math.min(plan.expires, Date.now() + FINISH_WITHIN));
    return token;
  }

  override async fetch(request: Request): Promise<Response> {
    const share = this.share();
    if (!share) return refuse("not_found");
    const [, , , , object, position, part] = new URL(request.url).pathname.split("/");
    if (request.method === "GET") {
      if (!share.published) return refuse("not_found");
      if (!object || object === "live") await this.renew();
      if (!object) return json({ expires: this.share()?.expires ?? share.expires, ...(this.hasTable("renewing") && { renews: true }), bytes: share.bytes, chunks: share.chunks, ...(share.kind === "room" && { live: true }) });
      if (object === "live") return share.kind === "room" ? this.room.join(request) : refuse("not_found");
      if (share.kind === "room" && (object === "asset" || object === "snapshot")) return this.objects.read(object, position, part);
      return this.read(object, position);
    }
    if (share.kind === "room" && share.published && (object === "asset" || object === "snapshot")) {
      return (await this.room.isEditor(request)) ? this.objects.write(request, object, position, part) : refuse("not_allowed");
    }
    if (!(await this.isOwner(request, share))) return refuse("not_allowed");
    if (request.method === "DELETE" && !object) {
      await this.remove();
      return json({ removed: true });
    }
    if (share.published) return refuse("already_published");
    if (request.method === "POST" && object === "publish") return this.publish(share);
    if (request.method === "PUT") return this.write(request, share, object, position);
    return refuse("bad_request");
  }

  override async webSocketMessage(socket: WebSocket, message: ArrayBuffer | string): Promise<void> {
    if (!this.share()) return socket.close(Closed.gone);
    const size = typeof message === "string" ? 0 : message.byteLength;
    if (logSpace(this.room.logBytes + size) === logSpace(this.room.logBytes)) return this.room.hear(socket, message);
    await this.ctx.blockConcurrencyWhile(async () => {
      let hasSpace = false;
      try {
        hasSpace = await this.spend(this.objects.used() + logSpace(this.room.logBytes + size) - logSpace(this.room.logBytes));
      } catch {
        hasSpace = false;
      }
      this.room.hear(socket, message, hasSpace);
    });
  }

  override webSocketClose(socket: WebSocket): void {
    if (this.share()) this.room.leave(socket);
    socket.close();
  }

  private async isOwner(request: Request, share: Share): Promise<boolean> {
    const token = request.headers.get("authorization")?.match(/^Bearer ([0-9a-f]{64})$/)?.[1];
    return token !== undefined && crypto.subtle.timingSafeEqual(await sha256(token), share.owner);
  }

  private read(object: string, position: string | undefined): Response {
    const at = positionOf(position);
    if (object !== DOCUMENT || at === null) return refuse("not_found");
    const row = this.ctx.storage.sql.exec<{ data: ArrayBuffer }>("SELECT data FROM chunk WHERE object = ? AND position = ?", object, at).toArray()[0];
    return row ? bytes(row.data) : refuse("not_found");
  }

  private async write(request: Request, share: Share, object: string | undefined, position: string | undefined): Promise<Response> {
    const at = positionOf(position);
    if (object !== DOCUMENT || at === null || at >= share.chunks) return refuse("bad_request");
    const expected = chunkSize(share.bytes, at);
    const data = await readUpTo(request, expected);
    if (data?.byteLength !== expected) return refuse("wrong_size");
    if (!this.share()) return refuse("not_found");
    this.ctx.storage.sql.exec("INSERT OR REPLACE INTO chunk VALUES (?, ?, ?)", object, at, data.buffer);
    return json({ stored: at });
  }

  private async publish(share: Share): Promise<Response> {
    const sql = this.ctx.storage.sql;
    const stored = sql.exec<{ count: number }>("SELECT COUNT(*) AS count FROM chunk WHERE object = ?", DOCUMENT).one().count;
    if (stored !== share.chunks) return refuse("incomplete");
    sql.exec("UPDATE share SET published = 1");
    await this.ctx.storage.setAlarm(share.expires);
    return json({ expires: share.expires });
  }

  override async alarm(): Promise<void> {
    if (this.share()?.published && this.hasTable("renewing")) return this.ctx.storage.setAlarm(this.share()!.expires);
    if (this.hasTable("renewing") && this.ctx.getWebSockets().length > 0) {
      this.ctx.storage.sql.exec("UPDATE share SET expires = ?", Date.now() + DAY);
      await this.renew();
      return this.ctx.storage.setAlarm(this.share()!.expires);
    }
    await this.remove();
  }

  private async remove(): Promise<void> {
    const id = this.ctx.storage.sql.exec<{ id: string }>("SELECT id FROM share").toArray()[0]?.id;
    if (id) await this.env.LEDGER.getByName("ledger").release(id);
    this.room.end();
    await this.ctx.storage.deleteAlarm();
    await this.ctx.storage.deleteAll();
  }
}
