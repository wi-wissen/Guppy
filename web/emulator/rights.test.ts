/*
 * Adding rights to a tablet that is set up, against the real app on an emulator. Runs after android/e2e/qr.sh, which
 * leaves a tablet that was set up by QR code, or after setup.test.ts, whose tablet then loses the right first.
 */
import { afterAll, beforeAll, expect, it } from "vitest";
import { addRights, setUpTablet } from "../src/installer/rights";
import { APP } from "../src/tablet/parse";
import { Emulator } from "./app";

interface State {
  boot: number; reset_boot: number; resetting: boolean; name: string; finished: boolean; owner: boolean; usb: string;
  secure_settings: boolean; missing_switches: string[]; reset_failures: string[]; policy_failures: string[];
}

const emulator = new Emulator();
const state = async () => JSON.parse(await emulator.ask("state")) as State;
/** After a start the app locks USB, notes that, and the test receiver opens it again. */
const started = async () => {
  const now = await state();
  return now.usb.startsWith(`boot=${now.boot} `) && !now.resetting && now.reset_boot === now.boot;
};

beforeAll(() => emulator.open(), 60_000);
afterAll(() => emulator.tablet?.close());

it("adds the missing rights to a tablet that is set up, and leaves it closed", async () => {
  let before = {} as State;
  await emulator.reopened(async () => {
    if ((await state()).secure_settings) {
      console.log("the tablet was set up over USB and loses the right first");
      await emulator.tablet.shell(["pm", "revoke", APP, "android.permission.WRITE_SECURE_SETTINGS"]);
    }
    // As on a tablet that was set up before Guppy asked for it.
    await emulator.tablet.shell(["cmd", "notification", "disallow_listener", `${APP}/.notices.NoticeListener`]);
    // Android 16 notes this a moment later.
    await new Promise((resolve) => setTimeout(resolve, 3000));
    // As an admin does in "Device setup".
    await emulator.ask("open_usb");
    before = await state();
    return before.finished && !before.secure_settings;
  });
  console.log("before", JSON.stringify(before));
  expect(before).toMatchObject({ finished: true, owner: true, secure_settings: false });
  expect(await setUpTablet(emulator.tablet)).toEqual(["WRITE_SECURE_SETTINGS", "NOTIFICATIONS"]);

  const failure = await addRights(emulator.tablet);
  expect(failure, `${failure?.code} ${failure?.output}`).toBeNull();

  let after = {} as State;
  await new Promise((resolve) => setTimeout(resolve, 15_000));
  await emulator.reopened(async () => {
    if (!(await started())) return false;
    after = await state();
    return after.boot > before.boot;
  }, 400);
  console.log("after", JSON.stringify(after));
  expect(after).toMatchObject({ finished: true, owner: true, name: before.name, secure_settings: true, missing_switches: [], reset_failures: [], policy_failures: [] });
  // What the app found when it had locked USB after this start.
  expect(after.usb).toBe(`boot=${after.boot} restriction=true adb_enabled=0`);
  expect(await setUpTablet(emulator.tablet)).toEqual([]);
}, 600_000);
