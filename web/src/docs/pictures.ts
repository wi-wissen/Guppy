/* The screenshots of the emulator and browser tests, as they lie in docs/screenshots. Only those that a page shows are published. */
import { PICTURES, type PictureName } from "./pages";

const files = import.meta.glob<string>([
  "../../../docs/screenshots/app/{start,start-teacher,reset-dialog,cover,login,admin-device,admin-wifi,admin-apps,admin-kiosk,admin-protection,admin-server,admin-server-compare,files-sign-in,files-drives,web-app-note,lock,teacher-overview,teacher-view-control,teacher-webfilter,teacher-kiosk,classroom-shown,look-home-folder}.webp",
  "../../../docs/screenshots/web/{installer,qr-tablet,station}.webp",
], { eager: true, query: "?url", import: "default" });

export const pictures = Object.fromEntries(PICTURES.map((name) => [name, files[`../../../docs/screenshots/${name}.webp`]])) as Record<PictureName, string>;
