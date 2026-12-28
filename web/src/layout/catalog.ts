/*
 * A short list of apps and websites that schools use: what they are called, and the folder they fit in. Only for
 * names in the preview and for the proposal of folders; an unknown app is as good as a known one. The page cannot
 * ask a shop: it loads nothing from other servers.
 */
export const CATEGORIES = ["math", "science", "languages", "coding", "creative", "documents", "reference", "maps", "media", "learning"] as const;
export type Category = (typeof CATEGORIES)[number];

const APPS: Record<string, readonly [name: string, category: Category | null]> = {
  "org.geogebra.android": ["GeoGebra Graphing Calculator", "math"],
  "org.geogebra.android.calculator.suite": ["GeoGebra Calculator Suite", "math"],
  "de.rwth_aachen.phyphox": ["phyphox", "science"],
  "com.noctuasoftware.stellarium_free": ["Stellarium", "science"],
  "com.duolingo": ["Duolingo", "languages"],
  "org.leo.android.dict": ["LEO", "languages"],
  "cc.dict.dictcc": ["dict.cc", "languages"],
  "com.deepl.mobiletranslator": ["DeepL", "languages"],
  "com.google.android.apps.translate": ["Google Translate", "languages"],
  "org.scratch": ["Scratch", "coding"],
  "org.scratchjr.android": ["ScratchJr", "coding"],
  "org.catrobat.catroid": ["Pocket Code", "coding"],
  "org.catrobat.paintroid": ["Pocket Paint", "creative"],
  "org.krita": ["Krita", "creative"],
  "com.adilhanney.saber": ["Saber", "documents"],
  "org.fossify.notes": ["Fossify Notes", "documents"],
  "com.collabora.libreoffice": ["Collabora Office", "documents"],
  "com.onlyoffice.documents": ["ONLYOFFICE", "documents"],
  "org.kiwix.kiwixmobile": ["Kiwix", "reference"],
  "app.organicmaps": ["Organic Maps", "maps"],
  "net.osmand": ["OsmAnd", "maps"],
  "com.google.earth": ["Google Earth", "maps"],
  "com.google.android.apps.maps": ["Google Maps", "maps"],
  "org.videolan.vlc": ["VLC", "media"],
  "org.fossify.voicerecorder": ["Fossify Voice Recorder", "media"],
  "com.solocode.anton": ["ANTON", "learning"],
  "com.ichi2.anki": ["AnkiDroid", "learning"],
  "com.android.chrome": ["Chrome", null],
  "com.brave.browser": ["Brave", null],
  "com.nextcloud.client": ["Nextcloud", null],
  "org.localsend.localsend_app": ["LocalSend", null],
  "org.fossify.calendar": ["Fossify Calendar", null],
  "org.fossify.documents": ["Fossify Documents", null],
  "org.fossify.camera": ["Fossify Camera", null],
  "org.fossify.gallery": ["Fossify Gallery", null],
  "org.fossify.math": ["Fossify Calculator", null],
  "org.fossify.clock": ["Fossify Clock", null],
  "org.fossify.musicplayer": ["Fossify Music Player", null],
  "com.github.libretube": ["LibreTube", "media"],
  "io.github.artcraftandroid.tooncraft": ["ToonCraft", "media"],
  "io.github.artcraftandroid.procraft": ["ProCraft", "media"],
  "io.github.artcraftandroid.capcraft": ["CapCraft", "media"],
  "dev.daijro.honeydew": ["Honeydew", "media"],
};

/** Websites by their server. Servers below it count as well. */
const SITES: Record<string, readonly [name: string, category: Category]> = {
  "geogebra.org": ["GeoGebra", "math"],
  "scratch.mit.edu": ["Scratch", "coding"],
  "dict.cc": ["dict.cc", "languages"],
  "leo.org": ["LEO", "languages"],
  "deepl.com": ["DeepL", "languages"],
  "wikipedia.org": ["Wikipedia", "reference"],
  "klexikon.zum.de": ["Klexikon", "reference"],
  "openstreetmap.org": ["OpenStreetMap", "maps"],
  "anton.app": ["ANTON", "learning"],
};

/** Parts of an application ID that say nothing about the app. */
const EMPTY_WORDS = new Set(["android", "app", "apps", "mobile", "client", "free", "main", "launcher", "standalone"]);

const appOf = (id: string) => (Object.hasOwn(APPS, id) ? APPS[id]! : null);
function siteOf(host: string) {
  const found = Object.keys(SITES).find((it) => host === it || host.endsWith(`.${it}`));
  return found ? SITES[found]! : null;
}

export function appName(id: string): string {
  const parts = id.split(".");
  const word = parts.slice(1).findLast((it) => !EMPTY_WORDS.has(it.toLowerCase())) ?? parts.at(-1)!;
  return appOf(id)?.[0] ?? word.replaceAll("_", " ").replace(/^./, (it) => it.toUpperCase());
}
export const siteName = (host: string): string => siteOf(host)?.[0] ?? host.replace(/^www\./, "");
export const appCategory = (id: string): Category | null => appOf(id)?.[1] ?? null;
export const siteCategory = (host: string): Category | null => siteOf(host)?.[1] ?? null;
