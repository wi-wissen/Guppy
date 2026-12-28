/* A small ZIP reader and writer for the files of a school. */
import type { InputFile } from "./package";

const MAX_ENTRY = 20 * 1024 * 1024;
const MAX_ENTRIES = 100;

/** The files of a ZIP without their folders, or null if it cannot be read. */
export async function readZip(bytes: Uint8Array): Promise<InputFile[] | null> {
  try {
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.length);
    let end = bytes.length - 22;
    while (end >= 0 && view.getUint32(end, true) !== 0x06054b50) end--;
    if (end < 0) return null;
    const count = Math.min(view.getUint16(end + 10, true), MAX_ENTRIES);
    let at = view.getUint32(end + 16, true);
    const files: InputFile[] = [];
    for (let i = 0; i < count; i++) {
      if (view.getUint32(at, true) !== 0x02014b50) return null;
      const encrypted = view.getUint16(at + 8, true) & 1;
      const method = view.getUint16(at + 10, true);
      const packed = view.getUint32(at + 20, true);
      const nameLength = view.getUint16(at + 28, true);
      const start = view.getUint32(at + 42, true);
      const path = new TextDecoder().decode(bytes.subarray(at + 46, at + 46 + nameLength));
      at += 46 + nameLength + view.getUint16(at + 30, true) + view.getUint16(at + 32, true);
      const name = path.split("/").at(-1)!;
      if (!name || name.startsWith(".") || path.startsWith("__MACOSX/")) continue;
      if (encrypted || (method !== 0 && method !== 8)) return null;
      const from = start + 30 + view.getUint16(start + 26, true) + view.getUint16(start + 28, true);
      const body = bytes.slice(from, from + packed);
      files.push({ name, bytes: method === 0 ? body : await inflate(body) });
    }
    return files;
  } catch {
    return null;
  }
}

async function inflate(body: Uint8Array<ArrayBuffer>): Promise<Uint8Array> {
  const reader = new Blob([body]).stream().pipeThrough(new DecompressionStream("deflate-raw")).getReader();
  const chunks: Uint8Array[] = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.length;
    // One byte over the limit is enough for the size check to refuse the file.
    if (size > MAX_ENTRY) {
      await reader.cancel();
      return new Uint8Array(MAX_ENTRY + 1);
    }
    chunks.push(value);
  }
  const out = new Uint8Array(size);
  let at = 0;
  for (const chunk of chunks) {
    out.set(chunk, at);
    at += chunk.length;
  }
  return out;
}

const CRC_TABLE = Uint32Array.from({ length: 256 }, (_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  return c;
});
const crc32 = (bytes: Uint8Array): number => (bytes.reduce((c, byte) => CRC_TABLE[(c ^ byte) & 0xff]! ^ (c >>> 8), 0xffffffff) ^ 0xffffffff) >>> 0;

/** A ZIP of these files, not compressed: they are small. */
export function writeZip(files: readonly InputFile[], date: Date): Uint8Array<ArrayBuffer> {
  const time = (date.getHours() << 11) | (date.getMinutes() << 5) | (date.getSeconds() >> 1);
  const day = ((date.getFullYear() - 1980) << 9) | ((date.getMonth() + 1) << 5) | date.getDate();
  const parts: Uint8Array[] = [];
  const directory: Uint8Array[] = [];
  let offset = 0;
  for (const { name, bytes } of files) {
    const title = new TextEncoder().encode(name);
    // Version 2.0, names in UTF-8, stored, date, sum, twice the size: the same in the entry and in the directory.
    const common = (at: number, view: DataView) => {
      view.setUint16(at, 20, true);
      view.setUint16(at + 2, 0x0800, true);
      view.setUint16(at + 6, time, true);
      view.setUint16(at + 8, day, true);
      view.setUint32(at + 10, crc32(bytes), true);
      view.setUint32(at + 14, bytes.length, true);
      view.setUint32(at + 18, bytes.length, true);
      view.setUint16(at + 22, title.length, true);
    };
    const local = new DataView(new ArrayBuffer(30));
    local.setUint32(0, 0x04034b50, true);
    common(4, local);
    const central = new DataView(new ArrayBuffer(46));
    central.setUint32(0, 0x02014b50, true);
    central.setUint16(4, 20, true);
    common(6, central);
    central.setUint32(42, offset, true);
    parts.push(new Uint8Array(local.buffer), title, bytes);
    directory.push(new Uint8Array(central.buffer), title);
    offset += 30 + title.length + bytes.length;
  }
  const size = directory.reduce((sum, it) => sum + it.length, 0);
  const end = new DataView(new ArrayBuffer(22));
  end.setUint32(0, 0x06054b50, true);
  end.setUint16(8, files.length, true);
  end.setUint16(10, files.length, true);
  end.setUint32(12, size, true);
  end.setUint32(16, offset, true);
  const all = [...parts, ...directory, new Uint8Array(end.buffer)];
  const zip = new Uint8Array(offset + size + 22);
  let at = 0;
  for (const part of all) {
    zip.set(part, at);
    at += part.length;
  }
  return zip;
}
