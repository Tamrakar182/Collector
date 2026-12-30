import type { Archive } from "./archive";
import type { Collection, Content, Piece, Scrap } from "./collection";

const SVG = "http://www.w3.org/2000/svg";
const DARK = "#1b1b1f";
const NOTE = { margin: 18, corner: 0.14 };

const Voices: Record<string, { round: number; width: number; from: number; to: number }> = {
  PLAIN: { round: 0, width: 100, from: 400, to: 700 },
  ROUNDED: { round: 100, width: 100, from: 300, to: 1000 },
  WIDE: { round: 100, width: 125, from: 300, to: 1000 },
  NARROW: { round: 50, width: 82, from: 500, to: 800 },
};

const Aligned: Record<string, string> = { START: "left", CENTER: "center", END: "right" };

const text = (content: Content, name: string, fallback = "") => (typeof content[name] === "string" ? (content[name] as string) : fallback);
const amount = (content: Content, name: string, fallback: number) => (Number.isFinite(content[name]) ? (content[name] as number) : fallback);
const flag = (content: Content, name: string, fallback: boolean) => (typeof content[name] === "boolean" ? (content[name] as boolean) : fallback);
const color = (content: Content, name: string) => (Number.isFinite(content[name]) ? (content[name] as number) : null);

const channels = (argb: number) => [Math.floor(argb / 65536) % 256, Math.floor(argb / 256) % 256, argb % 256] as const;
export const css = (argb: number, alpha = Math.floor(argb / 16777216) / 255) => `rgb(${channels(argb).join(" ")} / ${alpha})`;
export function isDark(argb: number) {
  const [r, g, b] = channels(argb);
  return (r * 0.3 + g * 0.59 + b * 0.11) / 255 < 0.5;
}
const inkOn = (argb: number) => (isDark(argb) ? "#fff" : DARK);

const tint = (content: Content) => {
  const chosen = color(content, "color");
  return chosen === null ? "var(--ink)" : css(chosen);
};

function shape<K extends keyof SVGElementTagNameMap>(name: K, attributes: Record<string, string | number>): SVGElementTagNameMap[K] {
  const node = document.createElementNS(SVG, name);
  for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, String(value));
  return node;
}

function surface(w: number, h: number, ...children: SVGElement[]) {
  const svg = shape("svg", { viewBox: `${-w / 2} ${-h / 2} ${w} ${h}`, width: w, height: h, "aria-hidden": "true" });
  svg.append(...children);
  return svg;
}

function write(node: HTMLElement, content: Content, size: number, weight: number) {
  const voice = Voices[text(content, "voice", "ROUNDED")] ?? Voices.ROUNDED!;
  const heavy = Math.min(voice.to, Math.max(voice.from, weight));
  node.classList.add("words");
  node.style.fontSize = `${size}px`;
  node.style.fontWeight = String(heavy);
  node.style.fontVariationSettings = `"wght" ${heavy}, "wdth" ${voice.width}, "ROND" ${voice.round}`;
}

function curve(points: number[], w: number, h: number) {
  const at = (i: number) => `${(points[i] ?? 0) * w} ${(points[i + 1] ?? 0) * h}`;
  let path = `M${at(0)}`;
  for (let i = 2; i + 5 < points.length; i += 6) path += `C${at(i)} ${at(i + 2)} ${at(i + 4)}`;
  return `${path}Z`;
}

function outline(kind: string, w: number, h: number, outlines: Collection["outlines"]) {
  const known = outlines[kind];
  if (known) return shape("path", { d: curve(known, w, h) });
  if (kind === "ELLIPSE") return shape("ellipse", { rx: w / 2, ry: h / 2 });
  if (kind === "TRIANGLE") return shape("path", { d: `M0 ${-h / 2}L${w / 2} ${h / 2}L${-w / 2} ${h / 2}Z` });
  return shape("rect", { x: -w / 2, y: -h / 2, width: w, height: h, rx: kind === "RECTANGLE" ? 0 : Math.min(w, h) * 0.2 });
}

function drawShape(content: Content, w: number, h: number, outlines: Collection["outlines"]) {
  const filled = flag(content, "filled", true);
  const stroke = amount(content, "strokeWidth", 6);
  const inset = filled ? 0 : stroke;
  const node = outline(text(content, "kind"), Math.max(1, w - inset), Math.max(1, h - inset), outlines);
  node.style.fill = filled ? tint(content) : "none";
  if (!filled) {
    node.style.stroke = tint(content);
    node.setAttribute("stroke-width", String(stroke));
    node.setAttribute("stroke-linejoin", "round");
  }
  return surface(w, h, node);
}

function drawLine(content: Content, w: number, h: number) {
  const width = amount(content, "width", 5);
  const peak = -2 * amount(content, "bend", 0) * w;
  const reach = Math.min(width * 4, w * 0.5);
  const head = (x: number, angle: number) => {
    const barb = (turn: number) => `${x + reach * Math.cos(angle + turn)} ${reach * Math.sin(angle + turn)}`;
    return `M${barb(Math.PI - 0.55)}L${x} 0L${barb(Math.PI + 0.55)}`;
  };
  const shaft = shape("path", { d: `M${-w / 2} 0Q0 ${peak} ${w / 2} 0` });
  if (flag(content, "dashed", false)) shaft.setAttribute("stroke-dasharray", `${width * 2.5} ${width * 2.5}`);
  const heads = shape("path", {
    d: (flag(content, "endHead", true) ? head(w / 2, Math.atan2(-peak, w / 2)) : "") + (flag(content, "startHead", false) ? head(-w / 2, Math.atan2(-peak, -w / 2)) : ""),
  });
  const group = shape("g", { fill: "none", "stroke-width": width, "stroke-linecap": "round", "stroke-linejoin": "round" });
  group.style.stroke = tint(content);
  group.append(shaft, heads);
  return surface(w, h, group);
}

function drawScrap(scrap: Scrap | undefined, w: number, h: number) {
  if (!scrap) return null;
  const svg = shape("svg", { viewBox: `0 0 ${scrap.width} ${scrap.height}`, width: w, height: h, preserveAspectRatio: "none", "aria-hidden": "true" });
  for (const layer of scrap.layers) {
    const node = shape("path", { d: layer.path, "fill-rule": layer.evenOdd ? "evenodd" : "nonzero", "stroke-linecap": "round", "stroke-linejoin": "round" });
    node.style.fill = layer.stroke ? "none" : css(layer.color);
    if (layer.stroke) {
      node.style.stroke = css(layer.color);
      node.setAttribute("stroke-width", String(layer.stroke));
    }
    svg.append(node);
  }
  return svg;
}

const heart = (x: number, y: number, r: number) =>
  `M${x} ${y + r * 0.9}C${x - r * 1.5} ${y - r * 0.1} ${x - r * 0.8} ${y - r * 1.2} ${x} ${y - r * 0.4}C${x + r * 0.8} ${y - r * 1.2} ${x + r * 1.5} ${y - r * 0.1} ${x} ${y + r * 0.9}Z`;

const star = (x: number, y: number, r: number) =>
  `M${Array.from({ length: 10 }, (_, i) => {
    const angle = ((i * 36 - 90) * Math.PI) / 180;
    const reach = i % 2 ? r * 0.45 : r;
    return `${x + reach * Math.cos(angle)} ${y + reach * Math.sin(angle)}`;
  }).join("L")}Z`;

let tapes = 0;

function drawTape(content: Content, w: number, h: number) {
  const base = color(content, "color") ?? 0xffffd166;
  const teeth = 12;
  const depth = Math.min(h * 0.1, w * 0.1);
  let strip = `M${-w / 2} ${-h / 2}L${w / 2} ${-h / 2}`;
  for (let i = 1; i <= teeth; i++) strip += `L${w / 2 - (i % 2 ? depth : 0)} ${-h / 2 + (h * i) / teeth}`;
  strip += `L${-w / 2} ${h / 2}`;
  for (let i = 1; i <= teeth; i++) strip += `L${-w / 2 + (i % 2 ? depth : 0)} ${h / 2 - (h * i) / teeth}`;

  const pattern = text(content, "pattern", "STRIPES");
  const step = Math.max(h * (pattern === "STRIPES" ? 0.5 : 0.36), w / 300);
  const columns = Math.floor(w / step) + 2;
  let marks = "";
  for (let i = pattern === "STRIPES" ? -2 : 0; i <= columns; i++) {
    const x = -w / 2 + i * step;
    if (pattern === "STRIPES") marks += `M${x} ${h / 2}h${step / 2}l${h / 2} ${-h}h${-step / 2}Z`;
    if (pattern === "DOTS") for (const row of [0, 1]) marks += `M${x + row * 0.5 * step - h * 0.1} ${h * (row - 0.5) * 0.44}a${h * 0.1} ${h * 0.1} 0 1 0 ${h * 0.2} 0a${h * 0.1} ${h * 0.1} 0 1 0 ${-h * 0.2} 0`;
    if (pattern === "GRID") marks += `M${x} ${-h / 2}h${h * 0.04}v${h}h${-h * 0.04}Z`;
    if (pattern === "ZIGZAG") for (const row of [0, 1]) marks += `M${x} ${h * (row * 0.46 - 0.16)}l${step / 2} ${-h * 0.18}l${step / 2} ${h * 0.18}v${h * 0.12}l${-step / 2} ${-h * 0.18}l${-step / 2} ${h * 0.18}Z`;
    if (pattern === "HEARTS") marks += heart(x + step / 2, h * (i % 2 ? 0.2 : -0.2), h * 0.15);
    if (pattern === "STARS") marks += star(x + step / 2, h * (i % 2 ? 0.2 : -0.2), h * 0.17);
    if (pattern === "CHECKS") for (const row of [0, 1, 2]) if ((i + row) % 2 === 0) marks += `M${x} ${-h / 2 + (row * h) / 3}h${step}v${h / 3}h${-step}Z`;
  }
  if (pattern === "GRID") for (const row of [1, 2]) marks += `M${-w / 2} ${-h / 2 + (row * h) / 3}h${w}v${h * 0.04}h${-w}Z`;
  const paper = shape("path", { d: `${strip}Z` });
  paper.style.fill = css(base, flag(content, "sheer", true) ? 0.78 : 1);
  const drawn = shape("path", { d: marks });
  drawn.style.fill = isDark(base) ? "#fff" : DARK;
  drawn.style.opacity = "0.22";
  const clip = shape("clipPath", { id: `tape-${++tapes}` });
  clip.append(shape("path", { d: `${strip}Z` }));
  drawn.setAttribute("clip-path", `url(#${clip.id})`);
  return surface(w, h, clip, paper, drawn);
}

function drawStroke(content: Content, w: number, h: number) {
  const points = Array.isArray(content.points) ? content.points.map((p) => (Number.isFinite(p) ? (p as number) : 0)) : [];
  const count = points.length >> 1;
  const x = (i: number) => points[i * 2]!;
  const y = (i: number) => points[i * 2 + 1]!;
  let path = count ? `M${x(0)} ${y(0)}` : "";
  if (count === 1) path += `L${x(0) + 0.01} ${y(0)}`;
  for (let i = 1; i < count - 1; i++) path += `Q${x(i)} ${y(i)} ${(x(i) + x(i + 1)) / 2} ${(y(i) + y(i + 1)) / 2}`;
  if (count > 1) path += `L${x(count - 1)} ${y(count - 1)}`;
  const pen = text(content, "pen", "PEN") === "PEN";
  const node = shape("path", { d: path, fill: "none", "stroke-width": amount(content, "width", 4), "stroke-linecap": pen ? "round" : "square", "stroke-linejoin": "round" });
  node.style.stroke = tint(content);
  if (!pen) node.style.opacity = "0.4";
  return surface(w, h, node);
}

function drawText(content: Content) {
  const node = document.createElement("div");
  const size = amount(content, "size", 28);
  const background = color(content, "background");
  write(node, content, size, amount(content, "weight", 700));
  node.textContent = text(content, "text");
  node.style.textAlign = Aligned[text(content, "placement", "CENTER")] ?? "center";
  const chosen = color(content, "color");
  node.style.color = chosen !== null ? css(chosen) : background !== null ? inkOn(background) : "var(--ink)";
  if (background !== null) {
    node.style.background = css(background);
    node.style.padding = `${size * 0.45}px`;
    node.style.borderRadius = `${size * 0.5}px`;
  }
  return node;
}

function drawNote(content: Content, w: number, h: number) {
  const paper = color(content, "color") ?? 0xffffe08a;
  const corner = Math.min(w, h) * NOTE.corner;
  const sheet = shape("path", { d: `M${-w / 2} ${-h / 2}H${w / 2}V${h / 2 - corner}L${w / 2 - corner} ${h / 2}H${-w / 2}Z` });
  sheet.style.fill = css(paper);
  const fold = shape("path", { d: `M${w / 2} ${h / 2 - corner}L${w / 2 - corner} ${h / 2}V${h / 2 - corner}Z` });
  fold.style.opacity = "0.16";
  const words = document.createElement("div");
  write(words, content, amount(content, "size", 20), 600);
  words.textContent = text(content, "text");
  words.style.textAlign = Aligned[text(content, "placement", "START")] ?? "left";
  words.style.color = inkOn(paper);
  words.style.padding = `${NOTE.margin}px`;
  const node = document.createElement("div");
  node.append(surface(w, h, sheet, fold), words);
  return node;
}

function webAddress(value: string): URL | null {
  try {
    const url = new URL(value);
    return url.protocol === "https:" || url.protocol === "http:" ? url : null;
  } catch {
    return null;
  }
}

function drawLink(content: Content, h: number) {
  const url = webAddress(text(content, "url"));
  const paper = color(content, "color") ?? 0xffbfe3f2;
  const node = document.createElement("a");
  node.className = "link";
  node.style.background = css(paper);
  node.style.color = inkOn(paper);
  node.style.borderRadius = `${h * 0.275}px`;
  if (url) {
    node.href = url.href;
    node.target = "_blank";
    node.rel = "noopener noreferrer nofollow";
  }
  const host = url?.hostname.replace(/^www\./, "") ?? "";
  const title = text(content, "title").trim();
  const top = document.createElement("strong");
  top.textContent = title || host;
  const bottom = document.createElement("span");
  bottom.textContent = title ? host : url ? url.host + url.pathname + url.search : "";
  node.append(top, bottom);
  return node;
}

export class Painter {
  private readonly urls = new Map<string, Promise<string | null>>();

  constructor(private readonly archive: Archive, private readonly collection: Collection) {}

  private url(file: string): Promise<string | null> {
    let known = this.urls.get(file);
    if (!known) {
      known = this.archive.read(file).then((bytes) => bytes && URL.createObjectURL(new Blob([bytes])));
      this.urls.set(file, known);
    }
    return known;
  }

  private async image(file: string) {
    const url = await this.url(file);
    if (!url) return null;
    const image = document.createElement("img");
    image.alt = "";
    image.draggable = false;
    image.decoding = "async";
    image.src = url;
    return image;
  }

  private async sticker(piece: Piece) {
    const picture = this.collection.pictures[piece.id];
    if (!picture) return this.image(`assets/${text(piece.content, "cutId")}`);
    const image = await this.image(picture.file);
    if (!image) return null;
    const { width, height } = piece.transform;
    const side = Math.max(width, height);
    const [left = 0, top = 0, right = 0, bottom = 0] = picture.insets.map((inset) => inset * side);
    image.style.left = `${-left}px`;
    image.style.top = `${-top}px`;
    image.style.width = `${width + left + right}px`;
    image.style.height = `${height + top + bottom}px`;
    return image;
  }

  private async content(piece: Piece): Promise<Element | null> {
    const { width: w, height: h } = piece.transform;
    switch (piece.type) {
      case "photo": return this.image(`assets/${text(piece.content, "assetId")}`);
      case "sticker": return this.sticker(piece);
      case "text": return drawText(piece.content);
      case "note": return drawNote(piece.content, w, h);
      case "shape": return drawShape(piece.content, w, h, this.collection.outlines);
      case "line": return drawLine(piece.content, w, h);
      case "tape": return drawTape(piece.content, w, h);
      case "scrap": return drawScrap(this.collection.scraps[`${text(piece.content, "kind")}/${color(piece.content, "color")}`], w, h);
      case "stroke": return drawStroke(piece.content, w, h);
      case "link": return drawLink(piece.content, h);
      default: return null;
    }
  }

  async draw(piece: Piece, origin: { x: number; y: number }): Promise<HTMLElement> {
    const node = document.createElement("div");
    const t = piece.transform;
    node.className = `piece ${piece.type.replace(/[^a-z]/g, "")}`;
    node.style.width = `${t.width}px`;
    node.style.height = `${t.height}px`;
    node.style.transform = `translate(${t.x - origin.x - t.width / 2}px, ${t.y - origin.y - t.height / 2}px) rotate(${t.rotation}deg) scale(${t.scale})`;
    node.style.opacity = String(piece.opacity);
    const inside = await this.content(piece);
    if (inside) node.append(inside);
    else node.classList.add("unknown");
    return node;
  }
}
