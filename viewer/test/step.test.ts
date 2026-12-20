import { describe, expect, it } from "vitest";
import { createRequire } from "node:module";
import { BlobSource } from "../src/core/source";
import { detect } from "../src/core/detect";
import { createRegistry } from "../src/plugins";
import { flattenParts, meshToGeometry, meshMaterial, packResult, sniffStepHeader, STEP_PARAMS, fmtMm, type StepNode } from "../src/plugins/step/helpers";
import { generateStep } from "../scripts/step-gen";
import { fixtureBytes, fixtureSource } from "./util";

const src = (name: string, bytes: Uint8Array) => new BlobSource(new Blob([bytes as BlobPart]), name);

describe("STEP detection", () => {
  it("assembly.step → model/step → step plugin at L3 (above text), Text/Hex still offered", async () => {
    const d = await detect(fixtureSource("assembly.step"));
    expect(d.info.detected).toBe("model/step");
    const reg = createRegistry();
    const best = reg.best(d.info, d.head)!;
    expect(best.plugin.id).toBe("step");
    expect(best.match.level).toBe(3);
    const ids = reg.openAs(d.info, d.head).map((c) => c.plugin.id);
    expect(ids[0]).toBe("step");
    expect(ids).toContain("text");
    expect(ids).toContain("hex");
  });
  it("sniffs the ISO-10303-21 header even with a wrong or missing extension", async () => {
    const bytes = fixtureBytes("assembly.step");
    for (const name of ["model.txt", "model", "MODEL.STP", "model.stp"]) {
      const d = await detect(src(name, bytes));
      expect(d.info.detected, name).toBe("model/step");
      expect(createRegistry().best(d.info, d.head)?.plugin.id).toBe("step");
    }
  });
  it("a plain text file is not mistaken for STEP", async () => {
    const d = await detect(fixtureSource("hello.txt"));
    expect(d.info.detected).toBe("text/plain");
  });
  it("header sniff helper", () => {
    const e = (s: string) => new TextEncoder().encode(s);
    expect(sniffStepHeader(e("ISO-10303-21;\nHEADER;"))).toBe(true);
    expect(sniffStepHeader(e("\uFEFFISO-10303-21 ;"))).toBe(true);
    expect(sniffStepHeader(e("solid cube"))).toBe(false);
  });
});

describe("STEP helpers", () => {
  const node = (name: string, meshes: number[] = [], children: StepNode[] = []): StepNode => ({ name, meshes, children });
  it("flattens the node tree into rows (skipping nameless wrappers, adding orphans)", () => {
    const root = node("", [], [node("Assembly", [], [node("Base", [0]), node("Sub", [], [node("Pin", [1])])])]);
    const rows = flattenParts(root, ["a", "b", "c"]);
    expect(rows.map((r) => [r.name, r.depth, r.meshes, r.isGroup])).toEqual([
      ["Assembly", 0, [0, 1], true], ["Base", 1, [0], false], ["Sub", 1, [1], true], ["Pin", 2, [1], false], ["Other", 0, [2], false],
    ]);
  });
  it("names nameless leaf nodes after the mesh", () => {
    expect(flattenParts(node("", [0]), ["Solid 1"]).map((r) => r.name)).toEqual(["Solid 1"]);
  });
  it("mesh → BufferGeometry (computes normals if missing) and colour → linear material", () => {
    const g = meshToGeometry({ name: "t", color: null, position: new Float32Array([0, 0, 0, 1, 0, 0, 0, 1, 0]), normal: null, index: new Uint32Array([0, 1, 2]) });
    expect(g.index!.count).toBe(3);
    expect(Array.from(g.getAttribute("normal").array.slice(0, 3))).toEqual([0, 0, 1]);
    expect(g.boundingBox!.max.x).toBe(1);
    const m = meshMaterial([1, 0, 0]);
    expect([m.color.r, m.color.g, m.color.b]).toEqual([1, 0, 0]);
    expect(meshMaterial(null).color.getHex()).not.toBe(0);
    expect(fmtMm(60)).toBe("60.00");
    expect(fmtMm(1234.5)).toMatch(/^123[45]$/);
  });
});

describe("occt-import-js on the fixture (real WASM, Node)", () => {
  it("tessellates two products with colours and a 60×40×40 mm bounding box", async () => {
    const occt = await createRequire(import.meta.url)("occt-import-js")();
    const res = occt.ReadStepFile(fixtureBytes("assembly.step"), { ...STEP_PARAMS });
    expect(res.success).toBe(true);
    const names = res.meshes.map((m: { name: string }) => m.name).sort();
    expect(names).toEqual(["Base plate", "Pin"]);
    const { meshes, root } = packResult(res);
    expect(meshes.every((m) => m.color)).toBe(true);
    const rows = flattenParts(root, meshes.map((m) => m.name));
    expect(rows.map((r) => r.name)).toEqual(["Fylz Assembly", "Base plate", "Pin"]);
    const mn = [Infinity, Infinity, Infinity], mx = [-Infinity, -Infinity, -Infinity];
    for (const m of meshes) for (let i = 0; i < m.position.length; i++) { const a = i % 3; mn[a] = Math.min(mn[a]!, m.position[i]!); mx[a] = Math.max(mx[a]!, m.position[i]!); }
    expect(mx.map((v, i) => Math.round(v - mn[i]!))).toEqual([60, 40, 40]);
  }, 60_000);
  it("reports failure for garbage that has the STEP header", async () => {
    const occt = await createRequire(import.meta.url)("occt-import-js")();
    const res = occt.ReadStepFile(new TextEncoder().encode("ISO-10303-21;\nHEADER;\nENDSEC;\nDATA;\nENDSEC;\nEND-ISO-10303-21;\n"), { ...STEP_PARAMS });
    expect(res.success && res.meshes.length > 0).toBe(false);
  }, 60_000);
  it("generator is deterministic", () => {
    expect(generateStep("A", [])).toBe(generateStep("A", []));
  });
});
