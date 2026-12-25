import { Deflate, Gzip, Inflate } from "fflate";

type Mode = "deflate" | "inflate" | "gzip";
const native = (m: Mode): ReadableWritablePair<Uint8Array, Uint8Array> | null => {
  try {
    const f = (m === "gzip" ? "gzip" : "deflate-raw") as CompressionFormat;
    return (m === "inflate" ? new DecompressionStream(f) : new CompressionStream(f)) as unknown as ReadableWritablePair<Uint8Array, Uint8Array>;
  } catch { return null; }
};

/** Runs chunks through the browser's own (de)compressor, or fflate where a browser lacks it. */
export async function* flate(m: Mode, src: AsyncIterable<Uint8Array>): AsyncGenerator<Uint8Array> {
  const t = native(m);
  if (!t) {
    const out: Uint8Array[] = [];
    const f = m === "inflate" ? new Inflate() : m === "gzip" ? new Gzip({ level: 6 }) : new Deflate({ level: 6 });
    f.ondata = (c: Uint8Array) => { if (c.length) out.push(c); };
    for await (const c of src) { f.push(c); while (out.length) yield out.shift()!; }
    f.push(new Uint8Array(0), true);
    while (out.length) yield out.shift()!;
    return;
  }
  const w = t.writable.getWriter(), r = t.readable.getReader();
  let failed: unknown;
  const feed = (async () => {
    try { for await (const c of src) { await w.ready; await w.write(c); } await w.close(); }
    catch (e) { failed ??= e; await w.abort(e).catch(() => {}); }
  })();
  try {
    for (;;) {
      const { done, value } = await r.read();
      if (done) break;
      yield value;
    }
    await feed;
    if (failed) throw failed;
  } catch (e) { throw failed ?? e; } finally { void r.cancel().catch(() => {}); }
}

export async function* chunks(b: { size: number; read(o: number, n: number): Promise<Uint8Array> }, from: number, len: number, step = 1 << 20): AsyncGenerator<Uint8Array> {
  for (let at = 0; at < len; ) {
    const c = await b.read(from + at, Math.min(step, len - at));
    if (!c.length) throw new Error("The file ends too early");
    at += c.length;
    yield c;
  }
}
export const blobReader = (b: Blob) => ({ size: b.size, read: async (o: number, n: number) => new Uint8Array(await b.slice(o, o + n).arrayBuffer()) });
