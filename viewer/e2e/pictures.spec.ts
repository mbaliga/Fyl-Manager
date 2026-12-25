// Prints small screenshots into the CI log, so the design can be looked at without downloading artifacts.
// Off by default: runs only with PICTURES=1 (the workflow sets it when another test has failed).
import { expect, test, type Page } from "@playwright/test";
import { readFileSync } from "node:fs";
import { PDFDocument, StandardFonts, rgb } from "pdf-lib";
import { fx } from "./helpers";
import { item, menu, start } from "./manager-helpers";

test.skip(!process.env.PICTURES, "set PICTURES=1");
const ONLY = process.env.PICTURES && process.env.PICTURES !== "1" ? new RegExp(process.env.PICTURES) : null;

async function shot(page: Page, name: string) {
  if (ONLY && !ONLY.test(name)) return;
  await page.waitForTimeout(450);
  for (let quality = 72; quality > 10; quality -= 12) {
    const b = await page.screenshot({ type: "jpeg", quality, scale: "css" });
    if (b.length < 60_000 || quality < 24) { console.log(`\nPICTURE ${name}\n${b.toString("base64")}`); return; }
  }
}

async function report(): Promise<string> {
  const d = await PDFDocument.create(), bold = await d.embedFont(StandardFonts.HelveticaBold), f = await d.embedFont(StandardFonts.Helvetica);
  for (let n = 0; n < 3; n++) {
    const p = d.addPage([595, 842]);
    p.drawRectangle({ x: 0, y: 560, width: 595, height: 282, color: rgb(0.16, 0.2, 0.42) });
    p.drawText("Coastal survey", { x: 56, y: 690, size: 44, font: bold, color: rgb(1, 1, 1) }); p.drawText("Monsoon 2026", { x: 58, y: 650, size: 20, font: f, color: rgb(0.8, 0.85, 1) });
    for (let i = 0; i < 22; i++) p.drawText("The tide gauge at the old jetty recorded a steady rise through the week.".slice(0, 40 + ((i * 17) % 32)), { x: 56, y: 510 - i * 20, size: 12, font: f });
  }
  return Buffer.from(await d.save()).toString("base64");
}

/** A folder that looks like somebody's: painted photographs, notes, tables, a report, music, a model. */
async function fill(page: Page) {
  const b64 = (n: string) => readFileSync(fx(n)).toString("base64");
  await page.evaluate(async ({ pdf, files }) => {
    const m = (window as never as { __fv: { manager: { vol(i: string): { mkdir(p: string): Promise<void>; write(p: string, b: Blob, o?: object): Promise<number> }; refresh(): Promise<void>; store: { set(x: object): void } } } }).__fv.manager, v = m.vol("shelf");
    const day = (n: number) => ({ mtime: Date.now() - n * 864e5 });
    let seed = 7; const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
    const photo = (w: number, h: number, sky: string[], hills: string[], sun?: string) => new Promise<Blob>((ok) => {
      const c = document.createElement("canvas"); c.width = w; c.height = h; const g = c.getContext("2d")!, s = g.createLinearGradient(0, 0, 0, h * 0.75);
      sky.forEach((x, i) => s.addColorStop(i / (sky.length - 1), x)); g.fillStyle = s; g.fillRect(0, 0, w, h);
      if (sun) { const x = w * (0.25 + rnd() * 0.5), y = h * 0.4, r = g.createRadialGradient(x, y, 0, x, y, w * 0.4); r.addColorStop(0, sun); r.addColorStop(0.09, sun); r.addColorStop(0.12, sun + "66"); r.addColorStop(1, sun + "00"); g.fillStyle = r; g.fillRect(0, 0, w, h); }
      hills.forEach((x, i) => { const y = h * (0.52 + (i / hills.length) * 0.36), a = rnd() * 6; g.fillStyle = x; g.beginPath(); g.moveTo(0, h); for (let k = 0; k <= w; k += 6) g.lineTo(k, y + Math.sin(k / (w * 0.13) + a) * h * 0.045 + Math.sin(k / (w * 0.041) + a * 2) * h * 0.014); g.lineTo(w, h); g.fill(); });
      const d = g.getImageData(0, 0, w, h); for (let i = 0; i < d.data.length; i += 4) { const n = (rnd() - 0.5) * 16; d.data[i]! += n; d.data[i + 1]! += n; d.data[i + 2]! += n; } g.putImageData(d, 0, 0);
      c.toBlob((b) => ok(b!), "image/jpeg", 0.88);
    });
    const un = (s: string) => new Blob([Uint8Array.from(atob(s), (c) => c.charCodeAt(0))]);
    for (const d of ["Goa", "Goa/Drone", "Invoices", "Models"]) await v.mkdir(d);
    const P = [["Palolem at six.jpg", 900, 640, ["#2b2a5c", "#c65a6e", "#f7b267"], ["#5a3d63", "#33264a", "#171529"], "#fff1c9"], ["Ferry.jpg", 640, 880, ["#9fd3ee", "#e8f5f8"], ["#4d8fa8", "#2f6f8c", "#174a66"]], ["Fort wall.jpg", 960, 600, ["#f4d9b0", "#e9a46a"], ["#a85c3c", "#7a3c2b", "#46221c"], "#ffffff"], ["Rain coming.jpg", 800, 800, ["#39434f", "#7d8b95", "#b9c3c7"], ["#3d5548", "#27392f", "#15211b"]], ["Mangroves.jpg", 1000, 660, ["#cfe8d5", "#f4f6e2"], ["#6fa56c", "#3f7a4d", "#1d4a31"], "#ffffff"], ["Night market.jpg", 700, 900, ["#0c0b22", "#33235e", "#90437a"], ["#241844", "#150f2c", "#0a0818"], "#ffcf7a"]] as const;
    let k = 0;
    for (const [n, w, h, s, hl, sun] of P) { const b = await photo(w, h, [...s], [...hl], sun); await v.write(k < 3 ? n : `Goa/${n}`, b, day(k)); await v.write(`Goa/${k < 3 ? n : `Drone/${n}`}`, b, day(k)); k++; }
    await v.write("Coastal survey.pdf", un(pdf), day(1));
    await v.write("Packing list.md", new Blob(["# Packing\n\n- [x] Passport\n- [x] Rain jacket\n- [ ] Charger, the long one\n- [ ] Notebook\n\nLeave the big lens at home.\n"]), day(2));
    await v.write("Tide readings.csv", new Blob(["time,station,metres\n" + Array.from({ length: 60 }, (_, i) => `${String(i % 24).padStart(2, "0")}:00,Jetty,${(1.2 + Math.sin(i / 4)).toFixed(2)}`).join("\n")]), day(4));
    for (const [n, f, d] of [["Field recording.mp3", "tone.mp3", 6], ["Budget.xlsx", "book.xlsx", 8], ["Letter to the port office.docx", "doc.docx", 9], ["Old photos.zip", "sample.zip", 40], ["Models/Buoy.stl", "pyramid.stl", 12], ["Models/Mount.step", "assembly.step", 13], ["Invoices/March.pdf", "sample.pdf", 20], ["Invoices/April.pdf", "sample.pdf", 21], ["survey-config.yaml", "config.yaml", 30], ["Clip.webm", "clip.webm", 3]] as const) await v.write(n, un(files[f]!), day(d));
    m.store.set({ recents: ["Palolem at six.jpg", "Coastal survey.pdf", "Packing list.md", "Goa/Night market.jpg", "Tide readings.csv", "Budget.xlsx", "Goa/Mangroves.jpg", "Letter to the port office.docx"].map((path) => ({ vol: "shelf", path, at: Date.now() })) });
    await m.refresh();
  }, { pdf: await report(), files: Object.fromEntries(["tone.mp3", "book.xlsx", "doc.docx", "sample.zip", "pyramid.stl", "assembly.step", "sample.pdf", "config.yaml", "clip.webm"].map((n) => [n, b64(n)])) });
}

for (const [size, width, height] of [["390", 390, 844], ["820", 820, 1180], ["1440", 1440, 900]] as const) for (const theme of ["light", "dark"] as const) {
  test(`pictures ${size} ${theme}`, async ({ browser }) => {
    test.setTimeout(240_000);
    const ctx = await browser.newContext({ viewport: { width, height }, colorScheme: theme, hasTouch: width < 900, isMobile: width < 700 });
    const page = await ctx.newPage(), t = `${size}-${theme}`, more = theme === "light" ? size !== "820" : size === "390";
    await start(page);
    await shot(page, `${t}-0first`);
    await fill(page);
    await page.waitForTimeout(2500);
    await shot(page, `${t}-1home`);
    await page.locator('[data-place="Shelf"]').click();
    await expect(item(page, "Coastal survey.pdf").locator("img")).toBeVisible({ timeout: 20_000 });
    await shot(page, `${t}-2grid`);
    await menu(page, "Palolem at six.jpg", "Select");
    if (more) {
      await item(page, "Coastal survey.pdf").click(); await item(page, "Budget.xlsx").click();
      await item(page, "Goa").click(); await expect(item(page, "Mangroves.jpg")).toBeVisible();
      await shot(page, `${t}-3tray`);
      await page.getByTestId("tray-more").click(); await shot(page, `${t}-4menu`); await page.keyboard.press("Escape");
      await page.getByTestId("tray").getByRole("button", { name: "Convert" }).click();
      await page.getByRole("radio", { name: "WebP" }).click(); await shot(page, `${t}-5convert`); await page.keyboard.press("Escape");
      await page.goBack();
      await page.getByTestId("tray").getByRole("button", { name: "Unselect all" }).click();
      await item(page, "Packing list.md").click({ button: "right" }); await shot(page, `${t}-6item`);
      await page.getByRole("button", { name: "Lock with a password" }).click(); await page.getByTestId("password").fill("tide pool 9"); await shot(page, `${t}-7lock`); await page.keyboard.press("Escape");
      await menu(page, "Tide readings.csv", "Delete");
      await shot(page, `${t}-8toast`);
    } else await page.getByTestId("tray").getByRole("button", { name: "Unselect all" }).click();
    await page.evaluate(() => (window as never as { __fv: { manager: { setView(v: object): void } } }).__fv.manager.setView({ stop: 1 }));
    await shot(page, `${t}-9list`);
    if (more) {
      await page.evaluate(() => { const m = (window as never as { __fv: { manager: { s: { entries: { path: string; dir: boolean }[] }; vol(i: string): unknown; open(x: object): void } } }).__fv.manager; m.open({ t: "bulk", refs: m.s.entries.filter((e) => /jpg$/.test(e.path)).map((e) => ({ vol: m.vol("shelf"), path: e.path, dir: false })) }); });
      await page.getByTestId("pattern").fill("Goa 2026 {n}"); await shot(page, `${t}-a-bulk`); await page.keyboard.press("Escape");
      await page.evaluate(() => (window as never as { __fv: { manager: { setView(v: object): void } } }).__fv.manager.setView({ stop: 5 })); await shot(page, `${t}-b-huge`);
      if (size === "390") { await page.getByTestId("dock-search").click(); await page.getByTestId("search").last().fill("ma"); await shot(page, `${t}-c-search`); await page.keyboard.press("Escape"); }
      await page.evaluate(() => (window as never as { __fv: { manager: { setView(v: object): void } } }).__fv.manager.setView({ stop: 3 }));
      await item(page, "Coastal survey.pdf").click(); await page.waitForTimeout(2500); await shot(page, `${t}-d-viewer`); await page.goBack();
      await page.evaluate(() => (window as never as { __fv: { manager: { go(l: object): void } } }).__fv.manager.go({ vol: "bin", path: "" })); await shot(page, `${t}-e-bin`);
    }
    await ctx.close();
  });
}
