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

/** Search engines and previews of links take only whole addresses. */
const SITE = "https://guppy.wi7.net/";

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
    const missing = lang === "de" ? "Diese Seite braucht JavaScript." : "This page needs JavaScript.";
    const html = `<!DOCTYPE html>
<html lang="${lang}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="referrer" content="no-referrer">
  <title>${escape(title)} – Guppy</title>
  <meta name="description" content="${escape(lead)}">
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

const inputs = ["", "install/", "start-screen/", "websites/"].flatMap((path) => [page(`${path}index.html`), page(`de/${path}index.html`)]).concat(writeDocs());

/** What search engines and previews of links read, made of the title and the description of each page. The pictures come from
    scripts/social.mjs. */
const forSearchAndPreviews: Plugin = {
  name: "for-search-and-previews",
  transformIndexHtml: {
    order: "post",
    handler(html, { path }) {
      const address = path.replace(/^\//, "").replace(/index\.html$/, "");
      const german = address.startsWith("de/");
      const english = address.replace(/^de\//, "");
      // Both are escaped already, as they stand in the page.
      const title = /<title>(.*?)<\/title>/.exec(html)?.[1];
      const description = /<meta name="description" content="(.*?)">/.exec(html)?.[1];
      if (!title || !description) throw new Error(`${path} needs a title and a description`);
      const alt = german ? "Das Tablet, das vergisst. Daneben der Startbildschirm eines Tablets mit Guppy." : "The tablet that forgets. Beside it the start screen of a tablet with Guppy.";
      const property = (name: string, content: string) => `  <meta property="og:${name}" content="${content}">`;
      return html.replace("</head>", () => `${[
        `  <link rel="canonical" href="${SITE}${address}">`,
        `  <link rel="alternate" hreflang="en" href="${SITE}${english}">`,
        `  <link rel="alternate" hreflang="de" href="${SITE}de/${english}">`,
        `  <link rel="alternate" hreflang="x-default" href="${SITE}${english}">`,
        property("type", "website"),
        property("site_name", "Guppy"),
        property("title", title),
        property("description", description),
        property("url", `${SITE}${address}`),
        property("locale", german ? "de_DE" : "en_US"),
        property("locale:alternate", german ? "en_US" : "de_DE"),
        property("image", `${SITE}social-${german ? "de" : "en"}.jpg`),
        property("image:type", "image/jpeg"),
        property("image:width", "1200"),
        property("image:height", "630"),
        property("image:alt", alt),
        '  <meta name="twitter:card" content="summary_large_image">',
      ].join("\n")}\n</head>`);
    },
  },
  generateBundle() {
    const addresses = inputs.map((file) => file.slice(page("./").length).replace(/index\.html$/, ""));
    this.emitFile({ type: "asset", fileName: "robots.txt", source: `User-agent: *\nAllow: /\n\nSitemap: ${SITE}sitemap.xml\n` });
    this.emitFile({
      type: "asset", fileName: "sitemap.xml",
      source: `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${addresses.map((it) => `  <url><loc>${SITE}${it}</loc></url>\n`).join("")}</urlset>\n`,
    });
  },
};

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
  plugins: [vue(), tailwindcss(), imagetools(), fontFirst, contentSecurityPolicy, forSearchAndPreviews],
  build: {
    target: "es2024",
    // Small pictures would become data: addresses, which the policy does not allow.
    assetsInlineLimit: 0,
    rolldownOptions: {
      input: inputs,
    },
  },
  // The documentation shows pictures of ../docs/screenshots.
  server: { fs: { allow: [".."] } },
  test: { include: ["tests/**/*.test.ts"] },
});
