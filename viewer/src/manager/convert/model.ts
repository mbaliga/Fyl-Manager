import * as THREE from "three";
import { GLTFLoader } from "three/examples/jsm/loaders/GLTFLoader.js";
import { OBJLoader } from "three/examples/jsm/loaders/OBJLoader.js";
import { PLYLoader } from "three/examples/jsm/loaders/PLYLoader.js";
import { STLLoader } from "three/examples/jsm/loaders/STLLoader.js";
import { GLTFExporter } from "three/examples/jsm/exporters/GLTFExporter.js";
import { OBJExporter } from "three/examples/jsm/exporters/OBJExporter.js";
import { PLYExporter } from "three/examples/jsm/exporters/PLYExporter.js";
import { STLExporter } from "three/examples/jsm/exporters/STLExporter.js";
import { extOf } from "../../core/detect";
import type { StepWorkerOut } from "../../workers/step.worker";

const plain = () => new THREE.MeshStandardMaterial({ color: 0xb8bcc8, roughness: 0.7 });
const mesh = (g: THREE.BufferGeometry) => { if (!g.getAttribute("normal")) g.computeVertexNormals(); const m = plain(); if (g.getAttribute("color")) { m.vertexColors = true; m.color.set(0xffffff); } return new THREE.Mesh(g, m); };

async function readStep(buf: ArrayBuffer, signal?: AbortSignal): Promise<THREE.Object3D> {
  const w = new Worker(new URL("../../workers/step.worker.ts", import.meta.url), { type: "module" });
  try {
    const r = await new Promise<StepWorkerOut & { type: "done" }>((ok, no) => {
      signal?.addEventListener("abort", () => no(new DOMException("Cancelled", "AbortError")));
      w.onerror = (e) => no(new Error(e.message || "the CAD engine stopped"));
      w.onmessage = (e: MessageEvent<StepWorkerOut>) => { if (e.data.type === "done") ok(e.data); else if (e.data.type === "error") no(new Error(e.data.error)); };
      w.postMessage({ buf, wasmUrl: new URL("./occt/occt-import-js.wasm", document.baseURI).href }, [buf]);
    });
    const { meshToGeometry, meshMaterial } = await import("../../plugins/step/helpers"), g = new THREE.Group();
    for (const m of r.meshes) { const x = new THREE.Mesh(meshToGeometry(m), meshMaterial(m.color)); x.name = m.name; g.add(x); }
    return g;
  } finally { w.terminate(); }
}

export async function readModel(name: string, buf: ArrayBuffer, signal?: AbortSignal): Promise<THREE.Object3D> {
  switch (extOf(name)) {
    case "stl": return mesh(new STLLoader().parse(buf));
    case "ply": { const g = new PLYLoader().parse(buf); if (!g.index) throw new Error("it is a cloud of points without surfaces"); return mesh(g); }
    case "obj": { const o = new OBJLoader().parse(new TextDecoder().decode(buf)); o.traverse((x) => { if ((x as THREE.Mesh).isMesh) (x as THREE.Mesh).material = plain(); }); return o; }
    case "glb": case "gltf": return new Promise((ok, no) => new GLTFLoader().parse(extOf(name) === "gltf" ? new TextDecoder().decode(buf) : buf, "", (g) => ok(g.scene), () => no(new Error("it can't be read, or keeps parts in other files"))));
    default: return readStep(buf, signal);
  }
}
export async function writeModel(o: THREE.Object3D, to: string): Promise<Blob> {
  o.updateMatrixWorld(true);
  let any = false; o.traverse((x) => { if ((x as THREE.Mesh).isMesh) any = true; });
  if (!any) throw new Error("it holds no surfaces");
  switch (to) {
    case "stl": return new Blob([new STLExporter().parse(o, { binary: true }) as unknown as BlobPart], { type: "model/stl" });
    case "obj": return new Blob([new OBJExporter().parse(o)], { type: "model/obj" });
    case "ply": return new Blob([new PLYExporter().parse(o, () => {}, { binary: true }) as unknown as BlobPart], { type: "model/ply" });
    default: return new Blob([(await new GLTFExporter().parseAsync(o, { binary: true })) as ArrayBuffer], { type: "model/gltf-binary" });
  }
}
export async function convertModel(f: File, to: string, signal?: AbortSignal): Promise<Blob> {
  const o = await readModel(f.name, await f.arrayBuffer(), signal);
  try { return await writeModel(o, to); } finally { o.traverse((x) => (x as THREE.Mesh).geometry?.dispose?.()); }
}
