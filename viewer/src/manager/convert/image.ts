import { sanitizeSvg } from "../../core/security";
import { extOf, matchMagic } from "../../core/detect";
import { BlobSource } from "../../core/source";
import type { Opts, Out, Source } from "./index";
import { stemOf } from "./index";

const RAW = new Set("cr2 cr3 nef arw dng orf rw2 raf".split(" "));
export type Pixels = { w: number; h: number; draw(g: CanvasRenderingContext2D, w: number, h: number): void; free(): void };

async function viaTag(b: Blob): Promise<Pixels> {
  const url = URL.createObjectURL(b), img = new Image();
  try { img.src = url; await img.decode(); } catch { URL.revokeObjectURL(url); throw new Error("this browser can't read it"); }
  return { w: img.naturalWidth, h: img.naturalHeight, draw: (g, w, h) => g.drawImage(img, 0, 0, w, h), free: () => URL.revokeObjectURL(url) };
}
async function viaBitmap(b: Blob): Promise<Pixels> {
  const m = await createImageBitmap(b, { imageOrientation: "from-image" });
  return { w: m.width, h: m.height, draw: (g, w, h) => g.drawImage(m, 0, 0, w, h), free: () => m.close() };
}
const native = (b: Blob) => viaBitmap(b).catch(() => viaTag(b));

async function heic(b: Blob): Promise<Pixels> {
  try { return await native(b); } catch { /* only Safari reads HEIC by itself */ }
  const lib = (await import("libheif-js/wasm-bundle")).default;
  const image = new lib.HeifDecoder().decode(new Uint8Array(await b.arrayBuffer()))[0];
  if (!image) throw new Error("it holds no picture");
  const w = image.get_width(), h = image.get_height(), c = canvas(w, h), g = c.getContext("2d")!, d = g.createImageData(w, h);
  await new Promise<void>((ok, no) => image.display({ data: d.data, width: w, height: h }, (r) => (r ? ok() : no(new Error("it can't be decoded")))));
  g.putImageData(d, 0, 0);
  return { w, h, draw: (x, dw, dh) => x.drawImage(c, 0, 0, dw, dh), free() { c.width = c.height = 0; } };
}
async function raw(f: File): Promise<Pixels> {
  const { findEmbeddedJpegs } = await import("../../plugins/raw/jpeg");
  const s = new BlobSource(f), [best] = await findEmbeddedJpegs(s);
  if (!best) throw new Error("it holds no preview picture");
  return native(new Blob([(await s.read(best.offset, best.length)) as BlobPart], { type: "image/jpeg" }));
}
async function svg(f: File): Promise<Pixels> {
  const doc = new DOMParser().parseFromString(sanitizeSvg(await f.text()), "image/svg+xml"), el = doc.documentElement;
  if (el.nodeName !== "svg") throw new Error("it isn't a readable SVG");
  const box = (el.getAttribute("viewBox") ?? "").split(/[\s,]+/).map(Number), n = (a: string, i: number) => { const v = el.getAttribute(a) ?? ""; return /^[\d.]+(px)?$/.test(v) ? parseFloat(v) : box[i] || 0; };
  const w = n("width", 2) || 512, h = n("height", 3) || 512, k = Math.max(1, 1024 / Math.max(w, h)); // vectors have no pixels of their own: give small ones enough
  el.setAttribute("width", String(w * k)); el.setAttribute("height", String(h * k));
  if (!el.getAttribute("viewBox")) el.setAttribute("viewBox", `0 0 ${w} ${h}`);
  if (!el.getAttribute("xmlns")) el.setAttribute("xmlns", "http://www.w3.org/2000/svg");
  const p = await viaTag(new Blob([new XMLSerializer().serializeToString(doc)], { type: "image/svg+xml" }));
  return { ...p, w: Math.round(w * k), h: Math.round(h * k) };
}

/** Any picture the viewer knows, ready to draw. */
export async function readPixels(f: File): Promise<Pixels> {
  const ext = extOf(f.name), sig = matchMagic(new Uint8Array(await f.slice(0, 64).arrayBuffer()))?.mime ?? "";
  if (ext === "svg") return svg(f);
  if (/hei[cf]/.test(sig)) return heic(f);
  if (RAW.has(ext)) return raw(f);
  return native(sig.startsWith("image/") ? new Blob([f], { type: sig }) : f);
}

function canvas(w: number, h: number): HTMLCanvasElement { const c = document.createElement("canvas"); c.width = w; c.height = h; return c; }
export const TYPES: Record<string, string> = { jpg: "image/jpeg", png: "image/png", webp: "image/webp" };

export async function encode(c: HTMLCanvasElement, id: string, quality: number): Promise<Blob> {
  const b = await new Promise<Blob | null>((ok) => c.toBlob(ok, TYPES[id], quality));
  if (!b) throw new Error("it is too large for this browser");
  if (b.type !== TYPES[id]) throw new Error(`this browser can't write ${id === "webp" ? "WebP" : id.toUpperCase()}`);
  return b;
}
let webp: Promise<boolean> | null = null;
export const canWriteWebp = () => (webp ??= new Promise((ok) => canvas(1, 1).toBlob((b) => ok(b?.type === "image/webp"), "image/webp")));

export function render(p: Pixels, edge: number, white: boolean): HTMLCanvasElement {
  const k = edge ? Math.min(1, edge / Math.max(p.w, p.h)) : 1, w = Math.max(1, Math.round(p.w * k)), h = Math.max(1, Math.round(p.h * k));
  const c = canvas(w, h), g = c.getContext("2d");
  if (!g) throw new Error("it is too large for this browser");
  g.imageSmoothingQuality = "high";
  if (white) { g.fillStyle = "#fff"; g.fillRect(0, 0, w, h); } // JPG has no transparency
  p.draw(g, w, h);
  return c;
}

export async function toImage(f: File, id: string, o: Opts): Promise<Blob> {
  const p = await readPixels(f);
  const c = render(p, o.edge, id === "jpg");
  try { return await encode(c, id, o.quality); } finally { p.free(); c.width = c.height = 0; }
}

export async function imagesToPdf(files: Source[], o: Opts): Promise<Out[]> {
  const { PDFDocument } = await import("pdf-lib");
  const doc = await PDFDocument.create();
  for (const [i, s] of files.entries()) {
    if (o.signal?.aborted) throw new DOMException("Cancelled", "AbortError");
    o.onStep?.(i, files.length, s.name);
    let b: Blob;
    try { b = await toImage(s.file, "jpg", { ...o, edge: o.edge || 4000 }); } catch (e) { throw new Error(`${s.name}: ${(e as Error).message}`); }
    const img = await doc.embedJpg(await b.arrayBuffer());
    const k = 842 / Math.max(img.width, img.height); // the long side of A4, so every page prints alike
    doc.addPage([img.width * k, img.height * k]).drawImage(img, { x: 0, y: 0, width: img.width * k, height: img.height * k });
  }
  o.onStep?.(files.length, files.length, "");
  return [{ name: files.length === 1 ? `${stemOf(files[0]!.name)}.pdf` : "Images.pdf", data: new Blob([(await doc.save()) as BlobPart], { type: "application/pdf" }) }];
}
