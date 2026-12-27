/*
 * The steps that turn a tablet into a Guppy tablet (docs/SETUP-PROTOCOL.md). Free of any framework: the
 * page only shows what happens here. Each step checks its own result; a retry starts at the failed step
 * and accepts what is already done.
 */
import type { ConfigFileName } from "../config/checks";
import {
  allOutput, APP, type AppProblem, isAccountDump, parseAccounts, parseBroadcast, parseInstall, parseOwners,
  parsePolicyDump, parseSetOwner, parseStatus, parseUsers, type Owner, type SetupStatus,
} from "../tablet/parse";
import { ConnectionError, type Tablet } from "../tablet/tablet";

export const STEPS = ["check", "install", "owner", "rights", "config", "finish"] as const;
export type StepName = (typeof STEPS)[number];
export type StepState = "waiting" | "running" | "done" | "failed";

export const MIN_SDK = 30;
const PROTOCOL = 1;
const REMOTE_APK = "/data/local/tmp/guppy.apk";
const SETUP = `content://${APP}.setup`;
/** Reads the notifications of the apps a school allows. */
const NOTICES = `${APP}/.notices.NoticeListener`;
const LONG = 5 * 60_000;
const ACCOUNT_TRIES = 10;
const ACCOUNT_PAUSE = 3_000;

export type FailureCode =
  // the connection
  | "disconnected" | "timeout" | "connection" | "otherTablet"
  // check
  | "oldAndroid" | "accounts" | "users" | "hasOwner" | "unreadable"
  // install
  | "installSignature" | "installDowngrade" | "installStorage" | "installBlocked" | "installDamaged" | "installOther"
  // owner
  | "ownerProvisioned" | "ownerPermission" | "ownerOther"
  // rights, config, finish
  | "rights" | "noAnswer" | "protocol" | "refusedFiles" | "leftoverFiles" | "notStored" | "alreadyFinished" | "refused"
  | "internal";

export class StepFailure extends Error {
  readonly code: FailureCode;
  /** Text of the tablet for a report. Never holds account names or anything of the configuration. */
  readonly output: string;
  /** What the app says about the files. */
  readonly problems: AppProblem[];
  constructor(code: FailureCode, output = "", problems: AppProblem[] = []) {
    super(code);
    this.code = code;
    this.output = output.slice(0, 2000);
    this.problems = problems;
  }
}

export interface SetupInput {
  apk: Uint8Array;
  /** What goes to the tablet, already checked. */
  files: ReadonlyMap<ConfigFileName, Uint8Array>;
  wallpaper: Uint8Array | null;
}

export interface StepEvent {
  step: StepName;
  state: StepState;
  /** 0 to 1 while the app is copied, otherwise null. */
  progress: number | null;
  failure: StepFailure | null;
}

export class SetupRun {
  /** The app's version as the tablet reports it, known after the step "rights". */
  version = "";
  /** What a person still has to switch on, on the tablet itself. Known after the last step; until then it is not done. */
  missingSwitches: string[] = [];
  readonly serial: string;
  #next = 0;
  #running = false;
  #tablet: Tablet;
  readonly #input: SetupInput;
  readonly #onStep: (event: StepEvent) => void;
  readonly #accountPause: number;

  constructor(tablet: Tablet, input: SetupInput, onStep: (event: StepEvent) => void, accountPause = ACCOUNT_PAUSE) {
    this.#tablet = tablet;
    this.serial = tablet.info.serial;
    this.#input = input;
    this.#onStep = onStep;
    this.#accountPause = accountPause;
  }

  get finished(): boolean {
    return this.#next >= STEPS.length;
  }

  /** After a lost connection. False: this is another tablet, for which a new run is needed. */
  reconnect(tablet: Tablet): boolean {
    if (tablet.info.serial !== this.serial) return false;
    this.#tablet = tablet;
    return true;
  }

  /** Runs from the first step that is not done. True: nothing is left to do over the cable. */
  async run(): Promise<boolean> {
    if (this.#running) return false;
    this.#running = true;
    try {
      while (this.#next < STEPS.length) {
        const step = STEPS[this.#next]!;
        const report = (state: StepState, progress: number | null = null, failure: StepFailure | null = null) =>
          this.#onStep({ step, state, progress, failure });
        report("running");
        try {
          await this.#steps[step]((progress) => report("running", progress));
        } catch (error) {
          report("failed", null, failureOf(error));
          return false;
        }
        this.#next++;
        report("done");
      }
      return true;
    } finally {
      this.#running = false;
    }
  }

  readonly #steps: Record<StepName, (progress: (part: number) => void) => Promise<void>> = {
    check: async () => {
      if (this.#tablet.info.sdk < MIN_SDK) throw new StepFailure("oldAndroid", this.#tablet.info.androidRelease);
      const accounts = allOutput(await this.#tablet.shell(["dumpsys", "account"]));
      if (!isAccountDump(accounts)) throw new StepFailure("unreadable", "dumpsys account");
      const users = allOutput(await this.#tablet.shell(["pm", "list", "users"]));
      const owners = await this.#owners();
      if (owners.some((owner) => owner.packageName !== APP)) {
        throw new StepFailure("hasOwner", owners.map((owner) => owner.packageName).join("\n"));
      }
      // A second try: the app already owns the tablet and has blocked new accounts and users.
      if (owners.some((owner) => owner.deviceOwner)) return;
      const types = parseAccounts(accounts);
      if (types.length) throw new StepFailure("accounts", [...new Set(types)].filter(Boolean).join("\n"));
      const count = parseUsers(users).length;
      if (!count) throw new StepFailure("unreadable", users);
      if (count > 1) throw new StepFailure("users", String(count));
    },

    install: async (progress) => {
      await this.#tablet.push(REMOTE_APK, this.#input.apk, progress);
      try {
        const refused = parseInstall(await this.#tablet.shell(["pm", "install", "-r", REMOTE_APK], { timeoutMs: LONG }));
        if (refused) {
          const codes = {
            signature: "installSignature", downgrade: "installDowngrade", storage: "installStorage",
            oldAndroid: "oldAndroid", blocked: "installBlocked", damaged: "installDamaged", other: "installOther",
          } as const;
          throw new StepFailure(codes[refused.refusal], refused.code);
        }
      } finally {
        await this.#tablet.shell(["rm", "-f", REMOTE_APK]).catch(() => undefined);
      }
    },

    owner: async () => {
      if ((await this.#owners()).some((owner) => owner.deviceOwner && owner.packageName === APP)) return;
      const setOwner = () => this.#tablet.shell(["dpm", "set-device-owner", `${APP}/.admin.AdminReceiver`]);
      let result = await setOwner();
      // Right after a start Android 16 says there are accounts although there are none, until it has
      // looked (seen on an emulator for about eight seconds). The first step found none, so wait.
      for (let i = 1; i < ACCOUNT_TRIES && parseSetOwner(result) === "accounts"; i++) {
        await new Promise((resolve) => setTimeout(resolve, this.#accountPause));
        result = await setOwner();
      }
      const refusal = parseSetOwner(result);
      if (!refusal) return;
      const codes = {
        accounts: "accounts", users: "users", hasOwner: "hasOwner", provisioned: "ownerProvisioned",
        permission: "ownerPermission", unknownAdmin: "ownerOther", other: "ownerOther",
      } as const;
      throw new StepFailure(codes[refusal], allOutput(result));
    },

    rights: async () => {
      const outputs: string[] = [];
      for (const command of [
        ["cmd", "appops", "set", APP, "PROJECT_MEDIA", "allow"],
        ["cmd", "appops", "set", APP, "MANAGE_EXTERNAL_STORAGE", "allow"],
        ["pm", "grant", APP, "android.permission.WRITE_SECURE_SETTINGS"],
      ]) outputs.push(allOutput(await this.#tablet.shell(command)));
      // The setup goes on without it: the app itself says at the finish what is still missing.
      await this.#tablet.shell(["cmd", "notification", "allow_listener", NOTICES]);
      const status = await this.#status();
      this.version = status.versionName;
      const missing = Object.entries({
        "device owner": status.deviceOwner, PROJECT_MEDIA: status.projectMedia,
        MANAGE_EXTERNAL_STORAGE: status.allFiles, WRITE_SECURE_SETTINGS: status.secureSettings,
      }).filter(([, granted]) => !granted).map(([name]) => name);
      if (missing.length) throw new StepFailure("rights", [...missing, ...outputs].filter(Boolean).join("\n"));
    },

    config: async () => {
      const files = new Map<string, Uint8Array>(this.#input.files);
      if (this.#input.wallpaper) files.set("wallpaper", this.#input.wallpaper);
      await this.#tablet.shell(["content", "delete", "--uri", `${SETUP}/files`]);
      for (const [name, stdin] of files) {
        await this.#tablet.shell(["content", "write", "--uri", `${SETUP}/${name}`], { stdin, timeoutMs: LONG });
      }
      const staged = (await this.#status()).files;
      const problems = [...staged].flatMap(([file, state]) => state.problems.map((it) => ({ ...it, file })));
      const missing = [...files.keys()].filter((name) => !staged.has(name));
      const refused = [...staged].filter(([, state]) => !state.ok).map(([name]) => name);
      const leftover = [...staged.keys()].filter((name) => !files.has(name));
      if (missing.length) throw new StepFailure("notStored", missing.join("\n"));
      if (leftover.length) throw new StepFailure("leftoverFiles", leftover.join("\n"));
      if (refused.length) throw new StepFailure("refusedFiles", refused.join("\n"), problems);
    },

    finish: async () => {
      const output = allOutput(await this.#tablet.shell(["am", "broadcast", "-n", `${APP}/.setup.FinishReceiver`], { timeoutMs: LONG }));
      const { code, problems, missingSwitches } = parseBroadcast(output);
      if (code === 1) {
        this.missingSwitches = missingSwitches;
        return;
      }
      if (code === 2) throw new StepFailure("refused", problems.map((it) => it.code).join("\n"), problems);
      throw new StepFailure(code === 0 ? "alreadyFinished" : "noAnswer", output);
    },
  };

  async #owners(): Promise<Owner[]> {
    const owners = parseOwners(allOutput(await this.#tablet.shell(["dpm", "list-owners"])));
    return owners ?? parsePolicyDump(allOutput(await this.#tablet.shell(["dumpsys", "device_policy"])));
  }

  async #status(): Promise<SetupStatus> {
    const output = allOutput(await this.#tablet.shell(["content", "read", "--uri", `${SETUP}/status`]));
    const status = parseStatus(output);
    if (!status) throw new StepFailure("noAnswer", output);
    if (status.protocol !== PROTOCOL) throw new StepFailure("protocol", String(status.protocol));
    if (status.finished) throw new StepFailure("alreadyFinished");
    return status;
  }
}

/** The failure behind whatever was thrown. */
export function failureOf(error: unknown): StepFailure {
  if (error instanceof StepFailure) return error;
  if (error instanceof ConnectionError) {
    return new StepFailure(error.problem === "disconnected" || error.problem === "timeout" ? error.problem : "connection");
  }
  return new StepFailure("internal", error instanceof Error ? error.name : "");
}
