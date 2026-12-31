import { readFile } from "node:fs/promises";
import { expect, type Locator, type Page, test } from "@playwright/test";

const json = (name: string, data: unknown) => ({ name, mimeType: "application/json", buffer: Buffer.from(JSON.stringify(data)) });
const IDS = ["org.geogebra.android", "org.geogebra.android.calculator.suite", "org.krita", "org.videolan.vlc"];
const APPS = { version: 1, apps: IDS.map((it) => ({ package: it, source: "fdroid" })), factory_reset_accounts: [] };
const LINKS = json("desktop.json", { version: 1, bookmarks: [{ title: "Moodle", url: "https://moodle.example.org" }] });

/** The names, with the words for screen readers unless it is an app. */
const labels = (list: Locator) => list.locator("[data-key]").evaluateAll((tiles) => tiles.map((it) => {
  const [name, kind] = [...it.querySelector("svg ~ span")!.childNodes].map((part) => part.textContent);
  return kind === "App" ? name : `${name} ${kind}`;
}));

const tile = (page: Page, name: string) => page.getByTestId("layout")
  .getByRole("button", { name: / (Bookmark|folder with \d+)$/.test(name) ? name : `${name} App`, exact: true });

/** With real steps of the mouse. [part]: where on the target, from 0 (left) to 1. */
async function drag(page: Page, from: Locator, to: Locator, part = 0.5): Promise<void> {
  await to.scrollIntoViewIfNeeded();
  await from.scrollIntoViewIfNeeded();
  const [a, b] = [(await from.boundingBox())!, (await to.boundingBox())!];
  await page.mouse.move(a.x + a.width / 2, a.y + a.height / 2);
  await page.mouse.down();
  await page.mouse.move(b.x + b.width / 2, b.y + b.height / 2, { steps: 4 });
  await page.mouse.move(b.x + b.width * part, b.y + b.height / 2, { steps: 2 });
  await page.mouse.up();
}

async function save(page: Page): Promise<Record<string, unknown>> {
  const [download] = await Promise.all([page.waitForEvent("download"), page.getByTestId("save").click()]);
  expect(download.suggestedFilename()).toBe("android.json");
  return JSON.parse(await readFile(await download.path(), "utf8")) as Record<string, unknown>;
}

// The whole editor at once: a mouse can only reach what is on the screen.
test.use({ viewport: { width: 1280, height: 1800 } });

test.beforeEach(async ({ page }) => {
  await page.goto("start-screen/");
  await page.getByTestId("files").setInputFiles([json("android.json", APPS), LINKS]);
  await expect(page.getByTestId("store").locator("[data-key]")).toHaveCount(5);
});

test("arranges by dragging, and keeps the rest of the file", async ({ page }) => {
  const [grid, dock] = [page.getByTestId("grid"), page.getByTestId("dock")];
  await drag(page, tile(page, "Krita"), grid);
  await drag(page, tile(page, "VLC"), tile(page, "Krita"), 0.1);
  expect(await labels(grid)).toEqual(["VLC", "Krita"]);
  await drag(page, tile(page, "VLC"), tile(page, "Krita"), 0.9);
  expect(await labels(grid)).toEqual(["Krita", "VLC"]);
  await drag(page, tile(page, "Moodle Bookmark"), dock);
  expect(await labels(dock)).toEqual(["Moodle Bookmark"]);
  // One on the other makes a folder.
  await drag(page, tile(page, "GeoGebra Graphing Calculator"), grid);
  await drag(page, tile(page, "GeoGebra Calculator Suite"), tile(page, "GeoGebra Graphing Calculator"));
  expect(await labels(grid)).toEqual(["Krita", "VLC", "Folder folder with 2"]);
  await page.getByLabel("Name of the folder").fill("Math");
  await page.getByLabel("Name of the folder").press("Enter");
  await drag(page, tile(page, "VLC"), tile(page, "Math folder with 2"));
  // Back to where it came from.
  await drag(page, tile(page, "Krita"), page.getByTestId("store").getByRole("heading"));
  expect(await labels(grid)).toEqual(["Math folder with 3"]);
  expect(await save(page)).toEqual({
    ...APPS, home: { dock: ["https://moodle.example.org"], pages: [[{ folder: "Math", items: [IDS[0], IDS[1], IDS[3]] }]] },
  });
});

test("apps and bookmarks look alike, and only words tell which is which", async ({ page }) => {
  // Everything but the letter and its colour.
  const look = async (name: string) => (await tile(page, name).evaluate((it) => it.outerHTML))
    .replace(/ (data-key|fill)="[^"]*"/g, "").replace(/>[^<]+</g, "><");
  expect(await look("Moodle Bookmark")).toBe(await look("Krita"));
  await tile(page, "Moodle Bookmark").click();
  await expect(page.getByTestId("chosen")).toContainText("Bookmark · https://moodle.example.org");
  await tile(page, "Krita").click();
  await expect(page.getByTestId("chosen")).toContainText("App · org.krita");
});

test("Escape ends a drag without a change", async ({ page }) => {
  const from = (await tile(page, "Krita").boundingBox())!;
  const to = (await page.getByTestId("grid").boundingBox())!;
  await page.mouse.move(from.x + 20, from.y + 20);
  await page.mouse.down();
  await page.mouse.move(to.x + 200, to.y + 100, { steps: 4 });
  await page.keyboard.press("Escape");
  await page.mouse.up();
  await expect(page.getByTestId("store").locator("[data-key]")).toHaveCount(5);
  await expect(page.getByTestId("undo")).toBeDisabled();
});

test("arranges with the keyboard alone, and says where things are", async ({ page }) => {
  const message = page.getByTestId("layout-message");
  await page.getByTestId("place-all").press("Enter");
  const krita = tile(page, "Krita");
  await krita.press("Enter");
  await expect(message).toContainText("Krita: Pages, place 3 of 5.");
  await page.keyboard.press("ArrowLeft");
  await expect(message).toHaveText("Krita: Pages, place 2 of 5");
  await expect(krita).toBeFocused();
  await page.keyboard.press("ArrowDown");
  await expect(message).toHaveText("Krita: Pages, place 5 of 5");
  await page.keyboard.press("ArrowRight");
  await expect(message).toHaveText("It cannot go any further.");
  await page.keyboard.press("Escape");
  // Not chosen any more: the arrows only walk.
  await page.keyboard.press("ArrowLeft");
  await expect(tile(page, "Moodle Bookmark")).toBeFocused();
  await page.keyboard.press("Enter");
  await page.getByRole("button", { name: "To the dock" }).press("Enter");
  await expect(tile(page, "Moodle Bookmark")).toBeFocused();
  await expect(message).toHaveText("Moodle: Dock, place 1 of 1");
  await krita.press("Enter");
  await page.getByRole("button", { name: "New folder" }).press("Enter");
  await expect(page.getByLabel("Name of the folder")).toBeFocused();
  await page.keyboard.type("Art");
  await page.keyboard.press("Enter");
  expect(await labels(page.getByTestId("grid"))).toEqual(["GeoGebra Graphing Calculator", "GeoGebra Calculator Suite", "VLC", "Art folder with 1"]);
  await page.getByTestId("undo").press("Enter");
  await page.getByTestId("undo").press("Enter");
  expect(await labels(page.getByTestId("grid"))).toContain("Krita");
});

test("proposes folders, and changes nothing before the yes", async ({ page }) => {
  await page.getByTestId("suggest").click();
  await expect(page.getByTestId("accept")).toBeFocused();
  await expect(page.getByTestId("proposal")).toContainText("Math: GeoGebra Graphing Calculator, GeoGebra Calculator Suite");
  await page.getByTestId("discard").click();
  await expect(page.getByTestId("store").locator("[data-key]")).toHaveCount(5);
  await page.getByTestId("suggest").click();
  await page.getByTestId("accept").click();
  expect(await labels(page.getByTestId("grid"))).toEqual(["Math folder with 2", "Krita", "VLC", "Moodle Bookmark"]);
});

test("the last app can go too, and sets for lessons are made", async ({ page }) => {
  await tile(page, "Krita").click();
  await page.getByRole("button", { name: "To the pages" }).click();
  await expect(page.getByTestId("others")).toHaveText("All other apps are in “All apps”.");
  await page.getByRole("button", { name: "Take off" }).click();
  await expect(page.getByTestId("grid")).toContainText("Nothing here.");
  expect(await save(page)).toEqual({ ...APPS, home: {} });

  await page.getByTestId("new-set").click();
  const sets = page.getByTestId("sets");
  await expect(sets.getByRole("button", { name: "Save app set" })).toBeDisabled();
  await sets.getByLabel("Name of the app set").fill("Test");
  await sets.getByLabel("VLC").check();
  await sets.getByLabel("Moodle").check();
  await sets.getByRole("button", { name: "Save app set" }).click();
  expect(await save(page)).toEqual({
    ...APPS, home: {}, app_sets: [{ name: "Test", items: ["org.videolan.vlc", "https://moodle.example.org"] }],
  });
});

test("a single website can be the kiosk, but only one of the school", async ({ page }) => {
  const kiosk = page.getByTestId("kiosk");
  const on = page.getByTestId("kiosk-on");
  await expect(on).toBeDisabled();
  await expect(kiosk).toContainText("The normal browser stays closed");
  // No way to files, unless somebody ticks it.
  await expect(kiosk.getByLabel("My files")).not.toBeChecked();
  await expect(kiosk).toContainText("Files can be looked at there");
  await kiosk.getByLabel("Moodle").check();
  await on.check();
  // Without it nothing could be opened.
  await expect(kiosk.getByLabel("Moodle")).toBeDisabled();
  expect(await save(page)).toEqual({ ...APPS, kiosk: { enabled: true, packages: [], web_apps: ["https://moodle.example.org"] } });

  await kiosk.getByLabel("My files").check();
  expect((await save(page)).kiosk).toEqual({ enabled: true, packages: ["io.github.wi_wissen.goldfish"], web_apps: ["https://moodle.example.org"] });
  // It is no tile to arrange.
  await expect(page.getByTestId("store").getByRole("button", { name: /My files/ })).toHaveCount(0);
  await kiosk.getByLabel("My files").uncheck();

  // Another website, which is no bookmark.
  await page.getByLabel("Another app or website").fill("https://other.example.org");
  await page.getByLabel("Another app or website").press("Enter");
  await expect(kiosk.getByLabel("other.example.org")).toBeDisabled();
  await expect(kiosk).toContainText("No bookmark of the school");

  // Without the bookmarks the same file is refused.
  await page.getByRole("button", { name: "Remove desktop.json" }).click();
  await expect(kiosk.getByRole("alert")).toContainText("None of these is a bookmark");
  await expect(page.getByTestId("file-android.json")).toContainText("none of them is a bookmark of the school");
  await expect(page.getByTestId("save")).toBeDisabled();
});

test("allows notifications per app, off for every app at first", async ({ page }) => {
  const ticks = page.getByTestId("notifications").getByRole("checkbox");
  await expect(ticks).toHaveCount(IDS.length);
  for (const tick of await ticks.all()) await expect(tick).not.toBeChecked();
  await page.getByTestId("notifications").getByLabel("Krita").check();
  expect(await save(page)).toEqual({ ...APPS, apps: APPS.apps.map((it) => (it.package === "org.krita" ? { ...it, notifications: true } : it)) });
  await page.getByTestId("undo").click();
  await expect(page.getByTestId("notifications").getByLabel("Krita")).not.toBeChecked();
  await expect(page.getByTestId("notifications")).not.toContainText("only while it is open");
  await page.getByTestId("files").setInputFiles([json("android.json", { version: 1, apps: [{ package: "org.localsend.localsend_app", source: "fdroid" }] })]);
  await expect(page.getByTestId("notifications").getByLabel(/LocalSend/)).toHaveCount(1);
  await expect(page.getByTestId("notifications")).toContainText("Receives only while it is open.");
});

test("takes another app by its ID, and refuses what is none", async ({ page }) => {
  const field = page.getByLabel("Another app or website");
  await field.fill("no app");
  await field.press("Enter");
  await expect(field).toHaveAttribute("aria-invalid", "true");
  await field.fill("com.example.notes");
  await field.press("Enter");
  await expect(tile(page, "Notes")).toBeFocused();
  await expect(page.getByTestId("chosen")).toContainText("Neither in the list of apps");
});

test("turns the page under a dragged tile", async ({ page }) => {
  const grid = Array.from({ length: 30 }, (_, i) => `org.example.a${i + 10}`);
  await page.getByTestId("files").setInputFiles([json("android.json", { version: 1, home: { pages: [grid] } })]);
  const first = (await tile(page, "A10").boundingBox())!;
  const second = (await page.getByRole("button", { name: "Page 2" }).boundingBox())!;
  await page.mouse.move(first.x + 20, first.y + 20);
  await page.mouse.down();
  await page.mouse.move(second.x + 20, second.y + 20, { steps: 4 });
  await expect(tile(page, "A39")).toBeVisible();
  const last = (await tile(page, "A39").boundingBox())!;
  await page.mouse.move(last.x + last.width * 0.9, last.y + 30, { steps: 4 });
  await page.mouse.up();
  await expect(page.getByTestId("layout-message")).toHaveText("A10: Pages, place 30 of 30");
});

test("scrolls while a tile is held at the edge of the window", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 700 });
  const krita = tile(page, "Krita");
  await krita.scrollIntoViewIfNeeded();
  const from = (await krita.boundingBox())!;
  await page.mouse.move(from.x + 20, from.y + 20);
  await page.mouse.down();
  await page.mouse.move(200, 10, { steps: 4 });
  // Asked often: it scrolls on, and a second later the preview would be past the lower edge.
  await expect.poll(async () => (await page.getByTestId("grid").boundingBox())!.y, { intervals: [50] }).toBeGreaterThan(40);
  const grid = (await page.getByTestId("grid").boundingBox())!;
  await page.mouse.move(grid.x + 100, grid.y + 150, { steps: 4 });
  await page.mouse.up();
  expect(await labels(page.getByTestId("grid"))).toEqual(["Krita"]);
});

test("the start screen of the installer goes into its file", async ({ page }) => {
  await page.goto("install/?cable");
  await page.getByTestId("files").setInputFiles([json("android.json", APPS)]);
  await page.getByTestId("topic-layout").getByRole("button").first().click();
  await page.getByTestId("place-all").click();
  await expect(page.getByTestId("topic-layout")).toHaveAttribute("data-state", "changed");
  await expect(page.getByTestId("loaded")).toBeVisible();
  await expect(page.getByTestId("store").locator("[data-key]")).toHaveCount(0);
});

test("the QR code leaves a large start screen to the school server", async ({ page }) => {
  await page.route("**/apk/releases.json", (route) => route.fulfill({
    json: { stable: { version: "1.0.0", code: 1, file: "guppy-1.0.0.apk", size: 5, sha256: "0".repeat(64) }, signer: "ab".repeat(32) },
  }));
  const grid = Array.from({ length: 60 }, () => `org.x${crypto.randomUUID().replaceAll("-", "")}`);
  await page.goto("install/?qr");
  await page.getByLabel("Room", { exact: true }).fill("r7");
  await page.getByTestId("files").setInputFiles([
    json("admin.json", { version: 1, password: "example-secret", root_password: "example-main-secret" }), json("server.json", { version: 1, key: "ZXhhbXBsZS1wYWlyaW5nLWtleS1ub3QtYS1zZWNyZXQ=", server: "r12-01" }),
    json("android.json", { version: 1, home: { pages: [grid] } }),
  ]);
  await page.getByTestId("key-none").click();
  await page.getByTestId("make").click();
  await expect(page.getByTestId("qr")).toBeVisible();
  await expect(page.getByTestId("layout-left-out")).toContainText("from the school server");
});

const arrangement = (home: unknown, more = {}) => json("guppy-startseite.json", { version: 1, home, ...more });

test("takes over the arrangement of a tablet, after a look at it", async ({ page }) => {
  await drag(page, tile(page, "Krita"), page.getByTestId("grid"));
  const take = page.getByTestId("take-file");
  await drag(page, tile(page, "VLC"), page.getByTestId("grid"));
  await take.setInputFiles(arrangement({
    dock: ["https://moodle.example.org"], pages: [["com.android.camera2", { folder: "Mathe", items: [IDS[0], IDS[1]] }, "https://fremd.example.org"]],
  }, { names: { "com.android.camera2": "Kamera <b>", [IDS[2]!]: "Not Krita" }, not_installed: [IDS[3]] }));
  const proposal = page.getByTestId("proposal");
  await expect(proposal.getByText("This is how the tablet is arranged.")).toBeFocused();
  await expect(page.getByTestId("changes")).toContainText("No longer there: Krita");
  await expect(page.getByTestId("changes")).toContainText("does not have the app: VLC");
  await expect(page.getByTestId("strangers")).toContainText("Kamera <b>");
  await expect(page.getByTestId("changes")).toContainText("New folders: Mathe");
  const strangers = page.getByTestId("strangers").getByRole("checkbox");
  await expect(strangers).toHaveCount(2);
  await expect(page.getByTestId("grid").locator("[data-key]")).toHaveCount(4);
  await page.getByTestId("strangers").getByLabel(/fremd\.example\.org/).uncheck();
  expect(await labels(page.getByTestId("grid"))).toEqual(["Kamera <b>", "Mathe folder with 2", "VLC"]);
  await page.getByTestId("accept").click();
  await expect(page.getByTestId("layout-message")).toHaveText("Arrangement taken over.");
  expect(await save(page)).toEqual({
    ...APPS, home: { dock: ["https://moodle.example.org"], pages: [["com.android.camera2", { folder: "Mathe", items: [IDS[0], IDS[1]] }, IDS[3]]] },
  });
  await page.getByTestId("undo").click();
  expect(await labels(page.getByTestId("grid"))).toEqual(["Krita", "VLC"]);
});

test("says why an arrangement is not taken over", async ({ page }) => {
  const take = page.getByTestId("take-file");
  // Loaded here, android.json of the school would lose its apps.
  await take.setInputFiles(json("android.json", { ...APPS, home: { pages: [[IDS[0]]] } }));
  await expect(page.getByTestId("take-problems")).toContainText('it contains "apps"');
  await expect(page.getByTestId("proposal")).toBeHidden();
  await take.setInputFiles(json("guppy-startseite.json", { version: 1 }));
  await expect(page.getByTestId("take-problems")).toBeHidden();
  await expect(page.getByText("Nobody has arranged anything on that tablet yet.")).toBeVisible();
  // Discarded, nothing has changed.
  await take.setInputFiles(arrangement({ pages: [["com.android.camera2"]] }));
  await page.getByTestId("strangers").getByRole("checkbox").uncheck();
  await page.getByTestId("discard").click();
  await expect(page.getByTestId("grid").locator("[data-key]")).toHaveCount(0);
  await expect(page.getByTestId("undo")).toBeDisabled();
});

test("reads the arrangement over the cable, by keyboard, and closes USB again", async ({ page }) => {
  await page.goto("start-screen/?demo");
  await page.getByTestId("cable-read").press("Enter");
  await expect(page.getByTestId("cable-cancel")).toBeVisible();
  await expect(page.getByTestId("proposal").getByText("This is how the tablet is arranged.")).toBeFocused();
  await expect(page.getByTestId("strangers")).toContainText("Kopfrechnen");
  await page.getByTestId("accept").click();
  expect(await labels(page.getByTestId("grid"))).toEqual(["Uhr", "Mathe folder with 2"]);
  await expect(page.getByTestId("cable")).toContainText("USB debugging is still open there");
  await page.getByTestId("cable-restart").press("Enter");
  await expect(page.getByTestId("cable")).toContainText("restarts and closes USB debugging");
  await expect(page.getByTestId("cable-read")).toBeFocused();
  // Cancelled, nothing happens.
  await page.getByTestId("cable-read").press("Enter");
  await page.getByTestId("cable-cancel").press("Enter");
  await expect(page.getByTestId("cable-read")).toBeVisible();
  await expect(page.getByTestId("proposal")).toBeHidden();
});

test("makes pages, moves tiles between them, and takes over those of a tablet", async ({ page }) => {
  const grid = page.getByTestId("grid");
  await page.getByTestId("place-all").click();
  await tile(page, "VLC").click();
  await page.getByTestId("new-page").click();
  await expect(page.getByTestId("layout-message")).toContainText("New page made. VLC: Page 2, place 1 of 1");
  expect(await labels(grid)).toEqual(["VLC"]);
  // It is alone there already.
  await expect(page.getByTestId("new-page")).toBeHidden();
  // By keyboard back over the edge of the page, and by dragging onto the other one.
  await tile(page, "VLC").press("ArrowLeft");
  await expect(page.getByTestId("layout-message")).toContainText("place 5 of 5");
  await page.getByTestId("undo").click();
  await page.getByRole("button", { name: "Page 1", exact: true }).click();
  const [from, to] = [(await tile(page, "Krita").boundingBox())!, (await page.getByRole("button", { name: "Page 2", exact: true }).boundingBox())!];
  await page.mouse.move(from.x + 20, from.y + 20);
  await page.mouse.down();
  await page.mouse.move(to.x + 10, to.y + 10, { steps: 4 });
  await expect(tile(page, "VLC")).toBeVisible();
  const empty = (await grid.boundingBox())!;
  await page.mouse.move(empty.x + empty.width / 2, empty.y + 20, { steps: 4 });
  await page.mouse.up();
  expect(await labels(grid)).toEqual(["VLC", "Krita"]);
  expect((await save(page)).home).toEqual({ pages: [[IDS[0], IDS[1], "https://moodle.example.org"], [IDS[3], IDS[2]]] });

  await page.getByTestId("take-file").setInputFiles(arrangement({ dock: [], pages: [[IDS[0]], [IDS[1], IDS[2]], ["https://moodle.example.org", IDS[3]]] }));
  await expect(page.getByTestId("changes")).toContainText("The pages are divided differently.");
  await page.getByTestId("accept").click();
  await expect(page.getByRole("button", { name: "Page 3", exact: true })).toBeVisible();
  expect((await save(page)).home).toEqual({ pages: [[IDS[0]], [IDS[1], IDS[2]], ["https://moodle.example.org", IDS[3]]] });
});

test("shows the start screen that Guppy brings, and leads back to it", async ({ page }) => {
  await page.goto("start-screen/");
  await page.getByTestId("files").setInputFiles([json("android.json", { version: 1, remove: ["notes"] }), LINKS]);
  const [grid, dock] = [page.getByTestId("grid"), page.getByTestId("dock")];
  await expect(page.getByTestId("preset")).toBeVisible();
  expect(await labels(dock)).toEqual(["Brave", "Fossify Camera", "Fossify Gallery"]);
  expect(await labels(grid)).toEqual(["Fossify Clock", "Fossify Calendar", "Fossify Calculator"]);
  await expect(page.getByTestId("to-preset")).toHaveCount(0);
  await drag(page, tile(page, "Moodle Bookmark"), grid);
  await expect(page.getByTestId("preset")).toHaveCount(0);
  expect(await save(page)).toEqual({
    version: 1, remove: ["notes"],
    home: { dock: ["com.brave.browser", "org.fossify.camera", "org.fossify.gallery"], pages: [["org.fossify.clock", "org.fossify.calendar", "org.fossify.math", "https://moodle.example.org"]] },
  });
  await page.getByTestId("to-preset").click();
  await expect(page.getByTestId("preset")).toBeVisible();
  expect(await labels(grid)).toHaveLength(3);
  expect(await save(page)).toEqual({ version: 1, remove: ["notes"] });
});
