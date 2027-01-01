import { execSync } from "node:child_process";
import { beforeAll, expect, it } from "vitest";
import { restart } from "../src/tablet/arrangement";
import { Emulator } from "./app";
const emulator = new Emulator();
const boot = async () => JSON.parse(await emulator.ask("state")) as { boot: number; usb: string; resetting: boolean; reset_boot: number; stuck: boolean; reset_failures: string[] };
beforeAll(() => emulator.open(), 60_000);
const at = (since: number) => `${((Date.now() - since) / 1000).toFixed(0)} s`;
for (let turn = 1; turn <= 14; turn++) {
  it(`restart ${turn}`, async () => {
    await emulator.reopened(async () => (await emulator.ask("open_usb")) === "[]");
    const before = (await boot()).boot;
    const since = Date.now();
    await restart(emulator.tablet);
    await new Promise((resolve) => setTimeout(resolve, 15_000));
    let seen = "";
    try {
      await emulator.reopened(async () => {
        const now = await boot();
        const said = JSON.stringify([now.boot, now.usb, now.resetting, now.reset_boot, now.stuck ? "STUCK" : "", now.reset_failures]);
        if (said !== seen) console.log(`LOOP ${turn} ${at(since)} ${(seen = said)}`);
        return now.boot > before && now.usb.startsWith(`boot=${now.boot} `) && !now.resetting && now.reset_boot === now.boot;
      }, 150);
    } catch (error) {
      console.log(`LOOP ${turn} LOST ${at(since)} ${String(error)}`, execSync(`adb devices -l; timeout 20 adb shell 'uptime; pidof adbd; pidof io.github.wi_wissen.goldfish; settings get global boot_count; dumpsys activity exit-info io.github.wi_wissen.goldfish | head -40' 2>&1 || true
        n=$(grep -n "I boot_progress_start\\|zygote  *: VmPrefix\\|SystemServerTiming: StartServices\\|Entered the Android system server" ../logcat.txt | tail -1 | cut -d: -f1); echo "FROM $n"
        tail -n +\${n:-1} ../logcat.txt | grep -E " Guppy|GuppyE2e|wi_wissen|AndroidRuntime|Force stop|has died|Killing|Watchdog|ANR in|DevicePolicyManager" | grep -vE "VerityUtils|AppsFilter|ActivityThread|Enqueued|Broadcasting" | cut -c1-260 | head -330`, { maxBuffer: 1e8, shell: "/bin/bash" }).toString());
      throw error;
    }
    expect(true).toBe(true);
  }, 300_000);
}
