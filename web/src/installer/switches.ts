/*
 * After a setup by QR code two switches and the dark design are not there. The tablet works without them (docs/SETUP-PROTOCOL.md,
 * "Switches"). Everything the site says about that stands here.
 */
export const SWITCHES = {
  de: {
    laterTitle: "Extras nachrüsten",
    later: "Nach der Einrichtung mit QR-Code fehlen drei Extras: die Fernsteuerung durch die Lehrkraft, Benachrichtigungen und das dunkle Design. Fernsteuerung und Benachrichtigungen schaltet man am Tablet in der Geräte-Einrichtung ein. Mit dem Kabel kommen alle drei auf einmal dazu, ohne das Tablet neu einzurichten.",
  },
  en: {
    laterTitle: "Add the extras",
    later: "After a setup with a QR code three extras are missing: remote control by the teacher, notifications and the dark design. Remote control and notifications are turned on in “Device setup” on the tablet. The cable adds all three at once, without a new setup.",
  },
} as const;
