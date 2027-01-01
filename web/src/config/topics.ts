/*
 * What the forms of the setup pages show and write. A form reads a file into a plain model, and writes the model back
 * over the file: what the form does not know stays. Null means "no file": the standard. Free of any framework.
 */
import { hasLayout, readLayout } from "../layout/model";
import { ON_REQUEST, STANDARD_APPS } from "./checks";
import { parseDocument, plain, strip } from "./json";
import type { ConfigFileName } from "./checks";

type Data = Record<string, unknown>;
type File = Uint8Array | null;

const isData = (value: unknown): value is Data => typeof value === "object" && value !== null && !Array.isArray(value);
const listOf = (value: unknown): Data[] => (Array.isArray(value) ? value.filter(isData) : []);
const textOf = (value: unknown): string => (typeof value === "string" ? value : "");

/** The content of a file, {} without one or if it cannot be read. */
export function dataOf(name: ConfigFileName, bytes: File): Data {
  if (!bytes) return {};
  try {
    const data = plain(parseDocument(name, bytes).data);
    return isData(data) ? data : name === "netdrives.json" && Array.isArray(data) ? { services: data } : {};
  } catch {
    return {};
  }
}

/** Whether a form can show the file at all. */
export function isReadable(name: ConfigFileName, bytes: File): boolean {
  if (!bytes) return true;
  try {
    const { data } = parseDocument(name, bytes);
    return data instanceof Map || (name === "netdrives.json" && Array.isArray(data));
  } catch {
    return false;
  }
}

/** [data] as a file. Null if nothing but the version is left. */
function fileOf(data: Data): File {
  const { version: _version, ...rest } = data;
  const used = Object.fromEntries(Object.entries(rest).filter(([, value]) => value !== undefined));
  return Object.keys(used).length ? new TextEncoder().encode(`${JSON.stringify({ version: 1, ...used }, null, 2)}\n`) : null;
}

// --- The two passwords and Wi-Fi

export interface Passwords {
  /** For teaching. */
  admin: string;
  /** For everything. */
  main: string;
}
export function readPasswords(bytes: File): Passwords {
  const { password, root_password: main } = dataOf("admin.json", bytes);
  return { admin: textOf(password), main: textOf(main) };
}
export const writePasswords = ({ admin, main }: Passwords): File => fileOf({ password: admin || undefined, root_password: main || undefined });

export interface Wifi {
  ssid: string;
  password: string;
  hidden: boolean;
}
export function readWifi(bytes: File): Wifi {
  const { wifi } = dataOf("network.json", bytes);
  const it = isData(wifi) ? wifi : {};
  return { ssid: textOf(it.ssid), password: textOf(it.password), hidden: it.hidden === true };
}
export const writeWifi = ({ ssid, password, hidden }: Wifi): File => fileOf({
  wifi: strip(ssid) || password ? { ssid: strip(ssid), ...(password ? { password } : {}), ...(hidden ? { hidden: true } : {}) } : undefined,
});

// --- Apps

export const STANDARD_IDS = Object.keys(STANDARD_APPS);
export const REQUEST_IDS = Object.keys(ON_REQUEST);

/** An app of the school. [rest]: signer aside, what the form does not show, for example "settings". */
export interface OwnApp {
  package: string;
  /** "fdroid", "server" or "address". */
  from: "fdroid" | "server" | "address";
  address: string;
  signer: string;
  rest: Data;
}
export interface Apps {
  /** The file has a whole list of its own instead of the standard list. */
  whole: boolean;
  removed: string[];
  /** Of those that come only on request. */
  extra: string[];
  own: OwnApp[];
  /** Icons as a drawing in the colour of the school. */
  themed: boolean;
}
export const newApp = (): OwnApp => ({ package: "", from: "fdroid", address: "", signer: "", rest: {} });

const namesOf = (list: unknown): string[] => (Array.isArray(list) ? list.filter((it) => typeof it === "string") : []);

export function readApps(bytes: File): Apps {
  const data = dataOf("android.json", bytes);
  return {
    whole: Array.isArray(data.apps), themed: data.themed_icons === true,
    removed: namesOf(data.remove), extra: namesOf(data.extra),
    own: listOf(data.apps ?? data.add).map(({ package: name, source, signer, ...rest }) => {
      const from = source === "fdroid" || source === "server" ? source : "address";
      return { package: textOf(name), from, address: from === "address" ? textOf(source) : "", signer: textOf(signer), rest };
    }),
  };
}

export function writeApps({ whole, removed, extra, own, themed }: Apps, bytes: File): File {
  const { apps: _apps, add: _add, remove: _remove, extra: _extra, themed_icons: _themed, ...others } = dataOf("android.json", bytes);
  const rest = themed ? { ...others, themed_icons: true } : others;
  // A line that nobody has filled in yet is no app.
  const list = own.filter((it) => strip(it.package) || strip(it.address)).map((it) => ({
    package: packageFrom(it.package),
    source: it.from === "address" ? withScheme(it.address) : it.from,
    ...(strip(it.signer) ? { signer: strip(it.signer) } : {}),
    ...it.rest,
  }));
  return fileOf(whole ? { ...rest, apps: list }
    : { ...rest, add: list.length ? list : undefined, remove: removed.length ? removed : undefined, extra: extra.length ? extra : undefined });
}

/** What a person copies from f-droid.org: the address of an app's page stands for its name. */
export const packageFrom = (text: string): string => /^https:\/\/f-droid\.org\/(?:[a-z_A-Z-]+\/)?packages\/([\w.]+)/.exec(strip(text))?.[1] ?? strip(text);

// --- Bookmarks and appearance

export const ACCENT_COLOURS = {
  blue: "#3584e4", teal: "#2190a4", green: "#3a944a", yellow: "#c88800", orange: "#ed5b00", red: "#e62d42", pink: "#d56199",
  purple: "#9141ac", slate: "#6f8396",
} as const;
export type AccentName = keyof typeof ACCENT_COLOURS;

export interface Desktop {
  bookmarks: { title: string; url: string }[];
  /** "" is the standard. */
  style: "" | "light" | "dark";
  accent: "" | AccentName;
  /** The name of the school's own picture. */
  wallpaper: string;
}
export function readDesktop(bytes: File): Desktop {
  const data = dataOf("desktop.json", bytes);
  const look = isData(data.appearance) ? data.appearance : {};
  return {
    bookmarks: listOf(data.bookmarks).map((it) => ({ title: textOf(it.title), url: textOf(it.url) })),
    style: look.style === "light" || look.style === "dark" ? look.style : "",
    accent: Object.hasOwn(ACCENT_COLOURS, textOf(look.accent)) ? look.accent as AccentName : "",
    wallpaper: textOf(data.wallpaper),
  };
}
export function writeDesktop({ bookmarks, style, accent, wallpaper }: Desktop, bytes: File): File {
  const data = dataOf("desktop.json", bytes);
  const { style: _style, accent: _accent, ...others } = isData(data.appearance) ? data.appearance : {};
  const list = bookmarks.map((it) => ({ title: strip(it.title), url: withScheme(it.url) })).filter((it) => it.title || it.url);
  const look = { ...others, ...(style ? { style } : {}), ...(accent ? { accent } : {}) };
  return fileOf({
    ...data, bookmarks: list.length ? list : undefined, wallpaper: wallpaper || undefined,
    appearance: Object.keys(look).length ? look : undefined,
  });
}

/** "www.school.example" as a person types it, with https://. Everything else stays. */
export const withScheme = (address: string): string =>
  (/^[a-z0-9-]+(\.[a-z0-9-]+)+([/:?].*)?$/i.test(strip(address)) ? `https://${strip(address)}` : strip(address));

// --- Network drives

export interface Drive {
  name: string;
  url: string;
  personal: boolean;
}
export interface Service {
  name: string;
  domain: string;
  drives: Drive[];
}
export const newDrive = (): Drive => ({ name: "", url: "", personal: false });
export const newService = (): Service => ({ name: "", domain: "", drives: [newDrive()] });
export const readServices = (bytes: File): Service[] => listOf(dataOf("netdrives.json", bytes).services).map((it) => ({
  name: textOf(it.name), domain: textOf(it.domain),
  drives: listOf(it.drives).map((drive) => ({ name: textOf(drive.name), url: textOf(drive.url), personal: drive.personal === true })),
}));
export function writeServices(services: readonly Service[]): File {
  const list = services.map(({ name, domain, drives }) => ({
    name: strip(name), ...(strip(domain) ? { domain: strip(domain) } : {}),
    drives: drives.map((it) => ({ name: strip(it.name), url: strip(it.url), ...(it.personal ? { personal: true } : {}) })).filter((it) => it.name || it.url),
  })).filter((it) => it.name || it.drives.length);
  return fileOf({ services: list.length ? list : undefined });
}

// --- The keys of the school

export const readSchoolKey = (bytes: File): string => textOf(dataOf("classroom.json", bytes).private_key);
export const writeSchoolKey = (key: string): File => fileOf({ private_key: strip(key) ? `${strip(key)}\n` : undefined });

export interface Server {
  key: string;
  server: string;
}
export function readServer(bytes: File): Server {
  const { key, server } = dataOf("server.json", bytes);
  return { key: textOf(key), server: textOf(server) };
}
export const writeServer = ({ key, server }: Server): File =>
  fileOf({ key: strip(key) || (strip(server) ? "" : undefined), server: strip(server) || undefined });

// --- What a school has changed

export const TOPICS = ["apps", "desktop", "layout", "netdrives", "classroom", "server"] as const;
export type Topic = (typeof TOPICS)[number];
export const TOPIC_FILES: Record<Topic, ConfigFileName> = {
  apps: "android.json", desktop: "desktop.json", layout: "android.json", netdrives: "netdrives.json",
  classroom: "classroom.json", server: "server.json",
};

/** Whether a part differs from the standard. */
export function isChanged(topic: Topic, bytes: File): boolean {
  // The page makes the key by itself: without one the classroom has been switched off.
  if (topic === "classroom") return !readSchoolKey(bytes);
  if (!bytes) return false;
  if (topic === "apps") {
    const { whole, removed, extra, own, themed } = readApps(bytes);
    return whole || themed || removed.length + extra.length + own.length > 0;
  }
  if (topic === "layout") {
    const layout = readLayout(bytes);
    return layout !== null && (hasLayout(layout) || layout.kiosk.enabled || layout.notifying.length > 0);
  }
  return true;
}
