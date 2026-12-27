import { defineConfig } from "@playwright/test";

/** GitHub's runners bring Chrome; elsewhere Playwright's own Chromium runs. */
const browserChannel = process.env.GITHUB_ACTIONS ? "chrome" : undefined;

export default defineConfig({
  testDir: "e2e",
  outputDir: "test-results",
  forbidOnly: Boolean(process.env.CI),
  fullyParallel: true,
  workers: 4,
  reporter: "list",
  use: { baseURL: "http://127.0.0.1:4173/guppy/", locale: "en-GB", channel: browserChannel },
  // The built pages below a path, as on GitHub Pages.
  webServer: {
    command: "npx vite preview --host 127.0.0.1 --port 4173 --strictPort --base /guppy/",
    url: "http://127.0.0.1:4173/guppy/",
    reuseExistingServer: !process.env.CI,
  },
});
