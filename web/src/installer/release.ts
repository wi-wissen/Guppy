/*
 * The app this site delivers. The build puts apk/releases.json and the APK files next to the pages
 * (scripts/site-releases.py), so that nothing is loaded from elsewhere.
 */
/** "preview" is there only as long as nothing has been released: signed with a key that nobody keeps, never updated. */
export const CHANNELS = ["stable", "testing", "preview"] as const;
export type Channel = (typeof CHANNELS)[number];

export interface Release {
  version: string;
  /** Android's version code. */
  code: number;
  /** File name in apk/. */
  file: string;
  size: number;
  /** Lower-case hex. */
  sha256: string;
}
export type Releases = Partial<Record<Channel, Release>>;

/** The releases, and the SHA-256 of the certificate they are signed with. */
export interface ReleaseList {
  releases: Releases;
  signer: string;
}

export class ReleaseError extends Error {}

const MAX_APK = 200 * 1024 * 1024;

function isRelease(value: unknown): value is Release {
  const it = value as Release | null;
  return typeof it === "object" && it !== null && typeof it.version === "string" && Number.isInteger(it.code) && it.code > 0 &&
    typeof it.file === "string" && /^[A-Za-z0-9][A-Za-z0-9._-]*\.apk$/.test(it.file) &&
    Number.isInteger(it.size) && it.size > 0 && it.size <= MAX_APK &&
    typeof it.sha256 === "string" && /^[0-9a-f]{64}$/.test(it.sha256);
}

/** What the site offers, nothing if there is no release yet. */
export async function loadReleases(base: URL, fetcher: typeof fetch = fetch): Promise<ReleaseList> {
  const response = await fetcher(new URL("apk/releases.json", base), { cache: "no-cache" });
  if (response.status === 404) return { releases: {}, signer: "" };
  if (!response.ok) throw new ReleaseError(`releases.json: ${response.status}`);
  const data = (await response.json()) as Record<string, unknown>;
  return {
    releases: Object.fromEntries(CHANNELS.flatMap((name) => (isRelease(data[name]) ? [[name, data[name]]] : []))),
    signer: typeof data.signer === "string" && /^[0-9a-f]{64}$/.test(data.signer) ? data.signer : "",
  };
}

export async function sha256(bytes: Uint8Array<ArrayBuffer>): Promise<string> {
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes));
  return Array.from(digest, (byte) => byte.toString(16).padStart(2, "0")).join("");
}

/** Loads the app and compares it with its checksum. */
export async function loadApk(base: URL, release: Release, fetcher: typeof fetch = fetch): Promise<Uint8Array> {
  const response = await fetcher(new URL(`apk/${release.file}`, base));
  if (!response.ok) throw new ReleaseError(`${release.file}: ${response.status}`);
  const bytes = new Uint8Array(await response.arrayBuffer());
  if (bytes.length !== release.size || (await sha256(bytes)) !== release.sha256) {
    throw new ReleaseError(`${release.file}: checksum`);
  }
  return bytes;
}

/** An APK is a ZIP file. Anything else was chosen by mistake. */
export const looksLikeApk = (bytes: Uint8Array): boolean =>
  bytes.length > 4 && bytes[0] === 0x50 && bytes[1] === 0x4b && bytes[2] === 3 && bytes[3] === 4;
