import { defineConfig } from "vitest/config";

/** What the streams of the ADB library and of Node leave behind when a connection breaks, as the tests want it to. */
const BROKEN = /AbortError|EPIPE|ECONNRESET|Connection closed unexpectedly/;

export default defineConfig({
  test: {
    include: ["emulator/**/*.test.ts"],
    testTimeout: 60_000,
    onUnhandledError: (error) => (BROKEN.test(`${error.name} ${error.message}`) ? false : undefined),
  },
});
