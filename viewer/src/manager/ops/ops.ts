import { baseOf, BIN_DIR, freeName, isInside, join, nameProblem, NOTES_FILE, parentOf } from "../vfs/paths";
import { aborted, check, CHUNK, isAbort, type Volume } from "../vfs/volume";
import { carryNote } from "./notes";

export interface Ref { vol: Volume; path: string; dir: boolean }
export type Conflict = "both" | "replace" | "skip";
export interface Progress { done: number; total: number; name?: string }
export interface OpOpts { signal?: AbortSignal; onProgress?(p: Progress): void }
export interface OpResult {
  /** What now exists because of this operation, top level only. */
  made: Ref[];
  skipped: string[];
  /** Things that went wrong without losing anything, in plain words. */
  warnings: string[];
  undo?: () => Promise<void>;
}

export interface TreeItem { path: string; rel: string; dir: boolean; size: number; mtime?: number }

/** Every file and folder below `path` (itself included), parents before children. */
export async function walk(vol: Volume, path: string, signal?: AbortSignal): Promise<TreeItem[]> {
  const st = await vol.stat(path);
  if (!st) throw new Error(`"${baseOf(path)}" is no longer there`);
  const out: TreeItem[] = [{ path, rel: "", dir: st.dir, size: st.size, mtime: st.mtime }];
  const go = async (p: string, rel: string) => {
    for (const e of await vol.list(p, true)) {
      check(signal);
      if (e.path === BIN_DIR) continue; // this place's own bin; one that belongs to a folder inside travels with it
      const r = join(rel, e.name);
      if (e.dir) { out.push({ path: e.path, rel: r, dir: true, size: 0 }); await go(e.path, r); }
      else { const f = await vol.file(e.path); out.push({ path: e.path, rel: r, dir: false, size: f.size, mtime: f.lastModified }); }
    }
  };
  if (st.dir) await go(path, "");
  return out;
}

async function sameBytes(a: File, b: File, signal?: AbortSignal): Promise<boolean> {
  if (a.size !== b.size) return false;
  for (let at = 0; at < a.size; at += CHUNK) {
    check(signal);
    const [x, y] = await Promise.all([a, b].map(async (f) => new Uint8Array(await f.slice(at, at + CHUNK).arrayBuffer())));
    if (x!.length !== y!.length) return false;
    for (let i = 0; i < x!.length; i++) if (x![i] !== y![i]) return false;
  }
  return true;
}

/** Everything done so far, so that an operation can be taken back in reverse order. */
class Journal {
  private steps: { what: "file" | "dir" | "moved" | "bin" | "rmdir"; vol: Volume; path: string; from?: string }[] = [];
  file(vol: Volume, path: string) { this.steps.push({ what: "file", vol, path }); }
  dir(vol: Volume, path: string) { this.steps.push({ what: "dir", vol, path }); }
  moved(vol: Volume, from: string, path: string) { this.steps.push({ what: "moved", vol, path, from }); }
  bin(vol: Volume, id: string) { this.steps.push({ what: "bin", vol, path: id }); }
  rmdir(vol: Volume, path: string) { this.steps.push({ what: "rmdir", vol, path }); }

  /** Returns the names it could not put back. Nothing is deleted except files this operation made itself. */
  async rollback(): Promise<string[]> {
    const stuck: string[] = [];
    for (const s of this.steps.reverse()) {
      try {
        if (s.what === "file") await s.vol.removeFile(s.path);
        else if (s.what === "dir") await s.vol.removeEmptyDir(s.path);
        else if (s.what === "moved") await s.vol.moveFile(s.path, s.from!);
        else if (s.what === "rmdir") await s.vol.mkdir(s.path);
        else await restore(s.vol, [s.path]);
      } catch { if (s.what !== "dir") stuck.push(baseOf(s.path)); }
    }
    this.steps = [];
    return stuck;
  }
}

async function guarded(j: Journal, run: () => Promise<OpResult>): Promise<OpResult> {
  try { return await run(); } catch (e) {
    const stuck = await j.rollback();
    if (stuck.length && !isAbort(e)) throw new Error(`${(e as Error).message}. Look for: ${stuck.join(", ")}`);
    throw e;
  }
}

/** Copies or moves `refs` into a folder. Existing files are never overwritten: "replace" sends the old one to the bin. */
export async function transfer(refs: Ref[], dest: { vol: Volume; path: string }, o: OpOpts & { move: boolean; conflict?: Conflict }): Promise<OpResult> {
  const { signal } = o;
  const vol = dest.vol;
  // A folder already covers what is selected inside it.
  const list = refs.filter((r) => !refs.some((x) => x !== r && x.vol === r.vol && x.dir && x.path !== r.path && isInside(r.path, x.path)));
  for (const r of list) if (r.vol === vol && r.dir && isInside(dest.path, r.path)) throw new Error(`"${baseOf(r.path)}" can't go inside itself`);
  const work = o.move ? list.filter((r) => !(r.vol === vol && parentOf(r.path) === dest.path)) : list;

  const trees = new Map<Ref, TreeItem[]>();
  let total = 0;
  for (const r of work) { const t = await walk(r.vol, r.path, signal); trees.set(r, t); total += t.reduce((a, x) => a + x.size, 0) || 1; }
  let done = 0;
  const tick = (n: number, name?: string) => { done += n; o.onProgress?.({ done, total, name }); };
  tick(0);

  const j = new Journal();
  const res: OpResult = { made: [], skipped: [], warnings: [] };
  const back: { from: Ref; to: string }[] = [];
  return guarded(j, async () => {
    const taken = await vol.names(dest.path);
    for (const r of work) {
      check(signal);
      const tree = trees.get(r)!;
      let name = baseOf(r.path);
      if (taken.has(name.toLowerCase())) {
        const same = r.vol === vol && parentOf(r.path) === dest.path;
        const mode: Conflict = same ? "both" : o.conflict ?? "both";
        if (mode === "skip") { res.skipped.push(name); tick(tree.reduce((a, x) => a + x.size, 0) || 1); continue; }
        if (mode === "replace") {
          const old = (await vol.list(dest.path)).find((e) => e.name.toLowerCase() === name.toLowerCase());
          if (old) j.bin(vol, await toBin(vol, old.path, signal));
        } else name = freeName(name, taken, r.dir);
      }
      taken.add(name.toLowerCase());
      const top = join(dest.path, name);
      const samePlace = r.vol === vol;
      for (const t of tree) {
        check(signal);
        const to = join(top, t.rel);
        if (t.dir) { await vol.mkdir(to); j.dir(vol, to); continue; }
        const onBytes = (n: number) => tick(n, baseOf(t.path));
        if (o.move && samePlace) { await vol.moveFile(t.path, to, { signal, onBytes }); j.moved(vol, t.path, to); }
        else {
          const f = await r.vol.file(t.path);
          await vol.write(to, f, { signal, onBytes, mtime: f.lastModified });
          j.file(vol, to);
          if (o.move && !(await sameBytes(f, await vol.file(to), signal))) throw new Error(`"${baseOf(t.path)}" did not copy correctly`);
        }
      }
      if (!tree.some((t) => t.size)) tick(1);
      res.made.push({ vol, path: top, dir: r.dir });
      back.push({ from: r, to: top });
      if (samePlace && o.move) for (const t of tree.filter((x) => x.dir).reverse()) { await vol.removeEmptyDir(t.path); j.rmdir(vol, t.path); }
    }
    // Between two places the originals go last, when every copy has been read back and compared.
    if (o.move) for (const { from } of back) {
      if (from.vol === vol) continue;
      const tree = trees.get(from)!;
      try {
        for (const t of tree.filter((x) => !x.dir)) await from.vol.removeFile(t.path);
        for (const t of tree.filter((x) => x.dir).reverse()) await from.vol.removeEmptyDir(t.path);
      } catch { res.warnings.push(`"${baseOf(from.path)}" was copied, but the original could not be removed`); }
    }
    for (const { from, to } of back) await carryNote(from.vol, from.path, vol, to, o.move);

    if (back.length) res.undo = o.move
      ? async () => { for (const b of [...back].reverse()) await putBack({ vol, path: b.to, dir: b.from.dir }, b.from); }
      : async () => { await remove(res.made); };
    return res;
  });
}

/** Moves one thing to an exact place, or to a free name beside it if something has taken its place meanwhile. */
async function putBack(now: Ref, was: Ref): Promise<void> {
  await was.vol.mkdir(parentOf(was.path));
  const tmpDest = { vol: was.vol, path: parentOf(was.path) };
  const r = await transfer([now], tmpDest, { move: true, conflict: "both" });
  const at = r.made[0];
  if (at && at.path !== was.path && !(await was.vol.stat(was.path))) await rename(at, baseOf(was.path));
}

export async function rename(r: Ref, newName: string, o: OpOpts = {}): Promise<OpResult> {
  const bad = nameProblem(newName);
  if (bad) throw new Error(bad);
  const old = baseOf(r.path), dir = parentOf(r.path);
  if (newName === old) return { made: [r], skipped: [], warnings: [] };
  const siblings = await r.vol.list(dir);
  if (siblings.some((e) => e.name.toLowerCase() === newName.toLowerCase() && e.name !== old)) throw new Error(`"${newName}" already exists`);
  // On Windows and macOS disks "a" and "A" are the same file, so a change of case goes through a third name.
  const onlyCase = newName.toLowerCase() === old.toLowerCase();
  const j = new Journal();
  const go = async (from: string, to: string) => {
    const tree = await walk(r.vol, from, o.signal);
    const total = tree.reduce((a, x) => a + x.size, 0) || 1;
    let done = 0;
    for (const t of tree) {
      check(o.signal);
      const dst = join(to, t.rel);
      if (t.dir) { await r.vol.mkdir(dst); j.dir(r.vol, dst); }
      else { await r.vol.moveFile(t.path, dst, { signal: o.signal, onBytes: (n) => o.onProgress?.({ done: (done += n), total, name: old }) }); j.moved(r.vol, t.path, dst); }
    }
    for (const t of tree.filter((x) => x.dir).reverse()) { await r.vol.removeEmptyDir(t.path); j.rmdir(r.vol, t.path); }
  };
  return guarded(j, async () => {
    const to = join(dir, newName);
    if (onlyCase) { const mid = join(dir, freeName(`${newName}.renaming`, new Set(siblings.map((e) => e.name.toLowerCase())))); await go(r.path, mid); await go(mid, to); }
    else await go(r.path, to);
    await carryNote(r.vol, r.path, r.vol, to, true);
    const made = { ...r, path: to };
    return { made: [made], skipped: [], warnings: [], undo: async () => { await rename(made, old); } };
  });
}

/** Renames many at once. Swaps and chains (a→b, b→c) work because everything passes through temporary names if needed. */
export async function renameMany(list: { ref: Ref; to: string }[], o: OpOpts = {}): Promise<OpResult> {
  const todo = list.filter((x) => baseOf(x.ref.path) !== x.to);
  const byDir = new Map<string, typeof todo>();
  for (const x of todo) { const k = `${x.ref.vol.id}:${parentOf(x.ref.path)}`; byDir.set(k, [...(byDir.get(k) ?? []), x]); }
  for (const g of byDir.values()) {
    const vol = g[0]!.ref.vol, dir = parentOf(g[0]!.ref.path);
    const leaving = new Set(g.map((x) => baseOf(x.ref.path).toLowerCase()));
    const names = await vol.names(dir);
    const next = new Set<string>();
    for (const x of g) {
      const bad = nameProblem(x.to), k = x.to.toLowerCase();
      if (bad) throw new Error(`${x.to}: ${bad}`);
      if (next.has(k) || (names.has(k) && !leaving.has(k))) throw new Error(`"${x.to}" would be there twice`);
      next.add(k);
    }
  }
  const undo: (() => Promise<void>)[] = [];
  const made: Ref[] = [];
  let n = 0;
  try {
    for (const g of byDir.values()) {
      const leaving = new Set(g.map((x) => baseOf(x.ref.path).toLowerCase()));
      const clash = g.some((x) => leaving.has(x.to.toLowerCase()) && x.to.toLowerCase() !== baseOf(x.ref.path).toLowerCase());
      let cur = g;
      if (clash) {
        cur = [];
        for (const [i, x] of g.entries()) {
          check(o.signal);
          const r = await rename(x.ref, `${baseOf(x.ref.path)}.${i}.renaming`);
          undo.push(r.undo!); cur.push({ ref: r.made[0]!, to: x.to });
        }
      }
      for (const x of cur) {
        check(o.signal);
        const r = await rename(x.ref, x.to);
        if (r.undo) undo.push(r.undo);
        made.push(r.made[0]!);
        o.onProgress?.({ done: ++n, total: todo.length, name: x.to });
      }
    }
  } catch (e) {
    for (const u of undo.reverse()) await u().catch(() => {});
    throw e;
  }
  return { made, skipped: [], warnings: [], undo: async () => { for (const u of [...undo].reverse()) await u(); } };
}

// ------------------------------------------------------------------ recycle bin

export interface BinItem { id: string; name: string; from: string; dir: boolean; at: number }
let binSeq = 0;

/** Moves one thing into the place's own bin and returns its id. */
async function toBin(vol: Volume, path: string, signal?: AbortSignal): Promise<string> {
  const st = await vol.stat(path);
  if (!st) throw new Error(`"${baseOf(path)}" is no longer there`);
  const id = `${Date.now().toString(36)}-${(binSeq++).toString(36)}${Math.random().toString(36).slice(2, 6)}`;
  const box = join(BIN_DIR, id);
  const info: BinItem = { id, name: baseOf(path), from: path, dir: st.dir, at: Date.now() };
  await vol.write(await ensure(vol, box, "info.json"), new Blob([JSON.stringify(info)]));
  const j = new Journal();
  try {
    const tree = await walk(vol, path, signal);
    for (const t of tree) {
      check(signal);
      const to = join(box, "item", t.rel);
      if (t.dir) { await vol.mkdir(to); j.dir(vol, to); } else { await vol.moveFile(t.path, to, { signal }); j.moved(vol, t.path, to); }
    }
    for (const t of tree.filter((x) => x.dir).reverse()) { await vol.removeEmptyDir(t.path); j.rmdir(vol, t.path); }
  } catch (e) {
    await j.rollback();
    if (!(await vol.stat(join(box, "item")))) await vol.removeTree(box).catch(() => {});
    throw e;
  }
  return id;
}
async function ensure(vol: Volume, dir: string, name: string): Promise<string> { await vol.mkdir(dir); return join(dir, name); }

export async function remove(refs: Ref[], o: OpOpts = {}): Promise<OpResult> {
  const list = refs.filter((r) => !refs.some((x) => x !== r && x.vol === r.vol && x.dir && x.path !== r.path && isInside(r.path, x.path)));
  const ids: { vol: Volume; id: string }[] = [];
  const undo = async () => { for (const x of [...ids].reverse()) await restore(x.vol, [x.id]); };
  try {
    for (const [i, r] of list.entries()) {
      check(o.signal);
      ids.push({ vol: r.vol, id: await toBin(r.vol, r.path, o.signal) });
      o.onProgress?.({ done: i + 1, total: list.length, name: baseOf(r.path) });
    }
  } catch (e) { await undo(); throw e; }
  return { made: [], skipped: [], warnings: [], undo };
}

export async function binItems(vol: Volume): Promise<BinItem[]> {
  if (!(await vol.stat(BIN_DIR))) return [];
  const out: BinItem[] = [];
  for (const b of await vol.list(BIN_DIR)) {
    if (!b.dir) continue;
    try {
      const i = JSON.parse(await (await vol.file(join(b.path, "info.json"))).text()) as BinItem;
      if (await vol.stat(join(b.path, "item"))) out.push({ ...i, id: b.name });
    } catch { if (await vol.stat(join(b.path, "item"))) out.push({ id: b.name, name: b.name, from: b.name, dir: false, at: 0 }); }
  }
  return out.sort((a, b) => b.at - a.at);
}

/** Puts things back where they were. A taken name gets a counter; nothing is replaced. */
export async function restore(vol: Volume, ids: string[], o: OpOpts = {}): Promise<OpResult> {
  const made: Ref[] = [];
  for (const [n, id] of ids.entries()) {
    check(o.signal);
    const box = join(BIN_DIR, id);
    const info = JSON.parse(await (await vol.file(join(box, "info.json"))).text()) as BinItem;
    let dir = parentOf(info.from);
    try { await vol.mkdir(dir); } catch { dir = ""; }
    const to = join(dir, freeName(baseOf(info.from), await vol.names(dir), info.dir));
    const j = new Journal();
    try {
      const tree = await walk(vol, join(box, "item"), o.signal);
      for (const t of tree) {
        const dst = join(to, t.rel);
        if (t.dir) { await vol.mkdir(dst); j.dir(vol, dst); } else { await vol.moveFile(t.path, dst, { signal: o.signal }); j.moved(vol, t.path, dst); }
      }
    } catch (e) { await j.rollback(); throw e; }
    await vol.removeTree(box);
    made.push({ vol, path: to, dir: info.dir });
    o.onProgress?.({ done: n + 1, total: ids.length, name: info.name });
  }
  return { made, skipped: [], warnings: [] };
}

/** Permanent. */
export async function shred(vol: Volume, ids: string[], o: OpOpts = {}): Promise<void> {
  for (const [n, id] of ids.entries()) {
    if (o.signal?.aborted) throw aborted();
    if (!/^[\w-]+$/.test(id)) throw new Error("Not a bin item");
    await vol.removeTree(join(BIN_DIR, id));
    o.onProgress?.({ done: n + 1, total: ids.length });
  }
}

/** Files that travel in archives and downloads: everything but Fylz's own bookkeeping. */
export async function packable(refs: Ref[], signal?: AbortSignal): Promise<{ path: string; name: string; vol: Volume; dir: boolean; size: number; mtime?: number }[]> {
  const out: { path: string; name: string; vol: Volume; dir: boolean; size: number; mtime?: number }[] = [];
  const taken = new Set<string>();
  for (const r of refs) {
    const top = freeName(baseOf(r.path) || r.vol.name, taken, r.dir);
    taken.add(top.toLowerCase());
    for (const t of await walk(r.vol, r.path, signal)) {
      if (baseOf(t.path) === NOTES_FILE || t.rel.split("/").includes(BIN_DIR)) continue;
      out.push({ path: t.path, name: join(top, t.rel), vol: r.vol, dir: t.dir, size: t.size, mtime: t.mtime });
    }
  }
  return out;
}
