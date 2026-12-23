import { kv, within } from "./store";
import type { DHandle } from "./vfs/handles";
import { MemDir } from "./vfs/mem";
import { cleanName, freeName, join } from "./vfs/paths";
import { check, Volume, type MtimeStore } from "./vfs/volume";
import type { OpOpts, Ref } from "./ops/ops";

export interface FolderPlace { id: string; name: string; handle: DHandle; at: number }
type W = Window & { showDirectoryPicker?: (o?: unknown) => Promise<DHandle> };

export const canOpenFolders = () => typeof (window as W).showDirectoryPicker === "function";

class Dates implements MtimeStore {
  private m = new Map<string, { m: number; w: number }>();
  async load() { for (const [k, v] of await kv.all<{ m: number; w: number }>("dates")) this.m.set(k, v); }
  get(k: string) { return this.m.get(k); }
  set(k: string, v: { m: number; w: number } | undefined) { if (v) { this.m.set(k, v); void kv.set("dates", k, v); } else if (this.m.delete(k)) void kv.del("dates", k); }
}

/** Other tools may live on the same web address and share its private storage, so the shelf keeps to one folder of it. */
const SHELF_DIR = "fylz-shelf";

/** The shelf: a private folder of this browser, or memory when the browser gives none. */
export async function openShelf(): Promise<{ vol: Volume; stuck: boolean }> {
  const dates = new Dates();
  await dates.load();
  try {
    const root = (await within(navigator.storage.getDirectory(), 6000, "private storage")) as unknown as DHandle;
    const v = new Volume("shelf", "Shelf", "shelf", await root.getDirectoryHandle(SHELF_DIR, { create: true }), dates, SHELF_DIR);
    // Some private windows hand out a folder that then refuses files, so try one.
    const t = `.try-${Math.random().toString(36).slice(2)}`;
    await within(v.write(t, new Blob(["ok"])).then(() => v.removeFile(t)), 6000, "writing to private storage");
    return { vol: v, stuck: false };
  } catch (e) {
    return { vol: new Volume("shelf", "Shelf", "memory", new MemDir("Shelf")), stuck: (e as Error).name === "TimeoutError" };
  }
}

export async function savedFolders(): Promise<FolderPlace[]> {
  const l = (await kv.all<FolderPlace>("places")).map(([, v]) => v).filter((p) => p?.handle);
  return l.sort((a, b) => b.at - a.at);
}
export async function pickFolder(known: FolderPlace[]): Promise<FolderPlace | null> {
  let h: DHandle;
  try { h = await (window as W).showDirectoryPicker!({ mode: "readwrite", id: "fylz" }); } catch (e) { if ((e as Error).name === "AbortError") return null; throw e; }
  for (const p of known) if (await p.handle.isSameEntry?.(h).catch(() => false)) { p.at = Date.now(); await kv.set("places", p.id, p); return p; }
  const p: FolderPlace = { id: `f${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`, name: h.name || "Folder", handle: h, at: Date.now() };
  await kv.set("places", p.id, p);
  return p;
}
export const forgetFolder = (id: string) => kv.del("places", id);

/** Asks the browser for access again if it lapsed. Must run from a tap or key press. */
export async function allowed(h: DHandle, ask: boolean): Promise<boolean> {
  try {
    if (!h.queryPermission) return true;
    if ((await h.queryPermission({ mode: "readwrite" })) === "granted") return true;
    return ask && (await h.requestPermission!({ mode: "readwrite" })) === "granted";
  } catch { return false; }
}

// ------------------------------------------------------------------ bringing files in

export interface Incoming { path: string; file: File | null }

/** What was dropped, folders included. Must be called inside the drop event; the reading happens afterwards. */
export function fromDrop(dt: DataTransfer): Promise<Incoming[]> {
  type FsEntry = { name: string; isDirectory: boolean; file(ok: (f: File) => void, no: (e: unknown) => void): void; createReader(): { readEntries(ok: (l: FsEntry[]) => void, no: (e: unknown) => void): void } };
  const tops = [...dt.items].filter((i) => i.kind === "file").map((i) => ({ e: (i.webkitGetAsEntry?.() ?? null) as unknown as FsEntry | null, f: i.getAsFile() }));
  const out: Incoming[] = [];
  const walk = async (e: FsEntry, at: string): Promise<void> => {
    const path = join(at, e.name);
    if (!e.isDirectory) { out.push({ path, file: await new Promise<File>((ok, no) => e.file(ok, no)) }); return; }
    out.push({ path, file: null });
    const r = e.createReader();
    for (;;) { const l = await new Promise<FsEntry[]>((ok, no) => r.readEntries(ok, no)); if (!l.length) break; for (const x of l) await walk(x, path); }
  };
  return (async () => {
    for (const t of tops) { if (t.e?.isDirectory) await walk(t.e, ""); else if (t.f) out.push({ path: t.f.name, file: t.f }); }
    return out;
  })();
}
export const fromInput = (files: Iterable<File>): Incoming[] => [...files].map((f) => ({ path: (f as File & { webkitRelativePath?: string }).webkitRelativePath || f.name, file: f }));

/**
 * Copies incoming files into a folder. Taken names get a counter; nothing is replaced. If it stops half way, whatever
 * arrived completely stays, and `stopped` says why.
 */
export async function bringIn(list: Incoming[], vol: Volume, dir: string, o: OpOpts = {}): Promise<{ made: Ref[]; files: number; stopped?: Error }> {
  const taken = await vol.names(dir), tops = new Map<string, string>(), made: Ref[] = [];
  const total = list.reduce((a, x) => a + (x.file?.size ?? 0), 0) || 1;
  let done = 0, files = 0;
  try {
    for (const [i, x] of list.entries()) {
      check(o.signal);
      const parts = x.path.split("/").filter(Boolean).map(cleanName), first = parts[0]!;
      const isDir = parts.length > 1 || !x.file, key = isDir ? `d:${first}` : `f:${i}`;
      const fresh = !tops.has(key);
      if (fresh) { const n = freeName(first, taken, isDir); taken.add(n.toLowerCase()); tops.set(key, n); }
      const at = join(dir, tops.get(key)!, ...parts.slice(1));
      if (isDir) { await vol.mkdir(x.file ? join(dir, tops.get(key)!, ...parts.slice(1, -1)) : at); if (fresh) made.push({ vol, path: join(dir, tops.get(key)!), dir: true }); }
      if (!x.file) continue;
      await vol.write(at, x.file, { signal: o.signal, mtime: x.file.lastModified, onBytes: (n) => o.onProgress?.({ done: (done += n), total, name: x.file!.name }) });
      files++;
      if (!isDir) made.push({ vol, path: at, dir: false });
    }
  } catch (e) { return { made, files, stopped: e as Error }; }
  return { made, files };
}
