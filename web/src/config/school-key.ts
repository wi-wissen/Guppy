/*
 * The structure of the school's key in classroom.json: an OpenSSH Ed25519
 * private key without passphrase (PROTOCOL.key of OpenSSH). Only the format
 * is read, nothing is computed. Follows parse_school_key of Goldfish OS.
 */
import { strip } from "./json";

const BEGIN = "-----BEGIN OPENSSH PRIVATE KEY-----";
const END = "-----END OPENSSH PRIVATE KEY-----";

export class KeyFormatError extends Error {
  readonly en: string;
  readonly de: string;
  constructor(en: string, de: string) {
    super("key format");
    this.en = en;
    this.de = de;
  }
}

const damaged = () => new KeyFormatError("the key is damaged.", "der Schlüssel ist beschädigt.");

const same = (a: Uint8Array, b: Uint8Array) => a.length === b.length && a.every((value, i) => value === b[i]);
const isText = (bytes: Uint8Array, text: string) => same(bytes, new TextEncoder().encode(text));

/** Reads the strings of the SSH wire format (RFC 4251): uint32 length, bytes. */
class Reader {
  pos = 0;
  readonly bytes: Uint8Array;
  constructor(bytes: Uint8Array) {
    this.bytes = bytes;
  }
  string(): Uint8Array {
    const { bytes, pos } = this;
    const cut = () => new KeyFormatError("the key is cut off.", "der Schlüssel ist abgeschnitten.");
    if (pos + 4 > bytes.length) throw cut();
    const length = new DataView(bytes.buffer, bytes.byteOffset).getUint32(pos);
    if (pos + 4 + length > bytes.length) throw cut();
    this.pos = pos + 4 + length;
    return bytes.subarray(pos + 4, this.pos);
  }
}

const MAGIC = "openssh-key-v1\0";
const hex = (bytes: Uint8Array): string => Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");

/** The 32 bytes of the public key in hex. Throws KeyFormatError unless the text is a usable school key. */
export function parseSchoolKey(text: string): string {
  const lines = strip(text.replaceAll("\r\n", "\n")).split("\n").map(strip);
  if (lines.length < 3 || lines[0] !== BEGIN || lines.at(-1) !== END) {
    throw new KeyFormatError(`the key must start with ${BEGIN} and end with ${END}.`,
      `der Schlüssel muss mit ${BEGIN} beginnen und mit ${END} enden.`);
  }
  const body = lines.slice(1, -1).join("");
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(body) || body.length % 4) {
    throw new KeyFormatError("the key contains characters that do not belong to it (copied completely?).",
      "der Schlüssel enthält Zeichen, die nicht dazugehören (vollständig kopiert?).");
  }
  const data = Uint8Array.from(atob(body), (c) => c.charCodeAt(0));
  if (!isText(data.subarray(0, MAGIC.length), MAGIC)) {
    throw new KeyFormatError("this is not an OpenSSH private key.", "das ist kein privater OpenSSH-Schlüssel.");
  }
  const outer = new Reader(data);
  outer.pos = MAGIC.length;
  const cipher = outer.string();
  const kdf = outer.string();
  outer.string();
  if (!isText(cipher, "none") || !isText(kdf, "none")) {
    throw new KeyFormatError(
      'the key is protected with a passphrase. Create it without one (the configuration editor does, or ssh-keygen -N "").',
      'der Schlüssel ist mit einer Passphrase geschützt. Bitte ohne erzeugen (der Konfigurationseditor tut das, oder ssh-keygen -N "").');
  }
  if (!same(data.subarray(outer.pos, outer.pos + 4), Uint8Array.of(0, 0, 0, 1))) {
    throw new KeyFormatError("the file must hold exactly one key.", "die Datei muss genau einen Schlüssel enthalten.");
  }
  outer.pos += 4;
  const publicKey = new Reader(outer.string());
  const secretPart = outer.string();
  if (!isText(publicKey.string(), "ssh-ed25519")) {
    throw new KeyFormatError("the key is not an Ed25519 key (ssh-keygen -t ed25519).",
      "der Schlüssel ist kein Ed25519-Schlüssel (ssh-keygen -t ed25519).");
  }
  const point = publicKey.string();
  if (point.length !== 32 || outer.pos !== data.length) throw damaged();
  if (secretPart.length < 8 || !same(secretPart.subarray(0, 4), secretPart.subarray(4, 8))) throw damaged();
  const inner = new Reader(secretPart);
  inner.pos = 8;
  const innerType = inner.string();
  const innerPoint = inner.string();
  const secret = inner.string();
  if (!isText(innerType, "ssh-ed25519") || !same(innerPoint, point) || secret.length !== 64 ||
      !same(secret.subarray(32), point)) throw damaged();
  return hex(point);
}

const fromBase64 = (text: string): Uint8Array | null =>
  /^[A-Za-z0-9+/]+={0,2}$/.test(text) && text.length % 4 === 0 ? Uint8Array.from(atob(text), (c) => c.charCodeAt(0)) : null;

/** The point of a public key in the SSH wire format, null if it is no Ed25519 key. */
function pointOf(blob: Uint8Array): Uint8Array | null {
  const reader = new Reader(blob);
  if (!isText(reader.string(), "ssh-ed25519")) return null;
  const point = reader.string();
  return point.length === 32 ? point : null;
}

/** "ssh-ed25519 AAAA…": what everybody may know of the school's key. */
export function parsePublicKey(text: string): string {
  const wrong = new KeyFormatError("this is not a public Ed25519 key.", "das ist kein öffentlicher Ed25519-Schlüssel.");
  const [type, body] = strip(text).split(/\s+/);
  const blob = type === "ssh-ed25519" && body ? fromBase64(body) : null;
  try {
    const point = blob?.length === 51 ? pointOf(blob) : null;
    if (point) return hex(point);
  } catch (error) {
    if (!(error instanceof KeyFormatError)) throw error;
  }
  throw wrong;
}

/** The school's key encrypted with the admin password, as ssh-keygen -p writes it. Follows parse_locked_key of Goldfish OS. */
export function parseLockedKey(text: string): string {
  const broken = new KeyFormatError("the encrypted key is damaged.", "der verschlüsselte Schlüssel ist beschädigt.");
  const lines = strip(text.replaceAll("\r\n", "\n")).split("\n").map(strip);
  const data = lines.length >= 3 && lines[0] === BEGIN && lines.at(-1) === END ? fromBase64(lines.slice(1, -1).join("")) : null;
  if (!data || !isText(data.subarray(0, MAGIC.length), MAGIC)) throw broken;
  const outer = new Reader(data);
  outer.pos = MAGIC.length;
  const [cipher, kdf, options] = [outer.string(), outer.string(), outer.string()];
  if (!isText(cipher, "aes256-ctr") || !isText(kdf, "bcrypt")) {
    throw new KeyFormatError("the key is not encrypted.", "der Schlüssel ist nicht verschlüsselt.");
  }
  const salted = new Reader(options);
  salted.string();
  if (options.length !== salted.pos + 4) throw broken;
  const rounds = new DataView(options.buffer, options.byteOffset).getUint32(salted.pos);
  if (rounds < 16 || rounds > 1000 || !same(data.subarray(outer.pos, outer.pos + 4), Uint8Array.of(0, 0, 0, 1))) throw broken;
  outer.pos += 4;
  const point = pointOf(outer.string());
  outer.string();
  if (!point || outer.pos !== data.length) throw broken;
  return hex(point);
}

// --- A new key ----------------------------------------------------------------------

const ascii = (text: string): Uint8Array => new TextEncoder().encode(text);
const join = (parts: readonly Uint8Array[]): Uint8Array => Uint8Array.from(parts.flatMap((it) => [...it]));
const base64 = (bytes: Uint8Array): string => btoa(String.fromCharCode(...bytes));
/** The strings of the SSH wire format, one after the other. */
const pack = (...parts: Uint8Array[]): Uint8Array => join(parts.flatMap((it) => {
  const length = new DataView(new ArrayBuffer(4));
  length.setUint32(0, it.length);
  return [new Uint8Array(length.buffer), it];
}));

/** A new school key as ssh-keygen writes one, without a passphrase. The editor of Goldfish OS makes the same. */
export async function newSchoolKey(): Promise<string> {
  const pair = await crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"]) as CryptoKeyPair;
  const point = new Uint8Array(await crypto.subtle.exportKey("raw", pair.publicKey));
  // PKCS #8 of an Ed25519 key (RFC 8410): 16 bytes of structure, then the seed.
  const seed = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey)).slice(-32);
  const type = ascii("ssh-ed25519");
  const check = crypto.getRandomValues(new Uint8Array(4));
  const secret = join([check, check, pack(type, point, join([seed, point]), ascii("goldfish-classroom"))]);
  const padding = Uint8Array.from({ length: (8 - (secret.length % 8)) % 8 }, (_, i) => i + 1);
  const none = ascii("none");
  const data = join([ascii("openssh-key-v1\0"), pack(none, none, new Uint8Array()), Uint8Array.of(0, 0, 0, 1),
    pack(pack(type, point), join([secret, padding]))]);
  return `${[BEGIN, ...base64(data).match(/.{1,70}/g)!, END].join("\n")}\n`;
}

/** The pairing key of server.json. */
export const newPairingKey = (): string => base64(crypto.getRandomValues(new Uint8Array(32)));
