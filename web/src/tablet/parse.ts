/*
 * Reads the output of Android's shell commands. The texts are those of AOSP
 * (AccountManagerService, UserManagerService, DevicePolicyManagerService,
 * PackageManagerShellCommand, Am, Content); makers change some, so everything
 * that is not recognised stays visible as raw output.
 */
import type { ShellResult } from "./tablet";

export const APP = "io.github.wi_wissen.goldfish";

/** Standard output and errors together: old and new Android versions differ in where they write. */
export const allOutput = (result: ShellResult): string =>
  [result.stdout, result.stderr].map((text) => text.replaceAll("\r\n", "\n").trim()).filter(Boolean).join("\n");

/** The types of the accounts in `dumpsys account`, for example "com.google". Never the names. */
export function parseAccounts(output: string): string[] {
  const types = [...output.matchAll(/^\s*Account \{name=.*, type=([^,}]+)\}/gm)].map((match) => match[1]!.trim());
  const counted = [...output.matchAll(/^\s*Accounts: (\d+)/gm)].reduce((sum, match) => sum + Number(match[1]), 0);
  while (types.length < counted) types.push("");
  return types;
}

/** True if the text looks like an answer of `dumpsys account` at all. */
export const isAccountDump = (output: string): boolean => /^\s*Accounts: \d+/m.test(output);

export interface AndroidUser {
  id: number;
  name: string;
}

/** The users in `pm list users`. A name may contain ":" and "}". */
export function parseUsers(output: string): AndroidUser[] {
  return [...output.matchAll(/UserInfo\{(\d+):(.*):[0-9a-fA-F]+\}/g)]
    .map((match) => ({ id: Number(match[1]), name: match[2]! }));
}

export interface Owner {
  user: number;
  packageName: string;
  deviceOwner: boolean;
}

/** The owners in `dpm list-owners`, null if this Android does not know the command (before 12). */
export function parseOwners(output: string): Owner[] | null {
  if (/^\s*no owners\b/im.test(output)) return [];
  const owners = [...output.matchAll(/^\s*User\s+(\d+):\s*admin=([^/,\s]+)\/[^,\s]*(.*)$/gm)].map((match) => ({
    user: Number(match[1]), packageName: match[2]!, deviceOwner: /\bDeviceOwner\b/.test(match[3]!),
  }));
  return owners.length ? owners : null;
}

/** The owners in `dumpsys device_policy`, the way before `dpm list-owners`. */
export function parsePolicyDump(output: string): Owner[] {
  const owners: Owner[] = [];
  let deviceOwner: boolean | null = null;
  let packageName = "";
  for (const line of output.split("\n")) {
    const heading = /^\s*(Device Owner|Profile Owner \(User (\d+)\)):/.exec(line);
    if (heading) {
      deviceOwner = heading[1] === "Device Owner";
      packageName = "";
      if (!deviceOwner) owners.push({ user: Number(heading[2]), packageName: "", deviceOwner: false });
      continue;
    }
    const component = /ComponentInfo\{([^/}]+)\//.exec(line);
    if (deviceOwner === null || packageName || !component) continue;
    packageName = component[1]!;
    if (deviceOwner) owners.push({ user: 0, packageName, deviceOwner: true });
    else owners.at(-1)!.packageName = packageName;
  }
  return owners.filter((owner) => owner.packageName);
}

export type OwnerRefusal =
  | "accounts" | "users" | "hasOwner" | "provisioned" | "permission" | "unknownAdmin" | "other";

/** Why `dpm set-device-owner` refused, null if it worked. */
export function parseSetOwner(result: ShellResult): OwnerRefusal | null {
  const output = allOutput(result);
  if (/^Success: Device owner set to package/m.test(output)) return null;
  if (/already some accounts/i.test(output)) return "accounts";
  if (/already several users/i.test(output)) return "users";
  if (/(device|profile) owner is already set|already has a (device|profile) owner/i.test(output)) return "hasOwner";
  if (/already (provisioned|set-up)/i.test(output)) return "provisioned";
  if (/SecurityException|MANAGE_DEVICE_ADMINS/.test(output)) return "permission";
  if (/Unknown admin|Invalid component/i.test(output)) return "unknownAdmin";
  return "other";
}

export type InstallRefusal =
  | "signature" | "downgrade" | "storage" | "oldAndroid" | "blocked" | "damaged" | "other";

/** Why `pm install` failed, null if it worked. [code]: Android's name for it, or its text if it has none. */
export function parseInstall(result: ShellResult): { refusal: InstallRefusal; code: string } | null {
  const output = allOutput(result);
  if (/^Success\b/m.test(output)) return null;
  const code = /Failure \[([A-Z0-9_]+)/.exec(output)?.[1] ?? "";
  const refusals: [RegExp, InstallRefusal][] = [
    [/UPDATE_INCOMPATIBLE|SHARED_USER_INCOMPATIBLE|INCONSISTENT_CERTIFICATES/, "signature"],
    [/VERSION_DOWNGRADE/, "downgrade"],
    [/INSUFFICIENT_STORAGE|MEDIA_UNAVAILABLE/, "storage"],
    [/OLDER_SDK/, "oldAndroid"],
    [/VERIFICATION|USER_RESTRICTED|ABORTED|TEST_ONLY/, "blocked"],
    [/PARSE_FAILED|INVALID_APK|NO_MATCHING_ABIS/, "damaged"],
  ];
  // Where a rule forbids installations, Android stops with an exception instead of a code.
  if (!code && /User restriction prevents|SecurityException/i.test(output)) return { refusal: "blocked", code: output.trim().slice(0, 300) };
  return { refusal: refusals.find(([pattern]) => pattern.test(code))?.[1] ?? "other", code: code || output.trim().slice(0, 300) };
}

// --- The app's own answers (docs/SETUP-PROTOCOL.md) ------------------------------------

export interface AppProblem {
  code: string;
  file: string;
  line: number;
  en: string;
  de: string;
}

export interface SetupStatus {
  protocol: number;
  versionName: string;
  versionCode: number;
  deviceOwner: boolean;
  projectMedia: boolean;
  allFiles: boolean;
  secureSettings: boolean;
  finished: boolean;
  files: Map<string, { ok: boolean; problems: AppProblem[] }>;
}

type Fields = Record<string, unknown>;
const isObject = (value: unknown): value is Fields =>
  typeof value === "object" && value !== null && !Array.isArray(value);
const text = (value: unknown): string => (typeof value === "string" ? value : "");

/** The first JSON object in a text, whatever stands around it. */
export function findJsonObject(output: string): Fields | null {
  for (let start = output.indexOf("{"); start >= 0; start = output.indexOf("{", start + 1)) {
    let depth = 0;
    let quoted = false;
    for (let i = start; i < output.length; i++) {
      const c = output[i];
      if (quoted) {
        if (c === "\\") i++;
        else if (c === '"') quoted = false;
      } else if (c === '"') quoted = true;
      else if (c === "{") depth++;
      else if (c === "}" && --depth === 0) {
        try {
          const value: unknown = JSON.parse(output.slice(start, i + 1));
          if (isObject(value)) return value;
        } catch {
          // Not JSON, for example "{ act=... }" of am broadcast: look further.
        }
        break;
      }
    }
  }
  return null;
}

function problemsOf(value: unknown): AppProblem[] {
  return (Array.isArray(value) ? value : []).filter(isObject).map((entry) => ({
    code: text(entry.code),
    file: text(entry.file),
    line: typeof entry.line === "number" ? entry.line : 0,
    en: text(entry.en),
    de: text(entry.de) || text(entry.en),
  }));
}

/** The answer of `content read` on the status address, null if there is none. */
export function parseStatus(output: string): SetupStatus | null {
  const data = findJsonObject(output);
  if (!data || typeof data.protocol !== "number") return null;
  const files = new Map<string, { ok: boolean; problems: AppProblem[] }>();
  for (const [name, state] of Object.entries(isObject(data.files) ? data.files : {})) {
    if (isObject(state)) files.set(name, { ok: state.ok === true, problems: problemsOf(state.problems) });
  }
  return {
    protocol: data.protocol,
    versionName: text(data.version_name),
    versionCode: typeof data.version_code === "number" ? data.version_code : 0,
    deviceOwner: data.device_owner === true,
    projectMedia: data.project_media === true,
    allFiles: data.all_files === true,
    secureSettings: data.secure_settings === true,
    finished: data.finished === true,
    files,
  };
}

/**
 * The answer of the app to `am broadcast`; code null: no result in the output. [missingSwitches]: what a person still has
 * to switch on, on the tablet. An older app never names any.
 */
export function parseBroadcast(output: string): { code: number | null; problems: AppProblem[]; missingSwitches: string[] } {
  const match = /Broadcast completed: result=(-?\d+)/.exec(output);
  if (!match) return { code: null, problems: [], missingSwitches: [] };
  const data = findJsonObject(output.slice(match.index));
  const missing = data?.missing_switches;
  return {
    code: Number(match[1]), problems: problemsOf(data?.problems),
    missingSwitches: Array.isArray(missing) ? missing.filter((it) => typeof it === "string") : [],
  };
}
