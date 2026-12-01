# Offene Punkte

Stand: 24.11.2026. Ergebnisse von Gerätetests hier eintragen (Datum, Wer, Ergebnis) und erledigte Punkte abhaken.
Entscheidungen zusätzlich in `1.1_Projektmanagement/1.1.5_Projektkoordination_durchfuehren/GPS_Entscheidungen.md` festhalten.

## 0. Befund aus dem Rohdaten-Log vom 20.10.2026

`raw_20261020_102633.log` enthält **nur die Startzeile** („Rohdaten-Logging gestartet“) und keine einzige Datenzeile
oder Verbindungsmeldung. Es wurden also während der Aufzeichnung keine vollständigen Zeilen empfangen. Wahrscheinliche
Ursachen und was geändert wurde:

| Mögliche Ursache | Änderung in der App |
|---|---|
| Automatisch gewählte Characteristic war die falsche (bisher: die *erste* herstellerspezifische) | Alle Kandidaten werden abonniert; die mit gültigen Sätzen wird automatisch Datenquelle |
| Daten kamen an, aber ohne Zeilenende/als Binärdaten – das alte Log schrieb nur vollständige Zeilen | Diagnosemodus schreibt jedes BLE-Paket als Hex (`#RX`); Expertenbereich zeigt Bytes/s und letztes Paket |
| Pakete mit `0x00` aufgefüllt | `SentenceBuffer` überspringt NUL-Bytes |
| Tracer sendet kein Format mit Position (`stringToSend`) | Hinweis nach 10 s ohne gültige Sätze bzw. bei `$LK8EX1`/`$LXWP0` |
| Tracer war nicht verbunden/aus | Watchdog-Hinweis „Seit X s keine Daten“ |

**Nächster Schritt:** Mit der neuen APK Diagnosemodus + Rohdaten-Log einschalten, verbinden, 2 min aufzeichnen,
Log exportieren und nach `app/src/test/resources/logs/` legen (Test H10).

## A. Noch nicht verifizierte Hardwaredetails (XC Tracer Mini IV GPS)

| Nr. | Punkt | Stand / Quelle | Wie klären | Ergebnis |
|---|---|---|---|---|
| A1 | BLE-Service- und Characteristic-UUIDs | In keinem Handbuch dokumentiert (auch Websuche am 20.10.2026 ohne Ergebnis). Die App abonniert alle herstellerspezifischen Notify-Characteristics und erkennt die Datenquelle an gültigen Prüfsummen – **welche es beim Tracer ist, ist nicht bestätigt**. | Test H3: Expertenbereich („Datenquelle“) bzw. App „nRF Connect“ | |
| A2 | Feldfolge von `$XCTRC` | Laut XCSoar-Treiber 18 Datenfelder (siehe TECHNICAL_DOCUMENTATION.md, Kap. 4). Nicht mit eigenem Mitschnitt geprüft. | Rohdaten-Log mit Fix aufzeichnen | |
| A3 | Einheit der Geschwindigkeit in `$XCTRC` | App übernimmt m/s (wie XCSoar). | Tracer ruhig: ≈ 0; zu Fuß: ≈ 1,4 m/s (≈ 5 km/h). Steht dort ≈ 5, sind es km/h → `XctrcParser` anpassen | |
| A4 | Einheit/Bezug der Höhe in `$XCTRC` | App übernimmt Meter als GNSS-Höhe. | Mit bekannter Höhe (Karte) vergleichen | |
| A5 | `$XCTRC` ohne GPS-Fix | App: fehlende Koordinaten/Zeit oder 0°/0° = kein Fix (Annahme). | Tracer drinnen ohne Fix einschalten, Log ansehen | |
| A6 | Senderate (Sätze/s) und Paketgröße | unbekannt (KML-Logger zeichnet mit 5 Hz auf) | Test H5, H10 (`#RX`-Zeilen) | |
| A7 | Name und Optionen der Konfigurationsdatei beim Mini IV | Mini III: `XC_TRACER_II.TXT`, `stringToSend=None/XCTRACER/LK8EX1/LXWP0/LXWPW`; Mini V: `XC_Tracer_Mini_V.txt`, zusätzlich `XCTRACERW` | Datei am Gerät öffnen | |
| A8 | Sendet der Tracer auch `$GPRMC/$GPGGA` über BLE? | Laut Handbüchern nicht (nur die Optionen oben). Der NMEA-Parser ist Rückfallebene für andere Geräte (z. B. Stodeus UltraBip). | Optionen in der Konfig-Datei prüfen | |
| A9 | Braucht der Tracer Pairing/Bonding? | unbekannt; die App verbindet ohne Pairing | Test H2; bei Status 5/137 Pairing prüfen | |
| A10 | Gleichzeitige Verbindung mit einer zweiten App (XCTrack) möglich? | unbekannt; BLE-Geräte erlauben oft nur eine Verbindung | ausprobieren | |
| A11 | Standard-BLE-Name des Mini IV | Mini III „XC-Tracer“, Mini V „XCT“ – die App erkennt beide | Test H1 | |
| A12 | Unterstützt der Tracer MTU > 23? | App fragt 247 an; Ergebnis im Expertenbereich („MTU“) | Test H3 | |

## B. Offene technische Fragen

| Nr. | Frage | Hinweis |
|---|---|---|
| B1 | Build | Erledigt 20.10.2026: `assembleDebug`, `lintDebug` und 102 Unit-Tests erfolgreich (Gradle-Wrapper auf 8.14.3 angehoben, weil 8.11.1 unter JDK 24 nicht startet). Lauf am Teamrechner mit Android Studio wiederholen. |
| B2 | Mindest-Android-Version | Seit v1.3 (24.11.2026): Android 10 wie im technischen Konzept (T4). Pfade für Android 10/11 (Bluetooth über Standortberechtigung, älterer Test-Provider) nur per Lint geprüft – Test V1–V7 auf echten Handys. |
| B3 | Genauigkeitsangabe | `$XCTRC` enthält keinen HDOP → feste Annahme 10 m. Mit Test G4 beurteilen, ggf. Wert anpassen. |
| B4 | Zeitstempel | `Location.time` = Empfangszeit am Handy (nicht die GNSS-Zeit des Tracers). Die GNSS-Zeit wird angezeigt. |
| B5 | Google Maps mit Test-Provider allein | Test G5 zeigt, ob der Fused-Mock nötig ist (Risiko R3 im Handbuch). |
| B6 | Absturz während Mock aktiv | Der Test-Provider kann bestehen bleiben, bis die App neu gestartet/gestoppt oder die Mock-App-Auswahl aufgehoben wird. |
| B7 | Kein Neustart nach Prozessende | Bewusst `START_NOT_STICKY` (keine Hintergrundstarts). Sollte der Dauertest Abbrüche durch das System zeigen, neu bewerten. |
| B8 | Hersteller-Energiesparmodi | Xiaomi/Huawei/Samsung können Dienste trotz Foreground Service einschränken – auf den Testgeräten prüfen. |
| B9 | Mehrere Tracer in Reichweite | Die App merkt sich ein Gerät (MAC-Adresse); Auswahl in der Geräteliste. |
| B10 | Freie Online-Dienste | Karte (OpenFreeMap), Suche (Nominatim) und Routing (FOSSGIS-OSRM) sind kostenlos und ohne Key, aber ohne Verfügbarkeitszusage und nur für geringe Nutzung. Für eine Präsentation vorher testen; bei Ausfall zeigt die App eine Fehlermeldung. |
| B11 | Smartphone-GPS-Fallback bei aktivem Mock | Nicht möglich: Android liefert dann auf dem GPS-Provider die eigenen simulierten Positionen (werden verworfen). Fallback läuft außerdem nur bei sichtbarer App. |
| B12 | Navigation im Hintergrund | Routenführung läuft im ViewModel (solange die App-Oberfläche existiert); die BLE-Position kommt weiter aus dem Foreground Service. Keine Sprachansagen. Am Gerät mit Bildschirm aus prüfen (Test N3). |
| B13 | APK-Größe | Erledigt 20.10.2026: Release-Build mit R8 und nur ARM-Bibliotheken, ca. 26 MB (Debug-APK weiter ca. 108 MB). Veröffentlicht als GitHub-Release `NickPD09/ble-gps-xc-tracer` v1.0. |
| B15 | Release-Build nur im Emulator geprüft | R8-verkleinerte APK im Emulator über ARM-Übersetzung getestet (Karte, Suche, Navigation, Einstellungen). Auf einem echten Handy erneut prüfen, besonders Bluetooth (Test H1–H4). |
| B14 | Luftfahrt | Die Navigation ist Straßen-/Wegrouting. Eine Luftfahrtnavigation ist ausdrücklich nicht umgesetzt (Nicht-Ziel, Sicherheitsrisiko). |
| B16 | ~~Luftraumdaten (v1.1)~~ entfallen: Lufträume in v1.3 entfernt (Besprechung 24.11.2026) | openAIP ohne NOTAMs, Aktivierungszeiten und kurzfristige Sperren; Flugflächen mit der GPS-Höhe genähert; Grenzen über Grund ohne Geländemodell. Nur Orientierung – so auch bei der Präsentation sagen. Lizenz CC BY-NC 4.0 (nicht kommerziell, Quellenangabe in den Einstellungen). |
| B17 | ~~Luftraum-Region~~ entfallen (v1.3) | Eingebaut sind AT und Nachbarländer im Raum 45,4–50,2° N / 8,0–18,8° O. Außerhalb gibt es weder Lufträume noch Warnungen. |
| B18 | Karten-Renderer | Mit dem Standardpaket von MapLibre 13 (Vulkan) stürzte die App im Emulator beim Verlassen der Karte ab → OpenGL-Paket `android-sdk-opengl`. Am echten Handy Reiterwechsel und Hintergrund/Vordergrund erneut prüfen. |
| B20 | Luftlinie (v1.2) | Gerade Linie ohne Rücksicht auf Lufträume, Gelände und Wind; Restzeit nur nach aktueller Geschwindigkeit. Nur Orientierung – keine Luftfahrtnavigation. |
| B19 | ~~Zonennamen~~ entfallen (v1.3) | Brauchen Schriftzeichen vom Kartenserver. Scheitert eine Anfrage (offline), fordert MapLibre sie bis zum App-Neustart nicht neu an. Flächen, Ränder und Warnungen sind davon nicht betroffen. |

## C. Erforderliche Gerätetests

Siehe [TESTPLAN.md](TESTPLAN.md):

- [ ] H1–H9 BLE-Hardwaretests (Woche 1, M2)
- [ ] `$XCTRC`-Mitschnitt als Unit-Tests übernehmen (Woche 2, M3)
- [ ] R1–R4 Reconnect ≤ 30 s, auch bei Bildschirm aus (Woche 3)
- [ ] Hintergrundtest 2 h (Woche 3, M4)
- [ ] G1–G7 Google-Maps-Test (Woche 4, M5)
- [x] Emulator-Smoke-Test Debug + Release (20.10.2026, Android 15): kein Absturz; Kartenfehler gefunden und behoben
- [ ] K1–K5 Kartentest, N1–N7 Navigationstest am echten Handy (im Emulator mit simuliertem GPS bereits bestanden: K1 mit Handy-GPS, K2, N1–N4, N7)
- [ ] Tests auf mindestens zwei Android-Versionen (z. B. 10/11 und 14/15) und verschiedenen Herstellern: V1–V7 (Version 1.3), Risiko R5
- [x] Emulator-Test Version 1.1 (21.10.2026): Gelände, Lufträume mit Namen, Banner im Luftraum, offline, Stil-Neuversuch, Reiterwechsel – vier Fehler gefunden und behoben (TECHNICAL_DOCUMENTATION.md, Abschnitt 12)
- [ ] L1, L5, L6, L10 Geländetest am echten Handy (Luftraumtests entfallen seit v1.3)
- [x] Unit-Tests mit Gradle ausgeführt (20.10.2026: 102/102; 21.10.2026: 116/116) – am Teamrechner mit Android Studio wiederholen
