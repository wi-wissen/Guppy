/*
 * What the documentation is made of. The texts of a page are plain data in de.ts and en.ts, so that both languages have the same
 * pages in the same order, and vite.config.ts can make an address for each.
 */
import type { IconName } from "../assets/icons";
import type { ConfigFileName } from "../config/checks";
import type { Topic } from "../config/topics";

/** The groups of the navigation, and their pages in the order of reading. */
export const GROUPS = {
  setup: ["cable", "qr", "many", "network", "google"],
  /** One page for each file, in the order in which a school needs them. */
  config: ["config", "device", "wifi", "admin", "apps", "bookmarks", "start-screen", "drives", "school-key", "server-key"],
  everyday: ["files", "reset", "bar", "pupils", "certain-apps", "users", "device-setup"],
  more: ["classroom", "server"],
} as const;
export type Group = keyof typeof GROUPS;
export type Slug = (typeof GROUPS)[Group][number];
export const SLUGS = Object.values(GROUPS).flat() as Slug[];

/** The screenshots of docs/screenshots a page can show. */
export const PICTURES = [
  "app/start", "app/start-quick-settings", "app/look-start-all-apps", "app/reset-dialog", "app/admin-device", "app/admin-wifi", "app/admin-apps", "app/admin-kiosk", "app/admin-users", "app/accounts-choose",
  "app/admin-app-by-hand", "app/admin-protection", "app/admin-server-compare", "app/files-sign-in", "app/files-drives", "app/lock",
  "app/teacher-overview", "app/teacher-view-control", "app/classroom-shown", "app/look-home-folder",
  "web/guide-qr", "web/guide-many",
] as const;
export type PictureName = (typeof PICTURES)[number];

/**
 * A part of a page. In texts, `code`, **bold** and [a link](slug) work; a link leads to a page of the documentation, to a page of
 * the site if it starts with "/", or away if it starts with "https://".
 */
export type Block =
  | { h: string }
  | { p: string }
  | { list: string[] }
  | { steps: string[] }
  | { note: string }
  | { picture: PictureName; alt: string }
  | { table: string[][] }
  /** Things of the same kind side by side: what it is, and how to do it in a few steps. */
  | { cards: { icon: IconName; title: string; text: string; steps: string[] }[] }
  /** The two ways to set up a tablet, with the list of what each can do. */
  | { ways: true }
  /** A button to a page of the site. */
  | { go: string; to: string }
  /** The form of a topic, to try out and to save its file. */
  | { editor: Topic }
  /** For experts: a file with its keys. Examples and mistakes stand in files.ts. */
  | { file: ConfigFileName; keys: [key: string, text: string][] };

export interface Page {
  title: string;
  /** The file these settings stand in. It is shown beside the title. */
  file?: ConfigFileName;
  /** One sentence under the title, also for search engines. */
  lead: string;
  blocks: Block[];
}
export interface Docs {
  title: string;
  lead: string;
  groups: Record<Group, string>;
  words: Record<"next" | "pictures" | "forExperts" | "keys" | "smallest" | "full" | "mistakes" | "message" | "editor" | "editorText" | "save" | "contents", string>;
  pages: Record<Slug, Page>;
}

export type Piece = { text: string; kind: "plain" | "code" | "bold" } | { text: string; kind: "link"; to: string };
/** The pieces of a text with `code`, **bold** and [links](slug). */
export function pieces(text: string): Piece[] {
  return text.split(/(`[^`]+`|\*\*[^*]+\*\*|\[[^\]]+\]\([^)]+\))/).filter(Boolean).map((part): Piece => {
    if (part.startsWith("`")) return { kind: "code", text: part.slice(1, -1) };
    if (part.startsWith("**")) return { kind: "bold", text: part.slice(2, -2) };
    const link = /^\[([^\]]+)\]\(([^)]+)\)$/.exec(part);
    return link ? { kind: "link", text: link[1]!, to: link[2]! } : { kind: "plain", text: part };
  });
}
