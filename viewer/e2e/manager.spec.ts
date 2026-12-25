import { expect, test, webkit } from "@playwright/test";
import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { expectPlugin, watchErrors } from "./helpers";
import { add, item, menu, names, openShelf, read, start, text, toast } from "./manager-helpers";

const has7z = (() => { try { execFileSync("7z", ["i"], { stdio: "ignore" }); return true; } catch { return false; } })();

test("@shelf first visit, adding files, opening one and coming back", async ({ page }) => {
  const errs = watchErrors(page), outside: string[] = [];
  page.on("request", (r) => { if (!/^(http:\/\/localhost:4173|blob:|data:)/.test(r.url())) outside.push(r.url()); });
  await start(page);
  await expect(page.getByRole("heading", { name: "Drop anything here" })).toBeVisible();
  // Real inputs under the finger, and no accept list that could grey files out on an iPad.
  const input = page.getByTestId("add-files");
  expect(await input.getAttribute("accept")).toBeNull();
  const box = (await input.boundingBox())!;
  expect(box.width).toBeGreaterThan(80); expect(box.height).toBeGreaterThanOrEqual(44);
  await openShelf(page);
  await add(page, ["image.png", "hello.txt", "sample.pdf", "table.csv"]);
  await expect(page.locator(".fz-item")).toHaveCount(4);
  await expect(item(page, "image.png").locator("img")).toBeVisible();
  await expect(item(page, "sample.pdf").locator("img")).toBeVisible({ timeout: 20_000 });
  await expect(item(page, "hello.txt")).toContainText("Hello, Fylz Viewer.");
  await item(page, "hello.txt").click();
  await expectPlugin(page, "text");
  await expect(page.getByTestId("browser")).toBeHidden();
  await page.goBack();
  await expect(item(page, "hello.txt")).toBeVisible();
  await item(page, "image.png").click();
  await expectPlugin(page, "image");
  await page.getByTestId("close").click();
  await expect(item(page, "image.png")).toBeVisible();
  expect(outside).toEqual([]);
  expect(errs).toEqual([]);
});

test("@shelf editing a file saves it in place", async ({ page }) => {
  await start(page); await openShelf(page);
  await add(page, [{ name: "note.txt", text: "one" }]);
  await item(page, "note.txt").click();
  await expectPlugin(page, "text");
  await page.getByTestId("edit-toggle").click();
  await page.locator(".cm-content").click();
  await page.keyboard.press("End");
  await page.keyboard.type(" two");
  await page.getByTestId("save").click();
  await expect(page.getByTestId("notice")).toContainText("Saved");
  expect(await text(page, "note.txt")).toBe("one two");
  await page.getByTestId("edit-toggle").click(); // the viewer reads the file again after saving
  await expect(page.locator(".cm-content")).toContainText("one two");
  await page.getByTestId("close").click();
  await expect(item(page, "note.txt")).toContainText("one two");
});

test("@shelf folders: create, collect across folders, move, copy with a taken name, undo", async ({ page }) => {
  await start(page); await openShelf(page);
  await add(page, [{ name: "a.txt", text: "A" }, { name: "b.txt", text: "B" }]);
  await page.getByTestId("add").click();
  await page.getByRole("button", { name: "New folder" }).click();
  await page.getByTestId("name").fill("Trips");
  await page.getByTestId("go").click();
  await expect(item(page, "Trips")).toBeVisible();
  await item(page, "a.txt").getByRole("button", { name: "Select a.txt" }).click({ force: true });
  await item(page, "b.txt").click(); // while something is selected, a tap selects
  await expect(page.getByTestId("tray")).toContainText("2");
  await item(page, "Trips").click();
  await expect(page.getByRole("heading", { name: "Trips" })).toBeVisible();
  await page.getByTestId("move-here").click();
  await expect(toast(page)).toContainText("Moved 2 items to Trips");
  expect(await names(page)).toEqual(["a.txt", "b.txt"]);
  await page.getByTestId("undo").click();
  await expect(page.locator(".fz-item")).toHaveCount(0);
  await page.getByRole("button", { name: "Shelf", exact: true }).click();
  await expect(page.locator(".fz-item")).toHaveCount(3);

  // Copy, then copy again: the second time the name is taken.
  for (const round of [1, 2]) {
    await menu(page, "a.txt", "Select");
    await item(page, "Trips").click();
    await page.getByTestId("copy-here").click();
    if (round === 2) { await expect(page.getByRole("dialog")).toContainText('"a.txt" is already there'); await page.getByRole("button", { name: "Keep both" }).click(); }
    await expect(page.locator(".fz-item")).toHaveCount(round);
    await page.getByRole("button", { name: "Shelf", exact: true }).click();
  }
  expect(await text(page, "Trips/a (2).txt")).toBe("A");
  expect(await text(page, "a.txt")).toBe("A");
});

test("@shelf lock with a password, check it with another program, unlock it again", async ({ page }) => {
  await start(page); await openShelf(page);
  const body = "a private line\n".repeat(400);
  await add(page, [{ name: "secret.txt", text: body }]);
  await menu(page, "secret.txt", "Lock with a password");
  await expect(page.getByTestId("sheet")).toContainText("can't be recovered");
  await page.getByTestId("password").fill("tide pool 9");
  await page.getByTestId("go").click();
  await expect(toast(page)).toContainText("Made secret.zip");
  const zip = Buffer.from(await read(page, "secret.zip"));
  expect(zip.includes("private line")).toBe(false);
  if (process.env.CI) expect(has7z).toBe(true);
  if (has7z) {
    const d = mkdtempSync(join(tmpdir(), "fz-")); writeFileSync(join(d, "s.zip"), zip);
    execFileSync("7z", ["x", "-ptide pool 9", `-o${d}`, join(d, "s.zip")], { stdio: "ignore" });
    expect(readFileSync(join(d, "secret.txt"), "utf8")).toBe(body);
  }
  await item(page, "secret.zip").click(); // a locked zip asks for its password at once
  await page.getByTestId("password").fill("wrong");
  await page.getByTestId("go").click();
  await expect(page.getByTestId("sheet")).toContainText("That wasn't it");
  await page.getByTestId("password").fill("tide pool 9");
  await page.getByTestId("go").click();
  await expect(toast(page)).toContainText("Unpacked to secret (2).txt");
  expect(await text(page, "secret (2).txt")).toBe(body);
});

test("@shelf compress several, unpack them, and unpack 7z and tar.bz2", async ({ page }) => {
  await start(page); await openShelf(page);
  await add(page, ["hello.txt", "data.json", "sample.7z", "sample.tar.bz2"]);
  await item(page, "hello.txt").click({ button: "right" }); await page.getByRole("button", { name: "Select", exact: true }).click();
  await item(page, "data.json").click();
  await page.getByTestId("tray").getByRole("button", { name: "Compress" }).click();
  await page.getByTestId("name").fill("both");
  await page.getByRole("radio", { name: "TAR.GZ" }).click();
  await page.getByTestId("go").click();
  await expect(toast(page)).toContainText("Made both.tar.gz");
  await menu(page, "both.tar.gz", "Unpack");
  await expect(toast(page)).toContainText("Unpacked to both");
  expect(await text(page, "both/hello.txt")).toBe(await text(page, "hello.txt"));
  await menu(page, "sample.7z", "Unpack");
  await expect(item(page, "sample")).toBeVisible();
  await menu(page, "sample.tar.bz2", "Unpack");
  await expect(item(page, "sample (2)")).toBeVisible();
});

test("@shelf convert pictures, one PDF, data and a document", async ({ page }) => {
  await start(page); await openShelf(page);
  await add(page, ["image.png", "vector.svg", "config.yaml", "doc.docx", "notes.md"]);
  await menu(page, "image.png", "Convert");
  await page.getByRole("radio", { name: "JPG" }).click();
  await page.getByTestId("go").click();
  await expect(item(page, "image.jpg")).toBeVisible();
  expect((await read(page, "image.jpg")).slice(0, 3)).toEqual([0xff, 0xd8, 0xff]);
  await menu(page, "image.png", "Select"); await item(page, "vector.svg").click();
  await page.getByTestId("tray").getByRole("button", { name: "Convert" }).click();
  await page.getByRole("radio", { name: "One PDF" }).click();
  await page.getByTestId("go").click();
  await expect(toast(page)).toContainText("Made Images.pdf");
  await toast(page).getByRole("button", { name: "Open" }).click();
  await expectPlugin(page, "pdf");
  await expect(page.locator('[data-k="pages"]')).toContainText("2");
  await page.getByTestId("close").click();
  await menu(page, "Images.pdf", "Convert");
  await page.getByRole("radio", { name: "PNG pages" }).click();
  await page.getByTestId("go").click();
  await expect(item(page, "Images pages")).toBeVisible({ timeout: 20_000 });
  expect((await read(page, "Images pages/Images 2.png")).slice(1, 4)).toEqual([0x50, 0x4e, 0x47]);
  for (const [f, to, out, want] of [["config.yaml", "JSON", "config.json", '"name": "fylz"'], ["doc.docx", "Markdown", "doc.md", "Fixture Heading"], ["notes.md", "HTML", "notes.html", "<em>emphasis</em>"]] as const) {
    await menu(page, f, "Convert");
    await page.getByRole("radio", { name: to }).click();
    await page.getByTestId("go").click();
    await expect(item(page, out)).toBeVisible();
    expect(await text(page, out)).toContain(want);
  }
});

test("convert tables, audio, 3D and STEP", async ({ page }) => {
  test.setTimeout(120_000);
  await start(page); await openShelf(page);
  await add(page, [{ name: "codes.csv", text: "id,code,when\n1,007,2026-01-02\n2,042,2026-03-04\n" }, "tone.mp3", "pyramid.stl", "assembly.step", "book.ods"]);
  const run = async (f: string, to: string, out: string) => { await menu(page, f, "Convert"); await page.getByRole("radio", { name: to, exact: true }).click(); await page.getByTestId("go").click(); await expect(item(page, out)).toBeVisible({ timeout: 40_000 }); };
  await run("codes.csv", "Excel", "codes.xlsx");
  await item(page, "codes.xlsx").click();
  await expectPlugin(page, "sheet");
  await expect(page.locator(".fv-gridlist")).toContainText("007");
  await page.getByTestId("close").click();
  await run("codes.xlsx", "JSON", "codes.json");
  expect(JSON.parse(await text(page, "codes.json"))).toEqual([{ id: 1, code: "007", when: "2026-01-02" }, { id: 2, code: "042", when: "2026-03-04" }]);
  await run("codes.csv", "ODS", "codes.ods");
  await run("codes.ods", "CSV", "codes (2).csv");
  expect(await text(page, "codes (2).csv")).toBe("id,code,when\r\n1,007,2026-01-02\r\n2,042,2026-03-04\r\n");
  await run("tone.mp3", "WAV", "tone.wav");
  expect(Buffer.from((await read(page, "tone.wav")).slice(0, 4)).toString()).toBe("RIFF");
  await run("pyramid.stl", "GLB", "pyramid.glb");
  await item(page, "pyramid.glb").click();
  await expectPlugin(page, "model3d");
  await expect(page.getByTestId("model-stats")).toContainText("triangles");
  await page.getByTestId("close").click();
  await run("assembly.step", "STL", "assembly.stl");
  expect((await read(page, "assembly.stl")).length).toBeGreaterThan(84);
});

test("@shelf delete, undo, recycle bin, put back, shred", async ({ page }) => {
  await start(page); await openShelf(page);
  await add(page, [{ name: "a.txt", text: "A" }, { name: "b.txt", text: "B" }]);
  await menu(page, "a.txt", "Delete");
  await expect(item(page, "a.txt")).toHaveCount(0);
  await page.getByTestId("undo").click();
  await expect(item(page, "a.txt")).toBeVisible();
  await menu(page, "a.txt", "Delete"); await expect(item(page, "a.txt")).toHaveCount(0);
  await menu(page, "b.txt", "Delete"); await expect(item(page, "b.txt")).toHaveCount(0);
  await page.getByTestId("home-btn").click();
  await page.getByRole("button", { name: /Recycle bin/ }).click();
  await page.getByRole("button", { name: "Put back a.txt" }).click();
  await expect(toast(page)).toContainText("Put back a.txt");
  await page.getByRole("button", { name: "Shred all" }).click();
  await expect(page.getByRole("dialog")).toContainText('Shred "b.txt"?');
  await page.getByTestId("go").click();
  await expect(page.getByTestId("bin")).toContainText("Empty");
  await page.getByTestId("home-btn").click();
  await openShelf(page);
  expect(await names(page)).toEqual(["a.txt"]);
});

test("@shelf search through folders, filter, sort, size and notes", async ({ page }) => {
  await start(page); await openShelf(page);
  await add(page, [{ name: "10 apples.txt", text: "x" }, { name: "9 pears.txt", text: "xx" }, "image.png"]);
  expect(await names(page)).toEqual(["9 pears.txt", "10 apples.txt", "image.png"]);
  await menu(page, "image.png", "Select");
  await page.getByTestId("add").click(); await page.getByRole("button", { name: "New folder" }).click(); await page.getByTestId("name").fill("In"); await page.getByTestId("go").click();
  await item(page, "In").click(); await page.getByTestId("move-here").click();
  await menu(page, "image.png", "Note and tags");
  await page.getByTestId("note").fill("sunset at the pier"); await page.getByTestId("tags").fill("goa, beach"); await page.getByTestId("go").click();
  await expect(item(page, "image.png")).toContainText("#goa #beach");
  await page.getByRole("button", { name: "Shelf", exact: true }).click();
  await page.getByTestId("search").first().fill("#goa");
  await expect(page.locator(".fz-item")).toHaveCount(1);
  await expect(item(page, "image.png")).toContainText("In");
  await page.getByTestId("search").first().fill("pears");
  await expect(item(page, "9 pears.txt")).toBeVisible();
  await expect(page.locator(".fz-item")).toHaveCount(1);
  await page.getByTestId("search").first().fill("zzz");
  await expect(page.getByTestId("browser")).toContainText("Nothing found");
  await page.getByTestId("search").first().press("Escape");
  await expect(page.locator(".fz-item")).toHaveCount(3);
  const w = async () => (await item(page, "9 pears.txt").boundingBox())!.width;
  const before = await w();
  await page.getByTestId("ladder").first().fill("5");
  expect(await w()).toBeGreaterThan(before);
  await page.getByTestId("ladder").first().fill("0");
  expect((await item(page, "9 pears.txt").boundingBox())!.height).toBe(40);
});

test("rename one and many, with a live preview", async ({ page }) => {
  await start(page); await openShelf(page);
  await add(page, [{ name: "IMG_1.txt", text: "1" }, { name: "IMG_2.txt", text: "2" }, { name: "other.txt", text: "o" }]);
  await menu(page, "other.txt", "Rename");
  await page.getByTestId("name").fill("IMG_1.txt"); await page.getByTestId("go").click();
  await expect(toast(page)).toContainText("already exists");
  await menu(page, "IMG_1.txt", "Select"); await item(page, "IMG_2.txt").click();
  await page.getByTestId("tray-more").click();
  await page.getByRole("button", { name: "Rename" }).click();
  await page.getByTestId("find").fill("IMG_"); await page.getByTestId("replace").fill("Goa ");
  await expect(page.getByTestId("plan")).toContainText("Goa 2.txt");
  await page.getByTestId("pattern").fill("same");
  await expect(page.getByRole("dialog")).toContainText("Two files would share this name");
  await expect(page.getByTestId("go")).toBeDisabled();
  await page.getByTestId("pattern").fill("{name} {n}");
  await page.getByTestId("go").click();
  await expect(item(page, "Goa 1 1.txt")).toBeVisible();
  await page.getByTestId("undo").click();
  await expect(item(page, "IMG_2.txt")).toBeVisible();
});

test("keyboard: move, open, select, copy, paste, delete, undo", async ({ page }) => {
  await start(page); await openShelf(page);
  await add(page, [{ name: "a.txt", text: "A" }, { name: "b.txt", text: "B" }, { name: "c.txt", text: "C" }]);
  await page.getByTestId("browser").focus();
  await page.keyboard.press("Home"); await page.keyboard.press("ArrowRight"); await page.keyboard.press("Enter");
  await expect(page.getByTestId("title")).toContainText("b.txt");
  await page.goBack();
  await page.getByTestId("browser").focus();
  await page.keyboard.press("Home"); await page.keyboard.press("Shift+ArrowRight");
  await expect(page.locator('.fz-item[aria-selected="true"]')).toHaveCount(2);
  await page.keyboard.press("Escape");
  await expect(page.getByTestId("tray")).toHaveCount(0);
  await page.keyboard.press("Control+a");
  await expect(page.locator('.fz-item[aria-selected="true"]')).toHaveCount(3);
  await page.keyboard.press("Delete");
  await expect(page.locator(".fz-item")).toHaveCount(0);
  await page.keyboard.press("Control+z");
  await expect(page.locator(".fz-item")).toHaveCount(3);
  await page.keyboard.press("/");
  await expect(page.getByTestId("search").first()).toBeFocused();
});

test("dropping files from outside, and dragging a file into a folder", async ({ page }) => {
  await start(page);
  await page.evaluate(() => { const d = new DataTransfer(); d.items.add(new File(["dropped"], "dropped.txt")); const t = document.querySelector(".fz-home")!; for (const n of ["dragover", "drop"]) t.dispatchEvent(new DragEvent(n, { bubbles: true, cancelable: true, dataTransfer: d })); });
  await expect(toast(page)).toContainText("Added dropped.txt");
  await openShelf(page);
  await page.getByTestId("add").click(); await page.getByRole("button", { name: "New folder" }).click(); await page.getByTestId("name").fill("Box"); await page.getByTestId("go").click();
  await expect(item(page, "Box")).toBeVisible();
  await item(page, "dropped.txt").dragTo(item(page, "Box"));
  await expect(toast(page)).toContainText("Moved 1 item to Box");
  expect(await text(page, "Box/dropped.txt")).toBe("dropped");
});

test("a real folder: open, change, remember, reconnect; tabs", async ({ page }) => {
  // The picker can't be driven by a test, so it hands back a folder of the browser's own storage: same interface.
  await page.addInitScript(() => { (window as never as { showDirectoryPicker: unknown }).showDirectoryPicker = async () => { const d = await (await navigator.storage.getDirectory()).getDirectoryHandle("Work", { create: true }); const f = await d.getFileHandle("plan.txt", { create: true }); if (!(await f.getFile()).size) { const w = await f.createWritable(); await w.write("the plan"); await w.close(); } return d; }; });
  await start(page);
  await page.getByRole("button", { name: "Open a folder" }).click();
  await expect(page.getByRole("heading", { name: "Work" })).toBeVisible();
  await menu(page, "plan.txt", "Rename"); await page.getByTestId("name").fill("plan b.txt"); await page.getByTestId("go").click();
  await expect(item(page, "plan b.txt")).toBeVisible();
  expect(await page.evaluate(async () => (await (await (await (await navigator.storage.getDirectory()).getDirectoryHandle("Work")).getFileHandle("plan b.txt")).getFile()).text())).toBe("the plan");
  await page.reload();
  await expect(item(page, "plan b.txt")).toBeVisible();
  // To the shelf in a second tab, by way of the tray.
  await menu(page, "plan b.txt", "Select");
  await page.getByRole("button", { name: "View and sort" }).first().click(); await page.getByRole("button", { name: "New tab" }).click();
  await page.locator('[data-place="Shelf"]').click();
  await page.getByTestId("move-here").click();
  await expect(toast(page)).toContainText("Moved 1 item to Shelf");
  await page.getByRole("tab", { name: "Work" }).click();
  await expect(page.locator(".fz-item")).toHaveCount(0);
  await page.getByTestId("home-btn").click();
  await page.locator('[data-place="Work"]').click({ button: "right" });
  await page.getByRole("button", { name: /Remove from this list/ }).click();
  await expect(page.locator('[data-place="Work"]')).toHaveCount(0);
});

test("the shelf survives a reload, and everything works offline", async ({ page, context }) => {
  test.setTimeout(120_000);
  await start(page); await openShelf(page);
  await add(page, ["table.csv", "image.png"]);
  await page.evaluate(async () => { await navigator.serviceWorker.ready; });
  await page.waitForFunction(() => !!navigator.serviceWorker.controller);
  await context.setOffline(true);
  await page.reload();
  await expect(item(page, "table.csv")).toBeVisible({ timeout: 20_000 });
  await menu(page, "table.csv", "Convert"); await page.getByRole("radio", { name: "Excel" }).click(); await page.getByTestId("go").click();
  await expect(item(page, "table.xlsx")).toBeVisible({ timeout: 20_000 });
  await menu(page, "table.xlsx", "Lock with a password"); await page.getByTestId("password").fill("x"); await page.getByTestId("go").click();
  await expect(item(page, "table.zip")).toBeVisible();
  await item(page, "image.png").click(); await expectPlugin(page, "image");
});

test("browsers without file streams write through the worker (Safari before 26)", async ({ page }) => {
  await page.addInitScript(() => { delete (FileSystemFileHandle.prototype as { createWritable?: unknown }).createWritable; });
  await start(page); await openShelf(page);
  await add(page, ["hello.txt", "image.png"]);
  expect(await page.evaluate(() => (window as never as { __fv: { manager: { vol(i: string): { kind: string } } } }).__fv.manager.vol("shelf").kind)).toBe("shelf");
  expect(await text(page, "hello.txt")).toContain("Hello, Fylz Viewer.");
  await item(page, "hello.txt").click(); await page.getByTestId("edit-toggle").click(); await page.locator(".cm-content").click(); await page.keyboard.press("Control+Home"); await page.keyboard.type("Saved. ");
  await page.getByTestId("save").click(); await expect(page.getByTestId("notice")).toContainText("Saved");
  expect(await text(page, "hello.txt")).toContain("Saved. Hello");
  await page.getByTestId("close").click();
  await expect.poll(() => names(page)).toEqual(["hello.txt", "image.png"]);
  await page.reload();
  await expect(item(page, "image.png")).toBeVisible();
});

test("@shelf Safari's engine keeps the shelf in a normal window", async ({ browserName }) => {
  test.skip(browserName !== "webkit", "WebKit only");
  const ctx = await webkit.launchPersistentContext(mkdtempSync(join(tmpdir(), "wk-")), { baseURL: "http://localhost:4173" });
  try {
    const page = ctx.pages()[0] ?? (await ctx.newPage());
    await start(page); await openShelf(page);
    await add(page, ["hello.txt"]);
    const kind = await page.evaluate(() => (window as never as { __fv: { manager: { vol(i: string): { kind: string } } } }).__fv.manager.vol("shelf").kind);
    console.log(`WEBKIT shelf kind: ${kind}, streams: ${await page.evaluate(() => "createWritable" in FileSystemFileHandle.prototype)}`);
    expect(await text(page, "hello.txt")).toContain("Hello");
    if (kind === "shelf") { await page.reload(); await expect(item(page, "hello.txt")).toBeVisible({ timeout: 20_000 }); }
  } finally { await ctx.close(); }
});

test("@mobile the phone layout: dock, search, long press, nothing wider than the screen", async ({ page }) => {
  await start(page); await openShelf(page);
  await add(page, ["image.png", "hello.txt", "sample.zip", "table.csv", "tone.mp3"]);
  const fits = () => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth);
  expect(await fits()).toBe(true);
  await page.getByTestId("dock-search").tap();
  await page.getByTestId("search").last().fill("hel");
  await expect(page.locator(".fz-item")).toHaveCount(1);
  await page.getByRole("button", { name: "Clear search" }).last().tap();
  await expect(page.locator(".fz-item")).toHaveCount(5);
  const b = (await item(page, "image.png").boundingBox())!, x = b.x + b.width / 2, y = b.y + b.height / 2;
  const cdp = await page.context().newCDPSession(page);
  await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x, y }] });
  await expect(page.getByTestId("sheet")).toContainText("image.png");
  await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
  await expect(page.getByTestId("sheet")).toBeVisible(); // letting go neither opens the file nor closes the menu
  await page.getByRole("button", { name: "Select", exact: true }).tap();
  await item(page, "tone.mp3").tap();
  await expect(page.getByTestId("tray")).toContainText("2");
  expect(await fits()).toBe(true);
  for (const d of await page.getByTestId("tray").locator("button").all()) expect((await d.boundingBox())!.height).toBeGreaterThanOrEqual(44);
});
