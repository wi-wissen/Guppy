/*
 * Reads the bytes of a configuration file the way Goldfish OS does
 * (system/usr/lib/goldfish/goldfish_config.py, decode and parse): the same
 * encodings, the same syntax errors, and the line of every value.
 */

export type ProblemCode =
  | "encoding" | "empty_file" | "syntax" | "too_large" | "too_deep" | "version" | "unknown_key"
  | "missing_key" | "type" | "empty" | "value" | "example" | "duplicate" | "key_format"
  | "missing_file" | "picture" | "unknown_file" | "needs_server" | "not_allowed";

/** One problem in one file. Line 0 means the file as a whole. */
export interface Problem {
  file: string;
  line: number;
  code: ProblemCode;
  en: string;
  de: string;
}

/** A JSON object is a Map, so that keys such as "__proto__" are plain keys. */
export type Json = null | boolean | number | string | Json[] | JsonObject;
export type JsonObject = Map<string, Json>;
export type Path = readonly (string | number)[];

export class ConfigError extends Error {
  readonly problem: Problem;
  constructor(problem: Problem) {
    super(problem.code);
    this.problem = problem;
  }
}

export const MAX_JSON_BYTES = 256 * 1024;
const MAX_DEPTH = 64;

function fail(file: string, code: ProblemCode, en: string, de: string, line = 0): never {
  throw new ConfigError({ file, line, code, en, de });
}

// --- Bytes to text ---------------------------------------------------------------

/** The index of the first byte that is not valid UTF-8, or -1. */
function firstInvalidUtf8(b: Uint8Array): number {
  for (let i = 0; i < b.length;) {
    const c = b[i]!;
    if (c < 0x80) {
      i++;
      continue;
    }
    let need: number;
    let lo = 0x80;
    let hi = 0xbf;
    if (c >= 0xc2 && c <= 0xdf) need = 1;
    else if (c >= 0xe0 && c <= 0xef) {
      need = 2;
      if (c === 0xe0) lo = 0xa0;
      if (c === 0xed) hi = 0x9f;
    } else if (c >= 0xf0 && c <= 0xf4) {
      need = 3;
      if (c === 0xf0) lo = 0x90;
      if (c === 0xf4) hi = 0x8f;
    } else return i;
    for (let k = 1; k <= need; k++) {
      const d = b[i + k];
      if (d === undefined || d < (k === 1 ? lo : 0x80) || d > (k === 1 ? hi : 0xbf)) return i;
    }
    i += need + 1;
  }
  return -1;
}

/** The index of the first damaged UTF-16 unit, or -1. */
function firstInvalidUtf16(b: Uint8Array, little: boolean): number {
  const unit = (at: number) => (little ? b[at]! | (b[at + 1]! << 8) : (b[at]! << 8) | b[at + 1]!);
  let i = 0;
  while (i + 1 < b.length) {
    const u = unit(i);
    if (u >= 0xd800 && u <= 0xdbff) {
      const next = i + 3 < b.length ? unit(i + 2) : 0;
      if (next < 0xdc00 || next > 0xdfff) return i;
      i += 4;
      continue;
    }
    if (u >= 0xdc00 && u <= 0xdfff) return i;
    i += 2;
  }
  return i < b.length ? i : -1;
}

const NOT_UTF8 = [
  "the file is not saved as UTF-8. Save it again with the encoding UTF-8.",
  "die Datei ist nicht als UTF-8 gespeichert. Bitte mit der Codierung UTF-8 neu speichern.",
] as const;

export function decode(file: string, b: Uint8Array): string {
  const starts = (...bytes: number[]) => bytes.every((value, i) => b[i] === value);
  if (starts(0xff, 0xfe, 0, 0) || starts(0, 0, 0xfe, 0xff)) fail(file, "encoding", ...NOT_UTF8);
  if (starts(0xff, 0xfe) || starts(0xfe, 0xff)) {
    const little = b[0] === 0xff;
    const decoder = () => new TextDecoder(little ? "utf-16le" : "utf-16be", { ignoreBOM: true });
    const body = b.subarray(2);
    const bad = firstInvalidUtf16(body, little);
    if (bad >= 0) {
      const line = decoder().decode(body.subarray(0, bad - (bad % 2))).split("\n").length;
      fail(file, "encoding",
        "the file is saved as UTF-16 but is damaged. Save it again with the encoding UTF-8.",
        "die Datei ist als UTF-16 gespeichert, aber beschädigt. Bitte mit der Codierung UTF-8 neu speichern.",
        line);
    }
    return decoder().decode(body);
  }
  if (b.includes(0)) {
    fail(file, "encoding",
      "the file is saved as UTF-16 without a byte order mark. Open it in an editor and save it again with the encoding UTF-8.",
      "die Datei ist als UTF-16 ohne Byte-Order-Mark gespeichert. Bitte im Editor öffnen und mit der Codierung UTF-8 neu speichern.");
  }
  const body = starts(0xef, 0xbb, 0xbf) ? b.subarray(3) : b;
  const bad = firstInvalidUtf8(body);
  if (bad >= 0) {
    let line = 1;
    for (let i = 0; i < bad; i++) if (body[i] === 10) line++;
    fail(file, "encoding", ...NOT_UTF8, line);
  }
  return new TextDecoder("utf-8", { ignoreBOM: true }).decode(body);
}

// --- Text to values with lines ---------------------------------------------------

class SyntaxProblem extends Error {
  readonly at: number;
  readonly en: string;
  readonly de: string;
  constructor(at: number, en: string, de: string) {
    super(en);
    this.at = at;
    this.en = en;
    this.de = de;
  }
}

// The words of Goldfish OS for the messages of Python's JSON parser.
const SYNTAX = {
  trailingComma: ["a comma too many before } or ]", "ein Komma zu viel vor } oder ]"],
  name: ["expected a name in quotation marks (a comma too many?)",
    "hier fehlt ein Name in Anführungszeichen (ein Komma zu viel?)"],
  value: ["expected a value (a comma too many, or a value missing?)",
    "hier fehlt ein Wert (ein Komma zu viel oder ein fehlender Wert?)"],
  comma: ["expected a comma (a comma or a quotation mark missing?)",
    "hier fehlt ein Komma (ein fehlendes Komma oder Anführungszeichen?)"],
  colon: ["expected a colon after the name", "hier fehlt ein Doppelpunkt nach dem Namen"],
  open: ["a text without closing quotation mark", "ein Text ohne schließendes Anführungszeichen"],
  control: ["a line break or tab inside a text", "ein Zeilenumbruch oder Tabulator innerhalb eines Textes"],
  escape: ["a backslash \\ inside a text (write \\\\)", "ein Backslash \\ innerhalb eines Textes (\\\\ schreiben)"],
  unicode: ["Invalid \\uXXXX escape", "Invalid \\uXXXX escape"],
  halfPair: ["half of a \\u character pair", "die Hälfte eines \\u-Zeichenpaars"],
  extra: ["more text after the end of the JSON (a { or [ too many?)",
    "weiterer Text nach dem Ende des JSON (ein { oder [ zu viel?)"],
} as const;

class TooDeep extends Error {
  readonly at: number;
  constructor(at: number) {
    super();
    this.at = at;
  }
}

const NUMBER = /-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][-+]?[0-9]+)?/y;
// Python's json takes the last three as numbers.
const CONSTANTS: readonly (readonly [string, Json])[] = [
  ["null", null], ["true", true], ["false", false], ["NaN", NaN], ["Infinity", Infinity], ["-Infinity", -Infinity],
];
const PYTHON_NUMBERS: Record<string, string> = { NaN: "nan", Infinity: "inf", "-Infinity": "-inf" };
const ESCAPES: Record<string, string> = {
  '"': '"', "\\": "\\", "/": "/", b: "\b", f: "\f", n: "\n", r: "\r", t: "\t",
};

interface Parsed {
  data: Json;
  /** The line of every value, by its path as JSON. */
  lines: Map<string, number>;
  /** How the numbers are written. */
  numbers: Map<string, string>;
}

function parseJson(text: string): Parsed {
  const lines = new Map<string, number>();
  const numbers = new Map<string, string>();
  const lineAt = lineFinder(text);
  let pos = 0;

  const stop = (kind: keyof typeof SYNTAX, at = pos): never => {
    throw new SyntaxProblem(at, SYNTAX[kind][0], SYNTAX[kind][1]);
  };
  const skip = () => {
    while (pos < text.length && " \t\n\r".includes(text[pos]!)) pos++;
  };
  const hex4 = (at: number) => {
    const s = text.slice(at, at + 4);
    return /^[0-9a-fA-F]{4}$/.test(s) ? parseInt(s, 16) : -1;
  };

  function string(): string {
    const begin = pos++;
    let out = "";
    for (;;) {
      if (pos >= text.length) stop("open", begin);
      const c = text[pos]!;
      if (c === '"') {
        pos++;
        return out;
      }
      if (c < " ") stop("control");
      if (c !== "\\") {
        out += c;
        pos++;
        continue;
      }
      const e = text[pos + 1];
      if (e === undefined) stop("open", begin);
      if (e === "u") {
        const code = hex4(pos + 2);
        if (code < 0) stop("unicode", pos + 1);
        const backslash = pos;
        pos += 6;
        out += String.fromCharCode(code);
        if (code < 0xd800 || code > 0xdfff) continue;
        let second = -1;
        if (code < 0xdc00 && text.startsWith("\\u", pos)) {
          second = hex4(pos + 2);
          if (second < 0) stop("unicode", pos + 1);
        }
        if (second < 0xdc00 || second > 0xdfff) stop("halfPair", backslash);
        out += String.fromCharCode(second);
        pos += 6;
      } else {
        if (!Object.hasOwn(ESCAPES, e!)) stop("escape");
        out += ESCAPES[e!];
        pos += 2;
      }
    }
  }

  function value(path: Path): Json {
    lines.set(JSON.stringify(path), lineAt(pos));
    const c = text[pos];
    if (c === '"') return string();
    if (c === "{" || c === "[") {
      if (path.length >= MAX_DEPTH) throw new TooDeep(pos);
      return c === "{" ? object(path) : array(path);
    }
    for (const [word, constant] of CONSTANTS) {
      if (text.startsWith(word, pos)) {
        pos += word.length;
        if (typeof constant === "number") numbers.set(JSON.stringify(path), PYTHON_NUMBERS[word]!);
        return constant;
      }
    }
    NUMBER.lastIndex = pos;
    const match = NUMBER.exec(text);
    if (!match) return stop("value");
    pos += match[0].length;
    numbers.set(JSON.stringify(path), match[0]);
    return Number(match[0]);
  }

  /** True at the closing character, false after a comma. */
  function closes(end: string): boolean {
    skip();
    if (text[pos] === end) {
      pos++;
      return true;
    }
    if (text[pos] !== ",") stop("comma");
    const comma = pos++;
    skip();
    if (text[pos] === end) stop("trailingComma", comma);
    return false;
  }

  function object(path: Path): JsonObject {
    const result: JsonObject = new Map();
    pos++;
    skip();
    if (text[pos] === "}") {
      pos++;
      return result;
    }
    do {
      if (text[pos] !== '"') stop("name");
      const key = string();
      skip();
      if (text[pos] !== ":") stop("colon");
      pos++;
      skip();
      result.set(key, value([...path, key]));
    } while (!closes("}"));
    return result;
  }

  function array(path: Path): Json[] {
    const result: Json[] = [];
    pos++;
    skip();
    if (text[pos] === "]") {
      pos++;
      return result;
    }
    do result.push(value([...path, result.length]));
    while (!closes("]"));
    return result;
  }

  skip();
  const data = value([]);
  skip();
  if (pos < text.length) stop("extra");
  return { data, lines, numbers };
}

function lineFinder(text: string): (pos: number) => number {
  const starts = [0];
  for (let i = text.indexOf("\n"); i >= 0; i = text.indexOf("\n", i + 1)) starts.push(i + 1);
  return (pos) => {
    let lo = 0;
    let hi = starts.length - 1;
    while (lo < hi) {
      const mid = (lo + hi + 1) >> 1;
      if (starts[mid]! <= pos) lo = mid;
      else hi = mid - 1;
    }
    return lo + 1;
  };
}

/** A parsed file with the line of every value. */
export class Document {
  readonly file: string;
  readonly data: Json;
  readonly #lines: Map<string, number>;
  readonly #numbers: Map<string, string>;

  constructor(file: string, parsed: Parsed) {
    this.file = file;
    this.data = parsed.data;
    this.#lines = parsed.lines;
    this.#numbers = parsed.numbers;
  }

  /** A number as it is written in the file. */
  numberText(path: Path): string {
    return this.#numbers.get(JSON.stringify(path)) ?? "";
  }

  /** The line of a value, or of its nearest parent that exists. */
  line(path: Path): number {
    for (let length = path.length; length >= 0; length--) {
      const line = this.#lines.get(JSON.stringify(path.slice(0, length)));
      if (line) return line;
    }
    return 0;
  }
}

/** Throws ConfigError with the first problem that stops the reading. */
export function parseDocument(file: string, bytes: Uint8Array): Document {
  if (bytes.length > MAX_JSON_BYTES) {
    fail(file, "too_large", "the file is larger than 256 KiB.", "die Datei ist größer als 256 KiB.");
  }
  const text = decode(file, bytes).replaceAll("\r\n", "\n");
  if (!strip(text)) fail(file, "empty_file", "the file is empty.", "die Datei ist leer.");
  try {
    return new Document(file, parseJson(text));
  } catch (error) {
    if (error instanceof TooDeep) {
      return fail(file, "too_deep", `more than ${MAX_DEPTH} objects and lists inside each other.`,
        `mehr als ${MAX_DEPTH} ineinander verschachtelte Objekte und Listen.`, lineFinder(text)(error.at));
    }
    if (!(error instanceof SyntaxProblem)) throw error;
    const before = text.slice(0, error.at);
    const column = [...before.slice(before.lastIndexOf("\n") + 1)].length + 1;
    return fail(file, "syntax", `the JSON is not valid in column ${column}: ${error.en}.`,
      `das JSON ist in Spalte ${column} ungültig: ${error.de}.`, lineFinder(text)(error.at));
  }
}

// Python's str.strip(), which knows a few more characters than trim().
const SPACE = "\\t\\n\\x0b\\x0c\\r\\x1c-\\x20\\x85\\xa0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000";
const STRIP = new RegExp(`^[${SPACE}]+|[${SPACE}]+$`, "g");
export const HAS_SPACE = new RegExp(`[${SPACE}]`);
export const strip = (text: string): string => text.replace(STRIP, "");

/** The value with ordinary objects, to be written again. */
export const plain = (value: Json): unknown =>
  value instanceof Map ? Object.fromEntries([...value].map(([key, it]) => [key, plain(it)]))
    : Array.isArray(value) ? value.map(plain) : value;
