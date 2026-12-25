import { expect, type Page } from "@playwright/test";
import { readFileSync } from "node:fs";
import { basename } from "node:path";
import { fx } from "./helpers";

export const item = (page: Page, name: string) => page.locator(`.fz-item[aria-label="${name}"]`);
export const toast = (page: Page) => page.getByTestId("toast").last();
export const names = (page: Page) => page.locator(".fz-item").evaluateAll((l) => l.map((e) => e.getAttribute("aria-label")));

/** Starts Fylz and waits for the file manager. */
export async function start(page: Page) {
  page.on("console", (m) => { if (m.type() === "warning" && m.text().includes("[fylz]")) console.log(m.text()); });
  await page.goto("/");
  await expect(page.locator(".fz[data-ready=\"true\"]")).toBeVisible({ timeout: 30_000 }).catch(async (e) => {
    console.log("START", await page.evaluate(() => JSON.stringify({ html: document.querySelector("#app")?.innerHTML.slice(0, 600), state: document.readyState, sw: !!navigator.serviceWorker?.controller, res: performance.getEntriesByType("resource").map((r) => `${r.name.split("/").pop()} ${Math.round((r as PerformanceResourceTiming).responseEnd)}`).slice(0, 12) })));
    throw e;
  });
}
export async function openShelf(page: Page) {
  const home = page.getByTestId("home");
  if (await home.isVisible()) { const p = page.locator('[data-place="Shelf"]'); if (await p.count()) await p.click(); else await page.evaluate(() => (window as never as { __fv: { manager: { go(l: object): void } } }).__fv.manager.go({ vol: "shelf", path: "" })); }
  await expect(page.getByTestId("browser")).toBeVisible();
}
/** Adds files through the real file input inside the Add sheet. */
export async function add(page: Page, files: (string | { name: string; text: string })[]) {
  if (await page.getByTestId("dock-add").isVisible()) await page.getByTestId("dock-add").click(); else await page.getByTestId("add").click();
  await page.getByTestId("sheet").getByTestId("add-files").setInputFiles(files.map((f) => typeof f === "string" ? { name: basename(f), mimeType: "", buffer: readFileSync(fx(f)) } : { name: f.name, mimeType: "", buffer: Buffer.from(f.text) }));
  await expect(toast(page)).toContainText("Added");
}
export async function menu(page: Page, name: string, action: string | RegExp) {
  await item(page, name).click({ button: "right" });
  await page.getByTestId("sheet").getByRole("button", { name: action, exact: typeof action === "string" }).click();
}
/** Reads a file of the shelf as Fylz itself does. */
export const read = (page: Page, path: string, vol = "shelf"): Promise<number[]> =>
  page.evaluate(async ([v, p]) => [...new Uint8Array(await (await (window as never as { __fv: { manager: { vol(id: string): { file(p: string): Promise<File> } } } }).__fv.manager.vol(v!).file(p!)).arrayBuffer())], [vol, path]);
export const text = async (page: Page, path: string, vol?: string) => Buffer.from(await read(page, path, vol)).toString("utf8");
