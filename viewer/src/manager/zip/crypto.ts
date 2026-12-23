/**
 * The primitives behind password-protected zips (WinZip AE-1/AE-2, APPNOTE 7.2 and the old ZipCrypto).
 * WebCrypto can't do these: AE counts its AES-CTR blocks little-endian, and SubtleCrypto has no incremental HMAC.
 * Checked in tests against FIPS-197, RFC 2202 and RFC 6070 vectors, and against other zip programs.
 */

// ---------------------------------------------------------------- CRC-32
const CRC = new Uint32Array(256);
for (let i = 0; i < 256; i++) { let c = i; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; CRC[i] = c >>> 0; }
export function crc32(b: Uint8Array, prev = 0): number {
  let c = ~prev >>> 0;
  for (let i = 0; i < b.length; i++) c = CRC[(c ^ b[i]!) & 255]! ^ (c >>> 8);
  return ~c >>> 0;
}

// ---------------------------------------------------------------- SHA-1, HMAC, PBKDF2
const W = new Int32Array(80);
export class Sha1 {
  private h = new Int32Array([0x67452301, 0xefcdab89, 0x98badcfe, 0x10325476, 0xc3d2e1f0]);
  private buf = new Uint8Array(64);
  private fill = 0;
  private len = 0;
  clone(): Sha1 { const s = new Sha1(); s.h = this.h.slice(); s.buf = this.buf.slice(); s.fill = this.fill; s.len = this.len; return s; }
  private block(b: Uint8Array, o: number) {
    for (let i = 0; i < 16; i++, o += 4) W[i] = (b[o]! << 24) | (b[o + 1]! << 16) | (b[o + 2]! << 8) | b[o + 3]!;
    for (let i = 16; i < 80; i++) { const x = W[i - 3]! ^ W[i - 8]! ^ W[i - 14]! ^ W[i - 16]!; W[i] = (x << 1) | (x >>> 31); }
    const h = this.h;
    let a = h[0]!, b1 = h[1]!, c = h[2]!, d = h[3]!, e = h[4]!;
    for (let i = 0; i < 80; i++) {
      const f = i < 20 ? ((b1 & c) | (~b1 & d)) + 0x5a827999 : i < 40 ? (b1 ^ c ^ d) + 0x6ed9eba1 : i < 60 ? ((b1 & c) | (b1 & d) | (c & d)) + 0x8f1bbcdc : (b1 ^ c ^ d) + 0xca62c1d6;
      const t = (((a << 5) | (a >>> 27)) + f + e + W[i]!) | 0;
      e = d; d = c; c = (b1 << 30) | (b1 >>> 2); b1 = a; a = t;
    }
    h[0] = (h[0]! + a) | 0; h[1] = (h[1]! + b1) | 0; h[2] = (h[2]! + c) | 0; h[3] = (h[3]! + d) | 0; h[4] = (h[4]! + e) | 0;
  }
  update(b: Uint8Array): this {
    this.len += b.length;
    let o = 0;
    if (this.fill) {
      const n = Math.min(64 - this.fill, b.length);
      this.buf.set(b.subarray(0, n), this.fill); this.fill += n; o = n;
      if (this.fill < 64) return this;
      this.block(this.buf, 0); this.fill = 0;
    }
    for (; o + 64 <= b.length; o += 64) this.block(b, o);
    if (o < b.length) { this.buf.set(b.subarray(o)); this.fill = b.length - o; }
    return this;
  }
  digest(): Uint8Array {
    const bits = this.len * 8;
    const pad = new Uint8Array((this.fill < 56 ? 64 : 128) - this.fill);
    pad[0] = 0x80;
    const dv = new DataView(pad.buffer);
    dv.setUint32(pad.length - 8, Math.floor(bits / 2 ** 32)); dv.setUint32(pad.length - 4, bits >>> 0);
    this.update(pad);
    const out = new Uint8Array(20), ov = new DataView(out.buffer);
    this.h.forEach((v, i) => ov.setInt32(i * 4, v));
    return out;
  }
}
export class HmacSha1 {
  private inner = new Sha1();
  private outer = new Sha1();
  constructor(key: Uint8Array) {
    const k = new Uint8Array(64);
    k.set(key.length > 64 ? new Sha1().update(key).digest() : key);
    this.inner.update(k.map((x) => x ^ 0x36)); this.outer.update(k.map((x) => x ^ 0x5c));
  }
  clone(): HmacSha1 { const c = Object.create(HmacSha1.prototype) as HmacSha1; c.inner = this.inner.clone(); c.outer = this.outer.clone(); return c; }
  update(b: Uint8Array): this { this.inner.update(b); return this; }
  digest(): Uint8Array { return this.outer.clone().update(this.inner.digest()).digest(); }
}
export function pbkdf2Sha1(password: Uint8Array, salt: Uint8Array, rounds: number, length: number): Uint8Array {
  const prf = new HmacSha1(password), out = new Uint8Array(length);
  for (let i = 1, at = 0; at < length; i++, at += 20) {
    let u = prf.clone().update(salt).update(new Uint8Array([i >>> 24, i >>> 16, i >>> 8, i])).digest();
    const t = u.slice();
    for (let r = 1; r < rounds; r++) { u = prf.clone().update(u).digest(); for (let k = 0; k < 20; k++) t[k]! ^= u[k]!; }
    out.set(t.subarray(0, Math.min(20, length - at)), at);
  }
  return out;
}

// ---------------------------------------------------------------- AES (encrypt direction only, which is all CTR needs)
const SBOX = new Uint8Array(256);
const T0 = new Uint32Array(256), T1 = new Uint32Array(256), T2 = new Uint32Array(256), T3 = new Uint32Array(256);
{
  let p = 1, q = 1;
  do {
    p = (p ^ (p << 1) ^ (p & 0x80 ? 0x11b : 0)) & 255;
    q ^= q << 1; q ^= q << 2; q ^= q << 4; q &= 255; if (q & 0x80) q ^= 0x09;
    SBOX[p] = (q ^ ((q << 1) | (q >> 7)) ^ ((q << 2) | (q >> 6)) ^ ((q << 3) | (q >> 5)) ^ ((q << 4) | (q >> 4)) ^ 0x63) & 255;
  } while (p !== 1);
  SBOX[0] = 0x63;
  for (let i = 0; i < 256; i++) {
    const s = SBOX[i]!, s2 = ((s << 1) ^ (s & 0x80 ? 0x11b : 0)) & 255, s3 = s2 ^ s;
    const t = ((s2 << 24) | (s << 16) | (s << 8) | s3) >>> 0;
    T0[i] = t; T1[i] = ((t >>> 8) | (t << 24)) >>> 0; T2[i] = ((t >>> 16) | (t << 16)) >>> 0; T3[i] = ((t >>> 24) | (t << 8)) >>> 0;
  }
}
export function aesKey(key: Uint8Array): Uint32Array {
  const nk = key.length / 4, rounds = nk + 6, w = new Uint32Array(4 * (rounds + 1)), dv = new DataView(key.buffer, key.byteOffset, key.length);
  const sub = (x: number) => ((SBOX[x >>> 24]! << 24) | (SBOX[(x >>> 16) & 255]! << 16) | (SBOX[(x >>> 8) & 255]! << 8) | SBOX[x & 255]!) >>> 0;
  let rcon = 1;
  for (let i = 0; i < w.length; i++) {
    if (i < nk) { w[i] = dv.getUint32(i * 4); continue; }
    let t = w[i - 1]!;
    if (i % nk === 0) { t = (sub(((t << 8) | (t >>> 24)) >>> 0) ^ (rcon << 24)) >>> 0; rcon = ((rcon << 1) ^ (rcon & 0x80 ? 0x11b : 0)) & 255; }
    else if (nk > 6 && i % nk === 4) t = sub(t);
    w[i] = (w[i - nk]! ^ t) >>> 0;
  }
  return w;
}
export function aesBlock(k: Uint32Array, s: Uint32Array, out: Uint32Array): void {
  let a = s[0]! ^ k[0]!, b = s[1]! ^ k[1]!, c = s[2]! ^ k[2]!, d = s[3]! ^ k[3]!, i = 4;
  for (const end = k.length - 4; i < end; i += 4) {
    const w = T0[a >>> 24]! ^ T1[(b >>> 16) & 255]! ^ T2[(c >>> 8) & 255]! ^ T3[d & 255]! ^ k[i]!;
    const x = T0[b >>> 24]! ^ T1[(c >>> 16) & 255]! ^ T2[(d >>> 8) & 255]! ^ T3[a & 255]! ^ k[i + 1]!;
    const y = T0[c >>> 24]! ^ T1[(d >>> 16) & 255]! ^ T2[(a >>> 8) & 255]! ^ T3[b & 255]! ^ k[i + 2]!;
    d = T0[d >>> 24]! ^ T1[(a >>> 16) & 255]! ^ T2[(b >>> 8) & 255]! ^ T3[c & 255]! ^ k[i + 3]!;
    a = w; b = x; c = y;
  }
  const last = (p: number, q: number, r: number, t: number, n: number) =>
    ((SBOX[p >>> 24]! << 24) | (SBOX[(q >>> 16) & 255]! << 16) | (SBOX[(r >>> 8) & 255]! << 8) | SBOX[t & 255]!) ^ k[i + n]!;
  out[0] = last(a, b, c, d, 0); out[1] = last(b, c, d, a, 1); out[2] = last(c, d, a, b, 2); out[3] = last(d, a, b, c, 3);
}
const swap = (x: number) => ((x << 24) | ((x & 0xff00) << 8) | ((x >>> 8) & 0xff00) | (x >>> 24)) >>> 0;

/** AES-CTR as zip uses it: the counter starts at 1 and grows from its first byte. Same call encrypts and decrypts, in place. */
export class ZipAesCtr {
  private readonly k: Uint32Array;
  private n = 0;
  private readonly ctr = new Uint32Array(4);
  private readonly ks = new Uint32Array(4);
  private left = 0;
  constructor(key: Uint8Array) { this.k = aesKey(key); }
  apply(b: Uint8Array): Uint8Array {
    const { ks, ctr, k } = this;
    for (let i = 0; i < b.length; ) {
      if (!this.left) {
        this.n++;
        ctr[0] = swap(this.n >>> 0); ctr[1] = swap(Math.floor(this.n / 2 ** 32));
        aesBlock(k, ctr, ks);
        this.left = 16;
        if (b.length - i >= 16) {
          for (let w = 0; w < 4; w++, i += 4) { const x = ks[w]!; b[i]! ^= x >>> 24; b[i + 1]! ^= x >>> 16; b[i + 2]! ^= x >>> 8; b[i + 3]! ^= x; }
          this.left = 0;
          continue;
        }
      }
      const at = 16 - this.left--;
      b[i++]! ^= ks[at >> 2]! >>> (24 - 8 * (at & 3));
    }
    return b;
  }
}

export interface AesKeys { ctr: ZipAesCtr; mac: HmacSha1; verify: Uint8Array }
/** strength 1, 2, 3 = 128, 192, 256 bits. */
export function deriveZipAes(password: string, salt: Uint8Array, strength: 1 | 2 | 3): AesKeys {
  const n = 8 + strength * 8;
  const d = pbkdf2Sha1(new TextEncoder().encode(password), salt, 1000, n * 2 + 2);
  return { ctr: new ZipAesCtr(d.slice(0, n)), mac: new HmacSha1(d.slice(n, n * 2)), verify: d.slice(n * 2) };
}

// ---------------------------------------------------------------- ZipCrypto (opening old archives only; it is weak, so never written)
export class ZipCrypto {
  private a = 0x12345678; private b = 0x23456789; private c = 0x34567890;
  constructor(password: string) { for (const x of new TextEncoder().encode(password)) this.step(x); }
  private step(x: number) {
    this.a = CRC[(this.a ^ x) & 255]! ^ (this.a >>> 8);
    this.b = (Math.imul((this.b + (this.a & 255)) | 0, 134775813) + 1) >>> 0;
    this.c = CRC[(this.c ^ (this.b >>> 24)) & 255]! ^ (this.c >>> 8);
  }
  private key(): number { const t = (this.c | 2) & 0xffff; return (Math.imul(t, t ^ 1) >>> 8) & 255; }
  decrypt(b: Uint8Array): Uint8Array { for (let i = 0; i < b.length; i++) { const x = b[i]! ^ this.key(); this.step(x); b[i] = x; } return b; }
  /** For test fixtures. */
  encrypt(b: Uint8Array): Uint8Array { for (let i = 0; i < b.length; i++) { const x = b[i]!; b[i] = x ^ this.key(); this.step(x); } return b; }
}
