/*
 * A simulated tablet for the demo and the tests. It answers the installer's commands with the texts of
 * Android and keeps the state a real one would keep.
 */
import { CONFIG_FILES, type ConfigFileName } from "../config/checks";
import { checkFile, checkPackage } from "../config/package";
import { APP } from "./parse";
import {
  type ConnectPhase, ConnectionError, type Plugged, type ShellOptions, type ShellResult, type StationConnector, type Tablet, type TabletConnector,
  type TabletInfo,
} from "./tablet";

export interface FakeOptions {
  info?: Partial<TabletInfo>;
  version?: string;
  accounts?: string[];
  users?: number;
  owner?: string | null;
  /** What the app could not switch on itself. */
  missingSwitches?: string[];
  /** Milliseconds per command, so that the demo can be followed. */
  delay?: number;
  /** Set up already, with USB debugging opened by an admin. */
  finished?: boolean;
  /** What the app hands out as the arrangement of its start screen. */
  arrangement?: object;
  /** Answers instead of the tablet. Undefined: the tablet answers. */
  override?: (command: string, tablet: FakeTablet) => Partial<ShellResult> | undefined;
}

const RIGHTS = {
  project_media: `cmd appops set ${APP} PROJECT_MEDIA allow`,
  all_files: `cmd appops set ${APP} MANAGE_EXTERNAL_STORAGE allow`,
  secure_settings: `pm grant ${APP} android.permission.WRITE_SECURE_SETTINGS`,
  notifications: `cmd notification allow_listener ${APP}/.notices.NoticeListener`,
} as const;
const pause = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

export class FakeTablet implements Tablet {
  readonly info: TabletInfo;
  /** Every command as its arguments, for tests. */
  readonly commands: string[][] = [];
  readonly files = new Map<string, Uint8Array>();
  readonly staged = new Map<string, Uint8Array>();
  readonly rights = new Set<string>();
  installed = false;
  finished = false;
  restarts = 0;
  owner: string | null;
  options: FakeOptions;
  disconnected: Promise<void>;
  #gone = false;
  #unplug!: () => void;

  constructor(options: FakeOptions = {}) {
    this.options = options;
    this.owner = options.owner ?? null;
    if (options.finished) {
      this.owner = APP;
      this.installed = this.finished = true;
    }
    this.info = { serial: "R52DEMO0001", model: "Samsung SM-X210", androidRelease: "16", sdk: 36, ...options.info };
    this.disconnected = new Promise((resolve) => (this.#unplug = resolve));
  }

  /** Scanned the QR code of the station: Guppy manages it and waits for the settings. */
  waits(): this {
    this.owner = APP;
    this.installed = true;
    return this;
  }

  /** As after a setup with a QR code, with USB debugging opened by an admin. */
  wasSetUpByQr(): this {
    this.owner = APP;
    this.installed = this.finished = true;
    this.rights.add("project_media").add("all_files").add("notifications");
    return this;
  }

  unplug(): void {
    this.#gone = true;
    this.#unplug();
  }
  plugIn(): void {
    this.#gone = false;
    this.disconnected = new Promise((resolve) => (this.#unplug = resolve));
  }
  async close(): Promise<void> {
    this.unplug();
  }

  #alive(): void {
    if (this.#gone) throw new ConnectionError("disconnected");
  }

  async push(path: string, bytes: Uint8Array, onProgress: (part: number) => void): Promise<void> {
    for (const part of [0, 0.2, 0.4, 0.6, 0.8, 1]) {
      this.#alive();
      onProgress(part);
      await pause((this.options.delay ?? 0) / 2);
    }
    this.files.set(path, bytes);
  }

  async shell(args: readonly string[], options: ShellOptions = {}): Promise<ShellResult> {
    this.#alive();
    this.commands.push([...args]);
    await pause(this.options.delay ?? 0);
    const command = args.join(" ");
    const answer = this.options.override?.(command, this) ?? this.#answer(command, options.stdin);
    this.#alive();
    return { stdout: "", stderr: "", exitCode: 0, ...(typeof answer === "string" ? { stdout: answer } : answer) };
  }

  #answer(command: string, stdin?: Uint8Array): string | Partial<ShellResult> {
    const accounts = this.options.accounts ?? [];
    const users = this.options.users ?? 1;
    if (command === "dumpsys account") {
      return `User UserInfo{0:Owner:c13}:\n  Accounts: ${accounts.length}\n` +
        accounts.map((type) => `    Account {name=someone@example.org, type=${type}}\n`).join("");
    }
    if (command === "pm list users") {
      return `Users:\n${Array.from({ length: users }, (_, i) => `\tUserInfo{${i * 10}:User ${i}:c13} running\n`).join("")}`;
    }
    if (command === "dpm list-owners") {
      return this.owner ? `1 owner:\nUser  0: admin=${this.owner}/.admin.AdminReceiver,DeviceOwner\n` : "no owners\n";
    }
    if (command.startsWith("rm -f ")) {
      this.files.delete(command.slice(6));
      return "";
    }
    if (command.startsWith("pm install -r ")) {
      if (!this.files.has(command.slice(14))) return { stderr: "Error: failed to open file", exitCode: 1 };
      this.installed = true;
      return "Success\n";
    }
    if (command === `dpm set-device-owner ${APP}/.admin.AdminReceiver`) {
      const refuse = (reason: string) => ({ stderr: `java.lang.IllegalStateException: ${reason}`, exitCode: 255 });
      if (!this.installed) return refuse(`Unknown admin: ComponentInfo{${APP}/${APP}.admin.AdminReceiver}`);
      if (this.owner) return refuse("Trying to set the device owner, but device owner is already set.");
      if (accounts.length) return refuse("Not allowed to set the device owner because there are already some accounts on the device");
      this.owner = APP;
      return `Success: Device owner set to package ${APP}/.admin.AdminReceiver\nActive admin set to component ${APP}/.admin.AdminReceiver\n`;
    }
    const right = Object.entries(RIGHTS).find(([, text]) => text === command)?.[0];
    if (right) {
      this.rights.add(right);
      return "";
    }
    if (command === `content read --uri content://${APP}.home/layout`) {
      return this.finished && this.options.arrangement ? JSON.stringify(this.options.arrangement)
        : { stderr: `Error while accessing provider:${APP}.home\njava.io.FileNotFoundException: USB debugging is not open` };
    }
    if (command === `cmd notification allow_listener ${APP}/.notices.NoticeListener`) return "";
    if (command === `dumpsys package ${APP}`) {
      const name = "android.permission.WRITE_SECURE_SETTINGS";
      return `    requested permissions:\n      ${name}\n    install permissions:\n      android.permission.INTERNET: granted=true\n` +
        (this.rights.has("secure_settings") ? `      ${name}: granted=true\n` : "");
    }
    const op = /^cmd appops get \S+ (\w+)$/.exec(command)?.[1];
    if (op) return this.rights.has(op === "PROJECT_MEDIA" ? "project_media" : "all_files") ? `${op}: allow\n` : `No operations.\nDefault mode: ignore\n`;
    if (command === "settings get secure enabled_notification_listeners") {
      return this.rights.has("notifications") ? `com.example/.Other:${APP}/${APP}.notices.NoticeListener\n` : "null\n";
    }
    if (command === "svc power reboot") {
      this.restarts++;
      this.unplug();
      return "";
    }
    if (command.startsWith("content ")) return this.#content(command, stdin);
    if (command === `am broadcast -n ${APP}/.setup.FinishReceiver`) return this.#finish();
    return { stderr: `/system/bin/sh: ${command.split(" ")[0]}: inaccessible or not found`, exitCode: 127 };
  }

  #content(command: string, stdin?: Uint8Array): string | Partial<ShellResult> {
    const [, verb, , uri = ""] = command.split(" ");
    const prefix = `content://${APP}.setup/`;
    if (!this.installed || this.finished || !uri.startsWith(prefix)) {
      return { stderr: `Error while accessing provider:${APP}.setup\njava.lang.IllegalStateException: Could not find provider` };
    }
    const name = uri.slice(prefix.length);
    if (verb === "delete" && name === "files") {
      this.staged.clear();
      return "";
    }
    if (verb === "read" && name === "status") return `${JSON.stringify(this.#status())}\n`;
    if (verb === "write" && (name === "wallpaper" || isConfigFile(name))) {
      this.staged.set(name, stdin ?? new Uint8Array());
      return "";
    }
    return { stderr: "java.io.FileNotFoundException: unknown name" };
  }

  #status(): object {
    return {
      protocol: 1,
      version_name: this.options.version ?? "0.1.0",
      version_code: 1,
      device_owner: this.owner === APP,
      ...Object.fromEntries(Object.keys(RIGHTS).filter((right) => right !== "notifications").map((right) => [right, this.rights.has(right)])),
      finished: this.finished,
      files: Object.fromEntries([...this.staged].map(([name, bytes]) => {
        const problems = isConfigFile(name) ? checkFile(name, bytes) : [];
        return [name, { ok: !problems.length, problems }];
      })),
    };
  }

  #finish(): string {
    const answer = (code: number, data = "") =>
      `Broadcasting: Intent { flg=0x400000 cmp=${APP}/.setup.FinishReceiver }\n` +
      `Broadcast completed: result=${code}${data && `, data="${data}"`}\n`;
    if (!this.installed || this.finished) return answer(0);
    const files = new Map([...this.staged].filter((it): it is [ConfigFileName, Uint8Array] => isConfigFile(it[0])));
    const problems = checkPackage(files, this.staged.get("wallpaper") ?? null)
      .map((it) => ({ ...it, code: it.code === "missing_file" ? "missing_file" : "invalid_file" }));
    if (problems.length) return answer(2, JSON.stringify({ ok: false, problems }));
    this.finished = true;
    const missing = this.options.missingSwitches ?? [];
    return answer(1, JSON.stringify({ ok: true, ...(missing.length ? { missing_switches: missing } : {}) }));
  }
}

const isConfigFile = (name: string): name is ConfigFileName => (CONFIG_FILES as readonly string[]).includes(name);

/** Connects to a new simulated tablet each time, with its own serial number. */
export class FakeConnector implements TabletConnector, StationConnector {
  #count = 0;
  readonly #make: (count: number) => FakeTablet;
  readonly #delay: number;
  constructor(make: (count: number) => FakeTablet, delay = 0) {
    this.#make = make;
    this.#delay = delay;
  }
  async connect(onPhase: (phase: ConnectPhase) => void, signal: AbortSignal): Promise<Tablet | null> {
    for (const phase of ["choosing", "opening", "approval"] as const) {
      onPhase(phase);
      await pause(this.#delay);
      if (signal.aborted) return null;
    }
    return this.#make(++this.#count);
  }

  #report: ((tablet: Plugged) => void) | null = null;

  /** A new tablet every now and then, three in all. The next ones come through [request]. */
  async watch(onPlugged: (tablet: Plugged) => void): Promise<() => void> {
    this.#report = onPlugged;
    for (let i = 0; i < 3; i++) setTimeout(() => this.#report?.(this.plug(this.#make(++this.#count))), i * this.#delay * 6);
    return () => {
      this.#report = null;
    };
  }
  async request(): Promise<Plugged | null> {
    return this.plug(this.#make(++this.#count));
  }
  plug(tablet: FakeTablet): Plugged {
    return {
      key: tablet.info.serial, vendorId: 0x04e8,
      connect: async (signal) => {
        await pause(this.#delay * 3);
        if (signal.aborted) throw signal.reason;
        return tablet;
      },
    };
  }
}
