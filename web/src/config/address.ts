/*
 * Addresses, split like Python's urllib.parse.urlsplit does for Goldfish OS.
 * The same rules as Address.kt in android/config.
 */
import { HAS_SPACE } from "./json";

export interface Address {
  scheme: string;
  /** Server, port and what stands before an "@". */
  authority: string;
  host: string;
  portOk: boolean;
  query: string;
  fragment: string;
}

/** Null for an address with a malformed server part, for example an open "[". */
export function splitAddress(text: string): Address | null {
  let rest = text.replace(/^[\0- ]+/, "").replace(/[\t\r\n]/g, "");
  const scheme = /^([A-Za-z][A-Za-z0-9+.-]*):/.exec(rest)?.[1] ?? "";
  if (scheme) rest = rest.slice(scheme.length + 1);
  const authority = /^\/\/([^/?#]*)/.exec(rest)?.[1] ?? "";
  if (rest.startsWith("//")) rest = rest.slice(2 + authority.length);
  if (/[^\0-\x7f]/.test(authority) && /[/?#@:]/.test(authority.replace(/[@:#?]/g, "").normalize("NFKC"))) return null;

  const hash = rest.indexOf("#");
  const fragment = hash < 0 ? "" : rest.slice(hash + 1);
  const beforeHash = hash < 0 ? rest : rest.slice(0, hash);
  const mark = beforeHash.indexOf("?");
  const query = mark < 0 ? "" : beforeHash.slice(mark + 1);

  const server = authority.slice(authority.lastIndexOf("@") + 1);
  let host: string;
  let afterHost: string;
  if (/[[\]]/.test(authority)) {
    const match = /^\[([^\]]*)\](.*)$/s.exec(server);
    if (!match || !isIpv6(match[1]!) || (match[2] && !match[2].startsWith(":"))) return null;
    [host, afterHost] = [match[1]!, match[2]!];
  } else {
    host = server.split(":", 1)[0]!;
    afterHost = server.slice(host.length);
  }
  const port = afterHost.replace(/^:/, "");
  const portOk = /^[0-9]*$/.test(port) && Number(port) <= 65535;
  return { scheme: scheme.toLowerCase(), authority, host: host.toLowerCase(), portOk, query, fragment };
}

function isIpv6(host: string): boolean {
  return /^[0-9A-Fa-f:.]+$/.test(host) && host.includes(":") && URL.canParse(`http://[${host}]/`);
}

/** An address for a message: without a user name or password and without the query. */
export function redactAddress(address: string): string {
  let text = address;
  const user = text.lastIndexOf("@");
  if (user >= 0) {
    const slashes = text.indexOf("://");
    const start = slashes >= 0 && slashes < user ? slashes + 3 : 0;
    text = `${text.slice(0, start)}…${text.slice(user)}`;
  }
  const query = text.search(/[?#]/);
  return query >= 0 && query < text.length - 1 ? `${text.slice(0, query + 1)}…` : text;
}

/** Null for what is no http:// or https:// address. */
export const splitWebAddress = (url: string): Address | null =>
  /^https?:\/\/./.test(url) && !HAS_SPACE.test(url) ? splitAddress(url) : null;

/** The same for two ways to write one address, as WebAddress.kt in android/config. */
export function addressKey(url: string): string {
  const address = splitWebAddress(url);
  if (!address?.host) return url;
  const port = address.scheme === "https" ? /:443$/ : /:80$/;
  const authority = address.authority.toLowerCase().replace(port, "").replace(/:$/, "");
  const rest = url.slice(url.indexOf("//") + 2 + address.authority.length);
  return `${address.scheme}://${authority}${rest.startsWith("/") ? "" : "/"}${rest}`;
}
