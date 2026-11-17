# Technische Dokumentation – BLE GPS Provider

Gilt für den Stand im Ordner `App_Quellcode`. Grundlage: Projekthandbuch v2.1, Technisches Konzept BLE-GPS
(`1.2_Grundlagen_und_Recherche/1.2.2_IGC-Format_und_NMEA_analysieren`); Codebeispiele daraus wurden geprüft und, wo nötig, korrigiert
(z. B. keine feste Genauigkeit von 1 m, keine erfundenen XC-Tracer-UUIDs, Prüfsummenkontrolle, Threading).

## 1. Technische Eckdaten

| Bereich | Wahl | Begründung |
|---|---|---|
| Sprache, UI | Kotlin 2.0.21, Jetpack Compose (BOM 2024.12.01, Material 3) | Vorgabe; Kotlin 2.0 bringt den Compose-Compiler als Gradle-Plugin |
| Build | Gradle 8.14.3 (Wrapper), AGP 8.9.1, JDK 17–24, Kotlin DSL | stabile, zueinander passende Versionen; Gradle 8.14 läuft auch unter JDK 24 (8.11 nicht) |
| minSdk | **31 (Android 12)** | Vorgabe „Android 12 und neuer“; ab API 31 gibt es `BLUETOOTH_SCAN/CONNECT` und `ProviderProperties` für Test-Provider – keine Altlasten-Pfade nötig |
| target/compileSdk | 35 (Android 15) | Foreground-Service-Typen (Android 14+), Edge-to-Edge |
| Weitere Bibliotheken | core-ktx 1.15.0, activity-compose 1.9.3, lifecycle 2.8.7, coroutines 1.9.0, play-services-location 21.3.0, material-icons-extended | |
| Karte | MapLibre Android 13.0.0 (Paket `android-sdk-opengl`), Kartenstile von OpenFreeMap | Open Source, **kein API-Key, keine Kosten**; 13.0 bringt das Farbrelief (`ColorReliefLayer`), ab 13.1 bräuchte es Kotlin 2.2; OpenGL statt Vulkan (Standardpaket), weil Vulkan beim Verlassen der Karte abstürzte |
| Gelände | Mapzen Terrain Tiles auf AWS Open Data (Terrarium-Kodierung) | frei ohne Key; Quelle für Farbrelief und Schummerung |
| Lufträume | openAIP-Exporte (GeoJSON), Lizenz CC BY-NC 4.0 | frei für nicht-kommerzielle Nutzung mit Quellenangabe (in den Einstellungen angezeigt) |
| Routing / Suche | OSRM-Server der FOSSGIS (`routing.openstreetmap.de`), Nominatim | frei nutzbar ohne Key bei geringer, nicht-kommerzieller Nutzung mit Quellenangabe |
| Tests | JUnit 4.13.2, org.json 20240303 (nur Tests) | |

Das technische Konzept schlug als Mindestversion Android 10 vor (T4). Umgesetzt ist Android 12 laut Vorgabe; die
Entscheidung ist im Team zu bestätigen (OPEN_ISSUES.md).

## 2. Architektur

```text
XC Tracer Mini IV GPS
   │ Bluetooth LE, GATT-Notifications (alle Kandidaten abonniert, MTU 247 angefragt)
   ▼
VarioForegroundService (eigener Worker-Thread)
   ├─ BleConnectionManager    Verbinden, GATT, CCCD-Warteschlange, MTU, Reconnect
   ├─ SentenceBuffer je Char. Bytes → ganze Zeilen (Fragmente, CR/LF/CRLF, NUL-Auffüllung)
   ├─ NmeaParser/XctrcParser  Zeile → GpsPosition (XOR-Prüfsumme, Pflichtfelder, Fix, Wertebereiche, Zeit)
   ├─ PositionMerger          RMC+GGA derselben Epoche zusammenführen, Duplikate/alte Epochen verwerfen
   ├─ MockLocationManager     LocationManager-Test-Provider "gps"   ──► Google Maps / andere Apps
   ├─ FusedLocationController optional: Fused Provider im Mock-Modus
   └─ RawDataLogger           optional: Rohzeilen, im Diagnosemodus zusätzlich BLE-Pakete (Hex)
   │
   ▼ StateFlow<ProviderState>  (externe Position, unabhängig von Mock Location)
MainViewModel ── GpsSourceSelector ◄── PhoneLocationSource (Smartphone-GPS, nur bei sichtbarer App)
   │              (Automatisch / nur extern / nur Smartphone)
   ├─► MapScreen (MapLibre): Live-Position, Richtung, Genauigkeit, Folgen/Manuell
   └─► NavigationController ◄── OsrmRouter (Route), NominatimSearch (Ziele)
          └─ RouteTracker: Reststrecke, Restzeit, nächstes Manöver, Routenabweichung
```

MVVM: Die Compose-Screens zeigen nur Zustand an und rufen Methoden des `MainViewModel` auf. Das ViewModel startet
und stoppt den Service per Intent und liest dessen Zustand aus `VarioForegroundService.state`. Einstellungen liegen
in einem prozessweiten `SettingsRepository`, das Service und Oberfläche gemeinsam beobachten.

**Zentrale Positionsquelle:** Karte und Navigation lesen die Position aus `MainViewModel.source`
(`GpsSourceSelector`), nicht über Android Mock Location. Die integrierte Karte funktioniert deshalb auch, wenn
Mock Location ausgeschaltet oder nicht eingerichtet ist. Mock Location bleibt der Weg zu *anderen* Apps.

### Paketübersicht (`app/src/main/java/at/htlybbs/blegps`)

| Paket / Klasse | Aufgabe |
|---|---|
| `MainActivity` | Einstieg, Theme (Dunkel/Hell/System), Edge-to-Edge |
| `ble/BleScanner` | BLE-Scan (20 s, ohne Filter), Duplikate per MAC-Adresse vermeiden, XC Tracer zuerst |
| `ble/BleConnectionManager` | genau eine GATT-Verbindung, Service-Discovery, Notifications, Reconnect |
| `ble/GattServiceDiscovery` | GATT-Services beschreiben, Kandidaten für Notifications wählen |
| `parser/SentenceBuffer` | Streaming-Puffer für BLE-Pakete |
| `parser/ChecksumValidator` | NMEA-XOR-Prüfsumme |
| `parser/NmeaParser` | RMC/GGA beliebiger Talker-ID, Einstieg für alle Zeilen |
| `parser/XctrcParser` | `$XCTRC` des XC Tracer |
| `parser/PositionMerger` | entscheidet, welche Positionen an Android gehen |
| `model/*` | `GpsPosition`, `BleDevice`, `ConnectionState`, GATT-Infos, `ProviderState` |
| `location/MockLocationManager` | Test-Provider anlegen, Positionen setzen, sauber entfernen |
| `location/FusedLocationController` | optionaler Fused-Mock-Modus der Play-Dienste |
| `location/GpsSourceSelector` | wählt die Position für Karte/Navigation (extern bevorzugt, sonst Smartphone), kennzeichnet veraltete Positionen |
| `location/PhoneLocationSource` | Smartphone-GPS als Fallback, verwirft eigene Mock-Positionen |
| `navigation/OnlineServices` | `OsrmRouter` (Route), `NominatimSearch` (Ortssuche), `Http` (User-Agent, ≥ 1,1 s Abstand) |
| `navigation/RouteTracker` | Fortschritt entlang der Route, Abweichung in Metern |
| `navigation/NavigationController` | Ablauf Ziel → Route → Start → Verfolgen → Neuberechnung → Ende |
| `navigation/Instructions` | deutsche Abbiegehinweise aus den OSRM-Manövern, Entfernungs-/Zeitformat |
| `service/VarioForegroundService` | Foreground Service, verbindet alle Bausteine |
| `service/RawDataLogger` | Rohdaten-Datei (Testdaten) |
| `data/SettingsRepository` | Einstellungen: Gerät, Mock, Fused, Logging, Diagnosemodus, GPS-Quelle, Design, Karte, Verkehrsmittel, Assistent erledigt, Characteristic je Gerät |
| `ui/*` | `MainScreen` (Bottom-Navigation), `MapScreen`, `DevicesScreen`, `GpsDataScreen` (Dashboard + Expertenbereich), `SettingsScreen`, `OnboardingScreen`, `FriendlyStatus`, `MainViewModel`, `Theme`, `Components` |

## 3. BLE-Datenfluss

1. **Scan** (`BleScanner`): `BluetoothLeScanner.startScan` ohne Filter, Modus *Low Latency*, Stopp nach 20 s.
   `BLUETOOTH_SCAN` trägt `neverForLocation`: Die App leitet aus Scan-Ergebnissen keinen Standort ab, daher braucht
   der Scan keine Standortfreigabe. Der Name stammt aus den Advertising-Daten. Geräte mit Namen `XC-Tracer`
   (Mini III ab Werk) oder `XCT…` (Mini V ab Werk) werden oben einsortiert.
2. **Verbinden** (`BleConnectionManager`): `connectGatt(…, TRANSPORT_LE, handler)`. Alle GATT-Callbacks laufen über
   den Handler des Service-Worker-Threads; auch alle Methoden werden dort aufgerufen. Damit gibt es keine parallelen
   Zugriffe und GATT-Operationen laufen strikt nacheinander.
3. **Service-Discovery** → `GattServiceDiscovery.describe()` wandelt die Android-Objekte in testbare Datenklassen.
4. **Kandidaten für Notifications** (`selectNotifyCandidates`): Ist eine Characteristic manuell gespeichert, nur
   diese. Sonst **alle** Notify/Indicate-Characteristics außerhalb der Bluetooth-Standardservices `0x18xx`
   (höchstens 6), Nordic UART TX (`6e400003-…`) und HM-10 `FFE1` zuerst. Diese Profile sind öffentlich dokumentiert,
   aber **für den XC Tracer nicht bestätigt**.
   *Warum alle?* Bisher wurde automatisch genau eine „erste herstellerspezifische“ Characteristic gewählt. Ist das die
   falsche, kommen keinerlei Daten an – genau das zeigt das vorhandene Log `raw_20261020_102633.log` (nur die
   Startzeile, keine einzige Datenzeile). Jetzt entscheidet der Inhalt: Die erste Characteristic, die einen Satz mit
   **gültiger Prüfsumme** liefert, wird zur Datenquelle (`dataCharacteristic`); Daten anderer Kandidaten werden danach
   nur noch gezählt.
5. **Notifications:** je Kandidat `setCharacteristicNotification(true)` (lokal) und Schreiben des CCCD `0x2902`
   (`ENABLE_NOTIFICATION_VALUE` bzw. `ENABLE_INDICATION_VALUE`); ab API 33 mit `writeDescriptor(descriptor, value)`,
   davor mit der alten API. Android erlaubt nur einen GATT-Vorgang gleichzeitig, deshalb eine Warteschlange: der
   nächste CCCD-Schreibvorgang folgt in `onDescriptorWrite`. Lehnt das Gerät einen Kandidaten ab (z. B. Kopplung
   nötig), wird er übersprungen. „Notifications aktiv“, sobald mindestens einer abonniert ist.
6. **MTU:** danach `requestMtu(247)`. Rein optional – größere Pakete bedeuten weniger Fragmente, der Puffer setzt
   aber auch 20-Byte-Pakete korrekt zusammen. Die ausgehandelte MTU steht im Expertenbereich.
7. **Daten:** `onCharacteristicChanged` (API 33+: Wert als Kopie; API 31/32: Wert sofort kopieren) → Byte-Array an den
   Worker-Thread → `SentenceBuffer` der jeweiligen Characteristic. Gezählt werden Bytes/s, Sätze/s, gültige Sätze/s.
8. **Watchdog:** Kommen 10 s nach „Notifications aktiv“ keine Bytes bzw. keine gültigen Sätze, zeigt die App einen
   Hinweis mit Lösungsvorschlag (Tracer-Ausgabeformat prüfen, andere Characteristic wählen, Diagnosemodus).

### Reconnect

| Situation | Verhalten |
|---|---|
| Erster Verbindungsaufbau scheitert | Direktverbindung (`autoConnect=false`) mit 20-s-Zeitlimit, Wiederholung nach 1, 2, 4, 8, dann alle 10 s |
| Bestehende Verbindung bricht ab | sofort `autoConnect=true`: Der Bluetooth-Controller verbindet ohne Zeitlimit, sobald der Tracer wieder sendet – auch bei ausgeschaltetem Bildschirm, ohne dass die App die CPU wach hält |
| Hintergrund-Verbindung scheitert mit Fehler | Backoff wie oben, danach wieder Hintergrund-Verbindung |
| Bluetooth aus | Neuversuch im Backoff, bis Bluetooth wieder an ist |
| Fehlende Berechtigung, keine Notify-Characteristic | Zustand „Fehler“, kein Neuversuch (würde nichts ändern) |

Vor jedem Versuch wird der alte GATT-Client mit `disconnect()` und `close()` freigegeben: nie zwei Verbindungen,
keine Client-Lecks (sonst Status 133). Nach erfolgreicher Verbindung wird der Puffer geleert.

## 4. Parser

### SentenceBuffer

- Verarbeitet Byte-Arrays, keine Strings: Bytes werden als ISO-8859-1 gelesen (ein Byte = ein Zeichen; NMEA ist
  reines ASCII, daher identisch mit ASCII/UTF-8 – aber ohne Ersatzzeichen, wenn ein Paket mitten in einem Zeichen endet).
- `0x00` wird übersprungen: manche BLE-Module füllen Notifications auf eine feste Länge mit NUL auf.
- CR, LF und CRLF beenden eine Zeile (auch über Paketgrenzen); Leerzeilen entfallen.
- `$` beginnt immer einen neuen Satz. Ein Rest ohne Zeilenende wird trotzdem ausgegeben: War er ein vollständiger
  Satz, besteht er die Prüfsumme, sonst verwirft ihn der Parser. So geht bei verlorenem Zeilenende kein Satz verloren.
- Zeilen über 256 Zeichen gelten als beschädigt: Sie werden verworfen und gezählt, bis zum nächsten Zeilenende
  bzw. `$` wird übersprungen.
- Ein eigener Puffer je Characteristic, damit sich Datenströme mehrerer Kandidaten nicht vermischen; alle Puffer
  werden bei jedem Verbindungswechsel verworfen.

### Prüfsumme und Grundregeln

- XOR aller Zeichen zwischen `$` und `*`, zwei Hex-Ziffern. Fehlende oder falsche Prüfsumme → Satz verworfen.
- Ein Feld, das vorhanden, aber ungültig ist, macht den ganzen Satz ungültig. Leere optionale Felder ergeben `null`.
- Zahlen werden streng geprüft (kein Exponent, kein `NaN`/`Infinity`).
- Höhe außerhalb −500 … 18 000 m (COCOM-Grenze ziviler Empfänger) gilt als fehlerhaft.

### RMC und GGA (`NmeaParser`)

| Satz | Gültiger Fix | Liefert |
|---|---|---|
| `$--RMC` (GP, GN, GL, GA, GB, BD …; NMEA 2.0 bis 4.1) | Status `A` und, falls vorhanden, Modus A/D/P/R/F | Breite, Länge, Geschwindigkeit (Knoten × 1852/3600 → m/s), Kurs, Datum, Zeit |
| `$--GGA` | Qualität 1–5 (0 = kein Fix; 6 geschätzt, 7 manuell, 8 Simulation werden verworfen) | Breite, Länge, Höhe, Satelliten, HDOP, Zeit |

Uhrzeit (`hhmmss.ss`) und Datum (`ddmmyy`) werden auf gültige Werte geprüft (z. B. 25 Uhr oder 32. Tag → ungültig).

Koordinaten-Umrechnung „Grad und Minuten“ → Dezimalgrad: `4807.038,N` = 48° + 7,038′/60 = **48,1173°**,
`01131.000,E` = 11° + 31′/60 = **11,5166667°**; Süd und West werden negativ. Minuten ≥ 60, Breite > 90° oder
Länge > 180° sind ungültig.

### $XCTRC (`XctrcParser`)

Feldfolge laut XCSoar-Treiber (`src/Device/Driver/XCTracer/Parser.cpp`), Beispielsatz mit korrekter Prüfsumme:

```text
$XCTRC,year,month,day,hour,minute,second,centisecond,latitude,longitude,altitude,
       speedoverground,course,climbrate,res,res,res,rawpressure,batteryindication*checksum
$XCTRC,2015,8,11,10,56,23,80,48.62825,8.104885,129.4,0.01,322.76,-0.05,,,,997.79,77*66
```

- Breite/Länge in vorzeichenbehafteten Dezimalgrad; Geschwindigkeit wird wie in XCSoar als m/s übernommen.
- Exakt 18 Datenfelder, sonst „Format weicht ab“ (es werden keine Felder geraten).
- Kein eigenes Fix-Kennzeichen: Fehlen Datum, Zeit oder Koordinaten, gilt der Satz als „kein Fix“; 0°/0° ebenso
  (Schutzheuristik).
- Steigrate, Luftdruck und reservierte Felder werden nicht ausgewertet (Vario ist Nicht-Ziel). Der Akkustand wird
  nur angezeigt.
- **Nicht am Mini IV verifiziert** – siehe OPEN_ISSUES.md.

### PositionMerger

- `$XCTRC` hat Vorrang; kommen innerhalb von 2 s auch RMC/GGA, werden diese ignoriert.
- `$XCTRC` wird nur weitergegeben, wenn die GNSS-Zeit fortschreitet: keine wiederholte, alte Position als neue.
- RMC und GGA derselben Epoche (gleiche UTC-Zeit) werden zusammengeführt (Höhe/Satelliten/HDOP aus GGA,
  Geschwindigkeit/Kurs/Datum aus RMC; Quelle `RMC_GGA`). Werte verschiedener Epochen werden nie vermischt. Sendet ein
  Gerät nur einen der beiden Typen, wird dieser direkt verwendet.
- Doppelt empfangene Sätze derselben Epoche werden verworfen; ebenso Epochen, die zeitlich vor der zuletzt
  weitergegebenen liegen (verspätete Daten). Der Tageswechsel 23:59:59 → 00:00:00 UTC gilt nicht als Rücksprung.

### Datenmodell `GpsPosition`

`latitude`, `longitude`, `source` (RMC, GGA, RMC+GGA, XCTRC) sowie optional `altitudeM`, `speedMps`, `courseDeg`
(Bewegungsrichtung), `satellites`, `hdop`, `utcTime`, `utcDate`, `batteryPercent`. Optionale Werte sind `null`, wenn
der Satz sie nicht enthält – es werden keine Standardwerte erfunden. Ein `GpsPosition`-Objekt entsteht nur für einen
gültigen Fix (`fixValid` ist damit implizit wahr; Sätze ohne Fix ergeben `ParseResult.NoFix`).

## 5. Mock Location (LocationManager)

- **Freigabe prüfen:** `AppOpsManager.unsafeCheckOpNoThrow(OPSTR_MOCK_LOCATION, …) == MODE_ALLOWED`. Ohne
  Mock-App-Auswahl ignoriert Android die Aufrufe je nach Version still oder wirft eine `SecurityException`;
  die App zeigt dann „Einrichtung erforderlich“.
- **Start:** alten Test-Provider entfernen (falls vorhanden), `addTestProvider("gps", ProviderProperties)`
  (Satellit, Höhe, Geschwindigkeit, Kurs, Genauigkeit *fine*), `setTestProviderEnabled(true)`.
- **Position** (`MockLocationManager.toLocation`): Breite, Länge; Höhe, Geschwindigkeit und Kurs nur, wenn
  vorhanden; `time` = Empfangszeit (UTC), `elapsedRealtimeNanos` = Empfangszeit seit Boot – Android verwirft
  Positionen ohne diese Werte.
- **Genauigkeit:** Mit HDOP: HDOP × 5 m (typischer Entfernungsfehler eines Einfrequenz-GNSS-Empfängers), mindestens
  3 m. `$XCTRC` enthält keinen HDOP → konservativ 10 m. Keine vorgetäuschte Genauigkeit von 1 m.
- **Veraltete Daten:** Es werden nur neu empfangene, gültige Positionen weitergegeben, nie alte mit neuem
  Zeitstempel. Ohne neue Position länger als 5 s zeigt die App „warte auf gültige Position“.
- **Fix verloren:** Sätze ohne Fix werden nicht weitergegeben, „GPS-Fix ungültig“ wird angezeigt.
- **Stopp:** `setTestProviderEnabled(false)`, `removeTestProvider("gps")` → Android nutzt wieder das Handy-GPS.
- **Laufende Kontrolle:** Der Service prüft jede Sekunde, ob die Mock-Freigabe entzogen oder neu erteilt wurde.
- Android markiert alle so eingespeisten Positionen selbst als simuliert (`isMock`). Die App zeigt einen
  unübersehbaren Hinweis „SIMULIERTER STANDORT AKTIV“; auch die Benachrichtigung trägt diesen Titel.

## 6. Fused Location Provider (optional)

- Nur, wenn Google-Play-Dienste verfügbar sind und die Standortberechtigung erteilt ist.
- `setMockMode(true)` beim Start, `setMockLocation(location)` für jede Position, `setMockMode(false)` beim Stopp.
- Fehler kommen asynchron und werden einmal gemeldet, nicht bei jeder Position.
- Konflikt mit anderen Quellen: Ohne Mock-Modus kann der Fused Provider weiterhin echte WLAN-/Mobilfunk-Positionen
  des Handys einmischen (Springen zwischen Handy- und Tracer-Position). Im Mock-Modus meldet er laut
  Play-Services-Dokumentation nur noch die per `setMockLocation` gesetzten Positionen.
- Der LocationManager-Test-Provider bleibt eigenständig nutzbar (Option abschaltbar, Geräte ohne Play-Dienste).
- Google Maps bezieht Standorte in der Regel über den Fused Provider. Wie jede andere App simulierte Standorte
  verarbeitet, **kann nicht garantiert werden** (manche Apps lehnen Mock-Positionen ab).

## 7. Foreground Service

- Typen `connectedDevice|location` (Manifest), Berechtigungen `FOREGROUND_SERVICE`,
  `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `FOREGROUND_SERVICE_LOCATION`. Der Typ `location` wird nur verwendet, wenn
  die Standortberechtigung erteilt ist (sonst wirft Android 14+ eine `SecurityException`).
- Start ausschließlich aus der sichtbaren App (`startForegroundService` → sofort `startForeground`). Das ViewModel
  prüft vorher Bluetooth-Berechtigung und Bluetooth-Status.
- `START_NOT_STICKY`: Android startet den Dienst nicht selbst im Hintergrund neu (keine unerlaubten Hintergrundstarts).
- Dauer-Benachrichtigung (Kanal „GPS-Provider“, leise) mit Verbindungsstatus, Position und Aktion „Beenden“;
  sie wird nur bei geändertem Text aktualisiert.
- Ein eigener `HandlerThread` verarbeitet BLE, Parser, Mock und Logging; Coroutines auf diesem Thread für die
  Einstellungs-Beobachtung und den Sekundentakt (Sätze/s, Aktualität, Mock-Freigabe, Benachrichtigung).
- `onDestroy`: BLE trennen, Fused-Mock aus, Test-Provider entfernen, Log schließen, Benachrichtigung entfernen.
- Speicher begrenzt: Puffer 256 Zeichen, 30 Rohzeilen und 50 Ereignisse im Speicher, Log-Datei max. 50 MB.

## 8. Karte und Navigation

### Positionsquelle (`GpsSourceSelector`)

| Einstellung | Verhalten |
|---|---|
| Automatisch (Standard) | Aktueller XC-Tracer-Fix hat Vorrang. Ist er älter als 5 s oder fehlt, wird das Smartphone-GPS verwendet – sichtbar als „XC Tracer ohne aktuelle Position – Smartphone-GPS wird verwendet“. Liefert der Tracer wieder, wird sofort zurückgewechselt. |
| Nur externes GPS | ausschließlich XC Tracer |
| Nur Smartphone-GPS | ausschließlich internes GPS |

Ist nichts aktuell, bleibt die zuletzt bekannte Position nur als „veraltet“ sichtbar (grauer Punkt); `usable` ist
dann `null`, d. h. Navigation und Routenberechnung verwenden sie nicht. Das Smartphone-GPS (`PhoneLocationSource`)
läuft nur, solange die App sichtbar ist, und verwirft Positionen mit `Location.isMock` – ist Mock Location aktiv,
liefert Android auf dem GPS-Provider nämlich die eigenen simulierten Positionen.

### Karte (`MapScreen`)

- MapLibre `MapView` in Compose (`AndroidView`), Lebenszyklus wird weitergereicht. Kartenstile von OpenFreeMap
  (Liberty, Positron, Dark; „passend zum Design“ wählt hell/dunkel). Attribution von MapLibre bleibt sichtbar.
- Positionsanzeige über die `LocationComponent` **ohne** eigene Standortermittlung (`useDefaultLocationEngine(false)`):
  jede neue, aktuelle Position wird mit `forceLocationUpdate` übergeben. Pfeil bei vorhandener Bewegungsrichtung,
  Genauigkeitskreis, nach 5 s ohne Update grau (Stale-State).
- Folgen: `CameraMode.TRACKING` (Norden oben) bzw. `TRACKING_GPS` (in Bewegungsrichtung, Option bzw. während der
  Navigation). Verschiebt der Nutzer die Karte, endet das Folgen; die Positionstaste zentriert wieder.
- Route als `LineLayer`, Ziel als `CircleLayer` aus GeoJSON-Quellen.

### Gelände (`MapTerrain`)

- `RasterDemSource` mit den Terrarium-Kacheln (bis Zoom 15). Darüber ein `ColorReliefLayer` (Farbe nach Höhe, 0 m grün
  bis 3400 m weiß; Deckkraft hell 0,55, dunkel 0,38) und ein `HillshadeLayer` (Schummerung). Beide liegen unter den
  Gewässern der Grundkarte, damit Wasser, Straßen und Beschriftungen darüber bleiben.
- „Geneigte Ansicht“ kippt die Kamera. Echtes 3D-Gelände unterstützt MapLibre Native für Android in keiner Version.
- **Höhenkarte** (Berg-Knopf auf der Karte, Einstellung `heightMap`): dieselbe Relief-Ebene mit kräftigen Stufen alle
  500 m (`HEIGHT_STOPS`: grün, hellgrün, gelb, orange, orangerot, rot, dunkelrot, lila, weiß ab 4000 m) und Deckkraft
  0,8. Die Legende auf der Karte nutzt dieselbe Liste, Karte und Legende passen also immer zusammen. `setTerrain()`
  schaltet zwischen dezent, Höhenkarte und aus.

### Lufträume (`airspace/`, `MapAirspace`)

- **Daten:** `OpenAipParser` liest die openAIP-GeoJSON-Exporte, ordnet jeden Typ einer `AirspaceCategory` zu
  (`categoryOf`; im Zweifel darstellen) und behält nur Lufträume im Raum 45,4–50,2° N / 8,0–18,8° O.
  `AirspaceRepository` lädt den heruntergeladenen Stand, sonst den eingebauten (`assets/airspace`, Datum in
  `stand.txt`). Die Aktualisierung schreibt atomar (temporäre Datei, `fsync`, Umbenennen); beschädigte Dateien führen
  zurück auf den eingebauten Stand.
- **Warnlogik (`AirspaceMonitor`):** Vorauswahl über die Bounding-Box, dann Punkt-in-Polygon mit Löchern und
  Randabstand (lokale Plattkarten-Näherung). Höhe: Grenzen über MSL ±100 m, Flugflächen ±max(250 m, 10 %) – verglichen
  mit der GPS-Höhe, weil die Druckhöhe unbekannt ist; Grenzen über Grund vorsichtig (Untergrenze → ab Boden,
  Obergrenze → unbegrenzt); ohne Höhe zählt nur die Fläche. Reihenfolge: Alarm vor Hinweis, „im Luftraum“ vor „in der
  Nähe“, dann Schwere und Abstand. `AirspaceAlertTracker` meldet eine Warnung einmal, wiederholt sie nach 5 min und
  vergisst sie nach 60 s außer Reichweite.
- **Ausgabe:** Banner auf der Karte (`AirspaceBanner`), in den anderen Reitern als Leiste oben. Im Foreground Service
  zusätzlich der Kanal „airspace_alerts“ (hohe Priorität, Vibration als Alarm). Ohne aktuelle Position ruhen die Warnungen.
- **Darstellung:** Das GeoJSON wird im Hintergrund als Text gebaut (schneller als Java-Objekte über JNI) und gleich beim
  Anlegen der Quelle übergeben. Flächen/Ränder (`airspace-source`) und Namen (`airspace-label-source`) haben **getrennte
  Quellen**: Solange MapLibre auf Schriftzeichen wartet (offline, Ersatzstil ohne Schriften), liefert es keine Kachel der
  betroffenen Quelle aus – mit gemeinsamer Quelle fehlten dann ab Zoom 8 ganze Lufträume. Die Namen stehen in der
  Fläche (Punktplatzierung); entlang des Randes wurden sie fast nie platziert, weil gerade Randstücke innerhalb einer
  Kachel selten lang genug sind. Schrift „Noto Sans Regular“ wie die Grundkarte.
- **Ersatzstil:** Lädt der Online-Stil nicht binnen 8 s, zeigt die Karte einen schlichten Offline-Stil ohne
  Grundkarte, damit Lufträume, Route und Position sichtbar bleiben. Der Online-Stil wird alle 30 s erneut geladen,
  sobald sein Server antwortet.

### Suche und Routing

- **Nominatim:** Suche erst beim Bestätigen (Nutzungsregel: kein Autocomplete), Ergebnisse in der Nähe bevorzugt
  (`viewbox`), `accept-language=de`. Ziel alternativ per **langem Tippen** auf die Karte.
- **OSRM (FOSSGIS):** Profile Auto, Fahrrad, Fuß (`routed-car/-bike/-foot`), `steps=true`, GeoJSON-Geometrie je
  Abschnitt. Fehlercodes `NoRoute`, `NoSegment` usw. werden in verständliche Meldungen übersetzt.
- `Http`: eigener User-Agent, Zeitlimits, höchstens eine Anfrage pro 1,1 s (Nutzungsregeln beider Dienste).
- Entfernung, Fahr-/Gehzeit und Abbiegehinweise stammen **ausschließlich** aus der Antwort des Routingdienstes;
  die App erfindet keine Routen. Ankunftszeit = jetzt + Restzeit laut OSRM.

### Routenführung (`NavigationController`, `RouteTracker`)

- **Luftlinie** (Profil `DIRECT`): `Route.direct()` erzeugt ohne Routingdienst eine gerade Strecke (funktioniert
  offline). Während der Navigation wird sie bei jeder Position neu ab dem aktuellen Standort gebildet – es gibt daher
  keine Routenabweichung und keine Neuberechnung. Angezeigt werden Entfernung, Kurs (`Geo.bearingDeg`, Anfangskurs auf
  dem Großkreis, mit 16-teiliger Himmelsrichtung) und die Restzeit nach der aktuellen Geschwindigkeit (nur über
  1,5 m/s). Lufträume, Gelände und Wind bleiben unberücksichtigt (Hinweis im Panel).

- Nächstgelegener Punkt auf der Routenlinie → aktueller Abschnitt, Strecke bis zum nächsten Manöver, Reststrecke,
  Restzeit (OSRM-Zeit des Abschnitts anteilig + folgende Abschnitte).
- **Routenabweichung:** > 50 m neben der Linie bei 3 aufeinanderfolgenden Positionen → Neuberechnung ab der aktuellen
  Position, frühestens 15 s nach der letzten Berechnung. Schlägt sie fehl, bleibt die alte Route mit Hinweis.
- **Ziel erreicht:** < 25 m Reststrecke bzw. Abstand zum Ziel.
- **Reconnect / Fix-Verlust während der Navigation:** veraltete oder fehlende Positionen ändern weder Fortschritt noch
  lösen sie eine Neuberechnung aus („Warte auf aktuelle Position …“); die nächste aktuelle Position setzt fort.
- **Offline:** `ConnectivityManager`-Callback → Hinweis auf der Karte; Suche und Routenberechnung melden
  „Keine Internetverbindung …“. Bereits angesehene Kartenbereiche kommen aus dem MapLibre-Zwischenspeicher.
- **Sicherheit:** Straßen-/Rad-/Fußwegrouting. Ausdrücklich **keine Luftfahrtnavigation** (Hinweis in Routenpanel,
  Einstellungen und Assistent).

## 9. Oberfläche

Bottom-Navigation mit vier Bereichen, Material 3, Dunkel (Standard) / Hell / wie System, deutsch, Schriftgrößen in
`sp` (Systemschriftgröße), Inhaltsbeschreibungen für Symbole, Live-Region für Abbiegehinweise:

| Bereich | Inhalt |
|---|---|
| Karte | Suche, Live-Position, Quellenanzeige („Quelle: XC Tracer“), Hinweise bei fehlendem Fix/Offline, Zoom- und Positionstasten, Routenpanel (Verkehrsmittel, Entfernung, Restzeit, Ankunft, Start/Ende), Abbiegehinweis |
| Geräte | Status in Klartext („Warte auf GPS-Signal …“, „Verbindung verloren – Wiederverbindung läuft“), Verbinden/Trennen, Auto-Connect, Gerätesuche |
| GPS-Daten | Dashboard (km/h, Höhe, Genauigkeit, Satelliten), Position, Mock-Status; **Expertenbereich** (aufklappbar): Characteristic, MTU, Bytes/s, Satztyp, gültige Sätze/s, Prüfsummenfehler, Rohdaten, letztes BLE-Paket (Hex), GATT-Services, Log-Export, Ereignisse |
| Einstellungen | GPS-Quelle, Mock Location mit Schritt-für-Schritt-Anleitung, Berechtigungen, Karte, Design, Einrichtungsassistent, Sicherheitshinweis |

Beim ersten Start führt ein **Einrichtungsassistent** in 6 Schritten (Willkommen → Berechtigungen → XC Tracer suchen
und verbinden → GPS-Fix → optional Mock Location → zur Karte). `FriendlyStatus` übersetzt technische Zustände und
Fehler in kurze Meldungen mit Lösungsvorschlag.

## 10. Rohdaten-Log

`Android/data/at.htlybbs.blegps/files/logs/raw_JJJJMMTT_hhmmss.log`, ISO-8859-1, eine empfangene Zeile pro Zeile,
Ereignisse als `# hh:mm:ss Text`. **Diagnosemodus** (Expertenbereich): zusätzlich jedes BLE-Paket unverändert als
`#RX <Characteristic> <Hex-Bytes>` – damit sind auch Daten ohne Zeilenende oder Binärdaten sichtbar.
Standardmäßig aus, da die Datei Positionen enthält. Export per „Log exportieren“ (Teilen-Dialog).
Exportierte Logs nach `app/src/test/resources/logs/` kopieren: `RecordedLogReplayTest` spielt sie automatisch
durch Puffer, Parser und Merger (bei `#RX`-Zeilen in der Originalstückelung der BLE-Pakete).

## 11. Bekannte Einschränkungen

- Hardwaredetails des XC Tracer Mini IV (UUIDs, XCTRC-Einheiten, Verhalten ohne Fix) sind nicht verifiziert.
- Ohne Auswahl als Mock-App in den Entwickleroptionen ist keine Einspeisung möglich (ohne Root nicht umgehbar).
- Positionen sind als simuliert markiert; einzelne Apps (z. B. Banking, Spiele) lehnen sie ab.
- `Location.time` ist die Empfangszeit; die BLE-Übertragung (typisch < 100 ms) ist darin nicht herausgerechnet.
- Wird der App-Prozess hart beendet (Absturz, „Beenden erzwingen“), kann der Test-Provider bestehen bleiben, bis die
  App erneut gestartet/gestoppt oder die Mock-App-Auswahl aufgehoben wird.
- `START_NOT_STICKY`: Beendet Android den Prozess (sehr selten bei Foreground Services), muss der Nutzer neu verbinden.
- Hersteller-Energiesparmodi können trotz Foreground Service eingreifen.
- Ohne Benachrichtigungsberechtigung läuft der Dienst, die Benachrichtigung ist aber nicht sichtbar.
- Smartphone-GPS-Fallback ist nicht verfügbar, solange Mock Location aktiv ist (Android liefert dann die eigenen
  simulierten Positionen). Er läuft außerdem nur bei sichtbarer App.
- Karte, Suche und Routing brauchen Internet und hängen von freien Diensten ohne Verfügbarkeitszusage ab
  (OpenFreeMap, Nominatim, FOSSGIS-OSRM). Für mehr als Schul-/Testnutzung eigene Server oder kommerzielle Anbieter.
- Routing ist Straßen-/Wegrouting, keine Luftfahrtnavigation. Sprachansagen gibt es nicht.
- Debug-APK über 100 MB (unoptimiert, 4 CPU-Architekturen). Der Release-Build (R8, nur arm64-v8a/armeabi-v7a, mit dem
  Debug-Schlüssel signiert) hat ca. 27 MB; er läuft nicht auf x86-Emulatoren ohne ARM-Übersetzung.
- **Lufträume:** keine NOTAMs, keine Aktivierungszeiten, keine kurzfristigen Sperren; Flugflächen werden mit der
  GPS-Höhe verglichen; Grenzen über Grund ohne Geländemodell; Datenqualität laut openAIP; nur der eingebaute Raum
  (AT und Grenzgebiete). Kein Ersatz für AIP, NOTAM oder ICAO-Karte, nicht für die Flugnavigation zugelassen.
- Zonennamen brauchen Schriftzeichen vom Kartenserver. Scheitert eine Anfrage (z. B. offline), fordert MapLibre sie bis
  zum App-Neustart nicht erneut an; Flächen, Ränder und Warnungen sind davon nicht betroffen.

## 12. Prüfungen am Entwicklungsrechner

Stand 20.10.2026 (Windows 11, Android SDK vorhanden, JDK 24, Gradle-Wrapper 8.14.3):

- `gradlew testDebugUnitTest`: **102 Unit-Tests, alle bestanden** (12 Testklassen).
- `gradlew assembleDebug`: **erfolgreich**, `app/build/outputs/apk/debug/app-debug.apk`.
- Kompilierung ohne Warnungen.
- Erreichbarkeit der Online-Dienste geprüft (OpenFreeMap-Stile, OSRM-Fußroute, Nominatim-Suche); deren echte
  Antworten liegen als Testdaten unter `app/src/test/resources/fixtures`.

**Emulator-Smoke-Test** (20.10.2026, Pixel 7, Android 15, x86_64 mit WHPX, Grafik über die PC-Grafikkarte,
GPS per `adb emu geo fix`), Debug- und Release-APK:

- Erststart mit Assistent, Berechtigungsdialoge, BLE-Scan (findet im Emulator naturgemäß nichts), Karte mit
  Positionspfeil und Folgen, Ortssuche, Route, Navigation entlang der Route bis „Ziel erreicht“, Neuberechnung beim
  Verlassen der Route, Hell/Dunkel-Wechsel, Expertenbereich.
- Foreground Service mit Test-Geräteadresse: läuft als Typ `connectedDevice|location` mit Benachrichtigung,
  Wiederverbindung mit Backoff, Mock Location legt den Test-Provider an und entfernt ihn beim Ausschalten.
- Kein einziger Absturz (Crash-Puffer leer).
- **Dabei gefundener und behobener Fehler:** Die Positionsanzeige der Karte blieb unsichtbar. MapLibre leitet
  `MapView.onStart()` nur an eine bereits erzeugte Karte weiter; in Compose entsteht sie erst danach. `MapScreen` holt
  den Start jetzt nach (`mapView.onStart()` im `getMapAsync`-Callback). Außerdem zoomt die Karte beim ersten Fix und beim
  Navigationsstart über `LocationComponent` auf Straßenniveau (eine eigene Kamerafahrt würde das Folgen beenden).
- Mit Software-Grafik (`-gpu swiftshader_indirect`) zeichnet MapLibre im Emulator keine Symbole (Beschriftungen,
  Positionspfeil). Das ist eine Emulator-Grenze; mit `-gpu host` ist alles sichtbar.

Nicht durchgeführt: Test auf einem echten Android-Gerät, Test mit dem XC Tracer (Bluetooth, NMEA/XCTRC-Empfang).

**Stand 21.10.2026 (Version 1.1):** `testDebugUnitTest` mit **116 Tests in 13 Klassen bestanden** (neu u. a.
`AirspaceTest` mit echten openAIP-Daten), `assembleRelease` erfolgreich. Emulator wie oben, Release-APK direkt vom
GitHub-Link geladen:

- Erstinstallation mit Assistent und Berechtigungen; Update von der ersten v1.1-APK auf Version 1.1 (Code 2).
- Testpunkt 47,97528° N / 16,50868° O, 300 m: Banner „IM LUFTRAUM: LOR1 (SEIBERSDORF) … + 2 weitere: CTR LOWW,
  TMZ LOWW“; LOR1, CTR, TMZ und TMA bei Zoom 15,5, 10,5 und 7,5 gezeichnet, Namen sichtbar, Gelände farbig mit
  Schummerung.
- Flugmodus: Lufträume, Banner und Hinweis „Keine Internetverbindung“ bleiben; Karte aus Zwischenspeicher bzw. Ersatzstil.
- Langsames Netz beim Start: Ersatzstil nach 8 s, Online-Stil rund 30 s später automatisch nachgeladen.
- Reiterwechsel, Hintergrund/Vordergrund, Bildschirm aus/an: kein Absturz.
- **Gefundene und behobene Fehler:** (1) Ab Zoom 8 fehlten Lufträume (z. B. LOR1), weil die Beschriftung auf Schriften
  wartete und die gemeinsame Quelle blockierte → eigene Quelle für Namen. (2) Namen entlang der Ränder wurden fast nie
  platziert → Namen in der Fläche. (3) Absturz (SIGSEGV im Vulkan-Renderer von MapLibre 13) beim Verlassen der Karte →
  OpenGL-Paket. (4) Ohne Netz beim Start blieb die Karte leer → Ersatzstil mit Neuversuch.

Nicht durchgeführt (v1.1): Luftraum-Benachrichtigung aus dem laufenden Dienst (braucht einen verbundenen Tracer), Test
am echten Handy und im Gelände.

**Stand 21.10.2026 (Version 1.2):** 118 Unit-Tests bestanden (neu: Luftlinie ohne Routingdienst, Kurs und
Himmelsrichtung). Emulator mit Release-APK: Update von 1.1 auf 1.2; Höhenkarte am Großglockner mit Legende; Luftlinie
per langem Tippen (Entfernung, Kurs, Linie ab der neuen Position während der Navigation); Reiterwechsel ohne Absturz.
