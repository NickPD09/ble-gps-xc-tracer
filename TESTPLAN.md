# Testplan – BLE GPS Provider mit XC Tracer Mini IV GPS

Bezug: Erfolgskriterien und Meilensteine M2–M5 im Projekthandbuch v2.1.
Alle Hardwaretests sind **noch nicht durchgeführt**; die Ergebnisvorlagen am Ende ausfüllen.

## 1. Automatisierte Tests (Unit-Tests)

Ausführen in Android Studio (Rechtsklick auf `app/src/test` → *Run Tests*) oder in der Konsole:

```bat
gradlew.bat testDebugUnitTest
```

Bericht: `app\build\reports\tests\testDebugUnitTest\index.html`

**Stand 20.10.2026:** `gradlew testDebugUnitTest` (Gradle 8.14.3, AGP 8.9.1) am Entwicklungsrechner:
**118 Tests in 13 Klassen, 118 bestanden, 0 fehlgeschlagen** (Stand 21.10.2026, Version 1.2; davor 116 bzw. 102).

| Nr. | Pflichtfall (Vorgabe) | Testklasse › Test |
|---|---|---|
| 1 | gültiger GGA-Datensatz | `NmeaParserTest` › gueltiger GGA-Datensatz |
| 2 | gültiger RMC-Datensatz | `NmeaParserTest` › gueltiger RMC-Datensatz; GN-Talker mit Sekundenbruchteilen; weitere Talker-IDs und NMEA-4.1-RMC |
| 3 | fehlerhafte Prüfsumme | `NmeaParserTest` › fehlerhafte Pruefsumme; `ChecksumValidatorTest` (6 Tests); `XctrcParserTest` › falsche Pruefsumme |
| 4 | fehlende Koordinaten | `NmeaParserTest` › fehlende Koordinaten |
| 5 | ungültiger GPS-Fix | `NmeaParserTest` › ungueltiger GPS-Fix (GGA Qualität 0, RMC Status V mit/ohne Modusfeld, Modus E); geschaetzte GGA-Position (Qualitaet 6); `XctrcParserTest` › leere Koordinaten, Nullposition |
| 6 | südliche und westliche Koordinaten | `NmeaParserTest` › suedliche und westliche Koordinaten; alle vier Himmelsrichtungen; `XctrcParserTest` › suedliche und westliche Koordinaten |
| 7 | ungültige Zahlen | `NmeaParserTest` › ungueltige Zahlen; Koordinaten ausserhalb des Wertebereichs und falsche Richtung |
| 8 | unvollständiger NMEA-Satz | `NmeaParserTest` › unvollstaendiger NMEA-Satz (abgeschnitten / zu wenige Felder) |
| 9 | aufgeteilte BLE-Pakete | `SentenceBufferTest` › aufgeteilte BLE-Pakete (20-Byte-Stücke); jede Paketgröße 1–64 Byte; Rest im selben Paket; CRLF über Paketgrenze; mit NUL aufgefüllte Pakete; Bytes als ASCII |
| 10 | mehrere Sätze in einem Paket | `SentenceBufferTest` › mehrere Saetze in einem Paket |
| 11 | ungültige Höhe | `NmeaParserTest` › ungueltige Hoehe (keine Zahl, 99 999 m); fehlende Hoehe ist erlaubt |
| 12 | Pufferüberlauf | `SentenceBufferTest` › Pufferueberlauf verwirft die zu lange Zeile |
| 13 | Wiederherstellung nach beschädigten Daten | `SentenceBufferTest` › Wiederherstellung; fehlendes Zeilenende; abgeschnittener Satz |
| 14 | XCTRC | `XctrcParserTest` (7 Tests) – Feldfolge laut XCSoar, **am Mini IV noch zu verifizieren** |
| – | Zeilenende nur CR | `SentenceBufferTest` › nur CR als Zeilenende |
| – | Geschwindigkeit in Knoten | `NmeaParserTest` › Geschwindigkeit in Knoten wird in m_s umgerechnet |
| – | Zeitstempel/Datum | `NmeaParserTest` › Zeitstempel und Datum werden geprueft; `PositionMergerTest` › Tageswechsel um Mitternacht |
| – | Zusammenführen RMC/GGA, Duplikate, alte Epochen | `PositionMergerTest` (11 Tests) |
| – | aufgezeichnete Daten | `RecordedLogReplayTest` – spielt alle Logs aus `src/test/resources/logs` ab. **Das vorhandene Log enthält keine Daten vom Tracer** (nur die Startzeile) – echte Mitschnitte fehlen noch |
| – | Wahl der abonnierten Characteristics | `GattServiceDiscoveryTest` (6 Tests) |
| – | Genauigkeitsschätzung, Namenserkennung, GATT-Eigenschaften | `ModelTest` (3 Tests) |
| – | GPS-Quellenwechsel, Aktualisierung der externen Position, verlorener Fix, Kartenaktualisierung | `GpsSourceSelectorTest` (9 Tests) |
| – | Routenberechnung (echte OSRM-Antwort), Fehlerfälle, Ortssuche, Fortschritt, Abweichung, Abbiegehinweise | `RoutingTest` (9 Tests) |
| – | Navigationsstart/-ende, Ziel erreicht, Reconnect während der Navigation, Neuberechnung, fehlende Internetverbindung | `NavigationControllerTest` (8 Tests) |
| – | verständliche Statusmeldungen | `FriendlyStatusTest` (6 Tests) |

### Aufgezeichnete Sätze als Tests übernehmen (Woche 2, P4)

1. GPS-Daten → Expertenbereich: „Rohdaten protokollieren“ und „Diagnosemodus“ einschalten, Tracer mit Fix
   2–3 Minuten senden lassen, „Log exportieren“.
2. Log nach `app/src/test/resources/logs/` kopieren → `RecordedLogReplayTest` prüft es automatisch
   (keine Prüfsummenfehler, keine ungültigen Sätze erwartet).
3. 3–5 typische `$XCTRC`-Zeilen (mit Fix, ohne Fix, in Bewegung) in `XctrcParserTest` als neue Testfälle
   übernehmen; die erwarteten Werte von Hand nachrechnen (nicht aus der App abschreiben).
4. Weicht das Format ab (Test „abweichende Feldanzahl“ schlägt an), `XctrcParser` und OPEN_ISSUES.md anpassen.

## 2. BLE-Hardwaretests (Woche 1)

Vorbereitung: Tracer laut README auf `stringToSend=XCTRACER` gestellt, App installiert, Einrichtung vollständig.

| Nr. | Test | Schritte | Erwartet |
|---|---|---|---|
| H1 | Scan | Geräte → Nach GPS-Geräten suchen | Tracer erscheint (oben, „XC Tracer“), kein Duplikat, Suche stoppt nach 20 s |
| H2 | Verbindung | Verbinden | Status „Bluetooth-Verbindung hergestellt“ → „Warte auf GPS-Signal …“ bzw. „GPS bereit“ in < 10 s |
| H3 | GATT-Diagnose | GPS-Daten → Expertenbereich | Services, abonnierte Characteristics und **erkannte Datenquelle** sichtbar; **UUIDs, Datenquelle und MTU in OPEN_ISSUES.md eintragen** |
| H4 | Rohdaten | Expertenbereich | Rohzeilen `$XCTRC,…` sichtbar, Bytes/s und gültige Sätze/s > 0, Satztyp erkannt |
| H5 | Senderate | 60 s beobachten | Sätze pro Sekunde notieren (OPEN_ISSUES.md) |
| H6 | Rohdaten-Log | Logging an, 2 min, Log teilen | Datei vorhanden, Zeilen vollständig, `#`-Ereigniszeilen |
| H7 | Bluetooth aus | Während Verbindung Bluetooth am Handy aus, nach 30 s wieder an | Kein Absturz; Status zeigt Neuversuch; verbindet nach dem Einschalten selbst |
| H8 | Berechtigungen verweigert | App-Daten löschen, alle Berechtigungen ablehnen, Suchen/Verbinden drücken | Kein Absturz, verständliche Meldung |
| H9 | Falsche Characteristic | Im Expertenbereich eine andere Notify-Characteristic „Verwenden“, dann „Wieder automatisch wählen“ | Neuverbindung; mit falscher Characteristic nach 10 s Hinweis „keine Daten“; automatisch wieder richtige Datenquelle |
| H10 | Diagnosemodus | Diagnosemodus an, 1 min, Log exportieren | `#RX`-Zeilen mit Hex-Paketen; Paketgrößen notieren (OPEN_ISSUES.md) |

## 3. Reconnect-Test (Woche 3, P2) – Ziel: Neuverbindung ≤ 30 s

| Nr. | Test | Schritte | Messung |
|---|---|---|---|
| R1 | Tracer aus/ein | Verbunden; Tracer ausschalten, 60 s warten, einschalten; Stoppuhr ab Einschalten | Zeit bis „Notifications aktiv“ (Expertenbereich › Ereignisse) |
| R2 | Reichweite | Tracer > 30 m entfernen bzw. abschirmen, nach 2 min zurück | Zeit bis zur Neuverbindung |
| R3 | Bildschirm aus | wie R1, aber Handy-Bildschirm aus und Google Maps im Vordergrund | Zeit laut Ereigniszeilen `#` im Rohdaten-Log |
| R4 | Mehrfach | R1 fünfmal hintereinander | alle ≤ 30 s, kein Hängenbleiben, keine doppelten Verbindungen (Ereignisliste) |

## 4. Hintergrundtest über zwei Stunden (Woche 3, P5)

Ziel laut Handbuch: Bildschirm aus und andere App im Vordergrund – Verbindung bleibt 2 h bestehen.

Vorbereitung:
1. Handy und Tracer voll geladen; Akku-Optimierung für die App deaktiviert (Einstellungen → Berechtigungen).
2. Rohdaten-Logging an; Mock Location gestartet; Google Maps öffnen; Bildschirm ausschalten.
3. Startzeit und Akkustand notieren. Handy und Tracer ruhig liegen lassen oder gemeinsam bewegen.

Auswertung nach 2 h:
- Status in der App: weiterhin „Notifications aktiv“? Sätze/s > 0?
- Rohdaten-Log: Anzahl Zeilen „Verbindung getrennt“ (`#`-Zeilen), längste Lücke zwischen zwei Zeilen
  (Zeitstempel aus den `$XCTRC`-Sätzen), Anteil Prüfsummenfehler (Expertenbereich › NMEA).
- Akkuverbrauch Handy in % pro Stunde.

Bestanden, wenn: keine Lücke > 30 s, Dienst lief durchgehend, Google Maps zeigte am Ende die Tracer-Position.

## 5. Google-Maps-Test (Woche 4, P4)

| Nr. | Test | Schritte | Erwartet |
|---|---|---|---|
| G1 | Standort übernommen | Verbunden, Einstellungen → Mock Location einschalten, Google Maps öffnen | Blauer Punkt an der Tracer-Position; App zeigt „Systemstandort wird aktualisiert“ |
| G2 | Tracer statt Handy-GPS | Handy liegen lassen, Person geht mit dem Tracer 100 m weg | Punkt in Maps folgt dem Tracer, nicht dem Handy |
| G3 | Verzögerung | Tracer an markanter Stelle anhalten, Zeit bis der Punkt stillsteht | Verzögerung in s |
| G4 | Genauigkeit | Kreis um den blauen Punkt beobachten | plausibel (≈ 10 m bei `$XCTRC`), kein 1-m-Kreis |
| G5 | Fused aus | Option „Fused Location Provider“ aus, G1/G2 wiederholen | Ergebnis notieren (zeigt, ob Maps den Test-Provider allein nutzt) |
| G6 | Stop | Mock-Location-Schalter aus | Hinweisbanner verschwindet; Maps nutzt wieder das Handy-GPS (nach einigen Sekunden) |
| G7 | Fix verloren | Tracer abschirmen/innen ohne Fix | App: „GPS-Fix ungültig“, keine neuen Positionen; Maps zeigt keine springenden Werte |

## 6. Karten- und Navigationstest (am Gerät)

Voraussetzung: Internet, XC Tracer verbunden mit Fix. Navigation nur zu Fuß oder als Beifahrer testen.

Vorab im Emulator (20.10.2026, Android 15, GPS per `adb emu geo fix`, Debug- und Release-APK) bestanden: K1 (mit
Smartphone-GPS statt Tracer), K2, N1 (Suche „Ybbs Bahnhof“), N2, N3 (Abbiegehinweise, Restzeit), N4 (Neuberechnung),
N7 („Ziel erreicht“). Am echten Handy mit XC Tracer noch durchzuführen.

| Nr. | Test | Schritte | Erwartet |
|---|---|---|---|
| K1 | Karte ohne Mock | Mock Location aus, Karte öffnen | Position des Tracers auf der Karte, „Quelle: XC Tracer“ |
| K2 | Folgen/Manuell | Karte verschieben, dann Positionstaste | Folgen endet beim Verschieben, Taste zentriert wieder |
| K3 | Richtung/Werte | mit dem Tracer gehen | Pfeil zeigt Bewegungsrichtung; km/h und Höhe plausibel |
| K4 | Quellenwechsel | GPS-Quelle „Automatisch“, Mock aus; Tracer ausschalten | nach ≤ 5 s „Smartphone-GPS wird verwendet“; Tracer ein → zurück auf „XC Tracer“ |
| K5 | Fix verloren | Tracer abschirmen, Quelle „Nur externes GPS“ | grauer Punkt, Hinweis „Warte auf Position vom XC Tracer …“ |
| N1 | Suche | „Ybbs Bahnhof“ suchen | Treffer, Ziel auswählbar, Route wird berechnet |
| N2 | Zielwahl per Karte | lange auf die Karte tippen | „Gewählter Punkt“, Route |
| N3 | Navigation | Navigation starten, Route abgehen | Abbiegehinweis mit Entfernung, Restzeit/Ankunft sinken |
| N4 | Abweichung | bewusst > 50 m von der Route weg | „abseits der Route“, Neuberechnung |
| N5 | Reconnect | während der Navigation Tracer kurz aus | „Warte auf aktuelle Position …“, Route bleibt; nach Reconnect geht es weiter |
| N6 | Offline | Flugmodus (Bluetooth wieder an), Suche | Hinweis „Keine Internetverbindung“, kein Absturz |
| N7 | Ziel erreicht / Ende | Ziel erreichen bzw. „Navigation beenden“ | „Ziel erreicht“ bzw. Route verschwindet |
| N8 | Luftlinie | Ziel wählen, „Luftlinie“, Navigation starten, seitlich weggehen; dann ohne Internet wiederholen | gerade Linie, Entfernung und Kurs; Linie beginnt immer an der aktuellen Position; Restzeit nur in Bewegung; offline ebenso (im Emulator bestanden, ohne Offline-Teil) |

## 7. Geländetest (Version 1.1; Luftraumtests seit Version 1.3 entfallen)

**Nur am Boden bzw. als Beifahrer testen – im Flug nie auf die App verlassen.** Vorab im Emulator (21.10.2026,
Android 15, GPS per `adb emu geo fix`) bestanden: L2, L3, L5, L6; L1 nur die Anzeige (Schalter nicht geprüft).
Am echten Handy und im Gelände noch durchzuführen.

| Nr. | Test | Schritte | Erwartet |
|---|---|---|---|
| L1 | Gelände | Karte über den Alpen; Einstellung „Gelände anzeigen“ aus/ein; „Geneigte Ansicht“ ein | Höhen farbig mit Schummerung bzw. ohne; Karte gekippt |
| L5 | Offline | Flugmodus (Bluetooth wieder an), App neu starten | Hinweis „Keine Internetverbindung“, Position und Route sichtbar, kein Absturz |
| L6 | Stil-Neuversuch | App ohne Netz starten, dann Netz einschalten | Grundkarte erscheint nach spätestens ca. 40 s wieder |
| L10 | Höhenkarte | Berg-Knopf auf der Karte, Alpen und Flachland ansehen | kräftige Farben je 500 m passend zur Legende; Knopf erneut → normale Karte (im Emulator bestanden) |

## 7a. Kompatibilität und Bedienung (Version 1.3)

Auf möglichst unterschiedlichen Handys durchführen (Hersteller, Android 10/11 und 12+), Ergebnis je Gerät mit
Modell und Android-Version in die Vorlage unten eintragen.

Vorab im Emulator (01.12.2026, Debug-APK, ohne Bluetooth) bestanden: V1, V3, V4, V5, V6 und V8 auf Android 10
(720×1280, kleines Handy), Android 12 (1600×2560, Tablet) und Android 15 (1080×2400). Dabei gefunden und behoben:
Absturz unter Android 10 nach der Standortfreigabe (`LocationListener` → `LocationListenerCompat`) und der
umbrechende Reiter „Einstellungen“ auf 360 dp breiten Handys. V2 und V7 brauchen Bluetooth und echte Handys.
Der Release-Build enthält nur ARM-Bibliotheken und lässt sich im x86-Emulator nicht installieren.
Die Karte braucht OpenGL ES 3.0 – der Emulator muss mit `-gpu host -feature GLESDynamicVersion` starten.

| Nr. | Test | Schritte | Erwartet |
|---|---|---|---|
| V8 | Suche in den Einstellungen | Reiter Einstellungen, im Suchfeld „entwickler“ eingeben, danach „xyz“ | nur „Mock Location und Entwickleroptionen“ bleibt sichtbar; bei „xyz“ der Hinweis „Keine Einstellung … gefunden“ |
| V1 | Installation | APK auf Handys mit Android 10, 11, 12+ installieren und starten | Installation klappt, Assistent erscheint, kein Absturz |
| V2 | Bluetooth unter Android 10/11 | Assistent: Berechtigungen erteilen (nur Standort, kein „Geräte in der Nähe“), Standort an, Gerätesuche | XC Tracer wird gefunden; bei ausgeschaltetem Standort Hinweis statt leerer Liste |
| V3 | Standortfreigabe | App-Info → Berechtigungen → Standort entziehen; App starten (GPS-Quelle „Automatisch“ oder „Smartphone“) | Android fragt nach dem Standort („Während der Nutzung der App“ wählbar) |
| V4 | Standort einschalten | Standort am Handy ausschalten, App starten | Dialog „Standort aktivieren“; nach „OK“ erscheint die Smartphone-Position. Ohne Google-Dienste (z. B. Huawei): Standort-Einstellungen öffnen sich |
| V5 | Nur extern | GPS-Quelle „Nur externes GPS“, Standort aus, App neu starten | keine Nachfrage |
| V6 | Einstellungen | Reiter Einstellungen, Bereiche antippen | Bereiche klappen auf/zu; unter dem Titel der aktuelle Wert; „Mock Location und Entwickleroptionen“ ohne langes Scrollen erreichbar |
| V7 | Mock Location unter Android 10/11 | Mock-App wählen, Tracer verbinden, Google Maps öffnen | blauer Punkt folgt dem Tracer (wie Test G1) |

## 8. Ergebnisvorlagen

### Testlauf

| Feld | Eintrag |
|---|---|
| Datum, Uhrzeit | |
| Tester | |
| Handy (Modell), Android-Version | |
| App-Version (Commit) | |
| Tracer-Firmware (`firmwareVersion` in der Konfig-Datei) | |
| `stringToSend` | |

### Einzeltests

| Nr. | Ergebnis (gemessen/beobachtet) | Bestanden (ja/nein) | Bemerkung |
|---|---|---|---|
| H1 | | | |
| H2 | | | |
| H3 | | | |
| H4 | | | |
| H5 | | | |
| H6 | | | |
| H7 | | | |
| H8 | | | |
| H9 | | | |
| H10 | | | |
| R1 | | | |
| R2 | | | |
| R3 | | | |
| R4 | | | |
| G1 | | | |
| G2 | | | |
| G3 | | | |
| G4 | | | |
| G5 | | | |
| G6 | | | |
| G7 | | | |
| K1–K5 | | | |
| N1–N7 | | | |

### Dauertest (2 h)

| Feld | Eintrag |
|---|---|
| Start / Ende | |
| Akku Handy Start / Ende | |
| Anzahl Verbindungsabbrüche | |
| Längste Lücke [s] | |
| Prüfsummenfehler / Zeilen gesamt | |
| Dienst durchgehend aktiv (ja/nein) | |
| Bestanden (ja/nein) | |
