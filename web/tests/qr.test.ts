import { readFileSync, writeFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import type { ConfigFileName } from "../src/config/checks";
import { sortFiles, wifiOf } from "../src/config/package";
import { newSetupCode, qrText, seal } from "../src/installer/qr";

const text = (value: string) => new TextEncoder().encode(value);
const fixture = new URL("../../shared/qr-fixtures/sealed.json", import.meta.url);
interface Fixture { code: string; sealed: string; room: string; role: "teacher"; files: Record<string, string> }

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
  const plain = { room: content.room, role: content.role, files: content.files };
  const files = new Map(Object.entries(content.files).map(([name, value]) => [name as ConfigFileName, text(value)]));

  it("opens with its code only", async () => {
    const code = newSetupCode();
    const sealed = await seal({ room: content.room, role: content.role, files }, code);
    expect(await open(sealed, code)).toEqual(plain);
    await expect(open(sealed, newSetupCode())).rejects.toThrow();
    // The same content never looks the same.
    expect(await seal({ room: content.room, role: content.role, files }, code)).not.toBe(sealed);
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
