/*
 * The station: every tablet that is plugged in gets set up, several at the same time (docs/SETUP-PROTOCOL.md, "Station").
 * Each has its own connection and its own run; what happens to one stops no other. Free of any framework, like run.ts.
 */
import type { DeviceIdentity } from "../config/package";
import { ConnectionError, type ConnectionProblem, type Plugged, type StationConnector, type Tablet } from "../tablet/tablet";
import type { StepFailure } from "./failure";
import { setUpTablet } from "./rights";
import { type SetupInput, SetupRun, type StepEvent, type StepName, STEPS } from "./run";

export type RowState =
  /** Android asks the person at the tablet. */
  | "approval"
  /** It is allowed, but the page has no name to give. */
  | "name"
  | "running" | "done"
  /** Has been set up before: left alone. */
  | "old"
  /** The cable is out in the middle. It goes on when the tablet comes back. */
  | "gone"
  | "failed";

export interface StationRow {
  key: string;
  model: string;
  serial: string;
  vendorId: number;
  identity: DeviceIdentity | null;
  state: RowState;
  step: StepName | null;
  /** How far it is, 0 to 1. */
  progress: number;
  version: string;
  missingSwitches: string[];
  failure: StepFailure | null;
  connection: ConnectionProblem | null;
}

export interface StationHost {
  /** The name for the next tablet, which is given out with this. Null: none is typed, or it is taken. */
  takeName(): DeviceIdentity | null;
  /** What goes on a tablet with this name. */
  input(identity: DeviceIdentity): Promise<SetupInput>;
  /** Every change of a row. */
  changed(rows: readonly StationRow[]): void;
  done(row: StationRow): void;
}

/** What belongs to a row and is nobody else's business. */
interface Work {
  plugged: Plugged;
  tablet: Tablet | null;
  run: SetupRun | null;
  busy: boolean;
}

export class Station {
  #rows: StationRow[] = [];
  readonly #work = new Map<string, Work>();
  readonly #connector: StationConnector;
  readonly #host: StationHost;
  readonly #stop = new AbortController();
  #unwatch: (() => void) | null = null;
  readonly #accountPause: number | undefined;

  constructor(connector: StationConnector, host: StationHost, accountPause?: number) {
    this.#connector = connector;
    this.#host = host;
    this.#accountPause = accountPause;
  }

  get rows(): readonly StationRow[] {
    return this.#rows;
  }
  /** A tablet is being worked on: the page must not go away now. */
  get isBusy(): boolean {
    return this.#rows.some((it) => it.state === "running");
  }

  async start(): Promise<void> {
    const unwatch = await this.#connector.watch((plugged) => void this.#plugIn(plugged));
    if (this.#stop.signal.aborted) unwatch();
    else this.#unwatch = unwatch;
  }

  /** No more tablets. Those that are running go on. */
  stop(): void {
    this.#stop.abort();
    this.#unwatch?.();
    for (const { tablet, busy } of this.#work.values()) if (!busy) void tablet?.close();
  }

  /** The browser's window for a tablet it may not see yet. Needs the click of a person. */
  async add(): Promise<void> {
    const plugged = await this.#connector.request();
    if (plugged) await this.#plugIn(plugged);
  }

  /** There is a name again. */
  async named(): Promise<void> {
    await Promise.all(this.#rows.filter((it) => it.state === "name").map((it) => this.#begin(it.key)));
  }

  async retry(key: string): Promise<void> {
    const work = this.#work.get(key);
    if (!work || work.busy) return;
    if (work.tablet) await this.#begin(key);
    else await this.#connect(key);
  }

  /** The row goes. Returns the name that is free again. */
  giveUp(key: string): DeviceIdentity | null {
    const work = this.#work.get(key);
    const row = this.#rows.find((it) => it.key === key);
    if (!row || work?.busy) return null;
    void work?.tablet?.close();
    this.#work.delete(key);
    this.#rows = this.#rows.filter((it) => it !== row);
    this.#host.changed(this.#rows);
    return row.state === "done" || row.state === "old" ? null : row.identity;
  }

  #change(key: string, change: Partial<StationRow>): StationRow {
    this.#rows = this.#rows.map((it) => (it.key === key ? { ...it, ...change } : it));
    this.#host.changed(this.#rows);
    return this.#rows.find((it) => it.key === key)!;
  }

  async #plugIn(plugged: Plugged): Promise<void> {
    if (this.#stop.signal.aborted) return;
    const { key } = plugged;
    const work = this.#work.get(key);
    const state = this.#rows.find((it) => it.key === key)?.state;
    // After the finish a tablet restarts and may show up once more.
    if (work?.busy || state === "done") return;
    if (work) work.plugged = plugged;
    else {
      this.#work.set(key, { plugged, tablet: null, run: null, busy: false });
      this.#rows = [...this.#rows, {
        key, model: "", serial: key, vendorId: plugged.vendorId, identity: null, state: "approval", step: null, progress: 0, version: "", missingSwitches: [], failure: null, connection: null,
      }];
    }
    await this.#connect(key);
  }

  async #connect(key: string): Promise<void> {
    const work = this.#work.get(key)!;
    if (work.busy) return;
    work.busy = true;
    this.#change(key, { state: "approval", failure: null, connection: null });
    try {
      const tablet = await work.plugged.connect(this.#stop.signal);
      if (this.#stop.signal.aborted) return void tablet.close();
      work.tablet = tablet;
      this.#change(key, { model: tablet.info.model, serial: tablet.info.serial });
      void tablet.disconnected.then(() => {
        if (work.tablet !== tablet) return;
        work.tablet = null;
        const state = this.#rows.find((it) => it.key === key)?.state;
        if (state === "name" || state === "failed") this.#change(key, { state: "gone" });
      });
      // What cannot be read here shows up in the first step.
      if (!work.run && (await setUpTablet(tablet).catch(() => null))) {
        this.#change(key, { state: "old" });
        work.tablet = null;
        void tablet.close();
        return;
      }
    } catch (error) {
      if (this.#stop.signal.aborted) return;
      const problem = error instanceof ConnectionError ? error.problem : "protocol";
      this.#change(key, problem === "disconnected" ? { state: "gone" } : { state: "failed", connection: problem });
      return;
    } finally {
      work.busy = false;
    }
    await this.#begin(key);
  }

  async #begin(key: string): Promise<void> {
    const work = this.#work.get(key)!;
    if (work.busy || !work.tablet) return;
    const tablet = work.tablet;
    // The name is given out here, before anything waits: so the first that is allowed gets the first.
    const identity = this.#rows.find((it) => it.key === key)!.identity ?? this.#host.takeName();
    if (!identity) return void this.#change(key, { state: "name" });
    work.busy = true;
    this.#change(key, { identity, state: "running", failure: null });
    try {
      if (!work.run?.reconnect(tablet)) {
        work.run = new SetupRun(tablet, await this.#host.input(identity), (event) => this.#onStep(key, event), this.#accountPause);
      }
      if (await work.run.run()) {
        const { version, missingSwitches } = work.run;
        work.tablet = null;
        this.#host.done(this.#change(key, { state: "done", step: null, progress: 1, version, missingSwitches }));
        void tablet.close();
      }
    } catch {
      this.#change(key, { state: "failed", connection: "protocol" });
    } finally {
      work.busy = false;
    }
  }

  #onStep(key: string, { step, progress, state, failure }: StepEvent): void {
    const at = STEPS.indexOf(step);
    this.#change(key, {
      step, progress: (at + (state === "done" ? 1 : progress ?? 0)) / STEPS.length,
      ...(failure ? { failure, state: failure.code === "disconnected" ? "gone" as const : "failed" as const } : {}),
    });
  }
}
