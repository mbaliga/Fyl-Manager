import { nameProblem, splitName } from "../vfs/paths";

export interface Rules {
  find: string; replace: string; regex: boolean;
  /** {name} the name so far, {n} a counter, {date} the file's day. */
  pattern: string;
  letters: "keep" | "lower" | "upper" | "title";
  start: number;
}
export const NO_RULES: Rules = { find: "", replace: "", regex: false, pattern: "{name}", letters: "keep", start: 1 };

export interface Planned { from: string; to: string; problem: string | null }

const esc = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const day = (ms?: number) => { const d = new Date(ms ?? Date.now()); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`; };

/** The new name of every file, extension untouched, with the first problem that would stop it. `others` are names that stay. */
export function plan(files: { name: string; dir: boolean; mtime?: number }[], r: Rules, others: ReadonlySet<string> = new Set()): Planned[] {
  let re: RegExp | null = null, bad: string | null = null;
  if (r.find) try { re = new RegExp(r.regex ? r.find : esc(r.find), "g"); } catch { bad = "That pattern isn't complete"; }
  const width = String(r.start + files.length - 1).length;
  const out = files.map((f, i): Planned => {
    const [stem, ext] = f.dir ? [f.name, ""] : splitName(f.name);
    let s = !re ? stem : r.regex ? stem.replace(re, r.replace) : stem.replace(re, () => r.replace);
    if (r.letters === "lower") s = s.toLowerCase();
    if (r.letters === "upper") s = s.toUpperCase();
    if (r.letters === "title") s = s.toLowerCase().replace(/(^|[\s_\-(])(\p{L})/gu, (_, a: string, b: string) => a + b.toUpperCase());
    const n = String(r.start + i).padStart(width, "0");
    s = (r.pattern || "{name}").replace(/\{(name|n|date)\}/g, (_, k: string) => (k === "name" ? s : k === "n" ? n : day(f.mtime)));
    const to = s.trim() + ext;
    return { from: f.name, to, problem: bad ?? nameProblem(to) };
  });
  const seen = new Map<string, number>();
  for (const p of out) seen.set(p.to.toLowerCase(), (seen.get(p.to.toLowerCase()) ?? 0) + 1);
  for (const p of out) if (!p.problem && (seen.get(p.to.toLowerCase())! > 1 || others.has(p.to.toLowerCase()))) p.problem = "Two files would share this name";
  return out;
}
