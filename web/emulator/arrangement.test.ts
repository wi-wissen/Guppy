/*
 * "Take over from a tablet" over USB, against the real app on an emulator. Runs after setup.test.ts, whose tablet is set up
 * and gave the bookmark. The test receiver arranges the start screen as an admin does by hand.
 */
import { afterAll, beforeAll, expect, it } from "vitest";
import { pagesOf } from "../src/layout/model";
import { readArrangement } from "../src/layout/takeover";
import { arrangementOf, restart } from "../src/tablet/arrangement";
import { allOutput, APP } from "../src/tablet/parse";
import { Emulator } from "./app";

const BOOKMARK = "https://example.org/?a=$HOME&b='x'";
const HOME = { dock: [BOOKMARK], pages: [[{ folder: "Mathe \"7b\"", items: ["com.android.chrome", "org.example.gone"] }], ["https://example.org/two"]], all_apps: true };

const emulator = new Emulator();
const boot = async () => (JSON.parse(await emulator.ask("state")) as { boot: number; usb: string; resetting: boolean; reset_boot: number });
const read = async () => {
  const bytes = await arrangementOf(emulator.tablet);
  console.log("read", bytes && new TextDecoder().decode(bytes));
  return bytes && readArrangement(bytes);
};

beforeAll(() => emulator.open(), 60_000);
afterAll(() => emulator.tablet?.close());

it("is closed as long as no admin has allowed USB debugging", async () => {
  await emulator.reopened(async () => (await boot()).boot > 0);
  // Here only the test receiver has opened it.
  expect(await arrangementOf(emulator.tablet)).toBeNull();
}, 200_000);

it("hands out what an admin has arranged, and what the website reads is the same", async () => {
  await emulator.reopened(async () => (await emulator.ask("open_usb")) === "[]");
  expect(await read()).toEqual({ found: null });

  const answer = allOutput(await emulator.tablet.shell(
    ["am", "broadcast", "-n", `${APP}/.E2eReceiver`, "--es", "do", "arrange", "--es", "home", JSON.stringify(HOME)]));
  expect(answer).toContain('data="ok"');
  // New settings lock USB debugging, so the admin allows it once more.
  await new Promise((resolve) => setTimeout(resolve, 1000));
  await emulator.reopened(async () => (await emulator.ask("open_usb")) === "[]");
  const result = await read();
  expect(result).toMatchObject({ found: {
    arrangement: { dock: [BOOKMARK], allApps: true }, notInstalled: expect.arrayContaining(["org.example.gone"]) as unknown,
  } });
  const found = result && "found" in result ? result.found! : null;
  expect(pagesOf(found!.arrangement)).toEqual([[{ folder: "Mathe \"7b\"", items: ["com.android.chrome"] }], ["https://example.org/two"]]);
  expect(found!.names.get("com.android.chrome")).toBe("Chrome");
  expect([...found!.names.keys()]).not.toContain(BOOKMARK);
}, 200_000);

it("is closed again after the restart, and the arrangement stays", async () => {
  const before = (await boot()).boot;
  await restart(emulator.tablet);
  await new Promise((resolve) => setTimeout(resolve, 15_000));
  await emulator.reopened(async () => {
    const now = await boot();
    return now.boot > before && now.usb.startsWith(`boot=${now.boot} `) && !now.resetting && now.reset_boot === now.boot;
  }, 400);
  expect(await arrangementOf(emulator.tablet)).toBeNull();
  await emulator.reopened(async () => (await emulator.ask("open_usb")) === "[]");
  expect(await read()).toMatchObject({ found: { arrangement: { dock: [BOOKMARK] } } });
}, 600_000);
