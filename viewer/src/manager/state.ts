import type { Session } from "../core/session";
import type { FileSource } from "../core/types";
import { createStore } from "../lib/store";
import { formatBytes } from "../lib/format";
import type { Family, Opts, Source, Target } from "./convert";
import { kindOfName, type Kind } from "./kinds";
import type { Planned } from "./ops/bulk";
import { readNotes, setNote, type Note } from "./ops/notes";
import { binItems, packable, remove, rename, renameMany, restore, shred, transfer, type BinItem, type Conflict, type OpOpts, type OpResult, type Progress, type Ref } from "./ops/ops";
import { allowed, bringIn, forgetFolder, openShelf, pickFolder, savedFolders, type FolderPlace, type Incoming } from "./places";
import { isQuery, NO_QUERY, search, type Query } from "./search";
import { kv, prefs } from "./store";
import { forgetPeeks, tidyThumbs } from "./thumbs";
import { baseOf, cleanName, freeName, isInside, join, nameProblem, parentOf } from "./vfs/paths";
import { isAbort, Volume, type Entry } from "./vfs/volume";

/** "" is home, "bin" the recycle bin, anything else a place. */
export interface Loc { vol: string; path: string }
export interface Place { id: string; name: string; vol?: Volume; saved?: FolderPlace }
export interface Recent { vol: string; path: string; at: number }
export type Sort = "name" | "date" | "size" | "kind";
export interface View { stop: number; sort: Sort; up: boolean }
export interface Job { id: number; label: string; progress?: Progress; cancel(): void }
export interface Toast { id: number; text: string; bad?: boolean; undo?: () => Promise<void>; go?: { label: string; run(): void } }
export interface BinRow extends BinItem { vol: Volume }

export type SheetSpec =
  | { t: "add" } | { t: "view" } | { t: "about" } | { t: "tray" }
  | { t: "menu"; refs: Ref[]; at?: { x: number; y: number }; key?: string }
  | { t: "name"; what: "folder" | "text" }
  | { t: "rename"; ref: Ref } | { t: "bulk"; refs: Ref[] }
  | { t: "clash"; names: string[]; total: number; answer(c: Conflict | null): void }
  | { t: "zip"; refs: Ref[]; lock: boolean }
  | { t: "password"; name: string; wrong: boolean; answer(p: string | null): void }
  | { t: "convert"; refs: Ref[] }
  | { t: "note"; ref: Ref }
  | { t: "shred"; items: BinRow[] }
  | { t: "place"; place: Place; at: { x: number; y: number } };

export interface State {
  ready: boolean;
  places: Place[];
  tabs: Loc[]; tab: number;
  entries: Entry[] | null; hits: Entry[] | null; searching: boolean; trouble: string | null;
  notes: Record<string, Note>;
  query: Query; view: View;
  sel: Map<string, Ref>; anchor: string | null;
  bin: BinRow[];
  recents: Recent[];
  jobs: Job[]; toasts: Toast[];
  sheet: SheetSpec | null;
  theme: "auto" | "light" | "dark";
  usage: { used: number; quota: number } | null;
  /** Grows with every change on disk, so that folder icons look again. */
  tick: number;
}

export const refKey = (r: { vol: Volume; path: string }) => `${r.vol.id}|${r.path}`;
export const STOPS = 6;
const ORDER: Record<Kind, number> = { image: 0, video: 1, audio: 2, doc: 3, sheet: 4, model: 5, archive: 6, code: 7, font: 8, other: 9 };
const names = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });

export function sorted(list: Entry[], v: View): Entry[] {
  const by: Record<Sort, (a: Entry, b: Entry) => number> = {
    name: (a, b) => names.compare(a.name, b.name),
    date: (a, b) => (b.mtime ?? 0) - (a.mtime ?? 0),
    size: (a, b) => (b.size ?? 0) - (a.size ?? 0),
    kind: (a, b) => ORDER[kindOfName(a.name)] - ORDER[kindOfName(b.name)] || names.compare(a.name.slice(a.name.lastIndexOf(".")), b.name.slice(b.name.lastIndexOf("."))),
  };
  return [...list].sort((a, b) => (a.dir !== b.dir ? (a.dir ? -1 : 1) : (v.up ? -1 : 1) * by[v.sort](a, b) || names.compare(a.name, b.name)));
}

/** A file in a place, read afresh each time, so that it stays readable after it has been saved over. */
class PlacedFile implements FileSource {
  size: number; lastModified?: number; mimeHint?: string;
  constructor(readonly vol: Volume, readonly path: string, readonly name: string, f: File) { this.size = f.size; this.lastModified = f.lastModified; this.mimeHint = f.type || undefined; }
  private f() { return this.vol.file(this.path); }
  async read(o: number, n: number) { const f = await this.f(); return new Uint8Array(await f.slice(Math.max(0, o), Math.max(0, Math.min(o + n, f.size))).arrayBuffer()); }
  async blob() { return this.f(); }
  stream(): ReadableStream<Uint8Array> {
    let r: ReadableStreamDefaultReader<Uint8Array> | undefined;
    return new ReadableStream({ pull: async (c) => { r ??= (await this.f()).stream().getReader() as ReadableStreamDefaultReader<Uint8Array>; const { done, value } = await r.read(); if (done) c.close(); else c.enqueue(value); }, cancel: (x) => r?.cancel(x) });
  }
}

let ids = 1;
export class Manager {
  readonly store = createStore<State>({
    ready: false, places: [], tabs: prefs.get<Loc[]>("tabs", [{ vol: "", path: "" }]), tab: 0, entries: null, hits: null, searching: false, trouble: null, notes: {},
    query: NO_QUERY, view: { stop: 3, sort: "name", up: false }, sel: new Map(), anchor: null, bin: [], recents: [], jobs: [], toasts: [], sheet: null,
    theme: prefs.get("theme", "auto"), usage: null, tick: 0,
  });
  private undos: (() => Promise<void>)[] = [];
  private loading: AbortController | null = null;
  private finding: AbortController | null = null;
  /** What is being dragged inside Fylz. */
  drag: Ref[] | null = null;

  constructor(readonly session: Session) {}
  get s(): State { return this.store.get(); }
  get loc(): Loc { return this.s.tabs[this.s.tab] ?? { vol: "", path: "" }; }
  vol(id: string): Volume | undefined { return this.s.places.find((p) => p.id === id)?.vol; }
  get here(): { vol: Volume; path: string } | null { const v = this.vol(this.loc.vol); return v ? { vol: v, path: this.loc.path } : null; }
  /** Where new things go: the open folder, or the shelf. */
  get target(): { vol: Volume; path: string } { return this.here ?? { vol: this.vol("shelf")!, path: "" }; }
  get selected(): Ref[] { return [...this.s.sel.values()]; }

  async start(): Promise<void> {
    const { vol: shelf, stuck } = await openShelf();
    if (stuck) this.say("The browser isn't answering, so the shelf is empty for now. Reload to try again", true);
    const places: Place[] = [{ id: "shelf", name: "Shelf", vol: shelf }];
    for (const f of await savedFolders().catch((): FolderPlace[] => [])) places.push({ id: f.id, name: f.name, saved: f, vol: (await allowed(f.handle, false)) ? new Volume(f.id, f.name, "folder", f.handle) : undefined });
    const tabs = this.s.tabs.filter((t) => t.vol === "" || t.vol === "bin" || places.some((p) => p.id === t.vol && p.vol));
    this.store.set({ ready: true, places, tabs: tabs.length ? tabs : [{ vol: "", path: "" }], tab: Math.min(prefs.get("tab", 0), Math.max(0, tabs.length - 1)), recents: (await kv.get<Recent[]>("recent", "list")) ?? [] });
    history.replaceState({ fz: this.loc }, "");
    window.addEventListener("popstate", (e: PopStateEvent) => this.onPop(e.state as { fz?: Loc; file?: boolean } | null));
    // Another program may have changed an open folder while Fylz was in the background.
    addEventListener("focus", () => { if (this.here?.vol.kind === "folder" && !this.s.jobs.length) void this.refresh(true); });
    void tidyThumbs().catch(() => {});
    await this.refresh();
  }

  // ---------------------------------------------------------------- getting around

  private viewFor(l: Loc): View {
    const d: View = { stop: innerWidth < 700 ? 3 : 4, sort: "name", up: false };
    return { ...prefs.get("view", d), ...prefs.get<Record<string, Partial<View>>>("views", {})[`${l.vol}|${l.path}`] };
  }
  setView(v: Partial<View>) {
    const view = { ...this.s.view, ...v };
    this.store.set({ view });
    const all = prefs.get<Record<string, View>>("views", {}), k = `${this.loc.vol}|${this.loc.path}`;
    delete all[k]; all[k] = view;
    prefs.set("views", Object.fromEntries(Object.entries(all).slice(-200)));
    if (v.stop !== undefined) prefs.set("view", { ...prefs.get("view", view), stop: v.stop });
  }
  zoom(by: number) { const stop = Math.max(0, Math.min(STOPS - 1, this.s.view.stop + by)); if (stop !== this.s.view.stop) this.setView({ stop }); }

  go(l: Loc, push = true): void {
    const tabs = this.s.tabs.map((t, i) => (i === this.s.tab ? l : t));
    this.show(tabs, this.s.tab);
    if (push) history.pushState({ fz: l }, "");
  }
  private show(tabs: Loc[], tab: number) {
    this.finding?.abort();
    this.store.set({ tabs, tab, entries: null, hits: null, searching: false, trouble: null, query: NO_QUERY, anchor: null, view: this.viewFor(tabs[tab]!), notes: {} });
    prefs.set("tabs", tabs); prefs.set("tab", tab);
    void this.refresh();
  }
  newTab(l: Loc = { vol: "", path: "" }) { const tabs = [...this.s.tabs, l]; this.show(tabs, tabs.length - 1); history.pushState({ fz: l }, ""); }
  useTab(i: number) { if (i !== this.s.tab && this.s.tabs[i]) { this.show(this.s.tabs, i); history.pushState({ fz: this.loc }, ""); } }
  closeTab(i: number) {
    const tabs = this.s.tabs.filter((_, k) => k !== i);
    if (!tabs.length) tabs.push({ vol: "", path: "" });
    this.show(tabs, Math.min(this.s.tab > i ? this.s.tab - 1 : this.s.tab, tabs.length - 1));
  }
  up() { const l = this.loc; if (l.vol && l.path) this.go({ vol: l.vol, path: parentOf(l.path) }); else if (l.vol) this.go({ vol: "", path: "" }); }

  private onPop(st: { fz?: Loc; file?: boolean } | null) {
    if (this.s.sheet) { this.closeSheet(); history.pushState({ fz: this.loc, file: this.session.state.status !== "idle" }, ""); return; }
    if (this.session.state.status !== "idle") {
      void this.session.close().then((ok) => { if (!ok) history.pushState({ fz: this.loc, file: true }, ""); else void this.refresh(true); });
      return;
    }
    if (st?.fz && (st.fz.vol === "" || st.fz.vol === "bin" || this.vol(st.fz.vol))) this.go(st.fz, false);
  }
  /** The viewer was closed with its own button: take its step out of the history too. */
  viewerClosed() { if ((history.state as { file?: boolean } | null)?.file) history.back(); else void this.refresh(true); }

  async openPlace(p: Place): Promise<void> {
    if (!p.vol && p.saved) {
      if (!(await allowed(p.saved.handle, true))) { this.say("The browser didn't allow it", true); return; }
      const vol = new Volume(p.id, p.name, "folder", p.saved.handle);
      this.store.set({ places: this.s.places.map((x) => (x.id === p.id ? { ...x, vol } : x)) });
    }
    this.go({ vol: p.id, path: "" });
  }
  async addFolder(): Promise<void> {
    try {
      const known = this.s.places.flatMap((p) => (p.saved ? [p.saved] : [])), f = await pickFolder(known);
      if (!f) return;
      const vol = new Volume(f.id, f.name, "folder", f.handle);
      this.store.set({ places: [this.s.places[0]!, { id: f.id, name: f.name, saved: f, vol }, ...this.s.places.slice(1).filter((p) => p.id !== f.id)], sheet: null });
      this.go({ vol: f.id, path: "" });
    } catch (e) { this.fail(e); }
  }
  async forgetPlace(id: string): Promise<void> {
    await forgetFolder(id);
    this.store.set({ places: this.s.places.filter((p) => p.id !== id), sel: new Map([...this.s.sel].filter(([, r]) => r.vol.id !== id)), recents: this.s.recents.filter((r) => r.vol !== id), sheet: null });
  }

  /** Reads the open folder again. Sizes and dates follow in batches, because each one means opening a file. */
  async refresh(quiet = false): Promise<void> {
    this.loading?.abort();
    const ac = (this.loading = new AbortController()), l = this.loc;
    forgetPeeks();
    void navigator.storage?.estimate?.().then((q) => this.store.set({ usage: q.quota ? { used: q.usage ?? 0, quota: q.quota } : null })).catch(() => {});
    const bin: BinRow[] = [];
    for (const p of this.s.places) if (p.vol) for (const b of await binItems(p.vol).catch(() => [])) bin.push({ ...b, vol: p.vol });
    if (ac.signal.aborted) return;
    this.store.set({ bin: bin.sort((a, b) => b.at - a.at), tick: this.s.tick + 1 });
    const h = this.here;
    if (!h) { this.store.set({ entries: [] }); return; }
    try {
      const list = await h.vol.list(h.path), old = new Map((quiet ? this.s.entries ?? [] : []).map((e) => [e.path, e]));
      if (ac.signal.aborted) return;
      for (const e of list) { const o = old.get(e.path); if (o && !e.dir) { e.size = o.size; e.mtime = o.mtime; } }
      this.store.set({ entries: list, notes: await readNotes(h.vol, h.path), trouble: null });
      const files = list.filter((e) => !e.dir);
      for (let i = 0; i < files.length; i += 60) {
        await Promise.all(files.slice(i, i + 60).map(async (e) => { const st = await h.vol.stat(e.path).catch(() => null); e.size = st?.size ?? 0; e.mtime = st?.mtime; }));
        if (ac.signal.aborted) return;
        this.store.set({ entries: [...list] });
      }
      if (isQuery(this.s.query)) this.find(this.s.query);
    } catch (e) {
      if (ac.signal.aborted) return;
      this.store.set({ entries: [], trouble: (e as Error).name === "NotFoundError" ? "This folder is no longer there" : (e as Error).name === "NotAllowedError" ? "The browser no longer allows this folder" : (e as Error).message });
    }
    void l;
  }

  find(q: Query): void {
    this.finding?.abort();
    this.store.set({ query: q });
    const h = this.here;
    if (!h || !isQuery(q)) { this.store.set({ hits: null, searching: false }); return; }
    const ac = (this.finding = new AbortController()), got: Entry[] = [];
    this.store.set({ searching: true });
    let shown = false;
    const show = () => { if (!ac.signal.aborted) { shown = true; this.store.set({ hits: [...got] }); } };
    let t = 0;
    void search(h.vol, h.path, q, (e) => { got.push(...e); if (!t) t = window.setTimeout(() => { t = 0; show(); }, shown ? 150 : 30); }, ac.signal)
      .then(async () => {
        clearTimeout(t);
        for (const e of got) if (!e.dir && e.size === undefined && got.length < 400) { const s = await h.vol.stat(e.path).catch(() => null); e.size = s?.size; e.mtime = s?.mtime; if (ac.signal.aborted) return; }
        show();
      })
      .finally(() => { if (!ac.signal.aborted) this.store.set({ searching: false }); });
  }

  // ---------------------------------------------------------------- choosing

  toggle(r: Ref, on?: boolean) {
    const sel = new Map(this.s.sel), k = refKey(r);
    if (on ?? !sel.has(k)) sel.set(k, r); else sel.delete(k);
    this.store.set({ sel, anchor: r.path });
  }
  choose(list: Ref[], keep = true) { const sel = new Map(keep ? this.s.sel : []); for (const r of list) sel.set(refKey(r), r); this.store.set({ sel }); }
  clearSel() { if (this.s.sel.size) this.store.set({ sel: new Map(), anchor: null }); }
  open(sheet: SheetSpec) { this.store.set({ sheet }); }
  closeSheet() {
    const s = this.s.sheet;
    this.store.set({ sheet: null });
    if (s?.t === "clash" || s?.t === "password") s.answer(null as never);
  }

  // ---------------------------------------------------------------- telling

  say(text: string, bad = false, x: Partial<Toast> = {}) {
    const t: Toast = { id: ids++, text, bad, ...x };
    this.store.set({ toasts: [...this.s.toasts.slice(-1), t] });
    setTimeout(() => this.store.set({ toasts: this.s.toasts.filter((y) => y.id !== t.id) }), bad ? 9000 : t.undo || t.go ? 8000 : 4000);
  }
  fail(e: unknown) {
    if (isAbort(e)) return;
    const n = (e as Error)?.name, m = (e as Error)?.message || String(e);
    this.say(n === "QuotaExceededError" ? "There isn't enough room. Nothing was changed" : n === "NotAllowedError" ? "The browser didn't allow that. Nothing was changed" : m[0]!.toUpperCase() + m.slice(1), true);
  }
  setTheme(theme: State["theme"]) {
    prefs.set("theme", theme);
    this.store.set({ theme });
    this.session.setTheme(theme === "auto" ? (matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light") : theme);
  }

  /** Runs one operation with progress and cancel, then refreshes. */
  private async job<T>(label: string, f: (o: OpOpts & { signal: AbortSignal }) => Promise<T>): Promise<T | undefined> {
    const ac = new AbortController(), id = ids++;
    let last = 0;
    this.store.set({ jobs: [...this.s.jobs, { id, label, cancel: () => ac.abort() }], sheet: null });
    try {
      return await f({ signal: ac.signal, onProgress: (p) => { const now = performance.now(); if (now - last < 80 && p.done < p.total) return; last = now; this.store.set({ jobs: this.s.jobs.map((j) => (j.id === id ? { ...j, progress: p } : j)) }); } });
    } catch (e) {
      if (isAbort(e)) this.say("Stopped. Everything is as it was"); else this.fail(e);
      return undefined;
    } finally {
      this.store.set({ jobs: this.s.jobs.filter((j) => j.id !== id) });
      await this.refresh(true);
    }
  }
  private done(text: string, undo?: () => Promise<void>, go?: Toast["go"]) {
    if (undo) this.undos = [...this.undos.slice(-19), undo];
    this.store.set({ toasts: this.s.toasts.filter((t) => t.bad) }); // only the last step offers Undo; Ctrl Z reaches the ones before
    this.say(text, false, { undo, go });
  }
  async undo(f = this.undos[this.undos.length - 1]): Promise<void> {
    if (!f) return;
    this.undos = this.undos.filter((u) => u !== f);
    this.store.set({ toasts: this.s.toasts.filter((t) => t.undo !== f) });
    await this.job("Undoing", async () => { await f(); this.say("Undone"); });
  }
  private n(k: number, one = "item", many = "items") { return `${k.toLocaleString()} ${k === 1 ? one : many}`; }
  private reveal(refs: Ref[]) { const r = refs[0]; if (r) this.store.set({ anchor: r.path }); }
  private async remember(vol: Volume, path: string) {
    if (vol.kind === "memory") return;
    const recents = [{ vol: vol.id, path, at: Date.now() }, ...this.s.recents.filter((r) => r.vol !== vol.id || r.path !== path)].slice(0, 24);
    this.store.set({ recents });
    await kv.set("recent", "list", recents);
  }

  // ---------------------------------------------------------------- doing

  async openFile(vol: Volume, path: string): Promise<void> {
    try {
      const f = await vol.file(path), name = baseOf(path), src = new PlacedFile(vol, path, name, f);
      const fsHandle = { name, createWritable: async () => { let b = new Blob([]); return { write: async (x: Blob) => { b = x; }, close: async () => { await vol.overwrite(path, b); src.size = b.size; } }; } };
      if (/\.zip$/i.test(name)) {
        // The viewer can't look into locked files, so ask for the password straight away.
        const { readZip } = await import("./zip/read"), { blobReader } = await import("./zip/flate");
        if ((await readZip(blobReader(f)).catch(() => null))?.some((e) => e.locked)) return void this.unzip({ vol, path, dir: false });
      }
      if (this.session.state.status === "idle") history.pushState({ fz: this.loc, file: true }, "");
      await this.session.open(src, { fsHandle });
      void this.remember(vol, path);
    } catch (e) { this.fail((e as Error).name === "NotFoundError" ? new Error(`"${baseOf(path)}" is no longer there`) : e); }
  }

  async receive(incoming: Incoming[] | Promise<Incoming[]>, to = this.target): Promise<void> {
    await this.job("Adding", async (o) => {
      const list = await incoming;
      if (!list.length) return;
      if (to.vol.kind === "shelf") void navigator.storage.persist?.().catch(() => {});
      const r = await bringIn(list, to.vol, to.path, o);
      for (const m of r.made.filter((x) => !x.dir).slice(0, 8).reverse()) void this.remember(m.vol, m.path);
      this.reveal(r.made);
      if (r.stopped) this.say(`${this.n(r.files, "file")} of ${list.filter((x) => x.file).length} added. ${r.stopped.name === "QuotaExceededError" ? "The browser has no more room" : isAbort(r.stopped) ? "Stopped" : r.stopped.message}`, true);
      else {
        const only = r.made.length === 1 && !r.made[0]!.dir ? r.made[0]! : null;
        this.done(only ? `Added ${baseOf(only.path)}` : `Added ${this.n(r.files, "file", "files")}`, async () => { await remove(r.made); }, only ? { label: "Open", run: () => void this.openFile(only.vol, only.path) } : undefined);
      }
    });
  }

  async create(what: "folder" | "text", name: string): Promise<void> {
    const t = this.target, bad = nameProblem(name);
    if (bad) return this.fail(new Error(bad));
    const full = what === "text" && !/\.[a-z0-9]+$/i.test(name) ? `${name}.txt` : name;
    await this.job("Creating", async () => {
      const n = freeName(full, await t.vol.names(t.path), what === "folder"), path = join(t.path, n);
      if (what === "folder") await t.vol.mkdir(path); else await t.vol.write(path, new Blob([""], { type: "text/plain" }));
      this.reveal([{ vol: t.vol, path, dir: what === "folder" }]);
      this.done(`Created ${n}`, async () => { await remove([{ vol: t.vol, path, dir: what === "folder" }]); });
      if (what === "text") { await this.openFile(t.vol, path); await this.session.setEditMode(true); }
    });
  }

  async rename(r: Ref, name: string): Promise<void> {
    await this.job("Renaming", async (o) => { const x = await rename(r, name.trim(), o); this.dropSel([r]); this.reveal(x.made); if (x.undo) this.done(`Renamed to ${baseOf(x.made[0]!.path)}`, x.undo); });
  }
  async renameAll(refs: Ref[], p: Planned[]): Promise<void> {
    await this.job("Renaming", async (o) => { const x = await renameMany(refs.map((ref, i) => ({ ref, to: p[i]!.to })), o); this.dropSel(refs); this.done(`Renamed ${this.n(x.made.length)}`, x.undo); });
  }
  private dropSel(refs: Ref[]) {
    const sel = new Map([...this.s.sel].filter(([, r]) => !refs.some((x) => x.vol === r.vol && isInside(r.path, x.path))));
    this.store.set({ sel });
  }

  /** Names already taken in the target, asked about once for the whole lot. */
  private async clash(refs: Ref[], to: { vol: Volume; path: string }): Promise<Conflict | null> {
    const taken = await to.vol.names(to.path);
    const hit = refs.filter((r) => !(r.vol === to.vol && parentOf(r.path) === to.path) && taken.has(baseOf(r.path).toLowerCase())).map((r) => baseOf(r.path));
    if (!hit.length) return "both";
    return new Promise((answer) => this.open({ t: "clash", names: hit, total: refs.length, answer: (c) => { this.store.set({ sheet: null }); answer(c); } }));
  }
  async put(refs: Ref[], to: { vol: Volume; path: string }, move: boolean): Promise<void> {
    const conflict = await this.clash(refs, to);
    if (!conflict) return;
    await this.job(move ? "Moving" : "Copying", async (o) => {
      const r: OpResult = await transfer(refs, to, { ...o, move, conflict });
      this.store.set({ sel: new Map() });
      this.reveal(r.made);
      const where = to.path ? baseOf(to.path) : to.vol.name;
      if (!r.made.length) this.say(r.skipped.length ? `Skipped ${this.n(r.skipped.length)}` : "Already there");
      else this.done(`${move ? "Moved" : "Copied"} ${this.n(r.made.length)} to ${where}${r.skipped.length ? `, skipped ${r.skipped.length}` : ""}`, r.undo);
      for (const w of r.warnings) this.say(w, true);
    });
  }
  async duplicate(refs: Ref[]): Promise<void> {
    await this.job("Duplicating", async (o) => {
      const undo: (() => Promise<void>)[] = [];
      for (const r of refs) { const x = await transfer([r], { vol: r.vol, path: parentOf(r.path) }, { ...o, move: false }); if (x.undo) undo.push(x.undo); this.reveal(x.made); }
      this.done(`Duplicated ${this.n(refs.length)}`, async () => { for (const u of undo) await u(); });
    });
  }
  async remove(refs: Ref[]): Promise<void> {
    if (!refs.length) return;
    await this.job("Deleting", async (o) => { const r = await remove(refs, o); this.dropSel(refs); this.done(refs.length === 1 ? `Deleted ${baseOf(refs[0]!.path)}` : `Deleted ${this.n(refs.length)}`, r.undo); });
  }
  async restore(items: BinRow[]): Promise<void> {
    await this.job("Restoring", async (o) => { for (const i of items) await restore(i.vol, [i.id], o); this.say(`Put back ${items.length === 1 ? items[0]!.name : this.n(items.length)}`); });
  }
  async shred(items: BinRow[]): Promise<void> {
    await this.job("Shredding", async (o) => { for (const i of items) await shred(i.vol, [i.id], o); this.say(`Shredded ${this.n(items.length)}`); });
  }

  private home(refs: Ref[]): { vol: Volume; path: string } { const r = refs[0]!; return this.here && this.s.sel.size ? this.here : { vol: r.vol, path: parentOf(r.path) }; }

  async zip(refs: Ref[], name: string, kind: "zip" | "tar.gz", password: string, dropOriginals: boolean): Promise<void> {
    const to = this.home(refs);
    await this.job(password ? "Locking" : "Compressing", async (o) => {
      const { writeZip, writeTarGz } = await import("./zip/write");
      const list = await packable(refs, o.signal);
      const items = list.map((x) => ({ name: x.name, dir: x.dir, size: x.size, mtime: x.mtime, open: () => x.vol.file(x.path) as Promise<Blob> }));
      const file = freeName(cleanName(`${name}.${kind}`), await to.vol.names(to.path)), path = join(to.path, file);
      const opts = { signal: o.signal, password: password || undefined, onProgress: (done: number, total: number, n: string) => o.onProgress?.({ done, total, name: n }) };
      const size = await to.vol.write(path, (sink) => (kind === "zip" ? writeZip : writeTarGz)(items, sink, opts), { signal: o.signal });
      const undo: (() => Promise<void>)[] = [async () => { await remove([{ vol: to.vol, path, dir: false }]); }];
      if (dropOriginals) {
        // Read the whole archive back before the originals go to the bin.
        const { openAny } = await import("./zip/extract"), a = await openAny(await to.vol.file(path), o.signal);
        let n = 0;
        for (const e of a.entries) if (!e.dir) { for await (const c of e.read(password || undefined)) { void c; if (o.signal.aborted) break; } n++; }
        if (n !== items.filter((i) => !i.dir).length) throw new Error("The archive did not read back correctly. The originals were left alone");
        const r = await remove(refs, o);
        if (r.undo) undo.push(r.undo);
      }
      this.store.set({ sel: new Map() });
      this.reveal([{ vol: to.vol, path, dir: false }]);
      this.done(`Made ${file}, ${formatBytes(size)}`, async () => { for (const u of undo.reverse()) await u(); });
    });
  }

  async unzip(r: Ref): Promise<void> {
    const to = { vol: r.vol, path: parentOf(r.path) };
    let password: string | undefined, wrong = false;
    for (;;) {
      let again = false;
      await this.job("Unpacking", async (o) => {
        const { extractTo } = await import("./zip/extract");
        try {
          const x = await extractTo({ vol: r.vol, path: r.path }, to, { ...o, password });
          this.reveal([x.made]);
          this.done(`Unpacked to ${baseOf(x.made.path)}`, async () => { await remove([x.made]); }, { label: "Open", run: () => (x.made.dir ? this.go({ vol: to.vol.id, path: x.made.path }) : void this.openFile(to.vol, x.made.path)) });
          if (x.refused.length) this.say(`Left out ${this.n(x.refused.length)} that pointed outside the archive`, true);
        } catch (e) { if ((e as Error).name !== "PasswordError") throw e; again = true; wrong = !!password; }
      });
      if (!again) return;
      const p = await new Promise<string | null>((answer) => this.open({ t: "password", name: baseOf(r.path), wrong, answer: (v) => { this.store.set({ sheet: null }); answer(v); } }));
      if (!p) return;
      password = p;
    }
  }

  async convert(refs: Ref[], work: { family: Family; target: Target }[], opts: Omit<Opts, "signal" | "onStep">): Promise<void> {
    const to = this.home(refs);
    await this.job("Converting", async (o) => {
      const { convert, familyOf } = await import("./convert");
      const made: Ref[] = [];
      try {
        for (const { family, target } of work) {
          const files: Source[] = [];
          for (const r of refs) if (!r.dir && familyOf(baseOf(r.path)) === family) files.push({ name: baseOf(r.path), file: await r.vol.file(r.path) });
          const out = await convert(family, files, target, { ...opts, signal: o.signal, onStep: (done, total, name) => o.onProgress?.({ done, total, name }) });
          const dirs = new Map<string, string>();
          for (const x of out) {
            let dir = to.path;
            if (x.folder) {
              if (!dirs.has(x.folder)) { const d = join(to.path, freeName(cleanName(x.folder), await to.vol.names(to.path), true)); await to.vol.mkdir(d); dirs.set(x.folder, d); made.push({ vol: to.vol, path: d, dir: true }); }
              dir = dirs.get(x.folder)!;
            }
            const path = join(dir, freeName(cleanName(x.name), await to.vol.names(dir)));
            await to.vol.write(path, x.data, { signal: o.signal });
            if (!x.folder) made.push({ vol: to.vol, path, dir: false });
          }
        }
      } catch (e) { for (const m of made) await (m.dir ? m.vol.removeTree(m.path) : m.vol.removeFile(m.path)).catch(() => {}); throw e; }
      this.store.set({ sel: new Map() });
      this.reveal(made);
      const one = made.length === 1 ? made[0]! : null;
      this.done(one ? `Made ${baseOf(one.path)}` : `Made ${this.n(made.length, "file", "files")}`, async () => { await remove(made); }, one ? { label: "Open", run: () => (one.dir ? this.go({ vol: one.vol.id, path: one.path }) : void this.openFile(one.vol, one.path)) } : undefined);
    });
  }

  async note(r: Ref, n: Note): Promise<void> { try { await setNote(r.vol, r.path, n); this.closeSheet(); await this.refresh(true); } catch (e) { this.fail(e); } }

  /** Hands files to the browser's downloads: one as it is, several as a zip. */
  async download(refs: Ref[]): Promise<void> {
    await this.job("Saving a copy", async (o) => {
      let blob: Blob, name: string;
      if (refs.length === 1 && !refs[0]!.dir) { blob = await refs[0]!.vol.file(refs[0]!.path); name = baseOf(refs[0]!.path); }
      else {
        const { writeZip } = await import("./zip/write"), list = await packable(refs, o.signal), parts: Blob[] = [];
        await writeZip(list.map((x) => ({ name: x.name, dir: x.dir, size: x.size, mtime: x.mtime, open: () => x.vol.file(x.path) as Promise<Blob> })), { write: async (c) => void parts.push(new Blob([c as BlobPart])) }, { signal: o.signal, onProgress: (done, total, n) => o.onProgress?.({ done, total, name: n }) });
        blob = new Blob(parts, { type: "application/zip" }); name = refs.length === 1 ? `${baseOf(refs[0]!.path) || refs[0]!.vol.name}.zip` : "Fylz.zip";
      }
      const a = document.createElement("a");
      a.href = URL.createObjectURL(blob); a.download = name;
      document.body.append(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(a.href), 60_000);
    });
  }
  canShare(refs: Ref[]) { return refs.length > 0 && refs.every((r) => !r.dir) && typeof navigator.canShare === "function" && navigator.canShare({ files: [new File(["x"], "x.txt", { type: "text/plain" })] }); }
  async share(refs: Ref[]): Promise<void> {
    try { const files = await Promise.all(refs.map((r) => r.vol.file(r.path))); this.closeSheet(); await navigator.share({ files }); }
    catch (e) { if (!isAbort(e)) this.say("This browser can't share that kind of file. Save a copy instead", true, { go: { label: "Save", run: () => void this.download(refs) } }); }
  }
}
