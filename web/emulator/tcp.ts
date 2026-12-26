/* Connects to the ADB daemon of an emulator over TCP, in place of WebUSB. */
import { readFile } from "node:fs/promises";
import { connect } from "node:net";
import { homedir } from "node:os";
import { Duplex } from "node:stream";
import { AdbPacket, AdbPacketSerializeStream, type AdbCredentialStore } from "@yume-chan/adb";
import {
  Consumable, type ReadableStream, StructDeserializeStream, type WritableStream,
} from "@yume-chan/stream-extra";
import { type AdbConnection, openTablet } from "../src/tablet/adb";
import type { Tablet } from "../src/tablet/tablet";

/** The key the ADB tools of this computer use: the emulator trusts it already. */
const credentials: AdbCredentialStore = {
  generateKey: () => Promise.reject(new Error("the emulator does not trust the key of this computer")),
  async *iterateKeys() {
    const pem = await readFile(`${homedir()}/.android/adbkey`, "utf8");
    yield { buffer: new Uint8Array(Buffer.from(pem.replace(/-----[^-]+-----|\s/g, ""), "base64")) };
  },
};

export async function openEmulator(port = 5555): Promise<Tablet> {
  const socket = connect({ host: "127.0.0.1", port });
  await new Promise((resolve, reject) => socket.once("connect", resolve).once("error", reject));
  const { readable, writable } = Duplex.toWeb(socket) as unknown as {
    readable: ReadableStream<Uint8Array>; writable: WritableStream<Uint8Array>;
  };
  const packets = new AdbPacketSerializeStream();
  void packets.readable.pipeTo(new Consumable.WritableStream({
    start: () => undefined,
    write: async (chunk: Uint8Array) => {
      const writer = writable.getWriter();
      // The serializer uses its header buffer again.
      await writer.write(chunk.slice());
      writer.releaseLock();
    },
    close: () => writable.close(),
  })).catch(() => socket.destroy());
  const connection: AdbConnection = {
    readable: readable.pipeThrough(new StructDeserializeStream(AdbPacket)),
    writable: packets.writable,
  };
  return openTablet(`127.0.0.1:${port}`, connection, credentials, () => undefined, new AbortController().signal);
}
