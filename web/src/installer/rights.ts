/*
 * The rights only a computer can give over USB, and how a tablet that is set up already gets those it lacks: after a
 * setup with a QR code WRITE_SECURE_SETTINGS is missing (docs/SETUP-PROTOCOL.md, "Adding rights"). Nothing is installed,
 * wiped or configured. Free of any framework, like run.ts.
 */
import { allOutput, APP, parseOwners, parsePolicyDump, parseStatus, type Owner } from "../tablet/parse";
import { ConnectionError, type Tablet } from "../tablet/tablet";
import { failureOf, StepFailure } from "./failure";

export const SETUP = `content://${APP}.setup`;

export const RIGHTS = ["PROJECT_MEDIA", "MANAGE_EXTERNAL_STORAGE", "WRITE_SECURE_SETTINGS"] as const;
export type Right = (typeof RIGHTS)[number];

export const grantCommand = (right: Right): string[] =>
  right === "WRITE_SECURE_SETTINGS" ? ["pm", "grant", APP, `android.permission.${right}`] : ["cmd", "appops", "set", APP, right, "allow"];

export async function ownersOf(tablet: Tablet): Promise<Owner[]> {
  const owners = parseOwners(allOutput(await tablet.shell(["dpm", "list-owners"])));
  return owners ?? parsePolicyDump(allOutput(await tablet.shell(["dumpsys", "device_policy"])));
}

/** Android writes a new right down only some seconds later. A restart before that loses it (seen on an emulator). */
const SETTLE = 12_000;

/** What Android says about the rights: the app itself no longer answers over USB once it is set up. */
export async function missingRights(tablet: Tablet): Promise<Right[]> {
  const missing: Right[] = [];
  for (const right of RIGHTS) {
    const held = right === "WRITE_SECURE_SETTINGS"
      ? new RegExp(`android\\.permission\\.${right}: granted=true`).test(allOutput(await tablet.shell(["dumpsys", "package", APP])))
      : new RegExp(`^\\s*(Uid mode: )?${right}: allow\\b`, "m").test(allOutput(await tablet.shell(["cmd", "appops", "get", APP, right])));
    if (!held) missing.push(right);
  }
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
    const still = await missingRights(tablet);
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
