# Gerätetest

Dieser Test entscheidet, welches Tabletmodell gekauft wird. Er läuft an **einem** Gerät und dauert etwa eine
Stunde. Danach folgt ein zweiter Teil mit den Systemen der Schule. Alles davor ist nur an simulierten Tablets und Emulatoren geprüft.

**Achtung:** Der Test löscht alles auf dem Tablet. Schritt 5 (Recovery-Menü) kann es sperren: nur mit einem
Google-Konto beginnen, dessen Passwort bekannt ist.

## Vorher

- Ein Tablet ab Android 11, das zurückgesetzt werden darf, und ein USB-Kabel, das Daten überträgt.
- Ein Computer mit Chrome oder Edge und der Seite zum Einrichten.
- `admin.json`, `network.json` und `android.json` mit zwei Apps, zum Beispiel LocalSend und Chrome. Für
  Schritt 5 steht in `factory_reset_accounts` die Nummer eines eigenen Google-Kontos. Android übernimmt neue
  Konten manchmal erst nach 72 Stunden. „OEM-Entsperrung“ in den Entwickleroptionen muss aus sein.
- Diese Angaben notieren: Modell, Android-Version, Sicherheitsstand, Oberfläche des Herstellers.

## Ablauf

| Nr. | Prüfen | So geht es | Bestanden, wenn |
| --- | --- | --- | --- |
| 1 | Device Owner per ADB | Tablet zurücksetzen, Assistent ohne Konto, USB-Debugging ein, auf der Seite einrichten | alle sechs Schritte grün sind und der Startbildschirm erscheint |
| 2 | Apps leeren | In jeder App der Liste etwas anlegen, Datei in Downloads, Foto machen, Seiten im Browser öffnen, neu starten | nichts davon übrig ist |
| 3 | Bildschirmaufnahme | „Geräte-Einrichtung“ → Gerätetest, neu starten, noch einmal öffnen | die Aufnahme ohne Abfrage startet |
| 4 | Bedienungshilfe | dieselbe Seite nach dem Neustart, auch nach einer Nacht ohne Strom | der Dienst als aktiv gezeigt wird |
| 5 | Reset-Sperre | „Geräte-Einrichtung“ → Android-Einstellungen → Zurücksetzen; danach im Recovery-Menü „Wipe data“ | es in den Einstellungen gesperrt ist und das Tablet nach dem Recovery-Reset das Google-Konto verlangt |
| 6 | Sperrseite | auf der Testseite „Sperrseite zeigen“; Home, Zurück, Letzte Apps, Leiste oben, Ein/Aus-Taste, Tastatur, Neustart versuchen | keine Eingabe sie verlässt |
| 7 | Monitor | einen Monitor anstecken, eine App öffnen, „Sperrseite zeigen“ | auch der Monitor gesperrt ist |
| 8 | Update | einen Release Candidate, dann den nächsten installieren | Raum, Nummer und Einstellungen bleiben |
| 9 | Android-Einstellungen | als Schüler: an der Leiste oben ziehen, Einstellungs-Links aus den Apps; dreimal neu starten und wiederholen; danach „Geräte-Einrichtung“ → Android-Einstellungen | Schüler keine Seite der Einstellungen bedienen können, das Tablet jedes Mal normal startet und der Admin hineinkommt |
| 10 | Websites | Gerätetest: Zeile „Android System WebView“; ein Lesezeichen öffnen, anmelden (mit dem Finger und, falls vorhanden, mit dem Stift ins Feld tippen), eine Datei hochladen und eine laden | die Version mindestens 120 ist und alles klappt |

Schritt 5 zuletzt machen: Danach muss das Tablet neu eingerichtet werden.

## Ergebnis

```text
Modell:            Android:            Sicherheitsstand:
1 Device Owner     [ ]   5 Reset-Sperre Einstellungen [ ]   Recovery [ ]
2 Leeren           [ ]   6 Sperrseite                 [ ]
3 Aufnahme         [ ]   7 Monitor                    [ ]
4 Bedienungshilfe  [ ]   8 Update                     [ ]
9 Einstellungen zu [ ]   10 Websites                  [ ]
WebView-Version:
Auffälligkeiten:
```

- Fehlt 1, 2, 5 oder 6, eignet sich das Modell nicht.
- Fehlt 3, zeigt der Klassenraum nur Einzelbilder. Fehlt 4, geht auch das Steuern nicht.
- Fehlt 9, können Schüler das Tablet verstellen: vor dem Kauf melden, welche Seite offen war.
- Fehlt 7, keinen Monitor an die Tablets anschließen und es melden.
- Fehlt 10, ist meist WebView veraltet. Der Play Store aktualisiert es, ohne Google-Konto vielleicht niemand. Die Regeln
  der Schule gelten auch mit einer alten Version, aber neuere Websites können streiken und Sicherheitslücken bleiben offen.
- Legt Googles Tastatur beim Tippen eine Seite zum Ausprobieren des Stifts über das Feld: schließen, notieren, ob sie nach dem Zurücksetzen wiederkommt.

Schlägt das Einrichten fehl, nennt die Seite Ursache und Abhilfe. Unter „Antwort des Tablets“ steht der Text
für einen Bericht; er enthält keine Kontonamen und keine Konfiguration.

## Mit den Systemen der Schule

Das hat noch niemand geprüft: Die Tests im Projekt kennen nur Samba, Apache und die Serversoftware von Goldfish OS,
kein echtes Schulnetz. Was die Schule nicht nutzt, entfällt. Die Teile kommen nach und nach in die App; geprüft wird,
was die installierte Version schon anbietet.

**Nur mit Testkonten und Wegwerf-Ordnern arbeiten, nie mit echten Dateien.**

| Nr. | Prüfen | So geht es | Bestanden, wenn |
| --- | --- | --- | --- |
| A | Zurücksetzen, oft | zehnmal: Dateien in Downloads, Bilder und Dokumente legen, neu starten | jedes Mal alles weg ist und danach die Anmeldung oder der Startbildschirm kommt, nie der Sperrbildschirm von Android. Ein Emulator hat einmal vier Dateien behalten |
| B | Windows-Freigabe | in „Meine Dateien“ anmelden, eine Datei öffnen, ändern, speichern; danach am Computer nachsehen | die Änderung dort steht |
| C | Falsches Passwort | einmal falsch anmelden, danach richtig | die Anmeldung danach klappt und das Konto nicht gesperrt ist |
| D | Verknüpfung auf einer Windows-Freigabe | am Computer einen Ordner `Testziel` mit einer Datei anlegen und daneben eine Verknüpfung darauf: `mklink /J Testlink Testziel` (auf dem Server). `Testlink` am Tablet löschen, dann einen Ordner löschen, in dem so eine Verknüpfung liegt | die Datei in `Testziel` noch da ist |
| E | Ordner löschen | auf der Windows-Freigabe einen gewöhnlichen Ordner mit Inhalt am Tablet löschen | er weg ist. Verweigert das Tablet es, bitte melden |
| F | Nextcloud oder LernSax | wie B | die Änderung dort steht |
| G | Schulserver | mit `server.json` einrichten, neu starten; als Lehrkraft anmelden | das Tablet in der Geräteliste des Servers steht und der Klassenraum bis Mitternacht geht |
| H | Klassenraum im Schul-WLAN | zwei Tablets im selben Raum, dazu ein Lehrergerät | sich die Geräte ohne Eingabe finden. Manche WLANs sperren Geräte voneinander ab |
| I | Einrichten per QR-Code | ein zurückgesetztes Tablet, sechsmal auf den ersten Bildschirm tippen | der Assistent bis zum Startbildschirm läuft, der Schalter „Guppy: Fernsteuerung“ sich einschalten lässt und danach im Klassenraum Bild und Steuern gehen. Hält Google die Installation auf oder nennt Android den Schalter „eingeschränkt“, den Text notieren |
| J | Internet sperren mit Web-Proxy | nur an Schulen, deren WLAN einen Proxy verlangt: den Proxy im WLAN des Tablets eintragen, als Lehrkraft „Internet sperren“, dann im Browser eine Seite öffnen | die Seite nicht lädt **oder** das Lehrergerät „nicht gesperrt“ zeigt. Lädt sie trotz „gesperrt“, bitte melden |
| K | Musik | eine MP3 im Browser herunterladen und in „Dateien“ unter „Downloads“ antippen; dieselbe Datei in den Ordner „Music“ kopieren und dort antippen; eine MP3 aus „Meine Dateien“ von einem Laufwerk öffnen; den Musikplayer selbst öffnen und ein Lied wählen | sie jedes Mal spielt. Im Emulator ging es aus „Downloads“ nie („unbekannter Fehler“ oder Absturz), aus „Music“ nur, wenn der Musikplayer selbst einmal offen war, seit die Datei da ist. Sonst kam „column 'date_added' does not exist“ oder das vorige Lied, auf Android 11 und 16. Nach jedem Zurücksetzen gilt das neu. Ein Lied im Player selbst antippen ging immer; vom Laufwerk hat es noch niemand versucht. Bitte für jeden Weg notieren, was geschah |
| L | Honeydew, ToonCraft, ProCraft und CapCraft | auf der Website bei den Apps den Haken bei Honeydew setzen, nach dem Einrichten warten, bis alle vier unter „Alle Apps“ stehen. In Honeydew ein paar Töne spielen und das Projekt sichern, in ToonCraft und ProCraft etwas zeichnen, in CapCraft ein gefilmtes Video schneiden und speichern. Dann zurücksetzen und alle noch einmal öffnen | alle laufen, man Honeydew hört, und es nach dem Zurücksetzen nicht noch einmal Klänge laden will. Im Emulator beendet sich Honeydew selbst, auch ohne Guppy: Er hat keinen ARM-Prozessor und übersetzt die App nur. Auch CapCraft beendet sich dort beim Start, mit und ohne Guppy (Android 11 und 16); ob es auf einem echten Tablet läuft, zeigt erst diese Zeile. ToonCraft und ProCraft laufen im Emulator |
| M | Leiste oben | ohne Fernsteuerung eine App öffnen, den kleinen Griff unter der Leiste zehnmal mit dem Finger antippen und einmal daran ziehen; am Rand oben nach unten wischen, in der App und auf dem Startbildschirm; dann die Fernsteuerung einschalten und in einer App links und rechts an der Leiste ziehen; alles auch hochkant, auf einem Handy und bei einer Kamera im Bild | der Griff fast immer trifft und in der App nichts Wichtiges verdeckt, nie Androids eigene Benachrichtigungen aufgehen, die Zeichen weder auf der Uhr noch unter der Kamera stehen und „Fernansicht aktiv“ immer zu lesen ist. Leisten der Hersteller sehen anders aus: bitte Fotos |
| N | Android-Update | ein Tablet, für das der Hersteller ein Update anbietet: In „Geräte-Einrichtung“ → Gerät nachsehen, ob „Ein Update wartet seit …“ dort steht. Ein Tablet über Nacht am Ladegerät lassen, WLAN an. An einem zweiten „Jetzt aktualisieren“ antippen und auf die Uhr sehen | das erste am Morgen die neue Version hat und das zweite sich ohne weitere Frage aktualisiert und neu startet. Im Emulator gibt es keine Updates, geprüft ist dort nur, was Guppy Android aufträgt. Bitte notieren: wie lange es dauert, ob das Tablet vorher etwas fragt (bei Samsung kann das Herunterladen ein eigener Schritt sein) und ob Android selbst vor dem Neustart warnt |

```text
A Zurücksetzen [ ]   B Windows [ ]   C Passwort [ ]   D Verknüpfung [ ]   E Ordner [ ]
F Nextcloud    [ ]   G Server  [ ]   H WLAN     [ ]   I QR-Code     [ ]
J Proxy        [ ]   K Musik   [ ]   L Studios  [ ]
M Leiste       [ ]
```

Fehlt A oder D, darf das Tablet nicht in den Unterricht: Dann bleiben oder verschwinden Dateien anderer.
