import AxeBuilder from "@axe-core/playwright";
import { expect, type Page, test } from "@playwright/test";

/* axe finds missing names, wrong roles and weak contrast. What it cannot judge (order of the keyboard, what is
   read out) is tested below. */

const release = { version: "1.0.0", file: "guppy-1.0.0.apk", size: 5, sha256: "0".repeat(64) };
const json = (name: string, data: unknown) => ({ name, mimeType: "application/json", buffer: Buffer.from(JSON.stringify(data)) });
const ADMIN = json("admin.json", { version: 1, password: "example-secret" });
const NETWORK = json("network.json", { version: 1, wifi: { ssid: "School", password: "example-wifi" } });

const APPS = json("android.json", {
  version: 1, apps: ["org.geogebra.android", "org.geogebra.android.calculator.suite", "org.krita"].map((it) => ({ package: it, source: "fdroid" })),
});

const setUp = async (page: Page) => {
  await page.getByTestId("connect").click();
  await page.getByTestId("start").click();
};

const states: { name: string; path: string; act?: (page: Page) => Promise<unknown> }[] = [
  { name: "start page", path: "de/" },
  { name: "installer", path: "install/" },
  { name: "installer, problem in a file", path: "de/install/?demo&delay=5", act: async (page) => {
    await page.getByTestId("files").setInputFiles([json("network.json", { version: 2 }), json("rooms.json", {})]);
    await page.getByLabel("Raum").fill("r 7");
  } },
  ...["apps", "desktop", "layout", "netdrives", "classroom", "server"].map((topic) => ({ name: `installer, ${topic}`, path: "de/install/", act: async (page: Page) => {
    await page.getByTestId(`topic-${topic}`).getByRole("button").first().click();
    for (const add of ["add-app", "add-bookmark", "add-service", "make-key"]) if (await page.getByTestId(add).count()) await page.getByTestId(add).click();
    await page.waitForTimeout(200);
  } })),
  { name: "installer, running", path: "install/?demo&delay=400", act: async (page) => {
    await setUp(page);
    await expect(page.getByTestId("step-install")).toHaveAttribute("data-state", "running");
  } },
  { name: "installer, failed", path: "de/install/?demo&delay=5", act: async (page) => {
    await page.locator("select").selectOption("account");
    await setUp(page);
    await expect(page.getByTestId("failure")).toBeVisible();
  } },
  { name: "installer, rights to add", path: "de/install/?demo&delay=5", act: async (page) => {
    await page.locator("select").selectOption("rights");
    await page.getByTestId("connect").click();
    await expect(page.getByTestId("rights")).toBeVisible();
  } },
  { name: "installer, done", path: "install/?demo&delay=5", act: async (page) => {
    await setUp(page);
    await expect(page.getByTestId("done")).toBeVisible({ timeout: 15_000 });
  } },
  { name: "start screen, empty", path: "de/start-screen/" },
  { name: "start screen, a proposal", path: "start-screen/", act: async (page) => {
    await page.getByTestId("files").setInputFiles([APPS]);
    await page.getByTestId("suggest").click();
    await expect(page.getByTestId("proposal")).toBeVisible();
  } },
  { name: "start screen, the arrangement of a tablet", path: "de/start-screen/", act: async (page) => {
    await page.getByTestId("files").setInputFiles([APPS]);
    await page.getByTestId("take-file").setInputFiles([json("guppy-startseite.json", { version: 1, home: { pages: [["org.krita", "com.android.camera2"]], all_apps: false } })]);
    await expect(page.getByTestId("strangers")).toBeVisible();
  } },
  { name: "start screen, a folder and a set open", path: "de/start-screen/", act: async (page) => {
    await page.getByTestId("files").setInputFiles([APPS]);
    await page.getByTestId("suggest").click();
    await page.getByTestId("accept").click();
    await page.getByTestId("grid").getByRole("button", { name: /Mathe/ }).click();
    await page.getByTestId("folder").getByRole("button", { name: /Graphing/ }).click();
    await page.getByTestId("new-set").click();
  } },
  { name: "QR code, no release", path: "de/qr/" },
  { name: "websites", path: "de/websites/", act: async (page) => {
    await page.getByTestId("files").setInputFiles([json("desktop.json", { version: 1, bookmarks: [{ title: "ANTON", url: "https://anton.app/" }] })]);
    await page.getByTestId("add").click();
    await expect(page.getByRole("alert")).toBeVisible();
  } },
  { name: "QR code, made", path: "qr/", act: async (page) => {
    await page.getByLabel("Room", { exact: true }).fill("r7");
    await page.getByTestId("files").setInputFiles([ADMIN, NETWORK]);
    await page.getByTestId("make").click();
    await expect(page.getByTestId("qr")).toBeVisible();
  } },
];

for (const colorScheme of ["light", "dark"] as const) {
  test.describe(colorScheme, () => {
    test.use({ colorScheme, contextOptions: { reducedMotion: "reduce" } });
    for (const { name, path, act } of states) {
      test(name, async ({ page }) => {
        if (path === "qr/") {
          await page.route("**/apk/releases.json", (route) => route.fulfill({ json: { stable: release, signer: "ab".repeat(32) } }));
        }
        await page.goto(path);
        await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
        await act?.(page);
        const { violations } = await new AxeBuilder({ page }).analyze();
        expect(violations.map((it) => `${it.id}: ${it.nodes.map((node) => node.target.join(" ") + " " + (node.any[0]?.message ?? "")).join(" | ")}`)).toEqual([]);
      });
    }
  });
}

test("the installer works with the keyboard alone", async ({ page }) => {
  await page.goto("install/?demo&delay=5");
  await expect(page.getByTestId("device-name")).toHaveText("r204-01");
  await page.keyboard.press("Tab");
  await expect(page.getByRole("link", { name: "Skip to content" })).toBeFocused();
  await page.keyboard.press("Enter");
  for (let presses = 0; presses < 30 && !(await page.getByTestId("connect").evaluate((it) => it === document.activeElement)); presses++) {
    await page.keyboard.press("Tab");
  }
  // Every button gives way to the next one, and the focus goes along.
  await expect(page.getByTestId("connect")).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("start")).toBeFocused();
  await expect(page.getByTestId("message")).toHaveText("Connected: Samsung SM-X210");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("next")).toBeFocused({ timeout: 15_000 });
  await expect(page.getByTestId("message")).toContainText("r204-01 is set up.");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("connect")).toBeFocused();
});

test("the focus stays near a removed file and goes to the new setup code", async ({ page }) => {
  await page.route("**/apk/releases.json", (route) => route.fulfill({ json: { stable: release, signer: "ab".repeat(32) } }));
  await page.goto("qr/");
  await page.getByLabel("Room", { exact: true }).fill("r7");
  await page.getByTestId("files").setInputFiles([ADMIN, NETWORK]);
  await expect(page.getByTestId("summary")).toHaveText("admin.json: in order. network.json: in order");
  await page.getByRole("button", { name: "Remove network.json" }).press("Enter");
  await expect(page.getByRole("button", { name: "Choose files" })).toBeFocused();
  await page.getByTestId("make").press("Enter");
  await expect(page.locator(":focus")).toContainText(/Setup code\s*[0-9A-Z]{5}-/);
});
