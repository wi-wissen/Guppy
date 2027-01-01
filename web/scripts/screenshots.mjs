/* Pictures of the built pages for docs/screenshots/web. Needs "npm run build" before. */
import { mkdir, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { chromium } from "@playwright/test";
import { preview } from "vite";

const root = fileURLToPath(new URL("..", import.meta.url));
const target = fileURLToPath(new URL("../../docs/screenshots/web/", import.meta.url));
const base = "http://127.0.0.1:4174/";
const PHONE = { viewport: { width: 390, height: 844 } };

const connect = (page) => page.getByTestId("connect").click();
const start = (page) => page.getByTestId("start").click();
const loadApps = async (page) => {
  const apps = ["org.geogebra.android", "org.geogebra.android.calculator.suite", "de.rwth_aachen.phyphox", "com.noctuasoftware.stellarium_free",
    "com.solocode.anton", "org.krita", "org.catrobat.paintroid", "org.scratch", "org.scratchjr.android", "org.videolan.vlc"];
  await page.getByTestId("files").setInputFiles([
    ["android.json", { version: 1, apps: apps.map((it) => ({ package: it, source: "fdroid" })), home: { dock: ["com.brave.browser", "https://moodle.example.org"] },
      app_sets: [{ name: "Klassenarbeit", items: ["org.geogebra.android", "org.krita"] }] }],
    ["desktop.json", { version: 1, bookmarks: [{ title: "Moodle", url: "https://moodle.example.org" }, { title: "Vertretungsplan", url: "https://plan.example.org" }] }],
  ].map(([name, data]) => ({ name, mimeType: "application/json", buffer: Buffer.from(JSON.stringify(data)) })));
  await page.getByTestId("suggest").click();
  await page.getByTestId("accept").click();
};
/** The basics are typed in, and the school has changed its list of apps. */
const enterBasics = async (page, { room = "r204", number = "01" } = {}) => {
  for (const [id, text] of [["password", "ein-langes-passwort"], ["password-again", "ein-langes-passwort"], ["mainPassword", "ein-anderes-fuer-den-tresor"], ["mainPassword-again", "ein-anderes-fuer-den-tresor"], ["room", room], ["number", number], ["ssid", "Schule"], ["wifi-password", "beispiel-wlan"]]) {
    await page.locator(`#${id}`).fill(text);
  }
};
const enterApps = async (page) => {
  await enterBasics(page);
  await page.getByTestId("topic-apps").getByRole("button").first().click();
  await page.getByTestId("standard-music").getByRole("checkbox").uncheck();
  await page.getByTestId("add-app").click();
  await page.locator("#app-0").fill("org.krita");
  await page.getByTestId("save-first").waitFor();
};
/** The part of the installer that the documentation shows, as a picture of its own. */
const SETUP = "section[aria-labelledby=setup-title]";
const GUIDES = { "qr-tablet": ["guide-qr", SETUP] };
/** From the name of the next tablet to the second row. */
const twoRows = async (page) => {
  const from = await page.getByTestId("next-name").boundingBox();
  const to = await page.getByTestId("station-row").nth(1).boundingBox();
  return { x: from.x - 10, y: from.y - 10, width: from.width + 20, height: to.y + to.height - from.y + 20 };
};
const shots = [
  { name: "start", path: "de/" },
  { name: "start-dark", path: "de/", options: { colorScheme: "dark" }, visible: true },
  { name: "start-phone", path: "de/", options: PHONE },
  { name: "ways", path: "de/install/" },
  { name: "ways-phone", path: "de/install/", options: PHONE },
  { name: "ways-dark", path: "install/", options: { colorScheme: "dark" } },
  { name: "installer", path: "de/install/?cable", preview: true },
  { name: "installer-phone", path: "de/install/?cable", options: PHONE, preview: true },
  { name: "installer-apps", path: "de/install/?cable", preview: true, act: enterApps },
  { name: "installer-apps-phone", path: "de/install/?cable", options: PHONE, preview: true, act: enterApps },
  { name: "installer-running", path: "de/install/?demo", async act(page) {
    await connect(page);
    await start(page);
    await page.locator('[data-testid=step-install][data-state=running] progress').waitFor();
    await page.waitForTimeout(400);
  } },
  { name: "installer-done", path: "de/install/?demo&delay=5", async act(page) {
    await connect(page);
    await start(page);
    await page.getByTestId("done").waitFor();
  } },
  { name: "installer-problem-phone", path: "de/install/?demo&delay=5", options: PHONE, async act(page) {
    await page.locator("select").selectOption("account");
    await connect(page);
    await start(page);
    await page.getByTestId("failure").waitFor();
  } },
  ...[["station", {}], ["station-phone", PHONE], ["guide-many", { deviceScaleFactor: 1.5 }]].map(([name, options]) => ({
    name, path: "de/install/?demo&delay=60", options, clip: name === "guide-many" ? twoRows : undefined, async act(page) {
    await page.locator("select").selectOption("account");
    await page.getByTestId("many").getByRole("checkbox").check();
    await page.getByTestId("station-start").click();
    const failed = page.locator("[data-testid=station-row][data-state=failed]");
    await failed.nth(2).waitFor();
    await failed.first().getByRole("button", { name: "Erneut versuchen" }).click();
    await page.locator("[data-testid=station-row][data-state=done]").waitFor();
    await failed.first().getByRole("button", { name: "Erneut versuchen" }).click();
    await page.waitForTimeout(500);
    await page.getByTestId("station-add").click();
    await page.locator("[data-testid=station-row][data-state=approval]").waitFor();
  } })),
  ...["", "cable", "many", "apps", "bookmarks"].flatMap((slug) => [["", {}], ["-phone", PHONE]].map(([end, options]) => ({
    name: `docs${slug && `-${slug}`}${end}`, path: `de/docs/${slug && `${slug}/`}`, options,
  }))),
  { name: "websites", path: "de/websites/", async act(page) {
    await page.getByTestId("files").setInputFiles([
      ["desktop.json", { version: 1, bookmarks: [{ title: "ANTON", url: "https://anton.app/" }, { title: "Schulwebsite", url: "https://www.schule.example/" }] }],
      ["android.json", { version: 1, web_apps: [{ url: "https://www.schule.example/", hosts: ["login.example.org"] }] }],
    ].map(([name, data]) => ({ name, mimeType: "application/json", buffer: Buffer.from(JSON.stringify(data)) })));
    await page.getByTestId("site").nth(1).waitFor();
  } },
  { name: "start-screen", path: "de/start-screen/", async act(page) {
    await loadApps(page);
    await page.getByTestId("grid").getByRole("button", { name: /Mathe/ }).click();
  } },
  { name: "start-screen-tablet", path: "de/start-screen/", async act(page) {
    await loadApps(page);
    await page.getByTestId("take-file").setInputFiles([{ name: "guppy-startseite.json", mimeType: "application/json", buffer: Buffer.from(JSON.stringify({
      version: 1, home: {
        dock: ["com.brave.browser", "https://moodle.example.org", "org.krita"],
        pages: [["https://plan.example.org", { folder: "Mathe und Natur", items: ["org.geogebra.android", "de.rwth_aachen.phyphox"] }], ["com.solocode.anton", "com.android.deskclock"]],
      },
      names: { "com.android.deskclock": "Uhr" }, not_installed: ["org.videolan.vlc", "org.scratch"],
    })) }]);
    await page.getByTestId("strangers").waitFor();
  } },
  { name: "start-screen-phone", path: "de/start-screen/", options: PHONE, act: loadApps },
  { name: "qr", path: "de/install/?qr", release: true, async act(page) {
    await enterBasics(page, { room: "", number: "" });
    await page.getByTestId("save-now").click();
    await page.getByTestId("make").click();
    await page.getByTestId("qr").waitFor();
  } },
  ...[["qr-tablet", {}], ["qr-tablet-phone", PHONE]].map(([name, options]) => ({ name, path: "de/install/?qr", release: true, options, async act(page) {
    await enterBasics(page);
    await page.getByTestId("save-now").click();
    await page.getByTestId("make").click();
    await page.getByTestId("qr").waitFor();
  } })),
];

const server = await preview({ root, preview: { host: "127.0.0.1", port: 4174, strictPort: true }, logLevel: "error" });
const browser = await chromium.launch({ channel: process.env.GITHUB_ACTIONS ? "chrome" : undefined });
try {
  await mkdir(target, { recursive: true });
  await Promise.all(shots.map(async ({ name, path, options = {}, act, visible, release, preview: isPreview, clip }) => {
    const context = await browser.newContext({ locale: "de-DE", viewport: { width: 1280, height: 860 }, ...options });
    const page = await context.newPage();
    if (release || isPreview) {
      const app = { version: "1.0.0", code: 1, file: "guppy-1.0.0.apk", size: 1, sha256: "0".repeat(64) };
      await page.route("**/apk/releases.json", (route) => route.fulfill({ json: { [isPreview ? "preview" : "stable"]: app, signer: "ab".repeat(32) } }));
    }
    await page.goto(base + path);
    await page.getByRole("heading", { level: 1 }).waitFor();
    await page.evaluate(() => document.fonts.ready);
    await act?.(page);
    if (!visible) {
      // A window as tall as the page: a sticky card would otherwise be caught in the middle of its way.
      const height = await page.evaluate(() => document.documentElement.scrollHeight);
      await page.setViewportSize({ width: page.viewportSize().width, height });
      await page.evaluate(() => scrollTo(0, 0));
      // Pictures wait until somebody scrolls to them.
      await page.evaluate(() => document.querySelectorAll("img[loading=lazy]").forEach((it) => { it.loading = "eager"; }));
      await page.waitForFunction(() => [...document.images].every((it) => it.complete));
    }
    const pictures = [[name, await page.screenshot({ clip: await clip?.(page) })]];
    if (GUIDES[name]) pictures.push([GUIDES[name][0], await page.locator(GUIDES[name][1]).screenshot()]);
    // The browser itself makes a small WebP of it, on an empty page without the site's policy.
    const canvas = await context.newPage();
    const toWebp = (png) => canvas.evaluate(async (data) => {
      const picture = await createImageBitmap(await (await fetch(`data:image/png;base64,${data}`)).blob());
      const surface = new OffscreenCanvas(picture.width, picture.height);
      surface.getContext("2d").drawImage(picture, 0, 0);
      const blob = await surface.convertToBlob({ type: "image/webp", quality: 0.85 });
      return btoa(Array.from(new Uint8Array(await blob.arrayBuffer()), (byte) => String.fromCharCode(byte)).join(""));
    }, png.toString("base64"));
    for (const [file, png] of pictures) await writeFile(`${target}${file}.webp`, Buffer.from(await toWebp(png), "base64"));
    await context.close();
  }));
} finally {
  await browser.close();
  await server.close();
}
