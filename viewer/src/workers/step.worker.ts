/// <reference lib="webworker" />
// occt-import-js is LGPL-2.1: it only ever loads inside this lazily created worker (see LICENSES.md).
import occtimportjs from "occt-import-js";
import { packResult, STEP_PARAMS, type StepMeshData, type StepNode } from "../plugins/step/helpers";

export interface StepWorkerIn { buf: ArrayBuffer; wasmUrl: string }
export type StepWorkerOut =
  | { type: "progress"; text: string }
  | { type: "done"; root: StepNode; meshes: StepMeshData[]; ms: number }
  | { type: "error"; error: string };

const post = (m: StepWorkerOut, transfer: Transferable[] = []) => (self as unknown as Worker).postMessage(m, transfer);

self.onmessage = async (e: MessageEvent<StepWorkerIn>) => {
  try {
    post({ type: "progress", text: "Loading CAD engine…" });
    const occt = await occtimportjs({ locateFile: (f: string) => (f.endsWith(".wasm") ? e.data.wasmUrl : f) });
    post({ type: "progress", text: "Tessellating…" });
    const t0 = performance.now();
    const res = occt.ReadStepFile(new Uint8Array(e.data.buf), { ...STEP_PARAMS });
    if (!res.success) { post({ type: "error", error: "Open CASCADE could not read this STEP file (invalid or unsupported content)." }); return; }
    if (!res.meshes.length) { post({ type: "error", error: "This STEP file contains no solid or surface geometry to display." }); return; }
    post({ type: "progress", text: "Preparing meshes…" });
    const out = packResult(res);
    const transfer: Transferable[] = [];
    for (const m of out.meshes) { transfer.push(m.position.buffer, m.index.buffer); if (m.normal) transfer.push(m.normal.buffer); }
    post({ type: "done", ...out, ms: performance.now() - t0 }, transfer);
  } catch (err) {
    post({ type: "error", error: String((err as Error)?.message ?? err) });
  }
};
