import { test, expect, type Page } from "@playwright/test";
import { PNG } from "pngjs";
import { expectPlugin, fx, openFile, watchErrors } from "./helpers";

test.beforeEach(async ({ page }) => { await page.goto("/"); });

const shot = async (page: Page) => PNG.sync.read(await page.getByTestId("gl-canvas").screenshot());
const distinct = (png: PNG) => {
  const c = new Set<number>();
  for (let i = 0; i < png.data.length; i += 4) c.add((png.data[i]! << 16) | (png.data[i + 1]! << 8) | png.data[i + 2]!);
  return c.size;
};

test("step: opens with the step plugin at L3, renders colours, lists both products", async ({ page }) => {
  const errs = watchErrors(page);
  await openFile(page, fx("assembly.step"));
  await expectPlugin(page, "step", 3);
  await expect(page.getByTestId("notice")).toHaveCount(0);
  const stats = page.getByTestId("model-stats");
  await expect(stats).toContainText("60.00 × 40.00 × 40.00 mm");
  await expect(stats).toContainText("triangles");
  await expect(stats).toContainText("2 parts");
  const list = page.getByTestId("parts-list");
  for (const n of ["Fylz Assembly", "Base plate", "Pin"]) await expect(list.locator(`li[data-name="${n}"]`)).toHaveCount(1);
  await page.waitForTimeout(400);
  expect(distinct(await shot(page))).toBeGreaterThan(3);
  expect(errs).toEqual([]);
});

test("step: toggling a part changes the rendered pixels; isolate and show-all work", async ({ page }) => {
  await openFile(page, fx("assembly.step"));
  await page.waitForTimeout(400);
  const before = (await shot(page)).data;
  const pin = page.getByTestId("parts-list").locator('li[data-name="Pin"]');
  await pin.locator('[data-act="toggle"]').uncheck();
  await page.waitForTimeout(300);
  const after = (await shot(page)).data;
  expect(Buffer.compare(Buffer.from(before), Buffer.from(after))).not.toBe(0);
  await expect(page.getByTestId("parts-panel")).toContainText("1 of 2 visible");
  await page.locator('[data-act="show-all"]').click();
  await expect(page.getByTestId("parts-panel")).toContainText("2 of 2 visible");
  await page.waitForTimeout(300);
  expect(Buffer.compare(Buffer.from(before), Buffer.from((await shot(page)).data))).toBe(0);
  await page.getByTestId("parts-list").locator('li[data-name="Base plate"] [data-act="isolate"]').click();
  await expect(page.getByTestId("parts-panel")).toContainText("1 of 2 visible");
  await expect(page.getByTestId("parts-list").locator('li[data-name="Base plate"]')).toHaveClass(/fv-selected/);
});

test("step: reset view and wireframe commands, Open as offers Step + Text + Hex", async ({ page }) => {
  await openFile(page, fx("assembly.step"));
  await page.waitForTimeout(300);
  const solid = (await shot(page)).data;
  await page.getByTestId("more").click();
  await page.locator('[data-cmd="wire"]').click();
  await page.waitForTimeout(300);
  expect(Buffer.compare(Buffer.from(solid), Buffer.from((await shot(page)).data))).not.toBe(0);
  const sel = page.getByTestId("open-as");
  await expect(sel.locator("option")).toContainText(["STEP CAD model", "Text", "Hex"]);
  await sel.selectOption("text");
  await expectPlugin(page, "text");
  await expect(page.locator(".cm-content")).toContainText("ISO-10303-21;");
  await sel.selectOption("hex");
  await expectPlugin(page, "hex", 1);
  await sel.selectOption("step");
  await expectPlugin(page, "step", 3);
});

test("step: progress is shown and Cancel terminates the worker (falls back to Hex with a notice)", async ({ page }) => {
  await page.route("**/occt-import-js.wasm", async (route) => { await new Promise((r) => setTimeout(r, 4000)); await route.continue(); });
  await openFile(page, fx("assembly.step"), { waitReady: false });
  await expect(page.getByTestId("step-progress")).toBeVisible();
  await expect(page.getByTestId("step-progress-text")).toContainText(/Loading CAD engine|Tessellating/);
  await page.locator('[data-testid="step-progress"] [data-act="cancel"]').click();
  await expect(page.getByTestId("stage")).toHaveAttribute("data-status", "ready", { timeout: 10_000 });
  await expectPlugin(page, "hex", 1);
  await expect(page.getByTestId("notice")).toContainText("Cancelled");
});

test("step: an invalid STEP file fails with a clear message and falls back to Hex", async ({ page }) => {
  await page.getByTestId("file-input").setInputFiles({ name: "broken.step", mimeType: "application/octet-stream", buffer: Buffer.from("ISO-10303-21;\nHEADER;\nENDSEC;\nDATA;\n#1=NONSENSE(;\nENDSEC;\nEND-ISO-10303-21;\n") });
  await expect(page.getByTestId("stage")).toHaveAttribute("data-status", "ready", { timeout: 20_000 });
  await expectPlugin(page, "hex", 1);
  await expect(page.getByTestId("notice")).toContainText(/STEP|geometry/);
});

test("step: on a phone-sized screen the parts list is a collapsible bottom sheet", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 800 });
  await openFile(page, fx("assembly.step"));
  const panel = page.getByTestId("parts-panel");
  await expect(panel).toBeVisible();
  const [pb, cb] = [await panel.boundingBox(), await page.getByTestId("viewport").boundingBox()];
  expect(pb!.y).toBeGreaterThanOrEqual(cb!.y + cb!.height - 2); // below the canvas
  await panel.locator('[data-act="collapse"]').click();
  await expect(page.getByTestId("parts-list")).toBeHidden();
  await panel.locator('[data-act="collapse"]').click();
  await expect(page.getByTestId("parts-list")).toBeVisible();
});
