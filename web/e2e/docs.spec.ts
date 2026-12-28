import { readFile } from "node:fs/promises";
import { expect, test } from "@playwright/test";
import de from "../src/docs/de";
import en from "../src/docs/en";
import { SLUGS } from "../src/docs/pages";

test("every page is there in both languages, fits on a phone, and asks nobody else", async ({ page }) => {
  test.setTimeout(90_000);
  const wrong: string[] = [];
  page.on("console", (it) => wrong.push(it.text()));
  page.on("pageerror", (it) => wrong.push(String(it)));
  page.on("response", (it) => {
    if (it.status() >= 400) wrong.push(`${it.status()} ${it.url()}`);
  });
  page.on("request", (it) => {
    if (!/^(data|blob):/.test(it.url()) && !["localhost", "127.0.0.1"].includes(new URL(it.url()).hostname)) wrong.push(it.url());
  });
  await page.setViewportSize({ width: 320, height: 640 });
  for (const [start, docs] of [["", en], ["de/", de]] as const) {
    for (const slug of ["", ...SLUGS] as const) {
      await page.goto(`${start}docs/${slug && `${slug}/`}`);
      const { title } = slug ? docs.pages[slug] : docs;
      await expect(page.getByRole("heading", { level: 1 })).toHaveText(title);
      await expect(page).toHaveTitle(`${title} – Guppy`);
      expect(await page.evaluate(() => document.documentElement.scrollWidth), slug).toBeLessThanOrEqual(320);
    }
  }
  expect(wrong).toEqual([]);
});

test("from the start page to the guide, on to the next one and to the other language", async ({ page }) => {
  await page.goto("de/");
  await page.getByRole("link", { name: "Ein Tablet einrichten" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Ein Tablet einrichten");
  await page.getByRole("link", { name: "Weiter:" }).click();
  await expect(page).toHaveURL(/de\/docs\/qr\/$/);
  await page.getByRole("link", { name: "English" }).click();
  await expect(page).toHaveURL(/(?<!de)\/docs\/qr\/$/);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(en.pages.qr.title);
});

test("a topic can be edited on its page and saved as one file", async ({ page }) => {
  await page.goto("docs/apps/");
  await page.getByTestId("standard-music").getByRole("checkbox").uncheck();
  await page.getByTestId("themed").getByRole("checkbox").check();
  const [download] = await Promise.all([page.waitForEvent("download"), page.getByTestId("save-file").click()]);
  expect(download.suggestedFilename()).toBe("android.json");
  expect(JSON.parse(await readFile(await download.path(), "utf8"))).toEqual({ version: 1, themed_icons: true, remove: ["music"] });
});
