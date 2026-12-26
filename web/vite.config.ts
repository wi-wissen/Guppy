import tailwindcss from "@tailwindcss/vite";
import vue from "@vitejs/plugin-vue";
import { defineConfig } from "vitest/config";

export default defineConfig({
  // Relative addresses, so that the site works below any path.
  base: "./",
  plugins: [vue(), tailwindcss()],
  test: { include: ["tests/**/*.test.ts"] },
});
