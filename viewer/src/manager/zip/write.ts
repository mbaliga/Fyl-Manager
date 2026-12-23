import type { Sink } from "../vfs/handles";
import { check } from "../vfs/volume";
import { crc32, deriveZipAes, type AesKeys } from "./crypto";
import { blobReader, chunks, flate } from "./flate";

export interface PackItem { name: string; dir: boolean; mtime?: number; size: number; open(): Promise<Blob> }
export interface PackOpts { password?: string; signal?: AbortSignal; onProgress?(done: number, total: number, name: string): void; level?: "store" | "deflate" }

/** Already-compressed kinds: deflating them again costs time and gains nothing. */
export const PACKED = /\.(zip|7z|rar|gz|tgz|bz2|xz|zst|png|jpe?g|gif|webp|avif|hei[cf]|mp[34]|m4[av]|mov|webm|mkv|ogg|opus|aac|flac|docx|xlsx|pptx|od[tsp]|epub|apk|jar|woff2?)$/i;
const SMALL = 32 << 20;
const MAX32 = 0xffffffff;
const enc = new TextEncoder();

const dos = (ms?: number) => {
  const d = new Date(ms ?? Date.now()), y = Math.min(127, Math.max(0, d.getFullYear() - 1980));
  return d.getFullYear() < 1980 ? { t: 0, d: 0x21 } : { t: (d.getHours() << 11) | (d.getMinutes() << 5) | (d.getSeconds() >> 1), d: (y << 9) | ((d.getMonth() + 1) << 5) | d.getDate() };
};
class Bytes {
  private a: number[] = [];
  u16(n: number) { this.a.push(n & 255, (n >>> 8) & 255); return this; }
  u32(n: number) { return this.u16(n & 0xffff).u16((n >>> 16) & 0xffff); }
  u64(n: number) { return this.u32(n % 2 ** 32 >>> 0).u32(Math.floor(n / 2 ** 32)); }
  raw(b: Uint8Array) { for (const x of b) this.a.push(x); return this; }
  get out() { return Uint8Array.from(this.a); }
}

/**
 * Writes a zip as a stream, so its size is not limited by memory. With a password every file is AES-256 encrypted
 * (WinZip AE-2: PBKDF2, AES-CTR, HMAC-SHA1). File names stay readable; that is how the format works everywhere.
 */
export async function writeZip(items: PackItem[], sink: Sink, o: PackOpts = {}): Promise<void> {
  let at = 0;
  const put = async (b: Uint8Array) => { check(o.signal); await sink.write(b); at += b.length; };
  const total = items.reduce((a, x) => a + x.size, 0);
  let done = 0;
  const cd: Uint8Array[] = [];

  for (const it of items) {
    check(o.signal);
    const name = enc.encode(it.dir && !it.name.endsWith("/") ? it.name + "/" : it.name);
    const { t, d } = dos(it.mtime);
    const start = at;
    const lock = !it.dir && !!o.password;
    let method = 0, crc = 0, size = 0, csize = 0, flags = 0x800;
    const file = it.dir ? null : await it.open();
    const big = !!file && file.size > 0xf0000000;
    const aesExtra = () => (lock ? new Bytes().u16(0x9901).u16(7).u16(2).raw(enc.encode("AE")).raw(new Uint8Array([3])).u16(method).out : new Uint8Array(0));
    const local = async (known: boolean) => {
      const x = new Bytes().raw(aesExtra());
      if (big) x.u16(1).u16(16).u64(known ? size : 0).u64(known ? csize : 0);
      const ex = x.out;
      const c = known ? crc : 0, s = big ? MAX32 : known ? size : 0, z = big ? MAX32 : known ? csize : 0;
      await put(new Bytes().u32(0x04034b50).u16(big ? 45 : lock ? 51 : 20).u16(flags | (lock ? 1 : 0) | (known ? 0 : 8)).u16(lock ? 99 : method).u16(t).u16(d).u32(c).u32(z).u32(s).u16(name.length).u16(ex.length).raw(name).raw(ex).out);
    };
    let keys: AesKeys | null = null;
    const salt = lock ? crypto.getRandomValues(new Uint8Array(16)) : null;
    if (lock) keys = deriveZipAes(o.password!, salt!, 3);
    const seal = (b: Uint8Array) => { const c = keys!.ctr.apply(b.slice()); keys!.mac.update(c); return c; };
    const tick = (n: number) => { done += n; o.onProgress?.(done, total, it.name); };

    if (!file) await local(true);
    else {
      size = file.size;
      const rd = blobReader(file);
      const src = async function* () { for await (const c of chunks(rd, 0, size)) { check(o.signal); if (!lock) crc = crc32(c, crc); tick(c.length); yield c; } };
      const want = o.level !== "store" && !PACKED.test(it.name) && size > 0;
      if (size <= SMALL) {
        const plain: Uint8Array[] = [];
        for await (const c of src()) plain.push(c);
        let data = plain;
        if (want) {
          const z: Uint8Array[] = [];
          for await (const c of flate("deflate", (async function* () { yield* plain; })())) z.push(c);
          if (z.reduce((a, c) => a + c.length, 0) < size) { data = z; method = 8; }
        }
        const n = data.reduce((a, c) => a + c.length, 0);
        csize = n + (lock ? 28 : 0);
        await local(true);
        if (lock) { await put(salt!); await put(keys!.verify); }
        for (const c of data) await put(lock ? seal(c) : c);
        if (lock) await put(keys!.mac.digest().subarray(0, 10));
      } else if (!want) {
        // Stored: the sizes are known in advance, and so is the checksum after one extra read.
        csize = size + (lock ? 28 : 0);
        if (!lock) for await (const c of chunks(rd, 0, size)) { check(o.signal); crc = crc32(c, crc); }
        await local(true);
        if (lock) { await put(salt!); await put(keys!.verify); }
        for await (const c of chunks(rd, 0, size)) { await put(lock ? seal(c) : c); tick(c.length); }
        if (lock) await put(keys!.mac.digest().subarray(0, 10));
      } else {
        method = 8;
        await local(false);
        const from = at;
        if (lock) { await put(salt!); await put(keys!.verify); }
        for await (const c of flate("deflate", src())) await put(lock ? seal(c) : c);
        if (lock) await put(keys!.mac.digest().subarray(0, 10));
        csize = at - from;
        flags |= 8;
        const dd = new Bytes().u32(0x08074b50).u32(crc);
        await put((big ? dd.u64(csize).u64(size) : dd.u32(csize).u32(size)).out);
      }
      if (lock) crc = 0; // AE-2 leaves it out on purpose: it would reveal something about the content
    }

    const z64 = new Bytes();
    const s64 = size >= MAX32, c64 = csize >= MAX32, o64 = start >= MAX32;
    if (s64) z64.u64(size); if (c64) z64.u64(csize); if (o64) z64.u64(start);
    const zx = z64.out;
    const ex = new Bytes().raw(aesExtra()).raw(zx.length ? new Bytes().u16(1).u16(zx.length).raw(zx).out : new Uint8Array(0)).out;
    cd.push(new Bytes().u32(0x02014b50).u16(0x0300 | (zx.length || big ? 45 : lock ? 51 : 20)).u16(big || zx.length ? 45 : lock ? 51 : 20).u16(flags | (lock ? 1 : 0)).u16(lock ? 99 : method).u16(t).u16(d).u32(crc)
      .u32(c64 ? MAX32 : csize).u32(s64 ? MAX32 : size).u16(name.length).u16(ex.length).u16(0).u16(0).u16(0).u32((it.dir ? (0o40755 << 16) | 0x10 : 0o100644 << 16) >>> 0).u32(o64 ? MAX32 : start).raw(name).raw(ex).out);
  }

  const cdAt = at;
  for (const c of cd) await put(c);
  const cdLen = at - cdAt, n = cd.length;
  if (n >= 0xffff || cdAt >= MAX32 || cdLen >= MAX32) {
    const end = at;
    await put(new Bytes().u32(0x06064b50).u64(44).u16(0x32d).u16(45).u32(0).u32(0).u64(n).u64(n).u64(cdLen).u64(cdAt).out);
    await put(new Bytes().u32(0x07064b50).u32(0).u64(end).u32(1).out);
  }
  await put(new Bytes().u32(0x06054b50).u16(0).u16(0).u16(Math.min(n, 0xffff)).u16(Math.min(n, 0xffff)).u32(Math.min(cdLen, MAX32)).u32(Math.min(cdAt, MAX32)).u16(0).out);
}

// ---------------------------------------------------------------- tar

const oct = (n: number, w: number) => enc.encode(Math.max(0, Math.floor(n)).toString(8).padStart(w - 1, "0").slice(-(w - 1)) + "\0");
function tarHeader(name: Uint8Array, size: number, mtime: number, type: string, mode: number): Uint8Array {
  const h = new Uint8Array(512);
  h.set(name.subarray(0, 100), 0);
  h.set(oct(mode, 8), 100); h.set(oct(0, 8), 108); h.set(oct(0, 8), 116); h.set(oct(size, 12), 124); h.set(oct(mtime, 12), 136);
  h.set(enc.encode("        "), 148); h[156] = type.charCodeAt(0); h.set(enc.encode("ustar\x0000"), 257);
  let sum = 0; for (const b of h) sum += b;
  h.set(enc.encode(sum.toString(8).padStart(6, "0") + "\0 "), 148);
  return h;
}
function pax(rec: Record<string, string>): Uint8Array {
  const parts = Object.entries(rec).map(([k, v]) => {
    const body = ` ${k}=${v}\n`, n = enc.encode(body).length;
    let len = n + String(n).length;
    if (String(len).length !== String(n).length) len = n + String(len).length;
    return `${len}${body}`;
  });
  return enc.encode(parts.join(""));
}

export async function* tarStream(items: PackItem[], o: PackOpts = {}): AsyncGenerator<Uint8Array> {
  const total = items.reduce((a, x) => a + x.size, 0);
  let done = 0;
  const fill = (n: number) => new Uint8Array((512 - (n % 512)) % 512);
  for (const it of items) {
    check(o.signal);
    const path = it.dir && !it.name.endsWith("/") ? it.name + "/" : it.name, name = enc.encode(path);
    const file = it.dir ? null : await it.open(), size = file?.size ?? 0, mt = Math.floor((it.mtime ?? Date.now()) / 1000);
    const rec: Record<string, string> = {};
    // eslint-disable-next-line no-control-regex
    if (name.length > 100 || /[^\x00-\x7f]/.test(path)) rec.path = path;
    if (size > 0o77777777777) rec.size = String(size);
    if (Object.keys(rec).length) { const b = pax(rec); yield tarHeader(enc.encode("PaxHeader"), b.length, mt, "x", 0o644); yield b; yield fill(b.length); }
    // eslint-disable-next-line no-control-regex
    yield tarHeader(rec.path ? enc.encode(path.replace(/[^\x00-\x7f]/g, "_")) : name, rec.size ? 0 : size, mt, it.dir ? "5" : "0", it.dir ? 0o755 : 0o644);
    if (file) {
      for await (const c of chunks(blobReader(file), 0, size)) { check(o.signal); done += c.length; o.onProgress?.(done, total, it.name); yield c; }
      yield fill(size);
    }
  }
  yield new Uint8Array(1024);
}
export async function writeTarGz(items: PackItem[], sink: Sink, o: PackOpts = {}): Promise<void> {
  for await (const c of flate("gzip", tarStream(items, o))) { check(o.signal); await sink.write(c); }
}
