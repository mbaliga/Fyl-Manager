// Pure helpers for the STEP viewer (no DOM, no WebGL): kept separate so they can be unit-tested in Node.
import * as THREE from "three";

/** Mesh as posted by the worker (typed arrays, transferable). */
export interface StepMeshData {
  name: string;
  /** Linear-sRGB colour from the STEP file, if any. */
  color: [number, number, number] | null;
  position: Float32Array;
  normal: Float32Array | null;
  index: Uint32Array;
}
export interface StepNode { name: string; meshes: number[]; children: StepNode[] }

export interface PartRow {
  id: number;
  name: string;
  depth: number;
  /** Mesh indices belonging to this row, including all descendants. */
  meshes: number[];
  isGroup: boolean;
}

/** Tessellation parameters. Documented in DECISIONS.md. */
export const STEP_PARAMS = {
  linearUnit: "millimeter",
  linearDeflectionType: "bounding_box_ratio",
  linearDeflection: 0.001,
  angularDeflection: 0.5,
} as const;

/** Flatten the occt node tree into display rows (depth-first). Nameless wrapper nodes are skipped. Unreferenced meshes land in "Other". */
export function flattenParts(root: StepNode, meshNames: string[]): PartRow[] {
  const rows: PartRow[] = [];
  const seen = new Set<number>();
  const collect = (n: StepNode): number[] => [...n.meshes, ...n.children.flatMap(collect)];
  const walk = (n: StepNode, depth: number) => {
    const all = collect(n);
    const label = n.name.trim();
    const isGroup = n.children.length > 0 && n.meshes.length === 0;
    let d = depth;
    if (label && all.length) {
      rows.push({ id: rows.length, name: label, depth, meshes: all, isGroup });
      d = depth + 1;
    } else if (!label && n.meshes.length) {
      rows.push({ id: rows.length, name: meshNames[n.meshes[0]!] || `Part ${rows.length + 1}`, depth, meshes: n.meshes.slice(), isGroup: false });
    }
    n.meshes.forEach((m) => seen.add(m));
    for (const c of n.children) walk(c, d);
  };
  walk(root, 0);
  const orphans = meshNames.map((_, i) => i).filter((i) => !seen.has(i));
  if (orphans.length) rows.push({ id: rows.length, name: "Other", depth: 0, meshes: orphans, isGroup: false });
  return rows;
}

/** Convert one worker mesh to a three.js geometry. Normals are computed when the file has none. */
export function meshToGeometry(m: StepMeshData): THREE.BufferGeometry {
  const g = new THREE.BufferGeometry();
  g.setAttribute("position", new THREE.BufferAttribute(m.position, 3));
  if (m.normal && m.normal.length === m.position.length) g.setAttribute("normal", new THREE.BufferAttribute(m.normal, 3));
  g.setIndex(new THREE.BufferAttribute(m.index, 1));
  if (!g.getAttribute("normal")) g.computeVertexNormals();
  g.computeBoundingBox();
  g.computeBoundingSphere();
  return g;
}

export const DEFAULT_PART_COLOR = 0x8ea4bd;

export function meshMaterial(color: [number, number, number] | null): THREE.MeshStandardMaterial {
  const mat = new THREE.MeshStandardMaterial({ color: DEFAULT_PART_COLOR, metalness: 0.15, roughness: 0.55, side: THREE.DoubleSide });
  if (color) mat.color.setRGB(color[0], color[1], color[2]); // occt-import-js reports linear values
  return mat;
}

/** True if the first bytes look like a STEP file (`ISO-10303-21;`, BOM tolerated). */
export function sniffStepHeader(head: Uint8Array): boolean {
  const s = new TextDecoder("utf-8").decode(head.subarray(0, 64)).replace(/^\uFEFF/, "");
  return /^ISO-10303-21\s*;/.test(s);
}

export function fmtMm(n: number): string {
  const a = Math.abs(n);
  return a >= 1000 ? n.toFixed(0) : a >= 100 ? n.toFixed(1) : n.toFixed(2);
}

/** Convert the occt-import-js JSON result into transferable typed arrays. */
export function packResult(res: {
  root: StepNode;
  meshes: { name?: string; color?: number[]; attributes: { position: { array: ArrayLike<number> }; normal?: { array: ArrayLike<number> } }; index: { array: ArrayLike<number> } }[];
}): { root: StepNode; meshes: StepMeshData[] } {
  const meshes = res.meshes.map((m): StepMeshData => ({
    name: m.name ?? "",
    color: m.color && m.color.length >= 3 ? [m.color[0]!, m.color[1]!, m.color[2]!] : null,
    position: Float32Array.from(m.attributes.position.array),
    normal: m.attributes.normal ? Float32Array.from(m.attributes.normal.array) : null,
    index: Uint32Array.from(m.index.array),
  }));
  return { root: res.root, meshes };
}
