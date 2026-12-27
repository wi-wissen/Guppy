/*
 * The QR code for Android's setup assistant (docs/SETUP-PROTOCOL.md, "QR setup"). Everything but the Wi-Fi
 * is sealed with a setup code, because a QR code is easily photographed. :config opens it (QrSetup.kt).
 */
import type { ConfigFileName } from "../config/checks";
import type { Role } from "../config/package";
import { hasLayout, readLayout, withoutLayout } from "../layout/model";
import { APP } from "../tablet/parse";
import type { TabletRun } from "./known";

const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const CODE_LENGTH = 10;
const ROUNDS = 600_000;
const LABEL = new TextEncoder().encode("guppy-qr-1");
/** What a QR code can hold with the lowest error correction, less a little room. */
export const MAX_QR_BYTES = 2900;
/** Above this, tablets with a simple camera need several tries. */
export const EASY_QR_BYTES = 1500;

export interface QrContent {
  room: string;
  role: Role;
  /** Without device.json, which each tablet makes itself. */
  files: ReadonlyMap<ConfigFileName, Uint8Array>;
  /** The tablets that find their number by their serial number. */
  tablets?: readonly TabletRun[];
}

export interface WifiForQr {
  ssid: string;
  password: string;
  hidden: boolean;
}

/** 50 random bits, for example "7K3QX-9MB2D". */
export function newSetupCode(): string {
  const code = Array.from(crypto.getRandomValues(new Uint8Array(CODE_LENGTH)), (byte) => ALPHABET[byte % 32]).join("");
  return `${code.slice(0, 5)}-${code.slice(5)}`;
}

const base64url = (bytes: Uint8Array): string =>
  btoa(Array.from(bytes, (byte) => String.fromCharCode(byte)).join("")).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");

async function deflate(bytes: Uint8Array<ArrayBuffer>): Promise<Uint8Array<ArrayBuffer>> {
  return new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(new CompressionStream("deflate-raw"))).arrayBuffer());
}

/** Salt and iv are given only by the test, which compares with shared/qr-fixtures. */
export async function seal(
  content: QrContent, code: string,
  salt = crypto.getRandomValues(new Uint8Array(16)), iv = crypto.getRandomValues(new Uint8Array(12)),
): Promise<string> {
  const files = Object.fromEntries([...content.files].map(([name, bytes]) => [name, new TextDecoder().decode(bytes)]));
  const text = JSON.stringify({ room: content.room, role: content.role, files, ...(content.tablets?.length ? { tablets: content.tablets } : {}) });
  const password = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(code.toUpperCase().replace(/[\s-]/g, "")), "PBKDF2", false, ["deriveKey"]);
  const key = await crypto.subtle.deriveKey(
    { name: "PBKDF2", hash: "SHA-256", salt, iterations: ROUNDS }, password, { name: "AES-GCM", length: 256 }, false, ["encrypt"]);
  const data = await crypto.subtle.encrypt(
    { name: "AES-GCM", iv, additionalData: LABEL }, key, await deflate(new TextEncoder().encode(text)));
  return ["1", base64url(salt), base64url(iv), base64url(new Uint8Array(data))].join(".");
}

/** The text of the QR code. [signer]: SHA-256 of the signing certificate in hex. */
export function qrText(apk: URL, signer: string, wifi: WifiForQr | null, sealed: string): string {
  const key = (name: string) => `android.app.extra.PROVISIONING_${name}`;
  return JSON.stringify({
    [key("DEVICE_ADMIN_COMPONENT_NAME")]: `${APP}/${APP}.admin.AdminReceiver`,
    [key("DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION")]: apk.href,
    [key("DEVICE_ADMIN_SIGNATURE_CHECKSUM")]: base64url(Uint8Array.from(signer.match(/../g) ?? [], (hex) => parseInt(hex, 16))),
    [key("LEAVE_ALL_SYSTEM_APPS_ENABLED")]: true,
    ...(wifi ? {
      [key("WIFI_SSID")]: wifi.ssid,
      [key("WIFI_SECURITY_TYPE")]: wifi.password ? "WPA" : "NONE",
      ...(wifi.password ? { [key("WIFI_PASSWORD")]: wifi.password } : {}),
      ...(wifi.hidden ? { [key("WIFI_HIDDEN")]: true } : {}),
    } : {}),
    [key("ADMIN_EXTRAS_BUNDLE")]: { guppy: sealed },
  });
}

/**
 * The bytes of the code. The start screen and the app sets stay out of a code that gets too fine with them: with a
 * school server they come from there; without one, only if the code could not hold them at all.
 */
export async function bestQr(
  apk: URL, signer: string, wifi: WifiForQr | null, content: QrContent, code: string,
): Promise<{ bytes: Uint8Array; layoutLeftOut: boolean }> {
  const bytesOf = async (files: QrContent["files"]) =>
    new TextEncoder().encode(qrText(apk, signer, wifi, await seal({ ...content, files }, code)));
  const bytes = await bytesOf(content.files);
  const android = content.files.get("android.json");
  const layout = android && readLayout(android);
  if (bytes.length <= (content.files.has("server.json") ? EASY_QR_BYTES : MAX_QR_BYTES) || !layout || !hasLayout(layout)) {
    return { bytes, layoutLeftOut: false };
  }
  return { bytes: await bytesOf(new Map(content.files).set("android.json", withoutLayout(android))), layoutLeftOut: true };
}
