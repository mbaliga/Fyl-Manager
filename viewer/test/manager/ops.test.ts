import { describe, expect, it } from "vitest";
import { cleanName, freeName, nameProblem, splitName } from "../../src/manager/vfs/paths";
import { binItems, remove, rename, renameMany, restore, shred, transfer } from "../../src/manager/ops/ops";
import { readNotes, setNote } from "../../src/manager/ops/notes";
import { dump, mem, put, ref } from "./util";

describe("names", () => {
  it("adds counters before the extension", () => {
    expect(freeName("a.txt", new Set())).toBe("a.txt");
    expect(freeName("a.txt", new Set(["a.txt"]))).toBe("a (2).txt");
    expect(freeName("a (2).txt", new Set(["a (2).txt"]))).toBe("a (3).txt");
    expect(freeName("x.tar.gz", new Set(["x.tar.gz"]))).toBe("x (2).tar.gz");
    expect(freeName("v1.2 notes", new Set(["v1.2 notes"]), true)).toBe("v1.2 notes (2)");
    expect(freeName("Photo.JPG", new Set(["photo.jpg"]))).toBe("Photo (2).JPG");
    expect(splitName(".env")).toEqual([".env", ""]);
  });
  it("refuses names that some system can't hold, and cleans them", () => {
    for (const n of ["", " ", ".", "..", "a/b", "a\\b", "a:b", "a.", "nul", "COM1.txt", ".fylz-bin", "x".repeat(300)]) { expect(nameProblem(n), n).not.toBeNull(); expect(nameProblem(cleanName(n)), n).toBeNull(); }
    for (const n of ["a.txt", ".env", "résumé 数.pdf", "console.log"]) expect(nameProblem(n)).toBeNull();
  });
});

const setup = async (hooks = {}) => {
  const v = mem("a", hooks);
  await put(v, "one.txt", "1"); await put(v, "trip/a.txt", "A"); await put(v, "trip/deep/b.txt", "B"); await v.mkdir("trip/empty"); await v.mkdir("to");
  return v;
};
const START = { "one.txt": "1", "trip/": "", "trip/a.txt": "A", "trip/deep/": "", "trip/deep/b.txt": "B", "trip/empty/": "", "to/": "" };

describe("copy and move", () => {
  it("copies a tree and undoes into the bin", async () => {
    const v = await setup();
    const r = await transfer([ref(v, "trip", true), ref(v, "one.txt")], { vol: v, path: "to" }, { move: false });
    expect(await dump(v)).toEqual({ ...START, "to/trip/": "", "to/trip/a.txt": "A", "to/trip/deep/": "", "to/trip/deep/b.txt": "B", "to/trip/empty/": "", "to/one.txt": "1" });
    await r.undo!();
    expect(await dump(v)).toEqual(START);
    expect(await binItems(v)).toHaveLength(2);
  });
  it("moves a tree and undoes to exactly what was there", async () => {
    const v = await setup();
    const r = await transfer([ref(v, "trip", true)], { vol: v, path: "to" }, { move: true });
    expect(await dump(v)).toEqual({ "one.txt": "1", "to/": "", "to/trip/": "", "to/trip/a.txt": "A", "to/trip/deep/": "", "to/trip/deep/b.txt": "B", "to/trip/empty/": "" });
    await r.undo!();
    expect(await dump(v)).toEqual(START);
  });
  it("never overwrites: keep both, skip, or send the old one to the bin", async () => {
    for (const [conflict, want] of [["both", { "to/one.txt": "old", "to/one (2).txt": "1" }], ["skip", { "to/one.txt": "old" }], ["replace", { "to/one.txt": "1" }]] as const) {
      const v = await setup();
      await put(v, "to/one.txt", "old");
      const r = await transfer([ref(v, "one.txt")], { vol: v, path: "to" }, { move: false, conflict });
      expect(await dump(v, "to")).toEqual(want);
      expect(r.skipped).toEqual(conflict === "skip" ? ["one.txt"] : []);
      if (conflict === "replace") {
        const [b] = await binItems(v);
        await restore(v, [b!.id]);
        expect(await dump(v, "to")).toEqual({ "to/one.txt": "1", "to/one (2).txt": "old" });
      }
    }
  });
  it("copying next to itself makes a second one", async () => {
    const v = await setup();
    await transfer([ref(v, "one.txt")], { vol: v, path: "" }, { move: false, conflict: "replace" });
    expect(await dump(v)).toMatchObject({ "one.txt": "1", "one (2).txt": "1" });
  });
  it("won't put a folder inside itself, and moving to where it already is does nothing", async () => {
    const v = await setup();
    await expect(transfer([ref(v, "trip", true)], { vol: v, path: "trip/deep" }, { move: true })).rejects.toThrow(/inside itself/);
    await transfer([ref(v, "trip", true)], { vol: v, path: "" }, { move: true });
    expect(await dump(v)).toEqual(START);
  });
  it("a folder already covers what is selected inside it", async () => {
    const v = await setup();
    await transfer([ref(v, "trip", true), ref(v, "trip/a.txt")], { vol: v, path: "to" }, { move: true });
    expect(await dump(v, "to")).toEqual({ "to/trip/": "", "to/trip/a.txt": "A", "to/trip/deep/": "", "to/trip/deep/b.txt": "B", "to/trip/empty/": "" });
  });
  it("moves between two places only after every copy has been checked", async () => {
    const v = await setup(), w = mem("b");
    const r = await transfer([ref(v, "trip", true)], { vol: w, path: "" }, { move: true });
    expect(await dump(w)).toEqual({ "trip/": "", "trip/a.txt": "A", "trip/deep/": "", "trip/deep/b.txt": "B", "trip/empty/": "" });
    expect(await dump(v)).toEqual({ "one.txt": "1", "to/": "" });
    await r.undo!();
    expect(await dump(v)).toEqual(START);
    expect(await dump(w)).toEqual({});
  });
});

describe("nothing is ever lost", () => {
  it("cancel, at every possible moment, leaves everything exactly as it was", async () => {
    for (const move of [false, true]) for (const other of [false, true]) for (let stop = 1; stop < 12; stop++) {
      const v = await setup(), w = other ? mem("b") : v, ac = new AbortController();
      let n = 0;
      const op = transfer([ref(v, "one.txt"), ref(v, "trip", true)], { vol: w, path: other ? "" : "to" }, { move, signal: ac.signal, onProgress: () => { if (++n === stop) ac.abort(); } });
      const res = await op.then(() => "done", (e: Error) => e.name);
      if (res !== "done") { expect(res).toBe("AbortError"); expect(await dump(v), `${move} ${other} ${stop}`).toEqual(START); if (other) expect(await dump(w)).toEqual({}); }
    }
  });
  it("a disk that fills up, at every possible write, leaves everything exactly as it was", async () => {
    for (const move of [false, true]) for (let fail = 1; fail < 8; fail++) {
      let n = 0, armed = false;
      const v = await setup(), w = mem("b", { onWrite: () => { if (armed && ++n === fail) throw new DOMException("full", "QuotaExceededError"); } });
      await put(w, "one.txt", "theirs");
      armed = true;
      const res = await transfer([ref(v, "one.txt"), ref(v, "trip", true)], { vol: w, path: "" }, { move, conflict: "replace" }).then(() => "done", (e: Error) => e.name);
      armed = false;
      if (res !== "done") { expect(await dump(v), `${move} ${fail}`).toEqual(START); expect(await dump(w)).toEqual({ "one.txt": "theirs" }); }
    }
  });
  it("if the original can't be removed after a move, both stay and it says so", async () => {
    let block = false;
    const v = await setup({ onRemove: (n: string) => { if (block && n === "a.txt") throw new DOMException("locked", "NoModificationAllowedError"); } }), w = mem("b");
    block = true;
    const r = await transfer([ref(v, "trip", true)], { vol: w, path: "" }, { move: true });
    expect(r.warnings[0]).toMatch(/copied, but the original/);
    expect((await dump(w))["trip/a.txt"]).toBe("A");
    expect((await dump(v))["trip/a.txt"]).toBe("A");
  });
  it("a failed write leaves no half file", async () => {
    let n = 0;
    const v = mem("a", { onWrite: () => { if (++n === 2) throw new Error("gone"); } });
    await expect(v.write("big.bin", new Blob([new Uint8Array(3 << 20)]))).rejects.toThrow("gone");
    expect(await dump(v)).toEqual({});
  });
  it("write refuses an existing name; overwrite keeps the old content if it fails", async () => {
    let bad = false;
    const v = mem("a", { onWrite: () => { if (bad) throw new Error("gone"); } });
    await put(v, "a.txt", "old");
    await expect(v.write("a.txt", new Blob(["new"]))).rejects.toThrow(/already exists/);
    bad = true;
    await expect(v.overwrite("a.txt", new Blob(["new"]))).rejects.toThrow("gone");
    expect(await (await v.file("a.txt")).text()).toBe("old");
  });
});

describe("rename", () => {
  it("renames files and folders, refuses taken names, and can change only the case", async () => {
    const v = await setup();
    await rename(ref(v, "trip", true), "Trip");
    expect(Object.keys(await dump(v))).toContain("Trip/deep/b.txt");
    await expect(rename(ref(v, "one.txt"), "TO")).rejects.toThrow(/already exists/);
    await expect(rename(ref(v, "one.txt"), "a/b")).rejects.toThrow(/can't contain/);
    const r = await rename(ref(v, "one.txt"), "two.txt");
    await r.undo!();
    expect((await dump(v))["one.txt"]).toBe("1");
  });
  it("renames many, swaps included, and undoes them", async () => {
    const v = mem();
    for (const n of ["a", "b", "c"]) await put(v, n, n);
    const r = await renameMany([{ ref: ref(v, "a"), to: "b" }, { ref: ref(v, "b"), to: "a" }, { ref: ref(v, "c"), to: "d" }]);
    expect(await dump(v)).toEqual({ a: "b", b: "a", d: "c" });
    await r.undo!();
    expect(await dump(v)).toEqual({ a: "a", b: "b", c: "c" });
    await expect(renameMany([{ ref: ref(v, "a"), to: "c" }])).rejects.toThrow(/twice/);
    await expect(renameMany([{ ref: ref(v, "a"), to: "x" }, { ref: ref(v, "b"), to: "X" }])).rejects.toThrow(/twice/);
  });
});

describe("recycle bin", () => {
  it("deletes, lists, restores and shreds", async () => {
    const v = await setup();
    await remove([ref(v, "trip", true), ref(v, "one.txt")]);
    expect(await dump(v)).toEqual({ "to/": "" });
    const items = await binItems(v);
    expect(items.map((i) => i.name).sort()).toEqual(["one.txt", "trip"]);
    await restore(v, items.map((i) => i.id));
    expect(await dump(v)).toEqual(START);
    await remove([ref(v, "one.txt")]);
    await shred(v, (await binItems(v)).map((i) => i.id));
    expect(await binItems(v)).toEqual([]);
    expect((await dump(v))["one.txt"]).toBeUndefined();
  });
  it("restores into a folder that is gone, and beside a new file of the same name", async () => {
    const v = await setup();
    await remove([ref(v, "trip/a.txt")]);
    await remove([ref(v, "trip", true)]);
    const a = (await binItems(v)).find((i) => i.name === "a.txt")!;
    await restore(v, [a.id]);
    expect((await dump(v))["trip/a.txt"]).toBe("A");
    await remove([ref(v, "one.txt")]);
    await put(v, "one.txt", "new");
    await restore(v, [(await binItems(v)).find((i) => i.name === "one.txt")!.id]);
    expect(await dump(v)).toMatchObject({ "one.txt": "new", "one (2).txt": "1" });
  });
  it("undo of a delete", async () => {
    const v = await setup();
    const r = await remove([ref(v, "trip", true)]);
    await r.undo!();
    expect(await dump(v)).toEqual(START);
  });
  it("a folder with a bin of its own can still be deleted", async () => {
    const v = await setup();
    await put(v, "trip/.fylz-bin/x/info.json", "{}");
    await remove([ref(v, "trip", true)]);
    expect(Object.keys(await dump(v))).not.toContain("trip/");
  });
});

describe("notes", () => {
  it("a notes file that can't be read is left alone, not written over", async () => {
    const v = mem();
    await put(v, "a.txt"); await put(v, ".fylz-notes.json", '{"fylz":1,"files":{"b.txt":{"no');
    await expect(setNote(v, "a.txt", { note: "new" })).rejects.toThrow("can't be read");
    expect((await dump(v, "", true))[".fylz-notes.json"]).toBe('{"fylz":1,"files":{"b.txt":{"no');
    expect(await readNotes(v, "")).toEqual({});
  });
  it("follow a file when it is renamed, moved or copied, and leave no empty sheet behind", async () => {
    const v = await setup();
    await setNote(v, "one.txt", { note: " hello ", tags: ["#work", "work", ""] });
    expect(await readNotes(v, "")).toEqual({ "one.txt": { note: "hello", tags: ["work"] } });
    await rename(ref(v, "one.txt"), "two.txt");
    await transfer([ref(v, "two.txt")], { vol: v, path: "to" }, { move: true });
    expect(await readNotes(v, "to")).toEqual({ "two.txt": { note: "hello", tags: ["work"] } });
    expect(Object.keys(await dump(v, "", true))).not.toContain(".fylz-notes.json");
    await transfer([ref(v, "to", true)], { vol: v, path: "trip" }, { move: false });
    expect(await readNotes(v, "trip/to")).toEqual({ "two.txt": { note: "hello", tags: ["work"] } });
  });
});
