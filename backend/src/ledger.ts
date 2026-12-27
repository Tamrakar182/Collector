import { DurableObject } from "cloudflare:workers";
import { type Env, hex, mebibytes, sha256 } from "./http";

export type Reservation = "ok" | "too_many" | "full";

const DAY = 24 * 60 * 60 * 1000;

export class Ledger extends DurableObject<Env> {
  constructor(state: DurableObjectState, env: Env) {
    super(state, env);
    this.ctx.storage.sql.exec(`
      CREATE TABLE IF NOT EXISTS reservation (id TEXT PRIMARY KEY, bytes INTEGER NOT NULL, expires INTEGER NOT NULL);
      CREATE TABLE IF NOT EXISTS today (day INTEGER PRIMARY KEY, salt TEXT NOT NULL, shares INTEGER NOT NULL);
      CREATE TABLE IF NOT EXISTS visitor (hash TEXT PRIMARY KEY, shares INTEGER NOT NULL);
      CREATE TABLE IF NOT EXISTS upload (hash TEXT PRIMARY KEY, bytes INTEGER NOT NULL);
    `);
  }

  private salt(now: number): string {
    const sql = this.ctx.storage.sql;
    const day = Math.floor(now / DAY);
    const known = sql.exec<{ salt: string }>("SELECT salt FROM today WHERE day = ?", day).toArray()[0];
    if (known) return known.salt;
    const salt = crypto.randomUUID();
    sql.exec("DELETE FROM today");
    sql.exec("DELETE FROM visitor");
    sql.exec("DELETE FROM upload");
    sql.exec("INSERT INTO today VALUES (?, ?, 0)", day, salt);
    return salt;
  }

  async reserve(id: string, bytes: number, expires: number, address: string): Promise<Reservation> {
    const now = Date.now();
    const visitor = hex(await sha256(this.salt(now) + address));
    return this.ctx.storage.transactionSync(() => {
      const sql = this.ctx.storage.sql;
      this.salt(now);
      sql.exec("DELETE FROM reservation WHERE expires < ?", now - DAY);
      const mine = sql.exec<{ shares: number }>("SELECT shares FROM visitor WHERE hash = ?", visitor).toArray()[0]?.shares ?? 0;
      const all = sql.exec<{ shares: number }>("SELECT shares FROM today").one().shares;
      if (mine >= Number(this.env.MAX_SHARES_PER_VISITOR_PER_DAY) || all >= Number(this.env.MAX_SHARES_PER_DAY)) return "too_many";
      const uploaded = sql.exec<{ bytes: number }>("SELECT bytes FROM upload WHERE hash = ?", visitor).toArray()[0]?.bytes ?? 0;
      if (uploaded + bytes > mebibytes(this.env.MAX_VISITOR_MIB_PER_DAY)) return "too_many";
      const used = sql.exec<{ total: number }>("SELECT COALESCE(SUM(bytes), 0) AS total FROM reservation").one().total;
      if (used + bytes > mebibytes(this.env.MAX_TOTAL_MIB)) return "full";
      sql.exec("INSERT INTO reservation VALUES (?, ?, ?)", id, bytes, expires);
      sql.exec("INSERT INTO visitor VALUES (?, 1) ON CONFLICT (hash) DO UPDATE SET shares = shares + 1", visitor);
      sql.exec("INSERT INTO upload VALUES (?, ?) ON CONFLICT (hash) DO UPDATE SET bytes = bytes + excluded.bytes", visitor, bytes);
      sql.exec("UPDATE today SET shares = shares + 1");
      return "ok";
    });
  }

  resize(id: string, bytes: number): boolean {
    const sql = this.ctx.storage.sql;
    const others = sql.exec<{ total: number }>("SELECT COALESCE(SUM(bytes), 0) AS total FROM reservation WHERE id <> ?", id).one().total;
    const mine = sql.exec<{ bytes: number }>("SELECT bytes FROM reservation WHERE id = ?", id).toArray()[0];
    if (!mine || (bytes > mine.bytes && others + bytes > mebibytes(this.env.MAX_TOTAL_MIB))) return false;
    sql.exec("UPDATE reservation SET bytes = ? WHERE id = ?", bytes, id);
    return true;
  }

  renew(id: string, expires: number): void {
    this.ctx.storage.sql.exec("UPDATE reservation SET expires = ? WHERE id = ?", expires, id);
  }

  release(id: string): void {
    this.ctx.storage.sql.exec("DELETE FROM reservation WHERE id = ?", id);
  }
}
