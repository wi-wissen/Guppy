# Guppy – Spezifikation

27. Dez. 2026 · @Julian Dorn

Guppy ist Goldfish für Android-Tablets. Die App macht aus Tablets gemeinsam genutzte Schulgeräte: Nach jedem Neustart ist alles zurückgesetzt, und die Tablets arbeiten mit Goldfish OS im selben Klassenraum zusammen.

## Ziel und Grundsätze

Der erste Ausbau reicht für 16 Tablets, der Aufbau trägt bis 800 an einer Schule.

- **Vergisst alles:** Ein gemeinsames Gastkonto, das bei jedem Start geleert wird, wie `guest` in Goldfish OS.
- **Läuft allein:** Regeln, Apps und WLAN liegen auf dem Tablet. Ein Schulserver ergänzt Funktionen, vorausgesetzt wird er nie.
- **Eine App, zwei Rollen:** Schülergerät oder Lehrertablet, festgelegt bei der Einrichtung.
- **Ein Klassenraum:** Android und Goldfish OS nutzen dasselbe Protokoll und denselben Schulschlüssel.
- **Sichtbar:** Wer beobachtet wird, sieht „Fernansicht aktiv“, bei Steuerung „Fernsteuerung aktiv“.
- **Eingaben prüfen:** Dateien, die Schüler:innen ändern können, gelten als unsicher und werden vollständig geprüft.

## Aufbau

```text
Web-Installer (Chrome, WebUSB)
        |  einmalig per USB: APK, Rechte, Konfiguration
        v
+--------------- Android-App (Kotlin) ----------------+
| Gerätemanager | Klassenraum | Meine Dateien | Start |
+-----------------------------------------------------+
        ^  mDNS + SSH + RFB, Port 47100
        v
Goldfish-Geräte, Lehrerrechner und andere Tablets
        :
        :  freiwillig: HTTPS, Port 47110
Schulserver (Konten, Rechte, Einstellungen)
```

| Baustein | Festlegung |
| --- | --- |
| Repository | Name Guppy, Unterzeile „Goldfish für Android-Tablets“; Repo `wi-wissen/guppy`; Code, Kommentare und README auf Englisch |
| App-ID | `io.github.wi_wissen.goldfish`, unabhängig vom Produktnamen und dauerhaft gleich |
| Sprache und Oberfläche | Kotlin, Jetpack Compose, Deutsch und Englisch |
| Android-Version | ab Android 11 (API 30) |
| SSH | Apache MINA SSHD, Ed25519 und OpenSSH-Zertifikate |
| Netzlaufwerke | smbj für SMB 2 und 3, OkHttp für WebDAV |
| Installer | statische Seite, TypeScript, Tango (`@yume-chan/adb`) |
| Lizenz | GPL-3.0-or-later, wie Goldfish OS |

## Gerätemanager

Die App ist Device Owner und Startbildschirm des Tablets. Diese Teile entstehen zuerst.

### Zurücksetzen beim Start

1. Eine Abdeckung zeigt „Tablet wird vorbereitet“.
2. `clearApplicationUserData` leert jede App der App-Liste, einschließlich Browser.
3. Der gemeinsame Speicher wird geleert: Downloads, Bilder, Dokumente.
4. Hintergrundbild, Helligkeit, Lautstärke und WLAN gehen auf die Vorgabe der Schule zurück.
5. Die Abdeckung verschwindet, der Startbildschirm erscheint.

Derselbe Ablauf startet auch ohne Neustart: über „Zurücksetzen“ auf dem Startbildschirm und aus dem Klassenraum. Auf jedem Tablet, auch auf Lehrertablets, beginnt außerdem mit jedem neuen Tag eine neue Sitzung: Ein benutztes Tablet wird um Mitternacht bei ausgeschaltetem Bildschirm geleert. Hat das nicht geklappt, geschieht es hinter der Abdeckung, sobald es am nächsten Tag jemand einschaltet. Solange jemand daran arbeitet, passiert nichts. Die App selbst und ihre Konfiguration bleiben erhalten.

### Schutz

Schüler nehmen nie echte Einstellungen vor: Sie ändern nur, was ihnen gehört und mit dem Zurücksetzen verschwindet (Lautstärke, Helligkeit, Mitdrehen, Hell oder Dunkel, Farbe, Hintergrund, Schriftgröße); alles andere geben Guppy oder die Schule vor, sichtbar höchstens zum Lesen oder hinter Admin-Passwort und Hauptpasswort.

| Schutz | Umsetzung |
| --- | --- |
| Zurücksetzen über die Einstellungen | `DISALLOW_FACTORY_RESET` |
| Zurücksetzen über das Recovery-Menü | Geräteschutz (FRP): nur die Google-Konten aus `android.json` schalten das Tablet wieder frei |
| Abgesicherter Modus, neue Benutzer (außer durch Guppy), neue Konten | `DISALLOW_SAFE_BOOT`, `DISALLOW_ADD_USER`, `DISALLOW_MODIFY_ACCOUNTS` |
| USB-Debugging | nach der Einrichtung durch `DISALLOW_DEBUGGING_FEATURES` gesperrt |
| Apps installieren oder entfernen | nur durch die App selbst |
| App beenden | `setUserControlDisabledPackages` |
| Android-Einstellungen auf Schülertablets | bis Android 14 angehalten, ab Android 15 führt der Bedienungshilfen-Dienst zurück zum Startbildschirm, ohne ihn die App selbst ([LOCK-TASK.md](LOCK-TASK.md)); dazu die Seiten für Standard-Apps, Berechtigungen, Konten, Speicher, Tastatur und Updates, die nicht zur Einstellungs-App gehören. Helligkeit, Lautstärke und Bedienungshilfen wie TalkBack bleiben frei |
| Schnelleinstellungen und Benachrichtigungen | die von Android lassen sich auf keinem Tablet herunterziehen (`setStatusBarDisabled`), auch nicht auf dem einer Lehrkraft; Guppy hat eigene, siehe „Leiste am oberen Rand“. Offen ist Androids Leiste nur, solange ein Admin die Einstellungen von Android geöffnet hat, und in weiteren Konten. Sind WLAN oder Bluetooth doch einmal aus, schaltet die App sie wieder ein. |

Ein Weg bleibt offen:

- Wählt jemand für einen Link oder eine Datei eine App mit „Immer“, übersteht diese Wahl das Zurücksetzen. Android gibt einem Geräteverwalter keinen Weg, sie zu löschen. Rückgängig macht sie ein Admin in den Android-Einstellungen der gewählten App unter „Standardmäßig öffnen“.

### Kiosk

Der Kiosk-Modus nutzt Lock Task Mode mit einer Liste erlaubter Apps. Eine einzelne App oder eine Auswahl lässt sich dauerhaft in `android.json` oder für eine Stunde aus dem Klassenraum festlegen.

Ist nur eine App erlaubt, öffnet sie sich beim Beginn des Kiosks und für jede neue Sitzung einmal von selbst. „Home“ führt zum Startbildschirm mit Uhrzeit, Ende des Kiosks und diesem einen Icon. Stürzt die App ab oder schickt die Lehrkraft dieselbe Einschränkung noch einmal, öffnet sich nichts von selbst; wer in der App arbeitet, bleibt dort.

### Startbildschirm der Schule

`home` in `android.json` legt den Startbildschirm für alle Tablets der Schule fest: `dock` für die Leiste unten, `pages` für die Seiten, darin auch Ordner. Hat ein Tablet für eine Seite zu wenig Platz, geht sie gleich danach auf einer weiteren weiter. Ein Eintrag ist eine App oder ein Lesezeichen. Auf dem Startbildschirm steht wie in Android nur, was jemand dorthin gelegt hat; „Alle Apps“ zeigt immer alle Apps und Lesezeichen. Eine neu installierte App erscheint sofort von selbst in „Alle Apps“ und nur dort. Ohne `home` zeigt Guppy eine feste kleine Auswahl wie ein neues Pixel: unten Browser, Kamera und Galerie, darüber Uhr, Kalender, Rechner und Notizen; was davon fehlt, hinterlässt keine Lücke. Ein leeres `home` ist ein leerer Startbildschirm. Der Startbildschirm sperrt nichts: Wer Apps einschränken will, nutzt „Nur bestimmte Apps“ oder nimmt die App aus der Liste. Was auf einem Tablet fehlt oder nicht erlaubt ist, entfällt dort und steht in der „Geräte-Einrichtung“.

„Alle Apps“ lässt nur das weg, und nichts anderes:

- Guppy selbst (seine Seiten stehen dort unter eigenem Namen),
- die Einstellungen von Android und die des Herstellers,
- den Play Store, die Google Play-Dienste, Googles Einrichtungsassistenten und das Menü der SIM-Karte,
- Tastaturen und Spracheingaben, die mit dem Tablet kamen: Ihr Symbol öffnet nur eigene Einstellungen,
- andere Startbildschirme,
- Androids Datei-App, wo „Meine Dateien“ sie öffnet,
- auf Schülertablets fremde Browser, sobald der Browser der Schule da ist (siehe „Apps“): Sonst öffneten Links sich an ihm und am Webfilter vorbei,
- bei „Nur bestimmte Apps“ alles, was nicht auf der Liste steht.

Tastaturen, Startbildschirme und Browser, die die Schule in `android.json` nennt, stehen immer dort.

In der „Geräte-Einrichtung“ lässt sich der Startbildschirm eines Tablets auch von Hand anordnen, auf dem Startbildschirm selbst und wie im Pixel Launcher: halten und ziehen, auch aus „Alle Apps“ und aus der Suche; auf ein anderes Symbol für einen Ordner, am Rand auf die nächste oder eine neue Seite, nach oben zum Wegnehmen. Alles geht auch ohne Ziehen über das Menü des Symbols. Anders als dort gibt es keine Lücken: Solange der Finger unten ist, zeigt der freie Platz, wo das Symbol landet. Das gilt nur auf diesem Tablet und bleibt über das Zurücksetzen. Ändert die Schule ihren eigenen Startbildschirm, gilt wieder der. Wer die Seite ohne „Fertig“ verlässt oder unterbrochen wird, findet beim nächsten Mal einen Entwurf vor. `android.json` bleibt unverändert. „Für die ganze Schule sichern“ schreibt die Datei `guppy-startseite.json`, die der Editor auf der Website als Vorschlag übernimmt. Außerhalb davon verschiebt langes Drücken nichts.

`app_sets` nennt Auswahlen wie „Klassenarbeit“, auf die eine Lehrkraft die Tablets aus dem Klassenraum beschränken kann. Die Regeln stehen in `android/config/API.md`.

### Apps

- `android.json` nennt jede App mit Paketname, Quelle und Signatur (SHA-256 des Zertifikats).
- Quellen sind F-Droid, eine feste Adresse des Herstellers oder der Schulserver.
- Apps von F-Droid lassen sich auf der Website suchen, nach Name und Zweck, deutsch und englisch. Kennung und Signatur trägt die Suche selbst ein. Dazu liegt eine kleine Liste neben den Seiten, die der Bau der Website aus dem signierten Index von F-Droid macht, bei jeder Veröffentlichung und einmal in der Woche.
- Installation und Updates laufen still. Eine APK mit anderer Signatur wird abgelehnt.
- Apps aus anderen Quellen (vom Hersteller oder etwa von APKPure) bringt die Schule als Datei selbst mit; ob sie die App verwenden darf, entscheidet und verantwortet sie: als APK oder als App in mehreren Teilen (APKS, XAPK, APKM). Für alle Tablets lädt sie die Datei auf der Seite „Tablets“ des Schulservers hoch. Für ein einzelnes Tablet steht in der „Geräte-Einrichtung“ unter „Apps“ der Knopf „App installieren“. Vor dem Installieren stehen dort Name, Version und Fingerabdruck der Signatur. Kennt die Liste der Schule die App, muss die Signatur stimmen. Eine von Hand installierte App bleibt über das Zurücksetzen.
- Das Tablet nimmt aus so einer Datei nur die Teile für seinen Prozessor, seinen Bildschirm und die Sprachen Deutsch, Englisch und die des Tablets. Alle Teile müssen von derselben App, Version und Signatur sein. Eine verschlüsselte APKM und eine App mit Zusatzdateien (OBB) lehnt es mit Begründung ab, bevor es etwas installiert.
- Eine APK für andere Prozessoren wird abgelehnt.
- `settings` gibt einer App die Einstellungen vor, die sie sich zentral vorgeben lässt.
- Die Lesezeichen aus `desktop.json` stehen auch in Brave und Chrome, im Ordner „Schule“, und überstehen das Zurücksetzen. `ManagedBookmarks` in den `settings` hat Vorrang.
- Empfohlener Browser ist Brave: Er folgt denselben Richtlinien wie Chrome, blockt Werbung und kommt ohne Google-Konto von einer festen Adresse. Nach jedem Zurücksetzen zeigt er ein bis zwei Begrüßungsseiten zum Wegtippen; eine Einstellung dagegen gibt es nicht.
- Der erste unterstützte Browser der App-Liste (Brave oder Chrome) öffnet alle Links. Ab dem nächsten Zurücksetzen, nachdem er installiert ist, sind auf Schülertablets alle Browser ausgeblendet, die die Schule nirgends nennt: weder in der App-Liste noch im Kiosk, auf dem Startbildschirm oder in einer App-Auswahl. Lehrertablets behalten alle.
- Jedes Tablet bekommt dieselbe Standardliste, auch ohne `android.json`: Brave mit Einstellungen für die Schule, PDF, Notizen, Kamera, Galerie, Rechner, Uhr, Kalender und Musik von Fossify, LibreTube (YouTube), LocalSend, ToonCraft (Trickfilm), ProCraft (Malen) und CapCraft (Videoschnitt). Honeydew (Musikstudio) ist mit seinen Klängen 800 MB groß und kommt nur auf Wunsch der Schule: ein Haken auf der Website oder `extra` (Entscheidung des Maintainers vom 28. Dezember 2026). Diese vier kommen als neueste Ausgabe von GitHub; Honeydew und ProCraft (330 MB) werden nach den anderen geladen, und fehlt der Platz, bleiben sie weg. CapCraft gibt es nur für 64 Bit. `add` ergänzt Apps, `remove` nimmt welche weg, `extra` holt die auf Wunsch, `apps` nennt stattdessen die ganze Liste. (Entscheidung des Maintainers vom 27. Dezember 2026.)
- Die Standard-Apps fragen nicht nach Rechten und öffnen ihre Dateien ohne Rückfrage. Die gleiche App von Android oder Google bleibt daneben stehen. In einen Kiosk kommen sie nur, wenn sie auf seiner Liste stehen.
- LocalSend trägt den Namen des Tablets wie auf Goldfish OS: „r204-07“, nach der Anmeldung „mia.muster (r204-07)“. Guppy trägt ihn über den Bedienungshilfen-Dienst ein, wenn LocalSend nach vorn kommt; ohne den Dienst bleibt der zufällige Name ([LOCALSEND.md](LOCALSEND.md)).
- Solange jemand das Tablet benutzen könnte, verschwindet keine App. Kommt eine neue mitten in der Stunde, blendet erst das nächste Zurücksetzen andere Browser aus. Sperren, Kiosk und Prüfung wirken weiter sofort. Ein neues Tablet setzt sich deshalb einmal von selbst zurück, sobald die Apps der Schule da sind, spätestens nach einer halben Stunde. Hat es bis dahin jemand benutzt, geschieht es mit dem nächsten Zurücksetzen.
- Updates starten nach dem Hochfahren mit zufälliger Wartezeit, damit nicht alle Tablets zugleich laden.
- Updates von Android selbst kommen nachts zwischen 1 und 5 Uhr von allein, auf jedem Tablet und ohne Einstellung. Die Geräte-Einrichtung, die Einstellungen von Guppy und der Schulserver zeigen Android und Guppy getrennt, mit Stand, Sicherheitsstand und wartendem Update, und warnen, wenn eine Android-Version keine Sicherheitsupdates mehr bekommt. „Jetzt aktualisieren“ gilt für beide ([ANDROID-UPDATES.md](ANDROID-UPDATES.md)). (Entscheidung des Maintainers vom 1. Januar 2027.)
- Zusätzlich sucht jedes Tablet einmal am Tag von selbst nach Einstellungen und Apps: am Ladegerät, in einem WLAN ohne Volumentarif und nur, wenn niemand damit arbeitet. War es eine Woche lang nie lange genug am Ladegerät, sucht es auch im Akkubetrieb, bei mehr als 50 % Ladung.

### Verwaltung am Gerät

„Geräte-Einrichtung“ öffnet sich mit dem Admin-Passwort oder dem Hauptpasswort. Dort stehen Raum, Nummer, Rolle, WLAN, Apps, Kiosk, Version, Update-Suche und „Aus der Verwaltung entfernen“. Wie in Goldfish OS ist das Admin-Passwort für den Unterricht da, das Hauptpasswort für alles. Beide haben mindestens 12 Zeichen und sind verschieden.

| Seite | Admin-Passwort | Nur Hauptpasswort |
| --- | --- | --- |
| Gerät | ansehen | Raum, Nummer, Rolle, `classroom.json` nachreichen, fehlende Rechte |
| WLAN | | alles |
| Apps | alles, auch Apps aus einer Datei und der Startbildschirm | |
| Nur bestimmte Apps | alles | |
| Benutzer | | alles |
| Server | ansehen, Einstellungen jetzt holen | verbinden und trennen |
| Schutz | ansehen | fehlende Rechte, USB-Debugging |
| Gerätetest | alles | |
| Verwaltung | zurücksetzen, neu starten | Androids Einstellungen, aus der Verwaltung entfernen |

- Was hier fehlt, richtet sich nach dem Zweck: Aufstellen, Netz, Konten und Sicherheit verlangen das Hauptpasswort, im Zweifel auch alles andere.
- Jede Aktion prüft das Recht selbst. Was das Hauptpasswort verlangt, bleibt sichtbar und nennt den Grund.
- Kein Passwort ändert sich auf dem Tablet. Neue kommen vom Schulserver, jedes für sich, oder mit einer neuen Einrichtung.
- Fehlversuche zählen für beide gemeinsam und führen zur selben Wartezeit.
- Androids Einstellungen öffnen sich nur mit dem Hauptpasswort, auch auf dem Weg in die Geräte-Einrichtung.

### Weitere Benutzer

Wie in Goldfish OS gibt es neben dem gemeinsamen Konto „Schule“ weitere Konten für Personen, die auf dem Gerät Dateien behalten wollen. Jedes ist ein eigener Benutzer von Android.

- **Anlegen und entfernen:** nur in „Geräte-Einrichtung“, Seite „Benutzer“, mit Name und Passwort. Ohne Passwort entsteht kein Konto. Android legt den Benutzer im Hintergrund an, dessen Guppy setzt das Passwort, und erst dann erscheint er in der Liste; geht etwas schief, wird er sofort wieder gelöscht. Wer entfernt, löscht alles darin.
- **Anzahl:** legt der Hersteller fest. Lässt Android keinen weiteren zu, steht der Grund auf der Seite.
- **Beim Start:** Gibt es nur „Schule“, ist es ohne Frage angemeldet. Gibt es mehrere Konten, fragt das Gerät nach dem Start und nach jedem Abmelden „Wer meldet sich an?“. `"login": "screen"` in `device.json` zeigt diese Seite auch ohne weitere Konten. „Schule“ braucht kein Passwort, bei den anderen fragt Androids eigene Seite. Vor Android 16 beendet Guppy dafür kurz seine Bedienungshilfe in „Schule“, sonst nimmt die Passwortseite von Android 11 keine Tasten an; nach einer Einrichtung ohne Kabel dauert der Wechsel deshalb rund 20 Sekunden, wenn der Schalter an ist. Bei „Nur bestimmte Apps“ kommt die Frage nicht.
- **Im weiteren Konto:** derselbe Startbildschirm, aber keine Einschränkung für Schüler, kein Zurücksetzen, kein neuer Tag, kein Klassenraum, kein „Meine Dateien“ und keine „Geräte-Einrichtung“. Es gilt nur, was immer gilt: kein Werksreset, kein abgesicherter Modus, keine neuen Benutzer, Guppy bleibt. Regeln für Schüler, die Android nur für das ganze Gerät kennt, ruhen, solange das Konto vorn ist.
- **Lehrkräfte:** sehen „Kein Bild: keine Sitzung“ und sperren nur „Schule“, wie in Goldfish OS.
- **Von der Schule** bekommt es Startbildschirm, Lesezeichen, Farben und Hintergrund und die Apps der Liste, bei jedem Öffnen des Startbildschirms neu. Schlüssel, WLAN-Passwort, Admin-Passwort, Hauptpasswort und Kopplung bleiben im gemeinsamen Konto.

### Konfiguration

Die App liest die vorhandenen Dateien von Goldfish OS. Neu ist nur `android.json`.

| Datei | Inhalt auf dem Tablet |
| --- | --- |
| `device.json` | Raum, Nummer, Rolle (`"role": "teacher"`) |
| `admin.json` | Admin-Passwort und Hauptpasswort, gespeichert nur als Hash |
| `network.json` | WLAN |
| `classroom.json` | Schulschlüssel. Ein Schülertablet behält davon nur den öffentlichen Teil, ein Lehrertablet auch den privaten, verschlüsselt mit dem Android Keystore |
| `netdrives.json` | Dienste für „Meine Dateien“ |
| `desktop.json` | Lesezeichen und Hintergrundbild |
| `server.json` | Kopplung mit dem Schulserver |
| `android.json` | Apps, Kiosk, Startbildschirm, App-Auswahlen, Konten für den Geräteschutz |

```json
{
  "version": 1,
  "apps": [
    { "package": "org.localsend.localsend_app", "source": "fdroid" },
    {
      "package": "org.example.app",
      "source": "https://downloads.example.org/app.apk",
      "signer": "SHA-256 des Zertifikats",
      "settings": { "IncognitoModeAvailability": 1 }
    }
  ],
  "kiosk": { "enabled": false, "packages": [] },
  "factory_reset_accounts": []
}
```

## Web-Installer

Eine statische Seite richtet Tablets über USB ein. Sie läuft in Chrome und Edge auf Windows, macOS, Linux und ChromeOS sowie in Chrome auf Android.

### Ablauf für die Schule

1. Tablet zurücksetzen und den Assistenten ohne Google-Konto abschließen.
2. USB-Debugging einschalten und das Tablet anstecken.
3. Auf der Seite „Tablet verbinden“ wählen und am Tablet „Zulassen“ antippen.
4. Admin-Passwort, Hauptpasswort, Raum und Nummer eintragen, auf Wunsch das WLAN. Alles andere hat einen Standard und lässt sich auf derselben Seite ändern. Gespeicherte Dateien lassen sich laden.
5. „Einrichten“ klicken. Die Seite zeigt jeden Schritt mit Ergebnis.
6. Nächstes Tablet anstecken. Die Nummer zählt hoch, die Einstellungen bleiben bis zum Schließen der Seite erhalten.

Zum Schluss bietet die Seite `inventory.csv` mit Name, Modell, Seriennummer, Version und Datum an. Die Konfiguration verlässt den Browser nur über das USB-Kabel.

**Dokumentation:** Auf derselben Website steht unter `docs/` eine Seite je Thema, deutsch und englisch: Einrichten, Einstellungen, Alltag, Klassenraum, Schulserver. Auf den Seiten der Einstellungen lässt sich die jeweilige Datei gleich bearbeiten und einzeln speichern. Die Bilder kommen aus `docs/screenshots` und sind damit so aktuell wie die Tests. Das ist vorerst nur gebaut und mit keiner Schule erprobt.

### Schritte des Installers

`APP` steht für `io.github.wi_wissen.goldfish`.

```sh
# 1. Voraussetzungen: keine Konten, ein Benutzer, kein Device Owner
dumpsys account
pm list users
dpm list-owners

# 2. Die APK wird über Tango installiert, danach:
dpm set-device-owner APP/.admin.AdminReceiver

# 3. Rechte
cmd appops set APP PROJECT_MEDIA allow
cmd appops set APP MANAGE_EXTERNAL_STORAGE allow
pm grant APP android.permission.WRITE_SECURE_SETTINGS

# 4. Konfiguration, einmal je Datei, Inhalt über die Standardeingabe
content write --uri content://APP.setup/device.json

# 5. Abschluss: prüfen, zurücksetzen, USB-Debugging sperren
am broadcast -n APP/.setup.FinishReceiver
```

- Den Bedienungshilfen-Dienst für Fernsteuerung und Ersatz-Bildschirmbild schaltet die App mit `WRITE_SECURE_SETTINGS` selbst ein.
- `content://APP.setup` und `FinishReceiver` nehmen nur Aufrufe der ADB-Shell an und schließen nach der Einrichtung.
- Jeder Schritt prüft sein Ergebnis. Bei einem Fehler nennt die Seite Ursache und Abhilfe, ein neuer Versuch setzt am selben Schritt an.

## APK und Veröffentlichung

- **Bau:** GitHub Actions baut und testet jeden Push. Der dauerhafte Schlüssel signiert jede geänderte App von `main`, deren Tests bestanden sind (`testing`). Eine stabile Version startet der Maintainer von Hand; Tag und Release macht der Ablauf selbst.
- **Signatur:** Ein dauerhafter Schlüssel liegt als GitHub Secret und als verschlüsselte Offline-Kopie beim Maintainer. Alle Updates tragen dieselbe Signatur.
- **Bezug:** stabile Versionen als GitHub Release mit `SHA256SUMS`, Testversionen nur auf der Website. Der Installer liefert dieselbe APK von seiner eigenen Adresse.
- **Kanäle:** `stable` und `testing`, wie bei Goldfish OS. Eine stabile Version gibt nur der Maintainer frei. Solange es keine gibt, bekommt jedes Tablet die Testversion.
- **QR-Einrichtung:** Die Aktivitäten für `GET_PROVISIONING_MODE` und `ADMIN_POLICY_COMPLIANCE` sind von Anfang an enthalten. Der Antrag auf Googles Freigabeliste nutzt die erste signierte Version.

## Klassenraum in beide Richtungen

Jedes Lehrergerät sieht und steuert jedes Schülergerät, gleich ob Android oder Goldfish OS.

| Lehrergerät | Schüler: Goldfish OS | Schüler: Android |
| --- | --- | --- |
| Goldfish OS | vorhanden | Etappe 2 und 3 |
| Android | Etappe 4 | Etappe 4 |

### Protokoll

Maßgeblich ist der Code in `goldfish-os/classroom/`, vor allem `goldfish_classroom.py` und `goldfish_rfb.py`.

| Teil | Festlegung |
| --- | --- |
| Finden | mDNS `_goldfish-classroom._tcp`, TXT `room`, `seat`, `boot` |
| Verbindung | SSH auf Port 47100, Benutzer `goldfish-classroom`, nur Ed25519 |
| Anmeldung | Schulschlüssel oder Zertifikat mit Principal `goldfish-classroom` |
| Gerät ausweisen | Host-Zertifikat auf den Gerätenamen, signiert mit dem Schulschlüssel: vom Schulserver, oder ohne ihn einmal vom Tablet selbst, das den privaten Schlüssel danach löscht. Ein neuer Name braucht ein neues ([Protokoll](SETUP-PROTOCOL.md#the-classrooms-certificate)) |
| Steuerkanal | SSH ohne Befehl: eine JSON-Zeile, danach `size` Bytes Daten |
| Große Ansicht | SSH-Befehl `view watch` oder `view control`, danach RFB 3.8 |
| Lehrerbild | SSH-Befehl `view show`, danach RFB in Gegenrichtung |

Android-Geräte ergänzen ihre `state`-Nachricht um zwei Felder. Die Klassenraum-App von Goldfish OS blendet damit aus, was ein Gerät nicht anbietet; fehlen die Felder, gilt der bisherige Umfang.

```json
{ "platform": "android", "features": ["lock", "internet", "webfilter", "drives", "localsend", "storage", "media", "reboot", "reset", "kiosk", "sign", "show", "control"] }
```

Neu sind zwei Befehle: `{"cmd": "reset"}` und `{"cmd": "kiosk", "packages": ["…"], "minutes": 60}`.

### Bildschirmbild auf Android

- **Aufnahme:** MediaProjection, freigegeben durch den Installer oder durch die App selbst als Geräteinhaber. Der Bedienungshilfen-Dienst liefert Einzelbilder, wenn die Aufnahme nicht läuft.
- **Hinweis:** „Fernansicht aktiv“ steht auch ohne den Bedienungshilfen-Dienst über jeder App. Android blendet ihn dann über einigen eigenen Seiten aus, zum Beispiel bei der Frage nach einer Berechtigung. So lange geht kein Bild hinaus, die Lehrkraft sieht „Pausiert: Android zeigt gerade eine eigene Seite“.
- **Übersicht:** WebP mit 480 Pixeln Breite, höchstens ein Bild pro Sekunde und nur bei Änderungen.
- **Große Ansicht:** volle Auflösung, höchstens 5 Bilder pro Sekunde, etwa 1 Mbit/s.
- **Steuern:** Tippen, Wischen und Text über den Bedienungshilfen-Dienst. Rechtsklick entspricht langem Drücken, `Esc` entspricht Zurück.
- Ohne verbundenes Lehrergerät läuft keine Aufnahme.

### Funktionsvergleich

| Funktion | Goldfish OS | Android | Umsetzung auf Android |
| --- | --- | --- | --- |
| Kachel, Ansehen, Steuern | ja | ja | siehe oben |
| Bildschirm sperren | ja | ja | Sperrseite im Lock Task Mode |
| Internet sperren | ja | ja | lokaler VPN-Dienst, Schulnetz bleibt erreichbar |
| Webfilter | ja | ja | Richtlinien `URLBlocklist` und `URLAllowlist` in Chrome und Brave, kein Inkognito; andere Browser und LibreTube pausieren, weil sie die Listen nicht kennen. Danach gelten wieder genau die `settings` der Schule |
| Netzlaufwerke sperren | ja | ja | „Meine Dateien“ trennt und verweigert die Anmeldung |
| LocalSend sperren | ja | ja | App wird ausgesetzt |
| USB-Speicher und Mediengeräte sperren | ja | ja | `DISALLOW_MOUNT_PHYSICAL_MEDIA`, `DISALLOW_USB_FILE_TRANSFER` |
| Meldungen (Frage, Fertig, …) | ja | ja | „Melden“ auf dem Startbildschirm, solange eine Lehrkraft verbunden ist, auch ohne Fernansicht; dazu die Kachel „Melden“ in den Schnelleinstellungen, über jeder App; während der Fernansicht führt ein Tippen auf „Fernansicht aktiv“ dorthin |
| Bildschirm zeigen | ja | ja | Vollbild oder Fenster |
| Neu starten | ja | ja | `DevicePolicyManager.reboot` |
| Zurücksetzen ohne Neustart | nein | ja | neuer Befehl `reset` |
| Kiosk aus dem Klassenraum | nein | ja | neuer Befehl `kiosk` |
| Ausschalten, Einschalten | ja | nein | Bildschirm sperren ersetzt das Ausschalten |

### Lehrertablet

- **Übersicht:** Kacheln nach Platz, große Ansicht, „Alle Geräte“ mit denselben Schaltern und Bezeichnungen wie in Goldfish OS.
- **Eigenen Bildschirm zeigen:** Die Lehrkraft bestätigt die Android-Abfrage. Das Bild wird einmal kodiert und geht an alle Geräte, höchstens 2 Mbit/s pro Gerät.
- **Rechte:** Ein festes Lehrertablet nutzt den Schulschlüssel; kommt er verschlossen vom Schulserver, fragt „Klassenraum“ einmal nach dem Admin-Passwort. Andere Tablets erhalten nach der Anmeldung am Schulserver ein Zertifikat, das um Mitternacht endet. „Klassenraum“ steht auf jedem Gerät mit Schulschlüssel und Schulserver unter „Alle Apps“; ohne Lehrerrechte öffnet er nur die Seite „Als Lehrkraft anmelden“, die zur Anmeldung führt und nichts vom Raum zeigt. Auf diesen Geräten öffnet ihn ein Admin-Passwort nicht, von derselben Seite führt aber ein Weg zur „Geräte-Einrichtung“. Im Dock steht er nur für Lehrkräfte.
- **Schutz:** Das Lehrertablet verlangt eine Bildschirmsperre. Es gehört niemandem allein: Abmelden, Neustart und ein neuer Tag leeren es wie ein Schülertablet. Bildschirmsperre, Rolle, Schulschlüssel, Kopplung und Konfiguration bleiben, danach ist der Klassenraum sofort wieder bereit.

## Meine Dateien

Die Anmeldung verbindet Laufwerke in der laufenden Gastsitzung. Das Konto auf dem Tablet wechselt dabei nicht.

- **Anmelden:** Dienst wählen, Benutzername und Passwort eingeben oder „Ohne Anmeldung weiter“. Der Startbildschirm zeigt danach den Namen oder „Gast“.
- **Laufwerke:** SMB und WebDAV aus `netdrives.json`, darunter Schulserver, Windows-Freigaben, Nextcloud und LernSax.
- **Dateien ansehen:** Ein Tipp auf ein Laufwerk öffnet Androids eigene Datei-App (DocumentsUI) an dieser Stelle. Dort lassen sich Dateien öffnen, kopieren, verschieben, umbenennen, löschen und auf dem Laufwerk suchen, daneben steht der Speicher des Tablets. Guppy sucht die App bei jedem Tipp. Fehlt sie, weil ein Hersteller sie entfernt hat, zeigt Guppy die Laufwerke auf einer eigenen, einfachen Seite. Der Gerätetest nennt, was das Tablet benutzt. Auf dem Startbildschirm steht nur „Meine Dateien“, nicht noch einmal die Datei-App; ohne eingerichtete Laufwerke bleibt die Datei-App dort.
- **Suche:** Guppy geht die Ordner des Laufwerks durch, höchstens 15 Sekunden, 2.000 Ordner und 200 Treffer, und sagt es, wenn nicht alles durchsucht wurde. Abmelden beendet sie. Innerhalb eines Laufwerks verschiebt der Server selbst.
- **Im Kiosk:** „Meine Dateien“ gibt es dort nur, wenn die Liste des Kiosks es nennt, als `io.github.wi_wissen.goldfish`. Eine Prüfung mit einer einzigen App hat also keinen Weg zu Dateien: Guppy hält die Datei-App und damit Androids Dateidialog so lange an, ab Android 15 auch Androids Fotoauswahl. Auf älteren Versionen gehört sie zu einem Teil von Android, der sich nicht anhalten lässt; dort schließt Guppys Bedienungshilfe sie sofort wieder. In jedem Kiosk schließt sie auch Apps außerhalb der Liste, die anderen ihre Dateien anbieten, zum Beispiel Google Fotos: Android ließe sie im Fenster der erlaubten App zu. Steht „Meine Dateien“ in der Liste, bleiben nur Androids eigener Dateidialog und seine Fotoauswahl offen. Auch ein schon offener Dateidialog schließt sich. Was eine App bei sich selbst speichert, bleibt. Lässt sich die Datei-App auf einem Tablet nicht anhalten, sagen das der Gerätetest und die Seite „Kiosk“. Nach dem Ende des Kiosks oder einem Neustart ist sie wieder da. Steht es in der Liste, erlaubt Guppy die Datei-App mit. Apps außerhalb der Liste öffnen sich auch von dort nicht. Ausnahme ist Androids einfacher Textbetrachter; er zeigt nur die angetippte Datei.
- **In den Apps:** Ein `DocumentsProvider` zeigt jedes Laufwerk im Dateidialog von Android, zum Öffnen und Speichern. Für Apps ohne diesen Dialog gibt es „In Meine Dateien speichern“ im Teilen-Menü.
- **Passwort:** bleibt nur im Arbeitsspeicher und wird nach einem Fehler nicht an weiteren Laufwerken probiert.
- **Abmelden:** fragt einmal und sagt dabei, dass das Tablet danach geleert wird. Dann wartet es laufende Übertragungen ab, trennt die Laufwerke und setzt das Tablet ohne weitere Frage hinter der Abdeckung zurück, auch wenn die App dabei abstürzt. Endet eine Anmeldung anders (Absturz, gesperrte Laufwerke), sagt es der Startbildschirm und lässt niemanden mehr an die Apps: Dieselbe Person meldet sich wieder an und findet alles vor, für alle anderen, auch für Gäste, wird das Tablet vorher geleert. In einer Stunde mit gesperrten Laufwerken oder festgelegten Apps arbeitet die Person bis zu deren Ende weiter. Ein Neustart meldet immer ab.
- **Noch nicht gespeichert:** Startbildschirm und „Meine Dateien“ zeigen Dateien, die noch unterwegs sind oder die das Laufwerk nicht angenommen hat, mit Name und „Erneut versuchen“. Sie bleiben bis zum Abmelden erhalten, und das Tablet versucht es von selbst wieder, wenn Netz oder Laufwerk zurück sind. Vor jedem Zurücksetzen versucht das Tablet es hinter der Abdeckung noch höchstens 30 Sekunden. Geht etwas verloren, sagt es der nächste Startbildschirm ohne Namen.
- **Darstellung:** Hell oder dunkel, Akzentfarbe und Hintergrundbild kommen aus `.goldfish.json` im persönlichen Laufwerk, mit denselben Prüfregeln wie in Goldfish OS. Was es nur auf Android gibt (eigene Hintergründe, freie Farbe, Farbe aus dem Bild, Icons in der Farbe), steht daneben in `.guppy.json`. Es gilt zuerst `.guppy.json`, dann `.goldfish.json`, dann `desktop.json` der Schule. Ab Android 12 nehmen auch andere Apps, die Androids eigene Farben nutzen, die gewählte Farbe an: Androids Hintergrundbild hinter dem Startbildschirm ist dafür ein Bild in einem ruhigen Ton dieser Farbe, auf dem Sperrbildschirm steht das gewählte Bild. Android 11 kennt das nicht.
- **App-Icons:** die echten Icons der Apps, alle in derselben Form. Auf Wunsch als Zeichnung in der Farbe, was die Schule mit `themed_icons` in `android.json` vorgeben und jede Person bis zum Zurücksetzen ändern kann: zuerst die der App, dann die von Lawnicons, dann eine berechnete, sonst bleibt das Original.
- **Startbildschirm:** nach dem Vorbild des Pixel Launchers auf einem Tablet: oben eine Karte mit Person, Gerät, An- oder Abmelden und „Melden“, auf Lehrertablets „Klassenraum“ (auf Handys in einer Karte, auf Tablets in zwei Feldern nebeneinander), darunter die Icons im Raster, unten ein Dock (Klassenraum auf Lehrertablets, „Meine Dateien“ und bis zu vier Apps). Wischen nach oben zeigt alle Apps, die Bewegung folgt dem Finger; die Suche findet auch Lesezeichen und Seiten der Einstellungen. Ein Pfeil dafür erscheint nur mit TalkBack, Schaltersteuerung oder Tastatur. Langes Drücken auf eine App zeigt ihre eigenen Kurzbefehle, auf eine freie Stelle „Hintergrund und Stil“. Der Vergleich mit dem Pixel Launcher steht in `docs/LAUNCHER.md`. Wischen nach unten öffnet Benachrichtigungen und Schnelleinstellungen von Guppy. Nichts lässt sich verschieben oder entfernen. Im Kiosk gibt es nur die erlaubten Apps.
- **Leiste am oberen Rand:** gehört Guppy (Entscheidung vom 28. Dezember 2026), auf jedem Tablet dieselbe.
  - *Auf dem Startbildschirm* zeichnet Guppy sie ganz: Uhrzeit, Gerät und Person, eine erhobene Meldung, ein Zeichen je Sperre, neue Benachrichtigungen, WLAN und Akku, in der Mitte „Fernansicht aktiv“, solange jemand zusieht. Auf Handys stehen Gerät und Person nur auf der Karte darunter, das Datum in der geöffneten Ansicht. Tippen oder Wischen vom Rand öffnet Benachrichtigungen und Schnelleinstellungen. Beim Wischen kann Androids Leiste kurz durchscheinen.
  - *In anderen Apps* bleibt Androids Leiste mit Uhr, WLAN und Akku zu sehen, sie lässt sich aber nicht herunterziehen; darin stehen die Zeichen von Guppy. Mit dem Bedienungshilfen-Dienst öffnet Ziehen links die Benachrichtigungen und rechts die Schnelleinstellungen von Guppy. Ohne ihn bekommt keine App die Berührungen in dieser Leiste: Dann hängt in der Mitte darunter ein kleiner Griff (72 × 20 dp), der beides öffnet. Solange jemand zusieht, ist „Fernansicht aktiv“ dieser Griff. Apps im Vollbild haben weder Leiste noch Griff, „Fernansicht aktiv“ bleibt.
  - *Schnelleinstellungen:* was die Lehrkraft gesperrt hat, mit Namen und Bedeutung (nichts davon lässt sich hier aufheben), Helligkeit, Lautstärke, Mitdrehen, dunkles Design, „Melden“, WLAN (nur Anzeige), An- und Abmelden, Akku.
  - *Benachrichtigungen:* nur die der erlaubten Apps, als Karte für einige Sekunden mit einem kurzen Ton und in der Liste. Fehlt Guppy der Zugriff darauf, sagt die Liste das, sonst fragt niemand danach.
  - Die App darunter läuft weiter. Zurück, „Home“, ein Tippen daneben und das Ausschalten des Bildschirms schließen die Ansicht. Auf der Sperrseite, unter dem Bild der Lehrkraft und beim Zurücksetzen gibt es sie nicht; mit „Nur bestimmte Apps“ fehlt darin der Weg zu den Einstellungen.
- **Einstellungen:** ein Icon unter den Apps öffnet die Seite für alle: Konto, Ton und Helligkeit, Display, Zurücksetzen, Über dieses Tablet und, mit Admin-Passwort, die Geräte-Einrichtung. Im Kiosk fehlt das Icon; dort führt die Marke „Nur bestimmte Apps“ zu Zurücksetzen und Geräte-Einrichtung.
- **Ton und Helligkeit:** Lautstärke, Helligkeit und das Mitdrehen des Bildes; WLAN und Akku werden nur angezeigt. Dieselben Regler stehen in den Schnelleinstellungen. Das Zurücksetzen stellt alles auf die Vorgabe; was ein Schüler sonst in Android ändern kann und was davon bleibt, steht in [LOCK-TASK.md](LOCK-TASK.md). Der Schalter für das Mitdrehen fehlt, solange die App die Systemeinstellungen nicht ändern darf.
- **Display:** Hell oder dunkel, Farbe und Hintergrund, in den Einstellungen. Hell oder dunkel gilt nach der Einrichtung über USB für das ganze Tablet, auch für andere Apps; ohne das Recht dafür, also nach der Einrichtung mit QR-Code, gibt es kein dunkles Design, auch nicht in Guppy: Es sieht aus wie die anderen Apps, und die „Geräte-Einrichtung“ sagt, wie es sich über USB nachrüsten lässt. Vorgabe ist die Wahl der Schule, sonst hell. Die Wahl einer angemeldeten Person liegt auf ihrem Laufwerk, die eines Gastes gilt bis zum Zurücksetzen, auch auf Lehrertablets. Dazu Schriftgröße und Vergrößern durch dreimaliges Tippen für das ganze Tablet, bis zum Abmelden oder Zurücksetzen; nach der Einrichtung mit QR-Code nur die Schriftgröße.

## Bildschirm und Tastatur

Einen eigenen Desktop-Modus gibt es nicht (Entscheidung vom 27. Dezember 2026). An einem angeschlossenen Bildschirm zeigt das Tablet, was Android selbst mitbringt, meist sein eigenes Bild; mit Tastatur und Maus bleibt der Startbildschirm derselbe.

- **Sperre und Abdeckung** gelten auf allen Bildschirmen.
- **Klassenraum:** Übersicht und große Ansicht zeigen den Bildschirm, auf dem gerade gearbeitet wird.

## Etappen

Eine Etappe ist fertig, wenn ihre Abnahme auf einem echten Tablet gelingt. Erst danach beginnt die nächste.

| Etappe | Inhalt | Abnahme |
| --- | --- | --- |
| 0. APK-Grundlage | Repo, App-ID, Signatur, GitHub Actions, Device-Owner-Gerüst, QR-Aktivitäten | Eine signierte APK aus dem Release wird per ADB Device Owner und aktualisiert sich ohne Datenverlust |
| 1. Gerätemanager und Web-Installer | Zurücksetzen, Schutz, Kiosk, Apps, Geräte-Einrichtung, Installer | Ein zurückgesetztes Tablet ist über Chrome eingerichtet; nach dem Neustart sind Testdateien, Browserverlauf und App-Daten weg; alles läuft ohne Server |
| 2. Schülergerät | mDNS, SSH, Übersicht, Ansehen, Steuern, Sperren, Meldungen | Das Tablet erscheint als Kachel in der Klassenraum-App von Goldfish OS und lässt sich ansehen, steuern und sperren, auch nach einem Neustart |
| 3. Lehrerbild und Sperren | Bildschirm empfangen, Internet, Webfilter, LocalSend, USB | Der Lehrerrechner zeigt sein Bild gleichzeitig auf Laptop und Tablet; jeder Schalter wirkt und endet beim Neustart |
| 4. Lehrertablet | Übersicht, Ansehen, Steuern, Sperren, eigenen Bildschirm zeigen | Das Lehrertablet steuert ein Goldfish-Gerät und ein Tablet und zeigt beiden sein Bild |
| 5. Meine Dateien | SMB, WebDAV, Dateidialog, Teilen-Menü, Darstellung | Eine Datei wird auf dem Laptop gespeichert, auf dem Tablet bearbeitet und liegt danach auf dem Laufwerk; nach dem Abmelden ist nichts mehr auf dem Tablet |
| 6. Schulserver | Kopplung, Lehreranmeldung, Einstellungen vom Server | Eine Lehrkraft steuert nach der Anmeldung bis Mitternacht |
| 7. Große Zahl | QR-Einrichtung, APK-Verteilung im Schulnetz, Geräteliste | 16 Tablets laufen eine Woche im Unterricht; danach Ausbau in Stufen |

## Gerätetest vor Etappe 1

Dieser Test entscheidet, welches Tabletmodell gekauft wird. Er läuft an einem einzelnen Gerät.

- [ ] Device Owner lässt sich per ADB setzen
- [ ] Bildschirmaufnahme startet nach einem Neustart ohne Abfrage
- [ ] Bedienungshilfen-Dienst bleibt nach einem Neustart aktiv
- [ ] Alle Apps der Liste lassen sich leeren
- [ ] Reset-Sperre wirkt in den Einstellungen und über das Recovery-Menü
- [ ] Sperrseite lässt sich nicht verlassen

## Arbeitsregeln für die Umsetzung

- Etappen der Reihe nach umsetzen und die Abnahme mit Protokoll oder Screenshot zeigen.
- Techniken vor dem Einbau an der aktuellen Dokumentation prüfen. Funktioniert etwas nicht, Befund und Alternative vorlegen.
- Änderungen am Klassenraum-Protokoll gehen zuerst in `goldfish-os`, abwärtskompatibel und mit Test.
- Schlüssel, Passwörter und WLAN-Daten kommen nie ins Repo oder in Protokolle.
- Bezeichnungen, Farben und Symbole stammen aus Goldfish OS.
- Antworten an den Maintainer auf Deutsch, kurz und konkret.

## Grundlagen

- [Goldfish OS](https://github.com/wi-wissen/goldfish-os), Stand 24. Dezember 2026
- [Android: Lock Task Mode](https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode) und [Geräteschutz nach Reset](https://developer.android.com/work/dpc/security)
- [Tango](https://tango-adb.github.io/docs/), ADB im Browser
- [droidVNC-NG](https://github.com/bk138/droidVNC-NG), Vorbild für Bildschirmfreigabe und Fernsteuerung
