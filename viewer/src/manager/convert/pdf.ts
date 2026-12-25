import * as pdfjs from "pdfjs-dist";
import type { PDFDocumentProxy } from "pdfjs-dist";
import workerUrl from "pdfjs-dist/build/pdf.worker.min.mjs?url";
import type { Opts, Out, Source } from "./index";
import { stemOf } from "./index";
import { encode } from "./image";

pdfjs.GlobalWorkerOptions.workerSrc = workerUrl;
export async function openPdf(b: Blob): Promise<PDFDocumentProxy> {
  const base = new URL("./pdfjs/", document.baseURI).href;
  try {
    return await pdfjs.getDocument({ data: new Uint8Array(await b.arrayBuffer()), enableXfa: false, cMapUrl: `${base}cmaps/`, cMapPacked: true, standardFontDataUrl: `${base}standard_fonts/` }).promise;
  } catch (e) { throw (e as Error).name === "PasswordException" ? new Error("it is locked with a password") : e; }
}
export async function drawPage(doc: PDFDocumentProxy, n: number, edge: number): Promise<HTMLCanvasElement> {
  const p = await doc.getPage(n), v1 = p.getViewport({ scale: 1 }), v = p.getViewport({ scale: edge / Math.max(v1.width, v1.height) });
  const c = document.createElement("canvas");
  c.width = Math.max(1, Math.round(v.width)); c.height = Math.max(1, Math.round(v.height));
  await p.render({ canvas: c, canvasContext: c.getContext("2d")!, viewport: v, background: "#fff" }).promise;
  p.cleanup();
  return c;
}
export async function pdfToImages(s: Source, id: string, o: Opts): Promise<Out[]> {
  const doc = await openPdf(s.file), out: Out[] = [], w = String(doc.numPages).length, stem = stemOf(s.name);
  try {
    for (let n = 1; n <= doc.numPages; n++) {
      if (o.signal?.aborted) throw new DOMException("Cancelled", "AbortError");
      o.onStep?.(n - 1, doc.numPages, `${s.name}, page ${n}`);
      const c = await drawPage(doc, n, o.edge || 2400);
      out.push({ name: doc.numPages === 1 ? `${stem}.${id}` : `${stem} ${String(n).padStart(w, "0")}.${id}`, data: await encode(c, id, o.quality), folder: doc.numPages === 1 ? undefined : `${stem} pages` });
      c.width = c.height = 0;
    }
  } finally { void doc.loadingTask.destroy(); }
  return out;
}
export async function pdfToText(s: Source, o: Opts): Promise<Out[]> {
  const doc = await openPdf(s.file), pages: string[] = [];
  try {
    for (let n = 1; n <= doc.numPages; n++) {
      if (o.signal?.aborted) throw new DOMException("Cancelled", "AbortError");
      const t = await (await doc.getPage(n)).getTextContent();
      pages.push(t.items.map((i) => ("str" in i ? i.str + (i.hasEOL ? "\n" : "") : "")).join(""));
    }
  } finally { void doc.loadingTask.destroy(); }
  if (!pages.join("").trim()) throw new Error("it has no text, only pictures of it");
  return [{ name: `${stemOf(s.name)}.txt`, data: new Blob([pages.join("\n\n")], { type: "text/plain" }) }];
}
