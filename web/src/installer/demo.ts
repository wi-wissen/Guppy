/* The demo: a simulated tablet and made-up files. */
import type { InputFile } from "../config/package";
import { FakeConnector, FakeTablet } from "../tablet/fake";
import type { TabletConnector } from "../tablet/tablet";

export const SCENARIOS = ["ok", "account", "cable", "switch", "rights"] as const;
export type Scenario = (typeof SCENARIOS)[number];

const file = (name: string, data: object): InputFile => ({
  name, bytes: new TextEncoder().encode(`${JSON.stringify(data, null, 2)}\n`),
});

export const demoFiles = (): InputFile[] => [
  file("admin.json", { version: 1, password: "demo-password" }),
  file("network.json", { version: 1, wifi: { ssid: "School", password: "demo-password" } }),
  file("android.json", {
    version: 1,
    apps: [{ package: "org.localsend.localsend_app", source: "fdroid" }],
    kiosk: { enabled: false, packages: [] },
  }),
];

/** The start of a ZIP file and nothing more: the simulated tablet does not look into it. */
export const demoApk = (): Uint8Array => Uint8Array.of(0x50, 0x4b, 3, 4);

/** Tablets on which somebody has arranged the start screen. */
export const demoTablets = (): TabletConnector => new FakeConnector(() => new FakeTablet({
  finished: true,
  arrangement: {
    version: 1,
    home: { dock: ["org.krita"], pages: [["com.android.deskclock", { folder: "Mathe", items: ["org.geogebra.android", "org.example.maths"] }]], all_apps: true },
    names: { "com.android.deskclock": "Uhr", "org.krita": "Krita", "org.example.maths": "Kopfrechnen" },
  },
}), 100);

/** Each connection brings a new tablet, unless the scenario needs the same one again. */
export function demoConnector(scenario: Scenario, delay: number): TabletConnector {
  let waiting: FakeTablet | null = null;
  return new FakeConnector((count) => {
    if (waiting) {
      const tablet = waiting;
      waiting = null;
      tablet.plugIn();
      return tablet;
    }
    const tablet = new FakeTablet({ delay, info: { serial: `R52DEMO${String(count).padStart(4, "0")}` } });
    if (scenario === "rights") tablet.wasSetUpByQr();
    if (scenario === "switch") tablet.options.missingSwitches = ["remote_control"];
    if (scenario === "account") {
      // The person removes the account after the first refusal.
      tablet.options.accounts = ["com.google"];
      tablet.options.override = (command, it) => {
        if (command === "pm list users") setTimeout(() => (it.options.accounts = []), delay);
        return undefined;
      };
    }
    if (scenario === "cable") {
      waiting = tablet;
      tablet.options.override = (command, it) => {
        if (command.startsWith("cmd appops")) {
          it.options.override = undefined;
          it.unplug();
        }
        return undefined;
      };
    }
    return tablet;
  }, delay * 2);
}
