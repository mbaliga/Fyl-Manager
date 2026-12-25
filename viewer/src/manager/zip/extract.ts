import { Gunzip } from "fflate";
import { openArchive, openTar, looksLikeTar } from "../../lib/archive";
import { detect } from "../../core/detect";
import { BlobSource } from "../../core/source";
import { baseOf, cleanName, freeName, join, parentOf } from "../vfs/paths";
import { check, type Volume } from "../vfs/volume";
import type { Ref } from "../ops/ops";
import { blobReader } from "./flate";
import { readZip, zipEntry } from "./read";

export interface Unpacked { path: string; dir: boolean; size: number; mtime?: number; locked: boolean; read(password?: string): AsyncIterable<Uint8Array> }
export interface OpenedArchive { kind: string; locked: boolean; entries: Unpacked[]; /** Links and entries whose path points outside. */ refused: string[]; close(): void }

export const LIMITS = { entries: 100_000, depth: 64, total: 64 * 2 ** 30, ratio: 200, ratioFrom: 1 << 30, gzip: 1 << 30 };

/** Turns an archive's own path into a safe one below the target folder, or null if it tries to leave it. */
export function safePath(p: string): string | null {
  const s = p.replace(/\\/g, "/").replace(/\0.*$/s, "");
  if (s.startsWith("/") || /^[a-z]:/i.test(s)) return null;
  const parts = s.split("/").filter((x) => x && x !== ".");
  if (!parts.length || parts.includes("..") || parts.length > LIMITS.depth) return null;
  return parts.map(cleanName).join("/");
}

const once = (f: () => Promise<Uint8Array>) => async function* () { yield await f(); };

async function gunzipCapped(b: Blob, signal?: AbortSignal): Promise<Blob> {
  const parts: BlobPart[] = [];
  let n = 0;
  const g = new Gunzip((c) => { n += c.length; if (n <= LIMITS.gzip) parts.push(c.slice() as BlobPart); });
  for (let at = 0; at < b.size; at += 1 << 18) {
    check(signal);
    g.push(new Uint8Array(await b.slice(at, at + (1 << 18)).arrayBuffer()), at + (1 << 18) >= b.size);
    if (n > LIMITS.gzip) throw new Error("This unpacks to more than 1 GB, which is more than a browser tab can hold");
  }
  return new Blob(parts);
}

export async function openAny(file: File, signal?: AbortSignal): Promise<OpenedArchive> {
  const src = new BlobSource(file), { info } = await detect(src);
  const refused: string[] = [], entries: Unpacked[] = [];
  const add = (path: string, e: Omit<Unpacked, "path">, link = false) => {
    const p = link ? null : safePath(path);
    if (p) entries.push({ path: p, ...e }); else refused.push(path);
  };
  const rd = blobReader(file);
  const zip = /zip|openxml|opendocument|epub|java-archive|android\.package/.test(info.detected ?? "") && !/gzip|bzip|7z/.test(info.detected ?? "") ? await readZip(rd) : null;
  if (zip) {
    // Entries that share the same packed bytes are the trick behind small zips that unpack to petabytes.
    if (zip.reduce((a, e) => a + e.packed, 0) > file.size) throw new Error("This zip is built to overflow a disk. Not opened");
    for (const e of zip) add(e.path, { dir: e.dir, size: e.size, mtime: e.mtime, locked: !!e.locked, read: (pw) => zipEntry(rd, e, pw) }, e.link);
    return { kind: "zip", locked: zip.some((e) => e.locked), entries, refused, close() {} };
  }
  if (info.detected === "application/gzip") {
    const raw = await gunzipCapped(file, signal), r = blobReader(raw);
    if (looksLikeTar(await r.read(0, 512))) {
      const t = await openTar(r, "tar.gz");
      for (const e of t.entries) add(e.path, { dir: e.dir, size: e.size, mtime: e.mtime, locked: false, read: once(() => t.extract(e)) });
      return { kind: "tar.gz", locked: false, entries, refused, close() {} };
    }
    add(file.name.replace(/\.(gz|gzip)$/i, "") || "data", { dir: false, size: raw.size, mtime: file.lastModified, locked: false, read: once(() => r.read(0, raw.size)) });
    return { kind: "gzip", locked: false, entries, refused, close() {} };
  }
  const a = await openArchive(src, info.detected);
  for (const e of a.entries) add(e.path, { dir: e.dir, size: e.size, mtime: e.mtime, locked: false, read: once(() => a.extract(e)) });
  return { kind: a.kind, locked: false, entries, refused, close: () => a.close() };
}

/** Refuses archives that are far bigger than they look. */
export async function guard(a: OpenedArchive, packed: number): Promise<number> {
  const total = a.entries.reduce((s, e) => s + e.size, 0);
  if (a.entries.length > LIMITS.entries) throw new Error(`Too many files inside (${a.entries.length.toLocaleString()})`);
  if (total > LIMITS.total || (total > LIMITS.ratioFrom && total / Math.max(1, packed) > LIMITS.ratio)) throw new Error("This archive unpacks to far more than its size suggests. Not opened");
  const q = await globalThis.navigator?.storage?.estimate?.().catch(() => null);
  if (q?.quota && q.usage !== undefined && total > q.quota - q.usage) throw new Error("There isn't enough room to unpack this");
  return total;
}

export const archiveStem = (name: string) => name.replace(/\.(tar\.(gz|bz2|xz|zst)|tgz|tbz2?|txz|zip|7z|rar|tar|gz|bz2|xz|jar|apk|epub|docx|xlsx|pptx|od[tsp])$/i, "") || name;

/** Unpacks into a new folder beside the archive. On failure or cancel that folder is removed again. */
export async function extractTo(from: { vol: Volume; path: string }, dest: { vol: Volume; path: string }, o: { password?: string; signal?: AbortSignal; onProgress?(p: { done: number; total: number; name?: string }): void; only?: Set<string> } = {}): Promise<{ made: Ref; refused: string[] }> {
  const file = await from.vol.file(from.path), a = await openAny(file, o.signal);
  try {
    const total = await guard(a, file.size);
    const list = o.only ? a.entries.filter((e) => o.only!.has(e.path)) : a.entries;
    if (!list.length) throw new Error(a.refused.length ? "Nothing in it is safe to unpack" : "It is empty");
    const first = list[0]!.path.split("/")[0]!;
    const single = list.length === 1 && !list[0]!.dir && !list[0]!.path.includes("/");
    const oneRoot = !single && list.every((e) => e.path === first ? e.dir : e.path.startsWith(first + "/"));
    const want = single ? list[0]!.path : oneRoot ? first : cleanName(archiveStem(file.name));
    const top = join(dest.path, freeName(want, await dest.vol.names(dest.path), !single));
    let done = 0;
    try {
      if (!single) await dest.vol.mkdir(top);
      const used = new Map<string, Set<string>>();
      for (const e of list) {
        check(o.signal);
        const rel = single ? "" : oneRoot ? e.path.split("/").slice(1).join("/") : e.path;
        if (!rel && !single) continue;
        let to = single ? top : join(top, rel);
        if (e.dir) { await dest.vol.mkdir(to); continue; }
        const dir = parentOf(to);
        if (!single) {
          await dest.vol.mkdir(dir);
          if (!used.has(dir)) used.set(dir, await dest.vol.names(dir));
          to = join(dir, freeName(baseOf(to), used.get(dir)!));
          used.get(dir)!.add(baseOf(to).toLowerCase());
        }
        await dest.vol.write(to, async (sink) => {
          let n = 0;
          for await (const c of e.read(o.password)) {
            n += c.length;
            if (done + c.length > LIMITS.total) throw new Error("This archive unpacks to far more than its size suggests. Stopped");
            if (n > e.size && a.kind !== "libarchive") throw new Error(`"${e.path}" is bigger than the archive says. Stopped`);
            await sink.write(c);
            done += c.length;
            o.onProgress?.({ done, total, name: e.path });
          }
        }, { signal: o.signal, mtime: e.mtime });
      }
    } catch (x) {
      if (!single && (await dest.vol.stat(top))) await dest.vol.removeTree(top).catch(() => {});
      throw x;
    }
    return { made: { vol: dest.vol, path: top, dir: !single }, refused: a.refused };
  } finally { a.close(); }
}
