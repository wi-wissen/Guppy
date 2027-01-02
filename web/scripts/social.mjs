/* The pictures that previews of links show, one for each language: public/social-de.jpg and public/social-en.jpg. */
import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { chromium } from "@playwright/test";
import de from "../src/i18n/de.ts";
import en from "../src/i18n/en.ts";

const data = async (path, type) => `data:${type};base64,${(await readFile(new URL(path, import.meta.url))).toString("base64")}`;
const font = await data("../src/fonts/google-sans-flex-latin-rond-normal.woff2", "font/woff2");
const mark = await data("../src/assets/mark-dark.svg", "image/svg+xml");
const screen = await data("../../docs/screenshots/app/start.webp", "image/webp");
const LINES = { de: "Android-Tablets für die Schule. Nach jedem Neustart wieder aufgeräumt.", en: "Android tablets for schools. Tidy again after every restart." };

const html = (lang, [first, before, word, after]) => `<!DOCTYPE html><html lang="${lang}"><meta charset="utf-8"><style>
  @font-face { font-family: Flex; src: url(${font}); font-weight: 1 1000; }
  * { box-sizing: border-box; margin: 0; }
  body { width: 1200px; height: 630px; overflow: hidden; position: relative; background: #1b2b4b; color: #f2f4f8; font-family: Flex; }
  .text { position: absolute; left: 64px; top: 0; width: 540px; height: 630px; display: flex; flex-direction: column; justify-content: center; }
  .name { display: flex; align-items: center; gap: 18px; font-size: 44px; font-weight: 700; margin-bottom: 40px; }
  .name img { width: 76px; }
  h1 { font-size: 80px; line-height: 1.05; font-weight: 800; letter-spacing: -0.025em; white-space: nowrap; margin-bottom: 32px; }
  em { font-style: normal; color: #ffb000; }
  p { font-size: 31px; line-height: 1.35; color: #ccd3e1; text-wrap: balance; }
  .tablet { position: absolute; left: 640px; top: 75px; width: 768px; height: 480px; padding: 16px; box-sizing: content-box; margin-top: -16px;
    border-radius: 40px; background: #000; box-shadow: 0 0 0 3px #ffffff33, 0 30px 60px #0006; }
  .tablet img { display: block; width: 768px; height: 480px; border-radius: 24px; }
</style><div class="text"><div class="name"><img src="${mark}" alt="">Guppy</div><h1>${first}<br>${before}<em>${word}</em>${after}</h1><p>${LINES[lang]}</p></div>
<div class="tablet"><img src="${screen}" alt=""></div></html>`;

const browser = await chromium.launch();
try {
  const page = await browser.newPage({ viewport: { width: 1200, height: 630 } });
  for (const [lang, texts] of Object.entries({ de, en })) {
    await page.setContent(html(lang, texts.home.title));
    await page.evaluate(() => Promise.all([document.fonts.ready, ...[...document.images].map((it) => it.decode())]));
    await page.screenshot({ path: fileURLToPath(new URL(`../public/social-${lang}.jpg`, import.meta.url)), type: "jpeg", quality: 90 });
  }
} finally {
  await browser.close();
}
