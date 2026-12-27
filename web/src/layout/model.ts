/*
 * What stands where on the start screen: "home" and "app_sets" of android.json (android/config/API.md), and every way
 * to change it. No function changes its argument, so that a step can be undone.
 */
import { addressKey, splitWebAddress } from "../config/address";
import { APP, STANDARD_APPS } from "../config/checks";
import { MAX_DOCK, MAX_GRID, MAX_ITEMS, MAX_NAME } from "../config/home";
import { checkFile } from "../config/package";
import { type Json, parseDocument, type Problem, strip } from "../config/json";
import { appCategory, appName, CATEGORIES, type Category, siteCategory, siteName } from "./catalog";

export interface Folder {
  folder: string;
  items: string[];
}
/** An application ID or the address of a bookmark. */
export type Entry = string | Folder;
export interface AppSet {
  name: string;
  items: string[];
}
/** The tablets show nothing but these, always. */
export interface Kiosk {
  enabled: boolean;
  items: string[];
}
export interface Layout {
  dock: string[];
  grid: Entry[];
  allApps: boolean;
  sets: AppSet[];
  kiosk: Kiosk;
  /** The apps of the list whose notifications pupils see and hear. */
  notifying: string[];
}
/** "dock", "grid" or the key of a folder. */
export type ListKey = string;
/** Where something goes: before the entry with this key, or at the end. */
export interface Target {
  list: ListKey;
  before: string | null;
}


export const emptyLayout = (): Layout => ({ dock: [], grid: [], allApps: true, sets: [], kiosk: { enabled: false, items: [] }, notifying: [] });

export const isFolder = (entry: Entry): entry is Folder => typeof entry !== "string";
export const isAddress = (item: string): boolean => item.includes("://");
const folderKey = (name: string): string => `folder:${strip(name).toLowerCase()}`;
/** The same for two ways to write one address. */
export const itemKey = (item: string): string => (isAddress(item) ? addressKey(item) : item);
export const keyOf = (entry: Entry): string => (isFolder(entry) ? folderKey(entry.folder) : itemKey(entry));

const copyFolder = (it: Folder): Folder => ({ folder: it.folder, items: [...it.items] });
/** By hand: structuredClone refuses what Vue watches. */
const copy = (layout: Layout): Layout => ({
  dock: [...layout.dock], grid: layout.grid.map((it) => (isFolder(it) ? copyFolder(it) : it)), allApps: layout.allApps,
  sets: layout.sets.map((it) => ({ name: it.name, items: [...it.items] })), notifying: [...layout.notifying],
  kiosk: { enabled: layout.kiosk.enabled, items: [...layout.kiosk.items] },
});

const itemsOf = (layout: Layout): string[] =>
  [...layout.dock, ...layout.grid.flatMap((it) => (isFolder(it) ? it.items : [it]))];
export const placedKeys = (layout: Layout): Set<string> => new Set(itemsOf(layout).map(itemKey));

export function folderAt(layout: Layout, key: string): Folder | null {
  return layout.grid.filter(isFolder).find((it) => keyOf(it) === key) ?? null;
}

function listAt(layout: Layout, key: ListKey): Entry[] | null {
  return key === "dock" ? layout.dock : key === "grid" ? layout.grid : folderAt(layout, key)?.items ?? null;
}

/** The list in which an entry stands. */
export function listOf(layout: Layout, key: string): ListKey | null {
  if (layout.dock.some((it) => keyOf(it) === key)) return "dock";
  if (layout.grid.some((it) => keyOf(it) === key)) return "grid";
  const folder = layout.grid.filter(isFolder).find((it) => it.items.some((item) => itemKey(item) === key));
  return folder ? keyOf(folder) : null;
}

export function positionOf(layout: Layout, key: string): { at: number; of: number } | null {
  const list = listOf(layout, key);
  const entries = list && listAt(layout, list);
  return entries ? { at: entries.findIndex((it) => keyOf(it) === key), of: entries.length } : null;
}

/** Takes an entry out. A folder that is empty then goes with it. */
function take(layout: Layout, key: string): Entry | null {
  const list = listOf(layout, key);
  if (!list) return null;
  const entries = listAt(layout, list)!;
  const [entry] = entries.splice(entries.findIndex((it) => keyOf(it) === key), 1);
  return entry!;
}

const tidy = (layout: Layout): Layout => ({ ...layout, grid: layout.grid.filter((it) => !isFolder(it) || it.items.length) });

/** Moves [what], or adds it if it is new. Null if it cannot stand there. */
export function place(layout: Layout, what: Entry, to: Target): Layout | null {
  const key = keyOf(what);
  if (to.before === key || to.list === key || (isFolder(what) && to.list !== "grid")) return null;
  const next = copy(layout);
  const entry = take(next, key) ?? what;
  const entries = listAt(next, to.list);
  const most = to.list === "dock" ? MAX_DOCK : to.list === "grid" ? MAX_GRID : MAX_ITEMS;
  if (!entries || entries.length >= most) return null;
  const at = to.before === null ? -1 : entries.findIndex((it) => keyOf(it) === to.before);
  entries.splice(at < 0 ? entries.length : at, 0, entry);
  return tidy(next);
}

/** Some places forward (negative) or back in its own list. Null at the end of it. */
export function shift(layout: Layout, key: string, by: number): Layout | null {
  const position = positionOf(layout, key);
  if (!position) return null;
  const at = Math.min(Math.max(position.at + by, 0), position.of - 1);
  if (at === position.at) return null;
  const next = copy(layout);
  const entries = listAt(next, listOf(next, key)!)!;
  const [entry] = entries.splice(position.at, 1);
  entries.splice(at, 0, entry!);
  return next;
}

export function remove(layout: Layout, key: string): Layout {
  const next = copy(layout);
  take(next, key);
  return tidy(next);
}

/** [name], or with the first number that makes it the only one. */
export function freeName(taken: readonly string[], name: string): string {
  const used = new Set(taken.map((it) => strip(it).toLowerCase()));
  for (let count = 1; ; count++) {
    const next = count === 1 ? name : `${name} ${count}`;
    if (!used.has(next.toLowerCase())) return next;
  }
}

const folderNames = (layout: Layout): string[] => layout.grid.filter(isFolder).map((it) => it.folder);

/** Puts one item onto another: into its folder, or a new folder of both at the place of [onto]. */
export function combine(layout: Layout, what: string, onto: string, name: string): Layout | null {
  const target = layout.grid.find((it) => keyOf(it) === onto);
  if (target === undefined || itemKey(what) === onto) return null;
  if (isFolder(target)) return place(layout, what, { list: onto, before: null });
  const next = copy(layout);
  take(next, itemKey(what));
  const folder: Folder = { folder: freeName(folderNames(next), name), items: [target, what] };
  next.grid[next.grid.findIndex((it) => keyOf(it) === onto)] = folder;
  return tidy(next);
}

/** A new folder with one item, at the place of the item or at the end. */
export function newFolder(layout: Layout, what: string, name: string): Layout | null {
  const key = itemKey(what);
  const next = copy(layout);
  const folder: Folder = { folder: freeName(folderNames(next), name), items: [what] };
  const at = next.grid.findIndex((it) => keyOf(it) === key);
  if (at >= 0) next.grid[at] = folder;
  else {
    if (next.grid.length >= MAX_GRID) return null;
    take(next, key);
    next.grid.push(folder);
  }
  return tidy(next);
}

/** Null if the name is empty, too long or used by another folder. */
export function renameFolder(layout: Layout, key: string, name: string): Layout | null {
  const next = copy(layout);
  const folder = folderAt(next, key);
  if (!folder || !isGoodName(name, folderNames(next).filter((it) => folderKey(it) !== key))) return null;
  folder.folder = strip(name);
  return next;
}

/** The items of a folder take its place. */
export function dissolve(layout: Layout, key: string): Layout | null {
  const next = copy(layout);
  const at = next.grid.findIndex((it) => keyOf(it) === key);
  const folder = next.grid[at];
  if (folder === undefined || !isFolder(folder) || next.grid.length - 1 + folder.items.length > MAX_GRID) return null;
  next.grid.splice(at, 1, ...folder.items);
  return next;
}

export function isGoodName(name: string, others: readonly string[]): boolean {
  const text = strip(name);
  return text.length > 0 && text.length <= MAX_NAME && !/[\0-\x1f\x7f-\x9f]/.test(text) && !others.some((it) => strip(it).toLowerCase() === text.toLowerCase());
}

// --- What there is to choose from ---------------------------------------------------

export interface Choice {
  item: string;
  label: string;
  /** Named by the start screen only: neither an app of the list or the kiosk nor a page of the school. */
  loose: boolean;
  /** A website that the school lets open in the browser, not in a window of its own. */
  inBrowser?: boolean;
}

const mapOf = (value: Json | undefined): ReadonlyMap<string, Json> => (value instanceof Map ? value : new Map());
const listIn = (value: Json | undefined): Json[] => (Array.isArray(value) ? value : []);
const texts = (value: Json | undefined): string[] => listIn(value).filter((it) => typeof it === "string");

function read(name: "android.json" | "desktop.json", bytes: Uint8Array | null): ReadonlyMap<string, Json> | null {
  if (!bytes) return new Map();
  return checkFile(name, bytes).length ? null : mapOf(parseDocument(name, bytes).data);
}

/** Null if android.json has a problem: it has to be corrected first. */
export function readLayout(android: Uint8Array | null): Layout | null {
  const data = read("android.json", android);
  if (!data) return null;
  const home = mapOf(data.get("home"));
  const kiosk = mapOf(data.get("kiosk"));
  return {
    dock: texts(home.get("dock")),
    grid: listIn(home.get("grid")).map((it) =>
      it instanceof Map ? { folder: strip(String(it.get("folder"))), items: texts(it.get("items")) } : String(it)),
    allApps: home.get("all_apps") !== false,
    sets: listIn(data.get("app_sets")).map((it) => ({ name: strip(String(mapOf(it).get("name"))), items: texts(mapOf(it).get("items")) })),
    kiosk: { enabled: kiosk.get("enabled") === true, items: [...texts(kiosk.get("packages")), ...texts(kiosk.get("web_apps"))] },
    notifying: ownApps(data).map(mapOf).filter((it) => it.get("notifications") === true).map((it) => String(it.get("package"))),
  };
}

/** Whether a tablet shows it in the kiosk: every app, and the pages of the school. Those always have a window of their own there. */
export const inKiosk = (choice: Choice): boolean => !isAddress(choice.item) || !choice.loose;

/** The entries of the file, whether they replace the standard list or come on top of it. */
const ownApps = (data: ReadonlyMap<string, Json>): Json[] => [...listIn(data.get("apps")), ...listIn(data.get("add"))];

/** What Guppy installs without an entry. */
const standardApps = (data: ReadonlyMap<string, Json>): string[] => {
  const removed = texts(data.get("remove"));
  return data.has("apps") ? [] : Object.entries(STANDARD_APPS).filter(([id]) => !removed.includes(id)).map(([, name]) => name);
};

/** The apps with an entry in the file: only they have settings of their own. */
export const listedApps = (android: Uint8Array | null): string[] =>
  ownApps(read("android.json", android) ?? new Map()).map((it) => String(mapOf(it).get("package")));

/** An android.json that wants none, not even those of the standard list. */
export const NO_APPS = new TextEncoder().encode('{"version": 1, "apps": []}');

/** The apps and bookmarks of the configuration, then what only the layout names. */
export function choices(android: Uint8Array | null, desktop: Uint8Array | null, layout: Layout): Choice[] {
  const found = new Map<string, Choice>();
  const add = (item: string, title: string | null, loose: boolean) => {
    if (!found.has(itemKey(item))) found.set(itemKey(item), { item, label: title ?? labelOf(item), loose });
  };
  const data = read("android.json", android) ?? new Map<string, Json>();
  for (const app of ownApps(data)) add(String(mapOf(app).get("package")), null, false);
  for (const name of standardApps(data)) add(name, null, false);
  for (const name of texts(mapOf(data.get("kiosk")).get("packages"))) add(name, null, false);
  for (const page of listIn((read("desktop.json", desktop) ?? new Map<string, Json>()).get("bookmarks"))) {
    const url = String(mapOf(page).get("url"));
    if (splitWebAddress(url)) add(url, strip(String(mapOf(page).get("title"))), false);
  }
  for (const page of listIn(data.get("web_apps")).map(mapOf)) {
    const url = String(page.get("url"));
    add(url, page.has("name") ? strip(String(page.get("name"))) : null, false);
    if (page.get("open") === "browser") found.get(itemKey(url))!.inBrowser = true;
  }
  for (const item of [...itemsOf(layout), ...layout.sets.flatMap((it) => it.items), ...layout.kiosk.items]) add(item, null, true);
  // "Meine Dateien" is no tile to place: it stands in the dock by itself.
  found.delete(APP);
  return [...found.values()];
}

/** A name to show: the known one, else the last part of the application ID or the server. */
export const labelOf = (item: string): string =>
  isAddress(item) ? siteName(splitWebAddress(item)?.host ?? item) : appName(item);

// --- A proposal ---------------------------------------------------------------------

const categoryOf = (item: string): Category | null =>
  isAddress(item) ? siteCategory(splitWebAddress(item)?.host ?? "") : appCategory(item);

/**
 * Sorts what lies loose on the pages, or nowhere yet, into folders by the short list of school apps. Two of a kind make
 * a folder; the rest stays loose. Dock and folders with their content stay. Null if there is nothing to sort.
 */
export function suggestFolders(layout: Layout, available: readonly string[], names: Record<Category, string>): Layout | null {
  let next = copy(layout);
  const placed = placedKeys(layout);
  const fresh = available.filter((it) => !placed.has(itemKey(it)));
  const loose = [...layout.grid.filter((it) => !isFolder(it)), ...fresh] as string[];
  for (const category of CATEGORIES) {
    const alike = loose.filter((it) => categoryOf(it) === category);
    const key = folderKey(names[category]);
    const [first, ...rest] = alike;
    if (first === undefined || (!rest.length && !folderAt(next, key))) continue;
    let left = alike;
    if (!folderAt(next, key)) {
      const made = newFolder(next, first, names[category]);
      if (!made) continue;
      next = made;
      left = rest;
    }
    for (const item of left) next = place(next, item, { list: key, before: null }) ?? next;
  }
  const sorted = placedKeys(next);
  for (const item of fresh) if (!sorted.has(itemKey(item))) next = place(next, item, { list: "grid", before: null }) ?? next;
  return JSON.stringify(next) === JSON.stringify(layout) ? null : next;
}

// --- Back into the file -------------------------------------------------------------

const plain = (value: Json): unknown =>
  value instanceof Map ? Object.fromEntries([...value].map(([key, it]) => [key, plain(it)]))
    : Array.isArray(value) ? value.map(plain) : value;

/** android.json with this layout. Everything else in it stays. */
export function writeLayout(android: Uint8Array | null, layout: Layout): Uint8Array {
  const data = read("android.json", android);
  if (!data) throw new Error("android.json has problems");
  const { home: _home, app_sets: _sets, ...rest } = plain(new Map(data)) as Record<string, unknown>;
  const home = {
    ...(layout.dock.length ? { dock: layout.dock } : {}),
    ...(layout.grid.length ? { grid: layout.grid } : {}),
    ...(layout.allApps ? {} : { all_apps: false }),
  };
  const before = readLayout(android)!.kiosk;
  const { enabled, items } = layout.kiosk;
  const websites = items.filter(isAddress);
  const kiosk = enabled === before.enabled && items.join("\n") === before.items.join("\n") ? {}
    : { kiosk: { enabled, packages: items.filter((it) => !isAddress(it)), ...(websites.length ? { web_apps: websites } : {}) } };
  const marked = (key: string) => (Array.isArray(rest[key]) ? { [key]: (rest[key] as Record<string, unknown>[]).map((app) => {
    const wanted = layout.notifying.includes(String(app.package));
    if (wanted === (app.notifications === true)) return app;
    const { notifications: _notifications, ...others } = app;
    return wanted ? { ...others, notifications: true } : others;
  }) } : {});
  const result = {
    version: 1, ...rest, ...kiosk, ...marked("apps"), ...marked("add"),
    ...(Object.keys(home).length ? { home } : {}),
    ...(layout.sets.length ? { app_sets: layout.sets } : {}),
  };
  return new TextEncoder().encode(`${JSON.stringify(result, null, 2)}\n`);
}

export const hasLayout = (layout: Layout): boolean =>
  layout.dock.length + layout.grid.length + layout.sets.length > 0 || !layout.allApps;

/** What the configuration rules say about an app or address that a person typed. */
export function itemProblems(item: string): Problem[] {
  return checkFile("android.json", writeLayout(null, { ...emptyLayout(), grid: [item] }));
}

/** For a QR code that would get too dense. */
export function withoutLayout(android: Uint8Array): Uint8Array {
  const { kiosk, notifying } = readLayout(android)!;
  return writeLayout(android, { ...emptyLayout(), kiosk, notifying });
}
