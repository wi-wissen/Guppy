/*
 * The QR code for Android's setup assistant (docs/SETUP-PROTOCOL.md, "QR setup"). The settings in it are open, or sealed
 * with a setup code, because a QR code is easily photographed. :config reads both (QrSetup.kt).
 */
import type { ConfigFileName } from "../config/checks";
import type { Role } from "../config/package";
import { hasLayout, readLayout, withoutLayout } from "../layout/model";
import { APP } from "../tablet/parse";

const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const CODE_LENGTH = 10;
const ROUNDS = 600_000;
const LABEL = new TextEncoder().encode("guppy-qr-1");
/** What a QR code can hold with the lowest error correction, less a little room. */
export const MAX_QR_BYTES = 2900;
/** Above this, tablets with a simple camera need several tries. */
export const EASY_QR_BYTES = 1500;

export interface QrContent {
  /** What is missing here the tablet asks for. Never a number without a room. */
  room?: string;
  number?: string;
  role: Role;
  /** The admin password as [hashPassword] makes it: the password itself is in no code. */
  admin: string;
  /** The main password, in the same way. */
  main: string;
  /** The tablet stays on the channel "testing". */
  testing?: boolean;
  /** Without device.json and admin.json. */
  files: ReadonlyMap<ConfigFileName, Uint8Array>;
}
/** Makes the text for the app out of the settings: [openText], or [seal] with a code. */
export type Packer = (content: QrContent) => Promise<string>;

/** Whether a code can be used without a setup code unless somebody chooses otherwise: for one tablet, for the whole school. */
export const OPEN_BY_DEFAULT = { tablet: true, school: false };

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

/** As PasswordHash.kt in the app stores it. */
export async function hashPassword(password: string, salt = crypto.getRandomValues(new Uint8Array(16))): Promise<string> {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(password.normalize("NFC")), "PBKDF2", false, ["deriveBits"]);
  const hash = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations: ROUNDS }, key, 256);
  const base64 = (bytes: Uint8Array) => btoa(String.fromCharCode(...bytes)).replace(/=+$/, "");
  return ["pbkdf2-sha256", ROUNDS, base64(salt), base64(new Uint8Array(hash))].join("$");
}

const pack = ({ room, number, role, admin, main, testing, files }: QrContent): Promise<Uint8Array<ArrayBuffer>> =>
  deflate(new TextEncoder().encode(JSON.stringify({
    ...(room ? { room, ...(number ? { number } : {}) } : {}), role, admin, main, ...(testing ? { updates: "testing" } : {}),
    files: Object.fromEntries([...files].map(([name, bytes]) => [name, new TextDecoder().decode(bytes)])),
  })));

/** Anyone can read this. */
export const openText: Packer = async (content) => `0.${base64url(await pack(content))}`;

/** Salt and iv are given only by the test, which compares with shared/qr-fixtures. */
export async function seal(
  content: QrContent, code: string,
  salt = crypto.getRandomValues(new Uint8Array(16)), iv = crypto.getRandomValues(new Uint8Array(12)),
): Promise<string> {
  const password = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(code.toUpperCase().replace(/[\s-]/g, "")), "PBKDF2", false, ["deriveKey"]);
  const key = await crypto.subtle.deriveKey(
    { name: "PBKDF2", hash: "SHA-256", salt, iterations: ROUNDS }, password, { name: "AES-GCM", length: 256 }, false, ["encrypt"]);
  const data = await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: LABEL }, key, await pack(content));
  return ["1", base64url(salt), base64url(iv), base64url(new Uint8Array(data))].join(".");
}

/** The text of the QR code. [signer]: SHA-256 of the signing certificate in hex. [packed]: the settings, null for the station. */
export function qrText(apk: URL, signer: string, wifi: WifiForQr | null, packed: string | null): string {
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
    ...(packed === null ? {} : { [key("ADMIN_EXTRAS_BUNDLE")]: { guppy: packed } }),
  });
}

/**
 * The bytes of the code. The start screen and the app sets stay out of a code that gets too fine with them: with a
 * school server they come from there; without one, only if the code could not hold them at all.
 */
export async function bestQr(
  apk: URL, signer: string, wifi: WifiForQr | null, content: QrContent, packer: Packer,
): Promise<{ bytes: Uint8Array; layoutLeftOut: boolean }> {
  const bytesOf = async (files: QrContent["files"]) =>
    new TextEncoder().encode(qrText(apk, signer, wifi, await packer({ ...content, files })));
  const bytes = await bytesOf(content.files);
  const android = content.files.get("android.json");
  const layout = android && readLayout(android);
  if (bytes.length <= (content.files.has("server.json") ? EASY_QR_BYTES : MAX_QR_BYTES) || !layout || !hasLayout(layout)) {
    return { bytes, layoutLeftOut: false };
  }
  return { bytes: await bytesOf(new Map(content.files).set("android.json", withoutLayout(android))), layoutLeftOut: true };
}
