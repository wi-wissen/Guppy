# Abgleich mit der Spezifikation

Stand 27. Dezember 2026: `main` (f8a232b) mit den offenen Pull Requests #16 und #21 (54472fe), verglichen mit
[SPEC.md](SPEC.md). Gelesen wurden Code und Tests. **Nichts davon lief auf einem echten Tablet.**

| Zeichen | Bedeutung |
| --- | --- |
| ✓ | gebaut, ein Test belegt es |
| ○ | gebaut, aber nicht belegt: Es hängt von Android oder fremden Geräten ab, und dort prüft es kein Test |
| ≠ | anders als beschrieben, mit Grund |
| ✗ | fehlt |

Tests: `run.sh`, `classroom.py`, `files.py`, `finding.py`, `apps.py`, `teacher.py`, `two_networks.py`, `blocks.py`, `pupil.py`, `tap.py`, `qr.sh`, `school.py` laufen im Emulator mit Android 11 und 16
(`android/e2e`). Namen auf `Test` sind Tests ohne Android oder mit nachgebildetem Android.

## Was fehlt oder offen ist, nach Wichtigkeit

1. ○ **Signierte Version.** Seit dem 1. Januar 2027 steht eine signierte Testversion auf der Website ([RELEASING.md](RELEASING.md)). Emulatoren mit
   Android 11 und 16 haben sich von der echten Adresse aktualisiert. Es fehlen die erste stabile Version, ein Update auf einem echten Tablet und der
   Antrag bei Google.
2. ○ **Lehrertablet auf Android.** `teacher.py` bedient die Klassenraum-Seite im Emulator mit einem Gerät von Goldfish OS: finden,
   sperren, ansehen, steuern, Bildschirm zeigen.
   Nicht auf Android geprüft sind Webfilter, Kiosk, Zurücksetzen und Zeichen von der Lehrerseite aus.
3. ✗ **Hinweis „Fernansicht aktiv“ am Monitor.** Er steht nur auf dem Tablet, auch wenn der Monitor beobachtet wird. An Strang A gemeldet.
4. ○ **Sperre und Abdeckung am Monitor.** Belegt nur mit einem simulierten Monitor (`classroom.py`, Teil „monitor“, und `monitor.py`).
5. ○ **Apps aus dem Schulnetz.** Zwischenspeicher, eigene APKs und `android.json` vom Schulserver sind fertig und im Emulator gegen den
   Entwurf goldfish-os#8 getestet. Bis zu dessen Übernahme meldet die Quelle `server` „kein Server“, und alles kommt aus dem Internet.
6. ○ **Protokoll in Goldfish OS.** `platform`, `features`, `reset` und `kiosk` liegen im Entwurf goldfish-os#7. Bis zur Übernahme
   kann ein Goldfish-Lehrerrechner Tablets sehen, steuern und sperren, aber weder zurücksetzen noch in den Kiosk schicken.
7. ○ **Echtes F-Droid.** Installation und Update aus F-Droid und von fester Adresse belegt `apps.py` im Emulator, aber mit
   nachgestellten Servern; vom echten f-droid.org wurde nie geladen.
8. ○ **Sperren an echten Geräten.** `blocks.py` belegt sie im Emulator mit Chrome, einer Ersatz-App unter dem Namen von LocalSend
   und einem simulierten USB-Stick. Offen sind das echte LocalSend, ein echter Stick, Mediengeräte (Regel gesetzt, nie eines
   angesteckt) und Chromes Inkognito-Modus.

## Grundsätze und Aufbau

| Anforderung | | Beleg oder Grund |
| --- | --- | --- |
| Vergisst alles bei jedem Start | ✓ | `run.sh` „Restart“, `ResetTest` |
| Läuft ohne Server | ✓ | `run.sh`, ganz ohne Server; `school.py` „keeps its settings“ bei ausgeschaltetem Server |
| Eine App, zwei Rollen | ✓ | `SetupTest`, `PolicyTest`; `run.sh` als Schüler, `teacher.py` als Lehrer |
| Schülertablet ohne privaten Schulschlüssel, Zertifikat vom Schulserver oder selbst unterschrieben | ✓ | `school.py` „The classroom“, `PupilTest`, `SchoolServerTest`, `SchoolKeyTest` gegen OpenSSH |
| Dasselbe Protokoll, derselbe Schulschlüssel | ✓ | `LinkInteropTest`, `RfbInteropTest` gegen den Python-Code von Goldfish OS |
| „Fernansicht aktiv“, „Fernsteuerung aktiv“ | ✓ | `classroom.py` (Hinweis liegt über allem), `PupilTest`; am Monitor ✗ |
| Eingaben vollständig prüfen | ✓ | `UntrustedBytesTest`, `shared/config-fixtures`, `scripts/crosscheck-config.py` |
| App-ID, ab Android 11, GPL, Deutsch und Englisch | ✓ | Emulator mit API 30, `StringsTest` |
| 16 Tablets, bis 800 | ✓ | `LoadTest` mit simulierten Geräten |

## Gerätemanager

| Anforderung | | Beleg oder Grund |
| --- | --- | --- |
| Abdeckung, Apps leeren, Speicher leeren, danach Startbildschirm | ✓ | `run.sh` „Finish“, „Reset on demand“, „Restart“ |
| Browser leeren | ✓ | `pupil.py`: Verlauf in Chrome ist weg |
| Helligkeit | ✓ | `run.sh` „brightness is back“ |
| Hintergrundbild, Lautstärke, WLAN | ✓ | `pupil.py`: alle drei sind wie vorher, ein fremdes WLAN ist weg |
| Zurücksetzen vom Startbildschirm und aus dem Klassenraum | ✓ | `run.sh`, `classroom.py` „reset“ |
| Bleiben Dateien übrig, öffnet das Tablet nicht | ≠ | zusätzlich, damit niemand fremde Dateien findet; `run.sh` „the tablet stays closed“ |
| Sperren gegen Reset, abgesicherten Modus, Benutzer, Konten, Debugging | ✓ | `run.sh`: jede Regel vom System bestätigt, „no new users“, „USB debugging was blocked“ |
| Geräteschutz (FRP) im Recovery-Menü | ○ | Emulatoren können es nicht; Gerätetest 5 |
| Apps nur durch die App | ✓ | `run.sh` „no other installations“, „not removable“ |
| App nicht beendbar | ✓ | `run.sh` „every rule was accepted“, „comes back after a crash“ |
| Kiosk für eine Stunde, aus dem Klassenraum | ✓ | `run.sh` „Kiosk“, `classroom.py` „kiosk“, `PolicyTest` |
| Kiosk dauerhaft aus `android.json` | ✓ | `pupil.py`, auch nach einem Neustart |
| Apps aus F-Droid und von fester Adresse, Signatur | ✓ | `apps.py` mit nachgestellten Servern |
| Zufällige Wartezeit vor dem Laden | ○ | `UpdaterTest` durchläuft sie, prüft aber nicht, dass gewartet wird |
| Standardliste, `add`, `remove`, `apps`; Rechte, doppelte Apps ausgeblendet, nicht von selbst im Kiosk | ○ | `StandardAppsTest`, `UpdaterTest`, `exam.py` mit nachgestellten Apps; Apps von Samsung und Xiaomi bleiben sichtbar bis zum echten Tablet |
| Apps vom Schulserver | ○ | `school_apps.py`, `SchoolAppsTest`, `UpdaterTest`; siehe oben, Nr. 5 |
| „Geräte-Einrichtung“ mit zwei Passwörtern und allen genannten Seiten | ✓ | `AdminRightsTest` ruft jede Aktion mit jedem Passwort direkt auf, `StoreTest` (auch Bremse gegen Raten), Bilder aller Seiten; Ändern im Emulator nicht bedient |
| Aus der Verwaltung entfernen | ✓ | `run.sh` „Remove from management“ |
| Alle acht Konfigurationsdateien | ✓ | `shared/config-fixtures`, von App, Webseite und Goldfish OS gleich beurteilt |
| Beide Passwörter nur als Hash, Schulschlüssel verschlüsselt | ✓ | `StoreTest`, `SetupTest`; nach einer abgebrochenen QR-Einrichtung bleiben beide verschlüsselt liegen, an Strang A gemeldet |

### Was außerhalb der Apps liegen bleibt

Einiges speichert Android nicht in der App, die es anzeigt. Geleert wird bei jedem Zurücksetzen, auf Lehrertablets ebenso: Auch sie werden geteilt. „Spur“ heißt: `pupil.py` hinterlässt vor
dem Zurücksetzen etwas und sucht es danach.

| Speicher | Wie geleert | Geprüft |
| --- | --- | --- |
| Kontakte, Anrufliste, Kalender, Wörterbuch von Android, gesperrte Nummern | die Daten der App, die ihn führt, werden gelöscht | Spur |
| Liste der Downloads | ebenso | Spur |
| Liste der Bilder und Dateien | Guppy trägt aus, was gelöscht ist; Android 11 tut das nicht selbst | Spur |
| Zuletzt benutzte Ordner im Dateidialog und Zugriffe darauf | der Dateidialog wird geleert | Spur in seinen Daten; einzelne Zugriffe nicht |
| Erteilte Berechtigungen einer App | gehen mit ihren Daten | Spur: Kamera für Chrome |
| Zwischenablage | der Startbildschirm leert sie | Spur |
| Gespeicherte WLANs | alle außer dem der Schule, wenn `network.json` eines nennt; sonst bleiben sie | Spur, nur mit `network.json` |
| Wecker | gehen mit den Daten der Uhr, wenn sie auf dem Startbildschirm angeboten wird | nein |
| Mailbox-Nachrichten | liegen bei der Anrufliste | nein |
| Was die Tastatur gelernt hat | jede eingeschaltete Tastatur wird geleert und öffnet sich einmal hinter der Abdeckung, damit danach niemand wartet; Auswahl und Sprachen bleiben | Spur, mit Googles Tastatur; ihre Sprache danach nur auf Android 16 gemessen, Android 11 nennt sie nicht; Samsungs erst am echten Tablet |
| **Gekoppelte Bluetooth-Geräte** | **bleiben**, dafür gibt es keinen Schritt | – |
| **Empfangene SMS** | **bleiben** auf einem Gerät mit SIM-Karte; senden und anrufen sind verboten | Verbot: `run.sh` |
| Druckaufträge | kein Schritt | nein |
| Standard-Apps | an Strang A | nein |

Geleert wird bei jedem Zurücksetzen. Weigert sich Android bei einem dieser Speicher, meldet das Tablet es, öffnet aber trotzdem.

## Web-Installer

| Anforderung | | Beleg oder Grund |
| --- | --- | --- |
| Alle Schritte mit Ergebnis, Ursache und Abhilfe, weiter am selben Schritt | ✓ | `web/emulator/setup.test.ts` mit der echten App, `web/tests/run.test.ts` |
| Nummer zählt hoch, Dateien bleiben bis zum Schließen, `inventory.csv` | ✓ | `web/e2e/installer.spec.ts` |
| Konfiguration verlässt den Browser nur über USB | ✓ | `installer.spec.ts` „stays in the memory of the page“ |
| Schnittstelle nur für die ADB-Shell, nach der Einrichtung zu | ✓ | `run.sh` „the status is closed“, „the finish is closed“ |
| Chrome und Edge auf vier Systemen, Chrome auf Android | ○ | Tests laufen in Chromium unter Linux, ein Tablet über WebUSB war nie dabei |

## Veröffentlichung

| Anforderung | | Beleg oder Grund |
| --- | --- | --- |
| Jeder Push wird gebaut und getestet | ✓ | `ci.yml` |
| Signierte APK für `testing` und `stable`, Kanäle, Freigabe durch den Maintainer | ○ | `testing` läuft seit dem 1. Januar 2027 mit dem dauerhaften Schlüssel; `release.yml` ist nie gelaufen. Die Teile in `scripts/tests` |
| Update behält alles | ✓ | `run.sh` „Update without data loss“, mit Testsignatur |
| QR-Aktivitäten enthalten | ✓ | `qr.sh` |
| Antrag auf Googles Freigabeliste | ✗ | Entwurf in [PLAY-PROTECT.md](PLAY-PROTECT.md); braucht die erste signierte Version |

## Klassenraum

| Anforderung | | Beleg oder Grund |
| --- | --- | --- |
| Finden, Verbindung, Anmeldung, Ausweis, Kanäle | ✓ | `finding.py`: Avahi findet das Tablet im Emulator, auch nach einem Netzausfall; `AvahiTest`, `MdnsTest`, `SshTest`, `LinkInteropTest`. Ob ein echter Access Point Multicast durchlässt, zeigt erst der Gerätetest |
| Schulnetz ohne Internet, daneben Mobilfunk | ✓ | zusätzlich, weil Android sonst alles über den Mobilfunk schickt; `two_networks.py` für Klassenraum und Netzlaufwerk (WebDAV), auch mit einem Namen, den nur das Schulnetz kennt. Im Emulator sind WLAN und Mobilfunk vertauscht. SMB und Schulserver nur in Tests ohne Android |
| Felder und Befehle in Goldfish OS | ○ | Entwurf goldfish-os#7 mit Tests, nicht übernommen |
| Aufnahme ohne Abfrage, keine ohne Lehrergerät | ✓ | `run.sh`, `classroom.py` „the recording has ended“ |
| Ersatz durch Einzelbilder der Bedienungshilfe | ✓ | `pupil.py` „pictures come from the accessibility service“, ohne Frage an Schüler |
| Übersicht: WebP, 480 Pixel, höchstens ein Bild pro Sekunde | ✓ | `classroom.py`, `PupilServiceTest` |
| Große Ansicht: volle Auflösung, 5 Bilder pro Sekunde, 1 Mbit/s | ✓ | `classroom.py`, `UntrustedBytesTest` |
| Tippen und Text, `Esc` | ✓ | `classroom.py` |
| Wischen, langes Drücken | ✓ | `pupil.py`, `InputTranslatorTest`. Einträge einer Liste werden angeklickt statt berührt, weil Androids Dateidialog nur einen echten Finger annimmt; `tap.py` |
| „Geräte-Einrichtung“ bleibt für Lehrergeräte unsichtbar | ≠ | zusätzlich, wegen der Passwörter; `classroom.py` |
| Bildschirm sperren | ✓ | `run.sh` „Lock page“, `classroom.py` |
| Internet sperren, Schulnetz bleibt | ✓ | `classroom.py`, `internet_block.py`; `two_networks.py`: keine App umgeht die Sperre, indem sie sich an ein Netz bindet. Stirbt der Sperrprozess, ist das Netz bis zu 5 s offen; ein Web-Proxy im Schulnetz gilt als „nicht gesperrt“ |
| Webfilter in Chrome, kein Inkognito | ✓ | `blocks.py`: Sperrliste und Erlaubnisliste wirken nach wenigen Sekunden; andere Browser pausieren so lange, weil sie die Liste nicht kennen. Inkognito ○, nur `BlocksTest` |
| LocalSend sperren | ✓ | `blocks.py` mit einer Ersatz-App: wird geschlossen und öffnet nicht mehr |
| USB-Speicher und Mediengeräte sperren | ✓ | `blocks.py` mit simuliertem Stick. Steckt schon einer, gilt die Sperre erst, wenn er weg ist, und das Tablet meldet es so. Mediengeräte ○ |
| Netzlaufwerke sperren | ✓ | `FilesTest` „locked drives“ |
| Meldungen über „Fernansicht aktiv“ | ✓ | `pupil.py`: angetippt, bei der Lehrkraft angekommen und dort gelöscht |
| Bildschirm der Lehrkraft: Vollbild | ✓ | `classroom.py` „with the right picture“ |
| Bildschirm der Lehrkraft: Fenster | ✓ | `pupil.py`: rechts, das Tablet bleibt bedienbar, Schüler können es schließen |
| Neu starten aus dem Klassenraum | ✓ | `pupil.py` |
| Sperren enden beim Neustart | ✓ | `blocks.py` „A restart ends everything“ |
| Lehrertablet: Übersicht, große Ansicht, alle Schalter, Bild zeigen | ○ | `teacher.py`, `ClassroomTest`, `GoldfishDeviceTest`; siehe oben, Nr. 2 |
| Zertifikat bis Mitternacht für andere Tablets | ✓ | `school.py`, `ClassroomTest`; die Klassenraum-Seite bleibt danach offen, an Strang A gemeldet |
| Lehrertablet verlangt Bildschirmsperre, wird geleert wie jedes andere | ✓ | `teacher.py` „the lock of the school stays“, `PupilTest`, `FilesTest`, `ResetTest` |

## Meine Dateien

| Anforderung | | Beleg oder Grund |
| --- | --- | --- |
| Anmelden oder ohne Anmeldung weiter, Name oder „Gast“ | ✓ | `files.py`, `FilesTest`, Bilder |
| SMB und WebDAV | ✓ | `school.py` (Samba), `files.py`, `ServersTest` (Apache). Windows, Nextcloud, LernSax ○ |
| Laufwerk in Androids Datei-App, eigene Seite als Rückfall | ○ | `files.py`, `FilesActivityTest`; Samsung und Xiaomi nicht geprüft |
| Suche auf dem Laufwerk, Verschieben auf dem Server | ○ | `ServersTest` (Samba, Apache), `DriveSearchTest`, `FilesTest` |
| Kiosk ohne „Meine Dateien“: kein Weg zu Dateien, danach und nach einem Neustart wieder da | ○ | `exam.py`, `PolicyTest`; Samsung und Xiaomi nicht geprüft |
| Dateidialog: öffnen und speichern | ✓ | `files.py`, `school.py` |
| „In Meine Dateien speichern“ im Teilen-Menü | ○ | `FilesTest` |
| Passwort nur im Speicher, kein zweiter Versuch | ✓ | `school.py` „the password is nowhere on the tablet“, `FilesTest` „signing in and out“ |
| Abmelden wartet, trennt, bietet Zurücksetzen an | ✓ | `FilesTest`, `files.py` |
| Darstellung aus `.goldfish.json` und `.guppy.json`, Seite „Darstellung“ | ✓ | `files.py`, `LookTest`, `LookFixturesTest`, `LookScreenshotTest` |
| Laufwerke ohne Verschlüsselung (`dav:`) | ≠ | erlaubt wie in Goldfish OS, mit Warnung auf der Webseite und bei der Anmeldung |

## Bildschirm, Schulserver, große Zahl

| Anforderung | | Beleg oder Grund |
| --- | --- | --- |
| Klassenraum zeigt den benutzten Bildschirm | ○ | kein Test. Vom Monitor nur ein Bild pro Sekunde, weil Android dort ohne Abfrage nicht aufnimmt |
| Sperre deckt alle Bildschirme ab | ○ | kein Test; siehe oben, Nr. 4 |
| Kopplung, Lehreranmeldung, Einstellungen vom Server | ✓ | `school.py` und `SchoolServerTest` gegen den Server von Goldfish OS |
| Einrichtung per QR-Code | ≠ | `qr.sh`: Bildschirmbild und Dateizugriff erteilt sich Guppy selbst, für die Fernsteuerung kann jemand die Bedienungshilfe einschalten, auch später (3 Tipps). Androids Assistent ○ |
| APK-Verteilung im Schulnetz | ○ | `school_apps.py`: zehn Tablets, eine Anfrage ins Internet; siehe oben, Nr. 5 |
| Geräteliste | ✓ | `school.py` „is in the server's list of devices“, `inventory.csv` |

## Arbeitsregeln

| Regel | | Grund |
| --- | --- | --- |
| Nächste Etappe erst nach Abnahme auf einem echten Tablet | ≠ | Entscheidung des Maintainers vom 27. Dezember 2026: erst alles digital, das Tablet am Schluss |
| Gerätetest vor Etappe 1 | ✗ | steht noch aus, Anleitung in [DEVICE-TEST.md](DEVICE-TEST.md) |
| Protokolländerungen zuerst in `goldfish-os`, mit Test | ✓ | goldfish-os#7 |
