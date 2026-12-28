import { existsSync } from "node:fs";
import { describe, expect, it } from "vitest";
import type { ConfigFileName } from "../src/config/checks";
import { checkFile } from "../src/config/package";
import de from "../src/docs/de";
import en from "../src/docs/en";
import { EXAMPLES, WITHOUT_SECRET } from "../src/docs/files";
import { WAY_TEXTS } from "../src/installer/ways";
import { type Block, type Page, PICTURES, pieces, SLUGS } from "../src/docs/pages";

const text = (value: string) => new TextEncoder().encode(value);
const strings = (value: unknown): string[] => (typeof value === "string" ? [value] : value && typeof value === "object" ? Object.values(value).flatMap(strings) : []);
/** What both languages must have in common: the kinds of blocks, and everything that is no text. */
const shape = ({ blocks }: Page) => blocks.map((it: Block) => ("table" in it ? ["table", it.table.length, it.table[0]!.length] : "list" in it ? ["list", it.list.length]
  : "steps" in it ? ["steps", it.steps.length] : "picture" in it ? it.picture : "go" in it ? it.to : "editor" in it ? it.editor
    : "file" in it ? [it.file, it.keys.map(([key]) => key)] : Object.keys(it)[0]));

describe("the documentation", () => {
  it.each(SLUGS)("%s is the same in both languages", (slug) => {
    expect(shape(de.pages[slug])).toEqual(shape(en.pages[slug]));
  });

  it("leads only to pages that exist, and says so with the same links in both languages", () => {
    const links = (docs: typeof de) => SLUGS.flatMap((slug) => strings(docs.pages[slug]).flatMap(pieces).flatMap((it) => (it.kind === "link" ? [`${slug}: ${it.to}`] : [])));
    const own = links(de).filter((it) => !it.includes("https://"));
    expect(own).toEqual(links(en).filter((it) => !it.includes("https://")));
    for (const it of own.map((link) => link.split(": ")[1]!)) {
      if (it.startsWith("/")) expect(existsSync(new URL(`..${it.replace(/\?.*/, "")}index.html`, import.meta.url)), it).toBe(true);
      else expect(SLUGS, it).toContain(it);
    }
  });

  it("shows every picture it publishes, and only those", () => {
    const shown = new Set(SLUGS.flatMap((slug) => de.pages[slug].blocks.flatMap((it) => ("picture" in it ? [it.picture] : []))));
    for (const it of shown) expect(existsSync(new URL(`../../docs/screenshots/${it}.webp`, import.meta.url)), it).toBe(true);
    expect([...PICTURES].filter((it) => !shown.has(it))).toEqual([]);
  });

  it.each(Object.entries(EXAMPLES))("the examples of %s are right, the mistakes are wrong", (name, { smallest, full, mistakes }) => {
    for (const it of [smallest, ...(full ? [full] : [])]) {
      expect(checkFile(name as ConfigFileName, text(it)).length > 0, it).toBe(WITHOUT_SECRET.includes(name as ConfigFileName));
    }
    expect(mistakes.length).toBeGreaterThan(0);
    for (const it of mistakes) expect(checkFile(name as ConfigFileName, text(it)).length, it).toBeGreaterThan(0);
  });

  it("has the same list of the two ways in both languages", () => {
    const { de: german, en: english } = WAY_TEXTS;
    expect(german.bothList.length).toBe(english.bothList.length);
    expect(german.moreList.map((it) => it.length)).toEqual(english.moreList.map((it) => it.length));
  });

  it("reads code, bold words and links out of a text", () => {
    expect(pieces("a `b` **c** [d](e) f")).toEqual([
      { kind: "plain", text: "a " }, { kind: "code", text: "b" }, { kind: "plain", text: " " }, { kind: "bold", text: "c" }, { kind: "plain", text: " " },
      { kind: "link", text: "d", to: "e" }, { kind: "plain", text: " f" },
    ]);
  });
});
