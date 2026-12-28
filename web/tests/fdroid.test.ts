import { describe, expect, it } from "vitest";
import { FreeApps } from "../src/config/fdroid";

const SIGNER = "ab".repeat(32);
const line = (id: string, name: string, more: Partial<Record<"nameDe" | "text" | "textDe" | "notes", string>> = {}) =>
  [id, SIGNER, name, more.nameDe ?? "", more.text ?? "", more.textDe ?? "", more.notes ?? ""];
const DATA = { version: 1, time: 5, apps: [
  line("org.krita", "Krita", { text: "Professional painting program", textDe: "Professionelles Malprogramm" }),
  line("org.example.paint", "Paint", { text: "Draw a picture", notes: "ax" }),
  line("org.example.oils", "Oil Paint"),
  line("org.example.practice", "Practice", { nameDe: "Übung", notes: "tno" }),
  line("org.example.broken", "Broken").slice(0, 3),
  ["../x", SIGNER, "Path", "", "", "", ""],
  line("org.example.signer", "Signer").map((it) => (it === SIGNER ? "ab" : it)),
] };
const names = (list: FreeApps, text: string) => list.search(text).map((it) => it.name);

describe("the search for free apps", () => {
  const german = FreeApps.read(DATA, true);
  const english = FreeApps.read(DATA, false);

  it("finds names before texts", () => {
    expect(names(english, "paint")).toEqual(["Paint", "Oil Paint", "Krita"]);
    expect(names(english, "PICTURE draw")).toEqual(["Paint"]);
    expect(names(english, "p")).toEqual([]);
    expect(names(english, "org.krita")).toEqual(["Krita"]);
  });

  it("takes the middle of a word only when nothing else fits", () => {
    expect(names(english, "malprog")).toEqual(["Krita"]);
    expect(names(english, "alprog")).toEqual(["Krita"]);
    expect(names(english, "pai pro")).toEqual(["Krita"]);
    expect(names(english, "rac")).toEqual(["Practice"]);
    expect(names(english, "raw")).toEqual(["Paint"]);
  });

  it("knows both languages", () => {
    expect(names(german, "ubung")).toEqual(["Übung"]);
    expect(names(german, "practice")).toEqual(["Übung"]);
    expect(names(english, "malprogramm")).toEqual(["Krita"]);
    expect(german.get("org.krita")).toEqual({ package: "org.krita", signer: SIGNER, name: "Krita", text: "Professionelles Malprogramm", notes: [] });
  });

  it("says what a school should know, and leaves out what is broken", () => {
    expect(english.get("org.example.paint")?.notes).toEqual(["ads"]);
    expect(german.get("org.example.practice")?.notes).toEqual(["tracking", "service", "newer"]);
    expect(["broken", "path", "signer"].flatMap((it) => names(english, it))).toEqual([]);
    expect(() => FreeApps.read({ version: 2, apps: [] }, true)).toThrow();
    expect(english.search("example", 2)).toHaveLength(2);
  });

  it("loads the list from the root of the site", async () => {
    const asked: string[] = [];
    const answer = (status: number) => (async (url: URL) => { asked.push(url.href); return new Response(JSON.stringify(DATA), { status }); }) as unknown as typeof fetch;
    expect((await FreeApps.load(new URL("https://example.org/guppy/"), true, answer(200))).get("org.krita")).toBeDefined();
    expect(asked).toEqual(["https://example.org/guppy/apps/fdroid.json"]);
    await expect(FreeApps.load(new URL("https://example.org/"), true, answer(404))).rejects.toThrow("404");
  });
});
