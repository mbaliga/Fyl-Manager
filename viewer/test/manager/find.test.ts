import { describe, expect, it } from "vitest";
import { NO_RULES, plan } from "../../src/manager/ops/bulk";
import { matcher, NO_QUERY, search } from "../../src/manager/search";
import { bringIn } from "../../src/manager/places";
import { setNote } from "../../src/manager/ops/notes";
import type { Entry } from "../../src/manager/vfs/volume";
import { dump, mem, put } from "./util";

describe("bulk rename rules", () => {
  const f = ["IMG_001.JPG", "IMG_002.JPG", "holiday notes.tar.gz"].map((name) => ({ name, dir: false, mtime: new Date(2026, 0, 9).getTime() }));
  const go = (r: Partial<typeof NO_RULES>, o?: Set<string>) => plan(f, { ...NO_RULES, ...r }, o).map((p) => p.to);
  it("finds, patterns, counts and changes letters without touching the extension", () => {
    expect(go({ find: "IMG_", replace: "Goa " })).toEqual(["Goa 001.JPG", "Goa 002.JPG", "holiday notes.tar.gz"]);
    expect(go({ pattern: "Trip {n}", start: 9 })).toEqual(["Trip 09.JPG", "Trip 10.JPG", "Trip 11.tar.gz"]);
    expect(go({ pattern: "{date} {name}", letters: "title" })[2]).toBe("2026-01-09 Holiday Notes.tar.gz");
    expect(go({ find: "(\\d+)", replace: "[$1]", regex: true })[0]).toBe("IMG_[001].JPG");
    expect(go({ find: "$", replace: "x" })[0]).toBe("IMG_001.JPG");
    expect(plan([{ name: "a.b", dir: false }], { ...NO_RULES, find: "a", replace: "$&" })[0]!.to).toBe("$&.b");
  });
  it("says what would go wrong", () => {
    expect(plan(f, { ...NO_RULES, pattern: "same" }).map((p) => p.problem)).toEqual(["Two files would share this name", "Two files would share this name", null]);
    expect(plan(f, NO_RULES, new Set(["img_001.jpg"]))[0]!.problem).toMatch(/share/);
    expect(plan(f, { ...NO_RULES, find: "(", regex: true })[0]!.problem).toMatch(/isn't complete/);
    expect(plan(f, { ...NO_RULES, pattern: "a/b" })[0]!.problem).toMatch(/can't contain/);
  });
});

describe("search", () => {
  const e = (name: string, x: Partial<Entry> = {}): Entry => ({ name, path: name, dir: false, ...x });
  it("matches words in any order, accents aside, extensions, tags and notes", () => {
    const m = (text: string) => matcher({ ...NO_QUERY, text });
    expect(m("resume 2026")(e("2026 Résumé.pdf"))).toBe(true);
    expect(m("resume .doc")(e("Résumé.pdf"))).toBe(false);
    expect(m(".pdf")(e("Résumé.PDF"))).toBe(true);
    expect(m("#wo")(e("x"), ["work"])).toBe(true);
    expect(m("invoice")(e("scan.jpg"), [], "Invoice from June")).toBe(true);
  });
  it("filters by kind, date and size", () => {
    const now = Date.now();
    expect(matcher({ ...NO_QUERY, kind: "image" })(e("a.heic"))).toBe(true);
    expect(matcher({ ...NO_QUERY, kind: "folder" })(e("a.heic"))).toBe(false);
    expect(matcher({ ...NO_QUERY, when: "week" }, now)(e("a", { mtime: now - 8 * 864e5 }))).toBe(false);
    expect(matcher({ ...NO_QUERY, big: "medium" })(e("a", { size: 5 << 20 }))).toBe(true);
  });
  it("walks the tree, near folders first, and stops when told", async () => {
    const v = mem();
    for (const p of ["z/deep/pic one.png", "pic two.png", "z/pic three.png", "z/deep/other.txt"]) await put(v, p);
    await setNote(v, "z/deep/other.txt", { tags: ["pic"] });
    const got: string[] = [];
    const run = (q: object, from = "") => search(v, from, { ...NO_QUERY, ...q }, (h) => got.push(...h.map((x) => x.path)), new AbortController().signal);
    await run({ text: "pic" });
    expect(got).toEqual(["pic two.png", "z/pic three.png", "z/deep/pic one.png"]);
    got.length = 0; await run({ text: "#pic" }); expect(got).toEqual(["z/deep/other.txt"]);
    got.length = 0; await run({ text: "pic", deep: false }); expect(got).toEqual(["pic two.png"]);
    got.length = 0; await run({ kind: "image", big: "small" }, "z"); expect(got).toHaveLength(2);
    const ac = new AbortController(); ac.abort();
    expect(await search(v, "", { ...NO_QUERY, text: "pic" }, () => { throw new Error("no"); }, ac.signal)).toMatchObject({ looked: 0 });
  });
});

describe("bringing files in", () => {
  const f = (name: string, t = name) => new File([t], name, { lastModified: 1000 });
  it("keeps folders together and never replaces", async () => {
    const v = mem();
    await put(v, "a.txt", "mine"); await put(v, "dir/x", "mine");
    const r = await bringIn([{ path: "a.txt", file: f("a.txt") }, { path: "a.txt", file: f("a.txt", "second") }, { path: "dir/one", file: f("one") }, { path: "dir/sub/two", file: f("two") }, { path: "dir/none", file: null }], v, "");
    expect(await dump(v)).toEqual({ "a.txt": "mine", "a (2).txt": "a.txt", "a (3).txt": "second", "dir/": "", "dir/x": "mine", "dir (2)/": "", "dir (2)/one": "one", "dir (2)/sub/": "", "dir (2)/sub/two": "two", "dir (2)/none/": "" });
    expect(r.files).toBe(4);
    expect(r.made.map((m) => m.path)).toEqual(["a (2).txt", "a (3).txt", "dir (2)"]);
  });
  it("keeps what arrived when the storage fills up", async () => {
    let n = 0;
    const v = mem("a", { onWrite: () => { if (++n === 2) throw new DOMException("full", "QuotaExceededError"); } });
    const r = await bringIn([{ path: "a", file: f("a") }, { path: "b", file: f("b") }], v, "");
    expect(r.stopped?.name).toBe("QuotaExceededError");
    expect(await dump(v)).toEqual({ a: "a" });
  });
});
