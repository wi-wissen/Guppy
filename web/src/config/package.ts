/*
 * The set of files a person loads into the page: what each one is, what is
 * wrong with it, and what goes to the tablet.
 */
import { addressKey } from "./address";
import { type ConfigFileName, CONFIG_FILES, checkDocument, echo } from "./checks";
import { ConfigError, decode, type Document, type Json, type Problem, parseDocument, strip } from "./json";
import { readZip } from "./zip";

export const MAX_WALLPAPER_BYTES = 20 * 1024 * 1024;

/** Files of Goldfish OS that mean nothing on a tablet. */
const GOLDFISH_ONLY = ["apps.json", "rooms.json", "inventory.csv"];

export interface InputFile {
  name: string;
  bytes: Uint8Array;
}

export type FileKind =
  | { kind: "config"; target: ConfigFileName }
  | { kind: "picture" }
  | { kind: "goldfish" }
  | { kind: "unknown" };

/** What a file is, by its name. Windows hides ".txt", so "device.json.txt" counts as device.json. */
export function fileKind(name: string): FileKind {
  const plain = name.toLowerCase().replace(/\.json\.txt$/, ".json");
  const target = CONFIG_FILES.find((file) => file === plain);
  if (target) return { kind: "config", target };
  if (/\.(jpe?g|png)$/.test(plain)) return { kind: "picture" };
  return { kind: GOLDFISH_ONLY.includes(plain) ? "goldfish" : "unknown" };
}

function tryParse(name: string, bytes: Uint8Array): Document | Problem {
  try {
    return parseDocument(name, bytes);
  } catch (error) {
    if (error instanceof ConfigError) return error.problem;
    throw error;
  }
}

/** The problems of one file on its own. */
export function checkFile(name: ConfigFileName, bytes: Uint8Array): Problem[] {
  const doc = tryParse(name, bytes);
  return "data" in doc ? checkDocument(name, doc) : [doc];
}

function isPicture(bytes: Uint8Array): boolean {
  const starts = (head: number[]) => head.every((value, i) => bytes[i] === value);
  return starts([0xff, 0xd8, 0xff]) || starts([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
}

export type ConfigFiles = ReadonlyMap<ConfigFileName, Uint8Array>;

/** The name of the picture desktop.json asks for, or null. */
export function wallpaperName(files: ConfigFiles): string | null {
  const bytes = files.get("desktop.json");
  const doc = bytes && tryParse("desktop.json", bytes);
  const name = doc && "data" in doc && doc.data instanceof Map ? doc.data.get("wallpaper") : null;
  return typeof name === "string" && strip(name) ? name : null;
}

/**
 * The problems of all files together: each file, the required ones, the
 * picture named in desktop.json, apps from a school server, both passwords and the usable key.
 */
export function checkPackage(files: ConfigFiles, picture: Uint8Array | null): Problem[] {
  const problems: Problem[] = [];
  for (const name of CONFIG_FILES) {
    const bytes = files.get(name);
    if (!bytes) {
      if (name === "device.json" || name === "admin.json") {
        problems.push({
          file: name, line: 0, code: "missing_file", en: "the file is missing.", de: "die Datei fehlt.",
        });
      }
      continue;
    }
    const doc = tryParse(name, bytes);
    if (!("data" in doc)) {
      problems.push(doc);
      continue;
    }
    const own = checkDocument(name, doc);
    problems.push(...own);
    if (own.length || !(doc.data instanceof Map)) continue;
    if (name === "desktop.json") problems.push(...checkPicture(doc, wallpaperName(files), picture));
    if (name === "admin.json" && doc.data.has("password_hash")) {
      problems.push({
        file: name, line: doc.line(["password_hash"]), code: "not_allowed",
        en: "a tablet needs the passwords themselves, not their hashes. It stores only its own hashes of them.",
        de: "ein Tablet braucht die Passwörter selbst, nicht ihre Hashes. Es speichert davon nur eigene Hashes.",
      });
    } else if (name === "admin.json") {
      // A tablet without one of the two would have a page nobody can open.
      for (const key of ["password", "root_password"]) {
        if (!doc.data.has(key)) problems.push({ file: name, line: doc.line([]), code: "missing_key", en: `"${key}" is missing.`, de: `"${key}" fehlt.` });
      }
    }
    if (name === "classroom.json" && doc.data.has("school_public_key")) {
      problems.push({
        file: name, line: doc.line(["school_public_key"]), code: "not_allowed",
        en: 'a setup needs "private_key" alone. This form comes from the school server only.',
        de: 'eine Einrichtung braucht nur "private_key". Diese Form kommt nur vom Schulserver.',
      });
    }
    if (name === "android.json" && !files.has("server.json")) problems.push(...appsWithoutServer(doc));
    // A school server may bring the bookmarks later.
    if (name === "android.json" && (files.has("desktop.json") || !files.has("server.json"))) {
      problems.push(...kioskWithoutBookmark(doc, files.get("desktop.json")));
    }
  }
  return problems;
}

function checkPicture(doc: Document, name: string | null, picture: Uint8Array | null): Problem[] {
  if (name === null) return [];
  const base = { file: doc.file, line: doc.line(["wallpaper"]) };
  const shown = echo(name);
  if (!picture) {
    return [{
      ...base, code: "missing_file",
      en: `the picture "${shown}" is not next to desktop.json.`,
      de: `das Bild "${shown}" liegt nicht neben desktop.json.`,
    }];
  }
  if (picture.length > MAX_WALLPAPER_BYTES) {
    return [{
      ...base, code: "too_large",
      en: `the picture "${shown}" is larger than 20 MB.`, de: `das Bild "${shown}" ist größer als 20 MB.`,
    }];
  }
  return isPicture(picture) ? [] : [{
    ...base, code: "picture",
    en: `"${shown}" is not a JPEG or PNG picture.`, de: `"${shown}" ist kein JPEG- oder PNG-Bild.`,
  }];
}

/** The tablet leaves out a website that is no page of the school. Without any other entry the kiosk would be empty. */
function kioskWithoutBookmark(android: Document, desktop: Uint8Array | undefined): Problem[] {
  const list = (value: unknown, key: string): unknown[] => {
    const found = value instanceof Map ? value.get(key) : null;
    return Array.isArray(found) ? found : [];
  };
  const kiosk = android.data instanceof Map ? android.data.get("kiosk") : null;
  const websites = list(kiosk, "web_apps");
  if (!(kiosk instanceof Map) || kiosk.get("enabled") !== true || list(kiosk, "packages").length || !websites.length) return [];
  // With a problem in desktop.json nobody knows its bookmarks.
  if (desktop && checkFile("desktop.json", desktop).length) return [];
  const doc = desktop && tryParse("desktop.json", desktop);
  const known = new Set([...list(doc && "data" in doc ? doc.data : null, "bookmarks"), ...list(android.data, "web_apps")]
    .map((it) => addressKey(String(it instanceof Map ? it.get("url") : ""))));
  return websites.some((it) => known.has(addressKey(String(it)))) ? [] : [{
    file: android.file, line: android.line(["kiosk", "web_apps"]), code: "empty",
    en: "the kiosk is enabled with websites only, and none of them is a bookmark of the school: nothing could be opened.",
    de: "der Kiosk ist nur mit Websites eingeschaltet, und keine davon ist ein Lesezeichen der Schule: Nichts ließe sich öffnen.",
  }];
}

function appsWithoutServer(doc: Document): Problem[] {
  const data = doc.data instanceof Map ? doc.data : new Map();
  return ["apps", "add"].flatMap((key) => {
    const apps: unknown = data.get(key);
    if (!Array.isArray(apps)) return [];
    return apps.flatMap((app, index): Problem[] =>
      app instanceof Map && app.get("source") === "server" ? [{
        file: doc.file, line: doc.line([key, index, "source"]), code: "needs_server",
        en: 'the source "server" needs server.json.', de: 'die Quelle "server" braucht server.json.',
      }] : []);
  });
}

// --- What goes to the tablet -------------------------------------------------------

export type Role = "pupil" | "teacher";
export interface DeviceIdentity {
  room: string;
  number: string;
  role: Role;
}

/** Room, number and role of a loaded device.json, as far as they are usable. */
export function identityFrom(bytes: Uint8Array): Partial<DeviceIdentity> {
  const doc = tryParse("device.json", bytes);
  if (!("data" in doc) || !(doc.data instanceof Map)) return {};
  const text = (key: string) => {
    const value = (doc.data as Map<string, unknown>).get(key);
    return typeof value === "string" ? strip(value).toLowerCase() : undefined;
  };
  const role = text("role");
  return {
    ...(text("room") ? { room: text("room")! } : {}),
    ...(text("number") ? { number: text("number")! } : {}),
    ...(role === "teacher" || role === "pupil" ? { role } : {}),
  };
}

/**
 * The problems of a loaded device.json, without those of room, number and role: the page asks for these
 * itself. A file that cannot be read at all keeps its problem.
 */
export function templateProblems(loaded: Uint8Array): Problem[] {
  const own = checkFile("device.json", loaded);
  if ("data" in tryParse("device.json", loaded)) {
    const filled = checkFile("device.json", deviceFile({ room: "a", number: "1", role: "pupil" }, loaded));
    return own.filter((it) => it.code === "version" || filled.some((other) => other.en === it.en));
  }
  return own;
}

const NAME_PART = /^[a-z0-9]+$/;
export const isNamePart = (text: string): boolean => NAME_PART.test(strip(text).toLowerCase());
export const isDeviceNameShort = (identity: DeviceIdentity): boolean => deviceName(identity).length <= 63;

/** device.json for one tablet. Other keys of a loaded device.json stay. [testing]: it is to stay on the channel "testing". */
export function deviceFile(identity: DeviceIdentity, loaded?: Uint8Array, testing = false): Uint8Array {
  const doc = loaded && tryParse("device.json", loaded);
  const base = doc && "data" in doc && doc.data instanceof Map ? Object.fromEntries(doc.data) : {};
  const data = {
    ...base,
    version: 1,
    room: strip(identity.room).toLowerCase(),
    number: strip(identity.number).toLowerCase(),
    role: identity.role,
    ...(testing ? { updates: "testing" } : {}),
  };
  return new TextEncoder().encode(`${JSON.stringify(data, null, 2)}\n`);
}

/** Whether the tablet with this device.json follows the channel "testing". */
export function isOnTesting(bytes: Uint8Array | undefined): boolean {
  const doc = bytes && tryParse("device.json", bytes);
  return Boolean(doc && "data" in doc && doc.data instanceof Map && doc.data.get("updates") === "testing");
}

export const deviceName = (identity: DeviceIdentity): string =>
  `${strip(identity.room).toLowerCase()}-${strip(identity.number).toLowerCase()}`;

/** The file as plain UTF-8, whatever encoding it was saved in. Lines stay where they are. */
export function toUtf8(name: ConfigFileName, bytes: Uint8Array): Uint8Array {
  return new TextEncoder().encode(decode(name, bytes));
}

/** The names of drives with dav:// addresses: they send the password readable. Allowed, but worth a word. */
export function openDrives(bytes: Uint8Array): string[] {
  const doc = tryParse("netdrives.json", bytes);
  if (!("data" in doc)) return [];
  const services = doc.data instanceof Map ? doc.data.get("services") : doc.data;
  return (Array.isArray(services) ? services : []).flatMap((service) => {
    const drives = service instanceof Map ? service.get("drives") : null;
    return (Array.isArray(drives) ? drives : []).flatMap((drive) => {
      const [name, url] = drive instanceof Map ? [drive.get("name"), drive.get("url")] : [];
      return typeof name === "string" && typeof url === "string" && /^dav:/i.test(url) ? [name] : [];
    });
  });
}

/** Apps from F-Droid without a signer: only f-droid.org itself can vouch for them, so the first installation needs the internet. */
export function appsWithoutSigner(bytes: Uint8Array): string[] {
  const doc = tryParse("android.json", bytes);
  const data = "data" in doc && doc.data instanceof Map ? doc.data : new Map();
  return ["apps", "add"].flatMap((key) => (Array.isArray(data.get(key)) ? data.get(key) as Json[] : [])).flatMap((app) => {
    const name = app instanceof Map && app.get("source") === "fdroid" && !app.has("signer") ? app.get("package") : null;
    return typeof name === "string" ? [name] : [];
  });
}

/** What a person has chosen, sorted by what it is. Later files of the same name win. */
export interface SortedFiles {
  config: Map<ConfigFileName, InputFile>;
  picture: InputFile | null;
  /** Files of Goldfish OS that mean nothing on a tablet. */
  goldfish: string[];
  unknown: string[];
  brokenZips: string[];
}

export async function sortFiles(files: InputFile[]): Promise<SortedFiles> {
  const sorted: SortedFiles = { config: new Map(), picture: null, goldfish: [], unknown: [], brokenZips: [] };
  for (const file of await unpack(files)) {
    const kind = fileKind(file.name);
    // As plain UTF-8, whatever encoding it was saved in.
    if (kind.kind === "config") sorted.config.set(kind.target, { name: file.name, bytes: plain(kind.target, file.bytes) });
    else if (kind.kind === "picture") sorted.picture = file;
    else if (kind.kind === "goldfish") sorted.goldfish.push(file.name);
    else (/\.zip$/i.test(file.name) ? sorted.brokenZips : sorted.unknown).push(file.name);
  }
  return sorted;
}

function plain(name: ConfigFileName, bytes: Uint8Array): Uint8Array {
  try {
    return toUtf8(name, bytes);
  } catch {
    return bytes; // The check says what is wrong with it.
  }
}

/** The Wi-Fi of a network.json without problems, null if it has none. */
export function wifiOf(bytes: Uint8Array): { ssid: string; password: string; hidden: boolean } | null {
  const doc = tryParse("network.json", bytes);
  const wifi = "data" in doc && doc.data instanceof Map ? doc.data.get("wifi") : null;
  if (!(wifi instanceof Map)) return null;
  const [ssid, password] = [wifi.get("ssid"), wifi.get("password")];
  return typeof ssid !== "string" ? null
    : { ssid, password: typeof password === "string" ? password : "", hidden: wifi.get("hidden") === true };
}

/** Unpacks ZIP files (the configuration editor of Goldfish OS makes one). */
export async function unpack(files: InputFile[]): Promise<InputFile[]> {
  const lists = await Promise.all(files.map(async (file) =>
    /\.zip$/i.test(file.name) ? (await readZip(file.bytes)) ?? [file] : [file]));
  return lists.flat();
}
