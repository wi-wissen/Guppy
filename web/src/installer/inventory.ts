/* inventory.csv: the tablets set up since the page was opened. */
export interface InventoryEntry {
  name: string;
  model: string;
  serial: string;
  version: string;
  date: Date;
}

const two = (value: number) => String(value).padStart(2, "0");

/** Local time, in the form a spreadsheet understands. */
export const formatDate = (date: Date): string =>
  `${date.getFullYear()}-${two(date.getMonth() + 1)}-${two(date.getDate())} ${two(date.getHours())}:${two(date.getMinutes())}`;

/** Always quoted. A text that a spreadsheet would run as a formula gets a leading apostrophe. */
const cell = (text: string): string =>
  `"${(/^[=+\-@\t\r]/.test(text) ? `'${text}` : text).replaceAll('"', '""').replace(/[\r\n]+/g, " ")}"`;

/** With a byte order mark and the separator Excel expects in the language. */
export function inventoryCsv(entries: readonly InventoryEntry[], german: boolean): string {
  const header = german
    ? ["Name", "Modell", "Seriennummer", "Version", "Datum"]
    : ["Name", "Model", "Serial number", "Version", "Date"];
  const rows = entries.map((it) => [it.name, it.model, it.serial, it.version, formatDate(it.date)]);
  return `\ufeff${[header, ...rows].map((row) => row.map(cell).join(german ? ";" : ",")).join("\r\n")}\r\n`;
}

/** A tablet that is set up again replaces its earlier line. */
export const addEntry = (entries: readonly InventoryEntry[], entry: InventoryEntry): InventoryEntry[] =>
  [...entries.filter((it) => it.serial !== entry.serial), entry];

/** The number after this one: "07" becomes "08", "a9" becomes "a10". Without digits at the end it stays. */
export function nextNumber(number: string): string {
  const digits = /[0-9]+$/.exec(number)?.[0];
  if (!digits) return number;
  return number.slice(0, -digits.length) + String(BigInt(digits) + 1n).padStart(digits.length, "0");
}
