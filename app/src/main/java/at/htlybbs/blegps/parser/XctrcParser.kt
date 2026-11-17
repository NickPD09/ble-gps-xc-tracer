package at.htlybbs.blegps.parser

import at.htlybbs.blegps.model.GpsPosition
import at.htlybbs.blegps.model.PositionSource
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime

/**
 * $XCTRC – eigenes Format des XC Tracer (Einstellung am Tracer: stringToSend=XCTRACER).
 * Laut Herstellerhandbuch das einzige BLE-Format des Tracers mit Position ($LK8EX1, $LXWP0 enthalten keine).
 *
 * Feldfolge laut XCSoar-Treiber (src/Device/Driver/XCTracer/Parser.cpp), Breite/Länge in vorzeichenbehafteten Dezimalgrad:
 *   $XCTRC,year,month,day,hour,minute,second,centisecond,latitude,longitude,altitude,
 *          speedoverground,course,climbrate,res,res,res,rawpressure,batteryindication*checksum
 *   Beispiel: $XCTRC,2015,8,11,10,56,23,80,48.62825,8.104885,129.4,0.01,322.76,-0.05,,,,997.79,77*66
 *
 * NICHT am eigenen Gerät verifiziert (siehe OPEN_ISSUES.md): Einheiten von Höhe (m) und Geschwindigkeit (m/s,
 * wie im XCSoar-Treiber) sowie das Verhalten ohne GPS-Fix. Weicht die Feldanzahl ab, wird der Satz verworfen,
 * statt Felder zu raten. Steigrate, Luftdruck und reservierte Felder werden nicht ausgewertet.
 */
object XctrcParser {

    /** "XCTRC" + 18 Datenfelder */
    const val FIELD_COUNT = 19

    /** Wird von [NmeaParser.parse] nach erfolgreicher Prüfsummenkontrolle aufgerufen. */
    internal fun parseFields(f: List<String>): ParseResult {
        if (f.size != FIELD_COUNT) fail("Format weicht ab: ${f.size - 1} statt 18 Datenfelder – Mitschnitt prüfen")
        // Kein eigenes Fix-Kennzeichen: fehlen Datum, Zeit oder Koordinaten, gibt es keinen Fix (wie im XCSoar-Treiber)
        if ((1..9).any { f[it].isEmpty() }) return ParseResult.NoFix("XCTRC")

        val date = try {
            LocalDate.of(int(f[1], "Jahr", 2000..2099), int(f[2], "Monat", 1..12), int(f[3], "Tag", 1..31))
        } catch (e: DateTimeException) {
            fail("Datum ungültig: ${f[1]}-${f[2]}-${f[3]}")
        }
        val time = LocalTime.of(
            int(f[4], "Stunde", 0..23),
            int(f[5], "Minute", 0..59),
            int(f[6], "Sekunde", 0..59),
            int(f[7], "Hundertstel", 0..99) * 10_000_000,
        )
        val latitude = optDouble(f[8], "Breitengrad")!!.also { if (it !in -90.0..90.0) fail("Breitengrad außerhalb ±90°: $it") }
        val longitude = optDouble(f[9], "Längengrad")!!.also { if (it !in -180.0..180.0) fail("Längengrad außerhalb ±180°: $it") }
        // Schutzheuristik: 0°/0° ist typischer Platzhalter ohne Fix (am Gerät nicht verifiziert)
        if (latitude == 0.0 && longitude == 0.0) return ParseResult.NoFix("XCTRC")

        val altitude = optDouble(f[10], "Höhe")?.also { if (it !in NmeaParser.ALTITUDE_RANGE_M) fail("Höhe unplausibel: $it m") }
        val speed = optDouble(f[11], "Geschwindigkeit")?.also { if (it < 0) fail("Geschwindigkeit negativ") }
        val course = optDouble(f[12], "Kurs")?.also { if (it !in 0.0..360.0) fail("Kurs außerhalb 0–360°") }
        val battery = f[18].toIntOrNull()?.takeIf { it in 0..100 }   // nur Anzeige, daher tolerant

        return ParseResult.Position(
            GpsPosition(
                latitude = latitude,
                longitude = longitude,
                source = PositionSource.XCTRC,
                altitudeM = altitude,
                speedMps = speed,
                courseDeg = course?.rem(360.0),
                utcTime = time,
                utcDate = date,
                batteryPercent = battery,
            )
        )
    }

    private fun int(field: String, name: String, range: IntRange): Int =
        (optInt(field, name) ?: fail("$name fehlt")).also { if (it !in range) fail("$name außerhalb $range: $it") }
}
