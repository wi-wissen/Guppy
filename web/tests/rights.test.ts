import { describe, expect, it } from "vitest";
import { addRights, missingRights, setUpTablet } from "../src/installer/rights";
import { FakeTablet, type FakeOptions } from "../src/tablet/fake";
import { APP } from "../src/tablet/parse";

const fromQr = (options: FakeOptions = {}) => new FakeTablet(options).wasSetUpByQr();
const words = (tablet: FakeTablet) => tablet.commands.map((it) => it.join(" "));

describe("a tablet that is set up", () => {
  it("is told from a new one, one of another management and one whose setup is open", async () => {
    expect(await setUpTablet(fromQr())).toEqual(["WRITE_SECURE_SETTINGS"]);
    expect(await setUpTablet(new FakeTablet())).toBeNull();
    expect(await setUpTablet(new FakeTablet({ owner: "org.example.mdm" }))).toBeNull();
    const open = new FakeTablet({ owner: APP });
    open.installed = true;
    expect(await setUpTablet(open)).toBeNull();
  });

  it("gets only what is missing, and restarts", async () => {
    const tablet = fromQr();
    expect(await addRights(tablet, 0)).toBeNull();
    const changing = words(tablet).filter((it) => !/^(dumpsys package|cmd appops get|settings get) /.test(it));
    expect(changing).toEqual([`pm grant ${APP} android.permission.WRITE_SECURE_SETTINGS`, "svc power reboot"]);
    expect(tablet.restarts).toBe(1);
    tablet.plugIn();
    expect(await missingRights(tablet)).toEqual([]);
  });

  it("gets the access to notifications, set up before Guppy had them", async () => {
    const tablet = fromQr();
    tablet.rights.delete("notifications");
    expect(await setUpTablet(tablet)).toEqual(["WRITE_SECURE_SETTINGS", "NOTIFICATIONS"]);
    expect(await addRights(tablet, 0)).toBeNull();
    expect(words(tablet)).toContain(`cmd notification allow_listener ${APP}/.notices.NoticeListener`);
    const listeners = (stdout: string) => fromQr({ override: (it) => (it.startsWith("settings get") ? { stdout } : undefined) });
    expect(await missingRights(listeners(`${APP}/.notices.NoticeListener\n`))).toEqual(["WRITE_SECURE_SETTINGS"]);
    expect(await missingRights(listeners(`org.example/${APP}.notices.NoticeListener\n`))).toContain("NOTIFICATIONS");
  });

  it("waits until Android has noted a right", async () => {
    let reads = 0;
    const tablet = fromQr({ override: (it) => (it.startsWith("settings get") && ++reads < 5 ? { stdout: "com.example/.Other\n" } : undefined) });
    expect(await addRights(tablet, 0)).toBeNull();
    expect(reads).toBe(5);
    expect(tablet.restarts).toBe(1);
  });

  it("restarts also when nothing is missing, so that USB debugging is closed", async () => {
    const tablet = fromQr();
    tablet.rights.add("secure_settings");
    expect(await addRights(tablet, 0)).toBeNull();
    expect(words(tablet).some((it) => /grant|appops set/.test(it))).toBe(false);
    expect(tablet.restarts).toBe(1);
  });

  it("stays on when Android refuses, with Android's words", async () => {
    const tablet = fromQr({ override: (command) => (command.startsWith("pm grant") ? { stderr: "SecurityException: no", exitCode: 255 } : undefined) });
    const failure = await addRights(tablet, 0);
    expect([failure?.code, failure?.output]).toEqual(["rights", "WRITE_SECURE_SETTINGS\nSecurityException: no"]);
    expect(tablet.restarts).toBe(0);
  });

  it("names a lost cable", async () => {
    const tablet = fromQr({ override: (command, it) => (command.startsWith("pm grant") ? (it.unplug(), undefined) : undefined) });
    expect((await addRights(tablet, 0))?.code).toBe("disconnected");
  });

  it("reads what the versions of Android write", async () => {
    const answer = (line: string) => fromQr({ override: (command) => (command.includes("appops get") ? { stdout: line.replaceAll("OP", command.split(" ").at(-1)!) } : undefined) });
    expect(await missingRights(answer("Uid mode: OP: allow\nOP: default"))).toEqual(["WRITE_SECURE_SETTINGS"]);
    expect(await missingRights(answer("OP: allow; time=+1m2s ago"))).toEqual(["WRITE_SECURE_SETTINGS"]);
    expect(await missingRights(answer("OP: ignore; rejectTime=+1m ago"))).toHaveLength(3);
  });
});
