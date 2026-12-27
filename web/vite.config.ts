import { fileURLToPath } from "node:url";
import tailwindcss from "@tailwindcss/vite";
import vue from "@vitejs/plugin-vue";
import type { Plugin } from "vite";
import { defineConfig } from "vitest/config";

const page = (path: string) => fileURLToPath(new URL(path, import.meta.url));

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

export default defineConfig({
  // Relative addresses, so that the site works below any path.
  base: "./",
  // Eight pages, no router: an address that does not exist is a 404, as on GitHub Pages.
  appType: "mpa",
  plugins: [vue(), tailwindcss(), contentSecurityPolicy],
  build: {
    target: "es2024",
    // Small pictures would become data: addresses, which the policy does not allow.
    assetsInlineLimit: 0,
    rolldownOptions: {
      input: [page("index.html"), page("de/index.html"), page("install/index.html"), page("de/install/index.html"),
        page("qr/index.html"), page("de/qr/index.html"),
        page("start-screen/index.html"), page("de/start-screen/index.html"),
        page("websites/index.html"), page("de/websites/index.html")],
    },
  },
  test: { include: ["tests/**/*.test.ts"] },
});
