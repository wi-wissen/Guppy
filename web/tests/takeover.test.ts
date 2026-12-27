import { describe, expect, it } from "vitest";
import { APP } from "../src/config/checks";
import { emptyLayout, itemKey, type Layout } from "../src/layout/model";
import { type Arrangement, difference, isSame, readArrangement, strangers, takeOver } from "../src/layout/takeover";

const file = (data: unknown) => new TextEncoder().encode(JSON.stringify(data));
const read = (home: unknown, more = {}) => readArrangement(file({ version: 1, home, ...more }));
const start: Layout = {
  dock: ["a.b"], grid: ["c.d", { folder: "Mathe", items: ["m.a", "m.b", "m.c"] }, "g.h"], allApps: true, sets: [{ name: "Test", items: ["m.a"] }],
  kiosk: { enabled: true, items: ["m.a"] },
};
const { dock, grid, allApps } = start;
const change = (after: Partial<Arrangement>) => difference(start, { ...start, ...after });
const NONE = { added: [], gone: [], moved: [], newFolders: [], goneFolders: [], sorted: false, allApps: false };

describe("what a tablet hands out", () => {
  it("is read with the rules of android.json", () => {
    expect(read({ dock, grid, all_apps: true })).toEqual({ arrangement: { dock, grid, allApps } });
    expect(read({ dock: [], grid: ["c.d", { folder: "x", items: [APP] }], all_apps: false })).toEqual({ arrangement: { dock: [], grid: ["c.d"], allApps: false } });
  });

  it("can be nothing", () => {
    expect(readArrangement(file({ version: 1 }))).toEqual({ arrangement: null });
    expect(read({ dock: [], grid: [], all_apps: true })).toEqual({ arrangement: null });
  });

  it("is refused with any other key, too large, or broken", () => {
    const code = (bytes: Uint8Array) => {
      const found = readArrangement(bytes);
      return "problems" in found ? found.problems.map((it) => it.code) : "read";
    };
    expect(code(file({ version: 1, apps: [], home: { dock } }))).toEqual(["unknown_key"]);
    expect(code(file({ version: 1, home: { dock }, name: "R1-03" }))).toEqual(["unknown_key"]);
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

describe("taking it over", () => {
  it("changes nothing but the start screen", () => {
    const before = JSON.stringify(start);
    expect(takeOver(start, { dock: ["x.y"], grid: ["m.a"], allApps: false })).toEqual({ ...start, dock: ["x.y"], grid: ["m.a"], allApps: false });
    expect(JSON.stringify(start)).toBe(before);
  });

  it("names what nobody here knows, and can leave it out", () => {
    const android = file({ version: 1, apps: [{ package: "c.d", source: "fdroid" }] });
    const desktop = file({ version: 1, bookmarks: [{ title: "Moodle", url: "https://moodle.example.org" }] });
    const brought: Arrangement = {
      dock: ["https://moodle.example.org/"], grid: ["c.d", "com.android.camera2", { folder: "Neu", items: ["https://fremd.example.org"] }, "a.b"], allApps: true,
    };
    const found = strangers(brought, android, desktop, start);
    expect(found.map((it) => it.item)).toEqual(["com.android.camera2", "https://fremd.example.org"]);
    const next = takeOver(start, brought, found.map((it) => itemKey(it.item)));
    expect(next.grid).toEqual(["c.d", "a.b"]);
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
    expect(change({ allApps: false })).toEqual({ ...NONE, allApps: true });
    expect(difference(emptyLayout(), start).added).toHaveLength(6);
  });
});
