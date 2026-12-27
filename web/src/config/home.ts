/*
 * "home" and "app_sets" of android.json: what stands where on the start screen, and which apps belong together.
 * The same rules as HomeTopic.kt in android/config.
 */
import { addressKey, redactAddress, splitWebAddress } from "./address";
import { checkPackageName, echo, type Checker } from "./checks";
import { strip, type Json, type JsonObject, type Path } from "./json";

/** So many fit on the screen. The other limits only guard against broken files. */
export const MAX_DOCK = 4;
export const MAX_GRID = 200;
export const MAX_PAGES = 20;
export const MAX_ITEMS = 200;
export const MAX_SETS = 100;
export const MAX_NAME = 40;

export function checkHome(c: Checker, home: JsonObject): void {
  c.keys(["home"], home, ["dock", "grid", "pages", "all_apps"]);
  const inDock = new Set<string>();
  const dock = home.has("dock") ? c.list(["home", "dock"], home.get("dock")) : null;
  dock?.forEach((item, at) => checkItem(c, ["home", "dock", at], item, inDock));
  if (dock) atMost(c, ["home", "dock"], dock, MAX_DOCK);

  // Each of the two stands for itself beside the dock: a file may have both, and then "pages" counts.
  const grid = home.has("grid") ? c.list(["home", "grid"], home.get("grid")) : null;
  if (grid) {
    checkEntries(c, ["home", "grid"], grid, new Set(inDock), new Set());
    atMost(c, ["home", "grid"], grid, MAX_GRID);
  }
  const pages = home.has("pages") ? c.list(["home", "pages"], home.get("pages")) : null;
  if (pages) checkPages(c, pages, new Set(inDock));

  const inForce = pages?.length ? pages : grid;
  if (c.flag(["home"], home, "all_apps") === false && !dock?.length && !inForce?.length) {
    c.add(["home", "all_apps"], "empty",
      'without "all_apps", "dock", "grid" or "pages" must name something, or no app could be opened.',
      'ohne "all_apps" muss in "dock", "grid" oder "pages" etwas stehen, sonst ließe sich keine App öffnen.');
  }
}

function checkEntries(c: Checker, path: Path, entries: Json[], seen: Set<string>, names: Set<string>): void {
  entries.forEach((item, at) => {
    const own = [...path, at];
    if (!(item instanceof Map)) return checkItem(c, own, item, seen);
    c.keys(own, item, ["folder", "items"], ["folder", "items"]);
    checkName(c, own, item, "folder", names, "the folder", "der Ordner");
    checkItems(c, own, item, seen);
  });
}

function checkPages(c: Checker, pages: Json[], seen: Set<string>): void {
  const names = new Set<string>();
  let entries = 0;
  pages.forEach((value, at) => {
    const path = ["home", "pages", at];
    const page = c.list(path, value);
    if (!page) return;
    entries += page.length;
    if (!page.length) c.add(path, "empty", "a page is empty.", "eine Seite ist leer.");
    checkEntries(c, path, page, seen, names);
  });
  atMost(c, ["home", "pages"], pages, MAX_PAGES);
  if (entries > MAX_GRID) {
    c.add(["home", "pages"], "value", `"pages" can have at most ${MAX_GRID} entries together.`,
      `"pages" kann zusammen höchstens ${MAX_GRID} Einträge haben.`);
  }
}

export function checkAppSets(c: Checker, sets: Json[]): void {
  atMost(c, ["app_sets"], sets, MAX_SETS);
  const names = new Set<string>();
  sets.forEach((entry, at) => {
    const path = ["app_sets", at];
    const set = c.object(path, entry);
    if (!set) return;
    c.keys(path, set, ["name", "items"], ["name", "items"]);
    checkName(c, path, set, "name", names, "the app set", "die App-Auswahl");
    checkItems(c, path, set, new Set());
  });
}

function checkName(c: Checker, path: Path, obj: JsonObject, key: string, seen: Set<string>, en: string, de: string): void {
  const text = c.text(path, obj, key);
  if (text === null) return;
  const name = strip(text);
  if (name.length > MAX_NAME || /[\0-\x1f\x7f-\x9f]/.test(name)) {
    c.add([...path, key], "value", `"${key}" is a name of at most ${MAX_NAME} characters in one line.`,
      `"${key}" ist ein Name mit höchstens ${MAX_NAME} Zeichen in einer Zeile.`);
  } else if (seen.has(name.toLowerCase())) {
    c.add([...path, key], "duplicate", `${en} "${echo(name)}" is listed twice.`, `${de} "${echo(name)}" steht doppelt in der Liste.`);
  } else seen.add(name.toLowerCase());
}

function checkItems(c: Checker, path: Path, obj: JsonObject, seen: Set<string>): void {
  const items = obj.has("items") ? c.list([...path, "items"], obj.get("items")) : null;
  if (!items) return;
  if (!items.length) c.add([...path, "items"], "empty", '"items" is empty.', '"items" ist leer.');
  atMost(c, [...path, "items"], items, MAX_ITEMS);
  items.forEach((item, at) => checkItem(c, [...path, "items", at], item, seen));
}

/** An app or the address of a bookmark, which was not listed before. */
function checkItem(c: Checker, path: Path, value: Json, seen: Set<string>): void {
  const item = c.string(path, value);
  if (item === null) return;
  if (!item.includes("://")) {
    checkPackageName(c, path, item, seen);
    return;
  }
  const address = splitWebAddress(item);
  const shown = echo(redactAddress(item));
  if (!address?.host || !address.portOk || address.authority.includes("@")) {
    c.add(path, "value", `"${shown}" is not an http:// or https:// address without a user name.`,
      `"${shown}" ist keine http://- oder https://-Adresse ohne Benutzernamen.`);
  } else if (seen.has(addressKey(item))) {
    c.add(path, "duplicate", `"${shown}" is listed twice.`, `"${shown}" steht doppelt in der Liste.`);
  } else seen.add(addressKey(item));
}

function atMost(c: Checker, path: Path, list: Json[], most: number): void {
  if (list.length > most) {
    c.add(path, "value", `"${String(path.at(-1))}" can have at most ${most} entries.`,
      `"${String(path.at(-1))}" kann höchstens ${most} Einträge haben.`);
  }
}
