/* Connects to a tablet over WebUSB. */
import type { AdbCredentialStore } from "@yume-chan/adb";
import AdbWebCredentialStore from "@yume-chan/adb-credential-web";
import { AdbDaemonWebUsbDevice, AdbDaemonWebUsbDeviceManager } from "@yume-chan/adb-daemon-webusb";
import { connectionError, openTablet } from "./adb";
import { type ConnectPhase, ConnectionError, type Tablet, type TabletConnector } from "./tablet";

export class WebUsbConnector implements TabletConnector {
  readonly #manager: AdbDaemonWebUsbDeviceManager;
  readonly #credentials: AdbCredentialStore;

  /** The key of this browser stays in its database, so that a tablet asks only once. */
  constructor(usb: USB, credentials: AdbCredentialStore = new AdbWebCredentialStore("Guppy")) {
    this.#manager = new AdbDaemonWebUsbDeviceManager(usb);
    this.#credentials = credentials;
  }

  async connect(onPhase: (phase: ConnectPhase) => void, signal: AbortSignal): Promise<Tablet | null> {
    onPhase("choosing");
    let device: AdbDaemonWebUsbDevice | undefined;
    try {
      device = await this.#manager.requestDevice();
      if (!device || signal.aborted) return null;
      onPhase("opening");
      const connection = await device.connect();
      return await openTablet(device.serial, connection, this.#credentials, () => onPhase("approval"), signal);
    } catch (error) {
      // Lets go of the USB interface, so that the next try can take it.
      await device?.raw.close().catch(() => undefined);
      if (signal.aborted) return null;
      if (error instanceof AdbDaemonWebUsbDevice.DeviceBusyError) throw new ConnectionError("busy", { cause: error });
      const problem = connectionError(error);
      throw problem.problem === "timeout" ? new ConnectionError("approvalTimeout") : problem;
    }
  }
}
