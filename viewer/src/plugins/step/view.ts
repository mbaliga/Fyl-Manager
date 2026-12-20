// STEP (ISO 10303-21) viewer. Tessellation runs in a Web Worker (occt-import-js = Open CASCADE WASM, LGPL-2.1, lazy chunk).
import * as THREE from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";
import { el, formatBytes } from "../../lib/format";
import { ViewerError, type PluginModule, type ViewContext, type ViewHandle } from "../../core/types";
import type { StepWorkerIn, StepWorkerOut } from "../../workers/step.worker";
import { flattenParts, fmtMm, meshMaterial, meshToGeometry, type PartRow, type StepMeshData, type StepNode } from "./helpers";

const WATCHDOG_MS = 5 * 60_000;

interface Tessellated { root: StepNode; meshes: StepMeshData[]; ms: number }

/** Run the worker with a progress/cancel overlay. Rejects with ViewerError on failure, cancel, timeout or abort. */
function tessellate(ctx: ViewContext, buf: ArrayBuffer): Promise<Tessellated> {
  const overlay = el("div", { class: "fv-step-progress", role: "status", "data-testid": "step-progress" });
  const label = el("span", { "data-testid": "step-progress-text", text: "Starting…" });
  const timer = el("span", { class: "fv-muted", text: "0 s" });
  const cancel = el("button", { class: "fv-btn", type: "button", "data-act": "cancel", text: "Cancel" });
  overlay.append(el("div", { class: "fv-step-spinner", "aria-hidden": "true" }), label, timer, cancel);
  ctx.container.append(overlay);

  const worker = new Worker(new URL("../../workers/step.worker.ts", import.meta.url), { type: "module" });
  const t0 = performance.now();
  const tick = setInterval(() => { timer.textContent = `${Math.round((performance.now() - t0) / 1000)} s`; }, 500);
  return new Promise<Tessellated>((resolve, reject) => {
    const finish = (fn: () => void) => { clearInterval(tick); clearTimeout(dog); worker.terminate(); ctx.signal.removeEventListener("abort", onAbort); overlay.remove(); fn(); };
    const onAbort = () => finish(() => reject(new ViewerError("Cancelled")));
    const dog = setTimeout(() => finish(() => reject(new ViewerError("Tessellation took too long (over 5 minutes) and was stopped", "Try a smaller file or open it as Text."))), WATCHDOG_MS);
    ctx.signal.addEventListener("abort", onAbort);
    cancel.addEventListener("click", () => finish(() => reject(new ViewerError("Cancelled while tessellating"))));
    worker.onmessage = (e: MessageEvent<StepWorkerOut>) => {
      const m = e.data;
      if (m.type === "progress") label.textContent = m.text;
      else if (m.type === "done") finish(() => resolve(m));
      else finish(() => reject(new ViewerError(m.error)));
    };
    worker.onerror = (e) => finish(() => reject(new ViewerError(`The CAD engine crashed${e.message ? ` (${e.message})` : ""} — the file may be too complex for this device`)));
    const msg: StepWorkerIn = { buf, wasmUrl: new URL("./occt/occt-import-js.wasm", document.baseURI).href };
    worker.postMessage(msg, [buf]);
  });
}

const mod: PluginModule = {
  async mount(ctx: ViewContext): Promise<ViewHandle> {
    const { info } = ctx;
    if (ctx.file.size > 128 * 1024 * 1024) throw new ViewerError(`STEP file is too large to tessellate (${formatBytes(ctx.file.size)})`);
    // WebGL check first: fail fast (before spending seconds in the worker).
    let renderer: THREE.WebGLRenderer;
    try { renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true }); }
    catch { throw new ViewerError("WebGL is not available on this device"); }

    let result: Tessellated;
    try {
      const buf = await (await ctx.file.blob()).arrayBuffer();
      result = await tessellate(ctx, buf);
    } catch (e) { renderer.dispose(); throw e; }

    const { meshes: data, root: tree } = result;
    const rows = flattenParts(tree, data.map((m) => m.name));

    const geometries = data.map(meshToGeometry);
    const materials = data.map((m) => meshMaterial(m.color));
    const group = new THREE.Group();
    const objs = geometries.map((g, i) => { const o = new THREE.Mesh(g, materials[i]!); o.name = data[i]!.name; group.add(o); return o; });
    let tris = 0;
    for (const g of geometries) tris += g.index!.count / 3;
    const box = new THREE.Box3().setFromObject(group);
    const size = box.getSize(new THREE.Vector3()), center = box.getCenter(new THREE.Vector3());
    group.position.sub(center); // centre at origin
    const radius = Math.max(size.x, size.y, size.z, 1e-6);

    const root = el("div", { class: "fv-3d fv-step" });
    const main = el("div", { class: "fv-step-main" });
    const canvasHost = el("div", { class: "fv-3d-stage", "data-testid": "viewport" });
    const status = el("div", { class: "fv-statusbar", role: "status", "data-testid": "model-stats" },
      el("span", { "data-k": "bbox", text: `${fmtMm(size.x)} × ${fmtMm(size.y)} × ${fmtMm(size.z)} mm` }),
      el("span", { "data-k": "tris", text: `${tris.toLocaleString()} triangles` }),
      el("span", { "data-k": "parts", text: `${data.length.toLocaleString()} ${data.length === 1 ? "part" : "parts"}` }),
      el("span", { class: "fv-muted", text: `tessellated in ${(result.ms / 1000).toFixed(1)} s · drag to rotate · scroll to zoom` }));
    main.append(canvasHost, status);
    const panel = el("aside", { class: "fv-step-parts", "aria-label": "Parts", "data-testid": "parts-panel" });
    root.append(main, panel);
    ctx.container.append(root);

    renderer.setPixelRatio(Math.min(2, window.devicePixelRatio || 1));
    canvasHost.append(renderer.domElement);
    renderer.domElement.setAttribute("data-testid", "gl-canvas");

    const scene = new THREE.Scene();
    scene.add(group);
    scene.add(new THREE.HemisphereLight(0xffffff, 0x445566, 1.4));
    const dl = new THREE.DirectionalLight(0xffffff, 1.6); dl.position.set(3, 5, 4); scene.add(dl);
    const camera = new THREE.PerspectiveCamera(45, 1, radius / 1000, radius * 100);
    const controls = new OrbitControls(camera, renderer.domElement);
    controls.enableDamping = false;
    const home = () => { camera.position.set(radius * 1.0, radius * 0.8, radius * 1.4); controls.target.set(0, 0, 0); controls.update(); };
    home();

    let raf = 0;
    const draw = () => { raf = 0; renderer.render(scene, camera); };
    const schedule = () => { if (!raf) raf = requestAnimationFrame(draw); };
    controls.addEventListener("change", schedule);
    const resize = () => { const w = canvasHost.clientWidth || 300, h = canvasHost.clientHeight || 300; renderer.setSize(w, h, false); renderer.domElement.style.width = "100%"; renderer.domElement.style.height = "100%"; camera.aspect = w / h; camera.updateProjectionMatrix(); schedule(); };
    const ro = new ResizeObserver(resize); ro.observe(canvasHost); resize();

    // ---- parts panel
    const hidden = new Set<number>();            // hidden mesh indices
    let selected: PartRow | null = null;
    const apply = () => {
      const sel = new Set(selected?.meshes ?? []);
      objs.forEach((o, i) => {
        o.visible = !hidden.has(i);
        const mat = materials[i]!;
        mat.emissive.setHex(sel.has(i) ? 0x2a5cc8 : 0x000000);
        mat.emissiveIntensity = sel.has(i) ? 0.55 : 0;
      });
      for (const r of rows) {
        const li = list.querySelector<HTMLElement>(`[data-row="${r.id}"]`);
        if (!li) continue;
        const vis = r.meshes.filter((m) => !hidden.has(m)).length;
        const cb = li.querySelector<HTMLInputElement>("input")!;
        cb.checked = vis > 0; cb.indeterminate = vis > 0 && vis < r.meshes.length;
        li.classList.toggle("fv-selected", selected?.id === r.id);
        li.classList.toggle("fv-dim", vis === 0);
      }
      visCount.textContent = `${objs.filter((o) => o.visible).length} of ${objs.length} visible`;
      schedule();
    };
    const list = el("ul", { class: "fv-step-list", "data-testid": "parts-list" });
    const visCount = el("span", { class: "fv-muted" });
    const isolate = (r: PartRow) => { hidden.clear(); const keep = new Set(r.meshes); data.forEach((_, i) => { if (!keep.has(i)) hidden.add(i); }); selected = r; apply(); };
    const showAll = () => { hidden.clear(); selected = null; apply(); };
    for (const r of rows) {
      const cb = el("input", { type: "checkbox", checked: true, "aria-label": `Show ${r.name}`, "data-act": "toggle" });
      cb.addEventListener("change", () => { for (const m of r.meshes) (cb.checked ? hidden.delete(m) : hidden.add(m)); apply(); });
      const name = el("button", { class: "fv-step-name", type: "button", "data-act": "select", title: "Click to highlight, double-click to isolate", text: r.name });
      name.addEventListener("click", () => { selected = selected?.id === r.id ? null : r; apply(); });
      name.addEventListener("dblclick", () => isolate(r));
      const iso = el("button", { class: "fv-btn fv-step-iso", type: "button", "data-act": "isolate", title: `Isolate ${r.name}`, "aria-label": `Isolate ${r.name}`, text: "Isolate" });
      iso.addEventListener("click", () => isolate(r));
      list.append(el("li", { "data-row": r.id, "data-name": r.name, class: r.isGroup ? "fv-group" : "", style: `padding-left:${8 + r.depth * 14}px` }, cb, name, iso));
    }
    const showBtn = el("button", { class: "fv-btn", type: "button", "data-act": "show-all", text: "Show all" });
    showBtn.addEventListener("click", showAll);
    const collapse = el("button", { class: "fv-btn fv-step-collapse", type: "button", "data-act": "collapse", "aria-expanded": "true", text: "Parts" });
    collapse.addEventListener("click", () => { const c = panel.classList.toggle("fv-collapsed"); collapse.setAttribute("aria-expanded", String(!c)); setTimeout(resize, 0); });
    panel.append(el("div", { class: "fv-step-head" }, collapse, el("strong", { text: `${rows.length}` }), visCount, showBtn), list);
    apply();

    let wire = false;
    const toggleWire = () => { wire = !wire; materials.forEach((m) => { m.wireframe = wire; }); schedule(); };
    void info;
    return {
      isDirty: () => false,
      onDirtyChange: () => {},
      commands: () => [
        { id: "reset", label: "Reset view", run: () => { home(); schedule(); } },
        { id: "wire", label: wire ? "Solid" : "Wireframe", run: toggleWire },
        { id: "show-all", label: "Show all parts", run: showAll },
      ],
      unmount() {
        cancelAnimationFrame(raf); ro.disconnect(); controls.dispose();
        geometries.forEach((g) => g.dispose()); materials.forEach((m) => m.dispose());
        renderer.dispose(); root.remove();
      },
    };
  },
};
export default mod;
