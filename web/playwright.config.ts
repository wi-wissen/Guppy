import { defineConfig } from "@playwright/test";

export default defineConfig({
  testDir: "e2e",
  outputDir: "test-results",
  forbidOnly: Boolean(process.env.CI),
  fullyParallel: true,
  workers: 4,
  reporter: "list",
  use: { baseURL: "http://127.0.0.1:4173/guppy/", locale: "en-GB" },
  // The built pages below a path, as on GitHub Pages.
  webServer: {
    command: "npx vite preview --host 127.0.0.1 --port 4173 --strictPort --base /guppy/",
    url: "http://127.0.0.1:4173/guppy/",
    reuseExistingServer: !process.env.CI,
  },
});
