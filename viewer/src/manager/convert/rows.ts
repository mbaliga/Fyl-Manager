import { parseCsv, serializeCsv } from "../../lib/csv";

export type Cell = string | number | boolean | null;
/** Turns text into a number only if writing the number gives the same text back, so "007", "1e5" and long IDs survive. */
export function typed(s: string): Cell {
  if (s === "") return null;
  if (s === "true" || s === "false") return s === "true";
  if (/^-?\d/.test(s) && s.replace(/\D/g, "").length <= 15) { const n = Number(s); if (Number.isFinite(n) && String(n) === s) return n; }
  return s;
}
export const csvRows = (text: string): string[][] => parseCsv(text.replace(/^\uFEFF/, "")).rows;
export const rowsCsv = (rows: Cell[][], delimiter = ","): string => serializeCsv(rows.map((r) => r.map((c) => (c === null || c === undefined ? "" : String(c)))), { delimiter, eol: "\r\n", quoteAll: false, trailingNewline: true });

/** A table with a header row as a list of objects. Empty or repeated headings get a name of their own. */
export function rowsToObjects(rows: Cell[][]): Record<string, Cell>[] {
  const [head = [], ...body] = rows, used = new Set<string>();
  const keys = head.map((h, i) => { const b = String(h ?? "").trim() || `column ${i + 1}`; let k = b; for (let n = 2; used.has(k); n++) k = `${b} ${n}`; used.add(k); return k; });
  return body.filter((r) => r.some((c) => c !== null && c !== "")).map((r) => Object.fromEntries(keys.map((k, i) => [k, r[i] ?? null])));
}
const cell = (v: unknown): Cell => (v === null || v === undefined ? null : typeof v === "string" || typeof v === "number" || typeof v === "boolean" ? v : v instanceof Date ? v.toISOString() : JSON.stringify(v));
/** The reverse, for data that has the shape of a table. Nested values stay as JSON text inside their cell. */
export function valueToRows(v: unknown): Cell[][] {
  if (v && typeof v === "object" && !Array.isArray(v)) {
    const lists = Object.values(v).filter((x) => Array.isArray(x) && x.length && x.every((y) => y && typeof y === "object"));
    if (lists.length === 1 && Object.keys(v).length === 1) return valueToRows(lists[0]);
    return [["key", "value"], ...Object.entries(v).map(([k, x]) => [k, cell(x)])];
  }
  if (!Array.isArray(v)) return [["value"], [cell(v)]];
  if (v.length && v.every(Array.isArray)) return (v as unknown[][]).map((r) => r.map(cell));
  if (v.length && v.every((x) => x && typeof x === "object")) {
    const keys = [...new Set(v.flatMap((x) => Object.keys(x as object)))];
    return [keys, ...v.map((x) => keys.map((k) => cell((x as Record<string, unknown>)[k])))];
  }
  return [["value"], ...v.map((x) => [cell(x)])];
}
