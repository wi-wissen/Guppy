/*
 * What the installer needs from a tablet. The real one speaks ADB over WebUSB
 * (webusb.ts), the fake one (fake.ts) answers like Android for tests and the demo.
 */

export interface ShellResult {
  stdout: string;
  stderr: string;
  exitCode: number;
}

export interface ShellOptions {
  /** Sent on standard input, then closed. */
  stdin?: Uint8Array;
  timeoutMs?: number;
}

export interface TabletInfo {
  serial: string;
  model: string;
  androidRelease: string;
  sdk: number;
}

export interface Tablet {
  readonly info: TabletInfo;
  /** Resolves when the cable is out or the tablet ends the connection. */
  readonly disconnected: Promise<void>;
  /** Runs a command. Each argument is quoted, so it cannot turn into shell code. */
  shell(args: readonly string[], options?: ShellOptions): Promise<ShellResult>;
  /** Writes a file, reports the part written so far (0 to 1). */
  push(path: string, bytes: Uint8Array, onProgress: (part: number) => void): Promise<void>;
  close(): Promise<void>;
}

export type ConnectPhase = "choosing" | "opening" | "approval";

export interface TabletConnector {
  /** Asks for a tablet and connects. Null: the person chose none. */
  connect(onPhase: (phase: ConnectPhase) => void, signal: AbortSignal): Promise<Tablet | null>;
}

/** A tablet on the cable that nobody has connected to yet. */
export interface Plugged {
  /** The same for the same tablet: its serial number, if USB tells it. */
  readonly key: string;
  /** The maker's number at USB, for the browser's policy. */
  readonly vendorId: number;
  /** Waits until the person has allowed it on the tablet. */
  connect(signal: AbortSignal): Promise<Tablet>;
}

/** For the station: tablets come by themselves, if the browser may see them. */
export interface StationConnector {
  /** Reports those that are there already, and every new one. Returns how to stop it. */
  watch(onPlugged: (tablet: Plugged) => void): Promise<() => void>;
  /** The browser's window. Null: the person chose none, or [watch] reports it. */
  request(): Promise<Plugged | null>;
}

export type ConnectionProblem =
  | "disconnected" | "timeout" | "busy" | "access" | "approvalTimeout" | "protocol";

/** A problem of the connection itself, not of a command. */
export class ConnectionError extends Error {
  readonly problem: ConnectionProblem;
  constructor(problem: ConnectionProblem, options?: ErrorOptions) {
    super(problem, options);
    this.problem = problem;
  }
}

/** Quotes one argument for the Android shell. */
export function quote(argument: string): string {
  return /^[A-Za-z0-9_./:=-]+$/.test(argument) ? argument : `'${argument.replaceAll("'", "'\\''")}'`;
}

type Shell = Tablet["shell"];

/** Model, Android version and serial number, from the system properties. */
export async function readInfo(shell: Shell, usbSerial: string): Promise<TabletInfo> {
  const property = async (name: string) => (await shell(["getprop", name])).stdout.trim();
  const model = await property("ro.product.model");
  const maker = await property("ro.product.manufacturer");
  const known = !maker || model.toLowerCase().startsWith(maker.toLowerCase());
  return {
    serial: usbSerial || (await property("ro.serialno")),
    model: known ? model : `${maker[0]!.toUpperCase()}${maker.slice(1)} ${model}`,
    androidRelease: await property("ro.build.version.release"),
    sdk: Number.parseInt(await property("ro.build.version.sdk"), 10) || 0,
  };
}

/** Ends a wait when the cable is out, the time is over or the person cancels. */
export async function guarded<T>(
  work: Promise<T>, disconnected: Promise<void>, timeoutMs: number, signal?: AbortSignal,
): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  let onAbort: (() => void) | undefined;
  try {
    return await Promise.race([
      work,
      disconnected.then(() => Promise.reject(new ConnectionError("disconnected"))),
      new Promise<never>((_, reject) => {
        timer = setTimeout(() => reject(new ConnectionError("timeout")), timeoutMs);
        onAbort = () => reject(signal!.reason);
        signal?.addEventListener("abort", onAbort);
      }),
    ]);
  } finally {
    clearTimeout(timer);
    if (onAbort) signal?.removeEventListener("abort", onAbort);
  }
}
