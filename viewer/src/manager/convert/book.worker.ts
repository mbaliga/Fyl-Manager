/// <reference lib="webworker" />
import * as XLSX from "xlsx";
import type { Sheet } from "./table";
import type { Cell } from "./rows";

export type BookIn = { read: ArrayBuffer } | { write: Sheet[]; type: "xlsx" | "ods" };
export type BookOut = { ok: true; sheets?: Sheet[]; bytes?: ArrayBuffer } | { ok: false; error: string };

const iso = (d: Date) => { const s = d.toISOString(); return s.endsWith("T00:00:00.000Z") ? s.slice(0, 10) : s; };
self.onmessage = (e: MessageEvent<BookIn>) => {
  const post = (m: BookOut, t: Transferable[] = []) => (self as unknown as Worker).postMessage(m, t);
  try {
    if ("read" in e.data) {
      const wb = XLSX.read(new Uint8Array(e.data.read), { type: "array", cellDates: true, dense: true, UTC: true });
      post({ ok: true, sheets: wb.SheetNames.map((name: string) => ({
        name,
        rows: XLSX.utils.sheet_to_json<(Cell | Date)[]>(wb.Sheets[name]!, { header: 1, raw: true, defval: null, blankrows: true, UTC: true }).map((r) => r.map((c) => (c instanceof Date ? iso(c) : c))),
      })) });
      return;
    }
    const wb = XLSX.utils.book_new(), used = new Set<string>();
    for (const s of e.data.write) {
      let n = s.name.replace(/[[\]:*?/\\]/g, " ").slice(0, 31) || "Sheet";
      for (let i = 2; used.has(n.toLowerCase()); i++) n = `${s.name.slice(0, 27)} ${i}`;
      used.add(n.toLowerCase());
      XLSX.utils.book_append_sheet(wb, XLSX.utils.aoa_to_sheet(s.rows), n);
    }
    const bytes = XLSX.write(wb, { type: "array", bookType: e.data.type, compression: true }) as ArrayBuffer;
    post({ ok: true, bytes }, [bytes]);
  } catch (err) { post({ ok: false, error: String((err as Error)?.message ?? err) }); }
};
