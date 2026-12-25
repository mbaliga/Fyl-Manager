import { extOf } from "../core/detect";

export type Kind = "image" | "video" | "audio" | "doc" | "sheet" | "archive" | "code" | "model" | "font" | "other";
export const KIND_LABEL: Record<Kind, string> = { image: "Images", video: "Videos", audio: "Audio", doc: "Documents", sheet: "Tables", archive: "Archives", code: "Code", model: "3D", font: "Fonts", other: "Other" };

const L: Record<Exclude<Kind, "other">, string> = {
  image: "png jpg jpeg gif webp avif bmp ico svg tif tiff heic heif psd cr2 cr3 nef arw dng orf rw2 raf jp2 exr hdr xcf",
  video: "mp4 m4v mov webm mkv avi 3gp mpg mpeg flv wmv",
  audio: "mp3 m4a ogg oga opus flac wav aac aiff wma mid",
  doc: "pdf doc docx odt rtf txt md markdown mdx epub ppt pptx odp ps pages key eml mbox msg ics vcf ipynb log",
  sheet: "csv tsv xls xlsx ods numbers sqlite sqlite3 db parquet",
  archive: "zip 7z rar tar gz tgz bz2 tbz2 xz txz zst jar apk iso cab deb rpm dmg",
  code: "json jsonc ndjson jsonl yaml yml toml xml html htm xhtml css js mjs ts tsx jsx py rb java kt kts c h cpp go rs sql sh ini env conf cfg swift php geojson gpx kml",
  model: "glb gltf obj stl ply step stp 3mf fbx",
  font: "ttf otf woff woff2 ttc",
};
const MAP = new Map<string, Kind>(Object.entries(L).flatMap(([k, v]) => v.split(" ").map((e) => [e, k as Kind] as const)));
export const kindOfName = (name: string): Kind => MAP.get(extOf(name)) ?? "other";
export { extOf };
