/* What the page "Websites as apps" reads from desktop.json and android.json and writes to android.json. */
import { addressKey } from "../config/address";
import { decode } from "../config/json";

export interface Site {
  url: string;
  name: string;
  /** From desktop.json: address and name are changed there. */
  bookmark: boolean;
  /** Empty: a window for pupils, the browser for teachers. */
  open: "" | "window" | "browser";
  /** As typed: further websites, with spaces or commas between them. */
  hosts: string;
  kiosk: boolean;
}

interface Android {
  web_apps?: { url: string; name?: string; hosts?: string[]; open?: string }[];
  kiosk?: { enabled: boolean; packages?: string[]; web_apps?: string[] };
  [key: string]: unknown;
}

const read = <T>(name: string, bytes: Uint8Array | null): T | null =>
  (bytes ? JSON.parse(decode(name, bytes).replace(/^\ufeff/, "")) as T : null);

/** "https://Login.example.org/a" and "*.login.example.org" are "login.example.org"; umlauts become xn--. */
export function hostOf(text: string): string {
  const name = text.trim().replace(/^[a-z][a-z0-9+.-]*:\/\//i, "").replace(/^\*\./, "");
  try {
    return new URL(`https://${name}`).hostname || text;
  } catch {
    return text; // the check says what is wrong with it
  }
}

/** Both files must have passed the check before. */
export function sitesOf(desktop: Uint8Array | null, android: Uint8Array | null): { sites: Site[]; kiosk: boolean } {
  const settings = read<Android>("android.json", android);
  const rules = new Map((settings?.web_apps ?? []).map((it) => [addressKey(it.url), it]));
  const inKiosk = new Map((settings?.kiosk?.web_apps ?? []).map((url) => [addressKey(url), url]));
  const sites = (read<{ bookmarks?: { title: string; url: string }[] }>("desktop.json", desktop)?.bookmarks ?? [])
    .map(({ title, url }) => ({ url, name: title, bookmark: true }));
  const known = new Set(sites.map((it) => addressKey(it.url)));
  for (const [key, url] of [...[...rules].map(([key, it]) => [key, it.url] as const), ...inKiosk]) {
    if (!known.has(key)) sites.push({ url, name: rules.get(key)?.name ?? "", bookmark: false });
    known.add(key);
  }
  return {
    kiosk: settings?.kiosk?.enabled ?? false,
    sites: sites.map((it) => {
      const rule = rules.get(addressKey(it.url));
      return { ...it, name: rule?.name ?? it.name, open: rule?.open === "browser" || rule?.open === "window" ? rule.open : "", hosts: (rule?.hosts ?? []).join(", "), kiosk: inKiosk.has(addressKey(it.url)) };
    }),
  };
}

/** android.json with these websites; everything else in [android] stays as it is. */
export function androidFile(sites: readonly Site[], kiosk: boolean, desktop: Uint8Array | null, android: Uint8Array | null): Uint8Array {
  const { web_apps: _old, kiosk: oldKiosk, ...rest } = read<Android>("android.json", android) ?? { version: 1 };
  const titles = new Map(sitesOf(desktop, null).sites.map((it) => [addressKey(it.url), it.name]));
  const list = sites.flatMap((it) => {
    const hosts = [...new Set(it.hosts.split(/[\s,;]+/).filter(Boolean).map(hostOf))];
    const name = it.name.trim() && it.name !== titles.get(addressKey(it.url)) ? it.name.trim() : undefined;
    if (it.bookmark && !it.open && !hosts.length && !name) return [];
    return [{ url: it.url.trim(), ...(name && { name }), ...(hosts.length && { hosts }), ...(it.open && { open: it.open }) }];
  });
  const shown = sites.filter((it) => it.kiosk && it.open !== "browser").map((it) => it.url.trim());
  const packages = oldKiosk?.packages ?? [];
  const data = {
    version: 1,
    ...rest,
    ...(list.length && { web_apps: list }),
    ...((oldKiosk || kiosk || shown.length) && { kiosk: { enabled: kiosk, packages, ...(shown.length && { web_apps: shown }) } }),
  };
  return new TextEncoder().encode(`${JSON.stringify(data, null, 2)}\n`);
}
