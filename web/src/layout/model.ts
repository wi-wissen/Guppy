/*
 * What stands where on the start screen: "home" and "app_sets" of android.json (android/config/API.md), and every way
 * to change it. No function changes its argument, so that a step can be undone.
 */
import { addressKey, splitWebAddress } from "../config/address";
import { APP, ON_REQUEST, STANDARD_APPS } from "../config/checks";
import { MAX_DOCK, MAX_GRID, MAX_ITEMS, MAX_NAME, MAX_PAGES } from "../config/home";
import { checkFile } from "../config/package";
import { type Json, parseDocument, plain, type Problem, strip } from "../config/json";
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
  /** Everything on the pages, in its order. */
  grid: Entry[];
  /** The entries that begin a new page. See [pagesOf]. */
  breaks: string[];
  /** The school has no start screen of its own: dock and pages show the one that Guppy brings, and are not written. */
  preset: boolean;
  sets: AppSet[];
  kiosk: Kiosk;
  /** The apps of the list whose notifications pupils see and hear. */
  notifying: string[];
}
/** "dock", "grid", "page:0", "page:1" … or the key of a folder. */
export type ListKey = string;
/** Where something goes: before the entry with this key, or at the end. */
export interface Target {
  list: ListKey;
  before: string | null;
}


export const emptyLayout = (): Layout => ({ dock: [], grid: [], breaks: [], preset: true, sets: [], kiosk: { enabled: false, items: [] }, notifying: [] });

export const isFolder = (entry: Entry): entry is Folder => typeof entry !== "string";
export const isAddress = (item: string): boolean => item.includes("://");
const folderKey = (name: string): string => `folder:${strip(name).toLowerCase()}`;
/** The same for two ways to write one address. */
export const itemKey = (item: string): string => (isAddress(item) ? addressKey(item) : item);
export const keyOf = (entry: Entry): string => (isFolder(entry) ? folderKey(entry.folder) : itemKey(entry));

const copyFolder = (it: Folder): Folder => ({ folder: it.folder, items: [...it.items] });
export const gridPage = (at: number): ListKey => `page:${at}`;
/** Whether [list] is a place on the pages: all of them, or one. */
export const isOnPages = (list: ListKey): boolean => list === "grid" || list.startsWith("page:");

/** The pages of the school, at least one. */
export function pagesOf(layout: Pick<Layout, "grid" | "breaks">): Entry[][] {
  const pages: Entry[][] = [[]];
  for (const entry of layout.grid) {
    if (layout.breaks.includes(keyOf(entry)) && pages.at(-1)!.length) pages.push([]);
    pages.at(-1)!.push(entry);
  }
  return pages;
}

/** The way back. Folders and pages that are empty go. */
export function fromPages(pages: readonly Entry[][]): Pick<Layout, "grid" | "breaks"> {
  const left = pages.map((page) => page.filter((it) => !isFolder(it) || it.items.length)).filter((page) => page.length);
  return { grid: left.flat(), breaks: left.slice(1).map((page) => keyOf(page[0]!)) };
}

/** A copy that may be changed, with the pages as lists. By hand: structuredClone refuses what Vue watches. */
interface Open {
  dock: string[];
  pages: Entry[][];
}
const open = (layout: Layout): Open => ({
  dock: [...layout.dock], pages: pagesOf(layout).map((page) => page.map((it) => (isFolder(it) ? copyFolder(it) : it))),
});
const close = (layout: Layout, { dock, pages }: Open): Layout => ({ ...layout, preset: false, dock, ...fromPages(pages) });

const itemsOf = (layout: Layout): string[] =>
  [...layout.dock, ...layout.grid.flatMap((it) => (isFolder(it) ? it.items : [it]))];
export const placedKeys = (layout: Layout): Set<string> => new Set(itemsOf(layout).map(itemKey));

export function folderAt(layout: Layout, key: string): Folder | null {
  return layout.grid.filter(isFolder).find((it) => keyOf(it) === key) ?? null;
}

/** What stands in a list, in its order. */
export function entriesOf(layout: Layout, list: ListKey): Entry[] {
  if (list === "dock") return layout.dock;
  if (list === "grid") return layout.grid;
  return isOnPages(list) ? pagesOf(layout)[Number(list.slice(5))] ?? [] : folderAt(layout, list)?.items ?? [];
}

/** The page on which an entry stands, null for one in the dock or in a folder. */
export function pageWith(layout: Layout, key: string): number | null {
  const page = pagesOf(layout).findIndex((it) => it.some((entry) => keyOf(entry) === key));
  return page < 0 ? null : page;
}

/** The list in which an entry stands. */
export function listOf(layout: Layout, key: string): ListKey | null {
  if (layout.dock.some((it) => keyOf(it) === key)) return "dock";
  if (layout.grid.some((it) => keyOf(it) === key)) return "grid";
  const folder = layout.grid.filter(isFolder).find((it) => it.items.some((item) => itemKey(item) === key));
  return folder ? keyOf(folder) : null;
}

/** Counted on its page, if the school has made pages. */
export function positionOf(layout: Layout, key: string): { list: ListKey; at: number; of: number } | null {
  const place = listOf(layout, key);
  if (!place) return null;
  const list = place === "grid" && layout.breaks.length ? gridPage(pageWith(layout, key)!) : place;
  const entries = entriesOf(layout, list);
  return { list, at: entries.findIndex((it) => keyOf(it) === key), of: entries.length };
}

const at = (entries: readonly Entry[], key: string): number => entries.findIndex((it) => keyOf(it) === key);

/** The list in which an entry stands, to be changed. */
function holder(it: Open, key: string): Entry[] | null {
  const lists: Entry[][] = [it.dock, ...it.pages, ...it.pages.flat().filter(isFolder).map((folder) => folder.items)];
  return lists.find((list) => at(list, key) >= 0) ?? null;
}

/** Takes an entry out. Its folder and its page stay for now, even if they are empty. */
function take(it: Open, key: string): Entry | null {
  const list = holder(it, key);
  return list ? list.splice(at(list, key), 1)[0]! : null;
}

function target(it: Open, { list, before }: Target): Entry[] | null {
  if (list === "dock") return it.dock;
  if (list === "grid") return (before === null ? null : it.pages.find((page) => at(page, before) >= 0)) ?? it.pages.at(-1)!;
  if (isOnPages(list)) return it.pages[Number(list.slice(5))] ?? null;
  return it.pages.flat().filter(isFolder).find((folder) => keyOf(folder) === list)?.items ?? null;
}

/** Moves [what], or adds it if it is new. Null if it cannot stand there. */
export function place(layout: Layout, what: Entry, to: Target): Layout | null {
  const key = keyOf(what);
  if (to.before === key || to.list === key || (isFolder(what) && !isOnPages(to.list))) return null;
  const next = open(layout);
  const entry = take(next, key) ?? what;
  const entries = target(next, to);
  const [full, most] = to.list === "dock" ? [next.dock.length, MAX_DOCK]
    : isOnPages(to.list) ? [next.pages.flat().length, MAX_GRID] : [entries?.length ?? 0, MAX_ITEMS];
  if (!entries || full >= most) return null;
  const position = to.before === null ? -1 : at(entries, to.before);
  entries.splice(position < 0 ? entries.length : position, 0, entry);
  return close(layout, next);
}

/** Some places forward (negative) or back in its own list, and on to the next page. Null at the end of it. */
export function shift(layout: Layout, key: string, by: number): Layout | null {
  const next = open(layout);
  let list = holder(next, key);
  if (!list) return null;
  let steps = 0;
  for (; steps < Math.abs(by); steps++) {
    const from = at(list, key);
    const to = from + Math.sign(by);
    const page: Entry[] | undefined = next.pages[next.pages.indexOf(list) + Math.sign(by)];
    if (to >= 0 && to < list.length) list.splice(to, 0, ...list.splice(from, 1));
    else if (next.pages.includes(list) && page) {
      const [entry] = list.splice(from, 1);
      if (by < 0) page.push(entry!);
      else page.unshift(entry!);
      list = page;
    } else break;
  }
  return steps ? close(layout, next) : null;
}

/** Onto a page of its own, right after the one where it stands, or after the last. Null if it is alone on one already. */
export function toNewPage(layout: Layout, what: Entry): Layout | null {
  const key = keyOf(what);
  const page = pageWith(layout, key);
  const next = open(layout);
  const entry = take(next, key) ?? what;
  const alone = page !== null && !next.pages[page]!.length;
  if (alone || !next.pages.flat().length || next.pages.length >= MAX_PAGES || next.pages.flat().length >= MAX_GRID) return null;
  next.pages.splice((page ?? next.pages.length - 1) + 1, 0, [entry]);
  return close(layout, next);
}

export function remove(layout: Layout, key: string): Layout {
  const next = open(layout);
  take(next, key);
  return close(layout, next);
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
  const other = layout.grid.find((it) => keyOf(it) === onto);
  if (other === undefined || itemKey(what) === onto) return null;
  if (isFolder(other)) return place(layout, what, { list: onto, before: null });
  const next = open(layout);
  take(next, itemKey(what));
  const page = holder(next, onto)!;
  page[at(page, onto)] = { folder: freeName(folderNames(layout), name), items: [other, what] };
  return close(layout, next);
}

/** A new folder with one item, at the place of the item or at the end. */
export function newFolder(layout: Layout, what: string, name: string): Layout | null {
  const key = itemKey(what);
  const next = open(layout);
  const folder: Folder = { folder: freeName(folderNames(layout), name), items: [what] };
  const page = next.pages.find((it) => at(it, key) >= 0);
  if (page) page[at(page, key)] = folder;
  else {
    if (layout.grid.length >= MAX_GRID) return null;
    take(next, key);
    next.pages.at(-1)!.push(folder);
  }
  return close(layout, next);
}

/** Null if the name is empty, too long or used by another folder. */
export function renameFolder(layout: Layout, key: string, name: string): Layout | null {
  const next = open(layout);
  const folder = next.pages.flat().filter(isFolder).find((it) => keyOf(it) === key);
  if (!folder || !isGoodName(name, folderNames(layout).filter((it) => folderKey(it) !== key))) return null;
  folder.folder = strip(name);
  return close(layout, next);
}

/** The items of a folder take its place. */
export function dissolve(layout: Layout, key: string): Layout | null {
  const folder = folderAt(layout, key);
  if (!folder || layout.grid.length - 1 + folder.items.length > MAX_GRID) return null;
  const next = open(layout);
  const page = holder(next, key)!;
  page.splice(at(page, key), 1, ...folder.items);
  return close(layout, next);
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
  const pages = listIn(home.get("pages")).map(listIn);
  return {
    dock: texts(home.get("dock")),
    ...fromPages(pages.map((page) => page.map((it) =>
      it instanceof Map ? { folder: strip(String(it.get("folder"))), items: texts(it.get("items")) } : String(it)))),
    preset: !data.has("home"),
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
  const extra = texts(data.get("extra"));
  return data.has("apps") ? [] : [...Object.entries(STANDARD_APPS).filter(([id]) => !removed.includes(id)),
    ...Object.entries(ON_REQUEST).filter(([id]) => extra.includes(id))].map(([, name]) => name);
};

/** The browsers whose names this page knows. The tablet asks Android. */
const BROWSERS = ["com.brave.browser", "com.android.chrome", "org.mozilla.fennec_fdroid", "org.mozilla.firefox", "org.mozilla.focus", "com.duckduckgo.mobile.android",
  "com.microsoft.emmx", "com.vivaldi.browser", "org.cromite.cromite"];

/**
 * The start screen that Guppy brings, as StartPreset.kt makes it on the tablet: a few basic apps, without gaps. [apps] are those
 * that Guppy installs, the school's in front. Where one is missing, a tablet may show Android's own instead, which this page cannot know.
 */
export function presetOf(apps: readonly string[]): Pick<Layout, "dock" | "grid" | "breaks"> {
  const { camera, gallery, clock, calendar, calculator, notes } = STANDARD_APPS;
  const there = (names: (string | undefined)[]) => names.filter((it) => it !== undefined && apps.includes(it)) as string[];
  return { dock: there([apps.find((it) => BROWSERS.includes(it)), camera, gallery]), grid: there([clock, calendar, calculator, notes]), breaks: [] };
}

/** [layout], and if the school has none of its own, with the one that Guppy brings. Every step that moves something makes it the school's. */
export function withPreset(layout: Layout, android: Uint8Array | null): Layout {
  if (!layout.preset) return layout;
  const data = read("android.json", android) ?? new Map<string, Json>();
  return { ...layout, ...presetOf([...listedApps(android), ...standardApps(data)]) };
}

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
  let next = layout;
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

/** android.json with this layout. Everything else in it stays. */
export function writeLayout(android: Uint8Array | null, layout: Layout): Uint8Array {
  const data = read("android.json", android);
  if (!data) throw new Error("android.json has problems");
  const { home: _home, app_sets: _sets, ...rest } = plain(new Map(data)) as Record<string, unknown>;
  const home = {
    ...(layout.dock.length ? { dock: layout.dock } : {}),
    ...(layout.grid.length ? { pages: pagesOf(layout) } : {}),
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
    ...(layout.preset ? {} : { home }),
    ...(layout.sets.length ? { app_sets: layout.sets } : {}),
  };
  return new TextEncoder().encode(`${JSON.stringify(result, null, 2)}\n`);
}

export const hasLayout = (layout: Layout): boolean =>
  !layout.preset || layout.sets.length > 0;

/** What the configuration rules say about an app or address that a person typed. */
export function itemProblems(item: string): Problem[] {
  return checkFile("android.json", writeLayout(null, { ...emptyLayout(), preset: false, grid: [item] }));
}

/** For a QR code that would get too dense. */
export function withoutLayout(android: Uint8Array): Uint8Array {
  const { kiosk, notifying } = readLayout(android)!;
  return writeLayout(android, { ...emptyLayout(), kiosk, notifying });
}
