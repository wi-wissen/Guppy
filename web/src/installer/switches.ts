/*
 * After a setup by QR code a person turns on two switches at the tablet, on its page "Almost done" (docs/SETUP-PROTOCOL.md, "Switches").
 * Everything the site says about that stands here. Should they become extras: delete the step, and add remote control to [later].
 */
export const SWITCHES = {
  de: {
    step: "Die Seite „Fast fertig“ erscheint. Zweimal „Einstellung öffnen“ antippen: erst „Guppy: Fernsteuerung“, dann „Zugriff auf Benachrichtigungen erlauben“ einschalten und jeweils „Zulassen“ wählen. Danach geht es von selbst weiter.",
    laterTitle: "Dunkles Design nachrüsten",
    later: "Das dunkle Design fehlt nach der Einrichtung mit QR-Code. Es lässt sich mit dem Kabel nachrüsten, ohne das Tablet neu einzurichten.",
  },
  en: {
    step: "The page “Almost done” appears. Tap “Open setting” twice: turn on “Guppy: remote control” first, then “Allow notification access”, and choose “Allow” each time. Then it goes on by itself.",
    laterTitle: "Add the dark design",
    later: "The dark design is missing after a setup with a QR code. It can be added with the cable, without a new setup.",
  },
} as const;
