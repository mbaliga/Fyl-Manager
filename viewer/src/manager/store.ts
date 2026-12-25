/** A tiny key-value store in IndexedDB that falls back to memory (private windows, blocked storage). */
type Table = "places" | "thumbs" | "dates" | "recent";
const TABLES: Table[] = ["places", "thumbs", "dates", "recent"];
const memory = new Map<string, unknown>();
/** Browser storage can hang without an answer (Safari does now and then). Nothing here may wait for it forever. */
export function within<T>(p: Promise<T>, ms: number, what: string): Promise<T> {
  return new Promise((ok, no) => {
    const t = setTimeout(() => { console.warn(`[fylz] no answer from ${what} after ${ms} ms`); no(new DOMException(`No answer from ${what}`, "TimeoutError")); }, ms);
    p.then((v) => { clearTimeout(t); ok(v); }, (e) => { clearTimeout(t); no(e); });
  });
}
let opening: Promise<IDBDatabase | null> | null = null;

function open(): Promise<IDBDatabase | null> {
  return (opening ??= within(new Promise<IDBDatabase | null>((ok) => {
    try {
      const r = indexedDB.open("fylz", 1);
      r.onupgradeneeded = () => TABLES.forEach((t) => r.result.createObjectStore(t));
      r.onsuccess = () => ok(r.result);
      r.onerror = r.onblocked = () => ok(null);
    } catch { ok(null); }
  }), 4000, "IndexedDB").catch(() => null));
}
async function run<T>(t: Table, mode: IDBTransactionMode, f: (s: IDBObjectStore) => IDBRequest<T>): Promise<T | undefined | null> {
  const db = await open();
  if (!db) return null;
  return within(new Promise<T | null>((ok) => {
    try { const q = f(db.transaction(t, mode).objectStore(t)); q.onsuccess = () => ok(q.result); q.onerror = () => ok(null); } catch { ok(null); }
  }), 4000, "IndexedDB").catch(() => null);
}
export const kv = {
  async get<T>(t: Table, k: string): Promise<T | undefined> {
    if (memory.has(`${t}:${k}`)) return memory.get(`${t}:${k}`) as T;
    return ((await run(t, "readonly", (s) => s.get(k))) ?? undefined) as T | undefined;
  },
  async set(t: Table, k: string, v: unknown): Promise<void> {
    if ((await run(t, "readwrite", (s) => s.put(v, k))) === null) memory.set(`${t}:${k}`, v);
  },
  async del(t: Table, k: string): Promise<void> { memory.delete(`${t}:${k}`); await run(t, "readwrite", (s) => s.delete(k)); },
  async all<T>(t: Table): Promise<[string, T][]> {
    const [k, v] = await Promise.all([run(t, "readonly", (s) => s.getAllKeys()), run(t, "readonly", (s) => s.getAll())]);
    const m = [...memory].filter(([x]) => x.startsWith(t + ":")).map(([x, y]) => [x.slice(t.length + 1), y as T] as [string, T]);
    return [...((k ?? []) as string[]).map((x, i) => [x, (v ?? [])[i] as T] as [string, T]), ...m];
  },
  async clear(t: Table): Promise<void> { await run(t, "readwrite", (s) => s.clear()); },
};

/** Small preferences, read at once. */
export const prefs = {
  get<T>(k: string, d: T): T { try { const v = localStorage.getItem("fylz." + k); return v === null ? d : (JSON.parse(v) as T); } catch { return d; } },
  set(k: string, v: unknown) { try { localStorage.setItem("fylz." + k, JSON.stringify(v)); } catch { /* not kept */ } },
};
