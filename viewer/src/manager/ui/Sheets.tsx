import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "preact/hooks";
import type { ComponentChildren } from "preact";
import { formatBytes } from "../../lib/format";
import { FAMILY_LABEL, familyOf, targetsFor, type Family, type Target } from "../convert";
import { extOf, kindOfName } from "../kinds";
import { NO_RULES, plan, type Rules } from "../ops/bulk";
import { readNotes } from "../ops/notes";
import { walk, type Conflict, type Ref } from "../ops/ops";
import { canOpenFolders, fromInput } from "../places";
import { refKey, type Manager, type SheetSpec, type Sort, type State } from "../state";
import { baseOf, nameProblem, parentOf, splitName } from "../vfs/paths";
import { Ladder, Pic, when } from "./Browser";
import { Icon, type IconName } from "./icons";

/**
 * A button with the browser's own file input stretched over it, so the tap lands on the input itself. It has no
 * `accept` list: iPadOS greys out every file it can't match to one.
 */
export function PickFiles({ m, children, cls, folder }: { m: Manager; children: ComponentChildren; cls: string; folder?: boolean }) {
  return (
    <span class={`${cls} fz-pick`}>
      {children}
      <input type="file" multiple aria-label={folder ? "Add a folder" : "Add files"} data-testid={folder ? "add-folder" : "add-files"} {...((folder ? { webkitdirectory: true } : {}) as object)}
        onChange={(e) => { const i = e.currentTarget as HTMLInputElement, l = fromInput(i.files ?? []); i.value = ""; if (l.length) void m.receive(l); }} />
    </span>
  );
}

/** What had the focus before the first of a chain of sheets opened. */
let origin: HTMLElement | null = null;

function Frame({ m, title, children, at, wide, label }: { m: Manager; title?: ComponentChildren; children: ComponentChildren; at?: { x: number; y: number }; wide?: boolean; label: string }) {
  const ref = useRef<HTMLDivElement>(null), pop = at && innerWidth >= 700;
  const [pos, setPos] = useState<{ left: string; top: string } | undefined>(pop ? { left: `${at.x}px`, top: `${at.y}px` } : undefined);
  useLayoutEffect(() => {
    const el = ref.current!, now = document.activeElement as HTMLElement | null;
    if (now && now !== document.body && !now.closest(".fz-sheet")) origin = now;
    (el.querySelector<HTMLElement>("[data-first]") ?? el).focus({ preventScroll: true });
    if (pop) { const r = el.getBoundingClientRect(); setPos({ left: `${Math.max(8, Math.min(at.x, innerWidth - r.width - 8))}px`, top: `${Math.max(8, Math.min(at.y, innerHeight - r.height - 8))}px` }); }
    return () => { setTimeout(() => { if (!document.querySelector(".fz-sheet") && (!document.activeElement || document.activeElement === document.body)) origin?.focus({ preventScroll: true }); }); };
  }, []);
  const key = (e: KeyboardEvent) => {
    e.stopPropagation();
    if (e.key === "Escape") { e.preventDefault(); m.closeSheet(); return; }
    const all = [...ref.current!.querySelectorAll<HTMLElement>("button:not(:disabled),input:not(:disabled),textarea,select,[tabindex='0']")].filter((x) => x.offsetParent !== null), i = all.indexOf(document.activeElement as HTMLElement);
    if (e.key === "Tab" && all.length) { e.preventDefault(); all[(i + (e.shiftKey ? -1 : 1) + all.length) % all.length]!.focus(); }
    if (pop && (e.key === "ArrowDown" || e.key === "ArrowUp") && all.length) { e.preventDefault(); all[(i + (e.key === "ArrowDown" ? 1 : -1) + all.length) % all.length]!.focus(); }
  };
  return (
    <div class={`fz-veil ${pop ? "fz-pop" : ""}`} onClick={(e) => { if (e.target === e.currentTarget) m.closeSheet(); }} onContextMenu={(e) => { if (e.target === e.currentTarget) { e.preventDefault(); m.closeSheet(); } }}>
      <div class={`fz-sheet ${wide ? "fz-wide" : ""}`} ref={ref} role="dialog" aria-modal="true" aria-label={label} tabIndex={-1} style={pos} onKeyDown={key} data-testid="sheet">
        {title && <h2>{title}</h2>}
        {children}
      </div>
    </div>
  );
}
const Row = ({ i, children, run, bad, sub, first }: { i: IconName; children: ComponentChildren; run(): void; bad?: boolean; sub?: string; first?: boolean }) => (
  <button class={`fz-act ${bad ? "fz-bad" : ""}`} onClick={run} {...(first ? { "data-first": true } : {})}><Icon n={i} /><span>{children}{sub && <i>{sub}</i>}</span></button>
);
const Choice = <T extends string | number>({ list, now, pick, label }: { list: [T, string][]; now: T; pick(v: T): void; label: string }) => (
  <div class="fz-choice" role="radiogroup" aria-label={label}>{list.map(([k, n]) => <button type="button" key={k} role="radio" aria-checked={k === now} onClick={() => pick(k)}>{n}</button>)}</div>
);
const Field = ({ label, value, set, first, bad, type = "text", hint, id }: { label: string; value: string; set(v: string): void; first?: boolean; bad?: string | null; type?: "text" | "password"; hint?: string; id?: string }) => (
  <label class={`fz-field ${bad ? "fz-wrong" : ""}`}><span>{label}</span><input data-testid={id} type={type as "text"} value={value} placeholder={hint} autocomplete={type === "password" ? "new-password" : "off"} autocapitalize="off" spellcheck={false} {...(first ? { "data-first": true } : {})} onInput={(e) => set((e.currentTarget as HTMLInputElement).value)} />{bad && <em role="alert">{bad}</em>}</label>
);
const Buttons = ({ m, go, off, children }: { m: Manager; go: string; off?: boolean; children?: ComponentChildren }) => (
  <div class="fz-btns">{children}<button type="submit" class="fz-main" disabled={off} data-testid="go">{go}</button><button type="button" class="fz-plain" onClick={() => m.closeSheet()}>Take me back</button></div>
);
const Form = ({ run, children }: { run(): void; children: ComponentChildren }) => <form onSubmit={(e) => { e.preventDefault(); run(); }}>{children}</form>;
const many = (r: Ref[]) => (r.length === 1 ? baseOf(r[0]!.path) || r[0]!.vol.name : `${r.length} items`);

export function Sheets({ m, s }: { m: Manager; s: State }) {
  const x = s.sheet;
  if (!x) return null;
  switch (x.t) {
    case "add": return <Add m={m} />;
    case "view": return <ViewSheet m={m} s={s} />;
    case "about": return <About m={m} s={s} />;
    case "tray": return <Tray m={m} s={s} />;
    case "menu": return <Menu key={x.key} m={m} s={s} x={x} />;
    case "name": return <NameSheet m={m} what={x.what} />;
    case "rename": return <RenameSheet m={m} r={x.ref} />;
    case "bulk": return <Bulk m={m} s={s} refs={x.refs} />;
    case "clash": return <Clash m={m} x={x} />;
    case "zip": return <Zip m={m} refs={x.refs} lock={x.lock} />;
    case "password": return <Password key={String(x.wrong)} m={m} x={x} />;
    case "convert": return <ConvertSheet m={m} refs={x.refs} />;
    case "note": return <NoteSheet m={m} r={x.ref} />;
    case "place": return (
      <Frame m={m} label={x.place.name} at={x.at}>
        <Row first i="open" run={() => { m.closeSheet(); void m.openPlace(x.place); }}>Open</Row>
        <Row i="close" run={() => void m.forgetPlace(x.place.id)} sub="The folder and its files stay as they are">Remove from this list</Row>
      </Frame>);
    case "shred": return (
      <Frame m={m} label="Shred"><Form run={() => void m.shred(x.items)}>
        <p class="fz-ask">{x.items.length === 1 ? `Shred "${x.items[0]!.name}"?` : `Shred ${x.items.length} items?`}</p><p class="fz-sub">They can't be brought back.</p><Buttons m={m} go="Shred" />
      </Form></Frame>);
  }
}

function Add({ m }: { m: Manager }) {
  const folderInput = "webkitdirectory" in HTMLInputElement.prototype;
  return (
    <Frame m={m} label="Add" title="Add">
      <PickFiles m={m} cls="fz-act"><Icon n="put" /><span>Files</span></PickFiles>
      {folderInput && <PickFiles m={m} cls="fz-act" folder><Icon n="folder" /><span>A folder, as a copy</span></PickFiles>}
      <Row i="folder" run={() => m.open({ t: "name", what: "folder" })}>New folder</Row>
      <Row i="text" run={() => m.open({ t: "name", what: "text" })}>New text file</Row>
      {canOpenFolders() && <Row i="open" run={() => void m.addFolder()} sub="Changes are made in the folder itself">Open a folder on this device</Row>}
    </Frame>
  );
}

function ViewSheet({ m, s }: { m: Manager; s: State }) {
  return (
    <Frame m={m} label="View" title="View">
      <div class="fz-size"><Icon n="view" size={18} /><Ladder m={m} s={s} /><span>{["Compact", "List", "Small", "Medium", "Large", "Huge"][s.view.stop]}</span></div>
      <Choice<Sort> label="Sort by" list={[["name", "Name"], ["date", "Date"], ["size", "Size"], ["kind", "Type"]]} now={s.view.sort} pick={(sort) => m.setView({ sort, up: false })} />
      <Choice<string> label="Order" list={s.view.sort === "name" || s.view.sort === "kind" ? [["down", "A to Z"], ["up", "Z to A"]] : s.view.sort === "date" ? [["down", "Newest first"], ["up", "Oldest first"]] : [["down", "Largest first"], ["up", "Smallest first"]]} now={s.view.up ? "up" : "down"} pick={(v) => m.setView({ up: v === "up" })} />
      <Choice<State["theme"]> label="Theme" list={[["auto", "Auto"], ["light", "Light"], ["dark", "Dark"]]} now={s.theme} pick={(t) => m.setTheme(t)} />
      {m.here && <Row i="all" run={() => { m.choose((s.hits ?? s.entries ?? []).map((e) => ({ vol: m.here!.vol, path: e.path, dir: e.dir }))); m.closeSheet(); }}>Select all</Row>}
      <Row i="add" run={() => { m.closeSheet(); m.newTab(); }}>New tab</Row>
    </Frame>
  );
}

function About({ m, s }: { m: Manager; s: State }) {
  const mem = m.vol("shelf")?.kind === "memory";
  return (
    <Frame m={m} label="About Fylz" title="Fylz">
      <div class="fz-about">
        <p>Files are opened and changed inside this browser. Nothing is uploaded, and there is no account.</p>
        <p>{mem ? "This browser gives Fylz no storage (a private window does this), so the shelf is empty again when the tab closes." : "The shelf holds copies in this browser's own storage. Clearing the browser's website data deletes them, and Safari does so by itself after 7 days without a visit unless Fylz is on the Home Screen. Keep the only copy of something elsewhere."}</p>
        <p>{canOpenFolders() ? "A folder you open is the real one: changes happen on your disk, and deleted files wait in its recycle bin (a hidden folder named .fylz-bin)." : "This browser can't open a folder in place. Chrome and Edge on a computer can."}</p>
        {s.usage && <p>{formatBytes(s.usage.used)} used of the {formatBytes(s.usage.quota)} this browser allows.</p>}
        <dl><dt>Open</dt><dd>Enter</dd><dt>Select</dt><dd>Space, or Ctrl and click</dd><dt>Up a folder</dt><dd>Backspace</dd><dt>Search</dt><dd>/</dd><dt>Rename</dt><dd>F2</dd><dt>Copy, move here</dt><dd>Ctrl C, Ctrl X, Ctrl V</dd><dt>Delete, undo</dt><dd>Delete, Ctrl Z</dd><dt>Size</dt><dd>+ and −</dd></dl>
      </div>
      <button class="fz-plain" data-first onClick={() => m.closeSheet()}>Close</button>
    </Frame>
  );
}

function useSize(refs: Ref[]): { files: number; bytes: number } | null {
  const [v, set] = useState<{ files: number; bytes: number } | null>(null);
  useEffect(() => {
    const ac = new AbortController();
    void (async () => { let files = 0, bytes = 0; for (const r of refs) for (const t of await walk(r.vol, r.path, ac.signal)) if (!t.dir) { files++; bytes += t.size; } if (!ac.signal.aborted) set({ files, bytes }); })().catch(() => {});
    return () => ac.abort();
  }, []);
  return v;
}

export function Menu({ m, s, x }: { m: Manager; s: State; x: SheetSpec & { t: "menu" } }) {
  const { refs } = x, one = refs.length === 1 ? refs[0]! : null, size = useSize(refs);
  const [st, setSt] = useState<{ mtime?: number } | null>(null);
  useEffect(() => { if (one) void one.vol.stat(one.path).then(setSt).catch(() => {}); }, []);
  const done = (f: () => void) => () => { m.closeSheet(); f(); };
  const files = refs.filter((r) => !r.dir), can = files.some((r) => familyOf(baseOf(r.path))), name = one ? baseOf(one.path) : "";
  const arch = one && !one.dir && (kindOfName(name) === "archive") && !/^(iso|dmg|cab|deb|rpm)$/.test(extOf(name));
  const on = refs.every((r) => s.sel.has(refKey(r))), away = m.here && refs.some((r) => r.vol !== m.here!.vol || parentOf(r.path) !== m.here!.path);
  return (
    <Frame m={m} label={many(refs)} at={x.at}>
      <div class="fz-what">
        {one && <span class="fz-thumb"><Pic vol={one.vol} e={{ path: one.path, name, dir: one.dir, size: size?.bytes, mtime: st?.mtime }} tick={s.tick} /></span>}
        <span><b>{many(refs)}</b><i>{[size ? (one && !one.dir ? formatBytes(size.bytes) : `${size.files.toLocaleString()} ${size.files === 1 ? "file" : "files"}, ${formatBytes(size.bytes)}`) : " ", one && !one.dir ? when(st?.mtime) : ""].filter(Boolean).join(", ")}</i></span>
      </div>
      <div class="fz-acts">
        {one && <Row first i="open" run={done(() => (one.dir ? m.go({ vol: one.vol.id, path: one.path }) : void m.openFile(one.vol, one.path)))}>Open</Row>}
        {one?.dir && <Row i="add" run={done(() => m.newTab({ vol: one.vol.id, path: one.path }))}>Open in a new tab</Row>}
        {!on && <Row i="check" run={done(() => m.choose(refs))}>Select</Row>}
        {away && <><Row i="copy" run={done(() => void m.put(refs, m.here!, false))}>Copy here</Row><Row i="put" run={done(() => void m.put(refs, m.here!, true))}>Move here</Row></>}
        {arch && <Row i="zip" run={done(() => void m.unzip(one))}>Unpack</Row>}
        <hr />
        <Row i="edit" run={() => m.open(one ? { t: "rename", ref: one } : { t: "bulk", refs })}>Rename</Row>
        <Row i="copy" run={() => void m.duplicate(refs)}>Duplicate</Row>
        {can && <Row i="convert" run={() => m.open({ t: "convert", refs: files })}>Convert</Row>}
        <Row i="zip" run={() => m.open({ t: "zip", refs, lock: false })}>Compress</Row>
        <Row i="lock" run={() => m.open({ t: "zip", refs, lock: true })}>Lock with a password</Row>
        {one && <Row i="note" run={() => m.open({ t: "note", ref: one })}>Note and tags</Row>}
        <hr />
        {m.canShare(refs) && <Row i="share" run={() => void m.share(refs)}>Share</Row>}
        <Row i="save" run={() => void m.download(refs)}>Save a copy</Row>
        <Row i="bin" bad run={done(() => void m.remove(refs))}>Delete</Row>
      </div>
    </Frame>
  );
}

function Tray({ m, s }: { m: Manager; s: State }) {
  const by = new Map<string, Ref[]>();
  for (const r of s.sel.values()) { const k = [r.vol.name, ...parentOf(r.path).split("/").filter(Boolean)].join(" / "); by.set(k, [...(by.get(k) ?? []), r]); }
  useEffect(() => { if (!s.sel.size) m.closeSheet(); }, [s.sel.size]);
  return (
    <Frame m={m} label="Selected" title={`${s.sel.size} selected`}>
      <div class="fz-tray-list">{[...by].map(([k, l]) => <section key={k}><h3>{k}</h3>{l.map((r) => (
        <div class="fz-tray-row" key={refKey(r)}><span class="fz-thumb"><Pic vol={r.vol} e={{ path: r.path, name: baseOf(r.path), dir: r.dir, size: 0 }} tick={s.tick} /></span><span class="fz-name">{baseOf(r.path)}</span><button class="fz-icon" aria-label={`Unselect ${baseOf(r.path)}`} onClick={() => m.toggle(r, false)}><Icon n="close" size={18} /></button></div>
      ))}</section>)}</div>
      <button class="fz-plain" onClick={() => { m.clearSel(); m.closeSheet(); }}>Unselect all</button>
    </Frame>
  );
}

function NameSheet({ m, what }: { m: Manager; what: "folder" | "text" }) {
  const [v, set] = useState(""), bad = v ? nameProblem(v) : null;
  return <Frame m={m} label="Name" title={what === "folder" ? "New folder" : "New text file"}><Form run={() => { if (v.trim() && !bad) void m.create(what, v.trim()); }}><Field first id="name" label="Name" value={v} set={set} bad={bad} /><Buttons m={m} go="Create" off={!v.trim() || !!bad} /></Form></Frame>;
}
function RenameSheet({ m, r }: { m: Manager; r: Ref }) {
  const was = baseOf(r.path), [v, set] = useState(was), bad = nameProblem(v.trim()), ref = useRef<HTMLDivElement>(null);
  useEffect(() => { const i = ref.current!.querySelector("input")!; i.focus(); i.setSelectionRange(0, r.dir ? was.length : splitName(was)[0].length); }, []);
  return <Frame m={m} label="Rename" title="Rename"><Form run={() => { if (!bad) { if (v.trim() === was) m.closeSheet(); else void m.rename(r, v); } }}><div ref={ref}><Field id="name" label="Name" value={v} set={set} bad={bad} /></div><Buttons m={m} go="Rename" off={!!bad} /></Form></Frame>;
}

function Bulk({ m, s, refs }: { m: Manager; s: State; refs: Ref[] }) {
  const [r, set] = useState<Rules>(NO_RULES), [others, setOthers] = useState<Set<string>>(new Set()), up = (x: Partial<Rules>) => set({ ...r, ...x });
  useEffect(() => { void (async () => { const o = new Set<string>(); for (const k of new Map(refs.map((x) => [`${x.vol.id}|${parentOf(x.path)}`, x])).values()) for (const n of await k.vol.names(parentOf(k.path))) o.add(n); for (const x of refs) o.delete(baseOf(x.path).toLowerCase()); setOthers(o); })(); }, []);
  const times = new Map((s.entries ?? []).map((e) => [e.path, e.mtime]));
  const p = useMemo(() => plan(refs.map((x) => ({ name: baseOf(x.path), dir: x.dir, mtime: times.get(x.path) })), r, others), [r, others]);
  const bad = p.find((x) => x.problem), change = p.filter((x) => x.from !== x.to).length;
  return (
    <Frame m={m} label="Rename" title={`Rename ${refs.length}`} wide>
      <Form run={() => { if (!bad && change) void m.renameAll(refs, p); }}>
        <div class="fz-rules">
          <Field first id="find" label="Find" value={r.find} set={(find) => up({ find })} />
          <Field id="replace" label="Replace with" value={r.replace} set={(replace) => up({ replace })} />
          <Field id="pattern" label="Pattern" value={r.pattern} set={(pattern) => up({ pattern })} />
          <div class="fz-tokens">{["{name}", "{n}", "{date}"].map((t) => <button type="button" key={t} onClick={() => up({ pattern: r.pattern + (r.pattern && !/[\s_-]$/.test(r.pattern) ? " " : "") + t })}>{t === "{n}" ? "+ number" : t === "{date}" ? "+ date" : "+ name"}</button>)}</div>
          <Choice<Rules["letters"]> label="Letters" list={[["keep", "As is"], ["lower", "lower"], ["upper", "UPPER"], ["title", "Title"]]} now={r.letters} pick={(letters) => up({ letters })} />
          <label class="fz-tick"><input type="checkbox" checked={r.regex} onChange={(e) => up({ regex: (e.currentTarget as HTMLInputElement).checked })} /><span>Regular expression</span></label>
        </div>
        <ol class="fz-plan" data-testid="plan">{p.slice(0, 300).map((x, i) => <li key={i} class={x.problem ? "fz-bad" : x.from === x.to ? "fz-same" : ""}><i>{x.from}</i><b>{x.to}</b></li>)}</ol>
        <p class="fz-sub" role="status">{bad ? `${bad.to || bad.from}: ${bad.problem}` : change ? `${change} will change` : "Nothing changes yet"}</p>
        <Buttons m={m} go="Rename" off={!!bad || !change} />
      </Form>
    </Frame>
  );
}

function Clash({ m, x }: { m: Manager; x: SheetSpec & { t: "clash" } }) {
  const pick = (c: Conflict) => () => x.answer(c);
  return (
    <Frame m={m} label="Name already taken">
      <p class="fz-ask">{x.names.length === 1 ? `"${x.names[0]}" is already there` : `${x.names.length} of these names are already there`}</p>
      <div class="fz-btns"><button class="fz-main" data-first onClick={pick("both")}>Keep both</button><button class="fz-plain" onClick={pick("replace")}>Replace<i>the old goes to the bin</i></button><button class="fz-plain" onClick={pick("skip")}>Skip</button><button class="fz-plain" onClick={() => m.closeSheet()}>Take me back</button></div>
    </Frame>
  );
}

function Zip({ m, refs, lock }: { m: Manager; refs: Ref[]; lock: boolean }) {
  const start = refs.length === 1 ? (refs[0]!.dir ? baseOf(refs[0]!.path) || refs[0]!.vol.name : splitName(baseOf(refs[0]!.path))[0]) : baseOf(parentOf(refs[0]!.path)) || "Archive";
  const [name, setName] = useState(start), [kind, setKind] = useState<"zip" | "tar.gz">("zip"), [pw, setPw] = useState(""), [see, setSee] = useState(false), [drop, setDrop] = useState(false);
  const bad = nameProblem(name), locked = lock || !!pw;
  return (
    <Frame m={m} label={lock ? "Lock with a password" : "Compress"} title={lock ? "Lock with a password" : "Compress"}>
      <Form run={() => { if (!bad && (!lock || pw)) void m.zip(refs, name.trim(), pw ? "zip" : kind, pw, drop); }}>
        <Field first={!lock} id="name" label="Name" value={name} set={setName} bad={bad} />
        {!locked && <Choice<"zip" | "tar.gz"> label="Format" list={[["zip", "ZIP"], ["tar.gz", "TAR.GZ"]]} now={kind} pick={setKind} />}
        {(kind === "zip" || locked) && <div class="fz-pw"><Field first={lock} id="password" label={lock ? "Password" : "Password, if you want one"} type={see ? "text" : "password"} value={pw} set={setPw} /><button type="button" class="fz-link" onClick={() => setSee(!see)}>{see ? "Hide" : "Show"}</button></div>}
        {locked && <p class="fz-sub">A lost password can't be recovered. File names stay readable.</p>}
        <label class="fz-tick"><input type="checkbox" checked={drop} onChange={(e) => setDrop((e.currentTarget as HTMLInputElement).checked)} /><span>Then put the {refs.length === 1 ? "original" : "originals"} in the bin</span></label>
        <Buttons m={m} go={lock ? "Lock" : "Compress"} off={!!bad || (lock && !pw)} />
      </Form>
    </Frame>
  );
}
function Password({ m, x }: { m: Manager; x: SheetSpec & { t: "password" } }) {
  const [v, set] = useState(""), [see, setSee] = useState(false);
  return <Frame m={m} label="Password" title={x.name}><Form run={() => { if (v) x.answer(v); }}><div class="fz-pw"><Field first id="password" label="Password" type={see ? "text" : "password"} value={v} set={set} bad={x.wrong && !v ? "That wasn't it" : null} /><button type="button" class="fz-link" onClick={() => setSee(!see)}>{see ? "Hide" : "Show"}</button></div><Buttons m={m} go="Unpack" off={!v} /></Form></Frame>;
}

function ConvertSheet({ m, refs }: { m: Manager; refs: Ref[] }) {
  const groups = useMemo(() => { const g = new Map<Family, string[]>(); for (const r of refs) { const f = familyOf(baseOf(r.path)); if (f) g.set(f, [...(g.get(f) ?? []), baseOf(r.path)]); } return [...g]; }, []);
  const [to, set] = useState<Partial<Record<Family, Target>>>({}), [edge, setEdge] = useState(0), [q, setQ] = useState(85), [webp, setWebp] = useState(true);
  useEffect(() => { void import("../convert/image").then((i) => i.canWriteWebp()).then(setWebp); }, []);
  const chosen = groups.flatMap(([f]) => (to[f] ? [{ family: f, target: to[f] }] : [])), pic = chosen.some((c) => c.target.picture), lossy = chosen.some((c) => c.target.picture && c.target.id !== "png");
  const left = refs.length - groups.reduce((a, [, l]) => a + l.length, 0);
  return (
    <Frame m={m} label="Convert" title={`Convert ${refs.length === 1 ? baseOf(refs[0]!.path) : ""}`}>
      <Form run={() => { if (chosen.length) void m.convert(refs, chosen, { edge, quality: q / 100 }); }}>
        {groups.map(([f, names]) => (
          <section class="fz-conv" key={f}>
            {(groups.length > 1 || names.length > 1) && <h3>{names.length} {FAMILY_LABEL[f][names.length === 1 ? 0 : 1]}</h3>}
            <Choice<string> label="Convert to" list={targetsFor(f, names).filter((t) => t.id !== "webp" || webp).map((t) => [t.id, t.label])} now={to[f]?.id ?? ""} pick={(id) => set({ ...to, [f]: to[f]?.id === id ? undefined : targetsFor(f, names).find((t) => t.id === id) })} />
            {to[f]?.note && <p class="fz-sub">{to[f]!.note}</p>}
          </section>
        ))}
        {pic && <Choice<number> label="Longest side" list={[[0, "Full size"], [4096, "4096"], [2048, "2048"], [1080, "1080"], [512, "512 px"]]} now={edge} pick={setEdge} />}
        {lossy && <label class="fz-size"><span>Quality</span><input class="fz-ladder" type="range" min={30} max={100} step={5} value={q} onInput={(e) => setQ(Number((e.currentTarget as HTMLInputElement).value))} /><span>{q}</span></label>}
        {pic && <p class="fz-sub">Camera and location details are left out.</p>}
        {left > 0 && <p class="fz-sub">{left} can't be converted</p>}
        <Buttons m={m} go="Convert" off={!chosen.length} />
      </Form>
    </Frame>
  );
}

function NoteSheet({ m, r }: { m: Manager; r: Ref }) {
  const [note, setNote] = useState(""), [tags, setTags] = useState(""), [ready, setReady] = useState(false);
  useEffect(() => { void readNotes(r.vol, parentOf(r.path)).then((s) => { const n = s[baseOf(r.path)]; setNote(n?.note ?? ""); setTags((n?.tags ?? []).join(", ")); setReady(true); }); }, []);
  return (
    <Frame m={m} label="Note and tags" title={baseOf(r.path)}><Form run={() => void m.note(r, { note, tags: tags.split(/[,\s]+/) })}>
      <label class="fz-field fz-area"><span>Note</span><textarea data-first data-testid="note" rows={4} disabled={!ready} value={note} onInput={(e) => setNote((e.currentTarget as HTMLTextAreaElement).value)} /></label>
      <Field id="tags" label="Tags" hint="work, trip" value={tags} set={setTags} /><p class="fz-sub">Search finds both. #work finds the tag.</p><Buttons m={m} go="Keep" off={!ready} />
    </Form></Frame>
  );
}
