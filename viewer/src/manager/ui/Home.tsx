import { useEffect, useMemo, useState } from "preact/hooks";
import { formatBytes } from "../../lib/format";
import { KIND_LABEL, kindOfName, type Kind } from "../kinds";
import { canOpenFolders } from "../places";
import { NO_QUERY } from "../search";
import type { BinRow, Manager, Place, State } from "../state";
import { walk } from "../ops/ops";
import { peek, type Peek } from "../thumbs";
import { baseOf, parentOf } from "../vfs/paths";
import type { Entry, Volume } from "../vfs/volume";
import { dropZone, Pic, when } from "./Browser";
import { Card, FolderIcon } from "./Folder";
import { Icon } from "./icons";
import { PickFiles } from "./Sheets";

function PlaceTile({ m, s, p }: { m: Manager; s: State; p: Place }) {
  const [k, set] = useState<Peek | null>(null);
  useEffect(() => { let on = true; if (p.vol) void peek(p.vol, "").then((x) => { if (on) set(x); }); return () => { on = false; }; }, [p.vol, s.tick]);
  return (
    <button class={`fz-place ${p.vol ? "" : "fz-asleep"}`} data-place={p.name} onClick={() => void m.openPlace(p)} {...dropZone(m, () => (p.vol ? { vol: p.vol, path: "" } : null))}
      onContextMenu={(e) => { e.preventDefault(); if (p.saved) m.open({ t: "place", place: p, at: { x: e.clientX, y: e.clientY } }); }}>
      <FolderIcon vol={p.vol} path="" tick={s.tick} cards={k ?? { count: 0, latest: [] }} frosted key={k ? "a" : "b"} />
      <b>{p.name}</b>
      <i>{!p.vol ? "Tap to reconnect" : p.vol.kind === "memory" ? "Until this tab closes" : k ? (k.count ? `${k.count.toLocaleString()} ${k.count === 1 ? "item" : "items"}` : p.id === "shelf" ? "Kept in this browser" : "Empty") : " "}</i>
    </button>
  );
}

type Pile = { kind: Kind; n: number; top: Entry[] };
/** What the shelf holds, by kind: a fan of the newest three, as the Android app shows its collections. */
function usePiles(shelf: Volume | undefined, tick: number): Pile[] {
  const [p, set] = useState<Pile[]>([]);
  useEffect(() => {
    if (!shelf) return;
    const ac = new AbortController();
    void walk(shelf, "", ac.signal).then((t) => {
      const by = new Map<Kind, Entry[]>();
      for (const x of t) if (!x.dir && !baseOf(x.path).startsWith(".")) { const k = kindOfName(x.path); by.set(k, [...(by.get(k) ?? []), { path: x.path, name: baseOf(x.path), dir: false, size: x.size, mtime: x.mtime }]); }
      if (!ac.signal.aborted) set([...by].filter(([k]) => k !== "other").map(([kind, l]) => ({ kind, n: l.length, top: l.sort((a, b) => (b.mtime ?? 0) - (a.mtime ?? 0)).slice(0, 3) })).sort((a, b) => b.n - a.n));
    }).catch(() => {});
    return () => ac.abort();
  }, [shelf, tick]);
  return p;
}

export function Home({ m, s }: { m: Manager; s: State }) {
  const shelf = m.vol("shelf"), piles = usePiles(shelf, s.tick);
  const [recent, setRecent] = useState<{ vol: Volume; e: Entry }[]>([]);
  useEffect(() => {
    let on = true;
    void Promise.all(s.recents.map(async (r) => { const vol = m.vol(r.vol), st = vol ? await vol.stat(r.path).catch(() => null) : null; return vol && st && !st.dir ? { vol, e: { path: r.path, name: baseOf(r.path), dir: false, size: st.size, mtime: st.mtime } } : null; })).then((l) => { if (on) setRecent(l.filter((x) => x !== null)); });
    return () => { on = false; };
  }, [s.recents, s.tick]);
  const bare = s.places.length === 1 && !piles.length && !recent.length && !s.bin.length;
  const mem = shelf?.kind === "memory";

  if (bare) return (
    <div class="fz-scroll fz-home fz-first" data-testid="home" {...dropZone(m, () => m.target)}>
      <div class="fz-hello">
        <span class="fz-hello-f"><FolderIcon cards={{ count: 0, latest: [] }} frosted /></span>
        <h1>Drop anything here</h1>
        <div class="fz-hello-b">
          <PickFiles m={m} cls="fz-main">Add files</PickFiles>
          {canOpenFolders() ? <button class="fz-plain" onClick={() => void m.addFolder()}>Open a folder</button> : <PickFiles m={m} cls="fz-plain" folder>Add a folder</PickFiles>}
        </div>
        <button class="fz-hint" onClick={() => m.open({ t: "about" })}>{mem ? "Nothing is kept after this tab closes" : "Nothing leaves this device"}<Icon n="info" size={16} /></button>
      </div>
    </div>
  );
  return (
    <div class="fz-scroll fz-home" data-testid="home" {...dropZone(m, () => m.target)}>
      <div class="fz-over-top">
      <section class="fz-places" aria-label="Places">
        {s.places.map((p) => <PlaceTile key={p.id} m={m} s={s} p={p} />)}
        {canOpenFolders() && <button class="fz-place fz-new" data-testid="open-folder" onClick={() => void m.addFolder()}><span class="fz-ghost"><Icon n="add" size={26} /></span><b>Open a folder</b><i> </i></button>}
      </section>
      {piles.length > 0 && <section class="fz-piles" aria-label="On the shelf">
        {piles.map((p) => (
          <button key={p.kind} class="fz-pile" onClick={() => { m.go({ vol: "shelf", path: "" }); m.find({ ...NO_QUERY, kind: p.kind }); }}>
            <span class={`fz-fan fz-n${p.top.length}`}>{[...p.top].reverse().map((e) => <span key={e.path}><Card vol={shelf!} e={e} /></span>)}</span>
            <span><b>{KIND_LABEL[p.kind]}</b><i>{p.n.toLocaleString()}</i></span>
          </button>
        ))}
      </section>}
      </div>
      {recent.length > 0 && <section class="fz-recent">
        <h2>Recent</h2>
        <div>{recent.map(({ vol, e }) => (
          <button key={`${vol.id}${e.path}`} class="fz-rec" onClick={() => void m.openFile(vol, e.path)} onContextMenu={(x) => { x.preventDefault(); m.open({ t: "menu", refs: [{ vol, path: e.path, dir: false }], at: { x: x.clientX, y: x.clientY } }); }}>
            <span class="fz-thumb"><Pic vol={vol} e={e} tick={s.tick} /></span><b>{e.name}</b><i>{parentOf(e.path) ? baseOf(parentOf(e.path)) : vol.name}</i>
          </button>
        ))}</div>
      </section>}
      <footer class="fz-foot">
        {s.bin.length > 0 && <button onClick={() => m.go({ vol: "bin", path: "" })}><Icon n="bin" />Recycle bin<i>{s.bin.length.toLocaleString()}</i></button>}
        <button onClick={() => m.open({ t: "about" })}><Icon n="info" />{s.usage ? `${formatBytes(s.usage.used)} in this browser` : "About"}</button>
      </footer>
    </div>
  );
}

export function Bin({ m, s }: { m: Manager; s: State }) {
  const [sel, set] = useState<Set<string>>(new Set());
  const [going, setGoing] = useState<Set<string>>(new Set());
  const key = (b: BinRow) => `${b.vol.id}|${b.id}`, some = useMemo(() => s.bin.filter((b) => sel.has(key(b))), [s.bin, sel]);
  const shredding = s.jobs.some((j) => j.label === "Shredding");
  useEffect(() => { if (!shredding) setGoing(new Set()); else setGoing(new Set((some.length ? some : s.bin).map(key))); }, [shredding]);
  const pick = (b: BinRow) => { const n = new Set(sel), k = key(b); if (!n.delete(k)) n.add(k); set(n); };
  return (
    <div class="fz-scroll fz-bin" data-testid="bin">
      <nav class="fz-crumbs"><h1>Recycle bin</h1></nav>
      {!s.bin.length ? <p class="fz-empty">Empty</p> : <>
        <div class="fz-bin-acts">
          {some.length > 0 && <button class="fz-main" onClick={() => { void m.restore(some); set(new Set()); }}>Put back {some.length}</button>}
          <button class="fz-plain" onClick={() => m.open({ t: "shred", items: some.length ? some : s.bin })}>{some.length ? `Shred ${some.length}` : "Shred all"}</button>
        </div>
        <ul>{s.bin.map((b) => (
          <li key={key(b)} class={`${sel.has(key(b)) ? "fz-on" : ""} ${going.has(key(b)) ? "fz-shred" : ""}`}>
            <button class="fz-bin-row" onClick={() => pick(b)} aria-pressed={sel.has(key(b))}>
              <span class="fz-mark"><Icon n="check" size={14} /></span>
              <span class="fz-thumb">{b.dir ? <FolderIcon cards={{ count: 0, latest: [] }} /> : <Card vol={b.vol} e={{ path: `.fylz-bin/${b.id}/item`, name: b.name, dir: false }} />}</span>
              <span class="fz-name"><span>{b.name}</span><i>{[b.vol.name, parentOf(b.from)].filter(Boolean).join(" / ")}</i></span>
              <i class="fz-m-date">{when(b.at)}</i>
            </button>
            <button class="fz-icon" aria-label={`Put back ${b.name}`} title="Put back" onClick={() => void m.restore([b])}><Icon n="undo" /></button>
          </li>
        ))}</ul>
      </>}
    </div>
  );
}
