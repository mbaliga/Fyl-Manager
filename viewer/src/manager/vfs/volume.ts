import { isNotFound, type DHandle, type FHandle, type Producer, type Sink } from "./handles";
import type { OpfsMsg } from "./opfs-write.worker";
import { baseOf, isOwn, join, parentOf } from "./paths";

export type PlaceKind = "shelf" | "folder" | "memory";

export interface Entry {
  path: string;
  name: string;
  dir: boolean;
  size?: number;
  mtime?: number;
}

export interface WriteOpts { signal?: AbortSignal; mtime?: number; onBytes?(n: number): void }

/** Remembers the original date of files kept in private storage, where every write counts as "now". */
export interface MtimeStore {
  get(key: string): { m: number; w: number } | undefined;
  set(key: string, v: { m: number; w: number } | undefined): void;
}

export const CHUNK = 1 << 20;
export const aborted = () => new DOMException("Cancelled", "AbortError");
export const isAbort = (e: unknown) => (e as Error)?.name === "AbortError";
export const check = (s?: AbortSignal) => { if (s?.aborted) throw aborted(); };

/** Sends a blob to a sink in 1 MB steps. */
export async function pour(b: Blob, sink: Sink, o: WriteOpts = {}): Promise<void> {
  for (let at = 0; at < b.size; at += CHUNK) {
    check(o.signal);
    const c = new Uint8Array(await b.slice(at, at + CHUNK).arrayBuffer());
    await sink.write(c);
    o.onBytes?.(c.length);
  }
  check(o.signal);
}

let worker: Worker | null = null;
let seq = 1;
const waiting = new Map<number, { ok(): void; no(e: Error): void }>();
type NoId<T> = T extends unknown ? Omit<T, "id"> : never;
function ask(m: NoId<OpfsMsg>, transfer: Transferable[] = []): Promise<void> {
  if (!worker) {
    worker = new Worker(new URL("./opfs-write.worker.ts", import.meta.url), { type: "module" });
    worker.onmessage = (e: MessageEvent<{ id: number; error?: string; name?: string }>) => {
      const w = waiting.get(e.data.id);
      waiting.delete(e.data.id);
      if (e.data.error) w?.no(new DOMException(e.data.error, e.data.name)); else w?.ok();
    };
  }
  const id = seq++;
  return new Promise((ok, no) => { waiting.set(id, { ok, no }); worker!.postMessage({ ...m, id }, transfer); });
}

/** One place: a real folder, the shelf in private storage, or memory. All of Fylz's file access goes through here. */
export class Volume {
  constructor(readonly id: string, public name: string, readonly kind: PlaceKind, readonly root: DHandle, private readonly mtimes?: MtimeStore,
    /** Where the root sits in private storage, for the write worker, which has to find its own way there. */
    private readonly prefix = "") {}

  async dir(path: string, create = false): Promise<DHandle> {
    let d = this.root;
    for (const p of path ? path.split("/") : []) d = await d.getDirectoryHandle(p, { create });
    return d;
  }
  private async fileHandle(path: string): Promise<FHandle> {
    return (await this.dir(parentOf(path))).getFileHandle(baseOf(path));
  }
  private fixDate(path: string, f: File): number {
    const k = this.mtimes?.get(`${this.id}:${path}`);
    return k && k.w === f.lastModified ? k.m : f.lastModified;
  }
  private noteDate(path: string, f: File | null, m?: number) {
    this.mtimes?.set(`${this.id}:${path}`, f && m !== undefined ? { m, w: f.lastModified } : undefined);
  }

  /** Names only; sizes and dates come from stat(), because each one costs a file open. */
  async list(path: string, own = false): Promise<Entry[]> {
    const out: Entry[] = [];
    for await (const [name, h] of (await this.dir(path)).entries()) {
      if (!own && isOwn(name)) continue;
      if (name.endsWith(".crswap")) continue; // Chromium's half-written swap files
      out.push({ path: join(path, name), name, dir: h.kind === "directory" });
    }
    return out;
  }
  async names(path: string): Promise<Set<string>> {
    const s = new Set<string>();
    for await (const [n] of (await this.dir(path)).entries()) s.add(n.toLowerCase());
    return s;
  }
  async file(path: string): Promise<File> {
    const f = await (await this.fileHandle(path)).getFile();
    const m = this.fixDate(path, f);
    return m === f.lastModified ? f : new File([f], f.name, { type: f.type, lastModified: m });
  }
  async stat(path: string): Promise<{ dir: boolean; size: number; mtime?: number } | null> {
    if (!path) return { dir: true, size: 0 };
    try {
      const d = await this.dir(parentOf(path));
      try {
        const f = await (await d.getFileHandle(baseOf(path))).getFile();
        return { dir: false, size: f.size, mtime: this.fixDate(path, f) };
      } catch (e) {
        if (!isNotFound(e)) throw e;
        await d.getDirectoryHandle(baseOf(path));
        return { dir: true, size: 0 };
      }
    } catch (e) {
      if (isNotFound(e)) return null;
      throw e;
    }
  }

  async mkdir(path: string): Promise<void> { await this.dir(path, true); }

  private async openSink(path: string): Promise<{ sink: Sink; close(): Promise<void>; abort(): Promise<void> }> {
    const d = await this.dir(parentOf(path));
    const h = await d.getFileHandle(baseOf(path), { create: true });
    if (h.createWritable) {
      const w = await h.createWritable();
      return { sink: { write: (c) => w.write(c) }, close: () => w.close(), abort: async () => { await w.abort?.().catch(() => {}); } };
    }
    if (this.kind !== "shelf") throw new Error("This browser can't write to this folder");
    const key = seq++;
    await ask({ op: "open", path: join(this.prefix, path).split("/"), key });
    return {
      sink: { write: (c) => { const copy = c.slice(); return ask({ op: "write", key, chunk: copy }, [copy.buffer]); } },
      close: () => ask({ op: "close", key }),
      abort: () => ask({ op: "abort", key }).catch(() => {}),
    };
  }

  /** Writes a NEW file. Refuses if the name is taken; on failure or cancel nothing is left behind. */
  async write(path: string, what: Blob | Producer, o: WriteOpts = {}): Promise<number> {
    check(o.signal);
    if (await this.stat(path)) throw new Error(`"${baseOf(path)}" already exists`);
    let out: Awaited<ReturnType<Volume["openSink"]>> | null = null;
    let n = 0;
    try {
      out = await this.openSink(path);
      const s = out.sink;
      const sink: Sink = { write: async (c) => { check(o.signal); await s.write(c); n += c.length; } };
      if (typeof what === "function") await what(sink); else await pour(what, sink, o);
      check(o.signal);
      await out.close();
      out = null;
      const f = await (await this.fileHandle(path)).getFile();
      if (f.size !== n) throw new Error(`"${baseOf(path)}" was not written completely`);
      this.noteDate(path, f, o.mtime);
      return n;
    } catch (e) {
      await out?.abort();
      try { await (await this.dir(parentOf(path))).removeEntry(baseOf(path)); } catch { /* it was never created */ }
      throw e;
    }
  }

  /** Replaces the content of an existing file (saving an edit). The old content stays until the new one is complete. */
  async overwrite(path: string, b: Blob): Promise<void> {
    const h = await this.fileHandle(path);
    if (h.createWritable) {
      const w = await h.createWritable(); // writes to a swap file; close() switches over
      try { await pour(b, { write: (c) => w.write(c) }); } catch (e) { await w.abort?.().catch(() => {}); throw e; }
      await w.close();
    } else {
      // No swap file here: keep a complete copy next to it until the write has finished.
      const tmp = join(parentOf(path), `.${baseOf(path)}.${Date.now()}.saving`);
      await this.write(tmp, b);
      const out = await this.openSink(path);
      try { await pour(b, out.sink); await out.close(); } catch (e) { await out.abort(); throw new Error(`Saving stopped. The full edit is in "${baseOf(tmp)}". (${(e as Error).message})`); }
      await (await this.dir(parentOf(path))).removeEntry(baseOf(tmp));
    }
    this.noteDate(path, null);
  }

  async removeFile(path: string): Promise<void> {
    await (await this.dir(parentOf(path))).removeEntry(baseOf(path));
    this.noteDate(path, null);
  }
  /** Fails if anything is still inside, so it can never take files with it. */
  async removeEmptyDir(path: string): Promise<void> {
    await (await this.dir(parentOf(path))).removeEntry(baseOf(path));
  }
  /** Permanent. Used only by the recycle bin's shredding. */
  async removeTree(path: string): Promise<void> {
    await (await this.dir(parentOf(path))).removeEntry(baseOf(path), { recursive: true });
  }

  /** Moves one file inside this place to a free name. The source goes only after the copy is complete. */
  async moveFile(from: string, to: string, o: WriteOpts = {}): Promise<void> {
    check(o.signal);
    if (await this.stat(to)) throw new Error(`"${baseOf(to)}" already exists`);
    const h = await this.fileHandle(from);
    const f = await h.getFile();
    const m = this.fixDate(from, f);
    if (h.move) {
      try {
        await h.move(await this.dir(parentOf(to)), baseOf(to));
        const now = await (await this.fileHandle(to)).getFile();
        if (now.size === f.size) {
          this.noteDate(from, null);
          this.noteDate(to, now, m);
          o.onBytes?.(f.size);
          return;
        }
      } catch { /* not offered for this folder: copy instead */ }
      if (!(await this.stat(from))) throw new Error(`"${baseOf(from)}" could not be moved`);
      if (await this.stat(to)) throw new Error(`"${baseOf(to)}" already exists`);
    }
    await this.write(to, f, { ...o, mtime: m });
    await this.removeFile(from);
  }
}
