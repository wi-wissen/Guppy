/*
 * The start screen as it was arranged on a tablet: read from what the tablet hands out (docs/SETUP-PROTOCOL.md), compared
 * with the one in the editor, and shown as a proposal. It comes from outside, so it goes through the rules of android.json.
 */
import { APP, checkPackageName, Checker, echo } from "../config/checks";
import { ConfigError, type Document, type Json, parseDocument, type Problem, strip } from "../config/json";
import { checkFile } from "../config/package";
import {
  type Choice, choices, type Entry, folderAt, fromPages, gridPage, isFolder, itemKey, keyOf, type Layout, listOf, pagesOf, pageWith, place, placedKeys,
  plain, readLayout,
} from "./model";

/** What of a layout a tablet can say: it knows neither app sets nor "Only certain apps" of the school. */
export type Arrangement = Pick<Layout, "dock" | "grid" | "breaks" | "allApps">;

export interface Found {
  arrangement: Arrangement;
  /** What the tablet calls its apps, by application ID. Only to show: the names never get into android.json. */
  names: ReadonlyMap<string, string>;
  /** Apps of the school that this tablet does not have. That they are no tiles there says nothing about the wish of the admin. */
  notInstalled: string[];
}

const NAME = "guppy-startseite.json";
const KEYS = ["version", "home", "names", "not_installed"];
const MAX_LABEL = 60;

/** Null: nobody has arranged anything on that tablet. */
export function readArrangement(bytes: Uint8Array): { found: Found | null } | { problems: Problem[] } {
  let doc: Document;
  try {
    doc = parseDocument(NAME, bytes);
    const { data } = doc;
    const other = data instanceof Map ? [...data.keys()].filter((key) => !KEYS.includes(key)) : [];
    // android.json has a "home" too, but its place is above: here its apps would get lost without a word.
    if (!(data instanceof Map) || other.length) {
      return { problems: [{
        file: NAME, line: 0, code: "unknown_key",
        en: `this is not the arrangement of a tablet${other.length ? `: it contains "${echo(other[0]!)}"` : ""}. The file is called ${NAME}.`,
        de: `das ist nicht die Anordnung eines Tablets${other.length ? `: Es enthält "${echo(other[0]!)}"` : ""}. Die Datei heißt ${NAME}.`,
      }] };
    }
  } catch (error) {
    if (error instanceof ConfigError) return { problems: [error.problem] };
    throw error;
  }
  const data = doc.data as ReadonlyMap<string, Json>;
  const checker = new Checker(doc);
  const names = readNames(data.get("names"));
  const notInstalled = data.has("not_installed") ? checker.list(["not_installed"], data.get("not_installed")) ?? [] : [];
  const seen = new Set<string>();
  notInstalled.forEach((it, at) => {
    const name = checker.string(["not_installed", at], it);
    if (name !== null) checkPackageName(checker, ["not_installed", at], name, seen);
  });
  const own = new TextEncoder().encode(JSON.stringify(plain(new Map([...data].filter(([key]) => key === "version" || key === "home")))));
  // The lines are those of a text nobody has seen.
  const problems = [...checkFile("android.json", own).map((it) => ({ ...it, file: NAME, line: 0 })), ...checker.problems];
  if (problems.length) return { problems };
  const { dock, grid, breaks, allApps } = readLayout(own)!;
  const arrangement = without({ dock, grid, breaks, allApps }, new Set([APP]));
  return { found: arrangement.dock.length + arrangement.grid.length ? { arrangement, names, notInstalled: notInstalled as string[] } : null };
}

/** A name that is no name is left out: it is only a hint. */
function readNames(value: Json | undefined): Map<string, string> {
  const names = new Map<string, string>();
  if (!(value instanceof Map)) return names;
  for (const [key, name] of value) {
    const text = typeof name === "string" ? [...strip(name.replace(/[\p{Cc}\p{Cf}]/gu, " "))].slice(0, MAX_LABEL).join("") : "";
    if (text) names.set(key, text);
  }
  return names;
}

/** Leaves items out, and a folder that is empty then. */
function without(arrangement: Arrangement, keys: ReadonlySet<string>): Arrangement {
  const stays = (item: string) => !keys.has(itemKey(item));
  return {
    dock: arrangement.dock.filter(stays),
    ...fromPages(pagesOf(arrangement).map((page) => page
      .map((it): Entry => (isFolder(it) ? { folder: it.folder, items: it.items.filter(stays) } : it))
      .filter((it) => isFolder(it) || stays(it)))),
    allApps: arrangement.allApps,
  };
}

/** What the arrangement brings that neither the files of the school nor the editor know. */
export function strangers(arrangement: Arrangement, android: Uint8Array | null, desktop: Uint8Array | null, layout: Layout): Choice[] {
  const placed = placedKeys(layout);
  const after = { ...layout, ...arrangement };
  const there = placedKeys(after);
  return choices(android, desktop, after).filter((it) => it.loose && there.has(itemKey(it.item)) && !placed.has(itemKey(it.item)));
}

/** Which tiles of the editor the arrangement lacks only because that tablet does not have the app. */
export function onlyMissing(layout: Layout, { arrangement, notInstalled }: Found): string[] {
  const [old, there] = [placedKeys(layout), placedKeys({ ...layout, ...arrangement })];
  return notInstalled.filter((it) => old.has(it) && !there.has(it));
}

/** The layout with the start screen of the tablet. App sets, "Only certain apps" and what [onlyMissing] names stay. */
export function takeOver(layout: Layout, found: Found, leaveOut: Iterable<string> = []): Layout {
  let next: Layout = { ...layout, ...without(found.arrangement, new Set(leaveOut)) };
  for (const item of onlyMissing(layout, found)) {
    const list = listOf(layout, item)!;
    const page = pageWith(layout, item);
    const there = (list === "dock" || folderAt(next, list) ? place(next, item, { list, before: null })
      : page === null ? null : place(next, item, { list: gridPage(page), before: null }))
      ?? place(next, item, { list: "grid", before: null });
    next = there ?? next;
  }
  return next;
}

export interface Difference {
  /** Items by key. */
  added: string[];
  gone: string[];
  /** In another folder, or between dock and pages. The order alone is [sorted]. */
  moved: string[];
  newFolders: string[];
  goneFolders: string[];
  /** Something stands before another thing that it stood behind. */
  sorted: boolean;
  /** The pages begin somewhere else. */
  pages: boolean;
  allApps: boolean;
}

export function difference(before: Layout, after: Layout): Difference {
  const [old, now] = [placedKeys(before), placedKeys(after)];
  const both = [...now].filter((key) => old.has(key));
  const folders = (layout: Layout) => layout.grid.filter(isFolder);
  const missing = (from: Layout, to: Layout) =>
    folders(from).filter((it) => !folders(to).some((other) => keyOf(other) === keyOf(it))).map((it) => it.folder);
  const moved = both.filter((key) => listOf(before, key) !== listOf(after, key));
  /** The entries that stay in their list, folders as one of them, in their order. */
  const order = (layout: Layout) => {
    const stays = (key: string) => both.includes(key) && !moved.includes(key);
    const shared = (key: string) => [before, after].every((it) => folders(it).some((folder) => keyOf(folder) === key));
    return JSON.stringify([
      layout.dock.map(itemKey).filter(stays),
      layout.grid.map(keyOf).filter((key) => stays(key) || shared(key)),
      folders(layout).filter((it) => shared(keyOf(it))).map((it) => [keyOf(it), it.items.map(itemKey).filter(stays)]).sort(),
    ]);
  };
  /** Which of the entries that stay on the pages stand together. */
  const together = (layout: Layout) => JSON.stringify(pagesOf(layout).map((page) => page.map(keyOf).filter((key) =>
    [before, after].every((it) => pageWith(it, key) !== null)).sort()).filter((page) => page.length).sort());
  return {
    added: [...now].filter((key) => !old.has(key)), gone: [...old].filter((key) => !now.has(key)), moved,
    newFolders: missing(after, before), goneFolders: missing(before, after),
    sorted: order(before) !== order(after), pages: together(before) !== together(after), allApps: before.allApps !== after.allApps,
  };
}

export const isSame = (it: Difference): boolean =>
  !it.sorted && !it.pages && !it.allApps && !(it.added.length + it.gone.length + it.moved.length + it.newFolders.length + it.goneFolders.length);
