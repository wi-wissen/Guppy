/*
 * The screenshots of the home page, straight from docs/screenshots/app: the build makes the sizes for the web from them
 * (vite-imagetools), so there is no second copy to keep up to date. A picture with "-dark" is used in the dark design by itself.
 */

import type { HomePicture } from "./names";

/** What vite-imagetools makes of a file with as=picture. */
export interface Sizes {
  sources: { webp: string };
  img: { src: string; w: number; h: number };
}

const files = import.meta.glob<Sizes>(
  "../../../docs/screenshots/app/{start,start-quick-settings,arrange,files-drives,files-sign-in,accounts-choose,look-start-photo,teacher-overview,lock,classroom-shown-window,teacher-view-control,app-brave,app-fossify,app-localsend,app-honeydew,app-tooncraft}{,-dark}.webp",
  { eager: true, query: "?w=480;800;1280&format=webp&as=picture", import: "default" },
);
const file = (name: string): Sizes | undefined => files[`../../../docs/screenshots/app/${name}.webp`];

export function sizesOf(name: HomePicture): { light: Sizes; dark: Sizes | undefined } {
  // TODO before the merge: remove the stand-in, once tests/home.test.ts finds every picture.
  return file(name) ? { light: file(name)!, dark: file(`${name}-dark`) } : { light: file("start")!, dark: file("start-dark") };
}
