/*
 * The rights only a computer can give over USB, and how a tablet that is set up already gets those it lacks: after a
 * setup with a QR code WRITE_SECURE_SETTINGS is missing (docs/SETUP-PROTOCOL.md, "Adding rights"). Nothing is installed,
 * wiped or configured. Free of any framework, like run.ts.
 */
import { allOutput, APP, parseOwners, parsePolicyDump, parseStatus, type Owner } from "../tablet/parse";
import { ConnectionError, type Tablet } from "../tablet/tablet";
import { failureOf, StepFailure } from "./failure";

export const SETUP = `content://${APP}.setup`;

export const RIGHTS = ["PROJECT_MEDIA", "MANAGE_EXTERNAL_STORAGE", "WRITE_SECURE_SETTINGS", "NOTIFICATIONS"] as const;
export type Right = (typeof RIGHTS)[number];

/** Reads the notifications of the apps a school allows. */
const NOTICES = ".notices.NoticeListener";

export function grantCommand(right: Right): string[] {
  if (right === "WRITE_SECURE_SETTINGS") return ["pm", "grant", APP, `android.permission.${right}`];
  if (right === "NOTIFICATIONS") return ["cmd", "notification", "allow_listener", `${APP}/${NOTICES}`];
  return ["cmd", "appops", "set", APP, right, "allow"];
}

async function holds(tablet: Tablet, right: Right): Promise<boolean> {
  const answer = async (...command: string[]) => allOutput(await tablet.shell(command));
  if (right === "WRITE_SECURE_SETTINGS") return new RegExp(`android\\.permission\\.${right}: granted=true`).test(await answer("dumpsys", "package", APP));
  if (right === "NOTIFICATIONS") {
    const listeners = (await answer("settings", "get", "secure", "enabled_notification_listeners")).trim().split(":");
    return listeners.some((it) => it === `${APP}/${NOTICES}` || it === `${APP}/${APP}${NOTICES}`);
  }
  return new RegExp(`^\\s*(Uid mode: )?${right}: allow\\b`, "m").test(await answer("cmd", "appops", "get", APP, right));
}

export async function ownersOf(tablet: Tablet): Promise<Owner[]> {
  const owners = parseOwners(allOutput(await tablet.shell(["dpm", "list-owners"])));
  return owners ?? parsePolicyDump(allOutput(await tablet.shell(["dumpsys", "device_policy"])));
}

/** Android writes a new right down only some seconds later. A restart before that loses it (seen on an emulator). */
const SETTLE = 12_000;
/** So often, a second apart, until a right that was given counts as refused. */
const LOOKS = 6;

/** What Android says about the rights: the app itself no longer answers over USB once it is set up. */
export async function missingRights(tablet: Tablet): Promise<Right[]> {
  const missing: Right[] = [];
  for (const right of RIGHTS) if (!(await holds(tablet, right))) missing.push(right);
  return missing;
}

/** The missing rights of a tablet that Guppy manages and whose setup is finished. Null: any other tablet. */
export async function setUpTablet(tablet: Tablet): Promise<Right[] | null> {
  if (!(await ownersOf(tablet)).some((owner) => owner.deviceOwner && owner.packageName === APP)) return null;
  // As long as the setup is open, the app answers here.
  if (parseStatus(allOutput(await tablet.shell(["content", "read", "--uri", `${SETUP}/status`])))) return null;
  return missingRights(tablet);
}

/**
 * Gives the missing rights, looks whether they hold, and restarts the tablet: with the start the app closes USB
 * debugging again. Returns the failure, or null.
 */
export async function addRights(tablet: Tablet, settle = SETTLE): Promise<StepFailure | null> {
  try {
    const outputs: string[] = [];
    const missing = await missingRights(tablet);
    for (const right of missing) outputs.push(allOutput(await tablet.shell(grantCommand(right))));
    let still = await missingRights(tablet);
    // Android 16 writes the access to notifications into its list up to a second later (measured on an emulator).
    for (let look = 1; still.length && look < LOOKS; look++) {
      await new Promise((resolve) => setTimeout(resolve, settle / SETTLE * 1000));
      still = await missingRights(tablet);
    }
    if (still.length) throw new StepFailure("rights", [...still, ...outputs].filter(Boolean).join("\n"));
    if (missing.length) await new Promise((resolve) => setTimeout(resolve, settle));
    try {
      // In good order, so that Android stores what is still open. "reboot" would not wait for that.
      await tablet.shell(["svc", "power", "reboot"]);
    } catch (error) {
      // The restart takes the connection with it.
      if (!(error instanceof ConnectionError && error.problem === "disconnected")) throw error;
    }
    return null;
  } catch (error) {
    return failureOf(error);
  }
}
