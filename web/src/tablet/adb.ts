/*
 * A real tablet: ADB with Tango (https://tango-adb.github.io/docs/) over any connection to the ADB daemon.
 * The page connects over WebUSB (webusb.ts), the test with an emulator over TCP.
 */
import {
  ADB_DEFAULT_AUTHENTICATORS, Adb, AdbDaemonTransport, AdbPublicKeyAuthenticator, type AdbAuthenticator,
  type AdbCredentialStore,
} from "@yume-chan/adb";
import { ReadableStream } from "@yume-chan/stream-extra";
import {
  ConnectionError, type ShellOptions, type ShellResult, type Tablet, type TabletInfo, guarded, quote, readInfo,
} from "./tablet";

const COMMAND_TIMEOUT = 60_000;
const APPROVAL_TIMEOUT = 120_000;
const PUSH_CHUNK = 64 * 1024;

const pause = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

/** Turns what USB and ADB throw into a problem the page can explain. */
export function connectionError(error: unknown): ConnectionError {
  if (error instanceof ConnectionError) return error;
  const name = error instanceof Error || error instanceof DOMException ? error.name : "";
  if (name === "SecurityError") return new ConnectionError("access", { cause: error });
  if (name === "NetworkError") return new ConnectionError("busy", { cause: error });
  if (name === "NotFoundError") return new ConnectionError("disconnected", { cause: error });
  return new ConnectionError("protocol", { cause: error });
}

class AdbTablet implements Tablet {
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
              onProgress(bytes.length ? Math.min(at / bytes.length, 1) : 1);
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

export type AdbConnection = Parameters<typeof AdbDaemonTransport.authenticate>[0]["connection"];

/** Signs in to the ADB daemon. [onApproval] runs when the person has to allow it on the tablet. */
export async function openTablet(
  serial: string, connection: AdbConnection, credentialStore: AdbCredentialStore, onApproval: () => void,
  signal: AbortSignal,
): Promise<Tablet> {
  // The public key goes out only when the tablet does not know this browser yet: then it asks the person
  // to allow USB debugging.
  const askPerson: AdbAuthenticator = async function* (store, nextRequest) {
    for await (const packet of AdbPublicKeyAuthenticator(store, nextRequest)) {
      onApproval();
      yield packet;
    }
  };
  const authentication = AdbDaemonTransport.authenticate({
    serial,
    connection,
    credentialStore,
    authenticators: ADB_DEFAULT_AUTHENTICATORS.map((it) => (it === AdbPublicKeyAuthenticator ? askPerson : it)),
  });
  const never = new Promise<void>(() => undefined);
  const transport = await guarded(authentication, never, APPROVAL_TIMEOUT, signal);
  const tablet = new AdbTablet(new Adb(transport));
  tablet.info = await readInfo((args) => tablet.shell(args), serial);
  return tablet;
}
