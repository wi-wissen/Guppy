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

/** Reads a list this page has written, in either language. Null if it is something else. */
export function parseInventory(text: string): InventoryEntry[] | null {
  const [header, ...lines] = text.replace(/^\ufeff/, "").split(/\r?\n/).filter(Boolean);
  const separator = header?.includes(";") ? ";" : ",";
  const cells = (line: string): string[] | null => {
    const found = [...line.matchAll(/(?:^|[;,])(?:"((?:[^"]|"")*)"|([^";,]*))(?=$|[;,])/g)];
    const values = found.map((it) => (it[1] ?? it[2] ?? "").replaceAll('""', '"').replace(/^'(?=[=+\-@])/, ""));
    // Spreadsheets leave out the quotation marks; then a separator cannot stand in a value.
    return found.map((it) => it[0].replace(/^[;,]/, "")).join(separator) === line && values.length === 5 ? values : null;
  };
  if (!header || !["Name,Modell,Seriennummer,Version,Datum", "Name,Model,Serial number,Version,Date"].includes(cells(header)?.join(",") ?? "")) return null;
  const entries: InventoryEntry[] = [];
  for (const line of lines) {
    const values = cells(line);
    if (!values || !values[2]) return null;
    const [name, model, serial, version, date] = values as [string, string, string, string, string];
    const time = new Date(date.replace(" ", "T"));
    entries.push({ name, model, serial, version, date: Number.isNaN(time.getTime()) ? new Date(0) : time });
  }
  return entries;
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
