/// <reference lib="webworker" />
// Safari before 26 can only write to private storage from a worker, through a synchronous handle.
interface SyncHandle { write(b: Uint8Array, o: { at: number }): number; truncate(n: number): void | Promise<void>; flush(): void | Promise<void>; close(): void | Promise<void> }
export type OpfsMsg =
  | { id: number; op: "open"; path: string[]; key: number }
  | { id: number; op: "write"; key: number; chunk: Uint8Array }
  | { id: number; op: "close" | "abort"; key: number };

const open = new Map<number, { h: SyncHandle; at: number }>();
const post = (m: unknown) => (self as unknown as Worker).postMessage(m);

async function handle(m: OpfsMsg): Promise<void> {
  if (m.op === "open") {
    let d = await navigator.storage.getDirectory();
    for (const p of m.path.slice(0, -1)) d = await d.getDirectoryHandle(p);
    const f = await d.getFileHandle(m.path[m.path.length - 1]!, { create: true });
    const h = await (f as unknown as { createSyncAccessHandle(): Promise<SyncHandle> }).createSyncAccessHandle();
    await h.truncate(0);
    open.set(m.key, { h, at: 0 });
    return;
  }
  const o = open.get(m.key);
  if (!o) throw new Error("not open");
  if (m.op === "write") {
    const n = o.h.write(m.chunk, { at: o.at });
    if (n !== m.chunk.length) throw new DOMException("Storage is full", "QuotaExceededError");
    o.at += n;
    return;
  }
  open.delete(m.key);
  if (m.op === "close") await o.h.flush();
  await o.h.close();
}
let q: Promise<void> = Promise.resolve();
self.onmessage = (e: MessageEvent<OpfsMsg>) => {
  const m = e.data;
  q = q.then(() => handle(m)).then(() => post({ id: m.id }), (err: Error) => post({ id: m.id, name: err.name, error: err.message || String(err) }));
};
