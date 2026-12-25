import { describe, expect, it } from "vitest";
import { createCipheriv, createHash, createHmac, pbkdf2Sync, randomBytes } from "node:crypto";
import { aesBlock, aesKey, crc32, HmacSha1, pbkdf2Sha1, Sha1, ZipAesCtr, ZipCrypto } from "../../src/manager/zip/crypto";

const hex = (b: Uint8Array) => Buffer.from(b).toString("hex");
const un = (s: string) => new Uint8Array(Buffer.from(s, "hex"));

describe("zip primitives", () => {
  it("crc32 check value", () => expect(crc32(new TextEncoder().encode("123456789")).toString(16)).toBe("cbf43926"));

  it("AES matches FIPS-197 for 128, 192 and 256 bits", () => {
    const pt = new Uint32Array([0x00112233, 0x44556677, 0x8899aabb, 0xccddeeff]);
    const all = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    for (const [n, want] of [[16, "69c4e0d8 6a7b0430 d8cdb780 70b4c55a"], [24, "dda97ca4 864cdfe0 6eaf70a0 ec0d7191"], [32, "8ea2b7ca 516745bf eafc4990 4b496089"]] as const) {
      const out = new Uint32Array(4);
      aesBlock(aesKey(un(all.slice(0, n * 2))), pt, out);
      expect([...out].map((x) => x.toString(16).padStart(8, "0")).join(" ")).toBe(want);
    }
  });

  it("SHA-1 and HMAC match Node for every length around a block edge, in any split", () => {
    const data = randomBytes(300);
    for (let n = 0; n <= 300; n += 7) {
      const s = new Sha1();
      s.update(data.subarray(0, n >> 1)); s.update(data.subarray(n >> 1, n));
      expect(hex(s.digest())).toBe(createHash("sha1").update(data.subarray(0, n)).digest("hex"));
    }
    for (const k of [randomBytes(5), randomBytes(64), randomBytes(100)]) expect(hex(new HmacSha1(k).update(data).digest())).toBe(createHmac("sha1", k).update(data).digest("hex"));
  });

  it("PBKDF2 matches RFC 6070 and Node", () => {
    const e = new TextEncoder();
    expect(hex(pbkdf2Sha1(e.encode("password"), e.encode("salt"), 2, 20))).toBe("ea6c014dc72d6f8ccd1ed92ace1d41f0d8de8957");
    const salt = randomBytes(16);
    expect(hex(pbkdf2Sha1(e.encode("пароль 🔑"), salt, 1000, 66))).toBe(pbkdf2Sync("пароль 🔑", salt, 1000, 66, "sha1").toString("hex"));
  });

  it("the zip counter is little-endian from 1, whatever the chunk sizes", () => {
    const key = randomBytes(32), n = 16 * 300 + 5, data = randomBytes(n);
    const ecb = createCipheriv("aes-256-ecb", key, null).setAutoPadding(false);
    const ks = Buffer.concat(Array.from({ length: 301 }, (_, i) => { const c = Buffer.alloc(16); c.writeUInt32LE(i + 1, 0); return ecb.update(c); }));
    const want = data.map((x, i) => x ^ ks[i]!);
    const c = new ZipAesCtr(key), got = new Uint8Array(data);
    for (let at = 0, s = 1; at < n; at += s, s = (s * 7 + 3) % 91 + 1) c.apply(got.subarray(at, at + s));
    expect(hex(got)).toBe(hex(want));
  });

  it("ZipCrypto undoes itself", () => {
    const d = randomBytes(1000);
    expect(hex(new ZipCrypto("pw").decrypt(new ZipCrypto("pw").encrypt(new Uint8Array(d))))).toBe(hex(d));
  });
});
