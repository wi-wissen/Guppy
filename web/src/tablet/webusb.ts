/* Connects to a tablet over WebUSB. */
import type { AdbCredentialStore } from "@yume-chan/adb";
import AdbWebCredentialStore from "@yume-chan/adb-credential-web";
import { AdbDaemonWebUsbDevice, AdbDaemonWebUsbDeviceManager } from "@yume-chan/adb-daemon-webusb";
import { connectionError, openTablet } from "./adb";
import { type ConnectPhase, ConnectionError, type Plugged, type StationConnector, type Tablet, type TabletConnector } from "./tablet";

export class WebUsbConnector implements TabletConnector, StationConnector {
  readonly #manager: AdbDaemonWebUsbDeviceManager;
  readonly #credentials: AdbCredentialStore;
  /** Tablets that tell USB no serial number. */
  readonly #nameless = new WeakMap<USBDevice, string>();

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
    } catch (error) {
      throw connectionError(error);
    }
    try {
      return await this.#open(device, () => onPhase("approval"), signal, () => onPhase("opening"));
    } catch (error) {
      if (signal.aborted) return null;
      throw error;
    }
  }

  async watch(onPlugged: (tablet: Plugged) => void): Promise<() => void> {
    const observer = await this.#manager.trackDevices();
    const report = (devices: readonly AdbDaemonWebUsbDevice[]) => devices.forEach((it) => onPlugged(this.#plugged(it)));
    observer.onDeviceAdd(report);
    report(observer.current);
    return () => observer.stop();
  }

  async request(): Promise<Plugged | null> {
    try {
      const device = await this.#manager.requestDevice();
      // A new one is reported by the observer as well. The station knows it by its key.
      return device ? this.#plugged(device) : null;
    } catch (error) {
      throw connectionError(error);
    }
  }

  #plugged(device: AdbDaemonWebUsbDevice): Plugged {
    let key = device.serial;
    if (!key) {
      key = this.#nameless.get(device.raw) ?? `usb-${crypto.randomUUID()}`;
      this.#nameless.set(device.raw, key);
    }
    return { key, vendorId: device.raw.vendorId, connect: (signal) => this.#open(device, () => undefined, signal) };
  }

  async #open(device: AdbDaemonWebUsbDevice, onApproval: () => void, signal: AbortSignal, onOpening?: () => void): Promise<Tablet> {
    try {
      onOpening?.();
      const connection = await device.connect();
      return await openTablet(device.serial, connection, this.#credentials, onApproval, signal);
    } catch (error) {
      // Lets go of the USB interface, so that the next try can take it.
      await device.raw.close().catch(() => undefined);
      if (error instanceof AdbDaemonWebUsbDevice.DeviceBusyError) throw new ConnectionError("busy", { cause: error });
      const problem = connectionError(error);
      throw problem.problem === "timeout" ? new ConnectionError("approvalTimeout") : problem;
    }
  }
}
