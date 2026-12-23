# Decisions

Judgement calls made while building, newest last. The owner reviews these at the end.

1. **Location.** Only `mbaliga/Fyl-Manager` was available in the session, so the viewer lives in `viewer/` inside it
   as a self-contained npm project (own `package.json`, no Gradle coupling). It can be split into its own repo with
   `git subtree split`. Per the brief, the only changes outside `viewer/` are `docs/FYLZ_INTEGRATION.md` pointers and a stub Kotlin class.
2. **Capability ladder.** The Fyl-Manager repo has no existing "capability ladder 0–5" definition (searched), so the
   level names from the brief are used verbatim (`LEVEL_NAMES` in `src/core/types.ts`).
3. **"Initial bundle".** The brief says the initial bundle holds core + shell + Hex/Text/Info *plugins* but also that every
   plugin is loaded via `import()`. Resolution: the initial bundle holds core, shell and all plugin *descriptors*; the Hex/Text/Info
   *views* are separate lazy chunks (precached by the service worker). `scripts/size-check.ts` enforces < 150 KB gz on what `index.html` loads.
4. **Interface extensions** (all optional, backwards compatible):
   - `FileInfo.detectedExt`, `FileInfo.lastModified`.
   - `FormatPlugin.formats` / `flagged` (feed the README table and licence flags).
   - `ViewHandle.markSaved()`, `onCommandsChange()`, `setTheme()` — the session needs to reset the dirty baseline after save.
   - `ViewContext.openNested()` / `openAs()` — archives and email attachments open entries recursively.
5. **Edit mode.** Plugins whose effective level ≥ 4 start in *view* mode; the toolbar "Edit" toggle remounts the plugin in `edit`
   mode. Rationale: nothing is writable by accident; "Save" only exists in edit mode.
6. **Save sanity check.** After `serialize()`, the blob is re-detected. Allowed: text→text, or identical detected MIME. Anything else is refused.
7. **"Open as Text" on binary files** is view-only (level 3) so a lossy decode can never be saved over a binary file.
8. **Text encodings.** UTF-8, UTF-8 BOM, UTF-16 LE/BE (BOM required), windows-1252 fallback for non-UTF-8 text. Files > 20 MB use the
   read-only chunked viewer, which decodes as UTF-8 only (UTF-16 > 20 MB is shown lossy).
9. **Strings extraction** runs on the main thread in 1 MB slices (yielding between slices, cancellable) rather than a worker, because
   host-backed sources can only be read from the main thread. UTF-16 strings straddling a 1 MB boundary may be split.
   SHA-256 *does* run in a worker with backpressure (own streaming implementation; WebCrypto has no incremental API).
10. **Virtual scrolling** remaps scroll position when the spacer would exceed 8,000,000 px, so 4 GB files work; wheel/keyboard move by rows, the scrollbar is proportional.
11. **Host bridge extras.** Added `saved {saveId, ok, error?}` (host → viewer, completes a save) and `closed {fileId, ok}` (viewer → host,
    answer to `close`), plus `protocol` version in `ready`. Binary payloads on Android are a JSON header with `binary:true` followed by an `ArrayBuffer` message.
    See `docs/HOST_BRIDGE.md`.
12. **CSP** is injected only into production builds (the dev server needs inline HMR). `font-src` allows `blob:`/`data:` (needed for the font plugin) in addition to the brief's list.
13. **Chromium for e2e** is the preinstalled `/opt/pw-browsers/chromium` (Playwright 1.63 pinned to match). H.264/AAC are not available there, so media e2e uses webm/opus/mp3 fixtures.
14. **Phase order.** Phase 4 (PWA + host bridge + Android integration doc) is built before Phase 3 because it contains required deliverables; Phase 3 plugins are "as time allows".
15. **Grid selection** toggles CSS classes in place instead of re-rendering rows: replacing the cell under the pointer swallowed `dblclick`.
16. **Inputs for in-canvas text** (image/PDF annotations) open on `click`, not `pointerdown`, because the pointer's default focus change blurs a just-created input.
17. **`showSaveFilePicker` / `showOpenFilePicker`** are skipped when `navigator.webdriver` is set so e2e runs fall back to download / file input.
18. **Phase 3 delivered in full** (heic, sqlite, epub, 3D, RAW, geo, ics/vcf, ipynb, eml/mbox, apk/jar), each with a generated fixture (HEIC and 7z are the two committed hand-made ones) and an e2e test.
19. **RAW** support extracts the largest embedded JPEG by scanning the file (works for TIFF-based and RAF/CR3-style containers alike) rather than walking each vendor's IFD layout; EXIF via exifr. The sensor data is never developed.
20. **APK manifests** are decoded with a small AXML reader (`plugins/package/axml.ts`), validated against a generated AXML fixture. Real-world APKs with unusual string-pool encodings are untested.
21. **SQLite** opens read-only in practice: `PRAGMA query_only=ON` plus a single-statement SELECT/WITH/PRAGMA/EXPLAIN filter for the console. Tables show the first 100,000 rows in the virtualized grid.
22. **HTML files** open in the text editor (source). A rendered preview would need the sandbox pipeline; "Open as…" does not offer it yet.
23. **WebGL** is required for 3D; without it the session falls back to Hex with a notice.
24. **STEP (ISO 10303-21) viewing** uses `occt-import-js` (Open CASCADE → WASM, **LGPL-2.1**; flagged in `LICENSES.md` and on the plugin descriptor like heic). It lives only in
    `src/workers/step.worker.ts` (lazy worker chunk, ~21 KB gz) plus `public/occt/occt-import-js.wasm` (7.6 MB, copied by `scripts/copy-assets.ts`, precached by the service worker,
    loaded via `locateFile`, CSP unchanged because `'wasm-unsafe-eval'` was already present). The initial bundle is unaffected (24.9 KB gz).
    Cost of precaching: first install of the PWA downloads +7.6 MB (≈2 MB compressed); accepted so STEP works offline like the other WASM plugins.
25. **STEP detection:** `.step`/`.stp` map to `model/step`, and any text file (any/no extension) whose first bytes are `ISO-10303-21;` is sniffed to `model/step`. Plugin `step`: confidence 0.93, level 3,
    view limit 128 MB; Text and Hex remain in "Open as…". Not editable (L3).
26. **Tessellation parameters:** `linearUnit: millimeter`, `linearDeflectionType: bounding_box_ratio`, `linearDeflection: 0.001`, `angularDeflection: 0.5` (`STEP_PARAMS` in `src/plugins/step/helpers.ts`).
    0.001 of the bbox gives visibly smooth cylinders while a 2 MB / 400-part assembly still tessellates in ~5 s; 0.002 is ~2× fewer triangles if a device is slow. A ratio (not absolute mm) keeps
    tiny and huge models equally interactive.
27. **STEP progress/cancel:** `ReadStepFile` is synchronous inside the worker and reports no percentage, so the UI shows phase text ("Loading CAD engine…", "Tessellating…") and an elapsed timer; Cancel (or closing the file)
    terminates the worker. A 5-minute watchdog and worker crashes (OOM) end in a `ViewerError`, so the session falls back to Hex with a notice instead of hanging. Cancel also falls back to Hex ("Cancelled").
28. **STEP colours:** occt-import-js returns linear-sRGB values, so they are applied with `Color.setRGB` (no gamma conversion). Per-face colours (`brep_faces`) are ignored; the mesh colour is used. Units are always converted to mm by occt.
29. **Parts list** = node hierarchy of the STEP product structure, flattened with indentation: checkbox toggles visibility (groups toggle all descendants, tri-state), click highlights (emissive tint), double-click / "Isolate" hides everything else, "Show all" resets.
    On ≤ 640 px screens the panel is a bottom sheet that can be collapsed.
30. **The file manager** (`src/manager/`) is a separate chunk that the shell imports only when it is standalone and idle. The embedded viewer gains about 0.5 KB (gz) of shell code
    and never requests the chunk; `scripts/size-check.ts` fails if it ever becomes part of the first bundle.
31. **One file layer.** Everything goes through `Volume` over the File System API's directory handles. The shelf (private storage), a real folder and an in-memory stand-in for
    private windows all look the same to it. The in-memory one is also what the unit tests use, with injected failures.
32. **Nothing is overwritten.** `Volume.write` refuses an existing name. "Replace" moves the old file to the bin first. Every operation keeps a journal, so cancel, failure and undo run it backwards.
    Between two places, originals are removed only after all copies have been read back and compared byte by byte.
33. **Recycle bin** is a hidden `.fylz-bin/` at the top of each place, so deleting never copies between disks and survives closing the browser.
34. **Zip crypto is written here** (`zip/crypto.ts`), because WebCrypto can't do it: zip's AES counter runs little-endian and SubtleCrypto has no incremental HMAC. It is tested against
    published vectors and against 7-Zip in both directions. ZipCrypto is read, never written.
35. **Safari before 26** can write private storage only from a worker (`vfs/opfs-write.worker.ts`). Overwriting there keeps a full copy beside the file until the write is done.
36. **Browser storage gets time limits** (`within`): Safari's engine sometimes never answers. The app then starts with an empty shelf and says so, instead of showing nothing.
37. **csv → xlsx** turns text into numbers only if the number prints back as the same text, so `007` and 20-digit IDs stay text.
38. **Notes and tags** are one `.fylz-notes.json` per folder, so they travel with it and stay readable without Fylz.
39. **PDF passwords** are left out: pdf-lib can't encrypt and pdf.js only reads.
40. **Colours**: the web app uses Hyle's violet, radium and near-black ground, written as `--fz-*` in `manager.css` and mapped onto the viewer's `--fv-*` tokens there. The design system's own files were not reachable when this was built.
