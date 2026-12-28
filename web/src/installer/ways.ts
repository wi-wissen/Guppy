/*
 * The two ways to set up a tablet, and what each of them can do. The page "Set up a tablet" and the documentation show the same
 * list (WayChoice.vue): this is its only source. What a tablet lacks after a QR code follows from docs/SETUP-PROTOCOL.md, "Switches" and
 * "Adding rights", docs/LOCK-TASK.md, "What the reset puts back", and QrPanel.vue (a picture is too large for a code).
 */
export const WAYS = ["qr", "cable"] as const;
export type Way = (typeof WAYS)[number];

export interface WayTexts {
  title: Record<Way, string>;
  text: Record<Way, string>;
  both: string;
  bothList: string[];
  more: string;
  /** What only the cable brings, and how else to get it, if there is a way. */
  moreList: [what: string, orElse?: string][];
  later: string;
}

export const WAY_TEXTS: Record<"de" | "en", WayTexts> = {
  de: {
    title: { qr: "Mit QR-Code", cable: "Mit USB-Kabel" },
    text: { qr: "Der Standard. Kein Computer am Tablet nötig.", cable: "Standard und Extras. Mit einem Computer und Chrome oder Edge." },
    both: "Standard (QR-Code)",
    bothList: [
      "Apps und Lesezeichen", "Startbildschirm der Schule", "Aufräumen nach jeder Benutzung", "Konten für mehrere Personen", "Netzlaufwerke und Schulserver",
      "Klassenraum: zusehen, sperren, Bildschirm zeigen", "Internetsperre und Webfilter", "Nur bestimmte Apps",
    ],
    more: "Mit USB-Kabel zusätzlich",
    moreList: [
      ["Fernsteuerung durch die Lehrkraft", "oder am Tablet einschalten"], ["Benachrichtigungen der Apps", "oder am Tablet einschalten"],
      ["LocalSend mit dem Namen des Tablets", "kommt mit der Fernsteuerung"],
      ["Dunkles Design"], ["Bildschirm vergrößern"], ["Aufräumen auch bei Tastaturen und Nachtlicht"], ["Hintergrundbild der Schule", "oder vom Schulserver"],
    ],
    later: "Alles außer dem Hintergrundbild ergänzt das Kabel auch später, ohne neu einzurichten.",
  },
  en: {
    title: { qr: "With a QR code", cable: "With a USB cable" },
    text: { qr: "The standard. No computer needed at the tablet.", cable: "Standard and extras. With a computer and Chrome or Edge." },
    both: "Standard (QR code)",
    bothList: [
      "Apps and bookmarks", "Start screen of the school", "Tidying up after every use", "Accounts for several people", "Network drives and school server",
      "Classroom: watch, lock, show your screen", "Internet block and web filter", "Only certain apps",
    ],
    more: "In addition with a USB cable",
    moreList: [
      ["Remote control by the teacher", "or switch it on at the tablet"], ["Notifications of the apps", "or switch them on at the tablet"],
      ["LocalSend with the name of the tablet", "comes with remote control"],
      ["Dark design"], ["Enlarging the screen"], ["Tidying up keyboards and night light too"], ["Wallpaper of the school", "or from the school server"],
    ],
    later: "The cable adds all but the wallpaper later too, without a new setup.",
  },
};
