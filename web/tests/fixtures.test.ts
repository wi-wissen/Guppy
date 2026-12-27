import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { CONFIG_FILES, type ConfigFileName } from "../src/config/checks";
import type { Problem } from "../src/config/json";
import { checkFile, checkPackage } from "../src/config/package";

const root = new URL("../../shared/config-fixtures/", import.meta.url);
const read = (path: string) => new Uint8Array(readFileSync(new URL(path, root)));

interface FileCase { file: string; as: string; ok: boolean; problems: Omit<Problem, "file">[] }
interface PackageCase { dir: string; files: Record<string, string>; wallpaper: string | null; problems: Problem[] }
const expectations = JSON.parse(readFileSync(new URL("expectations.json", root), "utf8")) as {
  files: FileCase[]; packages: PackageCase[];
};
const isConfigFile = (name: string): name is ConfigFileName => (CONFIG_FILES as readonly string[]).includes(name);

/* The app judges the same files (android/config, FixturesTest.kt). */
describe("shared fixtures", () => {
  it.each(expectations.files.filter((it) => isConfigFile(it.as)))("$file", ({ file, as, problems }) => {
    expect(checkFile(as as ConfigFileName, read(file))).toEqual(problems.map((it) => ({ file: as, ...it })));
  });

  it.each(expectations.packages)("$dir", ({ dir, files, wallpaper, problems }) => {
    const loaded = new Map(Object.entries(files).map(([name, file]) => [name as ConfigFileName, read(`${dir}/${file}`)]));
    expect(checkPackage(loaded, wallpaper ? read(`${dir}/${wallpaper}`) : null)).toEqual(problems);
  });

  it("the example of the website is the one checked here", () => {
    expect(readFileSync(new URL("../public/android.json", import.meta.url), "utf8"))
      .toBe(readFileSync(new URL("valid/android-brave.json", root), "utf8"));
  });
});
