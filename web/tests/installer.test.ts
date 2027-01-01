import { describe, expect, it } from "vitest";
import { appsWithoutSigner, deviceFile, fileKind, identityFrom, isOnTesting, openDrives, toUtf8, unpack, wallpaperName } from "../src/config/package";
import { addEntry, inventoryCsv, nextNumber, parseInventory } from "../src/installer/inventory";
import { loadApk, loadReleases, looksLikeApk, ReleaseError, sha256 } from "../src/installer/release";
import { deflateRawSync } from "node:zlib";

const text = (value: string) => new TextEncoder().encode(value);
const entry = { name: "r1-01", model: "Pixel Tablet", serial: "A1", version: "1.0", date: new Date(2026, 11, 27, 9, 5) };

describe("numbers", () => {
  it.each([["07", "08"], ["9", "10"], ["99", "100"], ["a9", "a10"], ["009", "010"], ["x", "x"], ["", ""],
    ["99999999999999999999", "100000000000000000000"]])("%s is followed by %s", (now, next) => {
    expect(nextNumber(now)).toBe(next);
  });
});

describe("inventory.csv", () => {
  it("has the separator of the language", () => {
    expect(inventoryCsv([entry], true)).toBe(
      '\ufeff"Name";"Modell";"Seriennummer";"Version";"Datum"\r\n"r1-01";"Pixel Tablet";"A1";"1.0";"2026-12-27 09:05"\r\n');
    expect(inventoryCsv([entry], false)).toContain('"r1-01","Pixel Tablet"');
  });
  it("cannot smuggle a formula or a new line in", () => {
    const csv = inventoryCsv([{ ...entry, model: '=cmd|"x"\n!A1' }], false);
    expect(csv).toContain(`"'=cmd|""x"" !A1"`);
  });
  it("reads its own list back, also from a spreadsheet", () => {
    const odd = { ...entry, serial: "B;2", model: '=a "b", c' };
    for (const german of [true, false]) expect(parseInventory(inventoryCsv([entry, odd], german))).toEqual([entry, odd]);
    expect(parseInventory(inventoryCsv([entry], true).replaceAll('"', ""))).toEqual([entry]);
    for (const other of ["", "a,b", "Name;Raum\nx;y", inventoryCsv([entry], true) + '"x"\r\n']) expect(parseInventory(other), other).toBeNull();
  });
  it("keeps one line per tablet", () => {
    expect(addEntry([entry], { ...entry, name: "r1-02" }).map((it) => it.name)).toEqual(["r1-02"]);
    expect(addEntry([entry], { ...entry, serial: "B" })).toHaveLength(2);
  });
});

describe("the files of a school", () => {
  it("knows files by their names", () => {
    expect(fileKind("Device.JSON.txt")).toEqual({ kind: "config", target: "device.json" });
    expect(fileKind("Schule.JPG")).toEqual({ kind: "picture" });
    expect(fileKind("rooms.json")).toEqual({ kind: "goldfish" });
    expect(fileKind("notes.txt")).toEqual({ kind: "unknown" });
  });
  it("writes device.json for each tablet and keeps the other keys", () => {
    const loaded = text('{"version":1,"room":" R9 ","number":"3","updates":"testing","role":"teacher"}');
    expect(identityFrom(loaded)).toEqual({ room: "r9", number: "3", role: "teacher" });
    expect(JSON.parse(new TextDecoder().decode(deviceFile({ room: " R1", number: "04", role: "pupil" }, loaded))))
      .toEqual({ version: 1, room: "r1", number: "04", updates: "testing", role: "pupil" });
    expect(identityFrom(text("{"))).toEqual({});
  });
  it("keeps a tablet on the test version only if somebody has chosen it", () => {
    const made = (loaded?: string, testing?: boolean) => deviceFile({ room: "r1", number: "04", role: "pupil" }, loaded ? text(loaded) : undefined, testing);
    expect([made(), made(undefined, true), made('{"updates":"testing"}'), made('{"updates":"stable"}'), made('{"updates":"stable"}', true)].map(isOnTesting))
      .toEqual([false, true, true, false, true]);
    expect(new TextDecoder().decode(made())).not.toContain("updates");
    expect(isOnTesting(undefined)).toBe(false);
  });
  it("sends plain UTF-8", () => {
    expect(toUtf8("device.json", Uint8Array.of(0xff, 0xfe, 0x7b, 0, 0x7d, 0))).toEqual(text("{}"));
  });
  it("names the apps whose first installation needs the internet", () => {
    const apps = `[{"package":"a.b","source":"fdroid"},{"package":"a.c","source":"fdroid","signer":"x"},{"package":"a.d","source":"server"},1]`;
    expect(appsWithoutSigner(text(`{"version":1,"apps":${apps}}`))).toEqual(["a.b"]);
    for (const other of ["", "{}", "[1]", '{"apps":{}}', '{"apps":[{"source":"fdroid"}]}']) expect(appsWithoutSigner(text(other))).toEqual([]);
  });
  it("names drives that send the password readable", () => {
    const drives = '[{"name":"a","url":"dav://x/"},{"name":"b","url":"davs://x/"},{"name":"c","url":"DAV://x/"},{"name":"d","url":"smb://x/y"}]';
    expect(openDrives(text(`{"version":1,"services":[{"name":"s","drives":${drives}}]}`))).toEqual(["a", "c"]);
    expect(openDrives(text(`[{"name":"s","drives":${drives}}]`))).toEqual(["a", "c"]);
    for (const other of ["", "{}", "[1]", '[{"drives":[1,{}]}]', '{"services":{}}']) expect(openDrives(text(other))).toEqual([]);
  });
  it("finds the name of the picture", () => {
    expect(wallpaperName(new Map([["desktop.json", text('{"version":1,"wallpaper":"a.jpg"}')]]))).toBe("a.jpg");
    expect(wallpaperName(new Map())).toBeNull();
  });
});

/** A ZIP with one packed and one plain entry. */
function zip(entries: [string, Uint8Array, boolean][]): Uint8Array {
  const parts: Buffer[] = [];
  const directory: Buffer[] = [];
  let at = 0;
  for (const [name, content, packed] of entries) {
    const body = packed ? deflateRawSync(content) : Buffer.from(content);
    const label = Buffer.from(name);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(label.length, 26);
    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(packed ? 8 : 0, 10);
    central.writeUInt32LE(body.length, 20);
    central.writeUInt16LE(label.length, 28);
    central.writeUInt32LE(at, 42);
    parts.push(local, label, body);
    directory.push(central, label);
    at += local.length + label.length + body.length;
  }
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(entries.length, 10);
  end.writeUInt32LE(at, 16);
  return new Uint8Array(Buffer.concat([...parts, ...directory, end]));
}

describe("ZIP files", () => {
  it("are unpacked without their folders", async () => {
    const files = await unpack([{ name: "a.zip", bytes: zip([
      ["school/device.json", text("{}"), true], ["school/", text(""), false], ["../admin.json", text("[]"), false],
      ["__MACOSX/x.json", text("x"), false],
    ]) }]);
    expect(files.map((it) => [it.name, new TextDecoder().decode(it.bytes)])).toEqual([["device.json", "{}"], ["admin.json", "[]"]]);
  });
  it("stop growing at the limit", async () => {
    const [bomb] = await unpack([{ name: "a.zip", bytes: zip([["a.png", new Uint8Array(30 * 1024 * 1024), true]]) }]);
    expect(bomb!.bytes.length).toBe(20 * 1024 * 1024 + 1);
  });
  it("stay as they are when damaged", async () => {
    expect(await unpack([{ name: "a.zip", bytes: text("PK") }])).toHaveLength(1);
  });
});

describe("the app from this site", () => {
  const base = new URL("https://example.org/guppy/");
  const apk = Uint8Array.of(0x50, 0x4b, 3, 4, 9);
  const answer = (body: BodyInit | null, status = 200): typeof fetch => async () => new Response(body, { status });

  it("reads the channels and ignores what it does not understand", async () => {
    const release = { version: "1.0", code: 1, file: "guppy-1.0.apk", size: 5, sha256: await sha256(apk) };
    const data = JSON.stringify({ stable: release, testing: { ...release, file: "../x.apk" }, other: release });
    expect(await loadReleases(base, answer(data))).toEqual({ releases: { stable: release }, signer: "" });
    expect(await loadReleases(base, answer("", 404))).toEqual({ releases: {}, signer: "" });
    expect((await loadReleases(base, answer(JSON.stringify({ signer: "ab".repeat(32) })))).signer).toBe("ab".repeat(32));
    await expect(loadReleases(base, answer("", 500))).rejects.toThrow(ReleaseError);
    expect(await loadApk(base, release, answer(apk))).toEqual(apk);
    await expect(loadApk(base, { ...release, sha256: "0".repeat(64) }, answer(apk))).rejects.toThrow("checksum");
    await expect(loadApk(base, release, answer("", 404))).rejects.toThrow(ReleaseError);
  });
  it("recognises an APK", () => {
    expect(looksLikeApk(apk)).toBe(true);
    expect(looksLikeApk(text("<html>"))).toBe(false);
  });
});
