/** Paths inside a place: "" is its top folder, "a/b.txt" a file in it. No leading slash. */
export const join = (...p: string[]) => p.filter(Boolean).join("/");
export const parentOf = (p: string) => p.includes("/") ? p.slice(0, p.lastIndexOf("/")) : "";
export const baseOf = (p: string) => p.slice(p.lastIndexOf("/") + 1);
export const isInside = (p: string, dir: string) => p === dir || dir === "" || p.startsWith(dir + "/");

/** Fylz's own bookkeeping, never shown and never packed. */
export const BIN_DIR = ".fylz-bin";
export const NOTES_FILE = ".fylz-notes.json";
export const isOwn = (name: string) => name === BIN_DIR || name === NOTES_FILE;

/** Splits a name so that a counter lands before the extension: "a.tar.gz" → ["a", ".tar.gz"]. */
export function splitName(name: string): [string, string] {
  const m = /^(.+?)(\.tar\.(?:gz|bz2|xz|zst)|\.[^. ]{1,12})$/i.exec(name);
  return m ? [m[1]!, m[2]!] : [name, ""];
}

/** The first free name: "a.txt", "a (2).txt", "a (3).txt"… `taken` holds lower-case names. */
export function freeName(name: string, taken: ReadonlySet<string>, dir = false): string {
  if (!taken.has(name.toLowerCase())) return name;
  const [stem0, ext] = dir ? [name, ""] : splitName(name);
  const m = / \((\d+)\)$/.exec(stem0);
  const stem = m ? stem0.slice(0, m.index) : stem0;
  for (let i = m ? Number(m[1]) + 1 : 2; ; i++) {
    const n = `${stem} (${i})${ext}`;
    if (!taken.has(n.toLowerCase())) return n;
  }
}

/** Null when the name is fine, else a short reason. */
export function nameProblem(name: string): string | null {
  if (!name.trim()) return "Give it a name";
  if (name === "." || name === "..") return "That name is reserved";
  if (isOwn(name)) return "Fylz uses that name itself";
  if (/[/\\]/.test(name)) return "A name can't contain / or \\";
  // eslint-disable-next-line no-control-regex
  if (/[\u0000-\u001f:*?"<>|]/.test(name)) return 'A name can\'t contain : * ? " < > |';
  if (/[. ]$/.test(name)) return "A name can't end with a dot or a space";
  if (/^(con|prn|aux|nul|com\d|lpt\d)(\.|$)/i.test(name)) return "Windows reserves that name";
  if (new TextEncoder().encode(name).length > 240) return "That name is too long";
  return null;
}

/** Turns any string into a name that every system accepts. */
export function cleanName(name: string): string {
  // eslint-disable-next-line no-control-regex
  let n = name.replace(/[\u0000-\u001f:*?"<>|/\\]/g, "_").replace(/[. ]+$/, "").trim();
  if (/^(con|prn|aux|nul|com\d|lpt\d)(\.|$)/i.test(n) || isOwn(n) || n === "." || n === "..") n = "_" + n;
  if (!n) n = "_";
  const enc = new TextEncoder();
  if (enc.encode(n).length > 240) {
    const [s, x] = splitName(n);
    let stem = s;
    while (enc.encode(stem + x).length > 240) stem = [...stem].slice(0, -1).join("");
    n = stem + x;
  }
  return n;
}
