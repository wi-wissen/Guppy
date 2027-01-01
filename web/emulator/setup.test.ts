/*
 * The whole installer against the real app on an emulator: the steps of src/installer/run.ts with the APK built
 * from this repository. Needs the build type "e2e" or "debug" in GUPPY_APK (its test receiver opens USB debugging again after the
 * setup) and an emulator without an owner. The tests build on each other.
 */
import { readFile } from "node:fs/promises";
import { afterAll, beforeAll, expect, it } from "vitest";
import type { ConfigFileName } from "../src/config/checks";
import { checkPackage } from "../src/config/package";
import { SetupRun, type StepEvent } from "../src/installer/run";
import { allOutput, APP } from "../src/tablet/parse";
import { Emulator } from "./app";

const bytes = (data: unknown) => new TextEncoder().encode(JSON.stringify(data, null, 2));
const files = (more: Partial<Record<ConfigFileName, unknown>>) => new Map(Object.entries({
  "device.json": { version: 1, room: "web", number: "01", role: "pupil" },
  "admin.json": { version: 1, password: "example-admin 'ä' $(id)", root_password: "example-main \"ü\" `id`" },
  // Not the standard list of apps, loaded from the internet in the middle of a test. Its browser hides Chrome.
  "android.json": { version: 1, apps: [] },
  ...more,
}).map(([name, data]) => [name as ConfigFileName, bytes(data)]));

const WIFI = { version: 1, wifi: { ssid: "AndroidWifi", password: "" } };
const BOOKMARKS = { version: 1, wallpaper: "school.png", bookmarks: [{ title: "Schüler \"A\" 🐟", url: "https://example.org/?a=$HOME&b='x'" }] };
/** The smallest PNG. */
const PICTURE = new Uint8Array(Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64"));

let apk: Uint8Array;
const emulator = new Emulator();
beforeAll(async () => {
  apk = new Uint8Array(await readFile(process.env.GUPPY_APK!));
  await emulator.open();
}, 60_000);
afterAll(() => emulator.tablet?.close());

/** The events of a run as "step state", without repetitions while the app is copied. */
function record() {
  const events: string[] = [];
  let last: StepEvent | null = null;
  return {
    events,
    get failure() {
      return last?.failure ?? null;
    },
    onStep(event: StepEvent) {
      last = event;
      const text = `${event.step} ${event.state}`;
      if (events.at(-1) !== text) events.push(text);
    },
  };
}

it("installs the app, and shows what the tablet refuses", async () => {
  const bad = files({ "network.json": { version: 1, wifi: { ssid: "School", password: "short" } } });
  const seen = record();
  const run = new SetupRun(emulator.tablet, { apk, files: bad, wallpaper: null }, seen.onStep);
  expect(await run.run(), seen.failure?.output).toBe(false);
  expect(seen.events).toEqual([
    ...["check", "install", "owner", "rights"].flatMap((it) => [`${it} running`, `${it} done`]), "config running", "config failed",
  ]);
  expect(run.version).toBe("0.1.0-e2e.1");
  expect(seen.failure?.code).toBe("refusedFiles");
  const listeners = allOutput(await emulator.tablet.shell(["settings", "get", "secure", "enabled_notification_listeners"]));
  expect(listeners).toContain(`${APP}/`);
  // The page would have shown exactly this before.
  const expected = checkPackage(bad, null).map(({ file, line, en, de }) => ({ file, line, en, de }));
  expect(expected).toHaveLength(1);
  expect(seen.failure?.problems.map(({ file, line, en, de }) => ({ file, line, en, de }))).toEqual(expected);
  expect(JSON.stringify(seen.failure) + seen.failure?.output).not.toContain("short");
}, 300_000);

it("goes on at the same step after the cable was out, and finishes", async () => {
  await emulator.ask("keep_usb");
  const seen = record();
  let pulled = false;
  const run = new SetupRun(emulator.tablet, { apk, files: files({ "network.json": WIFI, "desktop.json": BOOKMARKS }), wallpaper: PICTURE }, (event) => {
    seen.onStep(event);
    if (event.step === "config" && event.state === "running" && !pulled) {
      pulled = true;
      void emulator.tablet.close();
    }
  });
  expect(await run.run()).toBe(false);
  expect(seen.events.at(-1)).toBe("config failed");
  expect(seen.failure?.code).toBe("disconnected");

  await emulator.open();
  expect(run.reconnect(emulator.tablet)).toBe(true);
  const before = seen.events.length;
  expect(await run.run(), `${seen.failure?.code} ${seen.failure?.output}`).toBe(true);
  expect(seen.events.slice(before)).toEqual(["config running", "config done", "finish running", "finish done"]);
  // Over USB the app turns the accessibility service on itself, and the installer gives the access to notifications.
  expect(run.missingSwitches).toEqual([]);
}, 300_000);

it("leaves a tablet that is set up, reset and closed", async () => {
  // First the tablet locks USB debugging, some seconds after the finish. The test receiver notes it and opens it again.
  type State = { usb: string; finished: boolean; name: string; owner: boolean; resetting: boolean; reset_boot: number; boot: number; reset_failures: string[]; policy_failures: string[] };
  let state = {} as State;
  await emulator.reopened(async () => {
    state = JSON.parse(await emulator.ask("state")) as State;
    return state.usb.startsWith(`boot=${state.boot} `) && !state.resetting && state.reset_boot === state.boot;
  });
  expect(state.usb).toContain("restriction=true adb_enabled=0");
  expect(state).toMatchObject({ finished: true, name: "web-01", owner: true, reset_failures: [], policy_failures: [] });

  // The way in is closed: nothing of the setup answers any more, and nobody installs over it.
  const seen = record();
  await emulator.reopened(async () => {
    expect(await emulator.status()).toBeNull();
    const again = new SetupRun(emulator.tablet, { apk, files: files({}), wallpaper: null }, seen.onStep);
    if (await again.run()) return true;
    // The connection ends once more when USB debugging comes back.
    if (seen.failure?.code === "disconnected") throw new Error("disconnected");
    return true;
  });
  expect([seen.events.at(-1), seen.failure?.code], seen.failure?.output).toEqual(["install failed", "installBlocked"]);
}, 300_000);
