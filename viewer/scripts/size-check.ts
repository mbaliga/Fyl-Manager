/** Reports gzipped size of the initial bundle (everything index.html loads eagerly). Fails above 150 KB. */
import { readFileSync, existsSync, readdirSync } from "node:fs";
import { gzipSync } from "node:zlib";
import { join } from "node:path";

const dist = join(import.meta.dirname, "..", "dist");
const html = readFileSync(join(dist, "index.html"), "utf8");
const refs = [...html.matchAll(/(?:src|href)="\.\/(assets\/[^"]+\.(?:js|css))"/g)].map((m) => m[1]!);
let total = 0;
for (const r of refs) {
  const f = join(dist, r);
  if (!existsSync(f)) continue;
  const gz = gzipSync(readFileSync(f)).length;
  total += gz;
  console.log(`${(gz / 1024).toFixed(1).padStart(7)} KB gz  ${r}`);
}
console.log(`initial bundle: ${(total / 1024).toFixed(1)} KB gzipped (limit 150)`);
if (total > 150 * 1024) { console.error("initial bundle too large"); process.exit(1); }

// The file manager loads right after, and only in the standalone web app. It must stay out of the bundle the Android app embeds.
const own = readdirSync(join(dist, "assets")).filter((f) => /^manager-.*\.(js|css)$/.test(f));
const extra = own.reduce((a, f) => a + gzipSync(readFileSync(join(dist, "assets", f))).length, 0);
console.log(`file manager, on demand: ${(extra / 1024).toFixed(1)} KB gzipped (limit 80); first load of Fylz online: ${((total + extra) / 1024).toFixed(1)} KB`);
if (!own.length || refs.some((r) => /manager/.test(r))) { console.error("the file manager must be a chunk of its own"); process.exit(1); }
if (extra > 80 * 1024) { console.error("the file manager's first load is too large"); process.exit(1); }
