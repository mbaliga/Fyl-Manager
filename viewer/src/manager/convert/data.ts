import { stringify as toYaml } from "yaml";
import { stringify as toToml } from "smol-toml";
import { extOf } from "../../core/detect";
import { kindOf, parseStructured } from "../../lib/parsers";
import type { Out, Source } from "./index";
import { renamed } from "./index";
import { rowsCsv, valueToRows } from "./rows";

/** TOML has no null and wants a table at the top. */
function forToml(v: unknown): Record<string, unknown> {
  const clean = (x: unknown): unknown => Array.isArray(x) ? x.filter((y) => y !== null && y !== undefined).map(clean) : x instanceof Date ? x : x && typeof x === "object" ? Object.fromEntries(Object.entries(x).filter(([, y]) => y !== null && y !== undefined).map(([k, y]) => [k, clean(y)])) : x;
  const c = clean(v);
  return c && typeof c === "object" && !Array.isArray(c) ? (c as Record<string, unknown>) : { items: c };
}
export function convertData(name: string, text: string, to: string): string {
  const r = parseStructured(kindOf(extOf(name)) ?? "json", text.replace(/^\uFEFF/, ""));
  if (r.error) throw new Error(`it has a mistake in it (${r.error.message})`);
  switch (to) {
    case "json": return JSON.stringify(r.value, null, 2) + "\n";
    case "yaml": return toYaml(r.value);
    case "toml": return toToml(forToml(r.value)) + "\n";
    case "csv": return rowsCsv(valueToRows(r.value));
    default: throw new Error(`no way to ${to}`);
  }
}
const TYPE: Record<string, string> = { json: "application/json", yaml: "application/yaml", toml: "application/toml", csv: "text/csv" };
export async function fromData(s: Source, to: string): Promise<Out[]> {
  const text = await s.file.text();
  if (to === "xlsx") {
    const r = parseStructured(kindOf(extOf(s.name)) ?? "json", text);
    if (r.error) throw new Error(`it has a mistake in it (${r.error.message})`);
    const { writeBook } = await import("./table");
    return [{ name: renamed(s.name, to), data: await writeBook([{ name: "Sheet1", rows: valueToRows(r.value) }], "xlsx") }];
  }
  return [{ name: renamed(s.name, to), data: new Blob([convertData(s.name, text, to)], { type: TYPE[to] }) }];
}
