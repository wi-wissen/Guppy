/*
 * The free apps of F-Droid, to search in. F-Droid's own index has 80 MB and no other website may load it, so the build puts a
 * small list next to the pages (scripts/fdroid_apps.py). It is loaded only when somebody searches.
 */
export interface FreeApp {
  package: string;
  /** SHA-256 of the certificate it is signed with, lower-case hex. */
  signer: string;
  name: string;
  text: string;
  /** Shows advertising, passes on data about the person, needs a service that is not free, has no version for Android 11. */
  notes: ("ads" | "tracking" | "service" | "newer")[];
}

const NOTES = { a: "ads", t: "tracking", n: "service", o: "newer" } as const;

/** "Zeichnen" and "zeichnen", "Übung" and "ubung" are the same for a search. */
const plain = (text: string): string => text.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();

interface Entry {
  app: FreeApp;
  name: string;
  all: string;
}

export class FreeApps {
  private readonly entries: Entry[];

  private constructor(entries: Entry[]) {
    this.entries = entries;
  }

  static read(data: unknown, german: boolean): FreeApps {
    const { version, apps } = data as { version?: unknown; apps?: unknown };
    if (version !== 1 || !Array.isArray(apps)) throw new Error("fdroid.json");
    return new FreeApps(apps.filter((it): it is string[] => Array.isArray(it) && it.length >= 7 && it.every((part) => typeof part === "string"))
      .filter(([id, signer]) => /^[\w.]+$/.test(id!) && /^[0-9a-f]{64}$/.test(signer!))
      .map((line) => {
        const [id, signer, name, nameDe, text, textDe, notes] = line as [string, string, string, string, string, string, string];
        const app: FreeApp = {
          package: id, signer, name: (german && nameDe) || name, text: (german && textDe) || text,
          notes: [...notes].flatMap((it) => (it in NOTES ? [NOTES[it as keyof typeof NOTES]] : [])),
        };
        // Both languages count: many apps have only an English text.
        return { app, name: plain(app.name), all: plain([name, nameDe, text, textDe, id].join(" ")) };
      }));
  }

  static async load(root: URL, german: boolean, fetcher: typeof fetch = fetch): Promise<FreeApps> {
    const response = await fetcher(new URL("apps/fdroid.json", root));
    if (!response.ok) throw new Error(`fdroid.json: ${response.status}`);
    return FreeApps.read(await response.json(), german);
  }

  get(id: string): FreeApp | undefined {
    return this.entries.find((it) => it.app.package === id)?.app;
  }

  /** Every word must be somewhere. Names count more than texts, the beginning of a name the most. */
  search(text: string, most = 8): FreeApp[] {
    const wanted = plain(text).trim();
    if (wanted.length < 2) return [];
    const words = wanted.split(/\s+/);
    const rank = ({ name, all }: Entry): number => (name === wanted ? 0 : name.startsWith(wanted) ? 1 : ` ${name}`.includes(` ${wanted}`) ? 2
      : words.every((it) => name.includes(it)) ? 3 : words.every((it) => ` ${all}`.includes(` ${it}`)) ? 4 : 5);
    const found = this.entries.filter(({ all }) => words.every((it) => all.includes(it))).map((it) => ({ it, rank: rank(it) }));
    // "malen" is also inside of "minimalen": that only helps when there is nothing better.
    const better = found.filter((it) => it.rank < 5);
    return (better.length ? better : found)
      .sort((a, b) => a.rank - b.rank || a.it.name.length - b.it.name.length).slice(0, most).map(({ it }) => it.app);
  }
}
