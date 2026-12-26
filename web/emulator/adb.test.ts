/*
 * The ADB code against a real Android: an emulator that runs already (.github/workflows/ci.yml).
 * It needs no app: it checks the connection, the quoting, standard input, and that the texts of this
 * Android version are the ones the installer reads.
 */
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { allOutput, isAccountDump, parseAccounts, parseInstall, parseOwners, parsePolicyDump, parseSetOwner, parseUsers } from "../src/tablet/parse";
import type { Tablet } from "../src/tablet/tablet";
import { openEmulator } from "./tcp";

let tablet: Tablet;
beforeAll(async () => {
  tablet = await openEmulator();
}, 60_000);
afterAll(() => tablet?.close());

const FILE = "/data/local/tmp/guppy-test";

describe("the connection", () => {
  it("knows the tablet", () => {
    expect(tablet.info.sdk).toBe(Number(process.env.GUPPY_API));
    expect(tablet.info.model).not.toBe("");
    expect(tablet.info.androidRelease).toMatch(/^\d+/);
  });

  it("passes every argument on as it is", async () => {
    const nasty = ["", " a  b ", "$(id)", "`id`", "a;id", "a&&id", "a|id", "a>b", "*", "~", "\\", "'", "''\"'", "$HOME", "ä🐟", "a\nb", "-n", "#x", "{a,b}", "!x"];
    for (const argument of nasty) {
      expect((await tablet.shell(["printf", "%s", argument])).stdout, JSON.stringify(argument)).toBe(argument);
    }
    const all = await tablet.shell(["printf", "[%s]", ...nasty]);
    expect(all.stdout).toBe(nasty.map((it) => `[${it}]`).join(""));
  });

  it("separates the outputs and knows the exit code", async () => {
    expect(await tablet.shell(["sh", "-c", "echo out; echo err >&2; exit 7"])).toEqual({ stdout: "out\n", stderr: "err\n", exitCode: 7 });
  });

  it("sends standard input to its end", async () => {
    const text = new TextEncoder().encode('{"password": "ä \' \\" $(id)"}\n');
    expect((await tablet.shell(["cat"], { stdin: text })).stdout).toBe(new TextDecoder().decode(text));
    expect((await tablet.shell(["cat"], { stdin: new Uint8Array() })).stdout).toBe("");
    const large = new Uint8Array(3 * 1024 * 1024 + 17).fill(65);
    expect((await tablet.shell(["wc", "-c"], { stdin: large })).stdout.trim()).toBe(String(large.length));
    // A command that ends before it has read everything.
    expect((await tablet.shell(["true"], { stdin: large })).exitCode).toBe(0);
  });

  it("copies a file", async () => {
    const bytes = crypto.getRandomValues(new Uint8Array(60_000));
    const file = new Uint8Array(5 * 60_000);
    for (let i = 0; i < 5; i++) file.set(bytes, i * bytes.length);
    const parts: number[] = [];
    await tablet.push(FILE, file, (part) => parts.push(part));
    const digest = Buffer.from(await crypto.subtle.digest("SHA-256", file)).toString("hex");
    expect((await tablet.shell(["sha256sum", FILE])).stdout).toContain(digest);
    expect(parts.at(-1)).toBe(1);
  });
});

describe("the texts of this Android", () => {
  it("has no accounts, one user and no owner", async () => {
    const accounts = allOutput(await tablet.shell(["dumpsys", "account"]));
    expect(isAccountDump(accounts), accounts.slice(0, 500)).toBe(true);
    expect(parseAccounts(accounts)).toEqual([]);
    expect(parseUsers(allOutput(await tablet.shell(["pm", "list", "users"])))).toMatchObject([{ id: 0 }]);
    const owners = allOutput(await tablet.shell(["dpm", "list-owners"]));
    const parsed = parseOwners(owners);
    // Android 11 does not know the command yet.
    if (tablet.info.sdk >= 31) expect(parsed, owners).toEqual([]);
    else expect(parsed, owners).toBeNull();
    const dump = allOutput(await tablet.shell(["dumpsys", "device_policy"]));
    expect(dump).toMatch(/Device Policy Manager/i);
    expect(parsePolicyDump(dump)).toEqual([]);
  });

  it("DIAGNOSE", async () => {
    const show = async (command: string) => console.log(`$ ${command}\n${allOutput(await tablet.shell(["sh", "-c", command])).slice(0, 6000)}`);
    await show("uptime; getprop sys.boot_completed; dumpsys account | head -60");
    await show("dumpsys device_policy | grep -iE 'account|provision|setup' | head -30; settings get secure user_setup_complete; settings get global device_provisioned");
    for (let i = 0; i < 16; i++) {
      const result = allOutput(await tablet.shell(["dpm", "set-device-owner", "org.example.missing/.Admin"]));
      console.log(i * 4, "s", parseSetOwner({ stdout: result, stderr: "", exitCode: 1 }), result.split("\n").find((it) => /Exception:|Error/.test(it)));
      await new Promise((resolve) => setTimeout(resolve, 4000));
    }
    await show("logcat -d | grep -iE 'DevicePolicyManager|incompatibleAcc|AccountManagerService' | tail -60");
  }, 120_000);

  it("refuses what the installer expects it to refuse", async () => {
    const owner = await tablet.shell(["dpm", "set-device-owner", "org.example.missing/.Admin"]);
    expect(parseSetOwner(owner), allOutput(owner)).toBe("unknownAdmin");
    const install = await tablet.shell(["pm", "install", "-r", FILE]);
    expect(parseInstall(install), allOutput(install)).not.toBeNull();
    await tablet.shell(["rm", "-f", FILE]);
  });
});
