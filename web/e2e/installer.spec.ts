import { readFile } from "node:fs/promises";
import { expect, type Page, test } from "@playwright/test";
import { readZip } from "../src/config/zip";

const file = (name: string, data: unknown) => ({
  name, mimeType: "application/json", buffer: Buffer.from(typeof data === "string" ? data : JSON.stringify(data, null, 2)),
});
const PASSWORDS = { version: 1, password: "example-secret", root_password: "example-main-secret" };
const ADMIN = file("admin.json", PASSWORDS);
/** Types both passwords, each twice. */
async function typePasswords(page: Page, admin = PASSWORDS.password, main = PASSWORDS.root_password): Promise<void> {
  for (const [label, text] of [["Admin password", admin], ["Repeat the admin password", admin], ["Main password", main], ["Repeat the main password", main]] as const) {
    await page.getByLabel(label, { exact: true }).fill(text);
  }
}

/** Everything a page asks for, every message and error of its console. */
function watch(page: Page) {
  const seen = { requests: [] as string[], console: [] as string[] };
  page.on("request", (it) => seen.requests.push(it.url()));
  // Chrome itself (not Chromium) gives a hint about password fields outside of a form. A form would offer to store them.
  page.on("console", (it) => {
    if (!it.text().startsWith("[DOM] Password field")) seen.console.push(it.text());
  });
  page.on("pageerror", (it) => seen.console.push(String(it)));
  return seen;
}

/** The browser's USB support is taken away or replaced, never asked for real devices. */
const withoutUsb = (page: Page) => page.addInitScript(() => delete (Navigator.prototype as { usb?: unknown }).usb);

test.describe("start page", () => {
  test("home, documentation and installer say how far Guppy is", async ({ page }) => {
    for (const [lang, text] of [["", "never tried on a real tablet"], ["de/", "noch nie auf einem echten Tablet"]]) {
      for (const path of ["", "docs/", "install/"]) {
        await page.goto(`${lang}${path}`);
        await expect(page.getByTestId("concept")).toContainText("Proof of Concept");
        await expect(page.getByTestId("concept")).toContainText(text!);
      }
    }
  });

  test("has both languages, and links that exist", async ({ page, request, baseURL }) => {
    for (const path of ["", "de/", "install/", "de/install/", "install/?cable", "de/install/?qr", "start-screen/", "de/start-screen/", "websites/", "de/websites/"]) {
      const seen = watch(page);
      await page.goto(path);
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
      for (const link of await page.locator("a[href], link[href]").all()) {
        const url = new URL((await link.getAttribute("href"))!, page.url());
        if (url.href.startsWith(baseURL!)) expect((await request.get(url.href)).status(), url.href).toBe(200);
      }
      expect(seen.console.filter((it) => !it.includes("404")), path).toEqual([]);
      expect(seen.requests.filter((it) => !it.startsWith(baseURL!))).toEqual([]);
    }
  });

  test("forwards German browsers once, and keeps a choice", async ({ browser, baseURL }) => {
    const context = await browser.newContext({ locale: "de-DE", baseURL });
    const page = await context.newPage();
    await page.goto("");
    await expect(page).toHaveURL(/\/guppy\/de\/$/);
    await expect(page.getByRole("heading", { level: 1 })).toContainText("vergisst");
    await page.getByRole("link", { name: "English" }).click();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("forgets");
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("forgets");
    await context.close();
  });

  test("does not scroll sideways on a phone", async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 640 });
    for (const path of ["de/", "de/install/?demo&delay=5", "de/install/", "de/install/?cable", "de/install/?qr", "de/start-screen/"]) {
      await page.goto(path);
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
      expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), path).toBeLessThanOrEqual(0);
    }
  });
});

test.describe("the two ways", () => {
  test("stand at the start, before any form, and lead into their form", async ({ page }) => {
    await page.goto("de/install/");
    await expect(page.getByRole("heading", { level: 1 })).toHaveText("Tablet einrichten");
    await expect(page.locator("main input, main select, main form")).toHaveCount(0);
    await expect(page.getByTestId("ways-list")).toContainText("Fernsteuerung durch die Lehrkraft (oder am Tablet einschalten)");
    await page.getByTestId("way-qr").click();
    await expect(page).toHaveURL(/install\/\?qr$/);
    await expect(page.getByRole("heading", { level: 1 })).toHaveText("Mit QR-Code einrichten");
    await expect(page.getByRole("heading", { level: 1 })).toBeFocused();
    await expect(page.getByTestId("make")).toBeVisible();
    for (const cable of ["connect", "many", "inventory", "unsupported"]) await expect(page.getByTestId(cable)).toHaveCount(cable === "connect" ? 1 : 0);
    await expect(page.getByTestId("connect")).toBeHidden();
    // What was typed stays on the way over the choice to the other form.
    await page.getByLabel("Raum").fill("r7");
    await page.getByTestId("other-way").click();
    await expect(page).toHaveURL(/install\/$/);
    await page.getByTestId("way-cable").click();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText("Mit USB-Kabel einrichten");
    await expect(page.getByLabel("Raum")).toHaveValue("r7");
    await expect(page.getByTestId("connect")).toBeVisible();
    await expect(page.getByTestId("make")).toHaveCount(0);
  });

  test("have their own address, and the back button works", async ({ page }) => {
    await page.goto("install/");
    await page.getByTestId("way-cable").click();
    await expect(page.getByTestId("connect")).toBeVisible();
    await page.goBack();
    await expect(page.getByTestId("ways")).toBeVisible();
    await page.goForward();
    await expect(page.getByTestId("connect")).toBeVisible();
    await page.reload();
    await expect(page.getByTestId("connect")).toBeVisible();
    await page.goto("de/docs/cable/");
    await page.getByTestId("way-qr").click();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText("Mit QR-Code einrichten");
  });

  test("a setup under way is not left with the back button", async ({ page }) => {
    await page.goto("install/?demo&delay=200");
    await page.evaluate(() => { history.replaceState(null, "", "?qr"); history.pushState(null, "", "?demo&delay=200"); });
    await page.getByTestId("connect").click();
    await page.getByTestId("start").click();
    await expect(page.getByTestId("step-install")).toHaveAttribute("data-state", "running");
    await page.goBack();
    await expect(page).toHaveURL(/\?demo&delay=200$/);
    await expect(page.getByTestId("step-install")).toBeVisible();
    await expect(page.getByTestId("make")).toHaveCount(0);
  });

  test("both buttons and the start of the list are on the first screen", async ({ page }) => {
    for (const [width, height] of [[1280, 800], [390, 844]] as const) {
      await page.setViewportSize({ width, height });
      await page.goto("de/install/");
      for (const way of ["way-qr", "way-cable"]) await expect(page.getByTestId(way)).toBeInViewport({ ratio: 1 });
      await expect(page.getByRole("heading", { name: "Standard (QR-Code)" })).toBeInViewport();
    }
  });
});

test.describe("demo", () => {
  test("sets up two tablets and offers the list", async ({ page }) => {
    const seen = watch(page);
    await page.goto("install/?demo&delay=5");
    await expect(page.getByTestId("device-name")).toHaveText("r204-01");
    for (const next of ["r204-02", "r204-03"]) {
      await page.getByTestId("connect").click();
      await expect(page.getByTestId("tablet")).toContainText("Android 16");
      await page.getByTestId("start").click();
      await expect(page.getByLabel("Room")).toBeDisabled();
      await expect(page.getByTestId("done")).toBeVisible({ timeout: 15_000 });
      for (const step of ["part-app", "step-check", "step-install", "step-owner", "part-settings", "step-rights", "step-config", "part-finish"]) {
        await expect(page.getByTestId(step)).toHaveAttribute("data-state", "done");
      }
      await page.getByTestId("next").click();
      await expect(page.getByTestId("device-name")).toHaveText(next);
    }
    const download = page.waitForEvent("download");
    await page.getByRole("button", { name: "Save list" }).click();
    const saved = await download;
    expect(saved.suggestedFilename()).toBe("inventory.csv");
    const lines = (await readFile(await saved.path(), "utf8")).trim().split("\r\n");
    expect(lines).toHaveLength(3);
    expect(lines[2]).toMatch(/^"r204-02","Samsung SM-X210","R52DEMO0002","0\.1\.0","\d{4}-\d\d-\d\d \d\d:\d\d"$/);
    expect(seen.console).toEqual([]);
  });

  test("names what can still be added to a finished tablet, and the next one is not affected", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.locator("select").selectOption("switch");
    await page.getByTestId("connect").click();
    await page.getByTestId("start").click();
    const done = page.getByTestId("done");
    await expect(done).toContainText("r204-01 is set up", { timeout: 15_000 });
    await expect(done).toContainText("Can be added later in “Device setup” on the tablet: remote control.");
    await expect(page.getByTestId("message")).toContainText("r204-01 is set up");
    await page.getByTestId("next").click();
    await expect(page.getByTestId("connect")).toBeVisible();
  });

  test("adds the missing rights to a tablet that was set up by QR code", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.locator("select").selectOption("rights");
    await page.getByTestId("connect").press("Enter");
    const add = page.getByTestId("add-rights");
    await expect(add).toBeFocused();
    await expect(page.getByTestId("rights")).toContainText("Android's settings, for the dark design");
    await expect(page.getByTestId("rights").getByText("missing", { exact: true })).toHaveCount(1);
    await expect(page.getByTestId("start")).toBeHidden();
    await expect(page.getByTestId("step-check")).toHaveCount(0);
    await add.press("Enter");
    await expect(page.getByTestId("rights-done")).toContainText("Samsung SM-X210 has all rights.");
    await expect(page.getByTestId("message")).toContainText("closes USB debugging again");
    // The next tablet can follow at once.
    await expect(page.getByTestId("connect")).toBeFocused();
  });

  test("goes on at the failed step", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.getByLabel("What happens").selectOption("account");
    await page.getByTestId("connect").click();
    await page.getByTestId("start").click();
    await expect(page.getByTestId("failure")).toHaveAttribute("data-code", "accounts");
    await expect(page.getByTestId("step-check")).toHaveAttribute("data-state", "failed");
    await page.getByRole("button", { name: "Try again" }).click();
    await expect(page.getByTestId("done")).toBeVisible({ timeout: 15_000 });
  });

  test("goes on after the cable was out", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.getByLabel("What happens").selectOption("cable");
    await page.getByTestId("connect").click();
    await page.getByTestId("start").click();
    await expect(page.getByTestId("failure")).toHaveAttribute("data-code", "disconnected", { timeout: 15_000 });
    await expect(page.getByTestId("step-owner")).toHaveAttribute("data-state", "done");
    await page.getByRole("button", { name: "Connect again" }).click();
    await expect(page.getByTestId("done")).toBeVisible({ timeout: 15_000 });
  });
});

test.describe("many tablets", () => {
  test("three at once, then one more; the numbers count on", async ({ page }) => {
    const seen = watch(page);
    await page.goto("install/?demo&delay=5");
    await expect(page.getByTestId("device-name")).toHaveText("r204-01");
    await page.getByTestId("many").getByRole("checkbox").check();
    await expect(page.getByTestId("connect")).toBeHidden();
    await page.getByTestId("station-start").click();
    await expect(page.getByLabel("Admin password", { exact: true })).toBeDisabled();
    const rows = page.getByTestId("station-row");
    await expect(rows).toHaveCount(3);
    for (let i = 0; i < 3; i++) await expect(rows.nth(i)).toHaveAttribute("data-state", "done", { timeout: 15_000 });
    await expect(page.getByTestId("station-count")).toHaveText("3 tablets are set up.");
    await expect(page.getByTestId("next-name")).toContainText("r204-04");
    // A new room starts at the number that somebody types.
    await page.getByLabel("Room").fill("r205");
    await expect(page.getByTestId("next-name")).toContainText("Enter room and number");
    await page.getByTestId("station-add").click();
    await expect(rows.nth(3)).toHaveAttribute("data-state", "name");
    await page.getByLabel("Number", { exact: true }).fill("7");
    await expect(rows.nth(3)).toHaveAttribute("data-state", "done", { timeout: 15_000 });
    await expect(rows.nth(3)).toContainText("r205-7");
    await expect(page.getByRole("cell", { name: "r205-7" })).toBeVisible();
    await page.getByLabel("Number", { exact: true }).fill("7");
    await expect(page.getByTestId("next-name")).toContainText("r205-7 was already given to another tablet.");
    expect(JSON.parse((await page.getByTestId("policy").textContent())!)).toEqual([{ devices: [{ vendor_id: 1256 }], urls: [new URL(page.url()).origin] }]);
    await page.getByTestId("station-stop").click();
    await expect(page.getByLabel("Admin password", { exact: true })).toBeEnabled();
    const [list] = await Promise.all([page.waitForEvent("download"), page.getByTestId("station-save").click()]);
    expect(await readFile(await list.path(), "utf8")).toContain("r205-7");
    expect(seen.console).toEqual([]);
  });

  test("a failed one keeps its number, given up it is free again", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.getByLabel("What happens").selectOption("account");
    await page.getByTestId("many").getByRole("checkbox").check();
    await page.getByTestId("station-start").click();
    const failed = page.locator("[data-testid=station-row][data-state=failed]");
    await expect(failed).toHaveCount(3);
    await failed.filter({ hasText: "r204-01" }).getByRole("button", { name: "Try again" }).click();
    await expect(page.locator("[data-testid=station-row][data-state=done]")).toContainText("r204-01", { timeout: 15_000 });
    await failed.filter({ hasText: "r204-02" }).getByRole("button", { name: "Give up" }).click();
    await expect(page.getByTestId("next-name")).toContainText("r204-02");
    await expect(page.getByTestId("next-name")).toContainText("is free again");
    await page.getByTestId("station-add").click();
    await expect(failed.filter({ hasText: "r204-02" })).toHaveCount(1, { timeout: 15_000 });
    // 03 is still with the third tablet.
    await expect(page.getByTestId("next-name")).toContainText("r204-04");
  });
});

test.describe("configuration", () => {
  test("names the line of a problem, and takes the corrected file", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.getByTestId("files").setInputFiles(file("network.json", '{\n  "version": 1,\n  "wifi": { "ssid": "School",\n    "password": "short" }\n}\n'));
    const row = page.getByTestId("file-network.json");
    await expect(row).toContainText("1 problem");
    await expect(row).toContainText("Line 4: a WPA Wi-Fi password has 8 to 63 characters");
    await page.getByTestId("connect").click();
    await expect(page.getByTestId("missing")).toContainText("marked in red");
    await expect(page.getByTestId("start")).toBeDisabled();
    await page.getByTestId("files").setInputFiles(file("network.json", { version: 1, wifi: { ssid: "School", password: "long enough" } }));
    await page.getByTestId("loaded").click();
    await expect(row).toContainText("in order");
    await expect(page.getByTestId("start")).toBeEnabled();
    await row.getByRole("button", { name: "Remove network.json" }).click();
    await expect(row).toHaveCount(0);
    await page.getByLabel("Repeat the main password").fill("other");
    await expect(page.getByTestId("missing")).toContainText("the main password, twice the same");
    await expect(page.getByTestId("start")).toBeDisabled();
  });

  test("takes room and number from device.json, and other files by name", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.getByTestId("files").setInputFiles([
      file("device.json", { version: 1, room: "R7", number: "12", role: "teacher", updates: "nightly" }),
      file("rooms.json", {}), file("notes.txt", "x"), file("broken.zip", "PK"),
    ]);
    await expect(page.getByTestId("device-name")).toHaveText("r7-12");
    await expect(page.getByRole("radio", { name: "Teacher tablet" })).toBeChecked();
    await expect(page.getByTestId("file-device.json")).toContainText('not "nightly"');
    await expect(page.getByText("Not for tablets, left out: rooms.json")).toBeVisible();
    await expect(page.getByText("Not a configuration file: notes.txt")).toBeVisible();
    await expect(page.getByText("Cannot be unpacked: broken.zip")).toBeVisible();
    await page.getByLabel("Room").fill("r 7");
    await expect(page.getByLabel("Room")).toHaveAttribute("aria-invalid", "true");
    await expect(page.getByTestId("device-name")).toHaveCount(0);
  });

  test("warns about drives without encryption, but takes them", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.getByTestId("files").setInputFiles(file("netdrives.json", [{ name: "A", drives: [{ name: "Cloud", url: "dav://x/" }] }]));
    await expect(page.getByText("Without encryption: Cloud.")).toBeVisible();
    await expect(page.getByTestId("loaded")).toHaveText("1 file loaded");
  });

  test("needs the picture desktop.json names", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.getByTestId("files").setInputFiles(file("desktop.json", { version: 1, wallpaper: "school.png" }));
    await expect(page.getByTestId("file-desktop.json")).toContainText('the picture "school.png" is not next to desktop.json');
    await page.getByTestId("files").setInputFiles({
      name: "school.png", mimeType: "image/png", buffer: Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    });
    await expect(page.getByTestId("loaded")).toHaveText("2 files loaded");
  });

  test("stays in the memory of the page", async ({ page, baseURL }) => {
    const seen = watch(page);
    await page.goto("install/?demo&delay=5");
    await page.getByTestId("files").setInputFiles(ADMIN);
    await page.getByTestId("connect").click();
    await page.getByTestId("start").click();
    await expect(page.getByTestId("done")).toBeVisible({ timeout: 15_000 });
    const stored = await page.evaluate(async () => JSON.stringify([
      { ...localStorage }, { ...sessionStorage }, document.cookie, location.href, history.state,
      await indexedDB.databases(), await caches.keys(), document.documentElement.outerHTML,
    ]));
    expect(stored).not.toContain("example-secret");
    expect(seen.console).toEqual([]);
    expect(seen.requests.filter((it) => !it.startsWith(baseURL!) || it.includes("secret"))).toEqual([]);
  });
});

test.describe("forms", () => {
  const topic = (page: Page, name: string) => page.getByTestId(`topic-${name}`);
  const open = (page: Page, name: string) => topic(page, name).getByRole("button").first().click();
  /** The files of the ZIP the page makes. */
  const saved = async (page: Page) => {
    const [download] = await Promise.all([page.waitForEvent("download"), page.getByTestId("save-all").click()]);
    expect(download.suggestedFilename()).toBe("guppy-settings.zip");
    return Object.fromEntries((await readZip(new Uint8Array(await readFile(await download.path()))))!
      .map(({ name, bytes }) => [name, name.endsWith(".json") ? JSON.parse(Buffer.from(bytes).toString()) : bytes.length]));
  };

  test("need nothing but two passwords, room and number", async ({ page }) => {
    await page.goto("install/?apk");
    const missing = page.getByTestId("missing");
    await expect(missing).toContainText("the admin password, twice the same, the main password, twice the same, room and number, the app, the saved settings, a connected tablet");
    await expect(page.getByTestId("save-first")).toHaveCount(0);
    await typePasswords(page, "example-secret", "example-secret");
    await expect(page.getByText("must be different")).toBeVisible();
    await expect(missing).toContainText("marked in red");
    await typePasswords(page, "eleven char");
    await expect(page.getByText("At least 12 characters.", { exact: true })).toBeVisible();
    await typePasswords(page);
    await page.getByLabel("Repeat the admin password").fill("example");
    await expect(page.getByText("The two are not the same.")).toBeVisible();
    await expect(missing).toContainText("the admin password");
    await expect(missing).not.toContainText("the main password");
    await page.getByLabel("Repeat the admin password").fill("example-secret");
    await page.getByLabel("Room").fill("r7");
    await page.getByLabel("Number", { exact: true }).fill("01");
    await expect(missing).toHaveText("Still missing: the app, the saved settings, a connected tablet");
    for (const name of ["apps", "desktop", "layout", "netdrives", "classroom", "server"]) await expect(topic(page, name)).toHaveAttribute("data-state", "standard");
    // Every tablet of the school needs the key that the page has made: nobody gets on without having saved it.
    await expect(page.getByTestId("save-first")).toContainText("the key of your school");
    const [download] = await Promise.all([page.waitForEvent("download"), page.getByTestId("save-now").click()]);
    await expect(page.getByTestId("save-first")).toHaveCount(0);
    await expect(missing).toHaveText("Still missing: the app, a connected tablet");
    const files = await saved(page);
    expect(files).toEqual({ "admin.json": PASSWORDS, "classroom.json": { version: 1, private_key: expect.stringMatching(/^-----BEGIN OPENSSH/) } });
    // The next time: the same key, and nothing to save.
    await page.goto("install/?apk");
    await page.getByTestId("files").setInputFiles(await download.path().then(async (path) => ({ name: "guppy-settings.zip", mimeType: "application/zip", buffer: await readFile(path) })));
    await expect(page.getByLabel("Admin password", { exact: true })).toHaveValue("example-secret");
    await expect(missing).toHaveText("Still missing: room and number, the app, a connected tablet");
    expect(await saved(page)).toEqual(files);
  });

  test("ask about settings without a key for the classroom", async ({ page }) => {
    await page.goto("install/?cable");
    const question = page.getByTestId("key-question");
    const missing = page.getByTestId("missing");
    await page.getByTestId("files").setInputFiles(ADMIN);
    await expect(question).toContainText("These settings lack the key for the classroom.");
    await expect(missing).toContainText("the answer about the classroom");
    await page.getByTestId("key-new").click();
    await expect(question).toHaveCount(0);
    await expect(topic(page, "classroom")).toHaveAttribute("data-state", "standard");
    await expect(missing).toContainText("saved settings");
    expect(await saved(page)).toHaveProperty(["classroom.json", "private_key"]);
    await page.reload();
    await page.getByTestId("files").setInputFiles(ADMIN);
    await page.getByTestId("key-none").click();
    await expect(topic(page, "classroom")).toContainText("Off: tablets cannot be seen");
    await expect(missing).not.toContainText("saved settings");
    expect(await saved(page)).toEqual({ "admin.json": PASSWORDS });
  });

  test("ask for the password that a file does not have", async ({ page }) => {
    await page.goto("install/?cable");
    const missing = page.getByTestId("missing");
    await page.getByTestId("files").setInputFiles(file("admin.json", { version: 1, password: "example-secret" }));
    await page.getByTestId("key-none").click();
    await expect(page.getByLabel("Admin password", { exact: true })).toHaveValue("example-secret");
    await expect(missing).toContainText("Still missing: the main password, twice the same, room and number");
    await expect(page.getByText("root_password")).toHaveCount(0);
    await page.getByLabel("Main password", { exact: true }).fill(PASSWORDS.root_password);
    await page.getByLabel("Repeat the main password").fill(PASSWORDS.root_password);
    await expect(missing).not.toContainText("password");
    expect(await saved(page)).toEqual({ "admin.json": PASSWORDS });
  });

  test("find a free app", async ({ page }) => {
    const signer = "ab".repeat(32);
    let there = false;
    await page.route("**/guppy/apps/fdroid.json", (route) => (there ? route.fulfill({ json: { version: 1, time: 1, apps: [
      ["org.krita", signer, "Krita", "", "Professional painting program", "", ""], ["org.example.paint", signer, "Paint", "", "Draw", "", "a"],
      ["org.fossify.calendar", signer, "Calendar", "", "Plan your days", "", ""],
    ] } }) : route.fulfill({ status: 404 })));
    await page.goto("install/?cable");
    await open(page, "apps");
    const search = page.getByTestId("app-search");
    await search.fill("paint");
    await expect(page.getByText("The list cannot be loaded right now")).toBeVisible();
    there = true;
    await page.waitForTimeout(3100); // it does not ask with every key
    await search.fill("painti");
    await expect(page.getByTestId("app-found").getByRole("listitem")).toHaveCount(1);
    await expect(page.getByRole("status").filter({ hasText: "1 app found" })).toHaveCount(1);
    await search.fill("paint");
    await expect(page.getByTestId("app-found").getByRole("listitem").first()).toContainText("Shows advertising.");
    await page.getByRole("button", { name: "Add Krita" }).click();
    await expect(search).toBeFocused();
    await expect(page.locator("#app-0")).toHaveValue("org.krita");
    await expect(page.getByTestId("own-app")).toContainText("Krita");
    await search.fill("krita");
    await expect(page.getByTestId("app-found")).toContainText("Already there");
    expect((await saved(page))["android.json"]).toEqual({ version: 1, add: [{ package: "org.krita", source: "fdroid", signer }] });
    // Another name typed over it: the fingerprint was for Krita.
    await page.locator("#app-0").fill("org.example.other");
    expect((await saved(page))["android.json"]).toEqual({ version: 1, add: [{ package: "org.example.other", source: "fdroid" }] });
    // A standard app is only ticked again.
    await page.getByTestId("standard-calendar").getByRole("checkbox").uncheck();
    await search.fill("calendar");
    await page.getByRole("button", { name: "Add Calendar" }).click();
    await expect(page.getByTestId("standard-calendar").getByRole("checkbox")).toBeChecked();
    await expect(page.getByTestId("own-app")).toHaveCount(1);
  });

  test("bring a large app only where the school ticks it", async ({ page }) => {
    await page.goto("install/?cable");
    await open(page, "apps");
    const honeydew = page.getByTestId("standard-music-studio");
    await expect(honeydew).toContainText("800 MB");
    await expect(honeydew.getByRole("checkbox")).not.toBeChecked();
    await honeydew.getByRole("checkbox").check();
    await expect(topic(page, "apps")).toContainText("15 standard apps");
    expect((await saved(page))["android.json"]).toEqual({ version: 1, extra: ["music-studio"] });
    await honeydew.getByRole("checkbox").uncheck();
    expect(await saved(page)).not.toHaveProperty(["android.json"]);
  });

  test("write the files, and take them back", async ({ page }) => {
    const seen = watch(page);
    await page.goto("install/?cable");
    await page.getByLabel("Name of the Wi-Fi").fill("School");
    await page.getByLabel("Password of the Wi-Fi").fill("short");
    await expect(page.getByText("a WPA Wi-Fi password has 8 to 63 characters")).toBeVisible();
    await page.getByLabel("Password of the Wi-Fi").fill("long enough");
    await open(page, "apps");
    await page.getByTestId("standard-music").getByRole("checkbox").uncheck();
    await page.getByTestId("add-app").click();
    await page.locator("#app-0").fill("https://f-droid.org/de/packages/org.krita/");
    await expect(topic(page, "apps")).toContainText("13 standard apps, 1 of your own");
    await open(page, "desktop");
    await page.getByTestId("add-bookmark").click();
    await page.getByLabel("Name", { exact: true }).fill("Moodle");
    await page.getByLabel("Address").fill("moodle.example.org");
    await page.getByLabel("Colour").selectOption("green");
    await page.getByTestId("wallpaper").setInputFiles({ name: "school.png", mimeType: "image/png", buffer: Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]) });
    await open(page, "netdrives");
    await page.getByTestId("add-service").click();
    await page.getByLabel("Name", { exact: true }).fill("Cloud");
    await page.getByLabel("Drive", { exact: true }).fill("Home");
    await expect(topic(page, "netdrives")).toHaveAttribute("data-state", "problem");
    await page.getByLabel("Address").fill("smb://files.example.org/{user}");
    await page.getByLabel("Personal drive").check();
    for (const name of ["apps", "desktop", "netdrives"]) await expect(topic(page, name)).toHaveAttribute("data-state", "changed");
    const files = await saved(page);
    delete files["classroom.json"];
    expect(files).toEqual({
      "network.json": { version: 1, wifi: { ssid: "School", password: "long enough" } },
      "android.json": { version: 1, add: [{ package: "org.krita", source: "fdroid" }], remove: ["music"] },
      "desktop.json": { version: 1, bookmarks: [{ title: "Moodle", url: "https://moodle.example.org" }], wallpaper: "school.png", appearance: { accent: "green" } },
      "netdrives.json": { version: 1, services: [{ name: "Cloud", drives: [{ name: "Home", url: "smb://files.example.org/{user}", personal: true }] }] },
      "school.png": 8,
    });
    // Back to the standard, then the same from the files.
    for (const name of ["apps", "desktop", "netdrives"]) {
      await open(page, name);
      await page.getByTestId("to-standard").click();
      await expect(topic(page, name)).toHaveAttribute("data-state", "standard");
    }
    await page.getByTestId("files").setInputFiles(Object.entries(files).filter(([name]) => name.endsWith(".json")).map(([name, data]) => file(name, data)));
    await expect(page.getByTestId("standard-music")).toHaveCount(0);
    await open(page, "apps");
    await expect(page.getByTestId("standard-music").getByRole("checkbox")).not.toBeChecked();
    await expect(page.locator("#app-0")).toHaveValue("org.krita");
    await expect(topic(page, "desktop")).toHaveAttribute("data-state", "problem"); // the picture is missing
    expect(seen.console.filter((it) => !it.includes("404"))).toEqual([]);
  });

  test("make the keys of the school, switch the classroom off and on", async ({ page }) => {
    await page.goto("install/?cable");
    await open(page, "classroom");
    await expect(page.getByTestId("key")).toContainText("New key made");
    const before = (await saved(page))["classroom.json"].private_key;
    await expect(page.getByTestId("key")).toContainText("The key is there");
    await page.getByRole("button", { name: "Switch off" }).click();
    await expect(topic(page, "classroom")).toContainText("Off: tablets cannot be seen");
    await page.getByTestId("make-key").click();
    await expect(page.getByTestId("key")).toContainText("New key made");
    await open(page, "server");
    await page.getByLabel("Name of the school server").fill("r12-01");
    await expect(topic(page, "server")).toHaveAttribute("data-state", "problem");
    await page.getByTestId("make-key").click();
    await expect(topic(page, "server")).toHaveAttribute("data-state", "changed");
    expect(await page.content()).not.toContain("OPENSSH");
    const files = await saved(page);
    expect(files["classroom.json"].private_key).not.toBe(before);
    expect(files["server.json"]).toMatchObject({ server: "r12-01", key: expect.stringMatching(/^[A-Za-z0-9+/]{43}=$/) });
  });
});

test.describe("QR code", () => {
  const release = { version: "1.0.0", code: 1, file: "guppy-1.0.0.apk", size: 5, sha256: "0".repeat(64) };
  const NETWORK = file("network.json", { version: 1, wifi: { ssid: "School", password: "example-wifi" } });
  const releases = (page: Page, channel = "stable") =>
    page.route("**/apk/releases.json", (route) => route.fulfill({ json: { [channel]: release, signer: "ab".repeat(32) } }));

  test("needs an app and the saved settings, no tablet", async ({ page }) => {
    await page.goto("install/");
    await page.getByTestId("way-qr").click();
    await expect(page.getByTestId("connect")).toBeHidden();
    await expect(page.getByTestId("make")).toBeDisabled();
    await expect(page.getByTestId("missing")).toHaveText("Still missing: the admin password, twice the same, the main password, twice the same, the app, the saved settings");
    // A number belongs to a room.
    await page.getByLabel("Number", { exact: true }).fill("7");
    await expect(page.getByTestId("missing")).toContainText("room and number");
    await page.getByLabel("Number", { exact: true }).fill("");
    await typePasswords(page);
    await Promise.all([page.waitForEvent("download"), page.getByTestId("save-now").click()]);
    await expect(page.getByTestId("missing")).toHaveText("Still missing: the app");
  });

  test("keeps a tablet on the test version if somebody chooses it beside a stable one", async ({ page }) => {
    // What goes into the code, before it is packed.
    await page.addInitScript(() => {
      const made: string[] = ((window as unknown as { made: string[] }).made = []);
      const Original = Blob;
      window.Blob = class extends Original {
        constructor(parts?: BlobPart[], options?: BlobPropertyBag) {
          super(parts, options);
          if (parts?.[0] instanceof Uint8Array) made.push(new TextDecoder().decode(parts[0]));
        }
      };
    });
    const last = () => page.evaluate(() => JSON.parse((window as unknown as { made: string[] }).made.filter((it) => it.includes('"role"')).at(-1)!) as { updates?: string });
    const testing = { ...release, version: "2027.01.01.1719", code: 17190 };
    await page.route("**/apk/releases.json", (route) => route.fulfill({ json: { stable: release, testing, signer: "ab".repeat(32) } }));
    await page.goto("install/?qr");
    await page.getByTestId("files").setInputFiles([ADMIN, NETWORK]);
    await page.getByTestId("key-none").click();
    await page.getByTestId("make").click();
    await expect(page.getByTestId("qr")).toBeVisible();
    expect((await last()).updates).toBeUndefined();
    await page.getByLabel("Version").selectOption("testing");
    await expect(page.getByTestId("qr")).toHaveCount(0); // it was for the other app
    await page.getByTestId("make").click();
    await expect(page.getByTestId("qr")).toBeVisible();
    expect((await last()).updates).toBe("testing");
  });

  test("for one tablet after the other: open, never on paper, away after a while", async ({ page, baseURL }) => {
    await releases(page);
    const seen = watch(page);
    await page.clock.install();
    await page.goto("install/?qr");
    await page.getByTestId("files").setInputFiles([ADMIN, NETWORK, file("device.json", { version: 1, room: "R7", number: "09", role: "teacher" })]);
    await page.getByTestId("key-none").click();
    await expect(page.getByTestId("qr-for")).toHaveText("For one tablet");
    await expect(page.locator("ol").filter({ hasText: "Scan the QR code" })).not.toContainText("remote control");
    await expect(page.locator("details").filter({ hasText: "Add the extras" })).toContainText("without a new setup");
    await page.getByTestId("make").click();
    await expect(page.getByTestId("qr-name")).toHaveText("r7-09");
    await expect(page.getByTestId("next-code")).toBeFocused();
    await expect(page.getByTestId("open-warning")).toContainText("like a password");
    await expect(page.getByTestId("print")).toHaveCount(0);
    await expect(page.getByTestId("toggle-code")).toHaveCount(0);
    await page.emulateMedia({ media: "print" });
    await expect(page.getByTestId("qr")).toBeHidden();
    await page.emulateMedia({ media: "screen" });
    const picture = () => page.getByTestId("qr").locator("path").getAttribute("d");
    const first = await picture();
    // Enter goes on. (The picture for the printer took the focus away.)
    await page.getByTestId("next-code").focus();
    await page.keyboard.press("Enter");
    await expect(page.getByTestId("qr-name")).toHaveText("r7-10");
    await expect(page.getByLabel("Number", { exact: true })).toHaveValue("10");
    expect(await picture()).not.toBe(first);
    await expect(page.getByTestId("next-code")).toBeFocused();
    await page.evaluate(() => window.dispatchEvent(new Event("blur")));
    await expect(page.getByTestId("qr")).toHaveCount(0);
    await page.getByTestId("show-again").click();
    await expect(page.getByTestId("qr")).toBeVisible();
    await page.clock.runFor(3 * 60_000 + 100);
    await expect(page.getByTestId("qr")).toHaveCount(0);
    expect(await page.content()).not.toContain("example-secret");
    expect(seen.console).toEqual([]);
    expect(seen.requests.filter((it) => !it.startsWith(baseURL!))).toEqual([]);
  });

  test("for the whole school: with a setup code that never stands beside it", async ({ page }) => {
    await releases(page);
    await page.goto("install/?qr");
    await page.getByTestId("files").setInputFiles([ADMIN, NETWORK]);
    await page.getByTestId("key-none").click();
    await expect(page.getByTestId("qr-for")).toHaveText("For the whole school");
    await expect(page.getByTestId("protect").getByRole("checkbox")).toBeChecked();
    await page.getByTestId("make").click();
    await expect(page.getByTestId("qr")).toBeVisible();
    await expect(page.getByTestId("code")).toHaveCount(0);
    await expect(page.getByText("“School” can be read")).toBeVisible();
    await page.evaluate(() => window.dispatchEvent(new Event("blur")));
    await expect(page.getByTestId("qr")).toBeVisible();
    await page.emulateMedia({ media: "print" });
    await expect(page.getByTestId("qr")).toBeVisible();
    await expect(page.getByLabel("Room", { exact: true })).toBeHidden();
    await page.emulateMedia({ media: "screen" });
    await page.getByTestId("toggle-code").click();
    await expect(page.getByTestId("code")).toHaveText(/^[0-9A-Z]{5}-[0-9A-Z]{5}$/);
    await expect(page.getByTestId("qr")).toHaveCount(0);
    await page.getByLabel("Room", { exact: true }).fill("r8");
    await expect(page.getByTestId("make")).toBeVisible();
    // Open only if somebody wants it, and never with a short password.
    await page.getByTestId("protect").getByRole("checkbox").uncheck();
    await expect(page.getByTestId("make")).toBeEnabled();
    await typePasswords(page, "short");
    await expect(page.getByTestId("make")).toBeDisabled();
  });

  test("leaves the wallpaper out, and says when the settings are too large", async ({ page }) => {
    await releases(page, "testing");
    await page.goto("install/?qr");
    await page.getByTestId("files").setInputFiles([ADMIN, file("desktop.json", { version: 1, wallpaper: "a.png" }),
      { name: "a.png", mimeType: "image/png", buffer: Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]) }]);
    await page.getByTestId("key-none").click();
    await page.getByTestId("make").click();
    await expect(page.getByText("Your wallpaper is too large for a QR code.")).toBeVisible();
    const bookmarks = Array.from({ length: 80 }, () => ({ title: crypto.randomUUID(), url: `https://example.org/${crypto.randomUUID()}` }));
    await page.getByTestId("files").setInputFiles(file("desktop.json", { version: 1, bookmarks }));
    await page.getByTestId("make").click();
    await expect(page.getByTestId("too-large")).toBeVisible();
  });
});

test.describe("without the demo", () => {
  test("goes on with an earlier list", async ({ page }) => {
    await page.goto("de/install/?cable");
    const csv = (body: string) => ({ name: "inventory.csv", mimeType: "text/csv", buffer: Buffer.from(body) });
    await page.getByTestId("inventory").setInputFiles(csv("something else"));
    await expect(page.getByText("Das ist keine Liste dieser Seite.")).toBeVisible();
    await page.getByTestId("inventory").setInputFiles(csv(
      '\ufeff"Name";"Modell";"Seriennummer";"Version";"Datum"\r\n"r1-01";"Tab";"S1";"1.0";"2026-12-27 09:05"\r\n'));
    await expect(page.getByRole("cell", { name: "r1-01" })).toBeVisible();
    await page.getByLabel("Raum").fill("r1");
    await page.getByLabel("Nummer", { exact: true }).fill("01");
    await expect(page.getByText("r1-01 heißt schon ein anderes Tablet.")).toBeVisible();
  });

  test("explains a browser without USB", async ({ page }) => {
    await withoutUsb(page);
    await page.goto("install/?cable");
    await expect(page.getByTestId("unsupported")).toContainText("Chrome or Edge");
    await expect(page.getByTestId("connect")).toBeDisabled();
  });

  test("says that the app is missing, and takes one from a developer", async ({ page }) => {
    await page.goto("install/?cable");
    await expect(page.getByTestId("no-app")).toBeVisible();
    await expect(page.getByTestId("apk")).toHaveCount(0);
    await page.goto("install/?apk");
    await page.getByTestId("apk").setInputFiles({ name: "a.apk", mimeType: "", buffer: Buffer.from("<html>") });
    await expect(page.getByText("This is not an APK file.")).toBeVisible();
    await page.getByTestId("apk").setInputFiles({ name: "a.apk", mimeType: "", buffer: Buffer.from([0x50, 0x4b, 3, 4, 0]) });
    await expect(page.getByText("a.apk")).toBeVisible();
    await expect(page.getByTestId("missing")).not.toContainText("the app");
  });

  test("offers the released channels", async ({ page }) => {
    const release = { version: "1.0.0", code: 1, file: "guppy-1.0.0.apk", size: 5, sha256: "0".repeat(64) };
    await page.route("**/apk/releases.json", (route) => route.fulfill({ json: { stable: release, testing: { ...release, version: "1.1.0" } } }));
    await page.goto("de/install/?cable");
    await expect(page.getByLabel("Version")).toHaveValue("stable");
    await expect(page.getByLabel("Version").locator("option")).toHaveText(["1.0.0 (stable)", "1.1.0 (testing)"]);
    await expect(page.getByTestId("channel")).toHaveCount(0);
    await page.getByLabel("Version").selectOption("testing");
    await expect(page.getByTestId("channel")).toContainText("Testversion");
  });

  test("says what the test version is as long as there is no other", async ({ page }) => {
    const testing = { version: "2027.01.01.1713", code: 17130, file: "guppy-2027.01.01.1713.apk", size: 5, sha256: "0".repeat(64), source: "a" };
    await page.route("**/apk/releases.json", (route) => route.fulfill({ json: { testing, signer: "ab".repeat(32) } }));
    await page.goto("install/?cable");
    await expect(page.getByTestId("channel")).toContainText("as soon as the automatic tests have passed");
    await expect(page.getByTestId("missing")).not.toContainText("the app");
  });

  test("says when nobody chose a tablet, or USB fails", async ({ page }) => {
    await page.addInitScript(() => {
      const answers: (() => never)[] = [
        () => { throw new DOMException("none", "NotFoundError"); },
        () => { throw new DOMException("no", "SecurityError"); },
      ];
      Object.defineProperty(Navigator.prototype, "usb", {
        value: { requestDevice: async () => answers.shift()!(), getDevices: async () => [], addEventListener: () => undefined },
      });
    });
    await page.goto("install/?cable");
    await page.getByTestId("connect").click();
    await expect(page.getByTestId("connect")).toBeEnabled();
    await expect(page.getByTestId("connection-problem")).toHaveCount(0);
    await page.getByTestId("connect").click();
    await expect(page.getByTestId("connection-problem")).toContainText("does not give access");
  });
});

test("websites: the page writes android.json", async ({ page }) => {
  const seen = watch(page);
  await page.goto("websites/");
  await page.getByTestId("files").setInputFiles([
    file("desktop.json", { version: 1, bookmarks: [{ title: "ANTON", url: "https://anton.app/" }] }),
    file("android.json", { version: 1, factory_reset_accounts: [], kiosk: { enabled: true, packages: [], web_apps: ["https://anton.app/"] } }),
  ]);
  await expect(page.getByTestId("site")).toHaveCount(1);
  await page.getByLabel("Also allowed").fill("https://login.example.org/start");
  const [download] = await Promise.all([page.waitForEvent("download"), page.getByTestId("save").click()]);
  expect(download.suggestedFilename()).toBe("android.json");
  expect(JSON.parse(await readFile(await download.path(), "utf8"))).toEqual({
    version: 1,
    factory_reset_accounts: [],
    web_apps: [{ url: "https://anton.app/", hosts: ["login.example.org"] }],
    // Set on the page for the start screen, and left alone here.
    kiosk: { enabled: true, packages: [], web_apps: ["https://anton.app/"] },
  });
  await page.getByTestId("add").click();
  await expect(page.getByRole("alert")).toContainText("is not an http:// or https:// address");
  await expect(page.getByTestId("save")).toBeDisabled();
  expect(seen.console).toEqual([]);
});
