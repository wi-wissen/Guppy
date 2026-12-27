/*
 * The list of tablets in the QR code (docs/SETUP-PROTOCOL.md, "Known tablets"): a tablet finds its room and number by
 * its serial number. The code holds only four bytes of a hash of each.
 */
import { isDeviceNameShort, isNamePart } from "../config/package";
import { nextNumber } from "./inventory";

export interface KnownTablet {
  /** The line in the file, for messages. */
  line: number;
  room: string;
  number: string;
  serial: string;
}

/** Room, number of the first tablet, and the marks of all of them. */
export type TabletRun = [room: string, first: string, marks: string];

export interface ListProblem {
  line: number;
  code: "name" | "serial" | "damaged" | "same_name" | "same_serial" | "same_mark";
  /** The earlier line it collides with, or 0. */
  other: number;
}

export interface TabletList {
  tablets: KnownTablet[];
  problems: ListProblem[];
}

export const MAX_TABLETS = 1000;
const NAME = ["name"];
const SERIAL = ["seriennummer", "serial number", "serial"];

/** The cells of a line of a CSV file; null if a quotation mark stays open. */
function cells(line: string, separator: string): string[] | null {
  const found: string[] = [];
  let rest = line;
  for (;;) {
    const quoted = /^ *"((?:[^"]|"")*)" */.exec(rest);
    const end = quoted ? quoted[0].length : rest.indexOf(separator);
    if (quoted && end < rest.length && !rest.startsWith(separator, end)) return null;
    const value = quoted ? quoted[1]!.replaceAll('""', '"') : end < 0 ? rest : rest.slice(0, end);
    if (!quoted && value.includes('"')) return null;
    // The apostrophe this page writes before what a spreadsheet would run as a formula.
    found.push(value.trim().replace(/^'(?=[=+\-@])/, ""));
    if (end < 0 || end >= rest.length) return found;
    rest = rest.slice(end + separator.length);
  }
}

const normal = (serial: string): string => serial.trim().toUpperCase();

/** The first four bytes of SHA-256. */
async function mark(serial: string): Promise<Uint8Array> {
  return new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(normal(serial)))).slice(0, 4);
}

const base64url = (bytes: Uint8Array): string =>
  btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");

/** inventory.csv, or any list with the columns name and serial number. Null if it is something else. */
export async function readTablets(text: string): Promise<TabletList | null> {
  const lines = text.replace(/^\ufeff/, "").split(/\r\n|\r|\n/);
  const separator = [";", "\t", ","].find((it) => lines[0]!.includes(it));
  const header = separator ? cells(lines[0]!, separator)?.map((it) => it.toLowerCase()) : null;
  if (!separator || !header) return null;
  const nameAt = header.findIndex((it) => NAME.includes(it));
  const serialAt = header.findIndex((it) => SERIAL.includes(it));
  if (nameAt < 0 || serialAt < 0) return null;

  const list: TabletList = { tablets: [], problems: [] };
  const seen = { same_name: new Map<string, number>(), same_serial: new Map<string, number>(), same_mark: new Map<string, number>() };
  for (const [index, content] of lines.entries()) {
    if (index === 0 || !content.replaceAll(separator, "").trim()) continue;
    const line = index + 1;
    const values = cells(content, separator);
    if (!values) return null;
    const name = (values[nameAt] ?? "").toLowerCase();
    const serial = normal(values[serialAt] ?? "");
    const [room = "", number = "", ...more] = name.split("-");
    const problem = (code: ListProblem["code"], other = 0) => list.problems.push({ line, code, other });
    if (more.length || !isNamePart(room) || !isNamePart(number) || !isDeviceNameShort({ room, number, role: "pupil" })) problem("name");
    if (!serial) problem("serial");
    // What a spreadsheet makes of a serial number of digits only: 1.23457E+14.
    else if (/^\d([.,]\d+)?E\+\d+$/.test(serial)) problem("damaged");
    else {
      const keys = { same_name: name, same_serial: serial, same_mark: base64url(await mark(serial)) };
      for (const code of ["same_name", "same_serial", "same_mark"] as const) {
        const other = seen[code].get(keys[code]);
        // The same serial number has the same mark: once is enough.
        if (other !== undefined && !(code === "same_mark" && seen.same_serial.get(serial) !== line)) problem(code, other);
        if (other === undefined) seen[code].set(keys[code], line);
      }
    }
    list.tablets.push({ line, room, number, serial });
  }
  return list;
}

/** Without leading zeros and by length first: the order in which people count. */
function byNumber(a: string, b: string): number {
  const [x, y] = [a, b].map((it) => (/^\d+$/.test(it) ? it.replace(/^0+(?=\d)/, "") : null));
  if (x == null || y == null) return x == null && y == null ? (a < b ? -1 : 1) : x == null ? 1 : -1;
  return x.length - y.length || (x < y ? -1 : x > y ? 1 : a.length - b.length);
}

/** The runs of consecutive numbers for the code. */
export async function tabletRuns(tablets: readonly KnownTablet[]): Promise<TabletRun[]> {
  const sorted = [...tablets].sort((a, b) => (a.room === b.room ? byNumber(a.number, b.number) : a.room < b.room ? -1 : 1));
  const runs: { room: string; first: string; last: string; marks: number[] }[] = [];
  for (const { room, number, serial } of sorted) {
    const bytes = await mark(serial);
    const run = runs.at(-1);
    if (run && run.room === room && /^\d+$/.test(run.last) && nextNumber(run.last) === number) {
      run.last = number;
      run.marks.push(...bytes);
    } else runs.push({ room, first: number, last: number, marks: [...bytes] });
  }
  return runs.map((it) => [it.room, it.first, base64url(Uint8Array.from(it.marks))]);
}
