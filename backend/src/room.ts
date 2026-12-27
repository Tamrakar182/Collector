import { answerSocket, editToken, refuse, sha256 } from "./http";

export const Kind = { edit: 1, accepted: 2, refused: 3, caughtUp: 4, more: 5, here: 6, left: 7 } as const;
export const Refusal = { tooLarge: 1, full: 2 } as const;
export const Closed = { gone: 4404, notAllowed: 4403, tooFast: 4429, confused: 4400, trimmed: 4410 } as const;

export const EDIT_ID = 16;
export const LARGEST_EDIT = 1024 * 1024;
const SMALLEST_EDIT = 29;
const LARGEST_HERE = 4096;
const PAGE = 1024 * 1024;
const BURST = 200;
const PER_SECOND = 20;

const SPACE_STEP = 1024 * 1024;
export const logSpace = (bytes: number) => (Math.floor(bytes / SPACE_STEP) + 1) * SPACE_STEP;
export const firstLogSpace = logSpace(0);

type Limits = { bytes: number; edits: number; people: number };
type Seat = { who: number; edits: boolean; caughtUp: boolean; at: number; refused?: number };
type Entry = { number: number; id: ArrayBuffer; data: ArrayBuffer };

function frame(kind: number, number: number, ...parts: (ArrayBuffer | Uint8Array)[]): Uint8Array<ArrayBuffer> {
  const all = new Uint8Array(9 + parts.reduce((size, part) => size + part.byteLength, 0));
  all[0] = kind;
  new DataView(all.buffer).setBigUint64(1, BigInt(number));
  let at = 9;
  for (const part of parts) {
    all.set(new Uint8Array(part), at);
    at += part.byteLength;
  }
  return all;
}

export class Room {
  private readonly allowance = new WeakMap<WebSocket, { left: number; at: number }>();

  constructor(private readonly ctx: DurableObjectState, private readonly limits: Limits) {}

  create(editors: string): void {
    const sql = this.ctx.storage.sql;
    sql.exec(`
      CREATE TABLE room (one INTEGER PRIMARY KEY CHECK (one = 1), editors BLOB NOT NULL, trimmed INTEGER NOT NULL, trimmed_bytes INTEGER NOT NULL);
      CREATE TABLE edit (number INTEGER PRIMARY KEY, id BLOB NOT NULL UNIQUE, data BLOB NOT NULL, total INTEGER NOT NULL);
    `);
    sql.exec("INSERT INTO room VALUES (1, ?, 0, 0)", Uint8Array.fromHex(editors).buffer);
  }

  async join(request: Request): Promise<Response> {
    const after = new URL(request.url).searchParams.get("after") ?? "";
    if (request.headers.get("upgrade")?.toLowerCase() !== "websocket" || !/^\d{1,12}$/.test(after)) return refuse("bad_request");
    const edits = await this.isEditor(request);
    if (!edits && editToken(request) !== undefined) return refuse("not_allowed");
    const { last, trimmed } = this.used();
    if (Number(after) > last) return refuse("bad_request");
    if (Number(after) < trimmed) return refuse("trimmed");
    if (this.ctx.getWebSockets().length >= this.limits.people) return refuse("too_many");
    const { 0: theirs, 1: ours } = new WebSocketPair();
    const who = 1 + Math.max(0, ...this.ctx.getWebSockets().map((s) => (s.deserializeAttachment() as Seat).who));
    this.ctx.acceptWebSocket(ours);
    this.catchUp(ours, { who, edits, caughtUp: false, at: Number(after) });
    return answerSocket(request, theirs);
  }

  async isEditor(request: Request): Promise<boolean> {
    const token = editToken(request);
    if (!token) return false;
    const hash = await sha256(token);
    return crypto.subtle.timingSafeEqual(hash, this.ctx.storage.sql.exec<{ editors: ArrayBuffer }>("SELECT editors FROM room").one().editors);
  }

  get last(): number {
    return this.used().last;
  }

  get logBytes(): number {
    const { bytes, trimmedBytes } = this.used();
    return bytes - trimmedBytes;
  }

  trim(number: number): void {
    const sql = this.ctx.storage.sql;
    const { trimmed } = this.used();
    const until = sql.exec<{ total: number }>("SELECT total FROM edit WHERE number = ?", number).toArray()[0];
    if (!until || number <= trimmed) return;
    sql.exec("UPDATE edit SET data = x'' WHERE number > ? AND number <= ?", trimmed, number);
    sql.exec("UPDATE room SET trimmed = ?, trimmed_bytes = ?", number, until.total);
  }

  hear(socket: WebSocket, message: ArrayBuffer | string, hasSpace = true): void {
    if (!this.isPaced(socket)) return socket.close(Closed.tooFast);
    if (typeof message === "string" || message.byteLength === 0) return socket.close(Closed.confused);
    const seat = socket.deserializeAttachment() as Seat;
    const data = new Uint8Array(message);
    if (data[0] === Kind.more && data.length === 1 && !seat.caughtUp) return this.catchUp(socket, seat);
    if (data[0] === Kind.here && data.length > SMALLEST_EDIT && data.length <= LARGEST_HERE && seat.edits) {
      return this.tellEditors(socket, frame(Kind.here, seat.who, data.slice(1)));
    }
    if (data[0] !== Kind.edit || data.length < 1 + EDIT_ID + SMALLEST_EDIT) return socket.close(Closed.confused);
    if (!seat.edits) return socket.close(Closed.notAllowed);
    this.add(socket, seat, data.slice(1, 1 + EDIT_ID), data.slice(1 + EDIT_ID), hasSpace);
  }

  leave(socket: WebSocket): void {
    const seat = socket.deserializeAttachment() as Seat | null;
    if (seat?.edits) this.tellEditors(socket, frame(Kind.left, seat.who));
  }

  private tellEditors(from: WebSocket, news: Uint8Array<ArrayBuffer>): void {
    for (const socket of this.ctx.getWebSockets()) {
      const seat = socket.deserializeAttachment() as Seat | null;
      if (socket !== from && seat?.edits && seat.caughtUp) this.tell(socket, news);
    }
  }

  end(): void {
    for (const socket of this.ctx.getWebSockets()) socket.close(Closed.gone);
  }

  private add(from: WebSocket, seat: Seat, id: Uint8Array<ArrayBuffer>, data: Uint8Array<ArrayBuffer>, hasSpace: boolean): void {
    const sql = this.ctx.storage.sql;
    const known = sql.exec<{ number: number }>("SELECT number FROM edit WHERE id = ?", id.buffer).toArray()[0];
    if (known) return this.tell(from, frame(Kind.accepted, known.number, id));
    const used = this.used();
    const isFull = !hasSpace || used.last - used.trimmed >= this.limits.edits || used.bytes - used.trimmedBytes + data.length > this.limits.bytes;
    const refusal = seat.refused ?? (data.length > LARGEST_EDIT ? Refusal.tooLarge : isFull ? Refusal.full : null);
    if (refusal !== null) {
      from.serializeAttachment({ ...seat, refused: refusal } satisfies Seat);
      return this.tell(from, frame(Kind.refused, refusal, id));
    }
    const number = used.last + 1;
    sql.exec("INSERT INTO edit VALUES (?, ?, ?, ?)", number, id.buffer, data.buffer, used.bytes + data.length);
    const news = frame(Kind.edit, number, id, data);
    for (const socket of this.ctx.getWebSockets()) {
      if (!(socket.deserializeAttachment() as Seat | null)?.caughtUp) continue;
      this.tell(socket, socket === from ? frame(Kind.accepted, number, id) : news);
    }
  }

  private catchUp(socket: WebSocket, seat: Seat): void {
    if (seat.at < this.used().trimmed) return socket.close(Closed.trimmed);
    let sent = 0;
    let at = seat.at;
    for (const entry of this.ctx.storage.sql.exec<Entry>("SELECT number, id, data FROM edit WHERE number > ? ORDER BY number", at)) {
      this.tell(socket, frame(Kind.edit, entry.number, entry.id, entry.data));
      at = entry.number;
      sent += entry.data.byteLength;
      if (sent >= PAGE) break;
    }
    const { last } = this.used();
    socket.serializeAttachment({ ...seat, caughtUp: at === last, at } satisfies Seat);
    this.tell(socket, frame(Kind.caughtUp, last));
  }

  private used(): { last: number; bytes: number; trimmed: number; trimmedBytes: number } {
    const sql = this.ctx.storage.sql;
    const room = sql.exec<{ trimmed: number; trimmedBytes: number }>("SELECT trimmed, trimmed_bytes AS trimmedBytes FROM room").one();
    const newest = sql
      .exec<{ last: number; bytes: number }>("SELECT number AS last, total AS bytes FROM edit ORDER BY number DESC LIMIT 1").toArray()[0];
    return { ...(newest ?? { last: 0, bytes: 0 }), ...room };
  }

  private isPaced(socket: WebSocket): boolean {
    const now = Date.now();
    const known = this.allowance.get(socket) ?? { left: BURST, at: now };
    const left = Math.min(BURST, known.left + ((now - known.at) / 1000) * PER_SECOND) - 1;
    this.allowance.set(socket, { left, at: now });
    return left >= 0;
  }

  private tell(socket: WebSocket, data: Uint8Array<ArrayBuffer>): void {
    try {
      socket.send(data);
    } catch {
      return;
    }
  }
}
