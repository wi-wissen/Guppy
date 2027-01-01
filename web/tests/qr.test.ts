import { readFileSync, writeFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import type { ConfigFileName } from "../src/config/checks";
import { sortFiles, wifiOf } from "../src/config/package";
import { hashPassword, newSetupCode, openText, type QrContent, qrText, seal } from "../src/installer/qr";

const text = (value: string) => new TextEncoder().encode(value);
const fixture = new URL("../../shared/qr-fixtures/codes.json", import.meta.url);
interface Content { room?: string; number?: string; role: "pupil" | "teacher"; admin: string; main: string; updates?: "testing"; files: Record<string, string> }
interface Fixture { password: string; mainPassword: string; codes: { name: string; code: string | null; text: string; content: Content }[] }

const bytes = (part: string) => new Uint8Array(Buffer.from(part, "base64url"));
const inflate = (packed: BlobPart) => new Response(new Blob([packed]).stream().pipeThrough(new DecompressionStream("deflate-raw"))).json();

/** What the app does (QrSetup.kt), written down a second time from docs/SETUP-PROTOCOL.md. */
async function open(packed: string, code: string | null): Promise<unknown> {
  const [version, ...parts] = packed.split(".");
  expect(version).toBe(code === null ? "0" : "1");
  if (code === null) return inflate(bytes(parts[0]!));
  const [salt, iv, data] = parts;
  const password = await crypto.subtle.importKey("raw", text(code.replace("-", "")), "PBKDF2", false, ["deriveKey"]);
  const key = await crypto.subtle.deriveKey(
    { name: "PBKDF2", hash: "SHA-256", salt: bytes(salt!), iterations: 600_000 }, password, { name: "AES-GCM", length: 256 }, false, ["decrypt"]);
  return inflate(await crypto.subtle.decrypt({ name: "AES-GCM", iv: bytes(iv!), additionalData: text("guppy-qr-1") }, key, bytes(data!)));
}
const contentOf = ({ files, updates, ...rest }: Content): QrContent =>
  ({ ...rest, testing: updates === "testing", files: new Map(Object.entries(files).map(([name, value]) => [name as ConfigFileName, text(value)])) });

describe("the settings in the code", () => {
  const { password, mainPassword, codes } = JSON.parse(readFileSync(fixture, "utf8")) as Fixture;

  it("open with their code only, or without one", async () => {
    const plain = codes[0]!.content;
    const content = contentOf(plain);
    const code = newSetupCode();
    const sealed = await seal(content, code);
    expect(await open(sealed, code)).toEqual(plain);
    await expect(open(sealed, newSetupCode())).rejects.toThrow();
    // The same content never looks the same.
    expect(await seal(content, code)).not.toBe(sealed);
    expect(await open(await openText(content), null)).toEqual(plain);
    if (process.env.GUPPY_WRITE_QR_FIXTURE) {
      const written = await Promise.all(codes.map(async (it) => ({ ...it, text: await (it.code ? seal(contentOf(it.content), it.code) : openText(contentOf(it.content))) })));
      writeFileSync(fixture, `${JSON.stringify({ password, mainPassword, codes: written }, null, 2)}\n`);
    }
  });

  it.each(codes)("fit the shared fixture: $name", async ({ code, text: packed, content }) => {
    expect(await open(packed, code)).toEqual(content);
  });

  it("never have a number without a room, or an empty name", async () => {
    const content = contentOf({ role: "pupil", admin: "x", main: "y", files: {} });
    expect(await open(await openText({ ...content, number: "07" }), null)).toEqual({ role: "pupil", admin: "x", main: "y", files: {} });
    expect(await open(await openText({ ...content, room: "", number: "" }), null)).toEqual({ role: "pupil", admin: "x", main: "y", files: {} });
  });

  it("hold both passwords as the app stores them", async () => {
    for (const [stored, typed] of [[codes[0]!.content.admin, password], [codes[0]!.content.main, mainPassword]] as const) {
      const [name, rounds, salt, hash] = stored.split("$");
      expect([name, rounds, bytes(salt!).length, bytes(hash!).length]).toEqual(["pbkdf2-sha256", "600000", 16, 32]);
      expect(await hashPassword(typed, new Uint8Array(Buffer.from(salt!, "base64")))).toBe(stored);
    }
    // Composed or decomposed: the keyboard decides, the password is the same.
    expect(await hashPassword("u\u0308", new Uint8Array(16))).toBe(await hashPassword("ü", new Uint8Array(16)));
    expect(await hashPassword("a")).not.toBe(await hashPassword("a"));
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
