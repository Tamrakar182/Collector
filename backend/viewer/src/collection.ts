import { Archive } from "./archive";

export type Transform = { x: number; y: number; width: number; height: number; rotation: number; scale: number };
export type Content = Record<string, unknown>;
export type Piece = { id: string; type: string; transform: Transform; z: number; opacity: number; content: Content };
export type Picture = { file: string; insets: number[] };
export type Scrap = { width: number; height: number; layers: { path: string; color: number; stroke: number; evenOdd: boolean }[] };
export type Collection = {
  title: string;
  paper: number | null;
  pattern: string;
  pieces: Piece[];
  pictures: Record<string, Picture>;
  outlines: Record<string, number[]>;
  scraps: Record<string, Scrap>;
};

const MOST_PIECES = 10_000;

const number = (value: unknown, fallback: number) => (typeof value === "number" && Number.isFinite(value) ? value : fallback);
const record = (value: unknown): Record<string, unknown> => (value && typeof value === "object" && !Array.isArray(value) ? (value as Record<string, unknown>) : {});
const numbers = (value: unknown): number[] => (Array.isArray(value) ? value.map((v) => number(v, 0)) : []);

function pieceOf(value: unknown): Piece | null {
  const e = record(value);
  const t = record(e.transform);
  const transform = {
    x: number(t.x, 0), y: number(t.y, 0), width: number(t.width, 0), height: number(t.height, 0), rotation: number(t.rotation, 0), scale: number(t.scale, 1),
  };
  if (e.visible === false || transform.width <= 0 || transform.height <= 0 || transform.scale <= 0) return null;
  return { id: String(e.id), type: String(e.type), transform, z: number(e.z, 0), opacity: Math.min(1, Math.max(0, number(e.opacity, 1))), content: record(e.content) };
}

function scrapOf(value: unknown): Scrap {
  const scrap = record(value);
  const layers = (Array.isArray(scrap.layers) ? scrap.layers : []).map(record);
  return {
    width: number(scrap.width, 1), height: number(scrap.height, 1),
    layers: layers.map((layer) => ({ path: String(layer.path), color: number(layer.color, 0), stroke: number(layer.stroke, 0), evenOdd: layer.evenOdd === true })),
  };
}

export async function readCollection(archive: Archive): Promise<Collection> {
  const manifest = record(await archive.json("manifest.json"));
  if (manifest.format !== "collector") throw new Error("not a collection");
  if (number(manifest.version, 0) > 1) throw new Error("newer");
  const document = record(await archive.json("document.json"));
  const view = record(await archive.json("view/index.json"));
  const look = record(document.appearance);
  const list = Array.isArray(document.elements) ? document.elements : [];
  if (list.length > MOST_PIECES) throw new Error("too large");
  const pictures = Object.entries(record(view.pictures)).map(([id, value]) => {
    const picture = record(value);
    return [id, { file: String(picture.file), insets: numbers(picture.insets) }] as const;
  });
  return {
    title: typeof document.title === "string" ? document.title : "Untitled",
    paper: typeof look.background === "number" ? look.background : null,
    pattern: typeof look.pattern === "string" ? look.pattern : "DOTS",
    pieces: list.map(pieceOf).filter((p) => p !== null).sort((a, b) => a.z - b.z || (a.id < b.id ? -1 : 1)),
    pictures: Object.fromEntries(pictures),
    outlines: Object.fromEntries(Object.entries(record(view.outlines)).map(([kind, value]) => [kind, numbers(value)])),
    scraps: Object.fromEntries(Object.entries(record(view.scraps)).map(([key, value]) => [key, scrapOf(value)])),
  };
}
