import { extOf, kindOfName } from "./kinds";
import { kv } from "./store";
import type { Entry, Volume } from "./vfs/volume";

/** What stands for a file: a picture, the start of its text, or nothing (then its type and name are drawn on a page). */
export type Thumb = { img: string; w: number; h: number; play?: boolean } | { text: string } | null;
type Kept = { b: Blob; w: number; h: number; play?: boolean } | { text: string } | { none: 1 };

const EDGE = 480, MB = 1 << 20;
const mem = new Map<string, Thumb>();
const running = new Map<string, Promise<Thumb>>();
const TEXTY = /^(txt|md|markdown|mdx|log|csv|tsv|json|jsonc|ndjson|jsonl|ya?ml|toml|xml|html?|css|m?js|tsx?|jsx|py|rb|java|kts?|c|h|cpp|go|rs|sql|sh|ini|env|conf|cfg|ics|vcf|gpx|kml|geojson)$/;

export const thumbKey = (v: Volume, e: Entry) => `${v.id}|${e.path}|${e.size}|${e.mtime}`;
export const cachedThumb = (v: Volume, e: Entry): Thumb | undefined => mem.get(thumbKey(v, e));

// Newest request first: what has just scrolled into view matters more than what has scrolled away.
const queue: { run(): Promise<void>; signal: AbortSignal; skip(): void }[] = [];
let active = 0;
function pump() {
  while (active < 3 && queue.length) {
    const j = queue.pop()!;
    if (j.signal.aborted) { j.skip(); continue; }
    active++;
    void j.run().finally(() => { active--; pump(); });
  }
}

export function thumb(v: Volume, e: Entry, signal: AbortSignal): Promise<Thumb> {
  const k = thumbKey(v, e);
  if (mem.has(k)) return Promise.resolve(mem.get(k)!);
  const now = running.get(k);
  if (now) return now;
  const p = new Promise<Thumb>((ok) => {
    queue.push({
      signal, skip: () => { running.delete(k); ok(null); },
      run: async () => {
        let t: Kept;
        const old = v.kind === "memory" ? undefined : await kv.get<Kept>("thumbs", k);
        if (old) t = old;
        else {
          let failed = false;
          t = await make(v, e).catch((): Kept => { failed = true; return { none: 1 }; });
          if (v.kind !== "memory" && !failed) void kv.set("thumbs", k, t);
        }
        const out: Thumb = "b" in t ? { img: URL.createObjectURL(t.b), w: t.w, h: t.h, play: t.play } : "text" in t ? { text: t.text } : null;
        mem.set(k, out); running.delete(k); ok(out);
      },
    });
    pump();
  });
  running.set(k, p);
  return p;
}

const small = async (src: CanvasImageSource, w: number, h: number, play?: boolean): Promise<Kept> => {
  const k = Math.min(1, EDGE / Math.max(w, h)), c = document.createElement("canvas");
  c.width = Math.max(1, Math.round(w * k)); c.height = Math.max(1, Math.round(h * k));
  const g = c.getContext("2d")!;
  g.imageSmoothingQuality = "high";
  g.drawImage(src, 0, 0, c.width, c.height);
  const b = await new Promise<Blob | null>((ok) => c.toBlob(ok, "image/webp", 0.8));
  return b ? { b, w: c.width, h: c.height, play } : { none: 1 };
};

async function frame(f: File): Promise<Kept> {
  const v = document.createElement("video"), url = URL.createObjectURL(f);
  v.muted = true; v.playsInline = true; v.preload = "auto";
  const on = (n: string) => new Promise<void>((ok, no) => { v.addEventListener(n, () => ok(), { once: true }); v.addEventListener("error", () => no(new Error("no frame")), { once: true }); setTimeout(() => no(new Error("slow")), 8000); });
  try {
    const ready = on("loadeddata");
    v.src = url; v.load();
    await ready;
    if (Number.isFinite(v.duration) && v.duration > 0.4) { const s = on("seeked"); v.currentTime = Math.min(v.duration * 0.15, 3); await s; }
    return await small(v, v.videoWidth, v.videoHeight, true);
  } finally { v.removeAttribute("src"); v.load(); URL.revokeObjectURL(url); }
}

async function make(v: Volume, e: Entry): Promise<Kept> {
  const kind = kindOfName(e.name), ext = extOf(e.name), size = e.size ?? 0;
  if (!size) return { none: 1 };
  if (kind === "image" && size < 80 * MB) {
    const { readPixels, render } = await import("./convert/image");
    const p = await readPixels(await v.file(e.path));
    try { const c = render(p, EDGE, false); return await small(c, c.width, c.height); } finally { p.free(); }
  }
  if (kind === "video") return frame(await v.file(e.path));
  if (ext === "pdf" && size < 80 * MB) {
    const { drawPage, openPdf } = await import("./convert/pdf");
    const d = await openPdf(await v.file(e.path));
    try { const c = await drawPage(d, 1, EDGE); return await small(c, c.width, c.height); } finally { void d.loadingTask.destroy(); }
  }
  if (kind === "audio" && size < 80 * MB) {
    const { parseBlob } = await import("music-metadata");
    const pic = (await parseBlob(await v.file(e.path), { duration: false })).common.picture?.[0];
    if (!pic) return { none: 1 };
    const m = await createImageBitmap(new Blob([pic.data as BlobPart], { type: pic.format }));
    return small(m, m.width, m.height);
  }
  if (/^(docx|xlsx|pptx|od[tsp]|epub)$/.test(ext) && size < 200 * MB) {
    // Office files often carry a small picture of their first page.
    const { readZip, zipEntry } = await import("./zip/read"), { blobReader } = await import("./zip/flate");
    const rd = blobReader(await v.file(e.path));
    const hit = (await readZip(rd))?.find((x) => /^(docProps\/thumbnail\.(jpe?g|png)|Thumbnails\/thumbnail\.png)$/i.test(x.path) || (ext === "epub" && /cover[^/]*\.(jpe?g|png)$/i.test(x.path)));
    if (!hit || hit.size > 20 * MB) return { none: 1 };
    const parts: BlobPart[] = [];
    for await (const c of zipEntry(rd, hit)) parts.push(c.slice() as BlobPart);
    const m = await createImageBitmap(new Blob(parts));
    return small(m, m.width, m.height);
  }
  if (TEXTY.test(ext)) {
    const t = new TextDecoder().decode(await (await v.file(e.path)).slice(0, 1500).arrayBuffer());
    return /\0/.test(t) || !t.trim() ? { none: 1 } : { text: t.split(/\r?\n/).slice(0, 24).map((l) => l.slice(0, 60)).join("\n") };
  }
  return { none: 1 };
}

// ------------------------------------------------------------------ folders

export interface Peek { count: number; latest: Entry[] }
const peeks = new Map<string, Promise<Peek>>();
export const forgetPeeks = () => peeks.clear();
/** The number of things in a folder and its three newest files, which look out of its icon. */
export function peek(v: Volume, path: string): Promise<Peek> {
  const k = `${v.id}|${path}`;
  let p = peeks.get(k);
  if (!p) {
    p = (async () => {
      const all = await v.list(path), files = all.filter((e) => !e.dir && !e.name.startsWith(".")).slice(0, 150);
      for (const f of files) { const s = await v.stat(f.path); f.size = s?.size; f.mtime = s?.mtime; }
      return { count: all.length, latest: files.sort((a, b) => (b.mtime ?? 0) - (a.mtime ?? 0)).slice(0, 3) };
    })().catch(() => ({ count: 0, latest: [] }));
    peeks.set(k, p);
  }
  return p;
}

export async function tidyThumbs(): Promise<void> { if ((await kv.all("thumbs")).length > 4000) await kv.clear("thumbs"); }
