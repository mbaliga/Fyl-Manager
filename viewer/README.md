# Fylz online

**Every file is inspectable.** An offline-first web module in two parts:

- the **viewer** opens any file and lightly edits the common ones. It is embedded in Fylz for Android through a WebView;
- the **file manager** (`src/manager/`) is the home screen when the module runs on its own as a website or PWA. It is
  loaded on demand, so the embedded viewer never downloads it. Opening a file from outside still goes straight to the viewer.

- No network at runtime — every asset, worker and WASM file is bundled.
- Plugins are lazy-loaded; the initial bundle is core + shell + descriptors (see `npm run build` for the size report).
- Theming: CSS custom properties `--fv-*` only (light/dark), ready to be mapped from Hyle design tokens.

## File manager

| | |
|---|---|
| Places | A real folder on the device (Chromium browsers), and the *shelf*: copies kept in this browser, in any browser |
| Browse | List to very large icons (pinch, slider, Ctrl and wheel, + and −), thumbnails, folders with their newest files looking out, tabs, sort, type filters, search through all subfolders by name, `.ext`, `#tag`, note, date and size |
| Organise | New, rename, rename many by rules with a live preview, copy, move, duplicate, recycle bin, undo, drag and drop, selection that collects across folders, notes and tags |
| Compress | `.zip` and `.tar.gz`; unpacks zip, tar, gz, tgz, bz2, xz, 7z, rar |
| Lock | AES-256 zip (WinZip AE-2), which 7-Zip, WinZip, WinRAR and macOS tools such as Keka open. Opens AES and old ZipCrypto zips |

What converts into what:

| From | To |
|---|---|
| png, jpg, webp, gif (first frame), bmp, avif, ico, svg, heic, camera raw (its preview) | jpg, png, webp, one pdf; with size and quality |
| pdf | jpg or png pages, text |
| csv, tsv, xlsx, xls, ods | xlsx, ods, csv (one per sheet), json. Values only |
| json, jsonc, ndjson, yaml, toml | json, yaml, toml, csv, xlsx |
| md | html |
| docx | html, md, txt |
| mp3, m4a, aac, ogg, opus, flac | wav |
| stl, obj, ply, glb, gltf, step | stl, obj, ply, glb |
| zip, tar, gz, tgz, 7z, rar, bz2, xz | zip, tar.gz |

What it never does: overwrite (a taken name gets a counter, or the old file goes to the bin if you choose *Replace*), or
delete an original before its copy has been read back. Undo and a cancelled operation leave everything as it was.

Bookkeeping it writes into a folder you open: `.fylz-bin/` (the recycle bin) and `.fylz-notes.json` (notes and tags). Both
are hidden in Fylz and left out of archives and copies you save.

Left out: password-protecting a PDF itself (none of the PDF libraries here can encrypt; lock it in a zip instead), encrypted
7z and rar, and writing 7z or rar.

### Privacy

There is no server part. Files are read and changed inside the browser; nothing is uploaded, measured or logged. The
page's content security policy allows connections to its own address only.

### Hosting

`npm run build` writes `dist/`, a folder of static files with relative paths. Put it at any address, for example
`https://example.org/fylz/`. It needs:

- **HTTPS** (or localhost). Without it browsers switch off private storage, folder access and offline use;
- `.wasm` served as `application/wasm`, `.mjs` as `text/javascript`, `.webmanifest` as `application/manifest+json`;
- `sw.js` and `index.html` served without long caching, so that updates arrive. Files in `assets/` have hashed names and can be cached for ever.

After the first visit the service worker keeps the whole app (about 20 MB) for offline use.

### Browser differences

| | Chrome, Edge (computer) | Chrome (Android) | Safari (iPad, iPhone, Mac) | Firefox |
|---|---|---|---|---|
| Shelf | yes | yes | yes | yes |
| Open a real folder and change it in place | yes | depends on version | no | no |
| Add a folder as a copy | yes | yes | recent versions | yes |
| Write WebP | yes | yes | no, so it isn't offered | yes |
| Share sheet | depends on system | yes | yes | no |

- The shelf lives in the browser's storage. Clearing website data deletes it. **Safari deletes the storage of a site not
  visited for 7 days** unless it has been added to the Home Screen. The app says so under *About*.
- In a private window there may be no storage; the shelf then lasts until the tab closes, and the app says that too.
- File inputs carry no `accept` list on purpose: iPadOS greys out every file it can't match to one.

## Capability ladder

| Level | Name | Meaning |
|---|---|---|
| 0 | Identify | Type, size, dates, SHA-256, detected vs claimed type — any file |
| 1 | Raw | Hex view and extracted strings |
| 2 | Structure | Metadata / tree / listing, no faithful render |
| 3 | Render | Faithful read-only view |
| 4 | Light edit | Edit and save a valid file with limited operations |
| 5 | Full edit | Full-fidelity editor (text and code only) |

## Supported formats

<!-- formats:start -->
| Plugin | Formats | Max level | Size limits | Licence flag |
|---|---|---|---|---|
| Info | all files | L0 Identify | — | — |
| Text | txt, log, ini, env, 100+ code languages | L5 Full edit | edit ≤ 20 MB | — |
| Hex | all files (fallback) | L1 Raw | — | — |
| Markdown | md, markdown, mdx | L5 Full edit | edit ≤ 20 MB | — |
| Structured data | json, jsonc, ndjson, yaml, toml, xml | L5 Full edit | edit ≤ 20 MB | — |
| Table (CSV) | csv, tsv | L4 Light edit | view ≤ 64 MB, edit ≤ 16 MB | — |
| Image | png, jpg, gif, webp, avif, bmp, ico, svg (sandboxed) | L4 Light edit | view ≤ 256 MB, edit ≤ 40 MB | — |
| Media | mp3, m4a, ogg, opus, flac, wav, mp4, webm, mkv*, mov* | L3 Render | view ≤ 512 MB | — |
| PDF | pdf (page ops, annotate) | L4 Light edit | view ≤ 256 MB, edit ≤ 64 MB | — |
| Archive | zip (edit), tar, gz, tgz, bz2, xz, 7z, rar | L4 Light edit | edit ≤ 128 MB | — |
| Word document | docx | L3 Render | view ≤ 64 MB | — |
| Spreadsheet | xlsx (edit values), xls, ods (edit values) | L4 Light edit | view ≤ 64 MB, edit ≤ 16 MB | — |
| Presentation outline | pptx, odp | L2 Structure | view ≤ 256 MB | — |
| Font | ttf, otf, woff, woff2 | L3 Render | view ≤ 64 MB | — |
| HEIC / HEIF image | heic, heif | L3 Render | view ≤ 128 MB | LGPL-3.0 (libheif-js, lazy-loaded) |
| SQLite database | sqlite, sqlite3, db | L3 Render | view ≤ 128 MB | — |
| EPUB book | epub | L3 Render | view ≤ 256 MB | — |
| 3D model | glb, gltf, obj, stl, ply | L3 Render | view ≤ 256 MB | — |
| STEP CAD model | step, stp | L3 Render | view ≤ 128 MB | LGPL-2.1 (occt-import-js / Open CASCADE, lazy-loaded) |
| RAW photo | cr2, nef, arw, dng, orf, rw2, raf, … | L3 Render | view ≤ 512 MB | — |
| Geo plot | geojson, gpx, kml | L3 Render | view ≤ 64 MB | — |
| Calendar / contacts | ics, vcf | L2 Structure | — | — |
| Jupyter notebook | ipynb | L3 Render | view ≤ 64 MB | — |
| Email | eml, mbox | L2 Structure | view ≤ 64 MB | — |
| App package | apk, jar | L2 Structure | view ≤ 512 MB | — |
<!-- formats:end -->

(Generated by `npm run format-table`.)

## Commands

```bash
npm install
npm run dev          # Vite dev server
npm run build        # type-check, static output in dist/ (drop into Android assets), bundle size report
npm test             # Vitest unit tests
npm run test:e2e     # Playwright (needs a prior build; serves dist/ on :4173)
npm run fixtures     # regenerate test/fixtures
PW_WEBKIT=1 npm run test:e2e   # also run the shelf tests in Safari's engine
```

Before every commit: `npm run build && npm test && npm run test:e2e`.

## Docs

- [`PROGRESS.md`](PROGRESS.md) — status and how to resume
- [`DECISIONS.md`](DECISIONS.md) — judgement calls
- [`LICENSES.md`](LICENSES.md) — dependency licences
- [`docs/HOST_BRIDGE.md`](docs/HOST_BRIDGE.md) — message protocol with the Android host
- [`docs/FYLZ_INTEGRATION.md`](docs/FYLZ_INTEGRATION.md) — wiring it into Fylz
- [`docs/WRITING_A_PLUGIN.md`](docs/WRITING_A_PLUGIN.md)
