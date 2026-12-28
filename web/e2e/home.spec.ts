import { expect, type Page, test } from "@playwright/test";
import { HOME_PICTURES } from "../src/home/names";
import de from "../src/i18n/de";
import en from "../src/i18n/en";

const names = Object.values(HOME_PICTURES).flat();
const inLightbox = (page: Page, name: (typeof names)[number], texts: typeof de = de) => expect(page.getByTestId("lightbox").getByAltText(texts.home.pictures[name].alt, { exact: true })).toBeVisible();

for (const [device, viewport] of [["phone", { width: 360, height: 760 }], ["desktop", { width: 1280, height: 900 }]] as const) {
  test.describe(device, () => {
    test.use({ viewport });

    // The font comes late, as on a slow line: after the page has given up waiting for it.
    for (const late of [0, 2500]) test(`the home page shows every picture, in both languages, and nothing jumps, font ${late} ms late`, async ({ page }) => {
      await page.route("**/*.woff2", async (route) => {
        await new Promise((resolve) => setTimeout(resolve, late));
        await route.continue();
      });
      await page.addInitScript(() => {
        const seen = window as unknown as { shifts: number };
        seen.shifts = 0;
        new PerformanceObserver((list) => {
          for (const it of list.getEntries()) seen.shifts += (it as unknown as { value: number }).value;
        }).observe({ type: "layout-shift", buffered: true });
      });
      for (const [path, texts] of [["", en], ["de/", de]] as const) {
        await page.goto(path);
        await page.waitForTimeout(late && 3000);
        for (const name of names) {
          const picture = page.locator("main").getByAltText(texts.home.pictures[name].alt, { exact: true });
          await picture.scrollIntoViewIfNeeded();
          await expect.poll(() => picture.evaluate((it: HTMLImageElement) => it.complete && it.naturalWidth > 0), name).toBe(true);
        }
        expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(viewport.width);
        expect(await page.evaluate(() => (window as unknown as { shifts: number }).shifts)).toBeLessThan(0.005);
      }
    });

    test("a picture opens large, leads to its neighbours, and closes", async ({ page }) => {
      await page.goto("de/");
      const lock = page.locator("[data-shot=lock]");
      await lock.click();
      await inLightbox(page, "lock");
      await page.keyboard.press("ArrowRight");
      await inLightbox(page, "classroom-shown-window");
      await page.getByRole("button", { name: "Voriges Bild" }).click();
      await page.getByRole("button", { name: "Voriges Bild" }).click();
      await inLightbox(page, "teacher-overview");
      const box = (await page.getByTestId("lightbox").boundingBox())!;
      expect(box.x >= 0 && box.y >= 0 && box.x + box.width <= viewport.width && box.y + box.height <= viewport.height, JSON.stringify(box)).toBe(true);
      await page.keyboard.press("Escape");
      await expect(page.getByTestId("lightbox")).toBeHidden();
      await expect(lock).toBeFocused();
      await lock.click();
      await page.getByRole("button", { name: "Schließen" }).click();
      await expect(page.getByTestId("lightbox")).toBeHidden();
    });
  });
}

test("from the last picture on to the first, and back", async ({ page }) => {
  await page.goto("");
  await page.locator(`[data-shot=${names.at(-1)}]`).click();
  await page.keyboard.press("ArrowRight");
  await inLightbox(page, names[0]!, en);
  await page.keyboard.press("ArrowLeft");
  await inLightbox(page, names.at(-1)!, en);
});

test.describe("dark", () => {
  test.use({ colorScheme: "dark" });
  test("the pictures are dark as well, where there is a dark one", async ({ page }) => {
    await page.goto("de/");
    const current = (name: string) => page.locator(`[data-shot=${name}] img`).evaluate((it: HTMLImageElement) => it.currentSrc);
    await page.locator("[data-shot=teacher-overview]").scrollIntoViewIfNeeded();
    await expect.poll(() => current("teacher-overview")).toContain("teacher-overview-dark-");
  });
});
