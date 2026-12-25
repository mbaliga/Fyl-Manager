import { kindOfName, type Kind } from "./kinds";
import { readNotes } from "./ops/notes";
import type { Entry, Volume } from "./vfs/volume";
import { extOf } from "../core/detect";

export type When = "any" | "today" | "week" | "month" | "year";
export type Big = "any" | "small" | "medium" | "large";
export interface Query { text: string; kind: Kind | "folder" | "any"; when: When; big: Big; deep: boolean }
export const NO_QUERY: Query = { text: "", kind: "any", when: "any", big: "any", deep: true };
export const isQuery = (q: Query) => !!q.text.trim() || q.kind !== "any" || q.when !== "any" || q.big !== "any";

const DAYS: Record<When, number> = { any: 0, today: 1, week: 7, month: 31, year: 366 };
const MB = 1 << 20;
const fold = (s: string) => s.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();

/** Every word must be in the name (accents don't matter); ".pdf" means the extension and "#tag" a tag. */
export function matcher(q: Query, now = Date.now()): (e: Entry, tags?: string[], note?: string) => boolean {
  const words = fold(q.text).split(/\s+/).filter(Boolean);
  return (e, tags = [], note = "") => {
    if (q.kind === "folder" ? !e.dir : q.kind !== "any" && (e.dir || kindOfName(e.name) !== q.kind)) return false;
    if (q.when !== "any" && (e.dir || e.mtime === undefined || now - e.mtime > DAYS[q.when] * 864e5)) return false;
    if (q.big !== "any") {
      const s = e.size ?? 0;
      if (e.dir || (q.big === "small" ? s >= MB : q.big === "medium" ? s < MB || s >= 100 * MB : s < 100 * MB)) return false;
    }
    if (!words.length) return true;
    const n = fold(e.name), x = extOf(e.name), hay = `${n}\n${fold(note)}`;
    return words.every((w) => (w[0] === "#" && w.length > 1 ? tags.some((t) => fold(t).startsWith(w.slice(1))) : /^\.[a-z0-9]+$/.test(w) ? x.startsWith(w.slice(1)) || n.includes(w) : hay.includes(w)));
  };
}

/** Walks the folder tree breadth first, so near results come first, and hands over matches as it finds them. */
export async function search(vol: Volume, from: string, q: Query, on: (hits: Entry[]) => void, signal: AbortSignal, max = 2000): Promise<{ looked: number; more: boolean }> {
  const ok = matcher(q), needStat = q.when !== "any" || q.big !== "any";
  const queue = [from];
  let looked = 0, found = 0;
  while (queue.length) {
    const dir = queue.shift()!;
    if (signal.aborted) return { looked, more: true };
    let list: Entry[];
    try { list = await vol.list(dir); } catch { continue; } // a folder that can't be read is skipped
    const notes = q.text ? await readNotes(vol, dir) : {};
    const hits: Entry[] = [];
    for (const e of list) {
      looked++;
      if (e.dir && q.deep) queue.push(e.path);
      if (needStat && !e.dir) { const s = await vol.stat(e.path); e.size = s?.size; e.mtime = s?.mtime; }
      if (ok(e, notes[e.name]?.tags, notes[e.name]?.note)) hits.push(e);
    }
    if (signal.aborted) return { looked, more: true };
    if (hits.length) { on(hits.slice(0, max - found)); found += hits.length; if (found >= max) return { looked, more: true }; }
  }
  return { looked, more: false };
}
