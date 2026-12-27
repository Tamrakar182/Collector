const Limits = { entries: 20_000, entry: 64 * 1024 * 1024, total: 256 * 1024 * 1024 };

type Entry = { deflated: boolean; packed: number; size: number; at: number };

export class Archive {
  private readonly entries = new Map<string, Entry>();
  private unpacked = 0;

  constructor(private readonly bytes: Uint8Array<ArrayBuffer>) {
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    let end = bytes.length - 22;
    while (end >= 0 && view.getUint32(end, true) !== 0x06054b50) end--;
    if (end < 0) throw new Error("not an archive");
    const count = view.getUint16(end + 10, true);
    let at = view.getUint32(end + 16, true);
    if (count > Limits.entries) throw new Error("too many entries");
    for (let i = 0; i < count; i++) {
      if (view.getUint32(at, true) !== 0x02014b50) throw new Error("damaged archive");
      const method = view.getUint16(at + 10, true);
      const nameLength = view.getUint16(at + 28, true);
      const name = new TextDecoder().decode(bytes.subarray(at + 46, at + 46 + nameLength));
      const local = view.getUint32(at + 42, true);
      if (view.getUint32(local, true) !== 0x04034b50 || (method !== 0 && method !== 8)) throw new Error("damaged archive");
      const data = local + 30 + view.getUint16(local + 26, true) + view.getUint16(local + 28, true);
      this.entries.set(name, { deflated: method === 8, packed: view.getUint32(at + 20, true), size: view.getUint32(at + 24, true), at: data });
      at += 46 + nameLength + view.getUint16(at + 30, true) + view.getUint16(at + 32, true);
    }
  }

  async read(name: string): Promise<Uint8Array<ArrayBuffer> | null> {
    const entry = this.entries.get(name);
    if (!entry) return null;
    this.unpacked += entry.size;
    if (entry.size > Limits.entry || this.unpacked > Limits.total) throw new Error("too large");
    const packed = this.bytes.subarray(entry.at, entry.at + entry.packed);
    if (!entry.deflated) return packed;
    const out = new Uint8Array(entry.size);
    let at = 0;
    for await (const part of new Blob([packed]).stream().pipeThrough(new DecompressionStream("deflate-raw")) as unknown as AsyncIterable<Uint8Array>) {
      if (at + part.length > out.length) throw new Error("damaged archive");
      out.set(part, at);
      at += part.length;
    }
    return out;
  }

  async json(name: string): Promise<unknown> {
    const bytes = await this.read(name);
    return bytes && JSON.parse(new TextDecoder().decode(bytes));
  }
}
