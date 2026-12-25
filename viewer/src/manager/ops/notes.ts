import { baseOf, join, NOTES_FILE, parentOf } from "../vfs/paths";
import type { Volume } from "../vfs/volume";

/** A note and tags for any file, kept in one small JSON file per folder so that they travel with the folder. */
export interface Note { note?: string; tags?: string[] }
type Sheet = Record<string, Note>;

export async function readNotes(vol: Volume, dir: string): Promise<Sheet> {
  try { return await sheet(vol, dir); } catch { return {}; }
}

/** For changing notes: notes that are there but can't be read must stop the change, or it would write over all of them. */
async function sheet(vol: Volume, dir: string): Promise<Sheet> {
  const p = join(dir, NOTES_FILE);
  if (!(await vol.stat(p))) return {};
  try {
    const j = JSON.parse(await (await vol.file(p)).text()) as { files?: Sheet };
    if (j.files && typeof j.files === "object") return j.files;
  } catch { /* said below */ }
  throw new Error("The notes in this folder can't be read, so nothing was changed");
}

async function writeNotes(vol: Volume, dir: string, s: Sheet): Promise<void> {
  const p = join(dir, NOTES_FILE);
  const b = new Blob([JSON.stringify({ fylz: 1, files: s }, null, 1)], { type: "application/json" });
  const there = await vol.stat(p);
  if (!Object.keys(s).length) { if (there) await vol.removeFile(p); return; }
  if (there) await vol.overwrite(p, b); else await vol.write(p, b);
}

export async function setNote(vol: Volume, path: string, n: Note): Promise<void> {
  const dir = parentOf(path), s = await sheet(vol, dir);
  const clean: Note = {};
  if (n.note?.trim()) clean.note = n.note.trim();
  if (n.tags?.length) clean.tags = [...new Set(n.tags.map((t) => t.trim().replace(/^#/, "")).filter(Boolean))];
  if (clean.note || clean.tags?.length) s[baseOf(path)] = clean; else delete s[baseOf(path)];
  await writeNotes(vol, dir, s);
}

/** Lets a note follow its file. Never makes the file operation itself fail. */
export async function carryNote(from: Volume, a: string, to: Volume, b: string, move: boolean): Promise<void> {
  try {
    const src = await readNotes(from, parentOf(a));
    const n = src[baseOf(a)];
    if (!n) return;
    await setNote(to, b, n);
    if (move) await setNote(from, a, {});
  } catch { /* the file itself is safe */ }
}
