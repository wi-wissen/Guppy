/*
 * A real tablet: ADB over WebUSB with Tango (https://tango-adb.github.io/docs/).
 */
import {
  ADB_DEFAULT_AUTHENTICATORS, Adb, AdbDaemonTransport, AdbPublicKeyAuthenticator, type AdbAuthenticator,
  type AdbCredentialStore,
} from "@yume-chan/adb";
import AdbWebCredentialStore from "@yume-chan/adb-credential-web";
import { AdbDaemonWebUsbDevice, AdbDaemonWebUsbDeviceManager } from "@yume-chan/adb-daemon-webusb";
import { ReadableStream } from "@yume-chan/stream-extra";
import {
  type ConnectPhase, ConnectionError, type ShellOptions, type ShellResult, type Tablet, type TabletConnector,
  type TabletInfo, guarded, quote, readInfo,
} from "./tablet";

const COMMAND_TIMEOUT = 60_000;
const APPROVAL_TIMEOUT = 120_000;
const PUSH_CHUNK = 64 * 1024;

const pause = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

/** Turns what USB and ADB throw into a problem the page can explain. */
function connectionError(error: unknown): ConnectionError {
  if (error instanceof ConnectionError) return error;
  if (error instanceof AdbDaemonWebUsbDevice.DeviceBusyError) return new ConnectionError("busy", { cause: error });
  const name = error instanceof Error || error instanceof DOMException ? error.name : "";
  if (name === "SecurityError") return new ConnectionError("access", { cause: error });
  if (name === "NetworkError") return new ConnectionError("busy", { cause: error });
  if (name === "NotFoundError") return new ConnectionError("disconnected", { cause: error });
  return new ConnectionError("protocol", { cause: error });
}

class UsbTablet implements Tablet {
  info: TabletInfo = { serial: "", model: "", androidRelease: "", sdk: 0 };
  readonly disconnected: Promise<void>;
  readonly #adb: Adb;

  constructor(adb: Adb) {
    this.#adb = adb;
    this.disconnected = adb.disconnected.catch(() => undefined);
  }

  async #run<T>(work: Promise<T>, timeoutMs: number): Promise<T> {
    try {
      return await guarded(work, this.disconnected, timeoutMs);
    } catch (error) {
      if (error instanceof ConnectionError) throw error;
      // A pulled cable first breaks the stream, a moment later the connection ends.
      const gone = await Promise.race([this.disconnected.then(() => true), pause(500).then(() => false)]);
      throw gone ? new ConnectionError("disconnected", { cause: error }) : connectionError(error);
    }
  }

  async shell(args: readonly string[], options: ShellOptions = {}): Promise<ShellResult> {
    const protocol = this.#adb.subprocess.shellProtocol;
    if (!protocol) throw new ConnectionError("protocol");
    return this.#run((async () => {
      const command = args.map(quote);
      if (!options.stdin) return protocol.spawnWaitText(command);
      const process = await protocol.spawn(command);
      const output = Promise.all([collect(process.stdout), collect(process.stderr), process.exited]);
      const writer = process.stdin.getWriter();
      try {
        for (let at = 0; at < options.stdin.length; at += PUSH_CHUNK) {
          await writer.write(options.stdin.subarray(at, at + PUSH_CHUNK));
        }
        await writer.close();
      } catch {
        // The command ended before it read everything. Its output says why.
      }
      const [stdout, stderr, exitCode] = await output;
      return { stdout, stderr, exitCode };
    })(), options.timeoutMs ?? COMMAND_TIMEOUT);
  }

  async push(path: string, bytes: Uint8Array, onProgress: (part: number) => void): Promise<void> {
    await this.#run((async () => {
      const sync = await this.#adb.sync();
      try {
        let at = 0;
        await sync.write({
          filename: path,
          permission: 0o644,
          file: new ReadableStream<Uint8Array>({
            pull(controller) {
              onProgress(bytes.length ? at / bytes.length : 1);
              if (at >= bytes.length) return controller.close();
              controller.enqueue(bytes.subarray(at, at + PUSH_CHUNK));
              at += PUSH_CHUNK;
            },
          }),
        });
      } finally {
        await sync.dispose();
      }
    })(), 10 * 60_000);
  }

  async close(): Promise<void> {
    try {
      await guarded(Promise.resolve(this.#adb.close()), this.disconnected, 2_000);
    } catch {
      // Already gone.
    }
  }
}

async function collect(stream: ReadableStream<Uint8Array>): Promise<string> {
  const decoder = new TextDecoder();
  const reader = stream.getReader();
  let text = "";
  for (;;) {
    const { done, value } = await reader.read();
    if (done) return text + decoder.decode();
    text += decoder.decode(value, { stream: true });
  }
}

export class WebUsbConnector implements TabletConnector {
  readonly #manager: AdbDaemonWebUsbDeviceManager;
  readonly #credentials: AdbCredentialStore;

  constructor(usb: USB, credentials: AdbCredentialStore = new AdbWebCredentialStore("Guppy")) {
    this.#manager = new AdbDaemonWebUsbDeviceManager(usb);
    this.#credentials = credentials;
  }

  async connect(onPhase: (phase: ConnectPhase) => void, signal: AbortSignal): Promise<Tablet | null> {
    onPhase("choosing");
    let device: AdbDaemonWebUsbDevice | undefined;
    try {
      device = await this.#manager.requestDevice();
      if (!device) return null;
      onPhase("opening");
      const connection = await device.connect();
      // The public key goes out only when the tablet does not know this browser
      // yet: then it asks the person to allow USB debugging.
      const askPerson: AdbAuthenticator = async function* (store, nextRequest) {
        for await (const packet of AdbPublicKeyAuthenticator(store, nextRequest)) {
          onPhase("approval");
          yield packet;
        }
      };
      const authentication = AdbDaemonTransport.authenticate({
        serial: device.serial,
        connection,
        credentialStore: this.#credentials,
        authenticators: ADB_DEFAULT_AUTHENTICATORS.map((it) => (it === AdbPublicKeyAuthenticator ? askPerson : it)),
      });
      const never = new Promise<void>(() => undefined);
      const transport = await guarded(authentication, never, APPROVAL_TIMEOUT, signal);
      const tablet = new UsbTablet(new Adb(transport));
      tablet.info = await readInfo((args) => tablet.shell(args), device.serial);
      return tablet;
    } catch (error) {
      // Lets go of the USB interface, so that the next try can take it.
      await device?.raw.close().catch(() => undefined);
      if (signal.aborted) return null;
      const problem = connectionError(error);
      throw problem.problem === "timeout" ? new ConnectionError("approvalTimeout") : problem;
    }
  }
}
