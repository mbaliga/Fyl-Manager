import { crc32, deriveZipAes, ZipCrypto } from "./crypto";
import { chunks, flate } from "./flate";

export interface Rd { size: number; read(o: number, n: number): Promise<Uint8Array> }
export interface ZipEntry {
  path: string; dir: boolean; size: number; packed: number; mtime?: number;
  locked: false | "aes" | "old";
  link: boolean;
  method: number; crc: number; at: number; flags: number; time: number; aes?: { v: number; strength: 1 | 2 | 3 };
}
export class PasswordError extends Error { constructor(readonly wrong: boolean) { super(wrong ? "Wrong password" : "This needs a password"); this.name = "PasswordError"; } }

const u16 = (v: DataView, o: number) => v.getUint16(o, true), u32 = (v: DataView, o: number) => v.getUint32(o, true);
const u64 = (v: DataView, o: number) => u32(v, o) + u32(v, o + 4) * 2 ** 32;
const view = (b: Uint8Array) => new DataView(b.buffer, b.byteOffset, b.byteLength);
const text = (b: Uint8Array, utf8: boolean) => {
  try { return new TextDecoder("utf-8", { fatal: !utf8 }).decode(b); } catch { return new TextDecoder("windows-1252").decode(b); }
};

/** Reads the list of files from the end of a zip (zip64 included). Null if there is none. */
export async function readZip(src: Rd, max = 200_000): Promise<ZipEntry[] | null> {
  if (src.size < 22) return null;
  const n = Math.min(src.size, 65557), base = src.size - n, tail = await src.read(base, n), tv = view(tail);
  let e = n - 22;
  while (e >= 0 && u32(tv, e) !== 0x06054b50) e--;
  if (e < 0) return null;
  let count = u16(tv, e + 10), len = u32(tv, e + 12), at = u32(tv, e + 16);
  if ((count === 0xffff || len === 0xffffffff || at === 0xffffffff) && e >= 20 && u32(tv, e - 20) === 0x07064b50) {
    const z = view(await src.read(u64(tv, e - 12), 56));
    if (z.byteLength === 56 && u32(z, 0) === 0x06064b50) { count = u64(z, 32); len = u64(z, 40); at = u64(z, 48); }
  }
  if (at + len > src.size || len > 256 << 20) return null;
  const cd = await src.read(at, len), v = view(cd), out: ZipEntry[] = [];
  for (let p = 0; p + 46 <= cd.length && u32(v, p) === 0x02014b50 && out.length < max; ) {
    const flags = u16(v, p + 8), nl = u16(v, p + 28), xl = u16(v, p + 30), cl = u16(v, p + 32), time = u16(v, p + 12), date = u16(v, p + 14);
    let method = u16(v, p + 10), packed = u32(v, p + 20), size = u32(v, p + 24), off = u32(v, p + 42), aes: ZipEntry["aes"];
    for (let x = p + 46 + nl, end = Math.min(x + xl, cd.length); x + 4 <= end; ) {
      const id = u16(v, x), l = u16(v, x + 2);
      if (x + 4 + l > end) break;
      if (id === 1) {
        let q = x + 4; const stop = q + l;
        if (size === 0xffffffff && q + 8 <= stop) { size = u64(v, q); q += 8; }
        if (packed === 0xffffffff && q + 8 <= stop) { packed = u64(v, q); q += 8; }
        if (off === 0xffffffff && q + 8 <= stop) off = u64(v, q);
      } else if (id === 0x9901 && l >= 7) { aes = { v: u16(v, x + 4), strength: Math.min(3, Math.max(1, cd[x + 8]!)) as 1 | 2 | 3 }; method = u16(v, x + 9); }
      x += 4 + l;
    }
    const path = text(cd.subarray(p + 46, p + 46 + nl), (flags & 0x800) !== 0);
    const unix = cd[p + 5] === 3 ? u32(v, p + 38) >>> 16 : 0;
    out.push({
      path, size, packed, method, crc: u32(v, p + 16), at: off, flags, time, aes,
      dir: path.endsWith("/") || path.endsWith("\\"), link: (unix & 0o170000) === 0o120000,
      locked: !(flags & 1) ? false : aes ? "aes" : "old",
      mtime: date ? new Date((date >> 9) + 1980, ((date >> 5) & 15) - 1, date & 31, time >> 11, (time >> 5) & 63, (time & 31) * 2).getTime() : undefined,
    });
    p += 46 + nl + xl + cl;
  }
  return out;
}

/** The unpacked bytes of one entry. Throws on a wrong password, a bad checksum, or more bytes than the zip promised. */
export async function* zipEntry(src: Rd, e: ZipEntry, password?: string): AsyncGenerator<Uint8Array> {
  const h = view(await src.read(e.at, 30));
  if (h.byteLength < 30 || u32(h, 0) !== 0x04034b50) throw new Error("The zip is damaged");
  let from = e.at + 30 + u16(h, 26) + u16(h, 28), len = e.packed;
  let raw: AsyncIterable<Uint8Array>;
  if (e.locked === "aes") {
    if (!password) throw new PasswordError(false);
    const s = e.aes!.strength, sl = 4 + s * 4;
    if (len < sl + 12) throw new Error("The zip is damaged");
    const head = await src.read(from, sl + 2);
    const k = deriveZipAes(password, head.slice(0, sl), s);
    if (k.verify[0] !== head[sl] || k.verify[1] !== head[sl + 1]) throw new PasswordError(true);
    from += sl + 2; len -= sl + 12;
    raw = (async function* () {
      for await (const c of chunks(src, from, len)) { k.mac.update(c); yield k.ctr.apply(c.slice()); }
      const mac = k.mac.digest(), want = await src.read(from + len, 10);
      let diff = 0; for (let i = 0; i < 10; i++) diff |= mac[i]! ^ (want[i] ?? 0);
      if (diff) throw new Error(`"${e.path}" has been changed or damaged`);
    })();
  } else if (e.locked === "old") {
    if (!password) throw new PasswordError(false);
    const z = new ZipCrypto(password), head = z.decrypt((await src.read(from, 12)).slice());
    const want = e.flags & 8 ? e.time >>> 8 : e.crc >>> 24;
    if (head[11] !== want) throw new PasswordError(true);
    from += 12; len -= 12;
    raw = (async function* () { for await (const c of chunks(src, from, len)) yield z.decrypt(c.slice()); })();
  } else raw = chunks(src, from, len);
  if (e.method !== 0 && e.method !== 8) throw new Error(`"${e.path}" uses a compression this browser can't open (method ${e.method})`);
  let n = 0, crc = 0;
  try {
    for await (const c of e.method === 8 ? flate("inflate", raw) : raw) {
      n += c.length;
      if (n > e.size) throw new Error(`"${e.path}" is bigger than the zip says. Stopped`);
      crc = crc32(c, crc);
      yield c;
    }
  } catch (x) {
    // The one-byte check of old zips lets 1 wrong password in 256 through; it then fails here.
    if (e.locked === "old" && !(x as Error).message?.includes("Stopped")) throw new PasswordError(true);
    throw x instanceof TypeError ? new Error(`"${e.path}" is damaged`) : x;
  }
  if (n !== e.size || (!(e.aes?.v === 2) && crc !== e.crc)) throw e.locked === "old" ? new PasswordError(true) : new Error(`"${e.path}" is damaged`);
}
