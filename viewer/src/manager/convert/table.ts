import { extOf } from "../../core/detect";
import { decode, normalizeEncoding } from "../../lib/textcodec";
import { sniffText } from "../../core/detect";
import type { Out, Source } from "./index";
import { renamed, stemOf } from "./index";
import { csvRows, rowsCsv, rowsToObjects, typed, type Cell } from "./rows";
import type { BookIn, BookOut } from "./book.worker";
import { cleanName } from "../vfs/paths";

export interface Sheet { name: string; rows: Cell[][] }

function ask(m: BookIn, transfer: Transferable[]): Promise<BookOut & { ok: true }> {
  const w = new Worker(new URL("./book.worker.ts", import.meta.url), { type: "module" });
  return new Promise<BookOut & { ok: true }>((ok, no) => {
    w.onmessage = (e: MessageEvent<BookOut>) => (e.data.ok ? ok(e.data) : no(new Error(e.data.error)));
    w.onerror = (e) => no(new Error(e.message || "the spreadsheet code could not start"));
    w.postMessage(m, transfer);
  }).finally(() => w.terminate());
}
export async function readBook(f: Blob): Promise<Sheet[]> { const buf = await f.arrayBuffer(); return (await ask({ read: buf }, [buf])).sheets!; }
export async function writeBook(sheets: Sheet[], type: "xlsx" | "ods"): Promise<Blob> {
  return new Blob([(await ask({ write: sheets, type }, [])).bytes!], { type: type === "ods" ? "application/vnd.oasis.opendocument.spreadsheet" : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" });
}

export async function fromTable(s: Source, to: string): Promise<Out[]> {
  const ext = extOf(s.name), text = ext === "csv" || ext === "tsv";
  let sheets: Sheet[];
  if (text) {
    const b = new Uint8Array(await s.file.arrayBuffer());
    sheets = [{ name: stemOf(s.name).replace(/[[\]:*?/\\]/g, " ").slice(0, 31) || "Sheet1", rows: csvRows(decode(b, normalizeEncoding(sniffText(b.subarray(0, 65536)).encoding))).map((r) => r.map(typed)) }];
  } else sheets = await readBook(s.file);
  if (to === "xlsx" || to === "ods") return [{ name: renamed(s.name, to), data: await writeBook(sheets, to) }];
  if (to === "json") {
    const v = sheets.length === 1 ? rowsToObjects(sheets[0]!.rows) : Object.fromEntries(sheets.map((x) => [x.name, rowsToObjects(x.rows)]));
    return [{ name: renamed(s.name, "json"), data: new Blob([JSON.stringify(v, null, 2) + "\n"], { type: "application/json" }) }];
  }
  const full = sheets.filter((x) => x.rows.length), many = full.length > 1;
  return (full.length ? full : sheets.slice(0, 1)).map((x) => ({ name: many ? `${cleanName(x.name)}.csv` : renamed(s.name, "csv"), folder: many ? stemOf(s.name) : undefined, data: new Blob([rowsCsv(x.rows)], { type: "text/csv" }) }));
}
