/*
 * The start screen as it was arranged on a tablet: read from what the tablet hands out (docs/SETUP-PROTOCOL.md), compared
 * with the one in the editor, and shown as a proposal. It comes from outside, so it goes through the rules of android.json.
 */
import { APP, echo } from "../config/checks";
import { ConfigError, parseDocument, type Problem } from "../config/json";
import { checkFile } from "../config/package";
import { type Choice, choices, type Entry, isFolder, itemKey, keyOf, type Layout, listOf, placedKeys, readLayout } from "./model";

/** What of a layout a tablet can say: it knows neither app sets nor "Only certain apps" of the school. */
export type Arrangement = Pick<Layout, "dock" | "grid" | "allApps">;

const NAME = "guppy-startseite.json";
const KEYS = ["version", "home"];

/** Null: nobody has arranged anything on that tablet. */
export function readArrangement(bytes: Uint8Array): { arrangement: Arrangement | null } | { problems: Problem[] } {
  try {
    const { data } = parseDocument(NAME, bytes);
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
  const problems = checkFile("android.json", bytes);
  if (problems.length) return { problems };
  const { dock, grid, allApps } = readLayout(bytes)!;
  const arrangement = without({ dock, grid, allApps }, new Set([APP]));
  return { arrangement: arrangement.dock.length + arrangement.grid.length ? arrangement : null };
}

/** Leaves items out, and a folder that is empty then. */
function without(arrangement: Arrangement, keys: ReadonlySet<string>): Arrangement {
  const stays = (item: string) => !keys.has(itemKey(item));
  return {
    dock: arrangement.dock.filter(stays),
    grid: arrangement.grid
      .map((it): Entry => (isFolder(it) ? { folder: it.folder, items: it.items.filter(stays) } : it))
      .filter((it) => (isFolder(it) ? it.items.length > 0 : stays(it))),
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

/** The layout with the start screen of the tablet. App sets and "Only certain apps" stay. */
export function takeOver(layout: Layout, arrangement: Arrangement, leaveOut: Iterable<string> = []): Layout {
  return { ...layout, ...without(arrangement, new Set(leaveOut)) };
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
  return {
    added: [...now].filter((key) => !old.has(key)), gone: [...old].filter((key) => !now.has(key)), moved,
    newFolders: missing(after, before), goneFolders: missing(before, after),
    sorted: order(before) !== order(after), allApps: before.allApps !== after.allApps,
  };
}

export const isSame = (it: Difference): boolean =>
  !it.sorted && !it.allApps && !(it.added.length + it.gone.length + it.moved.length + it.newFolders.length + it.goneFolders.length);
