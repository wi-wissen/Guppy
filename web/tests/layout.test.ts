import { existsSync, readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import type { ConfigFileName } from "../src/config/checks";
import { checkFile } from "../src/config/package";
import { bestQr, EASY_QR_BYTES, MAX_QR_BYTES, seal } from "../src/installer/qr";
import { appName, CATEGORIES, type Category } from "../src/layout/catalog";
import {
  choices, combine, dissolve, emptyLayout, fromPages, inKiosk, itemKey, itemProblems, type Layout, newFolder, pagesOf, place, positionOf, readLayout, remove,
  presetOf, renameFolder, shift, toNewPage, withPreset,
  suggestFolders, withoutLayout, writeLayout,
} from "../src/layout/model";
import { tileColour, tileLetter } from "../src/layout/tile";


const file = (data: unknown) => new TextEncoder().encode(JSON.stringify(data));
const json = (bytes: Uint8Array) => JSON.parse(new TextDecoder().decode(bytes)) as Record<string, unknown>;
const names = Object.fromEntries(CATEGORIES.map((it) => [it, it])) as Record<Category, string>;
const GEO = "org.geogebra.android";
const SUITE = "org.geogebra.android.calculator.suite";
const start: Layout = {
  dock: ["a.b", "https://anton.app"], grid: ["c.d", { folder: "Mathe", items: [GEO, "e.f"] }, "g.h"], breaks: [], preset: false, sets: [{ name: "Test", items: [GEO] }],
  kiosk: { enabled: false, items: [] }, notifying: [],
};

describe("the file", () => {
  it("keeps everything else, and comes back the same", () => {
    const before = file({ version: 1, apps: [{ package: GEO, source: "fdroid" }], factory_reset_accounts: [], kiosk: { enabled: true, packages: ["k.k"] } });
    const kiosk = { enabled: true, items: ["k.k"] };
    const after = writeLayout(before, { ...start, kiosk });
    expect(checkFile("android.json", after)).toEqual([]);
    expect(readLayout(after)).toEqual({ ...start, kiosk });
    const { home, app_sets: sets, ...rest } = json(after);
    expect(rest).toEqual(json(before));
    expect(home).toEqual({ dock: start.dock, pages: [start.grid] });
    expect(sets).toEqual(start.sets);
    expect(json(writeLayout(after, { ...emptyLayout(), kiosk }))).toEqual(json(before));
    expect(checkFile("android.json", writeLayout(null, start))).toEqual([]);
  });

  it("puts apps and websites of the kiosk where they belong", () => {
    const before = file({ version: 1, apps: [], web_apps: [{ url: "https://meet.example.org", open: "browser" }, { url: "https://plan.example.org", name: "Plan" }] });
    const desktop = file({ version: 1, bookmarks: [{ title: "ANTON", url: "https://anton.app/" }] });
    const after = writeLayout(before, { ...emptyLayout(), kiosk: { enabled: true, items: ["https://anton.app/", GEO] } });
    expect(json(after).kiosk).toEqual({ enabled: true, packages: [GEO], web_apps: ["https://anton.app/"] });
    expect(checkFile("android.json", after)).toEqual([]);
    expect(json(withoutLayout(after))).toEqual(json(after));
    const all = choices(after, desktop, { ...emptyLayout(), grid: ["https://other.example.org"] });
    expect(all.map((it) => [it.label, inKiosk(it)])).toEqual([
      ["GeoGebra Graphing Calculator", true], ["ANTON", true], ["meet.example.org", true], ["Plan", true], ["other.example.org", false],
    ]);
  });

  it("offers the standard list as the school has changed it", () => {
    const labels = (data: object) => choices(file({ version: 1, ...data }), null, emptyLayout()).map((it) => it.label);
    expect(labels({})).toEqual(["Brave", "Fossify Documents", "Fossify Notes", "Fossify Camera", "Fossify Gallery", "Fossify Calculator", "Fossify Clock",
      "Fossify Calendar", "Fossify Music Player", "LibreTube", "LocalSend", "ToonCraft", "ProCraft", "CapCraft"]);
    expect(labels({ extra: ["music-studio"] }).slice(-2)).toEqual(["CapCraft", "Honeydew"]);
    const own = { add: [{ package: GEO, source: "fdroid" }], remove: ["music", "camera"] };
    expect(labels(own).slice(0, 2)).toEqual(["GeoGebra Graphing Calculator", "Brave"]);
    expect(labels(own)).toHaveLength(13);
    expect(labels({ apps: [] })).toEqual([]);
    const after = writeLayout(file({ version: 1, ...own }), { ...emptyLayout(), notifying: [GEO] });
    expect(json(after)).toEqual({ version: 1, add: [{ package: GEO, source: "fdroid", notifications: true }], remove: ["music", "camera"] });
  });

  it("ticks the notifications of single apps, also without a start screen", () => {
    const before = file({ version: 1, apps: [{ package: "a.b", source: "fdroid", notifications: true }, { package: "c.d", source: "fdroid", notifications: false }, { package: "e.f", source: "fdroid" }] });
    const layout = readLayout(before)!;
    expect(layout.notifying).toEqual(["a.b"]);
    const after = writeLayout(before, { ...layout, notifying: ["e.f"] });
    expect(json(after).apps).toEqual([{ package: "a.b", source: "fdroid" }, { package: "c.d", source: "fdroid", notifications: false }, { package: "e.f", source: "fdroid", notifications: true }]);
    expect(checkFile("android.json", after)).toEqual([]);
    // A QR code without the start screen keeps them.
    expect(json(withoutLayout(writeLayout(after, { ...start, notifying: ["e.f"] })))).toEqual(json(after));
  });

  it("keeps the pages of the school, and writes none for a single page", () => {
    const pages = [["a.b", { folder: "Mathe", items: [GEO] }], ["https://anton.app"]];
    const before = file({ version: 1, home: { pages } });
    const layout = readLayout(before)!;
    expect(pagesOf(layout)).toEqual(pages);
    expect(json(writeLayout(before, layout)).home).toEqual({ pages });
    expect(checkFile("android.json", writeLayout(before, layout))).toEqual([]);
    expect(json(writeLayout(before, remove(layout, itemKey("https://anton.app")))).home).toEqual({ pages: [pages[0]] });
  });

  it("is refused with a problem", () => {
    expect(readLayout(file({ version: 1, home: { dock: "x" } }))).toBeNull();
    expect(readLayout(file({ version: 2 }))).toBeNull();
    expect(readLayout(null)).toEqual(emptyLayout());
  });

  it("reads every valid fixture and writes it back valid", () => {
    const fixture = new URL("../../shared/config-fixtures/valid/android-home.json", import.meta.url);
    expect(existsSync(fixture)).toBe(true);
    const bytes = new Uint8Array(readFileSync(fixture));
    const again = writeLayout(bytes, readLayout(bytes)!);
    expect(checkFile("android.json", again)).toEqual([]);
    expect(readLayout(again)).toEqual(readLayout(bytes));
  });

  it("offers apps, kiosk and bookmarks once, and names the rest as loose", () => {
    const android = file({ version: 1, apps: [{ package: GEO, source: "fdroid" }], kiosk: { enabled: true, packages: [GEO, "k.k"] }, home: { pages: [["https://anton.app/", "x.y"]] } });
    const desktop = file({ version: 1, bookmarks: [{ title: "Mein Anton", url: "https://Anton.app" }] });
    expect(choices(android, desktop, readLayout(android)!)).toEqual([
      { item: GEO, label: "GeoGebra Graphing Calculator", loose: false }, { item: "k.k", label: "K", loose: false },
      { item: "https://Anton.app", label: "Mein Anton", loose: false }, { item: "x.y", label: "Y", loose: true },
    ]);
    expect(appName("com.example.notes.android")).toBe("Notes");
    expect(appName("constructor")).toBe("Constructor");
  });
});

describe("the start screen that Guppy brings", () => {
  const { cases } = JSON.parse(readFileSync(new URL("../../shared/home-fixtures/preset.json", import.meta.url), "utf8")) as {
    cases: { name: string; apps: string[]; home: { dock: string[]; pages: string[][] } }[];
  };
  // What Android brings itself only the tablet can know.
  it.each(cases.filter((it) => !it.name.includes("Android")))("$name", ({ apps, home }) => {
    expect(presetOf(apps)).toEqual({ dock: home.dock, ...fromPages(home.pages) });
  });

  it("is shown, not written, until something is moved", () => {
    const shown = withPreset(readLayout(null)!, null);
    expect([shown.dock.length, shown.grid.length, shown.preset]).toEqual([3, 4, true]);
    expect(json(writeLayout(null, shown))).toEqual({ version: 1 });
    const own = remove(shown, "com.brave.browser");
    expect(json(writeLayout(null, own))).toMatchObject({ home: { dock: ["org.fossify.camera", "org.fossify.gallery"] } });
    // Empty on purpose is not the preset.
    const empty = [...own.dock, ...own.grid].reduce((it, item) => remove(it, item as string), own);
    expect(json(writeLayout(null, empty))).toEqual({ version: 1, home: {} });
    expect(withPreset(readLayout(writeLayout(null, empty))!, null)).toMatchObject({ dock: [], grid: [], preset: false });
    expect(checkFile("android.json", writeLayout(null, empty))).toEqual([]);
  });

  it("follows the school's list of apps", () => {
    const file1 = file({ version: 1, add: [{ package: "org.mozilla.fennec_fdroid", source: "fdroid" }], remove: ["notes"] });
    expect(withPreset(readLayout(file1)!, file1)).toMatchObject({ dock: ["org.mozilla.fennec_fdroid", "org.fossify.camera", "org.fossify.gallery"], grid: { length: 3 } });
  });
});

describe("the steps", () => {
  it("move between dock, pages and folders", () => {
    const copy = structuredClone(start);
    expect(place(start, "g.h", { list: "grid", before: "c.d" })!.grid[0]).toBe("g.h");
    expect(place(start, "g.h", { list: "folder:mathe", before: "e.f" })!.grid[1]).toEqual({ folder: "Mathe", items: [GEO, "g.h", "e.f"] });
    expect(place(start, "new.app", { list: "dock", before: null })!.dock).toEqual([...start.dock, "new.app"]);
    // The same address in other words is the same bookmark.
    expect(place(start, "https://ANTON.app/", { list: "grid", before: null })).toMatchObject({ dock: ["a.b"], grid: { length: 4 } });
    expect(start).toEqual(copy);
  });

  it("know the limits", () => {
    const full = { ...start, dock: ["a.a", "a.b", "a.c", "a.d"] };
    expect(place(full, "c.d", { list: "dock", before: null })).toBeNull();
    expect(place(full, "a.a", { list: "dock", before: null })!.dock).toEqual(["a.b", "a.c", "a.d", "a.a"]);
    expect(place(start, { folder: "Mathe", items: [] }, { list: "dock", before: null })).toBeNull();
    expect(place({ ...start, grid: Array.from({ length: 200 }, (_, i) => `a.b${i}`) }, "x.y", { list: "grid", before: null })).toBeNull();
    expect(shift(start, "c.d", -1)).toBeNull();
    expect(shift(start, "c.d", 6)!.grid.at(-1)).toBe("c.d");
  });

  it("make, rename and dissolve folders", () => {
    const made = combine(start, "g.h", "c.d", "Mathe")!;
    expect(made.grid).toEqual([{ folder: "Mathe 2", items: ["c.d", "g.h"] }, start.grid[1]]);
    expect(combine(start, "g.h", "folder:mathe", "")!.grid[1]).toEqual({ folder: "Mathe", items: [GEO, "e.f", "g.h"] });
    expect(renameFolder(made, "folder:mathe 2", " MATHE ")).toBeNull();
    expect(renameFolder(made, "folder:mathe 2", "x".repeat(41))).toBeNull();
    expect(renameFolder(made, "folder:mathe 2", " Physik ")!.grid[0]).toMatchObject({ folder: "Physik" });
    expect(dissolve(start, "folder:mathe")!.grid).toEqual(["c.d", GEO, "e.f", "g.h"]);
    // An empty folder is not allowed in the file.
    const one = newFolder(start, "a.b", "Neu")!;
    expect(one.grid.at(-1)).toEqual({ folder: "Neu", items: ["a.b"] });
    expect(remove(one, "a.b").grid).toEqual(start.grid);
  });

  it("check what a person typed", () => {
    expect(itemProblems("org.example.app")).toEqual([]);
    expect(itemProblems("https://schule.example/x?y=1")).toEqual([]);
    expect(itemProblems("no app")).toHaveLength(1);
    expect(itemProblems("https://user@schule.example")).toHaveLength(1);
  });
});

describe("the proposal", () => {
  it("sorts two of a kind, adds to a folder that is there, and leaves the rest", () => {
    const next = suggestFolders({ ...emptyLayout(), dock: ["org.scratch"], grid: ["x.y", GEO, { folder: "Maps", items: ["q.q"] }] },
      [GEO, SUITE, "app.organicmaps", "org.krita", "https://de.wikipedia.org/", "org.kiwix.kiwixmobile", "org.scratchjr.android"], names)!;
    expect(next.dock).toEqual(["org.scratch"]);
    expect(next.grid).toEqual([
      "x.y", { folder: "math", items: [GEO, SUITE] }, { folder: "Maps", items: ["q.q", "app.organicmaps"] },
      { folder: "reference", items: ["https://de.wikipedia.org/", "org.kiwix.kiwixmobile"] }, "org.krita", "org.scratchjr.android",
    ]);
    expect(checkFile("android.json", writeLayout(null, next))).toEqual([]);
    expect(suggestFolders(next, [], names)).toBeNull();
  });
});

describe("the tile", () => {
  it("has the letter and the colour of the tablet", () => {
    // Java: Math.floorMod("anton.app".hashCode(), 8), and the same for "www.lernsax.de".
    expect(tileColour("https://Anton.app/x")).toBe(tileColour("https://anton.app"));
    expect([tileColour("https://anton.app"), tileColour("https://www.lernsax.de")]).toEqual(["#3d5a98", "#3d5a98"]);
    expect(["(ärzte)", "3D", "🙂"].map(tileLetter)).toEqual(["Ä", "3", "·"]);
  });
});

describe("the QR code", () => {
  const apk = new URL("https://guppy.example/apk/guppy-stable.apk");
  const wifi = { ssid: "Schule", password: "example-wifi-password", hidden: false };
  // Real names: they decide how well the list packs.
  const ids = Array.from({ length: 40 }, (_, i) => [
    GEO, "de.rwth_aachen.phyphox", "com.solocode.anton", "org.kiwix.kiwixmobile", "com.ichi2.anki", "org.catrobat.catroid", "org.krita", "com.duolingo",
    "com.collabora.libreoffice", "app.organicmaps",
  ][i % 10]! + (i < 10 ? "" : `.${["lessons", "pupils", "reader", "studio"][Math.floor(i / 10)]}`));
  const grid = [...ids.slice(0, 16), ...[0, 1, 2].map((it) => ({ folder: `Ordner ${it}`, items: ids.slice(16 + it * 8, 24 + it * 8) }))];
  const base = { version: 1, apps: ids.map((it) => ({ package: it, source: "fdroid" })) };
  const make = async (android: unknown, server: boolean) => {
    const files = new Map<ConfigFileName, Uint8Array>([
      ["network.json", file({ version: 1, wifi })], ["android.json", file(android)],
      ...(server ? [["server.json", file({ version: 1, key: "ZXhhbXBsZS1wYWlyaW5nLWtleS1ub3QtYS1zZWNyZXQ=", server: "r12-01" })] as const] : []),
    ]);
    return bestQr(apk, "ab".repeat(32), wifi, { room: "r204", role: "pupil", admin: `pbkdf2-sha256$600000$${"A".repeat(22)}$${"A".repeat(43)}`, main: `pbkdf2-sha256$600000$${"A".repeat(22)}$${"A".repeat(43)}`, files }, (it) => seal(it, "7K3QX-9MB2D"));
  };

  it("says what 40 apps cost, and leaves the start screen to the server", async () => {
    const bare = await make(base, false);
    const full = await make({ ...base, home: { pages: [grid] } }, false);
    // Measured: 1339 bytes for the list of 40 apps, 1558 with a start screen of the same 40.
    expect(full.bytes.length - bare.bytes.length).toBeLessThan(300);
    expect(full.layoutLeftOut).toBe(false);
    expect(full.bytes.length).toBeGreaterThan(bare.bytes.length);
    const small = await make({ version: 1, home: { pages: [ids.slice(0, 5)] } }, true);
    expect(small.layoutLeftOut).toBe(false);
    const server = await make({ ...base, home: { pages: [grid] }, app_sets: [{ name: "Test", items: ids }] }, true);
    expect(full.bytes.length).toBeGreaterThan(EASY_QR_BYTES);
    expect(server.layoutLeftOut).toBe(true);
    expect(server.bytes.length).toBeLessThan(full.bytes.length);
  });

  it("does without it if the code could not hold it", async () => {
    // Random names do not pack.
    const random = Array.from({ length: 200 }, () => `a.x${crypto.randomUUID().replaceAll("-", "")}`);
    const { bytes, layoutLeftOut } = await make({ ...base, home: { pages: [random] } }, false);
    expect(layoutLeftOut).toBe(true);
    expect(bytes.length).toBeLessThan(MAX_QR_BYTES);
  });
});

describe("pages", () => {
  const paged = (...pages: Parameters<typeof fromPages>[0][number][]): Layout => ({ ...emptyLayout(), dock: ["d.d"], ...fromPages(pages) });
  const of = (layout: Layout | null) => layout && pagesOf(layout);
  const two = paged(["a", "b"], ["c", { folder: "M", items: ["m", "n"] }]);

  it("keep their begin, whatever comes or goes there", () => {
    expect(of(remove(two, "c"))).toEqual([["a", "b"], [{ folder: "M", items: ["m", "n"] }]]);
    expect(of(place(two, "x", { list: "grid", before: "c" }))).toEqual([["a", "b"], ["x", "c", { folder: "M", items: ["m", "n"] }]]);
    expect(of(place(two, "x", { list: "page:0", before: null }))).toEqual([["a", "b", "x"], ["c", { folder: "M", items: ["m", "n"] }]]);
    expect(of(place(two, "a", { list: "page:1", before: null }))).toEqual([["b"], ["c", { folder: "M", items: ["m", "n"] }, "a"]]);
    expect(of(place(two, "c", { list: "folder:m", before: "n" }))).toEqual([["a", "b"], [{ folder: "M", items: ["m", "c", "n"] }]]);
    expect(place(two, "x", { list: "page:7", before: null })).toBeNull();
    expect(of(combine(two, "a", "c", "Neu"))).toEqual([["b"], [{ folder: "Neu", items: ["c", "a"] }, { folder: "M", items: ["m", "n"] }]]);
    const first = paged(["a"], [{ folder: "M", items: ["m", "n"] }]);
    expect(of(renameFolder(first, "folder:m", "Mathe"))).toEqual([["a"], [{ folder: "Mathe", items: ["m", "n"] }]]);
    expect(of(dissolve(first, "folder:m"))).toEqual([["a"], ["m", "n"]]);
    // The last one of a page takes the page along.
    expect(of(remove(first, "a"))).toEqual([[{ folder: "M", items: ["m", "n"] }]]);
  });

  it("are crossed by the arrow keys", () => {
    expect(of(shift(two, "b", 1))).toEqual([["a"], ["b", "c", { folder: "M", items: ["m", "n"] }]]);
    expect(of(shift(two, "c", -1))).toEqual([["a", "b", "c"], [{ folder: "M", items: ["m", "n"] }]]);
    expect(of(shift(two, "a", 9))).toEqual([["b"], ["c", { folder: "M", items: ["m", "n"] }, "a"]]);
    expect(shift(two, "a", -1)).toBeNull();
    expect(shift(two, "d.d", 1)).toBeNull();
    expect(positionOf(two, "c")).toEqual({ list: "page:1", at: 0, of: 2 });
    expect(positionOf(start, "g.h")).toEqual({ list: "grid", at: 2, of: 3 });
  });

  it("are made one by one", () => {
    const one = paged(["a", "b", "c"]);
    expect(of(toNewPage(one, "a"))).toEqual([["b", "c"], ["a"]]);
    expect(of(toNewPage(two, "a"))).toEqual([["b"], ["a"], ["c", { folder: "M", items: ["m", "n"] }]]);
    expect(of(toNewPage(two, "d.d"))).toEqual([["a", "b"], ["c", { folder: "M", items: ["m", "n"] }], ["d.d"]]);
    expect(toNewPage(paged(["a"], ["b"]), "b")).toBeNull();
    expect(toNewPage(emptyLayout(), "x")).toBeNull();
    const many = paged(...Array.from({ length: 20 }, (_, at) => [`p${at}`, `q${at}`]));
    expect(toNewPage(many, "p0")).toBeNull();
  });
});
