import type { FormatPlugin } from "../../core/types";

export const stepPlugin: FormatPlugin = {
  id: "step",
  name: "STEP CAD model",
  maxLevel: 3,
  sizeLimits: { view: 128 * 1024 * 1024 },
  formats: ["step", "stp"],
  flagged: "LGPL-2.1 (occt-import-js / Open CASCADE, lazy-loaded)",
  match(info) {
    return info.detected === "model/step" ? { confidence: 0.93, level: 3, label: "STEP viewer (Open CASCADE WASM)" } : null;
  },
  load: () => import("./view").then((m) => m.default),
};
