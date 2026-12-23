import { archiveStem, guard, openAny } from "../zip/extract";
import { writeTarGz, writeZip, type PackItem } from "../zip/write";
import type { Opts, Out, Source } from "./index";

export async function repack(s: Source, to: string, o: Opts): Promise<Out[]> {
  const a = await openAny(s.file, o.signal);
  if (a.locked) { a.close(); throw new Error("it is locked. Unpack it first"); }
  await guard(a, s.file.size);
  const items: PackItem[] = a.entries.map((e) => ({
    name: e.path, dir: e.dir, size: e.size, mtime: e.mtime,
    open: async () => { const p: BlobPart[] = []; for await (const c of e.read()) p.push(c.slice() as BlobPart); return new Blob(p); },
  }));
  const po = { signal: o.signal, onProgress: (d: number, t: number, n: string) => o.onStep?.(d, t, n) };
  return [{ name: `${archiveStem(s.name)}.${to}`, data: async (sink) => { try { await (to === "zip" ? writeZip : writeTarGz)(items, sink, po); } finally { a.close(); } } }];
}
