import { existsSync, readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { HOME_PICTURES } from "../src/home/names";
import de from "../src/i18n/de";
import en from "../src/i18n/en";

const names = Object.values(HOME_PICTURES).flat();

describe("the pictures of the home page", () => {
  it.each(names)("%s is a screenshot in docs/screenshots/app", (name) => {
    expect(existsSync(new URL(`../../docs/screenshots/app/${name}.webp`, import.meta.url))).toBe(true);
  });

  it("have their texts in both languages, and no text is left over", () => {
    for (const texts of [de, en]) expect(Object.keys(texts.home.pictures).sort()).toEqual([...names].sort());
  });

  it("are all in the list the build reads", () => {
    const list = /app\/\{([^}]+)\}/.exec(readFileSync(new URL("../src/home/pictures.ts", import.meta.url), "utf8"))![1]!.split(",");
    expect(list.sort()).toEqual([...names].sort());
  });
});
