import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "preact/hooks";
import type { ComponentChildren } from "preact";
import { formatBytes } from "../../lib/format";
import { KIND_LABEL, kindOfName, type Kind } from "../kinds";
import type { Ref } from "../ops/ops";
import { fromDrop } from "../places";
import { NO_QUERY, type Big, type When } from "../search";
import { refKey, sorted, STOPS, type Manager, type State } from "../state";
import { baseOf, isInside, join, parentOf } from "../vfs/paths";
import type { Entry, Volume } from "../vfs/volume";
import { FolderIcon, Paper, Sheet, useThumb } from "./Folder";
import { Icon } from "./icons";

const DAY = 864e5;
export function when(ms?: number): string {
  if (!ms) return "";
  const d = new Date(ms), n = new Date(), t = new Date(n.getFullYear(), n.getMonth(), n.getDate()).getTime();
  if (ms >= t && ms < t + DAY) return d.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
  if (ms >= t - DAY && ms < t) return "Yesterday";
  return d.toLocaleDateString(undefined, d.getFullYear() === n.getFullYear() ? { day: "numeric", month: "short" } : { day: "numeric", month: "short", year: "numeric" });
}

/** Lets anything act as a place to drop files on: Fylz's own drags and files from outside. */
export function dropZone(m: Manager, to: () => { vol: Volume; path: string } | null) {
  const mark = (e: DragEvent, on: boolean) => (e.currentTarget as HTMLElement).classList.toggle("fz-over", on);
  const fits = () => { const t = to(); return !!t && !(m.drag ?? []).some((r) => r.vol === t.vol && r.dir && isInside(t.path, r.path)); };
  return {
    onDragOver: (e: DragEvent) => {
      if (!fits()) return;
      e.preventDefault(); e.stopPropagation(); mark(e, true);
      if (e.dataTransfer) e.dataTransfer.dropEffect = m.drag ? (e.ctrlKey || e.altKey || m.drag[0]?.vol !== to()!.vol ? "copy" : "move") : "copy";
    },
    onDragLeave: (e: DragEvent) => { if (!(e.currentTarget as HTMLElement).contains(e.relatedTarget as Node | null)) mark(e, false); },
    onDrop: (e: DragEvent) => {
      mark(e, false);
      const t = to();
      if (!t || !fits()) return;
      e.preventDefault(); e.stopPropagation();
      if (m.drag) { const refs = m.drag; m.drag = null; void m.put(refs, t, !(e.ctrlKey || e.altKey || refs[0]!.vol !== t.vol)); }
      else if (e.dataTransfer) void m.receive(fromDrop(e.dataTransfer), t);
    },
  };
}

export function Crumbs({ m, s }: { m: Manager; s: State }) {
  const l = m.loc, v = m.vol(l.vol);
  if (!v) return null;
  const parts = l.path ? l.path.split("/") : [];
  return (
    <nav class="fz-crumbs" aria-label="Folder path" key={s.tab}>
      {[v.name, ...parts].map((n, i, a) => {
        const path = parts.slice(0, i).join("/");
        return i === a.length - 1
          ? <h1 key={i} aria-current="page">{n}</h1>
          : <span key={i}><button {...dropZone(m, () => ({ vol: v, path }))} onClick={() => m.go({ vol: v.id, path })}>{n}</button><em aria-hidden="true">/</em></span>;
      })}
    </nav>
  );
}

const KINDS: (Kind | "folder" | "any")[] = ["any", "folder", "image", "video", "audio", "doc", "sheet", "model", "archive", "code", "font"];
const kindName = (k: Kind | "folder" | "any") => (k === "any" ? "All" : k === "folder" ? "Folders" : KIND_LABEL[k]);
const Words = <T extends string>({ list, now, pick, label }: { list: [T, string][]; now: T; pick(v: T): void; label: string }) => (
  <div class="fz-words" role="radiogroup" aria-label={label}>{list.map(([k, n]) => <button key={k} role="radio" aria-checked={k === now} onClick={() => pick(k)}>{n}</button>)}</div>
);

export function Filters({ m, s, seeking }: { m: Manager; s: State; seeking: boolean }) {
  const q = s.query;
  const present = useMemo(() => new Set((s.entries ?? []).map((e) => (e.dir ? "folder" : kindOfName(e.name)))), [s.entries]);
  const kinds = KINDS.filter((k) => k === "any" || k === q.kind || (seeking ? k !== "font" : present.has(k)));
  if (!seeking && kinds.length < 3) return null;
  return (
    <div class="fz-filters">
      <Words label="Type" list={kinds.map((k) => [k, kindName(k)])} now={q.kind} pick={(kind) => m.find({ ...q, kind, deep: seeking || q.deep && !!q.text })} />
      {seeking && <>
        <Words<When> label="Changed" list={[["any", "Any time"], ["today", "Today"], ["week", "Week"], ["month", "Month"], ["year", "Year"]]} now={q.when} pick={(w) => m.find({ ...q, when: w })} />
        <Words<Big> label="Size" list={[["any", "Any size"], ["small", "Under 1 MB"], ["medium", "1 to 100 MB"], ["large", "Over 100 MB"]]} now={q.big} pick={(big) => m.find({ ...q, big })} />
      </>}
    </div>
  );
}

export function SearchBox({ m, s, close, autoFocus }: { m: Manager; s: State; close(): void; autoFocus?: boolean }) {
  const ref = useRef<HTMLInputElement>(null);
  useEffect(() => { if (autoFocus) { ref.current?.focus(); const box = ref.current?.closest(".fz-scroll"); if (box) box.scrollTop = 0; } }, []);
  return (
    <label class="fz-search">
      <Icon n="search" size={19} />
      <input ref={ref} type="search" data-testid="search" placeholder={`Search ${m.loc.path ? baseOf(m.loc.path) : m.vol(m.loc.vol)?.name ?? ""}`} aria-label="Search this folder and everything inside it" value={s.query.text} enterkeyhint="search" autocomplete="off" spellcheck={false}
        onInput={(e) => m.find({ ...s.query, deep: true, text: (e.currentTarget as HTMLInputElement).value })}
        onKeyDown={(e) => { if (e.key === "Escape") { e.stopPropagation(); m.find(NO_QUERY); close(); ref.current?.blur(); } else if (e.key === "ArrowDown") { e.preventDefault(); document.querySelector<HTMLElement>(".fz-scroll")?.focus(); } }} />
      {(s.query.text || autoFocus) && <button class="fz-icon" aria-label="Clear search" onClick={(e) => { e.preventDefault(); m.find(NO_QUERY); close(); }}><Icon n="close" size={18} /></button>}
    </label>
  );
}

// ------------------------------------------------------------------ the grid and list

const MIN = [0, 0, 78, 104, 150, 232];
interface Shape { cols: number; w: number; h: number; gapX: number; gapY: number; list: boolean }
function shape(stop: number, width: number): Shape {
  if (stop < 2) return { cols: 1, w: width, h: stop === 0 ? 40 : 60, gapX: 0, gapY: 0, list: true };
  const gapX = stop > 3 ? 20 : 14, cols = Math.max(1, Math.floor((width + gapX) / (MIN[stop]! + gapX))), w = (width - gapX * (cols - 1)) / cols;
  return { cols, w, h: w * 0.9 + (stop === 2 ? 38 : stop === 3 ? 44 : 60), gapX, gapY: stop === 2 ? 12 : 18, list: false };
}

export function Browser({ m, s, top, onScroll }: { m: Manager; s: State; top?: ComponentChildren; onScroll?(y: number): void }) {
  const here = m.here!, deep = !!s.hits;
  const items = useMemo(() => (s.hits ? (s.query.text ? s.hits : sorted(s.hits, s.view)) : sorted(s.entries ?? [], s.view)), [s.hits, s.entries, s.view]);
  const scroll = useRef<HTMLDivElement>(null), body = useRef<HTMLDivElement>(null);
  const [box, setBox] = useState({ w: 0, h: 0, y: 0, off: 0 });
  const [focus, setFocus] = useState<string | null>(null);
  const from = useRef<string | null>(null);
  const z = shape(s.view.stop, box.w || 300), step = z.h + z.gapY, rows = Math.ceil(items.length / z.cols);
  const rf = (e: Entry): Ref => ({ vol: here.vol, path: e.path, dir: e.dir });

  useLayoutEffect(() => {
    const el = scroll.current!, b = body.current!;
    const read = () => setBox({ w: b.clientWidth, h: el.clientHeight, y: el.scrollTop, off: b.offsetTop });
    const ro = new ResizeObserver(read);
    ro.observe(el); ro.observe(b); read();
    const sc = () => { setBox((x) => (Math.abs(x.y - el.scrollTop) > 24 || el.scrollTop === 0 ? { ...x, y: el.scrollTop, off: b.offsetTop } : x)); onScroll?.(el.scrollTop); };
    el.addEventListener("scroll", sc, { passive: true });
    return () => { ro.disconnect(); el.removeEventListener("scroll", sc); };
  }, []);

  // Pinch, or Ctrl and the wheel, steps through the sizes.
  const zoomRef = useRef(m); zoomRef.current = m;
  useEffect(() => {
    const el = scroll.current!;
    let base = 0, wheel = 0;
    const dist = (t: TouchList) => Math.hypot(t[0]!.clientX - t[1]!.clientX, t[0]!.clientY - t[1]!.clientY);
    const start = (e: TouchEvent) => { base = e.touches.length === 2 ? dist(e.touches) : 0; };
    const move = (e: TouchEvent) => {
      if (e.touches.length !== 2 || !base) return;
      e.preventDefault();
      const r = dist(e.touches) / base;
      if (r > 1.28 || r < 0.78) { zoomRef.current.zoom(r > 1 ? 1 : -1); base = dist(e.touches); }
    };
    const onWheel = (e: WheelEvent) => { if (!e.ctrlKey && !e.metaKey) return; e.preventDefault(); wheel += e.deltaY; if (Math.abs(wheel) > 36) { zoomRef.current.zoom(wheel < 0 ? 1 : -1); wheel = 0; } };
    const no = (e: Event) => e.preventDefault();
    el.addEventListener("touchstart", start, { passive: true }); el.addEventListener("touchmove", move, { passive: false }); el.addEventListener("wheel", onWheel, { passive: false }); el.addEventListener("gesturestart", no);
    return () => { el.removeEventListener("touchstart", start); el.removeEventListener("touchmove", move); el.removeEventListener("wheel", onWheel); el.removeEventListener("gesturestart", no); };
  }, []);

  // New results start at the top, not where the folder happened to be scrolled to.
  useEffect(() => { if (s.query !== NO_QUERY) scroll.current!.scrollTop = 0; }, [s.query]);

  const at = (p: string | null) => items.findIndex((e) => e.path === p);
  const bring = (i: number) => {
    const el = scroll.current!, y = body.current!.offsetTop + Math.floor(i / z.cols) * step;
    if (y < el.scrollTop + 8) el.scrollTop = Math.max(0, y - 16); else if (y + z.h > el.scrollTop + el.clientHeight - 90) el.scrollTop = y + z.h - el.clientHeight + 100;
  };
  // Show what was just made, moved or renamed.
  useEffect(() => { if (s.anchor) { const i = at(s.anchor); if (i >= 0) { setFocus(s.anchor); bring(i); } } }, [s.anchor, items.length]);

  const range = (to: string) => { const a = at(from.current ?? focus ?? to), b = at(to); if (a >= 0 && b >= 0) m.choose(items.slice(Math.min(a, b), Math.max(a, b) + 1).map(rf)); };
  const activate = (e: Entry, x: MouseEvent | KeyboardEvent) => {
    setFocus(e.path);
    if (x.shiftKey) { range(e.path); return; }
    from.current = e.path;
    if (x.ctrlKey || x.metaKey) { m.toggle(rf(e)); return; }
    if (e.dir) { m.go({ vol: here.vol.id, path: e.path }); return; }
    if (s.sel.size && x instanceof MouseEvent) { m.toggle(rf(e)); return; }
    void m.openFile(here.vol, e.path);
  };
  const menu = (e: Entry, p?: { x: number; y: number }) => {
    const r = rf(e), k = refKey(r);
    setFocus(e.path);
    m.open({ t: "menu", refs: s.sel.has(k) ? m.selected : [r], at: p, key: k });
  };

  const onKey = (x: KeyboardEvent) => {
    if ((x.target as HTMLElement).closest("input,textarea,select")) return;
    const cmd = x.ctrlKey || x.metaKey, i = at(focus), cur = items[i];
    const jump = (n: number) => {
      const k = Math.max(0, Math.min(items.length - 1, n)), e = items[k];
      if (!e) return;
      x.preventDefault();
      if (x.shiftKey) { from.current ??= focus; m.choose([], false); setFocus(e.path); const a = at(from.current ?? e.path); m.choose(items.slice(Math.min(a, k), Math.max(a, k) + 1).map(rf), false); }
      else { setFocus(e.path); from.current = e.path; }
      bring(k);
    };
    switch (x.key) {
      case "ArrowRight": return z.list ? (cur?.dir ? activate(cur, x) : undefined) : jump(i + 1);
      case "ArrowLeft": return z.list ? undefined : jump(i < 0 ? 0 : i - 1);
      case "ArrowDown": return x.altKey ? undefined : jump(i < 0 ? 0 : i + z.cols);
      case "ArrowUp": if (x.altKey || cmd) { x.preventDefault(); return m.up(); } return jump(i - z.cols);
      case "Home": return jump(0);
      case "End": return jump(items.length - 1);
      case "PageDown": return jump(i + z.cols * Math.max(1, Math.floor(box.h / step)));
      case "PageUp": return jump(i - z.cols * Math.max(1, Math.floor(box.h / step)));
      case "Enter": if (cur) { x.preventDefault(); if (cur.dir) m.go({ vol: here.vol.id, path: cur.path }); else void m.openFile(here.vol, cur.path); } return;
      case " ": if (cur) { x.preventDefault(); m.toggle(rf(cur)); from.current = cur.path; } return;
      case "ContextMenu": case "F10": if (cur && (x.key === "ContextMenu" || x.shiftKey)) { x.preventDefault(); const r = document.querySelector(`[data-path="${CSS.escape(cur.path)}"]`)?.getBoundingClientRect(); menu(cur, r ? { x: r.left + 20, y: r.top + 20 } : undefined); } return;
      case "Backspace": x.preventDefault(); return m.up();
      case "Delete": return void m.remove(s.sel.size ? m.selected : cur ? [rf(cur)] : []);
      case "F2": { const r = s.sel.size ? m.selected : cur ? [rf(cur)] : []; if (r.length) { x.preventDefault(); m.open(r.length === 1 ? { t: "rename", ref: r[0]! } : { t: "bulk", refs: r }); } return; }
      case "a": case "A": if (cmd) { x.preventDefault(); m.choose(items.map(rf)); } return;
      case "+": case "=": if (!cmd) m.zoom(1); return;
      case "-": if (!cmd) m.zoom(-1); return;
    }
  };

  const first = Math.max(0, Math.floor((box.y - box.off - 300) / step)), last = Math.min(rows, Math.ceil((box.y - box.off + box.h + 300) / step));
  const slice = items.slice(first * z.cols, last * z.cols);
  const empty = !items.length && s.entries !== null && !s.searching;
  return (
    <div class="fz-scroll" ref={scroll} tabIndex={0} role="listbox" aria-multiselectable="true" aria-label={here.path ? baseOf(here.path) : here.vol.name} aria-activedescendant={focus ? `fz-${at(focus)}` : undefined} onKeyDown={onKey} data-testid="browser"
      {...dropZone(m, () => here)}
      onClick={(e) => { if (e.target === e.currentTarget || e.target === body.current) m.clearSel(); }}
      onContextMenu={(e) => { if (!(e.target as HTMLElement).closest(".fz-item,button,input")) { e.preventDefault(); m.open({ t: "add" }); } }}>
      {top}
      <div class={`fz-body fz-stop${s.view.stop}`} ref={body} style={{ height: `${Math.max(0, rows * step - z.gapY)}px` }}>
        {slice.map((e, k) => {
          const i = first * z.cols + k;
          return <Item key={e.path} id={`fz-${i}`} m={m} vol={here.vol} e={e} tick={s.tick} list={z.list} stop={s.view.stop} on={s.sel.has(refKey(rf(e)))} picking={s.sel.size > 0} focus={focus === e.path} note={s.notes[e.name]} where={deep && parentOf(e.path) !== here.path ? parentOf(e.path).slice(here.path ? here.path.length + 1 : 0) : ""}
            style={{ width: `${z.w}px`, height: `${z.h}px`, transform: `translate(${(i % z.cols) * (z.w + z.gapX)}px,${Math.floor(i / z.cols) * step}px)` }}
            activate={(x) => activate(e, x)} toggle={() => { from.current = e.path; m.toggle(rf(e)); }} menu={(p) => menu(e, p)} drag={() => (s.sel.has(refKey(rf(e))) ? m.selected : [rf(e)])} />;
        })}
      </div>
      {empty && (s.trouble ? <p class="fz-empty" role="alert">{s.trouble}<button class="fz-link" onClick={() => m.go({ vol: "", path: "" })}>Home</button></p>
        : deep ? <p class="fz-empty">Nothing found</p>
        : <div class="fz-empty"><span class="fz-empty-f"><FolderIcon cards={{ count: 0, latest: [] }} /></span><button class="fz-link" onClick={() => m.open({ t: "add" })}>Add something</button></div>)}
      {items.length > 0 && <p class="fz-count">{items.length.toLocaleString()} {items.length === 1 ? "item" : "items"}{s.searching ? ", still looking" : ""}</p>}
    </div>
  );
}

interface ItemProps {
  id: string; m: Manager; vol: Volume; e: Entry; tick: number; list: boolean; stop: number; on: boolean; picking: boolean; focus: boolean; note?: { note?: string; tags?: string[] }; where: string;
  style: Record<string, string>; activate(e: MouseEvent): void; toggle(): void; menu(p?: { x: number; y: number }): void; drag(): Ref[];
}
export function Pic({ vol, e, tick, big }: { vol: Volume; e: Entry; tick: number; big?: boolean }) {
  const t = useThumb(vol, e);
  if (e.dir) return <FolderIcon vol={vol} path={e.path} tick={tick} frosted={big} />;
  return t && "img" in t ? <span class={`fz-pic ${t.w / t.h > 1.11 ? "fz-broad" : ""}`} style={{ aspectRatio: `${t.w} / ${t.h}` }}><img src={t.img} alt="" draggable={false} />{t.play && <span class="fz-play"><Icon n="play" size={18} /></span>}</span>
    : t && "text" in t ? <Paper text={t.text} /> : <Sheet name={e.name} />;
}
function Item({ id, m, vol, e, tick, list, stop, on, picking, focus, note, where, style, activate, toggle, menu, drag }: ItemProps) {
  const [mouse, setMouse] = useState(false), hold = useRef({ t: 0, x: 0, y: 0, fired: false });
  const drop = e.dir ? dropZone(m, () => ({ vol, path: join(e.path) })) : {};
  const mark = <button class="fz-mark" tabIndex={-1} aria-label={on ? `Unselect ${e.name}` : `Select ${e.name}`} onClick={(x) => { x.stopPropagation(); toggle(); }}><Icon n="check" size={14} /></button>;
  const has = note?.note || note?.tags?.length;
  return (
    <div id={id} class={`fz-item ${list ? "fz-row" : "fz-cell"} ${on ? "fz-on" : ""} ${picking ? "fz-picking" : ""} ${focus ? "fz-focus" : ""}`} style={style} role="option" aria-selected={on} aria-label={e.name} data-path={e.path} draggable={mouse} title={stop < 4 ? e.name : undefined}
      onPointerEnter={(x) => setMouse(x.pointerType === "mouse")}
      onPointerDown={(x) => {
        setMouse(x.pointerType === "mouse");
        hold.current.fired = false;
        if (x.pointerType === "mouse") return;
        const h = hold.current; h.x = x.clientX; h.y = x.clientY;
        clearTimeout(h.t);
        h.t = window.setTimeout(() => { h.fired = true; navigator.vibrate?.(12); menu(); }, 480);
      }}
      onPointerMove={(x) => { const h = hold.current; if (h.t && Math.hypot(x.clientX - h.x, x.clientY - h.y) > 9) { clearTimeout(h.t); h.t = 0; } }}
      onPointerUp={() => clearTimeout(hold.current.t)} onPointerCancel={() => clearTimeout(hold.current.t)}
      onClick={(x) => { if (hold.current.fired) { hold.current.fired = false; return; } activate(x); }}
      onContextMenu={(x) => { x.preventDefault(); x.stopPropagation(); clearTimeout(hold.current.t); if (hold.current.fired) return; if ((x as unknown as PointerEvent).pointerType === "touch") { hold.current.fired = true; menu(); } else menu({ x: x.clientX, y: x.clientY }); }}
      onDragStart={(x) => { m.drag = drag(); x.dataTransfer!.effectAllowed = "copyMove"; x.dataTransfer!.setData("text/plain", m.drag.map((r) => baseOf(r.path)).join("\n")); }}
      onDragEnd={() => { m.drag = null; }} {...drop}>
      <span class="fz-thumb"><Pic vol={vol} e={e} tick={tick} big={stop > 3} />{!list && mark}</span>
      <span class="fz-name"><span>{e.name}</span>{has ? <i class="fz-noted" title={[note?.note, ...(note?.tags ?? []).map((t) => `#${t}`)].filter(Boolean).join("  ")}>{note?.tags?.length ? note.tags.map((t) => `#${t}`).join(" ") : "note"}</i> : null}{where && <i>{where}</i>}</span>
      {(list || stop > 3) && <span class="fz-meta">{list && stop === 1 && !e.dir ? <i class="fz-m-kind">{kindOfName(e.name) === "other" ? "" : KIND_LABEL[kindOfName(e.name)]}</i> : list && stop === 1 ? <i class="fz-m-kind" /> : null}<i class="fz-m-size">{e.dir ? "" : e.size === undefined ? "" : formatBytes(e.size)}</i><i class="fz-m-date">{e.dir ? "" : when(e.mtime)}</i></span>}
      {list && mark}
    </div>
  );
}

export const Ladder = ({ m, s }: { m: Manager; s: State }) => (
  <input class="fz-ladder" type="range" min={0} max={STOPS - 1} step={1} value={s.view.stop} aria-label="Size" aria-valuetext={["Compact list", "List", "Small", "Medium", "Large", "Very large"][s.view.stop]} data-testid="ladder" onInput={(e) => m.setView({ stop: Number((e.currentTarget as HTMLInputElement).value) })} />
);
