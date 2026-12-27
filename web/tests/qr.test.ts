import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import type { ConfigFileName } from "../src/config/checks";
import { sortFiles, wifiOf } from "../src/config/package";
import { inventoryCsv } from "../src/installer/inventory";
import { readTablets, type TabletRun, tabletRuns } from "../src/installer/known";
import { newSetupCode, qrText, seal } from "../src/installer/qr";

const text = (value: string) => new TextEncoder().encode(value);
const fixture = new URL("../../shared/qr-fixtures/sealed.json", import.meta.url);
interface Fixture { code: string; sealed: string; room: string; role: "teacher"; files: Record<string, string>; tablets: TabletRun[] }

const bytes = (part: string) => new Uint8Array(Buffer.from(part, "base64url"));

/** What the app does (QrSetup.kt), written down a second time from docs/SETUP-PROTOCOL.md. */
async function open(sealed: string, code: string): Promise<unknown> {
  const [version, salt, iv, data] = sealed.split(".");
  expect(version).toBe("1");
  const password = await crypto.subtle.importKey("raw", text(code.replace("-", "")), "PBKDF2", false, ["deriveKey"]);
  const key = await crypto.subtle.deriveKey(
    { name: "PBKDF2", hash: "SHA-256", salt: bytes(salt!), iterations: 600_000 }, password, { name: "AES-GCM", length: 256 }, false, ["decrypt"]);
  const packed = await crypto.subtle.decrypt({ name: "AES-GCM", iv: bytes(iv!), additionalData: text("guppy-qr-1") }, key, bytes(data!));
  return new Response(new Blob([packed]).stream().pipeThrough(new DecompressionStream("deflate-raw"))).json();
}

describe("the sealed configuration", () => {
  const content = JSON.parse(readFileSync(fixture, "utf8")) as Fixture;
  const { tablets } = content;
  const plain = { room: content.room, role: content.role, files: content.files, tablets };
  const files = new Map(Object.entries(content.files).map(([name, value]) => [name as ConfigFileName, text(value)]));

  it("opens with its code only", async () => {
    const code = newSetupCode();
    const sealed = await seal({ room: content.room, role: content.role, files, tablets }, code);
    expect(await open(sealed, code)).toEqual(plain);
    await expect(open(sealed, newSetupCode())).rejects.toThrow();
    // The same content never looks the same.
    expect(await seal({ room: content.room, role: content.role, files, tablets }, code)).not.toBe(sealed);
    if (process.env.GUPPY_WRITE_QR_FIXTURE) writeFileSync(fixture, `${JSON.stringify({ ...plain, code, sealed }, null, 2)}\n`);
  });

  it("fits the shared fixture", async () => {
    expect(await open(content.sealed, content.code)).toEqual(plain);
  });

  it("has codes that can be read aloud", () => {
    const codes = Array.from({ length: 200 }, newSetupCode);
    for (const code of codes) expect(code).toMatch(/^[0-9A-HJKMNP-TV-Z]{5}-[0-9A-HJKMNP-TV-Z]{5}$/);
    expect(new Set(codes).size).toBe(200);
  });
});

describe("the list of tablets", () => {
  const read = async (...lines: string[]) => (await readTablets(["Name;Seriennummer", ...lines].join("\r\n")))!;

  it("takes inventory.csv and a list a school has written", async () => {
    const own = inventoryCsv([{ name: "r204-07", model: 'Tab "A"; 11', serial: "R52X", version: "1", date: new Date(0) }], false);
    for (const text of [own, "serial number,name\nr52x ,R204-07\n", '\ufeffName\tSerial\n"r204-07"\t"R52X"\n\n', "Raum;NAME;Seriennummer\n1;r204-07;R52X\n;;\n"]) {
      const list = await readTablets(text);
      expect(list, text).toMatchObject({ problems: [], tablets: [{ line: 2, room: "r204", number: "07", serial: "R52X" }] });
    }
    for (const text of ["", "Name", "Name;Raum\nr1-1;2", 'Name;Serial\n"r1-1;2']) expect(await readTablets(text), text).toBeNull();
  });

  it("says which lines are wrong", async () => {
    const list = await read("r1-01;A", "r1;B", ";C", "r1-02;", "r1-03;1,23457E+14", "r1-01;D", "r1-04;a", "r1-05;E", `${"r".repeat(62)}-1;F`);
    expect(list.problems).toEqual([
      { line: 3, code: "name", other: 0 }, { line: 4, code: "name", other: 0 }, { line: 5, code: "serial", other: 0 },
      { line: 6, code: "damaged", other: 0 }, { line: 7, code: "same_name", other: 2 }, { line: 8, code: "same_serial", other: 2 },
      { line: 10, code: "name", other: 0 },
    ]);
  });

  it("refuses two serial numbers with the same mark", async () => {
    const seen = new Map<string, string>();
    let pair: string[] = [];
    // Among 200,000 there are about five such pairs.
    for (let at = 0; !pair.length; at++) {
      const serial = `R52X${at}`;
      const mark = createHash("sha256").update(serial).digest("hex").slice(0, 8);
      if (seen.has(mark)) pair = [seen.get(mark)!, serial];
      seen.set(mark, serial);
    }
    expect((await read(`r1-01;${pair[0]}`, `r1-02;${pair[1]}`)).problems).toEqual([{ line: 3, code: "same_mark", other: 2 }]);
  });

  it("counts as the app does", async () => {
    const names = ["r205-1", "r204-10", "r204-09", "r204-08", "r204-a7", "r204-100", "r204-99", "r204-9", "r204-12"];
    const { tablets } = await read(...names.map((name, at) => `${name};S${at}`));
    const runs = await tabletRuns(tablets);
    const mark = (...at: number[]) => Buffer.concat(at.map((it) => createHash("sha256").update(`S${it}`).digest().subarray(0, 4))).toString("base64url");
    expect(runs).toEqual([
      ["r204", "08", mark(3)], ["r204", "9", mark(7)], ["r204", "09", mark(2, 1)], ["r204", "12", mark(8)], ["r204", "99", mark(6, 5)],
      ["r204", "a7", mark(4)], ["r205", "1", mark(0)],
    ]);
  });
});

describe("the QR code", () => {
  const apk = new URL("https://example.org/guppy/apk/guppy-stable.apk");

  it("has the keys Android's assistant reads", () => {
    const wifi = { ssid: "Schule", password: "example-wifi", hidden: true };
    expect(JSON.parse(qrText(apk, "00ff".repeat(16), wifi, "1.a.b.c"))).toEqual({
      "android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME":
        "io.github.wi_wissen.goldfish/io.github.wi_wissen.goldfish.admin.AdminReceiver",
      "android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION": apk.href,
      "android.app.extra.PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM": "AP8A_wD_AP8A_wD_AP8A_wD_AP8A_wD_AP8A_wD_AP8",
      "android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED": true,
      "android.app.extra.PROVISIONING_WIFI_SSID": "Schule",
      "android.app.extra.PROVISIONING_WIFI_SECURITY_TYPE": "WPA",
      "android.app.extra.PROVISIONING_WIFI_PASSWORD": "example-wifi",
      "android.app.extra.PROVISIONING_WIFI_HIDDEN": true,
      "android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE": { guppy: "1.a.b.c" },
    });
  });

  it("says that an open network is open, and nothing without one", () => {
    const open = qrText(apk, "", { ssid: "Gast", password: "", hidden: false }, "x");
    expect(open).toContain('WIFI_SECURITY_TYPE":"NONE"');
    expect(open).not.toMatch(/WIFI_PASSWORD|WIFI_HIDDEN/);
    expect(qrText(apk, "", null, "x")).not.toContain("WIFI");
    expect(wifiOf(text('{"version":1,"wifi":{"ssid":"A"}}'))).toEqual({ ssid: "A", password: "", hidden: false });
    expect(wifiOf(text('{"version":1}'))).toBeNull();
  });
});

it("sorts chosen files by what they are", async () => {
  const files = ["device.json", "a.png", "rooms.json", "x.txt", "y.zip"].map((name) => ({ name, bytes: text("{}") }));
  const sorted = await sortFiles(files);
  expect([...sorted.config.keys()]).toEqual(["device.json"]);
  expect([sorted.picture?.name, sorted.goldfish, sorted.unknown, sorted.brokenZips]).toEqual(["a.png", ["rooms.json"], ["x.txt"], ["y.zip"]]);
});
