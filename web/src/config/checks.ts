/*
 * The rules for each configuration file. The shared files follow
 * goldfish_config.py of Goldfish OS with the same words; android.json follows
 * docs/SPEC.md and android/config/API.md. shared/config-fixtures holds the
 * files that this check and the app's Kotlin check must judge alike.
 */
import {
  type Document, type Json, type JsonObject, type Path, type Problem, type ProblemCode, HAS_SPACE, strip,
} from "./json";
import { addressKey, redactAddress, splitAddress, splitWebAddress } from "./address";
import { checkAppSets, checkHome } from "./home";
import { KeyFormatError, parseLockedKey, parsePublicKey, parseSchoolKey } from "./school-key";

/** The files a tablet takes, in the order they are written. */
export const CONFIG_FILES = [
  "device.json", "admin.json", "network.json", "classroom.json", "netdrives.json", "desktop.json",
  "server.json", "android.json",
] as const;
export type ConfigFileName = (typeof CONFIG_FILES)[number];

const NAME_PART = /^[a-z0-9]+$/;
const UPDATE_VERSION = /^[0-9]{4}\.[0-9]{2}\.[0-9]{2}\.[1-9][0-9]*$/;
const WALLPAPER_ID = /^[a-z0-9][a-z0-9-]*$/;
const PAIRING_KEY = /^[A-Za-z0-9+/]{43}=$/;
const SERVER_NAME = /^[a-z0-9]+-[a-z0-9]+$/;
const PASSWORD_HASH = /^\$(y|gy|7|2b|6|5)\$[./0-9A-Za-z$=]{8,400}$/;
const BOOT_HASH = /^grub\.pbkdf2\.sha512\.[0-9]{1,7}\.[0-9A-F]{16,256}\.[0-9A-F]{16,256}$/;
/** Wrong entries lock nobody out for good, so the length has to do it. For both passwords. */
export const ADMIN_PASSWORD_MIN = 12;
const DAILY_RESTARTS = ["school", "on", "off"];
const KEEP_LIMITS = [["session_mb", 1, 100_000], ["days", 1, 365], ["disk_percent", 1, 50]] as const;
const DOMAIN = /^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/;
const PACKAGE = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$/;
const ACCENTS = ["blue", "teal", "green", "yellow", "orange", "red", "pink", "purple", "slate"];
/** In "packages" of the kiosk and in a set it stands for "Meine Dateien". */
export const APP = "io.github.wi_wissen.goldfish";

const TYPE_NAMES = {
  string: ["a text in quotation marks", "ein Text in Anführungszeichen"],
  boolean: ["true or false", "true oder false"],
  list: ["a list [ ... ]", "eine Liste [ ... ]"],
  object: ["an object { ... }", "ein Objekt { ... }"],
  number: ["a number", "eine Zahl"],
} as const;

const codePoints = (text: string) => [...text].length;
const normal = (text: string) => strip(text).toLowerCase();

/** A file with more problems than this is not worth a longer list. */
const MAX_PROBLEMS = 100;
const MAX_ECHO = 100;

/** A value from a file as it may appear in a message: one line, not endless. */
export function echo(value: string): string {
  const short = value.length <= MAX_ECHO ? value : `${value.slice(0, MAX_ECHO).replace(/[\ud800-\udbff]$/, "")}…`;
  return short.replace(/[\0-\x1f\x7f-\x9f]/g, " ");
}

/** Collects the problems of one document. */
export class Checker {
  readonly problems: Problem[] = [];
  readonly doc: Document;
  constructor(doc: Document) {
    this.doc = doc;
  }

  add(path: Path, code: ProblemCode, en: string, de: string): void {
    if (this.problems.length < MAX_PROBLEMS) this.problems.push({ file: this.doc.file, line: this.doc.line(path), code, en, de });
  }

  #typed(path: Path, ok: boolean, kind: keyof typeof TYPE_NAMES): void {
    if (ok) return;
    const key = echo(String(path.at(-1)));
    this.add(path, "type",
      `${path.length ? `"${key}"` : "the file"} must be ${TYPE_NAMES[kind][0]}.`,
      `${path.length ? `"${key}"` : "die Datei"} muss ${TYPE_NAMES[kind][1]} sein.`);
  }
  object(path: Path, value: Json | undefined): JsonObject | null {
    const ok = value instanceof Map;
    this.#typed(path, ok, "object");
    return ok ? value : null;
  }
  list(path: Path, value: Json | undefined): Json[] | null {
    const ok = Array.isArray(value);
    this.#typed(path, ok, "list");
    return ok ? value : null;
  }
  string(path: Path, value: Json | undefined): string | null {
    const ok = typeof value === "string";
    this.#typed(path, ok, "string");
    return ok ? value : null;
  }

  /** The boolean at a key, null if it is missing or not a boolean. */
  flag(path: Path, obj: JsonObject, key: string): boolean | null {
    if (!obj.has(key)) return null;
    const value = obj.get(key);
    this.#typed([...path, key], typeof value === "boolean", "boolean");
    return typeof value === "boolean" ? value : null;
  }
  number(path: Path, obj: JsonObject, key: string): number | null {
    if (!obj.has(key)) return null;
    const value = obj.get(key);
    this.#typed([...path, key], typeof value === "number", "number");
    return typeof value === "number" ? value : null;
  }
  /** The text at a key, null if it is missing, wrong or (unless allowed) empty. */
  text(path: Path, obj: JsonObject, key: string, allowEmpty = false): string | null {
    if (!obj.has(key)) return null;
    const value = this.string([...path, key], obj.get(key));
    if (value !== null && !allowEmpty && !strip(value)) {
      this.add([...path, key], "empty", `"${key}" is empty.`, `"${key}" ist leer.`);
      return null;
    }
    return value;
  }

  keys(path: Path, obj: JsonObject, allowed: readonly string[], required: readonly string[] = []): void {
    for (const key of obj.keys()) {
      if (!allowed.includes(key)) {
        this.add([...path, key], "unknown_key", `unknown key "${echo(key)}" (allowed: ${allowed.join(", ")}).`,
          `unbekannter Schlüssel "${echo(key)}" (erlaubt: ${allowed.join(", ")}).`);
      }
    }
    for (const key of required) {
      if (!obj.has(key)) this.add(path, "missing_key", `"${key}" is missing.`, `"${key}" fehlt.`);
    }
  }

  version(obj: JsonObject): void {
    if (!obj.has("version")) {
      this.add([], "version", '"version": 1 is missing.', '"version": 1 fehlt.');
      return;
    }
    const version = obj.get("version")!;
    if (version !== 1 && version !== true) {
      const shown = typeof version === "number" ? echo(this.doc.numberText(["version"])) : repr(version);
      this.add(["version"], "version",
        `version ${shown} is not known to this system (it knows version 1).`,
        `Version ${shown} kennt dieses System nicht (es kennt Version 1).`);
    }
  }

  /** A text that must be one of a few words. */
  choice(path: Path, obj: JsonObject, key: string, words: readonly string[], en: string, de: string): void {
    const value = this.text(path, obj, key);
    if (value !== null && !words.includes(value)) {
      this.add([...path, key], "value", `"${key}" is ${en}, not "${echo(value)}".`,
        `"${key}" ist ${de}, nicht "${echo(value)}".`);
    }
  }
}

/** A value the way Python prints it, because Goldfish OS shows it so. */
function repr(value: Exclude<Json, number>): string {
  if (value === null) return "None";
  if (typeof value === "boolean") return value ? "True" : "False";
  if (typeof value === "string") {
    const text = echo(value);
    return text.includes("'") && !text.includes('"') ? `"${text}"` : `'${text.replaceAll("'", "\\'")}'`;
  }
  if (Array.isArray(value)) return "[...]";
  return "{...}";
}

// --- The files -----------------------------------------------------------------------

/** Which files of the shared account Goldfish OS keeps after its reset. Means nothing on a tablet. */
function checkKeepFiles(c: Checker, obj: JsonObject, choices: readonly string[]): void {
  const keep = obj.has("keep_files") ? c.object(["keep_files"], obj.get("keep_files")) : null;
  if (!keep) return;
  c.keys(["keep_files"], keep, ["keep", ...KEEP_LIMITS.map(([key]) => key)], ["keep"]);
  const names = choices.slice(0, -1).map((it) => `"${it}"`).join(", ");
  c.choice(["keep_files"], keep, "keep", choices, `${names} or "${choices.at(-1)}"`, `${names} oder "${choices.at(-1)}"`);
  for (const [key, low, high] of KEEP_LIMITS) {
    const value = c.number(["keep_files"], keep, key);
    if (value === null || (value >= low && value <= high && Number.isInteger(value))) continue;
    c.add(["keep_files", key], "value", `"${key}" is a whole number from ${low} to ${high}.`,
      `"${key}" ist eine ganze Zahl von ${low} bis ${high}.`);
  }
}

function checkDevice(c: Checker, obj: JsonObject): void {
  c.keys([], obj, ["version", "room", "number", "role", "login", "daily_restart", "keep_files", "cache", "server", "updates"], ["room", "number"]);
  c.flag([], obj, "cache");
  c.flag([], obj, "server");
  c.choice([], obj, "role", ["teacher", "pupil"], '"teacher" or "pupil"', '"teacher" oder "pupil"');
  c.choice([], obj, "login", ["automatic", "screen"], '"automatic" or "screen"', '"automatic" oder "screen"');
  c.choice([], obj, "daily_restart", DAILY_RESTARTS, '"school", "on" or "off"', '"school", "on" oder "off"');
  checkKeepFiles(c, obj, DAILY_RESTARTS);
  const updates = c.text([], obj, "updates");
  if (updates !== null && !["stable", "testing"].includes(updates) && !UPDATE_VERSION.test(updates)) {
    c.add(["updates"], "value",
      `"updates" is "stable", "testing" or a version such as 2026.12.20.1, not "${echo(updates)}".`,
      `"updates" ist "stable", "testing" oder eine Version wie 2026.12.20.1, nicht "${echo(updates)}".`);
  }
  for (const key of ["room", "number"]) {
    const value = c.text([], obj, key);
    if (value !== null && !NAME_PART.test(normal(value))) {
      c.add([key], "value", `"${key}" may only contain letters a-z and digits.`,
        `"${key}" darf nur Buchstaben a-z und Ziffern enthalten.`);
    }
  }
  const [room, number] = [obj.get("room"), obj.get("number")];
  if (typeof room === "string" && typeof number === "string" &&
      codePoints(strip(room)) + codePoints(strip(number)) > 62) {
    c.add([], "value", "the device name <room>-<number> is longer than 63 characters.",
      "der Gerätename <Raum>-<Nummer> ist länger als 63 Zeichen.");
  }
}

function checkNetwork(c: Checker, obj: JsonObject): void {
  c.keys([], obj, ["version", "wifi"]);
  if (!obj.has("wifi")) return;
  const wifi = c.object(["wifi"], obj.get("wifi"));
  if (!wifi) return;
  c.keys(["wifi"], wifi, ["ssid", "password", "hidden"], ["ssid"]);
  const ssid = c.text(["wifi"], wifi, "ssid");
  if (ssid !== null && new TextEncoder().encode(ssid).length > 32) {
    c.add(["wifi", "ssid"], "value", "the Wi-Fi name is longer than 32 bytes.",
      "der WLAN-Name ist länger als 32 Byte.");
  }
  const password = c.text(["wifi"], wifi, "password", true);
  if (password && (codePoints(password) < 8 || codePoints(password) > 63)) {
    c.add(["wifi", "password"], "value",
      'a WPA Wi-Fi password has 8 to 63 characters ("" for an open network).',
      'ein WPA-WLAN-Passwort hat 8 bis 63 Zeichen ("" für ein offenes Netz).');
  }
  c.flag(["wifi"], wifi, "hidden");
}

function checkAdmin(c: Checker, obj: JsonObject): void {
  if (obj.has("password_hash") && !obj.has("password")) {
    // The form a school server hands out: hashes instead of the password.
    c.keys([], obj, ["version", "password_hash", "root_hash", "boot_hash"], ["password_hash"]);
    for (const key of ["password_hash", "root_hash"]) {
      const hash = c.text([], obj, key);
      if (hash !== null && !PASSWORD_HASH.test(hash)) {
        c.add([key], "value", `"${key}" is not a password hash.`, `"${key}" ist kein Passwort-Hash.`);
      }
    }
    const boot = c.text([], obj, "boot_hash");
    if (boot !== null && !BOOT_HASH.test(boot)) {
      c.add(["boot_hash"], "value", '"boot_hash" is not a boot menu password hash.',
        '"boot_hash" ist kein Hash eines Startmenü-Passworts.');
    }
    return;
  }
  // A file may hold one of them only; whoever sets the tablet up types the other one.
  const names = ["password", "root_password"];
  c.keys([], obj, ["version", ...names]);
  const [password, main] = names.map((key) => c.text([], obj, key));
  if (!names.some((key) => obj.has(key))) c.add([], "missing_key", '"password" is missing.', '"password" fehlt.');
  [password, main].forEach((value, index) => {
    const key = names[index]!;
    if (value === "change-me") {
      c.add([key], "example", `"${key}" is still the example value "change-me".`, `"${key}" ist noch der Beispielwert "change-me".`);
    } else if (typeof value === "string" && codePoints(value) < ADMIN_PASSWORD_MIN) {
      c.add([key], "value", `"${key}" needs at least ${ADMIN_PASSWORD_MIN} characters.`, `"${key}" braucht mindestens ${ADMIN_PASSWORD_MIN} Zeichen.`);
    }
  });
  if (password && password !== "change-me" && password === main) {
    c.add(["root_password"], "duplicate", '"root_password" is the same as "password".', '"root_password" ist dasselbe wie "password".');
  }
}

/** The form a school server hands out and a tablet stores. Not for a setup. */
function checkSharedKey(c: Checker, obj: JsonObject): void {
  c.keys([], obj, ["version", "school_public_key", "locked_key", "private_key"], ["school_public_key"]);
  const found = new Set<string>();
  for (const [name, parse] of [["school_public_key", parsePublicKey], ["locked_key", parseLockedKey], ["private_key", parseSchoolKey]] as const) {
    const text = c.text([], obj, name);
    if (text === null) continue;
    try {
      found.add(parse(text));
    } catch (error) {
      if (!(error instanceof KeyFormatError)) throw error;
      c.add([name], "key_format", `"${name}": ${error.en}`, `"${name}": ${error.de}`);
    }
  }
  if (found.size > 1) {
    c.add(["school_public_key"], "key_format", "the parts belong to different keys.", "die Teile gehören zu verschiedenen Schlüsseln.");
  }
}

function checkClassroom(c: Checker, obj: JsonObject): void {
  if (obj.has("school_public_key")) return checkSharedKey(c, obj);
  c.keys([], obj, ["version", "private_key"], ["private_key"]);
  const key = c.text([], obj, "private_key");
  if (key === null) return;
  if (strip(key) === "generate-me") {
    c.add(["private_key"], "example",
      '"private_key" is still the example value. Generate the school key with the configuration editor ("Generate key").',
      '"private_key" ist noch der Beispielwert. Den Schulschlüssel mit dem Konfigurationseditor erzeugen ("Schlüssel erzeugen").');
    return;
  }
  try {
    parseSchoolKey(key);
  } catch (error) {
    if (!(error instanceof KeyFormatError)) throw error;
    c.add(["private_key"], "key_format", `"private_key": ${error.en}`, `"private_key": ${error.de}`);
  }
}

function checkServer(c: Checker, obj: JsonObject): void {
  c.keys([], obj, ["version", "key", "server"], ["key"]);
  const key = c.text([], obj, "key");
  if (key !== null && strip(key) === "generate-me") {
    c.add(["key"], "example",
      '"key" is still the example value. Generate the school\'s pairing key with the configuration editor ("Generate key").',
      '"key" ist noch der Beispielwert. Den Verbindungsschlüssel der Schule mit dem Konfigurationseditor erzeugen ("Schlüssel erzeugen").');
  } else if (key !== null && !PAIRING_KEY.test(strip(key))) {
    c.add(["key"], "key_format",
      '"key" is the school\'s pairing key: 32 random bytes in base64 (44 characters), from the configuration editor or "openssl rand -base64 32".',
      '"key" ist der Verbindungsschlüssel der Schule: 32 Zufallsbytes in Base64 (44 Zeichen), aus dem Konfigurationseditor oder von "openssl rand -base64 32".');
  }
  const server = c.text([], obj, "server");
  if (server !== null && !SERVER_NAME.test(normal(server))) {
    c.add(["server"], "value", '"server" is the device name of the school server, for example r12-01.',
      '"server" ist der Gerätename des Schulservers, zum Beispiel r12-01.');
  }
}

function checkDesktop(c: Checker, obj: JsonObject): void {
  c.keys([], obj, ["version", "bookmarks", "wallpaper", "pointer", "layout", "appearance", "daily_restart", "keep_files", "account_name"]);
  const marks = obj.has("bookmarks") ? c.list(["bookmarks"], obj.get("bookmarks")) : null;
  marks?.forEach((entry, index) => {
    const path = ["bookmarks", index];
    const mark = c.object(path, entry);
    if (!mark) return;
    c.keys(path, mark, ["title", "url"], ["title", "url"]);
    c.text(path, mark, "title");
    const url = c.text(path, mark, "url");
    if (url !== null && (!/^https?:\/\/./s.test(url) || HAS_SPACE.test(url))) {
      const shown = echo(redactAddress(url));
      c.add([...path, "url"], "value", `"${shown}" is not an http:// or https:// address.`,
        `"${shown}" ist keine http://- oder https://-Adresse.`);
    }
  });
  const picture = c.text([], obj, "wallpaper");
  if (picture !== null && (/[/\\]/.test(picture) || picture.startsWith("."))) {
    c.add(["wallpaper"], "value",
      '"wallpaper" is the file name of a picture next to desktop.json, without a folder.',
      '"wallpaper" ist der Dateiname eines Bildes neben desktop.json, ohne Ordner.');
  }
  const pointer = obj.has("pointer") ? c.object(["pointer"], obj.get("pointer")) : null;
  if (pointer) {
    c.keys(["pointer"], pointer, ["touchpad_speed", "mouse_speed"]);
    for (const key of ["touchpad_speed", "mouse_speed"]) {
      const speed = c.number(["pointer"], pointer, key);
      if (speed !== null && !(speed >= -1 && speed <= 1)) {
        c.add(["pointer", key], "value", `"${key}" is a number from -1.0 to 1.0.`,
          `"${key}" ist eine Zahl von -1.0 bis 1.0.`);
      }
    }
  }
  c.choice([], obj, "layout", ["taskbar", "dock"], '"taskbar" or "dock"', '"taskbar" oder "dock"');
  // The next three are for Goldfish OS only.
  c.choice([], obj, "daily_restart", ["on", "off"], '"on" or "off"', '"on" oder "off"');
  checkKeepFiles(c, obj, ["on", "off"]);
  const account = c.text([], obj, "account_name");
  if (account !== null && (codePoints(account) > 40 || account !== strip(account) || /[:,&\0-\x1f\x7f-\x9f]/.test(account))) {
    c.add(["account_name"], "value",
      '"account_name" is a name of 1 to 40 characters without : , & and without spaces at the start or end.',
      '"account_name" ist ein Name aus 1 bis 40 Zeichen ohne : , & und ohne Leerzeichen am Anfang oder Ende.');
  }
  const look = obj.has("appearance") ? c.object(["appearance"], obj.get("appearance")) : null;
  if (look) {
    c.keys(["appearance"], look, ["style", "accent", "wallpaper"]);
    c.choice(["appearance"], look, "style", ["light", "dark"], '"light" or "dark"', '"light" oder "dark"');
    c.choice(["appearance"], look, "accent", ACCENTS, `one of ${ACCENTS.join(", ")}`, `eine von ${ACCENTS.join(", ")}`);
    const name = c.text(["appearance"], look, "wallpaper");
    if (name !== null && !WALLPAPER_ID.test(name)) {
      c.add(["appearance", "wallpaper"], "value",
        `"wallpaper" is the name of a picture of the selection (for example "beach"), not "${echo(name)}".`,
        `"wallpaper" ist der Name eines Bildes der Auswahl (zum Beispiel "beach"), nicht "${echo(name)}".`);
    }
  }
}

function checkDriveAddress(c: Checker, path: Path, url: string): void {
  const shown = echo(redactAddress(url));
  const bad = (en: string, de: string) => c.add(path, "value", `"${shown}"${en}`, `"${shown}"${de}`);
  if (HAS_SPACE.test(url)) return bad(" contains a space (write it as %20).", " enthält ein Leerzeichen (als %20 schreiben).");
  if (/[{}]/.test(url.replaceAll("{user}", ""))) {
    return bad(": only the placeholder {user} is allowed.", ": nur der Platzhalter {user} ist erlaubt.");
  }
  const parts = splitAddress(url.replaceAll("{user}", "user"));
  if (!parts || !["smb", "dav", "davs"].includes(parts.scheme) || !parts.host) {
    bad(" is not an smb://, dav:// or davs:// address with a server.",
      " ist keine smb://-, dav://- oder davs://-Adresse mit Server.");
  } else if (parts.authority.includes("@")) {
    bad(" contains a user name (use {user} in the path).", " enthält einen Benutzernamen ({user} im Pfad verwenden).");
  } else if (parts.query || parts.fragment) {
    bad(" must not contain ? or #.", " darf kein ? und kein # enthalten.");
  } else if (!parts.portOk) {
    bad(": the port is not a number.", ": der Port ist keine Zahl.");
  }
}

function checkServices(c: Checker, root: Path, services: Json[]): void {
  if (!services.length) {
    c.add(root, "empty",
      `${root.length ? '"services"' : "the list"} is empty (leave the file out for no network drives).`,
      `${root.length ? '"services"' : "die Liste"} ist leer (ohne Netzlaufwerke die Datei weglassen).`);
  }
  const names = new Set<string>();
  const personal: Path[] = [];
  services.forEach((entry, index) => {
    const path = [...root, index];
    const service = c.object(path, entry);
    if (!service) return;
    c.keys(path, service, ["name", "domain", "drives"], ["name", "drives"]);
    const name = c.text(path, service, "name");
    if (name !== null) {
      if (names.has(name)) {
        c.add([...path, "name"], "duplicate", `the service "${echo(name)}" is listed twice.`,
          `der Dienst "${echo(name)}" steht doppelt in der Liste.`);
      }
      names.add(name);
    }
    const domain = c.text(path, service, "domain");
    if (domain !== null && !DOMAIN.test(domain)) {
      c.add([...path, "domain"], "value", `"${echo(domain)}" is not a domain name (letters, digits, ".", "-").`,
        `"${echo(domain)}" ist kein Domänenname (Buchstaben, Ziffern, ".", "-").`);
    }
    const drives = service.has("drives") ? c.list([...path, "drives"], service.get("drives")) : null;
    if (drives?.length === 0) c.add([...path, "drives"], "empty", '"drives" is empty.', '"drives" ist leer.');
    drives?.forEach((item, number) => {
      const at = [...path, "drives", number];
      const drive = c.object(at, item);
      if (!drive) return;
      c.keys(at, drive, ["name", "url", "personal"], ["name", "url"]);
      c.text(at, drive, "name");
      const url = c.text(at, drive, "url");
      if (url !== null) checkDriveAddress(c, [...at, "url"], url);
      if (c.flag(at, drive, "personal")) personal.push([...at, "personal"]);
    });
  });
  for (const path of personal.slice(1)) {
    c.add(path, "duplicate", 'only one drive can be the personal one ("personal": true).',
      'nur ein Laufwerk kann das persönliche sein ("personal": true).');
  }
}

function checkNetdrives(c: Checker, obj: JsonObject): void {
  c.keys([], obj, ["version", "services"], ["services"]);
  const services = obj.has("services") ? c.list(["services"], obj.get("services")) : null;
  if (services) checkServices(c, ["services"], services);
}

/** True for a package name that was not listed before. */
export function checkPackageName(c: Checker, path: Path, name: string, seen: Set<string>): boolean {
  if (!PACKAGE.test(name) || name.length > 223) {
    c.add(path, "value", `"${echo(name)}" is not the package name of an Android app (for example org.example.app).`,
      `"${echo(name)}" ist kein Paketname einer Android-App (zum Beispiel org.example.app).`);
    return false;
  }
  if (seen.has(name)) {
    c.add(path, "duplicate", `the app "${echo(name)}" is listed twice.`,
      `die App "${echo(name)}" steht doppelt in der Liste.`);
    return false;
  }
  seen.add(name);
  return true;
}

/** True for "fdroid", "server" and usable https:// addresses. */
function isAppSource(source: string): boolean {
  if (source === "fdroid" || source === "server") return true;
  const parts = HAS_SPACE.test(source) || source.includes("#") ? null : splitAddress(source);
  return parts !== null && parts.scheme === "https" && parts.portOk && !parts.authority.includes("@") &&
    (parts.host.includes(":") || /^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$/.test(parts.host));
}

const MAX_SETTINGS = 100;
const MAX_SETTING_NAME = 200;
const MAX_SETTING_TEXT = 10000;
const MAX_SETTING_LIST = 1000;

function checkApp(c: Checker, path: Path, app: JsonObject, names: Set<string>): void {
  c.keys(path, app, ["package", "source", "signer", "settings", "notifications"], ["package", "source"]);
  c.flag(path, app, "notifications");
  const name = c.text(path, app, "package");
  if (name !== null && checkPackageName(c, [...path, "package"], name, names) && name === APP) {
    c.add([...path, "package"], "value", 'Guppy updates itself; leave it out of the list.',
      'Guppy aktualisiert sich selbst und gehört nicht in die Liste.');
  }
  const source = c.text(path, app, "source");
  const usable = source !== null && isAppSource(source);
  if (source !== null && !usable) {
    const shown = echo(redactAddress(source));
    c.add([...path, "source"], "value",
      `"${shown}" is not "fdroid", "server" or an https:// address without a user name and without #.`,
      `"${shown}" ist nicht "fdroid", "server" oder eine https://-Adresse ohne Benutzernamen und ohne #.`);
  }
  const signer = c.text(path, app, "signer");
  if (signer !== null && !/^([0-9a-f]{64}|([0-9a-f]{2}:){31}[0-9a-f]{2})$/i.test(signer)) {
    c.add([...path, "signer"], "value",
      '"signer" is the SHA-256 fingerprint of the signing certificate: 64 digits 0-9 and a-f, with or without colons.',
      '"signer" ist der SHA-256-Fingerabdruck des Signaturzertifikats: 64 Zeichen 0-9 und a-f, mit oder ohne Doppelpunkte.');
  }
  if (!app.has("signer") && usable && source !== "fdroid") {
    c.add(path, "missing_key", '"signer" is missing (only apps from "fdroid" do without it).',
      '"signer" fehlt (nur Apps von "fdroid" brauchen es nicht).');
  }
  const settings = app.has("settings") ? c.object([...path, "settings"], app.get("settings")) : null;
  if (settings) checkSettings(c, [...path, "settings"], settings, name ?? "");
}

/** The kinds of values Android can hand to an app. Which names an app knows is up to the app. */
function checkSettings(c: Checker, path: Path, settings: JsonObject, packageName: string): void {
  if (packageName.startsWith("com.android.") && packageName !== "com.android.chrome") {
    c.add(path, "value", '"settings" are for apps of the school, not for parts of Android.',
      '"settings" sind für Apps der Schule, nicht für Teile von Android.');
  }
  if (settings.size > MAX_SETTINGS) {
    c.add(path, "value", `an app can have at most ${MAX_SETTINGS} settings.`,
      `eine App kann höchstens ${MAX_SETTINGS} Einstellungen haben.`);
  }
  for (const [key, value] of settings) checkSetting(c, [...path, key], key, value);
}

function checkSetting(c: Checker, path: Path, key: string, value: Json): void {
  const name = echo(key);
  let texts: string[] = [];
  if (Array.isArray(value)) texts = value.map((item, index) => c.string([...path, index], item)).filter((it) => it !== null);
  else if (typeof value === "string") texts = [value];
  else if (typeof value === "number" ? !isInt32(c.doc.numberText(path)) : typeof value !== "boolean") {
    c.add(path, "type", `"${name}" must be true, false, a whole number, a text or a list of texts.`,
      `"${name}" muss true, false, eine ganze Zahl, ein Text oder eine Liste von Texten sein.`);
  }
  if (key.length < 1 || key.length > MAX_SETTING_NAME || texts.length > MAX_SETTING_LIST || texts.some((it) => it.length > MAX_SETTING_TEXT)) {
    c.add(path, "value",
      `"${name}" is too long: at most ${MAX_SETTING_NAME} characters for the name, ${MAX_SETTING_TEXT} for a text and ${MAX_SETTING_LIST} entries in a list.`,
      `"${name}" ist zu lang: höchstens ${MAX_SETTING_NAME} Zeichen für den Namen, ${MAX_SETTING_TEXT} für einen Text und ${MAX_SETTING_LIST} Einträge in einer Liste.`);
  }
}

/** A whole number as Android's settings hold it: 32 bits, written without a point or an exponent. */
function isInt32(text: string): boolean {
  return /^-?[0-9]+$/.test(text) && Number(text) === (Number(text) | 0);
}

const WEBSITE = /^([a-z0-9]([a-z0-9-]*[a-z0-9])?\.)+[a-z0-9]([a-z0-9-]*[a-z0-9])?$/i;

function checkWebsite(c: Checker, path: Path, url: string, seen: Set<string>): void {
  const address = splitWebAddress(url);
  const shown = echo(redactAddress(url));
  if (!address?.host || !address.portOk || address.authority.includes("@")) {
    c.add(path, "value", `"${shown}" is not an http:// or https:// address without a user name.`,
      `"${shown}" ist keine http://- oder https://-Adresse ohne Benutzernamen.`);
  } else if (seen.has(addressKey(url))) {
    c.add(path, "duplicate", `"${shown}" is listed twice.`, `"${shown}" steht doppelt in der Liste.`);
  } else seen.add(addressKey(url));
}

function checkWebApp(c: Checker, path: Path, app: JsonObject, addresses: Set<string>): void {
  c.keys(path, app, ["url", "name", "hosts", "open"], ["url"]);
  const url = c.text(path, app, "url");
  if (url !== null) checkWebsite(c, [...path, "url"], url, addresses);
  c.text(path, app, "name");
  const hosts = app.has("hosts") ? c.list([...path, "hosts"], app.get("hosts")) : null;
  hosts?.forEach((entry, index) => {
    const host = c.string([...path, "hosts", index], entry);
    if (host === null || (host.length <= 253 && WEBSITE.test(host))) return;
    const shown = echo(redactAddress(host));
    c.add([...path, "hosts", index], "value",
      `"${shown}" is not the name of a website (for example login.example.org, without https:// and without a path).`,
      `"${shown}" ist kein Name einer Website (zum Beispiel login.example.org, ohne https:// und ohne Pfad).`);
  });
  c.choice(path, app, "open", ["window", "browser"], '"window" or "browser"', '"window" oder "browser"');
}

function checkKiosk(c: Checker, kiosk: JsonObject): void {
  c.keys(["kiosk"], kiosk, ["enabled", "packages", "web_apps"], ["enabled"]);
  const enabled = c.flag(["kiosk"], kiosk, "enabled");
  const list = kiosk.has("packages") ? c.list(["kiosk", "packages"], kiosk.get("packages")) : null;
  const seen = new Set<string>();
  list?.forEach((entry, index) => {
    const path = ["kiosk", "packages", index];
    const name = c.string(path, entry);
    if (name !== null) checkPackageName(c, path, name, seen);
  });
  const websites = kiosk.has("web_apps") ? c.list(["kiosk", "web_apps"], kiosk.get("web_apps")) : null;
  const addresses = new Set<string>();
  websites?.forEach((entry, index) => {
    const path = ["kiosk", "web_apps", index];
    const url = c.string(path, entry);
    if (url === null) return;
    checkWebsite(c, path, url, addresses);
  });
  if (enabled && !websites?.length && (!kiosk.has("packages") || list?.length === 0)) {
    c.add(list ? ["kiosk", "packages"] : ["kiosk"], "empty", 'the kiosk is enabled, but "packages" names no app.',
      'der Kiosk ist eingeschaltet, aber "packages" nennt keine App.');
  }
}

function checkAccount(c: Checker, path: Path, account: string, seen: Set<string>): void {
  if (account.includes("@")) {
    c.add(path, "value",
      'Android needs the numeric Google account ID here, not the e-mail address. The account\'s owner finds it with "people.get" for people/me in Google\'s People API: the digits after "people/".',
      'Android braucht hier die Nummer des Google-Kontos (Google-Konto-ID), nicht die E-Mail-Adresse. Wer das Konto besitzt, findet sie mit "people.get" für people/me in Googles People API: die Ziffern hinter "people/".');
  } else if (!/^[0-9]{10,30}$/.test(account)) {
    c.add(path, "value", 'a Google account ID has only digits (usually 21), without "people/".',
      'eine Google-Konto-ID besteht nur aus Ziffern (meist 21), ohne "people/".');
  } else if (/^0+$/.test(account)) {
    c.add(path, "example", "the Google account ID is still an example value.",
      "die Google-Konto-ID ist noch ein Beispielwert.");
  } else if (seen.has(account)) {
    c.add(path, "duplicate", "this Google account ID is listed twice.",
      "diese Google-Konto-ID steht doppelt in der Liste.");
  } else seen.add(account);
}

/** The standard list of Guppy by what each app is for, as StandardApp in android/config. */
export const STANDARD_APPS: Record<string, string> = {
  browser: "com.brave.browser", documents: "org.fossify.documents", notes: "org.fossify.notes", camera: "org.fossify.camera",
  gallery: "org.fossify.gallery", calculator: "org.fossify.math", clock: "org.fossify.clock", calendar: "org.fossify.calendar",
  music: "org.fossify.musicplayer", youtube: "com.github.libretube", localsend: "org.localsend.localsend_app",
  animation: "io.github.artcraftandroid.tooncraft", painting: "io.github.artcraftandroid.procraft",
  "video-studio": "io.github.artcraftandroid.capcraft",
};
/** Apps that Guppy knows, but brings only where the school names them in "extra". */
export const ON_REQUEST: Record<string, string> = { "music-studio": "dev.daijro.honeydew" };

function checkNames(c: Checker, key: string, names: Json[], known: Record<string, string>, unknown: string, unknownDe: string): void {
  const seen = new Set<string>();
  const list = Object.keys(known).join(", ");
  names.forEach((entry, index) => {
    const at = [key, index];
    const id = c.string(at, entry);
    if (id === null) return;
    if (!Object.hasOwn(known, id)) {
      c.add(at, "value", `"${echo(id)}" ${unknown} (there are: ${list}).`,
        `"${echo(id)}" ${unknownDe} (es gibt: ${list}).`);
    } else if (seen.has(id)) c.add(at, "duplicate", `"${id}" is listed twice.`, `"${id}" steht doppelt in der Liste.`);
    seen.add(id);
  });
}

function checkAndroid(c: Checker, obj: JsonObject): void {
  c.keys([], obj, ["version", "apps", "add", "remove", "extra", "kiosk", "factory_reset_accounts", "web_apps", "home", "app_sets", "themed_icons"]);
  for (const key of ["apps", "add"]) {
    const names = new Set<string>();
    const apps = obj.has(key) ? c.list([key], obj.get(key)) : null;
    apps?.forEach((entry, index) => {
      const app = c.object([key, index], entry);
      if (app) checkApp(c, [key, index], app, names);
    });
  }
  const removed = obj.has("remove") ? c.list(["remove"], obj.get("remove")) : null;
  if (removed) checkNames(c, "remove", removed, STANDARD_APPS, "is not in the standard list", "steht nicht in der Standardliste");
  const extra = obj.has("extra") ? c.list(["extra"], obj.get("extra")) : null;
  if (extra) checkNames(c, "extra", extra, ON_REQUEST, "is not an app that Guppy brings only on request", "ist keine App, die Guppy nur auf Wunsch mitbringt");
  for (const key of ["add", "remove", "extra"]) {
    if (obj.has("apps") && obj.has(key)) {
      c.add([key], "value", `"${key}" changes the standard list, "apps" replaces it: use one or the other.`,
        `"${key}" ändert die Standardliste, "apps" ersetzt sie: Nur eines von beiden geht.`);
    }
  }
  const addresses = new Set<string>();
  const webApps = obj.has("web_apps") ? c.list(["web_apps"], obj.get("web_apps")) : null;
  webApps?.forEach((entry, index) => {
    const app = c.object(["web_apps", index], entry);
    if (app) checkWebApp(c, ["web_apps", index], app, addresses);
  });
  const kiosk = obj.has("kiosk") ? c.object(["kiosk"], obj.get("kiosk")) : null;
  if (kiosk) checkKiosk(c, kiosk);
  const accounts = obj.has("factory_reset_accounts")
    ? c.list(["factory_reset_accounts"], obj.get("factory_reset_accounts")) : null;
  const seen = new Set<string>();
  accounts?.forEach((entry, index) => {
    const path = ["factory_reset_accounts", index];
    const account = c.string(path, entry);
    if (account !== null) checkAccount(c, path, account, seen);
  });
  const home = obj.has("home") ? c.object(["home"], obj.get("home")) : null;
  if (home) checkHome(c, home);
  const sets = obj.has("app_sets") ? c.list(["app_sets"], obj.get("app_sets")) : null;
  if (sets) checkAppSets(c, sets);
  c.flag([], obj, "themed_icons");
}

const CHECKS: Record<ConfigFileName, (c: Checker, obj: JsonObject) => void> = {
  "device.json": checkDevice,
  "admin.json": checkAdmin,
  "network.json": checkNetwork,
  "classroom.json": checkClassroom,
  "netdrives.json": checkNetdrives,
  "desktop.json": checkDesktop,
  "server.json": checkServer,
  "android.json": checkAndroid,
};

export function checkDocument(name: ConfigFileName, doc: Document): Problem[] {
  const c = new Checker(doc);
  if (name === "netdrives.json" && Array.isArray(doc.data)) {
    // The form before "version": the list of services alone.
    checkServices(c, [], doc.data);
  } else {
    const obj = c.object([], doc.data);
    if (obj) {
      c.version(obj);
      CHECKS[name](c, obj);
    }
  }
  return c.problems;
}
