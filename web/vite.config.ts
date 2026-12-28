import { mkdirSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import tailwindcss from "@tailwindcss/vite";
import vue from "@vitejs/plugin-vue";
import type { Plugin } from "vite";
import { imagetools } from "vite-imagetools";
import { defineConfig } from "vitest/config";
import de from "./src/docs/de.ts";
import en from "./src/docs/en.ts";
import { SLUGS } from "./src/docs/pages.ts";

const page = (path: string) => fileURLToPath(new URL(path, import.meta.url));

const escape = (text: string) => text.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll('"', "&quot;");

/**
 * The pages of the documentation differ only in their title and address, so they are written here: docs/ and de/docs/, which git ignores.
 * Returns their paths.
 */
function writeDocs(): string[] {
  return (["", ...SLUGS] as const).flatMap((slug) => ([["en", en], ["de", de]] as const).map(([lang, docs]) => {
    const folder = `docs/${slug && `${slug}/`}`;
    const { title, lead } = slug ? docs.pages[slug] : docs;
    const up = "../".repeat(folder.split("/").length - 1 + (lang === "de" ? 1 : 0));
    const missing = lang === "de" ? "Diese Seite braucht JavaScript." : "This page needs JavaScript.";
    const html = `<!DOCTYPE html>
<html lang="${lang}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="referrer" content="no-referrer">
  <title>${escape(title)} – Guppy</title>
  <meta name="description" content="${escape(lead)}">
  <link vite-ignore rel="alternate" hreflang="en" href="${up}${folder}">
  <link vite-ignore rel="alternate" hreflang="de" href="${up}de/${folder}">
  <link rel="icon" href="/favicon.svg" type="image/svg+xml">
  <meta name="theme-color" content="#1B2B4B">
</head>
<body data-page="docs" data-doc="${slug}">
  <noscript><h1>${escape(title)} – Guppy</h1><p>${escape(lead)}</p><p>${missing}</p></noscript>
  <div id="app"></div>
  <script type="module" src="/src/main.ts"></script>
</body>
</html>
`;
    const path = `${lang === "de" ? "de/" : ""}${folder}`;
    mkdirSync(page(path), { recursive: true });
    writeFileSync(page(`${path}index.html`), html);
    return page(`${path}index.html`);
  }));
}

/** GitHub Pages sends no headers of our own, so the policy stands in the page. Not in "vite dev", whose
    hot reload needs inline styles and a socket. */
const contentSecurityPolicy: Plugin = {
  name: "content-security-policy",
  apply: "build",
  transformIndexHtml: () => [{
    tag: "meta",
    injectTo: "head-prepend",
    attrs: {
      "http-equiv": "Content-Security-Policy",
      content: "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; font-src 'self'; " +
        "connect-src 'self'; base-uri 'none'; form-action 'none'; require-trusted-types-for 'script'; trusted-types vue",
    },
  }],
};

/** The font together with the scripts, not only once the first text is there. */
const fontFirst: Plugin = {
  name: "font-first",
  transformIndexHtml: {
    order: "pre",
    handler: () => [{
      tag: "link", injectTo: "head",
      attrs: { rel: "preload", href: "/src/fonts/google-sans-flex-latin-rond-normal.woff2", as: "font", type: "font/woff2", crossorigin: true },
    }],
  },
};

export default defineConfig({
  // Relative addresses, so that the site works below any path.
  base: "./",
  // A few pages, no router: an address that does not exist is a 404, as on GitHub Pages.
  appType: "mpa",
  plugins: [vue(), tailwindcss(), imagetools(), fontFirst, contentSecurityPolicy],
  build: {
    target: "es2024",
    // Small pictures would become data: addresses, which the policy does not allow.
    assetsInlineLimit: 0,
    rolldownOptions: {
      input: [page("index.html"), page("de/index.html"), page("install/index.html"), page("de/install/index.html"),
        page("start-screen/index.html"), page("de/start-screen/index.html"),
        page("websites/index.html"), page("de/websites/index.html"), ...writeDocs()],
    },
  },
  // The documentation shows pictures of ../docs/screenshots.
  server: { fs: { allow: [".."] } },
  test: { include: ["tests/**/*.test.ts"] },
});
