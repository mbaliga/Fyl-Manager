import { useEffect, useRef, useState } from "preact/hooks";
import { useStore } from "../../lib/store";
import { fromInput } from "../places";
import { isQuery } from "../search";
import type { Manager, State } from "../state";
import { baseOf, parentOf } from "../vfs/paths";
import { Browser, Crumbs, dropZone, Filters, Ladder, Pic, SearchBox } from "./Browser";
import { FolderDefs } from "./Folder";
import { Bin, Home } from "./Home";
import { Icon, type IconName } from "./icons";
import { Sheets } from "./Sheets";

const Btn = ({ n, label, run, id, cls = "" }: { n: IconName; label: string; run(): void; id?: string; cls?: string }) => <button class={`fz-icon ${cls}`} aria-label={label} title={label} data-testid={id} onClick={run}><Icon n={n} /></button>;

function Tabs({ m, s }: { m: Manager; s: State }) {
  if (s.tabs.length < 2) return null;
  return (
    <div class="fz-tabs" role="tablist" aria-label="Tabs">{s.tabs.map((t, i) => {
      const v = m.vol(t.vol), n = t.vol === "" ? "Home" : t.vol === "bin" ? "Bin" : t.path ? baseOf(t.path) : v?.name ?? "";
      return <span key={i} class={i === s.tab ? "fz-now" : ""} {...dropZone(m, () => (v ? { vol: v, path: t.path } : null))}><button role="tab" aria-selected={i === s.tab} onClick={() => m.useTab(i)}>{n}</button><button class="fz-x" aria-label={`Close tab ${n}`} onClick={() => m.closeTab(i)}><Icon n="close" size={13} /></button></span>;
    })}<button class="fz-x" aria-label="New tab" onClick={() => m.newTab()}><Icon n="add" size={16} /></button></div>
  );
}

function Tray({ m, s }: { m: Manager; s: State }) {
  const refs = [...s.sel.values()], h = m.here, away = h && refs.some((r) => r.vol !== h.vol || parentOf(r.path) !== h.path);
  return (
    <div class="fz-tray" data-testid="tray" role="toolbar" aria-label={`${refs.length} selected`}>
      {away && <div class="fz-here"><button class="fz-main" data-testid="copy-here" onClick={() => void m.put(refs, h, false)}>Copy here</button><button class="fz-main" data-testid="move-here" onClick={() => void m.put(refs, h, true)}>Move here</button></div>}
      <div class="fz-bar">
        <button class="fz-held" onClick={() => m.open({ t: "tray" })} aria-label={`Show the ${refs.length} selected`}>
          <span class={`fz-fan fz-n${Math.min(3, refs.length)}`}>{refs.slice(-3).map((r) => <span key={`${r.vol.id}${r.path}`}><Pic vol={r.vol} e={{ path: r.path, name: baseOf(r.path), dir: r.dir, size: 0 }} tick={s.tick} /></span>)}</span><b>{refs.length}</b>
        </button>
        <Btn n="zip" label="Compress" run={() => m.open({ t: "zip", refs, lock: false })} />
        <Btn n="convert" label="Convert" run={() => m.open({ t: "convert", refs: refs.filter((r) => !r.dir) })} />
        <Btn n="bin" label="Delete" run={() => void m.remove(refs)} />
        <Btn n="more" label="More" id="tray-more" run={() => m.open({ t: "menu", refs })} />
        <Btn n="close" label="Unselect all" id="unselect" run={() => m.clearSel()} />
      </div>
    </div>
  );
}

function Say({ m, s }: { m: Manager; s: State }) {
  return (
    <div class="fz-say" role="status" aria-live="polite">
      {s.jobs.map((j) => { const p = j.progress, r = p?.total ? Math.min(1, p.done / p.total) : 0; return (
        <div class="fz-job" key={j.id} data-testid="job"><span class="fz-cell-run" style={{ "--r": r } as never} /><span><b>{j.label}</b><i>{p?.name ? baseOf(p.name) : ""}</i></span><button class="fz-link" onClick={j.cancel}>Stop</button></div>); })}
      {s.toasts.map((t) => (
        <div class={`fz-toast ${t.bad ? "fz-bad" : ""}`} key={t.id} role={t.bad ? "alert" : undefined} data-testid="toast"><span>{t.text}</span>{t.go && <button class="fz-link" onClick={() => { m.store.set({ toasts: [] }); t.go!.run(); }}>{t.go.label}</button>}{t.undo && <button class="fz-link" data-testid="undo" onClick={() => void m.undo(t.undo)}>Undo</button>}</div>))}
    </div>
  );
}

export function ManagerApp({ m, shown }: { m: Manager; shown: boolean }) {
  const s = useStore(m.store), l = m.loc, browsing = !!m.here, [seek, setSeek] = useState(false), clip = useRef<{ move: boolean } | null>(null);
  const was = useRef(shown);
  useEffect(() => { if (shown && !was.current) m.viewerClosed(); was.current = shown; }, [shown]);
  useEffect(() => { setSeek(false); }, [l.vol, l.path, s.tab]);
  useEffect(() => { if (shown && browsing && !s.sheet && !matchMedia("(pointer: coarse)").matches) document.querySelector<HTMLElement>(".fz-scroll")?.focus({ preventScroll: true }); }, [l.vol, l.path, shown]);

  useEffect(() => {
    if (!shown) return;
    const key = (e: KeyboardEvent) => {
      if (m.s.sheet) { if (e.key === "Escape") { e.preventDefault(); m.closeSheet(); } return; }
      if ((e.target as HTMLElement).closest?.("input,textarea,select")) return;
      const c = e.ctrlKey || e.metaKey, k = e.key.toLowerCase();
      if (((c && k === "f") || (!c && k === "/")) && m.here) { e.preventDefault(); const i = document.querySelector<HTMLInputElement>(".fz-top .fz-search input"); if (i?.offsetParent) i.focus(); else setSeek(true); }
      else if (c && k === "z") { e.preventDefault(); void m.undo(); }
      else if (c && (k === "c" || k === "x") && m.s.sel.size && !String(getSelection())) { e.preventDefault(); clip.current = { move: k === "x" }; m.say(`${m.s.sel.size} ready to ${k === "x" ? "move" : "copy"}. Paste where you want ${m.s.sel.size === 1 ? "it" : "them"}`); }
      else if (e.key === "Escape") m.clearSel();
    };
    const paste = (e: ClipboardEvent) => {
      if (m.s.sheet || (e.target as HTMLElement).closest?.("input,textarea")) return;
      const f = [...(e.clipboardData?.files ?? [])];
      if (f.length) { e.preventDefault(); void m.receive(fromInput(f)); }
      else if (clip.current && m.s.sel.size && m.here) { e.preventDefault(); const c = clip.current; clip.current = null; void m.put(m.selected, m.here, c.move); }
    };
    addEventListener("keydown", key); addEventListener("paste", paste as never);
    return () => { removeEventListener("keydown", key); removeEventListener("paste", paste as never); };
  }, [shown]);

  if (!s.ready) return <div class="fz" data-testid="dropzone" />;
  const deep = seek || isQuery(s.query);
  return (
    <div class={`fz ${s.sel.size ? "fz-has" : ""} ${seek && browsing ? "fz-seek" : ""}`} data-testid="dropzone" data-ready={s.entries !== null} {...dropZone(m, () => m.target)}>
      <FolderDefs />
      <header class="fz-top">
        <Tabs m={m} s={s} />
        <div class="fz-line">
          {l.vol ? <Btn n="home" label="Home" id="home-btn" run={() => m.go({ vol: "", path: "" })} /> : <span class="fz-logo" aria-label="Fylz"><Logo />Fylz</span>}
          {browsing && <SearchBox m={m} s={s} close={() => setSeek(false)} />}
          <span class="fz-grow" />
          {browsing && <Ladder m={m} s={s} />}
          {browsing && <Btn n="view" label="View and sort" run={() => m.open({ t: "view" })} />}
          <Btn n={s.theme === "dark" || (s.theme === "auto" && document.documentElement.dataset.theme === "dark") ? "sun" : "moon"} label="Light or dark" id="fz-theme" run={() => m.setTheme(document.documentElement.dataset.theme === "dark" ? "light" : "dark")} />
          {l.vol !== "bin" && <button class="fz-main fz-add" data-testid="add" onClick={() => m.open({ t: "add" })}><Icon n="add" size={20} />Add</button>}
        </div>
      </header>
      {l.vol === "bin" ? <Bin m={m} s={s} /> : !browsing ? <Home m={m} s={s} /> : (
        <Browser key={`${l.vol}|${l.path}|${s.tab}`} m={m} s={s} top={<div class="fz-head">{seek && <SearchBox m={m} s={s} close={() => setSeek(false)} autoFocus />}{!(seek && s.query.text) && <Crumbs m={m} s={s} />}<Filters m={m} s={s} seeking={deep && (seek || !!s.query.text || s.query.deep && s.query.kind !== "any")} /></div>} />)}
      <div class="fz-dock">
        <Say m={m} s={s} />
        {s.sel.size ? <Tray m={m} s={s} /> : (
          <nav class="fz-bar fz-phone" aria-label="Actions">
            {l.vol && <Btn n="home" label="Home" run={() => m.go({ vol: "", path: "" })} />}
            {browsing && <Btn n="search" label="Search" id="dock-search" run={() => setSeek(true)} />}
            {l.vol !== "bin" && <Btn n="add" label="Add" id="dock-add" cls="fz-plus" run={() => m.open({ t: "add" })} />}
            <Btn n="view" label="View and sort" id="dock-view" run={() => m.open({ t: "view" })} />
          </nav>)}
      </div>
      <Sheets m={m} s={s} />
    </div>
  );
}
const Logo = () => <svg width="26" height="23" viewBox="0 0 139 124" aria-hidden="true"><rect x="9" y="11" width="122" height="113" rx="10" fill="var(--fz-ink)" opacity=".28" /><rect x="44" y="6" width="62" height="70" rx="5" transform="rotate(8 75 41)" fill="var(--fz-glow)" /><path transform="translate(0 19)" d="M.8 10.8C.4 5 5 0 10.8 0h41.8c3.4 0 6.6 1.7 8.4 4.6l5 7.8A10 10 0 0 0 74.500 17h53.800c5.800 0 10.400 4.900 10 10.700l-4.700 68c-.4 5.200-4.700 9.300-10 9.300H17.300c-5.300 0-9.600-4-10-9.200Z" fill="var(--fz-accent)" /></svg>;
