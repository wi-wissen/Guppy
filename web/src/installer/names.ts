/* Which tablet gets which name (docs/SETUP-PROTOCOL.md, "Station"): none twice, none skipped unnoticed. */
import { type DeviceIdentity, deviceName, isDeviceNameShort, isNamePart } from "../config/package";
import { nextNumber } from "./inventory";

export const isWholeName = (it: DeviceIdentity): boolean => isNamePart(it.room) && isNamePart(it.number) && isDeviceNameShort(it);

/** The next name after [from] that nobody has. The number is empty if it cannot count: then a person types it. */
export function nextFree(from: DeviceIdentity, used: ReadonlySet<string>): DeviceIdentity {
  let next = from;
  // Not endless: what has no digits at the end stays the same.
  do {
    const number = nextNumber(next.number);
    if (number === next.number) return { ...from, number: "" };
    next = { ...next, number };
  } while (used.has(deviceName(next)));
  return isWholeName(next) ? next : { ...from, number: "" };
}
