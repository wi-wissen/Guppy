import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { APP } from "../src/config/checks";
import { arrangementOf, restart } from "../src/tablet/arrangement";
import { FakeTablet } from "../src/tablet/fake";
import { emptyLayout, fromPages, itemKey, type Layout } from "../src/layout/model";
import { type Arrangement, difference, type Found, isSame, onlyMissing, readArrangement, strangers, takeOver } from "../src/layout/takeover";

const file = (data: unknown) => new TextEncoder().encode(JSON.stringify(data));
const read = (home: unknown, more = {}) => readArrangement(file({ version: 1, home, ...more }));
const start: Layout = {
  dock: ["a.b"], grid: ["c.d", { folder: "Mathe", items: ["m.a", "m.b", "m.c"] }, "g.h"], allApps: true, sets: [{ name: "Test", items: ["m.a"] }],
  kiosk: { enabled: true, items: ["m.a"] }, breaks: [], notifying: ["m.a"],
};
const { dock, grid, allApps } = start;
const change = (after: Partial<Arrangement>) => difference(start, { ...start, ...after });
type Short = Omit<Arrangement, "breaks"> & Partial<Arrangement>;
const found = (arrangement: Short, more: Partial<Found> = {}): Found => ({ arrangement: { breaks: [], ...arrangement }, names: new Map(), notInstalled: [], ...more });
const NONE = { added: [], gone: [], moved: [], newFolders: [], goneFolders: [], sorted: false, pages: false, allApps: false };

describe("what a tablet hands out", () => {
  it("is read with the rules of android.json", () => {
    expect(read({ dock, grid, all_apps: true })).toEqual({ found: found({ dock, grid, allApps }) });
    expect(read({ dock: [], grid: ["c.d", { folder: "x", items: [APP] }], all_apps: false })).toEqual({ found: found({ dock: [], grid: ["c.d"], allApps: false }) });
  });

  it("can be nothing", () => {
    expect(readArrangement(file({ version: 1 }))).toEqual({ found: null });
    expect(read({ dock: [], grid: [], all_apps: true })).toEqual({ found: null });
  });

  it("can name apps, as a hint only", () => {
    const more = { names: { "c.d": "  Uhr\u202e\n", "e.f": 7, "g.h": "", "m.a": "x".repeat(99) }, not_installed: ["m.b"] };
    const result = read({ grid }, more);
    expect(result).toEqual({ found: found({ dock: [], grid, allApps: true }, { names: new Map([["c.d", "Uhr"], ["m.a", "x".repeat(60)]]), notInstalled: ["m.b"] }) });
    expect("problems" in read({ grid }, { not_installed: ["a b"] })).toBe(true);
    expect("problems" in read({ grid }, { not_installed: "m.b" })).toBe(true);
  });

  it("is refused with any other key, too large, or broken", () => {
    const code = (bytes: Uint8Array) => {
      const found = readArrangement(bytes);
      return "problems" in found ? found.problems.map((it) => it.code) : "read";
    };
    expect(code(file({ version: 1, apps: [], home: { dock } }))).toEqual(["unknown_key"]);
    expect(code(file({ version: 1, home: { dock }, room: "R1-03" }))).toEqual(["unknown_key"]);
    expect(code(file([1]))).toEqual(["unknown_key"]);
    expect(code(file({ version: 2, home: { dock } }))).not.toBe("read");
    expect(code(file({ home: { dock } }))).not.toBe("read");
    expect(code(new TextEncoder().encode("{"))).not.toBe("read");
    expect(code(new Uint8Array(256 * 1024 + 1).fill(32))).toEqual(["too_large"]);
    for (const bad of ["javascript://x", "https://user:secret@example.org", "a b", "x"]) expect(code(file({ version: 1, home: { grid: [bad] } }))).not.toBe("read");
    expect(code(file({ version: 1, home: { dock: ["a.b"], grid: ["a.b"] } }))).toEqual(["duplicate"]);
    expect(code(file({ version: 1, home: { dock: ["a.b", "a.c", "a.d", "a.e", "a.f"] } }))).not.toBe("read");
    // The address of a person must not come back in a message.
    expect(JSON.stringify(readArrangement(file({ version: 1, home: { grid: ["https://user:secret@example.org"] } })))).not.toContain("secret");
  });
});

describe("the shared examples", () => {
  const { cases } = JSON.parse(readFileSync(new URL("../../shared/home-fixtures/arrangements.json", import.meta.url), "utf8")) as {
    cases: {
      name: string; text: string; home: { dock: string[]; grid?: Arrangement["grid"]; pages?: Arrangement["grid"][]; all_apps: boolean } | null;
      said: Record<string, string>; missing: string[];
    }[];
  };
  it.each(cases)("$name", ({ text, home, said, missing }) => {
    expect(readArrangement(new TextEncoder().encode(text))).toEqual({
      found: home && found({ dock: home.dock, ...fromPages(home.pages ?? [home.grid ?? []]), allApps: home.all_apps }, { names: new Map(Object.entries(said)), notInstalled: missing }),
    });
  });
});

describe("taking it over", () => {
  it("changes nothing but the start screen", () => {
    const before = JSON.stringify(start);
    expect(takeOver(start, found({ dock: ["x.y"], grid: ["m.a"], allApps: false }))).toEqual({ ...start, dock: ["x.y"], grid: ["m.a"], allApps: false });
    expect(JSON.stringify(start)).toBe(before);
  });

  it("names what nobody here knows, and can leave it out", () => {
    const android = file({ version: 1, apps: [{ package: "c.d", source: "fdroid" }] });
    const desktop = file({ version: 1, bookmarks: [{ title: "Moodle", url: "https://moodle.example.org" }] });
    const brought: Arrangement = {
      breaks: [],
      dock: ["https://moodle.example.org/"], grid: ["c.d", "com.android.camera2", { folder: "Neu", items: ["https://fremd.example.org"] }, "a.b"], allApps: true,
    };
    const unknown = strangers(brought, android, desktop, start);
    expect(unknown.map((it) => it.item)).toEqual(["com.android.camera2", "https://fremd.example.org"]);
    const next = takeOver(start, found(brought), unknown.map((it) => itemKey(it.item)));
    expect(next.grid).toEqual(["c.d", "a.b"]);
  });

  it("keeps an app that is missing only because the tablet does not have it", () => {
    // From the dock, from a folder that is still there, and from one that is not. "x.y" was never on the start screen.
    const layout: Layout = { ...start, grid: [...start.grid, { folder: "Karten", items: ["k.k"] }] };
    const tablet = found({ dock: [], grid: ["c.d", { folder: "Mathe", items: ["m.a", "m.c"] }], allApps: true }, { notInstalled: ["a.b", "m.b", "k.k", "m.a", "x.y"] });
    expect(onlyMissing(layout, tablet)).toEqual(["a.b", "m.b", "k.k"]);
    const next = takeOver(layout, tablet);
    expect(next).toEqual({ ...layout, dock: ["a.b"], grid: ["c.d", { folder: "Mathe", items: ["m.a", "m.c", "m.b"] }, "k.k"] });
    expect(difference(layout, next).gone).toEqual(["g.h"]);
    // Back onto its page, if there is one.
    const paged: Layout = { ...start, grid: ["c.d", "x.x", "g.h", "i.i"], breaks: ["g.h"] };
    const kept = takeOver(paged, found({ dock: [], grid: ["c.d", "g.h"], breaks: ["g.h"], allApps: true }, { notInstalled: ["x.x", "i.i"] }));
    expect(kept.grid).toEqual(["c.d", "x.x", "g.h", "i.i"]);
    expect(kept.breaks).toEqual(["g.h"]);
    const full = takeOver(layout, found({ dock: ["d.a", "d.b", "d.c", "d.d"], grid: [], allApps: true }, { notInstalled: ["a.b"] }));
    expect(full.dock).toHaveLength(4);
    expect(full.grid).toEqual(["a.b"]);
  });

  it("says what is different", () => {
    expect(change({})).toEqual(NONE);
    expect(isSame(change({}))).toBe(true);
    expect(change({ dock: ["a.b", "n.n"], grid: [grid[0]!, grid[1]!] })).toEqual({ ...NONE, added: ["n.n"], gone: ["g.h"] });
    expect(change({ dock: [], grid: ["a.b", ...grid] })).toEqual({ ...NONE, moved: ["a.b"] });
    expect(change({ grid: ["g.h", grid[1]!, "c.d"] })).toEqual({ ...NONE, sorted: true });
    expect(change({ grid: ["c.d", { folder: "Mathe", items: ["m.b", "m.a", "m.c"] }, "g.h"] })).toEqual({ ...NONE, sorted: true });
    expect(change({ grid: ["c.d", { folder: "Rechnen", items: ["m.a", "m.b", "m.c"] }, "g.h"] }))
      .toEqual({ ...NONE, moved: ["m.a", "m.b", "m.c"], newFolders: ["Rechnen"], goneFolders: ["Mathe"] });
    // Pages: the same entries, broken elsewhere.
    expect(change({ breaks: ["g.h"] })).toEqual({ ...NONE, pages: true });
    expect(difference({ ...start, breaks: ["g.h"] }, { ...start, breaks: ["g.h"] })).toEqual(NONE);
    expect(change({ allApps: false })).toEqual({ ...NONE, allApps: true });
    expect(difference(emptyLayout(), start).added).toHaveLength(6);
  });
});

describe("over the cable", () => {
  const home = { version: 1, home: { dock: ["a.b"] } };

  it("reads the arrangement and writes nothing", async () => {
    const tablet = new FakeTablet({ finished: true, arrangement: home });
    expect(readArrangement((await arrangementOf(tablet))!)).toEqual({ found: found({ dock: ["a.b"], grid: [], allApps: true }) });
    expect(tablet.commands).toEqual([["content", "read", "--uri", `content://${APP}.home/layout`]]);
    await restart(tablet);
    expect(tablet.commands.at(-1)).toEqual(["svc", "power", "reboot"]);
  });

  it("knows a tablet that gives no answer", async () => {
    expect(await arrangementOf(new FakeTablet({ finished: true }))).toBeNull();
    expect(await arrangementOf(new FakeTablet({ arrangement: home }))).toBeNull();
    expect(await arrangementOf(new FakeTablet({ override: () => ({ stdout: "" }) }))).toBeNull();
  });
});
