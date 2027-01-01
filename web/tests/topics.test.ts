import { describe, expect, it } from "vitest";
import { checkFile } from "../src/config/package";
import { newPairingKey, newSchoolKey } from "../src/config/school-key";
import {
  dataOf, isChanged, isReadable, newService, packageFrom, readApps, readDesktop, readPasswords, readSchoolKey, readServer, readServices, readWifi,
  withScheme, writeApps, writeDesktop, writePasswords, writeSchoolKey, writeServer, writeServices, writeWifi,
} from "../src/config/topics";
import { readZip, writeZip } from "../src/config/zip";

const file = (data: unknown) => new TextEncoder().encode(JSON.stringify(data));

describe("forms", () => {
  it("write nothing for the standard", () => {
    expect([
      writePasswords({ admin: "", main: "" }), writeWifi(readWifi(null)), writeApps(readApps(null), null), writeDesktop(readDesktop(null), null), writeServices([]),
      writeServices([newService()]), writeSchoolKey(" \n"), writeServer({ key: "", server: "" }),
    ]).toEqual(Array(8).fill(null));
  });

  it("read back what they write", () => {
    const wifi = { ssid: "School", password: "long enough", hidden: true };
    expect(readWifi(writeWifi(wifi))).toEqual(wifi);
    for (const it of [{ admin: "  a b ", main: "c" }, { admin: "", main: "c" }]) expect(readPasswords(writePasswords(it))).toEqual(it);
    const services = [{ name: "Cloud", domain: "school.example", drives: [{ name: "Home", url: "davs://x.example/{user}", personal: true }] }];
    expect(readServices(writeServices(services))).toEqual(services);
    expect(checkFile("netdrives.json", writeServices(services)!)).toEqual([]);
  });

  it("keep what they do not know", () => {
    const settings = { IncognitoModeAvailability: 1 };
    const before = file({ version: 1, kiosk: { enabled: false }, add: [{ package: "org.a.b", source: "fdroid", notifications: true, settings }] });
    const apps = readApps(before);
    apps.removed.push("music");
    expect(dataOf("android.json", writeApps(apps, before))).toEqual({
      version: 1, kiosk: { enabled: false }, add: [{ package: "org.a.b", source: "fdroid", notifications: true, settings }], remove: ["music"],
    });
    const desktop = file({ version: 1, pointer: { mouse_speed: 0.5 }, layout: "dock", appearance: { wallpaper: "beach", accent: "red" } });
    expect(dataOf("desktop.json", writeDesktop({ ...readDesktop(desktop), accent: "" }, desktop))).toEqual({
      version: 1, pointer: { mouse_speed: 0.5 }, layout: "dock", appearance: { wallpaper: "beach" },
    });
  });

  it("have an app on request only where the school asks for it", () => {
    expect(readApps(null).extra).toEqual([]);
    const wanted = writeApps({ ...readApps(null), extra: ["music-studio"] }, null)!;
    expect(dataOf("android.json", wanted)).toEqual({ version: 1, extra: ["music-studio"] });
    expect([checkFile("android.json", wanted), readApps(wanted).extra, isChanged("apps", wanted)]).toEqual([[], ["music-studio"], true]);
    expect(writeApps({ ...readApps(wanted), extra: [] }, wanted)).toBeNull();
    expect(dataOf("android.json", writeApps({ ...readApps(wanted), whole: true }, wanted))).toEqual({ version: 1, apps: [] });
  });

  it("change between a list of one's own and the standard list", () => {
    const own = file({ version: 1, apps: [{ package: "org.a.b", source: "https://a.example/b.apk", signer: "ab".repeat(32) }] });
    const apps = readApps(own);
    expect(apps).toMatchObject({ whole: true, own: [{ from: "address", address: "https://a.example/b.apk" }] });
    expect(writeApps(apps, own)).not.toBeNull();
    const after = writeApps({ ...apps, whole: false }, own)!;
    expect(dataOf("android.json", after)).toHaveProperty("add");
    expect(checkFile("android.json", after)).toEqual([]);
    // An empty list of one's own is not the standard.
    expect(dataOf("android.json", writeApps({ whole: true, removed: [], extra: [], own: [], themed: false }, null))).toEqual({ version: 1, apps: [] });
    const themed = writeApps({ ...readApps(null), themed: true }, null)!;
    expect(dataOf("android.json", themed)).toEqual({ version: 1, themed_icons: true });
    expect([checkFile("android.json", themed), readApps(themed).themed, isChanged("apps", themed)]).toEqual([[], true, true]);
    expect(writeApps({ ...readApps(themed), themed: false }, themed)).toBeNull();
  });

  it("know addresses as people type them", () => {
    expect(["www.school.example", "https://a.example", "smb://x", "a b.example", "school.example/a?b"].map(withScheme))
      .toEqual(["https://www.school.example", "https://a.example", "smb://x", "a b.example", "https://school.example/a?b"]);
    expect(["https://f-droid.org/packages/org.krita/", "https://f-droid.org/zh_Hans/packages/org.a_b.c", " org.krita ", "https://example.org/packages/x"].map(packageFrom))
      .toEqual(["org.krita", "org.a_b.c", "org.krita", "https://example.org/packages/x"]);
  });

  it("say which part of android.json is changed, and what cannot be shown", () => {
    const layout = file({ version: 1, home: { dock: ["org.a.b"] } });
    expect([isChanged("apps", layout), isChanged("layout", layout), isChanged("layout", null), isChanged("apps", file({ version: 1, remove: ["music"] }))])
      .toEqual([false, true, false, true]);
    expect([isChanged("classroom", null), isChanged("classroom", file({ version: 1, private_key: "x" }))]).toEqual([true, false]);
    expect([isReadable("android.json", new TextEncoder().encode("{")), isReadable("android.json", file([])), isReadable("netdrives.json", file([])), isReadable("server.json", null)])
      .toEqual([false, false, true, true]);
  });

  it("make keys that pass the rules, never the same twice", async () => {
    const keys = [await newSchoolKey(), await newSchoolKey()];
    expect(keys[0]).not.toBe(keys[1]);
    for (const key of keys) expect(checkFile("classroom.json", writeSchoolKey(key)!)).toEqual([]);
    expect(readSchoolKey(writeSchoolKey(keys[0]!))).toBe(keys[0]);
    const server = { key: newPairingKey(), server: "r12-01" };
    expect(checkFile("server.json", writeServer(server)!)).toEqual([]);
    expect(readServer(writeServer(server))).toEqual(server);
  });

  it("go into a ZIP and come out of it", async () => {
    const files = [{ name: "admin.json", bytes: file({ a: "ä" }) }, { name: "Schüler.png", bytes: Uint8Array.of(1, 2, 3) }];
    expect(await readZip(writeZip(files, new Date(2026, 11, 28, 1, 2, 4)))).toEqual(files);
  });
});
