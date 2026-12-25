import { extOf } from "../../core/detect";
import type { Producer } from "../vfs/handles";
import { splitName } from "../vfs/paths";

/** What a file can be turned into. Each family's code is loaded only when it is used. */
export type Family = "image" | "pdf" | "table" | "data" | "markdown" | "word" | "audio" | "model" | "archive";
export interface Target { id: string; label: string; /** All files become one. */ one?: boolean; /** Offer size and quality. */ picture?: boolean; /** Something is left behind; said in a few words. */ note?: string }
export interface Source { name: string; file: File }
export interface Out { name: string; data: Blob | Producer; /** Several results of one file go into a folder of this name. */ folder?: string }
export interface Opts { /** Longest side in pixels; 0 keeps the size. */ edge: number; /** 0.1–1 */ quality: number; signal?: AbortSignal; onStep?(done: number, total: number, name: string): void }

const EXT: Record<Family, string> = {
  image: "png jpg jpeg jfif webp gif bmp avif ico svg heic heif tif tiff cr2 cr3 nef arw dng orf rw2 raf",
  pdf: "pdf",
  table: "csv tsv xlsx xls ods",
  data: "json jsonc ndjson jsonl yaml yml toml",
  markdown: "md markdown mdx",
  word: "docx",
  audio: "mp3 m4a aac ogg oga opus flac wav",
  model: "stl obj ply glb gltf step stp",
  archive: "zip tar tgz gz 7z rar bz2 tbz2 xz txz",
};
const BY_EXT = new Map(Object.entries(EXT).flatMap(([f, l]) => l.split(" ").map((e) => [e, f as Family] as const)));
export const familyOf = (name: string): Family | null => BY_EXT.get(extOf(name)) ?? null;

export const FAMILY_LABEL: Record<Family, [string, string]> = {
  image: ["image", "images"], pdf: ["PDF", "PDFs"], table: ["table", "tables"], data: ["data file", "data files"], markdown: ["Markdown file", "Markdown files"],
  word: ["Word document", "Word documents"], audio: ["audio file", "audio files"], model: ["3D model", "3D models"], archive: ["archive", "archives"],
};
const PLAIN = "Values only: formulas and formatting are left behind";
export const TARGETS: Record<Family, Target[]> = {
  image: [{ id: "jpg", label: "JPG", picture: true }, { id: "png", label: "PNG", picture: true }, { id: "webp", label: "WebP", picture: true }, { id: "pdf", label: "One PDF", one: true, picture: true }],
  pdf: [{ id: "jpg", label: "JPG pages", picture: true }, { id: "png", label: "PNG pages", picture: true }, { id: "txt", label: "Text", note: "Text only. Scanned pages have none" }],
  table: [{ id: "xlsx", label: "Excel", note: PLAIN }, { id: "ods", label: "ODS", note: PLAIN }, { id: "csv", label: "CSV", note: PLAIN }, { id: "json", label: "JSON" }],
  data: [{ id: "json", label: "JSON" }, { id: "yaml", label: "YAML" }, { id: "toml", label: "TOML" }, { id: "csv", label: "CSV" }, { id: "xlsx", label: "Excel" }],
  markdown: [{ id: "html", label: "HTML" }],
  word: [{ id: "html", label: "HTML", note: "Layout may differ" }, { id: "md", label: "Markdown", note: "Layout may differ" }, { id: "txt", label: "Text" }],
  audio: [{ id: "wav", label: "WAV" }],
  model: [{ id: "stl", label: "STL", note: "Shape only, no colours" }, { id: "obj", label: "OBJ", note: "Shape only, no colours" }, { id: "ply", label: "PLY" }, { id: "glb", label: "GLB" }],
  archive: [{ id: "zip", label: "ZIP" }, { id: "tar.gz", label: "TAR.GZ" }],
};

const SAME: Record<string, string> = { jpeg: "jpg", jfif: "jpg", yml: "yaml", tgz: "tar.gz", stp: "step" };
/** Targets for these files, without the one they all already are (images stay, for resizing). */
export function targetsFor(f: Family, names: string[]): Target[] {
  const exts = new Set(names.map((n) => SAME[extOf(n)] ?? extOf(n)));
  return TARGETS[f].filter((t) => t.picture || !(exts.size === 1 && exts.has(t.id)));
}

export const stemOf = (name: string) => splitName(name)[0];
export const renamed = (name: string, ext: string) => `${stemOf(name)}.${ext}`;

export async function convert(f: Family, files: Source[], t: Target, o: Opts): Promise<Out[]> {
  const each = async (fn: (s: Source) => Promise<Out[]>): Promise<Out[]> => {
    const out: Out[] = [];
    for (const [i, s] of files.entries()) {
      if (o.signal?.aborted) throw new DOMException("Cancelled", "AbortError");
      o.onStep?.(i, files.length, s.name);
      try { out.push(...(await fn(s))); } catch (e) { if ((e as Error).name === "AbortError") throw e; throw new Error(`${s.name}: ${(e as Error).message}`); }
    }
    o.onStep?.(files.length, files.length, "");
    return out;
  };
  switch (f) {
    case "image": { const m = await import("./image"); return t.id === "pdf" ? m.imagesToPdf(files, o) : each(async (s) => [{ name: renamed(s.name, t.id), data: await m.toImage(s.file, t.id, o) }]); }
    case "pdf": { const m = await import("./pdf"); return each((s) => (t.id === "txt" ? m.pdfToText(s, o) : m.pdfToImages(s, t.id, o))); }
    case "table": { const m = await import("./table"); return each((s) => m.fromTable(s, t.id)); }
    case "data": { const m = await import("./data"); return each((s) => m.fromData(s, t.id)); }
    case "markdown": { const m = await import("./text"); return each((s) => m.markdownToHtml(s)); }
    case "word": { const m = await import("./text"); return each((s) => m.fromWord(s, t.id)); }
    case "audio": { const m = await import("./audio"); return each(async (s) => [{ name: renamed(s.name, "wav"), data: await m.toWav(s.file) }]); }
    case "model": { const m = await import("./model"); return each(async (s) => [{ name: renamed(s.name, t.id), data: await m.convertModel(s.file, t.id, o.signal) }]); }
    case "archive": { const m = await import("./archive"); return each((s) => m.repack(s, t.id, o)); }
  }
}
