export type Bounds = { left: number; top: number; right: number; bottom: number };

type Point = { x: number; y: number };

export class Camera {
  private zoom = 1;
  private x = 0;
  private y = 0;
  private readonly fingers = new Map<number, Point>();
  private moved = false;

  constructor(private readonly stage: HTMLElement, private readonly world: HTMLElement, private readonly bounds: Bounds) {
    stage.addEventListener("pointerdown", (e) => {
      this.fingers.set(e.pointerId, { x: e.clientX, y: e.clientY });
      if (this.fingers.size === 1) this.moved = false;
    });
    stage.addEventListener("pointermove", (e) => this.drag(e));
    for (const end of ["pointerup", "pointercancel"] as const) stage.addEventListener(end, (e) => this.fingers.delete(e.pointerId));
    stage.addEventListener("click", (e) => { if (this.moved) e.preventDefault(); }, true);
    stage.addEventListener("wheel", (e) => {
      e.preventDefault();
      const pixels = e.deltaMode === 1 ? 16 : 1;
      if (e.ctrlKey || e.metaKey) this.scale(Math.exp(-e.deltaY * pixels * 0.01), { x: e.clientX, y: e.clientY });
      else this.pan(-e.deltaX * pixels, -e.deltaY * pixels);
    }, { passive: false });
    stage.addEventListener("dblclick", () => this.fit());
    stage.addEventListener("keydown", (e) => this.key(e));
    addEventListener("resize", () => this.fit());
    this.fit();
  }

  fit() {
    const { clientWidth: w, clientHeight: h } = this.stage;
    const { left, top, right, bottom } = this.bounds;
    const margin = Math.min(w, h) * 0.06;
    this.zoom = Math.min((w - margin * 2) / Math.max(1, right - left), (h - margin * 2 - 72) / Math.max(1, bottom - top), 3);
    this.x = w / 2 - ((left + right) / 2) * this.zoom;
    this.y = (h - 72) / 2 - ((top + bottom) / 2) * this.zoom;
    this.apply();
  }

  zoomBy(by: number) {
    this.scale(by, { x: this.stage.clientWidth / 2, y: this.stage.clientHeight / 2 });
  }

  private scale(by: number, at: Point) {
    const next = Math.min(64, Math.max(0.001, this.zoom * by));
    const k = next / this.zoom;
    this.x = at.x - (at.x - this.x) * k;
    this.y = at.y - (at.y - this.y) * k;
    this.zoom = next;
    this.apply();
  }

  private pan(dx: number, dy: number) {
    this.x += dx;
    this.y += dy;
    this.apply();
  }

  private drag(e: PointerEvent) {
    const before = this.fingers.get(e.pointerId);
    if (!before) return;
    const now = { x: e.clientX, y: e.clientY };
    const other = [...this.fingers].find(([id]) => id !== e.pointerId)?.[1];
    if (!this.moved && !other && Math.hypot(now.x - before.x, now.y - before.y) < 5) return;
    if (!this.moved) this.stage.setPointerCapture(e.pointerId);
    this.moved = true;
    this.fingers.set(e.pointerId, now);
    if (!other) return this.pan(now.x - before.x, now.y - before.y);
    const gap = Math.hypot(before.x - other.x, before.y - other.y);
    this.pan((now.x - before.x) / 2, (now.y - before.y) / 2);
    if (gap > 10) this.scale(Math.hypot(now.x - other.x, now.y - other.y) / gap, { x: (now.x + other.x) / 2, y: (now.y + other.y) / 2 });
  }

  private key(e: KeyboardEvent) {
    const step = 60;
    const moves: Record<string, () => void> = {
      ArrowLeft: () => this.pan(step, 0), ArrowRight: () => this.pan(-step, 0), ArrowUp: () => this.pan(0, step), ArrowDown: () => this.pan(0, -step),
      "+": () => this.zoomBy(1.25), "=": () => this.zoomBy(1.25), "-": () => this.zoomBy(0.8), "0": () => this.fit(),
    };
    const move = moves[e.key];
    if (!move || e.ctrlKey || e.metaKey || e.altKey) return;
    e.preventDefault();
    move();
  }

  private apply() {
    this.world.style.transform = `translate(${this.x}px, ${this.y}px) scale(${this.zoom})`;
    let step = 32 * this.zoom;
    while (step < 22) step *= 2;
    while (step >= 44) step /= 2;
    this.stage.style.setProperty("--step", `${step}px`);
    this.stage.style.setProperty("--x", `${this.x}px`);
    this.stage.style.setProperty("--y", `${this.y}px`);
  }
}
