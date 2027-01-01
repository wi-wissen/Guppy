import { describe, expect, it } from "vitest";
import type { ConfigFileName } from "../src/config/checks";
import { SetupRun, STEPS, type SetupInput, type StepEvent } from "../src/installer/run";
import { FakeTablet, type FakeOptions } from "../src/tablet/fake";
import { APP } from "../src/tablet/parse";

const bytes = (value: unknown) => new TextEncoder().encode(JSON.stringify(value));
const SECRET = "example-secret; $(reboot) 'x'";
const DEVICE = bytes({ version: 1, room: "r1", number: "01" });
const ADMIN = bytes({ version: 1, password: SECRET, root_password: "example-main-secret" });
const PNG = Uint8Array.of(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a);

function input(more: Partial<Record<ConfigFileName, Uint8Array>> = {}, wallpaper: Uint8Array | null = null): SetupInput {
  return {
    apk: Uint8Array.of(0x50, 0x4b, 3, 4, 0),
    files: new Map(Object.entries({ "device.json": DEVICE, "admin.json": ADMIN, ...more })) as SetupInput["files"],
    wallpaper,
  };
}

function start(options: FakeOptions = {}, given = input()) {
  const tablet = new FakeTablet(options);
  const events: StepEvent[] = [];
  const run = new SetupRun(tablet, given, (event) => events.push(event), 0);
  const failure = () => {
    const last = events.at(-1)!;
    return last.state === "failed" ? [last.step, last.failure!.code] : null;
  };
  const count = (text: string) => tablet.commands.filter((it) => it.join(" ").startsWith(text)).length;
  return { tablet, run, events, failure, count };
}

/** Fails the first answer to a command, then lets the tablet answer. */
const once = (command: string, answer: { stdout?: string; stderr?: string }): FakeOptions["override"] => {
  let left = 1;
  return (it) => (it.startsWith(command) && left-- > 0 ? answer : undefined);
};

describe("a tablet that Guppy manages already", () => {
  it("keeps its app unless this one is newer", async () => {
    const waiting = async (versionCode?: number) => {
      const { tablet, run, count } = start({}, { ...input(), versionCode });
      tablet.waits();
      expect(await run.run()).toBe(true);
      return [count("pm install"), count("dpm set-device-owner")];
    };
    // The simulated app has the version code 1.
    expect([await waiting(1), await waiting(2), await waiting(undefined)]).toEqual([[0, 0], [1, 0], [1, 0]]);
  });
});

describe("a new tablet", () => {
  it("runs every step and knows the version", async () => {
    const wallpaper = bytes({ version: 1, wallpaper: "a.png" });
    const { tablet, run, events } = start({ version: "1.2.3" }, input({ "desktop.json": wallpaper }, PNG));
    expect(await run.run()).toBe(true);
    expect(run.finished).toBe(true);
    expect(run.version).toBe("1.2.3");
    expect(events.filter((it) => it.state === "done").map((it) => it.step)).toEqual([...STEPS]);
    expect(events.filter((it) => it.step === "install" && it.progress !== null).at(-1)!.progress).toBe(1);
    expect(tablet.finished).toBe(true);
    expect(tablet.staged.get("admin.json")).toEqual(ADMIN);
    expect(tablet.staged.get("wallpaper")).toEqual(PNG);
    expect(tablet.files.size).toBe(0);
  });

  it("knows what a person still has to switch on", async () => {
    const { run } = start({ missingSwitches: ["remote_control", "notifications"] });
    expect(await run.run()).toBe(true);
    expect(run.missingSwitches).toEqual(["remote_control", "notifications"]);
    const other = start().run;
    await other.run();
    expect(other.missingSwitches).toEqual([]);
  });

  it("goes on without the access to notifications", async () => {
    const { run } = start({ override: once("cmd notification", { stderr: "Error: unknown command" }) });
    expect(await run.run()).toBe(true);
  });

  it("uses the commands of the setup protocol in their order", async () => {
    const { tablet, run } = start();
    await run.run();
    expect(tablet.commands.map((it) => it.join(" "))).toEqual([
      "dumpsys account",
      "pm list users",
      "dpm list-owners",
      "pm install -r /data/local/tmp/guppy.apk",
      "rm -f /data/local/tmp/guppy.apk",
      "dpm list-owners",
      `dpm set-device-owner ${APP}/.admin.AdminReceiver`,
      `cmd appops set ${APP} PROJECT_MEDIA allow`,
      `cmd appops set ${APP} MANAGE_EXTERNAL_STORAGE allow`,
      `pm grant ${APP} android.permission.WRITE_SECURE_SETTINGS`,
      `cmd notification allow_listener ${APP}/.notices.NoticeListener`,
      `content read --uri content://${APP}.setup/status`,
      `content delete --uri content://${APP}.setup/files`,
      `content write --uri content://${APP}.setup/device.json`,
      `content write --uri content://${APP}.setup/admin.json`,
      `content read --uri content://${APP}.setup/status`,
      `am broadcast -n ${APP}/.setup.FinishReceiver`,
    ]);
  });

  it("never puts the configuration into a command or an event", async () => {
    const { tablet, run, events } = start();
    await run.run();
    expect(JSON.stringify(tablet.commands)).not.toContain("example-secret");
    expect(JSON.stringify(events)).not.toContain("example-secret");
  });
});

describe("what stops the setup", () => {
  it.each([
    [{ accounts: ["com.google"] }, "check", "accounts"],
    [{ users: 2 }, "check", "users"],
    [{ owner: "com.example.mdm" }, "check", "hasOwner"],
    [{ info: { sdk: 29 } }, "check", "oldAndroid"],
    [{ override: once("dumpsys account", { stderr: "Permission Denial" }) }, "check", "unreadable"],
    [{ override: once("pm list users", { stdout: "?" }) }, "check", "unreadable"],
    [{ override: once("pm install", { stdout: "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: x]" }) }, "install", "installSignature"],
    [{ override: once("pm install", { stdout: "Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]" }) }, "install", "installStorage"],
    [{ override: once("dpm set-device-owner", { stderr: "Not allowed to set the device owner because this device is already provisioned" }) }, "owner", "ownerProvisioned"],
    [{ override: once("dpm set-device-owner", { stderr: "java.lang.SecurityException: MANAGE_DEVICE_ADMINS" }) }, "owner", "ownerPermission"],
    [{ override: once("content read", { stdout: '{"protocol":2}' }) }, "rights", "protocol"],
    [{ override: once("content read", { stderr: "Could not find provider" }) }, "rights", "noAnswer"],
    [{ override: once("am broadcast", { stdout: "Broadcast completed: result=0" }) }, "finish", "alreadyFinished"],
    [{ override: once("am broadcast", { stderr: "crash" }) }, "finish", "noAnswer"],
  ] as [FakeOptions, string, string][])("%# stops with a reason: %s", async (options, step, code) => {
    const { run, failure } = start(options);
    expect(await run.run()).toBe(false);
    expect(failure()).toEqual([step, code]);
    expect(run.finished).toBe(false);
  });

  it("keeps account names out of the report", async () => {
    const { run, events } = start({ accounts: ["com.google", "com.google"] });
    await run.run();
    expect(events.at(-1)!.failure!.output).toBe("com.google");
  });

  it("names rights that were not granted", async () => {
    const { run, failure, events } = start({ override: (it) => (it.includes("PROJECT_MEDIA") ? { stderr: "Unknown op" } : undefined) });
    await run.run();
    expect(failure()).toEqual(["rights", "rights"]);
    expect(events.at(-1)!.failure!.output).toBe("PROJECT_MEDIA\nUnknown op");
  });

  it("shows what the tablet says about a file", async () => {
    const { run, failure, events } = start({}, input({ "network.json": bytes({ version: 1, wifi: {} }) }));
    await run.run();
    expect(failure()).toEqual(["config", "refusedFiles"]);
    expect(events.at(-1)!.failure!.problems).toMatchObject([{ file: "network.json", line: 1, en: '"ssid" is missing.' }]);
  });

  it("notices a file that did not arrive", async () => {
    const { run, failure } = start({ override: (it) => (it.endsWith("setup/admin.json") ? {} : undefined) });
    await run.run();
    expect(failure()).toEqual(["config", "notStored"]);
  });

  it("shows the reasons of a refused finish", async () => {
    const problem = { code: "missing_right", file: "", line: 0, en: "a", de: "b" };
    const stdout = `Broadcast completed: result=2, data="${JSON.stringify({ ok: false, problems: [problem] })}"`;
    const { run, failure, events } = start({ override: once("am broadcast", { stdout }) });
    await run.run();
    expect(failure()).toEqual(["finish", "refused"]);
    expect(events.at(-1)!.failure!.problems).toEqual([problem]);
  });
});

describe("accounts that are none", () => {
  const refusal = { stderr: "Not allowed to set the device owner because there are already some accounts on the device" };

  it("waits while Android has not looked yet", async () => {
    let left = 3;
    const { run, count } = start({ override: (it) => (it.startsWith("dpm set-device-owner") && left-- > 0 ? refusal : undefined) });
    expect(await run.run()).toBe(true);
    expect(count("dpm set-device-owner")).toBe(4);
  });

  it("gives up some time", async () => {
    const { run, failure, count } = start({ override: (it) => (it.startsWith("dpm set-device-owner") ? refusal : undefined) });
    expect(await run.run()).toBe(false);
    expect(failure()).toEqual(["owner", "accounts"]);
    expect(count("dpm set-device-owner")).toBe(10);
  });
});

describe("a second try", () => {
  it("goes on at the failed step", async () => {
    const { run, count } = start({ override: once("dpm set-device-owner", { stderr: "?" }) });
    expect(await run.run()).toBe(false);
    expect(await run.run()).toBe(true);
    expect(count("pm install")).toBe(1);
    expect(count("dumpsys account")).toBe(1);
  });

  it("goes on after the cable was out", async () => {
    const { tablet, run, failure, count } = start();
    tablet.options.override = (it, self) => {
      if (it.startsWith("cmd appops")) self.unplug();
      return undefined;
    };
    expect(await run.run()).toBe(false);
    expect(failure()).toEqual(["rights", "disconnected"]);
    tablet.options.override = undefined;
    tablet.plugIn();
    expect(run.reconnect(new FakeTablet({ info: { serial: "OTHER" } }))).toBe(false);
    expect(run.reconnect(tablet)).toBe(true);
    expect(await run.run()).toBe(true);
    expect(count("dpm set-device-owner")).toBe(1);
  });

  it("accepts a tablet the app already owns, for example after the page was closed", async () => {
    const { tablet, run, count } = start({ owner: APP, users: 1 });
    tablet.staged.set("server.json", bytes({ version: 1 }));
    expect(await run.run()).toBe(true);
    expect(count("dpm set-device-owner")).toBe(0);
    expect([...tablet.staged.keys()]).toEqual(["device.json", "admin.json"]);
  });

  it("stops if an app without the delete call keeps an old file", async () => {
    const { tablet, run, failure } = start({ owner: APP, override: (it) => (it.startsWith("content delete") ? {} : undefined) });
    tablet.staged.set("server.json", bytes({ version: 1 }));
    await run.run();
    expect(failure()).toEqual(["config", "leftoverFiles"]);
  });

  it("does not run twice at the same time", async () => {
    const { run } = start();
    expect(await Promise.all([run.run(), run.run()])).toEqual([true, false]);
  });
});
