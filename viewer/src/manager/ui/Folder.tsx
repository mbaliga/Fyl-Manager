import { useEffect, useState } from "preact/hooks";
import type { Entry, Volume } from "../vfs/volume";
import { kindOfName } from "../kinds";
import { extOf } from "../../core/detect";
import { cachedThumb, peek, thumb, thumbKey, type Peek, type Thumb } from "../thumbs";

export function useThumb(vol: Volume, e: Entry): Thumb | undefined {
  const k = thumbKey(vol, e), [t, set] = useState<{ k: string; t: Thumb } | null>(null);
  useEffect(() => {
    if (e.dir || e.size === undefined || cachedThumb(vol, e) !== undefined) return;
    const ac = new AbortController();
    void thumb(vol, e, ac.signal).then((x) => { if (!ac.signal.aborted) set({ k, t: x }); });
    return () => ac.abort();
  }, [k]);
  return cachedThumb(vol, e) ?? (t?.k === k ? t.t : undefined);
}

/** The first lines of a text file on a sheet of paper. */
export const Paper = ({ text }: { text: string }) => <span class="fz-paper"><span>{text}</span></span>;

/** A file without a picture: a coloured page with its type and name, as in the Android app. */
export const Sheet = ({ name }: { name: string }) => (
  <span class={`fz-page fz-k-${kindOfName(name)}`}><b>{(extOf(name) || "file").slice(0, 5)}</b><i>{name}</i></span>
);

export function Card({ vol, e }: { vol: Volume; e: Entry }) {
  const t = useThumb(vol, e);
  return t && "img" in t ? <img src={t.img} alt="" draggable={false} /> : t && "text" in t ? <Paper text={t.text} /> : <Sheet name={e.name} />;
}

/**
 * The layered folder of the Android app (FolderIconSpec.kt): a back plate, up to three of the newest files, and a
 * frosted front plate. Drawn in 139 × 124 units of its own width, so it is sharp at any size.
 */
export function FolderIcon({ vol, path, tick, cards, frosted }: { vol?: Volume; path?: string; tick?: number; cards?: Peek; frosted?: boolean }) {
  const [p, set] = useState<Peek | null>(cards ?? null);
  useEffect(() => {
    if (cards || !vol) return;
    let on = true;
    void peek(vol, path ?? "").then((x) => { if (on) set(x); });
    return () => { on = false; };
  }, [vol, path, tick, cards]);
  const list = (p?.latest ?? []).slice(0, 3);
  return (
    <span class={`fz-folder fz-n${list.length} ${frosted ? "fz-frost" : ""}`} aria-hidden="true">
      <span class="fz-f-back" />
      <span class="fz-f-cards">{[...list].reverse().map((e, i) => <span class={`fz-f-card fz-s${list.length - 1 - i}`} key={e.path}>{vol && <Card vol={vol} e={e} />}</span>)}</span>
      <span class="fz-f-front" />
      <svg class="fz-f-line" viewBox="0 0 139 105"><path d={FRONT} fill="none" stroke-width="2" clip-path="url(#fz-front-u)" /><g><rect x="13" y="90" width="114" height="2" rx="1" /><rect x="14" y="95" width="112" height="2" rx="1" /></g></svg>
    </span>
  );
}
const FRONT = "M0.819788 10.7597C0.377473 4.9543 4.96868 0 10.7909 0H52.5597C55.9518 0 59.1127 1.71958 60.9554 4.5675L66.0446 12.4325C67.8873 15.2804 71.0482 17 74.4403 17H128.295C134.086 17 138.666 21.903 138.272 27.6802L133.635 95.68C133.278 100.927 128.917 105 123.659 105H17.2671C12.0389 105 7.69316 100.973 7.29598 95.76L0.819788 10.7597Z";
/** The plate's outline as a clip that scales with its box. */
export const FolderDefs = () => (
  <svg width="0" height="0" style="position:absolute" aria-hidden="true"><defs>
    <clipPath id="fz-front" clipPathUnits="objectBoundingBox"><path transform={`scale(${1 / 139} ${1 / 105})`} d={FRONT} /></clipPath>
    <clipPath id="fz-front-u"><path d={FRONT} /></clipPath>
  </defs></svg>
);
