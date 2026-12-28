/* The screenshots of the emulator and browser tests, as they lie in docs/screenshots. Only those that a page shows are published. */
import { PICTURES, type PictureName } from "./pages";

const files = import.meta.glob<string>([
  "../../../docs/screenshots/app/{start,start-quick-settings,look-start-all-apps,reset-dialog,admin-device,admin-wifi,admin-apps,admin-app-by-hand,admin-kiosk,admin-users,accounts-choose,admin-protection,admin-server-compare,files-sign-in,files-drives,lock,teacher-overview,teacher-view-control,classroom-shown,look-home-folder}.webp",
  "../../../docs/screenshots/web/{guide-qr,guide-many}.webp",
], { eager: true, query: "?url", import: "default" });

export const pictures = Object.fromEntries(PICTURES.map((name) => [name, files[`../../../docs/screenshots/${name}.webp`]])) as Record<PictureName, string>;
