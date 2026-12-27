import { describe, expect, it } from "vitest";
import {
  allOutput, findJsonObject, isAccountDump, parseAccounts, parseBroadcast, parseInstall, parseOwners,
  parsePolicyDump, parseSetOwner, parseStatus, parseUsers,
} from "../src/tablet/parse";
import { quote } from "../src/tablet/tablet";

const out = (stdout: string, stderr = "", exitCode = 0) => ({ stdout, stderr, exitCode });

describe("quote", () => {
  it("leaves plain words alone and quotes everything else", () => {
    expect(quote("pm")).toBe("pm");
    expect(quote("")).toBe("''");
    expect(quote("a b;reboot")).toBe("'a b;reboot'");
    expect(quote("it's $(id)")).toBe("'it'\\''s $(id)'");
    expect(quote("line\nbreak")).toBe("'line\nbreak'");
    expect(quote("~/x")).toBe("'~/x'");
  });
});

describe("accounts", () => {
  it("names the types and never the accounts", () => {
    const dump = "User UserInfo{0:Owner:c13}:\n  Accounts: 1\n    Account {name=someone@example.org, type=com.google}\n";
    expect(parseAccounts(dump)).toEqual(["com.google"]);
    expect(isAccountDump(dump)).toBe(true);
  });
  it("counts accounts it cannot read", () => {
    expect(parseAccounts("  Accounts: 2\n")).toEqual(["", ""]);
    expect(parseAccounts("  Accounts: 0\n")).toEqual([]);
    expect(isAccountDump("Permission Denial")).toBe(false);
  });
});

describe("users", () => {
  it("reads names with separators", () => {
    expect(parseUsers("Users:\n\tUserInfo{0:Owner:c13} running\n\tUserInfo{10:a:b}c:410}\n")).toEqual([
      { id: 0, name: "Owner" }, { id: 10, name: "a:b}c" },
    ]);
  });
});

describe("owners", () => {
  it("reads dpm list-owners", () => {
    expect(parseOwners("no owners\n")).toEqual([]);
    expect(parseOwners("1 owner:\nUser  0: admin=org.example/.Admin,DeviceOwner,Affiliated\n")).toEqual([
      { user: 0, packageName: "org.example", deviceOwner: true },
    ]);
    expect(parseOwners("Error: unknown command 'list-owners'\n")).toBeNull();
  });
  it("reads the policy dump of older versions", () => {
    const dump = "Current Device Policy Manager state:\n  Device Owner: \n" +
      "    admin=ComponentInfo{org.example/org.example.Admin}\n    package=org.example\n";
    expect(parsePolicyDump(dump)).toEqual([{ user: 0, packageName: "org.example", deviceOwner: true }]);
    expect(parsePolicyDump("Current Device Policy Manager state:\n  Enabled Device Admins (User 0)\n")).toEqual([]);
  });
});

describe("refusals", () => {
  it("knows why there is no device owner", () => {
    expect(parseSetOwner(out("Success: Device owner set to package X\nActive admin set"))).toBeNull();
    expect(parseSetOwner(out("", "java.lang.IllegalStateException: Not allowed to set the device owner because there are already some accounts on the device"))).toBe("accounts");
    expect(parseSetOwner(out("", "Trying to set the device owner, but device owner is already set."))).toBe("hasOwner");
    expect(parseSetOwner(out("", "something new"))).toBe("other");
  });
  it("knows why an app was not installed", () => {
    expect(parseInstall(out("Success\n"))).toBeNull();
    expect(parseInstall(out("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: x]", "", 1)))
      .toEqual({ refusal: "signature", code: "INSTALL_FAILED_UPDATE_INCOMPATIBLE" });
    expect(parseInstall(out("", "nothing", 1))).toEqual({ refusal: "other", code: "nothing" });
    expect(parseInstall(out("", "Exception occurred while executing 'install':\njava.lang.SecurityException: User restriction prevents installing", 255)))
      .toMatchObject({ refusal: "blocked", code: expect.stringContaining("User restriction") });
  });
});

describe("answers of the app", () => {
  it("finds JSON between other text", () => {
    expect(findJsonObject('Broadcasting: Intent { act=x }\nresult=2, data="{"ok":false,"t":"}"}"')).toEqual({ ok: false, t: "}" });
    expect(findJsonObject("nothing {")).toBeNull();
  });
  it("reads the broadcast result", () => {
    expect(parseBroadcast('Broadcast completed: result=1, data="{"ok":true}"')).toEqual({ code: 1, problems: [], missingSwitches: [] });
    const open = (value: string) => parseBroadcast(`Broadcast completed: result=1, data="{"ok":true,"missing_switches":${value}}"`).missingSwitches;
    expect(open('["remote_control","new_one"]')).toEqual(["remote_control", "new_one"]);
    expect(open('[1,null,"remote_control"]')).toEqual(["remote_control"]);
    expect(open('"remote_control"')).toEqual([]);
    expect(parseBroadcast("Error")).toEqual({ code: null, problems: [], missingSwitches: [] });
    const refused = 'Broadcast completed: result=2, data="{"ok":false,"problems":[{"code":"missing_file","file":"admin.json","line":0,"en":"a","de":"b"}]}"';
    expect(parseBroadcast(refused).problems).toEqual([{ code: "missing_file", file: "admin.json", line: 0, en: "a", de: "b" }]);
  });
  it("reads the status and refuses other text", () => {
    expect(parseStatus("Error while accessing provider")).toBeNull();
    const status = parseStatus('{"protocol":1,"version_name":"0.1.0","device_owner":true,"files":{"device.json":{"ok":true,"problems":[]}}}')!;
    expect(status.deviceOwner).toBe(true);
    expect(status.allFiles).toBe(false);
    expect(status.files.get("device.json")).toEqual({ ok: true, problems: [] });
  });
  it("joins both outputs", () => expect(allOutput(out("a\r\n", " b "))).toBe("a\nb"));
});
