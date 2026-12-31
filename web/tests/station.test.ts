import { describe, expect, it } from "vitest";
import type { ConfigFileName } from "../src/config/checks";
import { type DeviceIdentity, deviceFile, deviceName } from "../src/config/package";
import { nextFree } from "../src/installer/names";
import { Station, type StationRow } from "../src/installer/station";
import { type FakeOptions, FakeTablet } from "../src/tablet/fake";
import { ConnectionError, type Plugged, type StationConnector } from "../src/tablet/tablet";

const bytes = (data: unknown) => new TextEncoder().encode(JSON.stringify(data));
const at = (room: string, number: string): DeviceIdentity => ({ room, number, role: "pupil" });
const until = async (check: () => boolean) => {
  for (let i = 0; i < 400 && !check(); i++) await new Promise((resolve) => setTimeout(resolve, 2));
  expect(check()).toBe(true);
};

/** A hub: tablets are plugged in by the test, and allowed when it says so. */
class Hub implements StationConnector {
  report: ((tablet: Plugged) => void) | null = null;
  chosen: Plugged | null = null;
  async watch(onPlugged: (tablet: Plugged) => void): Promise<() => void> {
    this.report = onPlugged;
    return () => (this.report = null);
  }
  request = async (): Promise<Plugged | null> => this.chosen;
  plugIn(tablet: FakeTablet, allowed: Promise<unknown> = Promise.resolve()): Plugged {
    const plugged = { key: tablet.info.serial, vendorId: 1256, connect: async () => {
      await allowed;
      return tablet;
    } };
    this.report?.(plugged);
    return plugged;
  }
}

async function setUp(first: DeviceIdentity | null = at("r204", "01")) {
  const hub = new Hub();
  const used = new Set<string>();
  const state = { shown: first, rows: [] as readonly StationRow[], done: [] as string[] };
  const station = new Station(hub, {
    takeName: () => {
      const identity = state.shown;
      if (!identity?.number || used.has(deviceName(identity))) return null;
      used.add(deviceName(identity));
      state.shown = nextFree(identity, used);
      return identity;
    },
    input: async (identity) => ({
      apk: Uint8Array.of(1), versionCode: 1, wallpaper: null,
      files: new Map<ConfigFileName, Uint8Array>([["device.json", deviceFile(identity)], ["admin.json", bytes({ version: 1, password: "example-secret", root_password: "example-main-secret" })]]),
    }),
    changed: (rows) => (state.rows = rows),
    done: (row) => state.done.push(deviceName(row.identity!)),
  }, 1);
  await station.start();
  const tablet = (serial: string, options: FakeOptions = {}) => new FakeTablet({ delay: 1, ...options, info: { serial } });
  const row = (serial: string) => state.rows.find((it) => it.key === serial)!;
  const name = (it: FakeTablet) => (JSON.parse(new TextDecoder().decode(it.staged.get("device.json")!)) as { number: string }).number;
  return { hub, station, state, used, tablet, row, name };
}

describe("the station", () => {
  it("sets up several tablets at once, the first that is allowed gets the first number", async () => {
    const { hub, state, tablet, row, name } = await setUp();
    let allow!: () => void;
    const later = new Promise<void>((resolve) => (allow = resolve));
    const [a, b, c] = [tablet("A"), tablet("B"), tablet("C")];
    hub.plugIn(a, later);
    hub.plugIn(b);
    hub.plugIn(c);
    await until(() => state.done.length === 2);
    expect([row("A").state, row("A").identity]).toEqual(["approval", null]);
    allow();
    await until(() => state.done.length === 3);
    expect([name(b), name(c), name(a)]).toEqual(["01", "02", "03"]);
    expect([a, b, c].every((it) => it.finished)).toBe(true);
    expect(state.shown).toEqual(at("r204", "04"));
    // After its restart a tablet that is done may show up once more.
    hub.plugIn(a);
    expect([state.rows.length, row("A").state]).toEqual([3, "done"]);
  });

  it("does not let one failure stop the others, and keeps the name for the next try", async () => {
    const { hub, station, state, tablet, row } = await setUp();
    const bad = tablet("A", { accounts: ["com.google"] });
    hub.plugIn(bad);
    hub.plugIn(tablet("B"));
    await until(() => state.done.length === 1 && row("A").state === "failed");
    expect(row("A").failure!.code).toBe("accounts");
    bad.options.accounts = [];
    await station.retry("A");
    expect(row("A").state).toBe("done");
    expect(state.done).toEqual(["r204-02", "r204-01"]);
  });

  it("goes on after the cable was out, at the same step and with the same name", async () => {
    const { hub, state, tablet, row } = await setUp();
    const a = tablet("A", { override: (command, it) => {
      if (!command.startsWith("cmd appops")) return undefined;
      it.options.override = undefined;
      it.unplug();
      return {};
    } });
    hub.plugIn(a);
    await until(() => row("A")?.state === "gone");
    a.plugIn();
    hub.plugIn(a);
    await until(() => state.done.length === 1);
    expect(state.done).toEqual(["r204-01"]);
    expect(a.commands.filter((it) => it[0] === "dpm" && it[1] === "set-device-owner")).toHaveLength(1);
  });

  it("waits for a name, and offers that of a tablet that was given up", async () => {
    const { hub, station, state, used, tablet, row } = await setUp(null);
    hub.plugIn(tablet("A", { accounts: ["com.google"] }));
    await until(() => row("A")?.state === "name");
    state.shown = at("r7", "09");
    await station.named();
    expect(row("A").state).toBe("failed");
    expect(state.shown).toEqual(at("r7", "10"));
    const free = station.giveUp("A")!;
    expect([free, state.rows]).toEqual([at("r7", "09"), []]);
    used.delete(deviceName(free));
    state.shown = free;
    hub.plugIn(tablet("B"));
    await until(() => state.done.length === 1);
    // Nothing is skipped, nothing comes twice.
    expect([state.done, state.shown]).toEqual([["r7-09"], at("r7", "10")]);
  });

  it("leaves alone what is set up, and installs nothing over the app of the QR code", async () => {
    const { hub, state, tablet, row } = await setUp();
    const old = tablet("A", { finished: true });
    hub.plugIn(old);
    await until(() => row("A")?.state === "old");
    expect(old.commands.every((it) => ["dpm list-owners", "content read", "dumpsys device_policy", "dumpsys package", "cmd appops", "settings get"].some((read) => it.join(" ").startsWith(read)))).toBe(true);
    const fresh = tablet("B").waits();
    hub.plugIn(fresh);
    await until(() => state.done.length === 1);
    expect(state.done).toEqual(["r204-01"]);
    expect(fresh.commands.some((it) => it[0] === "pm" && it[1] === "install")).toBe(false);
    expect(fresh.commands.some((it) => it[1] === "set-device-owner")).toBe(false);
  });

  it("says what is wrong with the connection, and takes nothing more after its end", async () => {
    const { hub, station, state, tablet, row } = await setUp();
    hub.report!({ key: "A", vendorId: 1, connect: async () => Promise.reject(new ConnectionError("approvalTimeout")) });
    await until(() => row("A").state === "failed");
    expect(row("A").connection).toBe("approvalTimeout");
    hub.chosen = hub.plugIn(tablet("B"));
    await station.add();
    await until(() => state.done.length === 1);
    expect(state.rows).toHaveLength(2);
    station.stop();
    expect(hub.report).toBeNull();
    await station.add();
    expect(state.rows).toHaveLength(2);
  });
});

it("counts to the next name that nobody has", () => {
  const used = new Set(["r1-08", "r1-09", "r1-a10"]);
  expect([nextFree(at("r1", "07"), used), nextFree(at("r1", "a9"), used), nextFree(at("r2", "07"), used)])
    .toEqual([at("r1", "10"), at("r1", "a11"), at("r2", "08")]);
  // Without digits at the end a person has to type the next one.
  expect(nextFree(at("r1", "blau"), used)).toEqual(at("r1", ""));
});
