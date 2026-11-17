# BLE GPS Provider – XC Tracer

Android-App des HTL-Projekts „Flugdatenauswertung Segelflug (GPS)“, 4AHIT.

Die App empfängt per Bluetooth Low Energy (BLE) die Position des **XC Tracer Mini IV GPS**, zeigt sie auf einer
**integrierten Karte mit Navigation** und stellt sie auf Wunsch Android als **simulierten Systemstandort** (Mock
Location) bereit – dann verwenden auch Google Maps und andere Apps das GPS des Variometers. Der Empfang läuft in einem
Foreground Service weiter, auch bei ausgeschaltetem Bildschirm oder wenn Google Maps im Vordergrund ist.

**So einfach:** App öffnen → XC Tracer verbinden → Position auf der Karte sehen → Ziel wählen → Navigation starten.

> **Stand 21.10.2026 (Version 1.2):** 118 Unit-Tests bestanden, Release-APK gebaut, Emulator-Test (Android 15)
> bestanden – auch Gelände, Höhenkarte, Lufträume, Luftraumwarnung und Luftlinie. Ein Test mit dem echten XC Tracer und auf einem echten
> Handy steht noch aus (siehe [OPEN_ISSUES.md](OPEN_ISSUES.md)).
>
> **Download für Handys:** https://github.com/NickPD09/ble-gps-xc-tracer/releases/latest/download/BLE-GPS-XC-Tracer.apk
> (Projektseite: https://github.com/NickPD09/ble-gps-xc-tracer)

## Funktionen

- **Karte** (MapLibre + OpenFreeMap, ohne API-Key): Live-Position mit Bewegungsrichtung und Genauigkeit, automatisches
  Folgen oder freies Verschieben, Geschwindigkeit/Höhe, sichtbare GPS-Quelle
- **Gelände:** Höhen farbig (Grün → Braun → Weiß) mit Schummerung, optional geneigte Ansicht (echtes 3D kann
  MapLibre Native nicht). **Höhenkarte** per Berg-Knopf auf der Karte: kräftige Farben je 500 m (grün → gelb → orange
  → rot → lila → weiß) mit Legende in Metern
- **Lufträume** (openAIP, Österreich und Nachbarländer): Sperr-, Gefahren-, Kontroll- und TMZ/RMZ-Gebiete farbig mit
  Namen und Höhenband; **Warnung** bei Annäherung und im Luftraum (Banner, Vibration, Benachrichtigung) – siehe
  [Lufträume und Gelände](#lufträume-und-gelände)
- **Navigation:** Ortssuche (Nominatim), Ziel per langem Tippen, Route für Auto/Fahrrad/Fuß (OSRM) oder als
  **Luftlinie** (gerade Linie mit Entfernung, Kurs und Restzeit nach aktueller Geschwindigkeit, auch offline), Entfernung,
  Restzeit, Ankunftszeit, Abbiegehinweise, Erkennung und Neuberechnung bei Routenabweichung
- **GPS-Quelle:** Automatisch (XC Tracer bevorzugt, sonst Smartphone-GPS), nur extern oder nur Smartphone
- BLE-Scan mit Geräteliste; der XC Tracer wird am Namen erkannt („XC-Tracer“, „XCT“), andere Geräte sind wählbar
- Automatische Erkennung des Datenkanals: alle in Frage kommenden Characteristics werden abonniert, die mit gültigen
  NMEA-Sätzen wird verwendet
- Zeilenpuffer für aufgeteilte BLE-Pakete, Prüfsummenkontrolle, Parser für `$XCTRC`, `$--RMC`, `$--GGA`
  (GP, GN, GL, GA …), Zusammenführung von RMC und GGA
- Einspeisung über den LocationManager-Test-Provider (GPS) und optional den Fused Location Provider
- Automatischer Reconnect; Dauer-Benachrichtigung mit „Beenden“
- GPS-Dashboard; Expertenbereich mit Rohdaten, GATT-UUIDs, Prüfsummenfehlern, Bytes/s; Log-Export und Diagnosemodus
- Einrichtungsassistent beim ersten Start; Dunkel/Hell-Design

## Lufträume und Gelände

> ⚠️ **Nur zur Orientierung.** Die Luftraumdaten stammen von openAIP (Lizenz CC BY-NC 4.0) und enthalten **keine
> NOTAMs, keine Aktivierungszeiten und keine kurzfristigen Sperren**. Sie ersetzen weder AIP noch NOTAM noch die
> ICAO-Karte; die App ist nicht für die Flugnavigation zugelassen.

- **Farben:** Rot = Sperr-/Flugbeschränkungsgebiet (R, P) · Orange = Gefahrengebiet (D, TRA, TSA …) · Blau =
  kontrollierter Luftraum, Freigabe nötig (CTR, TMA/CTA der Klassen A–D) · Gelb = Transponder-/Funkpflicht (TMZ, RMZ,
  TIZ, ATZ) · Grün = Schutzgebiet (nur Hinweis, kein Alarm). Lufträume mit Untergrenze über ca. 3000 m sind blasser
  und ohne Namen.
- **Warnung:** „Luftraum in … km“ bei Annäherung (Warnabstand 1, 2 oder 5 km, Standard 2 km), „IM LUFTRAUM“
  innerhalb. Die Höhe zählt mit Sicherheitszuschlag; Grenzen „über Grund“ werden vorsichtig gewertet, ohne Höhenwert
  wird immer gewarnt. Läuft der Dienst (Tracer verbunden), kommen Vibration und Benachrichtigung auch bei
  ausgeschaltetem Bildschirm. Ohne aktuelle Position ruhen die Warnungen.
- **Daten:** eingebauter Stand 21.10.2026 (AT, DE, CH, IT, SI, CZ, SK, HU im Raum 45,4–50,2° N / 8,0–18,8° O). Mit
  Internet aktualisiert die App automatisch, wenn der Stand älter als 7 Tage ist; sonst „Jetzt aktualisieren“ in den
  Einstellungen.
- **Offline:** Lufträume, Warnung und Position funktionieren ohne Internet. Die Hintergrundkarte kommt dann aus dem
  Zwischenspeicher oder fehlt; Zonennamen erscheinen nur, wenn die Schrift schon einmal geladen wurde.
- Lufträume, Warnungen, Warnabstand, Gelände und geneigte Ansicht lassen sich in den **Einstellungen** schalten.

## Voraussetzungen

| Was | Version |
|---|---|
| Android-Gerät | Android 12 (API 31) oder neuer, mit Bluetooth LE |
| Android Studio | Meerkat (2024.3.1) oder neuer, mit Android SDK Platform 35 |
| JDK | 17 oder 21 (in Android Studio enthalten); auf der Konsole geht auch JDK 24 |
| Hardware | XC Tracer Mini IV GPS (BLE-Ausgabe mit Position, siehe unten) |

## Projekt öffnen und bauen

1. Android Studio öffnen → **Open** → Ordner `App_Quellcode` wählen.
2. Gradle-Synchronisation abwarten. Fehlende SDK-Pakete (Platform 35, Build-Tools) installiert Android Studio
   nach Bestätigung der Lizenz selbst.
3. Bietet Android Studio ein Upgrade des Android Gradle Plugins an, kann man das zunächst ablehnen.
   Das Projekt verwendet AGP 8.9.1, Gradle 8.14.3 und Kotlin 2.0.21.
4. Debug-APK bauen: **Build → Build App Bundle(s)/APK(s) → Build APK(s)** oder in der Konsole:

   ```bat
   gradlew.bat assembleDebug
   ```

   Ergebnis: `app\build\outputs\apk\debug\app-debug.apk` (ca. 108 MB, da Debug-Build ohne Optimierung)
5. Unit-Tests ausführen:

   ```bat
   gradlew.bat testDebugUnitTest
   ```

## Installation am Handy

Expo Go funktioniert für dieses Projekt nicht: Es startet nur React-Native/Expo-Projekte, diese App ist natives
Kotlin. Stattdessen die Debug-APK direkt installieren:

**Variante A – APK-Datei kopieren (ohne Kabel-Debugging)**

1. `app\build\outputs\apk\debug\app-debug.apk` aufs Handy bringen (USB-Dateiübertragung, Google Drive, Mail …).
2. Am Handy die Datei antippen. Beim ersten Mal fragt Android, ob die Datei-App „unbekannte Apps installieren“ darf →
   erlauben.
3. Google Play Protect kann warnen, weil die App nicht aus dem Play Store kommt → „Weitere Details“ →
   „Trotzdem installieren“.

**Variante B – per USB-Kabel**

1. Entwickleroptionen aktivieren (siehe unten) → „USB-Debugging“ einschalten → Handy per USB verbinden und den
   Fingerabdruck des PCs bestätigen.
2. `adb install -r app\build\outputs\apk\debug\app-debug.apk` (adb liegt in
   `%LOCALAPPDATA%\Android\Sdk\platform-tools`) oder in Android Studio **Run ▶**.

Eine neuere APK kann über die alte installiert werden; Einstellungen bleiben erhalten.

## App an andere weitergeben (Release)

Für Handys gibt es einen verkleinerten Release-Build (R8, nur ARM-Prozessoren, ca. 27 MB statt über 100 MB). Er ist mit
dem Debug-Schlüssel signiert, damit er ohne eigenen Release-Keystore installierbar ist (nicht für den Play Store).

```bat
gradlew.bat assembleRelease
```

Ergebnis: `app\build\outputs\apk\release\app-release.apk`. Veröffentlicht ist er als GitHub-Release:
https://github.com/NickPD09/ble-gps-xc-tracer/releases/latest/download/BLE-GPS-XC-Tracer.apk

Neue Version veröffentlichen (GitHub-CLI, angemeldet als Repo-Besitzer): vorher `versionCode` und `versionName` in
`app/build.gradle.kts` erhöhen (aktuell 3 bzw. „1.2“), APK in `BLE-GPS-XC-Tracer.apk` umbenennen und
`gh release create v1.3 BLE-GPS-XC-Tracer.apk --repo NickPD09/ble-gps-xc-tracer` ausführen. Bleibt der
Dateiname gleich, zeigt der Link oben automatisch auf die neueste Version. Hinweis: Eine mit dem Debug-Schlüssel
eines anderen Rechners signierte APK lässt sich nicht über diese Version installieren – dann vorher deinstallieren.

## XC Tracer einstellen

Der Tracer muss ein BLE-Format **mit Position** senden. Laut Herstellerhandbuch (Mini III GPS bzw. Mini V) ist das
nur `XCTRACER` (Sätze `$XCTRC`); `LK8EX1` und `LXWP0` enthalten keine Position.

1. Tracer per USB an den PC anschließen und kurz einschalten → er erscheint als Laufwerk.
2. Die Konfigurationsdatei öffnen (beim Mini III `XC_TRACER_II.TXT`; beim Mini IV den Dateinamen am Gerät prüfen).
3. Einstellen:

   ```text
   stringToSend=XCTRACER
   sendDataOver=BLE
   ```

4. Datei speichern, Laufwerk auswerfen, Tracer normal einschalten (erst dann übernimmt er die Einstellung).

Sendet der Tracer nur `$LK8EX1`/`$LXWP0`, zeigt die App im Parserstatus genau diesen Hinweis.

## Berechtigungen

| Berechtigung | Wofür |
|---|---|
| Geräte in der Nähe (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`) | Tracer suchen und verbinden |
| Standort (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`) | Smartphone-GPS als Fallback, Fused-Mock-Modus, Hintergrundbetrieb mit Standort |
| Internet, Netzwerkstatus | Kartenkacheln, Ortssuche, Routenberechnung; Hinweis bei fehlender Verbindung |
| Benachrichtigungen (`POST_NOTIFICATIONS`, ab Android 13) | Dauer-Benachrichtigung des Dienstes |
| Foreground Service (`connectedDevice`, `location`) | Betrieb im Hintergrund |
| `ACCESS_MOCK_LOCATION` | nur damit die App in den Entwickleroptionen auswählbar ist |

Die App fragt die Laufzeitberechtigungen im Einrichtungsassistenten bzw. unter **Einstellungen → Berechtigungen** an.

## Einrichtung für simulierte Standorte (einmalig)

1. **Entwickleroptionen aktivieren:** Einstellungen → Telefoninfo → 7× auf „Build-Nummer“ tippen
   (je nach Hersteller unter „Softwareinformationen“).
2. **Mock-App wählen:** Einstellungen → System → Entwickleroptionen → „App für simulierte Standorte auswählen“ →
   **BLE GPS Provider**.
3. **Standort einschalten** (Schnelleinstellungen). Ohne eingeschalteten Standort gibt Android auch simulierte
   Positionen nicht an andere Apps weiter.
4. Empfohlen: **Akku-Optimierung** für die App deaktivieren (Einstellungen → Berechtigungen → „Akku-Einstellungen“).

**Einstellungen → Mock Location** zeigt zu jedem Schritt ✓/○ und öffnet die passende Systemseite.
Für die Karte in dieser App ist Mock Location **nicht** nötig – nur für andere Apps wie Google Maps.

## Bedienung: Start und Stop

Beim ersten Start führt der **Einrichtungsassistent** durch alle Schritte. Danach:

1. Bereich **Geräte** → „Nach GPS-Geräten suchen“ → beim XC Tracer **Verbinden**.
   Die App startet den Dienst; in der Statusleiste erscheint die Benachrichtigung „BLE GPS Provider“.
   Der Status zeigt in Klartext, was passiert („Warte auf GPS-Signal …“, „GPS bereit – 9 Satelliten“).
2. Bereich **Karte**: Die Position erscheint, oben steht die Quelle („Quelle: XC Tracer“).
   Ziel suchen (Eingabe bestätigen) oder **lange auf die Karte tippen** → Verkehrsmittel wählen →
   **Navigation starten**. „Navigation beenden“ jederzeit unten.
3. Optional für andere Apps: **Einstellungen → Mock Location** → „Simulierten Standort bereitstellen“. Solange
   simulierte Standorte aktiv sind, zeigt die App einen orangen Hinweis, die Benachrichtigung heißt „Simulierter
   Standort aktiv“. Google Maps öffnen: Der blaue Punkt folgt jetzt dem Tracer.
4. Schalter aus beendet nur die Einspeisung (BLE bleibt verbunden). **Trennen** oder „Beenden“ in der
   Benachrichtigung beendet den Dienst; Android verwendet danach wieder das Handy-GPS.

> **Sicherheit:** Die Navigation ist Straßen-, Rad- und Fußwegrouting auf Basis von OpenStreetMap. Sie ist **nicht**
> für die Navigation in der Luft (Gleitschirm, Segelflug) geeignet.

**Datenquellen:** Karte © OpenFreeMap, © OpenMapTiles, © OpenStreetMap-Mitwirkende · Suche: Nominatim ·
Routen: OSRM-Server der FOSSGIS (routing.openstreetmap.de). Alle ohne API-Key und kostenlos, aber nur für geringe,
nicht-kommerzielle Nutzung gedacht und ohne Verfügbarkeitsgarantie.

## Rohdaten aufzeichnen (Testdaten)

**GPS-Daten → Expertenbereich** → „Rohdaten in Datei protokollieren“. Die App schreibt jede empfangene Zeile
unverändert in `Android/data/at.htlybbs.blegps/files/logs/raw_JJJJMMTT_hhmmss.log`; Verbindungsereignisse stehen als
`#`-Zeilen dazwischen. Zusätzlich **„Diagnosemodus: BLE-Pakete als Hex“** einschalten, wenn unklar ist, was der Tracer
überhaupt sendet: dann steht jedes Bluetooth-Paket als `#RX …`-Zeile im Log.
„Log exportieren“ verschickt die Datei (Mail, Drive …). **Die Datei enthält Positionen** – nach der Auswertung mit
„Logs löschen“ entfernen. Logging ist standardmäßig aus.

Für automatische Tests das Log nach `app/src/test/resources/logs/` kopieren und `gradlew testDebugUnitTest` ausführen.

## Troubleshooting

| Problem | Lösung |
|---|---|
| Tracer erscheint nicht in der Liste | Tracer eingeschaltet? Bluetooth an? Berechtigung „Geräte in der Nähe“ erteilt? Ist der Tracer noch mit einer anderen App (z. B. XCTrack) verbunden, sieht ihn das Handy meist nicht. Der Name kann per `bleName` geändert sein – dann am RSSI/der Adresse erkennen. |
| „Zu viele Scans“ | Android erlaubt nur 5 Scan-Starts in 30 s; kurz warten. |
| Verbunden, aber keine Daten | Nach 10 s erscheint ein Hinweis. Expertenbereich: Bytes/s > 0? „Datenquelle (Characteristic)“ erkannt? Wenn nicht: Tracer-Ausgabeformat prüfen, Diagnosemodus einschalten und Log exportieren, ggf. eine Characteristic fest wählen. |
| Parserstatus „LK8EX1 enthält keine Position“ | Am Tracer `stringToSend=XCTRACER` einstellen (siehe oben). |
| Viele Prüfsummenfehler | Abstand Handy–Tracer verringern; Fehleranzahl im Expertenbereich beobachten. |
| Karte bleibt leer / „Keine Internetverbindung“ | Karte, Suche und Routen brauchen Internet. Bereits angesehene Gebiete bleiben im Zwischenspeicher. |
| „Smartphone-GPS“ steht nicht zur Verfügung | Während Mock Location aktiv ist, liefert Android statt des Smartphone-GPS die eigene simulierte Position – der Fallback ist dann bewusst gesperrt. |
| Keine Route gefunden | Ziel mit diesem Verkehrsmittel nicht erreichbar oder zu weit von Straße/Weg entfernt – anderes Verkehrsmittel oder Ziel wählen. |
| Mock Location „Einrichtung erforderlich“ | App in den Entwickleroptionen als Mock-App wählen. Die Einspeisung startet danach innerhalb von 1 s automatisch. |
| Google Maps zeigt weiter den Handy-Standort | Standort an? Mock aktiv („Systemstandort wird aktualisiert“)? Option „Fused Location Provider“ an? Google Maps einmal schließen und neu öffnen. |
| Verbindung bricht ab | Die App verbindet selbst neu (Status zeigt den Versuch). Bei Status 133 Bluetooth aus- und wieder einschalten. |
| Dienst wird nach einiger Zeit beendet | Akku-Optimierung deaktivieren; bei Xiaomi, Huawei, Samsung zusätzlich die herstellerspezifischen Energiesparregeln für die App lockern. |
| Nach einem Absturz liefert das Handy kein GPS mehr | App öffnen, verbinden und unter Einstellungen → Mock Location den Schalter ausschalten bzw. Dienst beenden; notfalls in den Entwickleroptionen die Mock-App-Auswahl auf „Keine“ setzen. |

## Weitere Dokumente

- [TECHNICAL_DOCUMENTATION.md](TECHNICAL_DOCUMENTATION.md) – Architektur, Klassen, Datenfluss
- [TESTPLAN.md](TESTPLAN.md) – automatisierte Tests, Hardware-, Reconnect-, Dauer- und Google-Maps-Test
- [OPEN_ISSUES.md](OPEN_ISSUES.md) – unbestätigte Hardwaredetails und offene Fragen

## Team

Auftraggeber und Betreuung: Johann Burgstaller · Projektleitung: Marcel Berger ·
Team: Peter Dammerer, Elias Köberl, Maximilian Walter, Nicole Fohringer
