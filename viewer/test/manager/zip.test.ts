import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { randomBytes } from "node:crypto";
import { describe, expect, it } from "vitest";
import { strToU8, zipSync } from "fflate";
import { writeTarGz, writeZip, type PackItem, type PackOpts } from "../../src/manager/zip/write";
import { PasswordError, readZip, zipEntry } from "../../src/manager/zip/read";
import { blobReader } from "../../src/manager/zip/flate";
import { extractTo, guard, openAny, safePath } from "../../src/manager/zip/extract";
import { dump, fixture, mem } from "./util";

const has = (cmd: string, ...a: string[]) => { try { execFileSync(cmd, a, { stdio: "ignore" }); return true; } catch (e) { return (e as NodeJS.ErrnoException).code !== "ENOENT"; } };
const HAS_7Z = has("7z", "i"), HAS_ZIP = has("zip", "-v"), HAS_UNZIP = has("unzip", "-v");
if (process.env.CI && !(HAS_7Z && HAS_ZIP && HAS_UNZIP)) throw new Error("CI needs 7z, zip and unzip: they are the independent check on our zips");

const file = (name: string, data: Uint8Array | string): PackItem => { const b = new Blob([data as BlobPart]); return { name, dir: false, size: b.size, mtime: new Date(2026, 4, 6, 7, 8, 10).getTime(), open: async () => b }; };
const text = "the same line again and again\n".repeat(5000);
const noise = randomBytes(300_000);
const ITEMS = [file("read me.txt", text), { name: "folder", dir: true, size: 0, open: async () => new Blob([]) }, file("folder/ünïcode 数.bin", noise), file("folder/empty", ""), file("folder/photo.jpg", noise.subarray(0, 5000))];

async function pack(items: PackItem[], o: PackOpts = {}, tar = false): Promise<Uint8Array> {
  const parts: Uint8Array[] = [];
  await (tar ? writeTarGz : writeZip)(items, { write: async (c) => void parts.push(c.slice()) }, o);
  return new Uint8Array(await new Blob(parts as BlobPart[]).arrayBuffer());
}
const readAll = async (b: Uint8Array, pw?: string) => {
  const rd = blobReader(new Blob([b as BlobPart])), out = new Map<string, Buffer>();
  for (const e of (await readZip(rd))!) if (!e.dir) { const p: Uint8Array[] = []; for await (const c of zipEntry(rd, e, pw)) p.push(c.slice()); out.set(e.path, Buffer.concat(p)); }
  return out;
};
const onDisk = (b: Uint8Array, name = "t.zip") => { const d = mkdtempSync(join(tmpdir(), "fz-")); writeFileSync(join(d, name), b); return { d, f: join(d, name) }; };

describe("zip", () => {
  it("round trips, compresses what compresses and stores what doesn't", async () => {
    const b = await pack(ITEMS);
    expect(b.length).toBeLessThan(noise.length + 5000 + 4000);
    const r = await readAll(b);
    expect(r.get("read me.txt")!.toString()).toBe(text);
    expect(r.get("folder/ünïcode 数.bin")!.equals(noise)).toBe(true);
    expect(r.get("folder/empty")!.length).toBe(0);
  });
  it("is stopped by cancel", async () => {
    const ac = new AbortController();
    await expect(pack(ITEMS, { signal: ac.signal, onProgress: () => ac.abort() })).rejects.toMatchObject({ name: "AbortError" });
  });
  it.skipIf(!HAS_UNZIP)("unzip agrees", async () => {
    const { f, d } = onDisk(await pack(ITEMS));
    execFileSync("unzip", ["-tq", f]);
    execFileSync("unzip", ["-q", f, "read me.txt", "-d", d]);
    expect(readFileSync(join(d, "read me.txt"), "utf8")).toBe(text);
  });
  it("python agrees, dates and names included", async () => {
    const { f } = onDisk(await pack(ITEMS));
    const out = execFileSync("python3", ["-I", "-c", "import zipfile,sys;z=zipfile.ZipFile(sys.argv[1]);assert z.testzip() is None;print([(i.filename,i.file_size,i.date_time) for i in z.infolist()][2])", f], { encoding: "utf8" });
    expect(out).toContain("ünïcode 数.bin");
    expect(out).toContain("(2026, 5, 6, 7, 8, 10)");
  });
});

describe("password-protected zip", () => {
  it("round trips and hides the content", async () => {
    const b = await pack(ITEMS, { password: "correct horse 🐎" });
    expect(Buffer.from(b).includes(noise.subarray(100, 140))).toBe(false);
    const r = await readAll(b, "correct horse 🐎");
    expect(r.get("read me.txt")!.toString()).toBe(text);
    expect(r.get("folder/ünïcode 数.bin")!.equals(noise)).toBe(true);
    expect(r.get("folder/empty")!.length).toBe(0);
  });
  it("tells a missing password from a wrong one", async () => {
    const b = await pack(ITEMS, { password: "a" });
    await expect(readAll(b)).rejects.toMatchObject({ name: "PasswordError", wrong: false });
    await expect(readAll(b, "b")).rejects.toMatchObject({ name: "PasswordError", wrong: true });
  });
  it("notices a single changed byte", async () => {
    const b = await pack([file("a.bin", noise)], { password: "a" });
    b[2000]! ^= 1;
    await expect(readAll(b, "a")).rejects.toThrow(/changed or damaged/);
  });
  it.skipIf(!HAS_7Z)("7-Zip opens ours", async () => {
    const { f, d } = onDisk(await pack(ITEMS, { password: "s3cret pass" }));
    expect(execFileSync("7z", ["l", "-slt", f], { encoding: "utf8" })).toMatch(/Method = AES-256 Deflate/);
    execFileSync("7z", ["x", "-ps3cret pass", `-o${d}/out`, f], { stdio: "ignore" });
    expect(readFileSync(join(d, "out", "read me.txt"), "utf8")).toBe(text);
    expect(readFileSync(join(d, "out", "folder", "ünïcode 数.bin")).equals(noise)).toBe(true);
    expect(() => execFileSync("7z", ["t", "-pwrong", f], { stdio: "ignore" })).toThrow();
  });
  it.skipIf(!HAS_7Z)("we open 7-Zip's, at every key length", async () => {
    for (const m of ["AES128", "AES192", "AES256"]) {
      const { d } = onDisk(strToU8("x"), "unused");
      writeFileSync(join(d, "a.txt"), text);
      execFileSync("7z", ["a", "-tzip", `-mem=${m}`, "-ppw 1", join(d, "o.zip"), join(d, "a.txt")], { stdio: "ignore" });
      expect((await readAll(new Uint8Array(readFileSync(join(d, "o.zip"))), "pw 1")).get("a.txt")!.toString()).toBe(text);
    }
  });
  it.skipIf(!HAS_ZIP)("we open the old kind that zip makes", async () => {
    const { d } = onDisk(strToU8("x"), "unused");
    writeFileSync(join(d, "a.txt"), text);
    execFileSync("zip", ["-q", "-P", "old one", "o.zip", "a.txt"], { cwd: d });
    const b = new Uint8Array(readFileSync(join(d, "o.zip")));
    expect((await readAll(b, "old one")).get("a.txt")!.toString()).toBe(text);
    await expect(readAll(b, "nope")).rejects.toBeInstanceOf(PasswordError);
  });
});

describe("tar.gz", () => {
  const long = `${"deep-folder-name/".repeat(9)}файл.txt`;
  it("round trips long and non-Latin names", async () => {
    const a = await openAny(new File([(await pack([...ITEMS, file(long, "hi")], {}, true)) as BlobPart], "x.tar.gz"));
    expect(a.kind).toBe("tar.gz");
    expect(a.entries.map((e) => e.path)).toContain(long);
  });
  it("python agrees", async () => {
    const { f } = onDisk(await pack([...ITEMS, file(long, "hi")], {}, true), "t.tar.gz");
    const out = execFileSync("python3", ["-I", "-c", "import tarfile,sys;t=tarfile.open(sys.argv[1]);print(t.extractfile(sys.argv[2]).read(), t.getmember('folder/empty').size, len(t.extractfile('read me.txt').read()))", f, long], { encoding: "utf8" });
    expect(out.trim()).toBe(`b'hi' 0 ${text.length}`);
  });
});

describe("unpacking", () => {
  const unzip = async (zip: Uint8Array, name = "bundle.zip", password?: string) => {
    const v = mem();
    await v.write(name, new Blob([zip as BlobPart]));
    const r = await extractTo({ vol: v, path: name }, { vol: v, path: "" }, { password });
    await v.removeFile(name);
    return { ...r, tree: await dump(v) };
  };
  it("goes into a folder named after the archive", async () => {
    const r = await unzip(zipSync({ "a.txt": strToU8("A"), "d/b.txt": strToU8("B") }));
    expect(r.tree).toEqual({ "bundle/": "", "bundle/a.txt": "A", "bundle/d/": "", "bundle/d/b.txt": "B" });
  });
  it("doesn't nest a folder in a folder", async () => {
    expect(Object.keys((await unzip(zipSync({ "trip/a.txt": strToU8("A"), "trip/b.txt": strToU8("B") }))).tree)).toEqual(["trip/", "trip/a.txt", "trip/b.txt"]);
  });
  it("never writes outside the folder", async () => {
    const r = await unzip(zipSync({ "../evil.txt": strToU8("x"), "/etc/passwd": strToU8("x"), "C:\\win.ini": strToU8("x"), "a/../../b": strToU8("x"), "..\\w.txt": strToU8("x"), "ok.txt": strToU8("fine"), "other.txt": strToU8("fine") }));
    expect(r.tree).toEqual({ "bundle/": "", "bundle/ok.txt": "fine", "bundle/other.txt": "fine" });
    expect(r.refused).toHaveLength(5);
  });
  it("cleans names and keeps both of two that differ only in case", async () => {
    expect(safePath("a/./b//c")).toBe("a/b/c");
    expect(safePath("CON.txt")).toBe("_CON.txt");
    expect(safePath(".fylz-bin/x")).toBe("_.fylz-bin/x");
    const r = await unzip(zipSync({ "A.txt": strToU8("1"), "a.txt": strToU8("2") }));
    expect(r.tree).toEqual({ "bundle/": "", "bundle/A.txt": "1", "bundle/a (2).txt": "2" });
  });
  it("refuses a zip whose entries share bytes, and one that unpacks to far too much", async () => {
    const one = zipSync({ "a.bin": new Uint8Array(200_000) });
    // The same central record 400 times: a small zip that claims far more packed data than it has.
    const dv = new DataView(one.buffer, one.byteOffset), eo = one.length - 22, at = dv.getUint32(eo + 16, true), rec = one.slice(at, eo);
    const big = new Uint8Array(at + rec.length * 400 + 22);
    big.set(one.subarray(0, at)); for (let i = 0; i < 400; i++) big.set(rec, at + i * rec.length);
    big.set(one.subarray(eo), at + rec.length * 400);
    const bv = new DataView(big.buffer); bv.setUint16(at + rec.length * 400 + 10, 400, true); bv.setUint32(at + rec.length * 400 + 12, rec.length * 400, true);
    await expect(openAny(new File([big], "bomb.zip"))).rejects.toThrow(/overflow/);
    await expect(guard({ kind: "zip", locked: false, refused: [], close() {}, entries: [{ path: "x", dir: false, size: 2 ** 40, locked: false, read: async function* () {} }] }, 40_000)).rejects.toThrow(/far more/);
  });
  it("stops an entry that lies about its size", async () => {
    const z = zipSync({ "a.txt": strToU8(text) }), dv = new DataView(z.buffer, z.byteOffset), at = dv.getUint32(z.length - 6, true);
    dv.setUint32(at + 24, 10, true);
    await expect(unzip(z)).rejects.toThrow(/bigger than/);
  });
  it("leaves nothing behind when it fails", async () => {
    const v = mem();
    const z = await pack(ITEMS, { password: "x" });
    await v.write("l.zip", new Blob([z as BlobPart]));
    await expect(extractTo({ vol: v, path: "l.zip" }, { vol: v, path: "" }, { password: "y" })).rejects.toBeInstanceOf(PasswordError);
    expect(Object.keys(await dump(v))).toEqual(["l.zip"]);
  });
  it("opens the repo's own fixtures", async () => {
    for (const n of ["sample.zip", "sample.tar", "sample.tar.gz", "sample.txt.gz"]) {
      const a = await openAny(fixture(n));
      expect(a.entries.length, n).toBeGreaterThan(0);
      for (const e of a.entries) if (!e.dir) for await (const c of e.read()) expect(c).toBeInstanceOf(Uint8Array);
    }
  });
});
