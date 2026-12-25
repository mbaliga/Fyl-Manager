import { describe, expect, it, vi } from "vitest";
import * as THREE from "three";
import { convert, familyOf, TARGETS, targetsFor, type Opts, type Out } from "../../src/manager/convert";
import { rowsToObjects, rowsCsv, typed, valueToRows, csvRows } from "../../src/manager/convert/rows";
import { convertData } from "../../src/manager/convert/data";
import { wav } from "../../src/manager/convert/audio";
import { readModel, writeModel } from "../../src/manager/convert/model";
import { openAny } from "../../src/manager/zip/extract";
import { fixture } from "./util";

const O: Opts = { edge: 0, quality: 0.9 };
const T = (f: keyof typeof TARGETS, id: string) => TARGETS[f].find((t) => t.id === id)!;
const text = async (o: Out[]) => (o[0]!.data as Blob).text();
const collect = async (o: Out) => { if (o.data instanceof Blob) return o.data; const p: BlobPart[] = []; await o.data({ write: async (c) => void p.push(c.slice() as BlobPart) }); return new Blob(p); };

describe("what can become what", () => {
  it("knows the families and leaves out what a file already is", () => {
    expect(["a.HEIC", "b.tar.gz", "c.yml", "d.exe", "noext"].map(familyOf)).toEqual(["image", "archive", "data", null, null]);
    expect(targetsFor("data", ["a.yml", "b.yaml"]).map((t) => t.id)).toEqual(["json", "toml", "csv", "xlsx"]);
    expect(targetsFor("data", ["a.yml", "b.json"]).map((t) => t.id)).toContain("yaml");
    expect(targetsFor("image", ["a.jpeg"]).map((t) => t.id)).toContain("jpg");
    expect(targetsFor("archive", ["a.tgz"]).map((t) => t.id)).toEqual(["zip"]);
  });
});

describe("tables", () => {
  it("keeps codes, long numbers and dates as they were written", () => {
    expect(["007", "42", "-1.5", "1e5", "12345678901234567890", "1.10", "true", "", "2026-01-02", "+49", ".5"].map(typed)).toEqual(["007", 42, -1.5, "1e5", "12345678901234567890", "1.10", true, null, "2026-01-02", "+49", ".5"]);
  });
  it("turns rows into objects and back", () => {
    const rows = csvRows('id,name,name,\n1,"a, b",x,y\n\n2,c,,\n').map((r) => r.map(typed));
    const v = rowsToObjects(rows);
    expect(v).toEqual([{ id: 1, name: "a, b", "name 2": "x", "column 4": "y" }, { id: 2, name: "c", "name 2": null, "column 4": null }]);
    expect(rowsCsv(valueToRows(v))).toBe('id,name,name 2,column 4\r\n1,"a, b",x,y\r\n2,c,,\r\n');
  });
  it("finds the table in other shapes", () => {
    expect(valueToRows([{ a: 1 }, { b: { c: 2 } }])).toEqual([["a", "b"], [1, null], [null, '{"c":2}']]);
    expect(valueToRows({ rows: [{ a: 1 }] })).toEqual([["a"], [1]]);
    expect(valueToRows({ a: 1, b: [1] })).toEqual([["key", "value"], ["a", 1], ["b", "[1]"]]);
    expect(valueToRows([1, 2])).toEqual([["value"], [1], [2]]);
  });
  it("csv becomes json", async () => {
    const v = JSON.parse(await text(await convert("table", [{ name: "table.csv", file: fixture("table.csv") }], T("table", "json"), O)));
    expect(v).toHaveLength(300);
    expect(v[0]).toEqual({ id: 1, name: "name 1", note: "quoted, with comma 1" });
  });
});

describe("data", () => {
  it("json, yaml and toml go round", () => {
    const v = { name: "fylz", list: [1, 2.5, "x"], nested: { ok: true, deep: { a: "1" } } };
    const y = convertData("a.json", JSON.stringify(v), "yaml");
    const t = convertData("a.yaml", y, "toml");
    expect(JSON.parse(convertData("a.toml", t, "json"))).toEqual(v);
    expect(JSON.parse(convertData("a.toml", convertData("a.json", '[{"a":null,"b":1}]', "toml"), "json"))).toEqual({ items: [{ b: 1 }] });
    expect(JSON.parse(convertData("a.jsonc", '{ // note\n"a":1,}', "json"))).toEqual({ a: 1 });
  });
  it("says that a file is broken instead of guessing", async () => {
    await expect(convert("data", [{ name: "broken.json", file: fixture("broken.json") }], T("data", "yaml"), O)).rejects.toThrow(/^broken\.json: it has a mistake/);
  });
});

describe("documents", () => {
  it("markdown becomes one self-contained page without live script", async () => {
    const o = await convert("markdown", [{ name: "notes.md", file: fixture("notes.md") }], T("markdown", "html"), O), h = await text(o);
    expect(o[0]!.name).toBe("notes.html");
    expect(h).toContain("<title>Title</title>");
    expect(h).toContain("<em>emphasis</em>");
    expect(h).not.toContain("<script");
  });
});

describe("audio", () => {
  it("writes a correct header and clips loud samples", async () => {
    const b = new DataView(await wav([new Float32Array([0, 1, -1, 2]), new Float32Array([0, 0.5, -0.5, -2])], 8000).arrayBuffer());
    expect(b.byteLength).toBe(44 + 16);
    expect([b.getUint32(24, true), b.getUint16(22, true), b.getUint32(40, true)]).toEqual([8000, 2, 16]);
    expect([b.getInt16(48, true), b.getInt16(50, true), b.getInt16(56, true), b.getInt16(58, true)]).toEqual([32767, 16383, 32767, -32768]);
  });
});

describe("3D", () => {
  const size = (o: THREE.Object3D) => new THREE.Box3().setFromObject(o).getSize(new THREE.Vector3()).toArray().map((n) => Math.round(n * 1000) / 1000);
  it("stl, obj and ply keep their shape", async () => {
    vi.stubGlobal("requestAnimationFrame", (f: () => void) => setTimeout(f, 0));
    for (const n of ["pyramid.stl", "cube.obj", "tri.ply"]) {
      const a = await readModel(n, await fixture(n).arrayBuffer());
      for (const to of ["stl", "obj", "ply"]) expect(size(await readModel(`x.${to}`, await (await writeModel(a, to)).arrayBuffer())), `${n} → ${to}`).toEqual(size(a));
    }
  });
});

describe("archives", () => {
  it("any readable archive becomes zip or tar.gz", async () => {
    for (const [n, to] of [["sample.zip", "tar.gz"], ["sample.tar.gz", "zip"], ["sample.tar", "zip"]] as const) {
      const [o] = await convert("archive", [{ name: n, file: fixture(n) }], T("archive", to), O);
      expect(o!.name).toBe(`sample.${to}`);
      const files = (a: Awaited<ReturnType<typeof openAny>>) => a.entries.filter((e) => !e.dir).map((e) => `${e.path} ${e.size}`).sort();
      expect(files(await openAny(new File([await collect(o!)], o!.name)))).toEqual(files(await openAny(fixture(n))));
    }
  });
});
