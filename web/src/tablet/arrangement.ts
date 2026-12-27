/*
 * The start screen of a tablet that is set up, read over USB (docs/SETUP-PROTOCOL.md, "The arrangement of a tablet").
 * Nothing is written to the tablet.
 */
import { allOutput, APP } from "./parse";
import { ConnectionError, type Tablet } from "./tablet";

/** Null: the app gives no answer. It is not set up, too old, or USB debugging is not allowed in "Device setup". */
export async function arrangementOf(tablet: Tablet): Promise<Uint8Array | null> {
  const result = await tablet.shell(["content", "read", "--uri", `content://${APP}.home/layout`]);
  // "content" reports a refusal in words and still ends well.
  return allOutput(result).startsWith("{") ? new TextEncoder().encode(result.stdout) : null;
}

/** With the start the app closes USB debugging again. */
export async function restart(tablet: Tablet): Promise<void> {
  try {
    await tablet.shell(["svc", "power", "reboot"]);
  } catch (error) {
    // The restart takes the connection with it.
    if (!(error instanceof ConnectionError && error.problem === "disconnected")) throw error;
  }
}
