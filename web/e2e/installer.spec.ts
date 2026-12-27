import { readFileSync } from "node:fs";
import { readFile } from "node:fs/promises";
import { expect, type Page, test } from "@playwright/test";

const file = (name: string, data: unknown) => ({
  name, mimeType: "application/json", buffer: Buffer.from(typeof data === "string" ? data : JSON.stringify(data, null, 2)),
});
const ADMIN = file("admin.json", { version: 1, password: "example-secret" });

/** Everything a page asks for, every message and error of its console. */
function watch(page: Page) {
  const seen = { requests: [] as string[], console: [] as string[] };
  page.on("request", (it) => seen.requests.push(it.url()));
  page.on("console", (it) => seen.console.push(it.text()));
  page.on("pageerror", (it) => seen.console.push(String(it)));
  return seen;
}

/** The browser's USB support is taken away or replaced, never asked for real devices. */
const withoutUsb = (page: Page) => page.addInitScript(() => delete (Navigator.prototype as { usb?: unknown }).usb);

test.describe("start page", () => {
  test("has both languages, and links that exist", async ({ page, request, baseURL }) => {
    for (const path of ["", "de/", "install/", "de/install/", "qr/", "de/qr/", "start-screen/", "de/start-screen/", "websites/", "de/websites/"]) {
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
    for (const path of ["de/", "de/install/?demo&delay=5", "de/install/", "de/qr/", "de/start-screen/"]) {
      await page.goto(path);
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
      expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), path).toBeLessThanOrEqual(0);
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
      for (const step of ["check", "install", "owner", "rights", "config", "finish"]) {
        await expect(page.getByTestId(`step-${step}`)).toHaveAttribute("data-state", "done");
      }
      await page.getByTestId("next").click();
      await expect(page.getByTestId("device-name")).toHaveText(next);
    }
    const download = page.waitForEvent("download");
    await page.getByRole("button", { name: "inventory.csv" }).click();
    const saved = await download;
    expect(saved.suggestedFilename()).toBe("inventory.csv");
    const lines = (await readFile(await saved.path(), "utf8")).trim().split("\r\n");
    expect(lines).toHaveLength(3);
    expect(lines[2]).toMatch(/^"r204-02","Samsung SM-X210","R52DEMO0002","0\.1\.0","\d{4}-\d\d-\d\d \d\d:\d\d"$/);
    expect(seen.console).toEqual([]);
  });

  test("does not call a tablet done that waits for a switch, and the next one is not affected", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.locator("select").selectOption("switch");
    await page.getByTestId("connect").click();
    await page.getByTestId("start").click();
    const done = page.getByTestId("done");
    await expect(done).toContainText("r204-01: go on at the tablet.", { timeout: 15_000 });
    await expect(done).toContainText("Turn on there: remote control.");
    await expect(done).not.toContainText("is set up");
    await expect(page.getByTestId("message")).toContainText("Not finished yet");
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

test.describe("configuration", () => {
  test("names the line of a problem, and takes the corrected file", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.getByTestId("files").setInputFiles(file("network.json", '{\n  "version": 1,\n  "wifi": { "ssid": "School",\n    "password": "short" }\n}\n'));
    const row = page.getByTestId("file-network.json");
    await expect(row).toContainText("1 problem");
    await expect(row).toContainText("Line 4: a WPA Wi-Fi password has 8 to 63 characters");
    await page.getByTestId("connect").click();
    await expect(page.getByTestId("missing")).toContainText("a complete configuration");
    await expect(page.getByTestId("start")).toBeDisabled();
    await page.getByTestId("files").setInputFiles(file("network.json", { version: 1, wifi: { ssid: "School", password: "long enough" } }));
    await expect(row).toContainText("in order");
    await expect(page.getByTestId("start")).toBeEnabled();
    await row.getByRole("button", { name: "Remove network.json" }).click();
    await expect(row).toHaveCount(0);
    await page.getByTestId("file-admin.json").getByRole("button").click();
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
    await expect(page.getByTestId("file-netdrives.json")).toContainText("in order");
  });

  test("needs the picture desktop.json names", async ({ page }) => {
    await page.goto("install/?demo&delay=5");
    await page.getByTestId("files").setInputFiles(file("desktop.json", { version: 1, wallpaper: "school.png" }));
    await expect(page.getByTestId("file-desktop.json")).toContainText('the picture "school.png" is not next to desktop.json');
    await page.getByTestId("files").setInputFiles({
      name: "school.png", mimeType: "image/png", buffer: Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    });
    await expect(page.getByTestId("file-desktop.json")).toContainText("in order");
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

test.describe("QR code", () => {
  const release = { version: "1.0.0", file: "guppy-1.0.0.apk", size: 5, sha256: "0".repeat(64) };
  const NETWORK = file("network.json", { version: 1, wifi: { ssid: "School", password: "example-wifi" } });

  test("needs a release", async ({ page }) => {
    await page.goto("qr/");
    await expect(page.getByTestId("no-release")).toBeVisible();
    await expect(page.getByTestId("make")).toBeDisabled();
  });

  test("is made of the files, and gone after a change", async ({ page, baseURL }) => {
    await page.route("**/apk/releases.json", (route) => route.fulfill({ json: { stable: release, signer: "ab".repeat(32) } }));
    const seen = watch(page);
    await page.goto("qr/");
    await page.getByTestId("files").setInputFiles([ADMIN, NETWORK, file("device.json", { version: 1, room: "R7", number: "1", role: "teacher" })]);
    await expect(page.getByLabel("Room", { exact: true })).toHaveValue("r7");
    await expect(page.getByRole("radio", { name: /Teacher tablet/ })).toBeChecked();
    await page.getByTestId("make").click();
    await expect(page.getByTestId("qr")).toBeVisible();
    await expect(page.getByTestId("code")).toHaveText(/^[0-9A-Z]{5}-[0-9A-Z]{5}$/);
    await expect(page.getByText("“School” can be read")).toBeVisible();
    // What is printed holds the QR code, but not the setup code that opens it.
    await page.emulateMedia({ media: "print" });
    await expect(page.getByTestId("qr")).toBeVisible();
    await expect(page.getByTestId("code")).toBeHidden();
    await page.emulateMedia({ media: "screen" });
    expect(await page.content()).not.toContain("example-secret");
    expect(seen.console).toEqual([]);
    expect(seen.requests.filter((it) => !it.startsWith(baseURL!))).toEqual([]);
    await page.getByLabel("Room", { exact: true }).fill("r8");
    await expect(page.getByTestId("qr")).toHaveCount(0);
  });

  test("says when the configuration is too large, or names a picture", async ({ page }) => {
    await page.route("**/apk/releases.json", (route) => route.fulfill({ json: { testing: release, signer: "ab".repeat(32) } }));
    await page.goto("qr/");
    await page.getByLabel("Room", { exact: true }).fill("r7");
    await page.getByTestId("files").setInputFiles([ADMIN, file("desktop.json", { version: 1, wallpaper: "a.png" })]);
    await expect(page.getByTestId("file-desktop.json")).toContainText("too large for a QR code");
    await expect(page.getByTestId("make")).toBeDisabled();
    const bookmarks = Array.from({ length: 80 }, () => ({ title: crypto.randomUUID(), url: `https://example.org/${crypto.randomUUID()}` }));
    await page.getByTestId("files").setInputFiles(file("desktop.json", { version: 1, bookmarks }));
    await page.getByTestId("make").click();
    await expect(page.getByTestId("too-large")).toBeVisible();
  });
});

test.describe("without the demo", () => {
  test("goes on with an earlier list", async ({ page }) => {
    await page.goto("de/install/");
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
    await page.goto("install/");
    await expect(page.getByTestId("unsupported")).toContainText("Chrome or Edge");
    await expect(page.getByTestId("connect")).toBeDisabled();
  });

  for (const path of ["install/", "de/install/"]) {
    test(`offers an example of android.json that it accepts: ${path}`, async ({ page }) => {
      await page.goto(path);
      const [download] = await Promise.all([page.waitForEvent("download"), page.getByRole("link", { name: "android.json" }).click()]);
      expect(download.suggestedFilename()).toBe("android.json");
      await page.getByTestId("files").setInputFiles({
        name: "android.json", mimeType: "application/json", buffer: readFileSync(await download.path()),
      });
      await expect(page.getByTestId("file-android.json")).toContainText(path === "install/" ? "in order" : "in Ordnung");
    });
  }

  test("offers the own APK as long as there is no release", async ({ page }) => {
    await page.goto("install/");
    await page.getByTestId("apk").setInputFiles({ name: "a.apk", mimeType: "", buffer: Buffer.from("<html>") });
    await expect(page.getByText("This is not an APK file.")).toBeVisible();
    await page.getByTestId("apk").setInputFiles({ name: "a.apk", mimeType: "", buffer: Buffer.from([0x50, 0x4b, 3, 4, 0]) });
    await expect(page.getByText("a.apk")).toBeVisible();
    await expect(page.getByTestId("missing")).not.toContainText("the app");
  });

  test("offers the released channels", async ({ page }) => {
    const release = { version: "1.0.0", file: "guppy-1.0.0.apk", size: 5, sha256: "0".repeat(64) };
    await page.route("**/apk/releases.json", (route) => route.fulfill({ json: { stable: release, testing: { ...release, version: "1.1.0" } } }));
    await page.goto("de/install/");
    await expect(page.getByLabel("Version")).toHaveValue("stable");
    await expect(page.getByLabel("Version").locator("option")).toHaveText(["1.0.0 (stable)", "1.1.0 (testing)"]);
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
    await page.goto("install/");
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
    file("android.json", { version: 1, factory_reset_accounts: [] }),
  ]);
  await expect(page.getByTestId("site")).toHaveCount(1);
  await page.getByLabel("Also allowed").fill("https://login.example.org/start");
  await page.getByLabel("Part of “Only certain apps”").check();
  await page.getByTestId("kiosk").check();
  const [download] = await Promise.all([page.waitForEvent("download"), page.getByTestId("save").click()]);
  expect(download.suggestedFilename()).toBe("android.json");
  expect(JSON.parse(await readFile(await download.path(), "utf8"))).toEqual({
    version: 1,
    factory_reset_accounts: [],
    web_apps: [{ url: "https://anton.app/", hosts: ["login.example.org"] }],
    kiosk: { enabled: true, packages: [], web_apps: ["https://anton.app/"] },
  });
  await page.getByTestId("add").click();
  await expect(page.getByRole("alert")).toContainText("is not an http:// or https:// address");
  await expect(page.getByTestId("save")).toBeDisabled();
  expect(seen.console).toEqual([]);
});
