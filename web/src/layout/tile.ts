/*
 * The tile of the tablet, for the preview: the outline of AppIcons.kt, and letter and colour of Letter.kt. A website has
 * the same colour here as on the tablet; an app, which has its own icon there, gets the same kind of tile.
 */
import { splitWebAddress } from "../config/address";
import { isAddress } from "./model";

const ROUNDNESS = 4.5;
const STEPS = 60;

/** The outline as an SVG path in a square of 100. */
export const OUTLINE = `M${Array.from({ length: STEPS }, (_, step) => {
  const angle = (2 * Math.PI * step) / STEPS;
  return [Math.cos(angle), Math.sin(angle)].map((it) => (50 + 50 * Math.sign(it) * Math.abs(it) ** (2 / ROUNDNESS)).toFixed(1)).join(" ");
}).join("L")}Z`;

/** White can be read on each of them. */
const COLOURS = ["#1b6e8c", "#3d5a98", "#6b4c9a", "#9a3f6b", "#a8481c", "#7a5400", "#3f6f2a", "#1e7463"];

/** String.hashCode of Java, then Math.floorMod. */
export function tileColour(item: string): string {
  const key = isAddress(item) ? splitWebAddress(item)?.host ?? item : item;
  let hash = 0;
  for (let at = 0; at < key.length; at++) hash = (Math.imul(hash, 31) + key.charCodeAt(at)) | 0;
  return COLOURS[((hash % COLOURS.length) + COLOURS.length) % COLOURS.length]!;
}

export const tileLetter = (name: string): string => /[\p{L}\p{N}]/u.exec(name)?.[0].toUpperCase() ?? "·";
