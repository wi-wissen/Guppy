/* A small ZIP reader for the package of the Goldfish OS configuration editor. */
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
