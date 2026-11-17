package at.htlybbs.blegps.parser

import at.htlybbs.blegps.model.GpsPosition
import at.htlybbs.blegps.model.PositionSource
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.floor

/** Ergebnis der Auswertung einer empfangenen Zeile. */
sealed interface ParseResult {
    data class Position(val position: GpsPosition) : ParseResult

    /** Formal korrekter Satz, aber das Gerät meldet keinen gültigen GPS-Fix. */
    data class NoFix(val type: String) : ParseResult

    /** Formal korrekter Satz ohne Positionsdaten (z. B. $LK8EX1, $GPGSA). */
    data class Ignored(val type: String) : ParseResult

    data class ChecksumError(val reason: String) : ParseResult
    data class Invalid(val reason: String) : ParseResult
}

/**
 * Parser für NMEA-0183-Positionssätze (RMC und GGA mit beliebiger Talker-ID, z. B. GP, GN, GL, GA)
 * und das XC-Tracer-Format $XCTRC. Zustandslos und ohne Android-Abhängigkeit, daher per JUnit testbar.
 *
 * Grundregel: Ein Feld, das vorhanden, aber nicht korrekt ist, macht den ganzen Satz ungültig.
 * Leere optionale Felder ergeben null.
 */
object NmeaParser {

    /** Plausible Höhen für zivile GNSS-Empfänger (COCOM-Grenze 18 km); alles andere gilt als fehlerhaft. */
    val ALTITUDE_RANGE_M = -500.0..18_000.0

    private const val KNOTS_TO_MPS = 1852.0 / 3600.0

    // Betriebsart in RMC (ab NMEA 2.3): A autonom, D differentiell, P präzise, R RTK, F Float-RTK.
    // Keine Messung und daher verworfen: E geschätzt (Koppelnavigation), M manuell, S Simulator, N ungültig.
    private val MEASURED_MODES = setOf("A", "D", "P", "R", "F")

    fun parse(raw: String): ParseResult {
        val line = raw.trim()
        when (ChecksumValidator.check(line)) {
            ChecksumValidator.Result.VALID -> Unit
            ChecksumValidator.Result.MISSING -> return ParseResult.ChecksumError("Prüfsumme fehlt (Satz unvollständig?)")
            ChecksumValidator.Result.MISMATCH -> return ParseResult.ChecksumError("Prüfsumme falsch")
            ChecksumValidator.Result.MALFORMED -> return ParseResult.Invalid("Kein NMEA-Satz (Aufbau \$…*hh erwartet)")
        }
        val fields = line.substring(1, line.indexOf('*')).split(',')
        val type = fields[0]
        return try {
            when {
                type == "XCTRC" -> XctrcParser.parseFields(fields)
                type.length == 5 && type.endsWith("RMC") -> parseRmc(fields)
                type.length == 5 && type.endsWith("GGA") -> parseGga(fields)
                else -> ParseResult.Ignored(type)
            }
        } catch (e: FieldException) {
            ParseResult.Invalid("$type: ${e.message}")
        }
    }

    /** $--RMC,hhmmss.ss,A,ddmm.mm,N,dddmm.mm,E,Knoten,Kurs,ddmmyy,Missweisung,E/W[,Modus]*hh */
    private fun parseRmc(f: List<String>): ParseResult {
        if (f.size < 10) fail("unvollständig (${f.size - 1} statt mindestens 9 Datenfelder)")
        when (f[2]) {
            "A" -> Unit
            "V" -> return ParseResult.NoFix(f[0])
            else -> fail("unbekannter Status '${f[2]}'")
        }
        val mode = f.getOrElse(12) { "" }
        if (mode.isNotEmpty() && mode !in MEASURED_MODES) return ParseResult.NoFix(f[0])

        val latitude = coordinate(f[3], f[4], isLatitude = true)
        val longitude = coordinate(f[5], f[6], isLatitude = false)
        val speedKnots = optDouble(f[7], "Geschwindigkeit")?.also { if (it < 0) fail("Geschwindigkeit negativ") }
        val course = optDouble(f[8], "Kurs")?.also { if (it !in 0.0..360.0) fail("Kurs außerhalb 0–360°") }
        return ParseResult.Position(
            GpsPosition(
                latitude = latitude,
                longitude = longitude,
                source = PositionSource.RMC,
                speedMps = speedKnots?.times(KNOTS_TO_MPS),
                courseDeg = course?.rem(360.0),
                utcTime = nmeaTime(f[1]),
                utcDate = nmeaDate(f[9]),
            )
        )
    }

    /** $--GGA,hhmmss.ss,ddmm.mm,N,dddmm.mm,E,Qualität,Satelliten,HDOP,Höhe,M,Geoid,M,Alter,Station*hh */
    private fun parseGga(f: List<String>): ParseResult {
        if (f.size < 10) fail("unvollständig (${f.size - 1} statt mindestens 9 Datenfelder)")
        // Qualität: 0 kein Fix, 1 GPS, 2 DGPS, 3 PPS, 4 RTK, 5 Float-RTK, 6 geschätzt, 7 manuell, 8 Simulation
        val quality = optInt(f[6], "Fix-Qualität") ?: fail("Fix-Qualität fehlt")
        if (quality !in 1..5) return ParseResult.NoFix(f[0])

        val latitude = coordinate(f[2], f[3], isLatitude = true)
        val longitude = coordinate(f[4], f[5], isLatitude = false)
        val satellites = optInt(f[7], "Satellitenanzahl")
        val hdop = optDouble(f[8], "HDOP")?.also { if (it <= 0) fail("HDOP ungültig: $it") }
        val altitude = optDouble(f[9], "Höhe")?.also {
            val unit = f.getOrElse(10) { "" }
            if (unit.isNotEmpty() && unit != "M") fail("Höheneinheit '$unit' statt Meter")
            if (it !in ALTITUDE_RANGE_M) fail("Höhe unplausibel: $it m")
        }
        return ParseResult.Position(
            GpsPosition(
                latitude = latitude,
                longitude = longitude,
                source = PositionSource.GGA,
                altitudeM = altitude,
                satellites = satellites,
                hdop = hdop,
                utcTime = nmeaTime(f[1]),
            )
        )
    }

    /**
     * Wandelt NMEA-Koordinaten in Dezimalgrad um. Format: Grad und Minuten, "ddmm.mmmm" bzw. "dddmm.mmmm".
     * Beispiel: "4807.038","N" -> 48° + 7,038'/60 = 48,1173°;  "01131.000","E" -> 11° + 31'/60 = 11,516667°
     */
    internal fun coordinate(value: String, hemisphere: String, isLatitude: Boolean): Double {
        val what = if (isLatitude) "Breitengrad" else "Längengrad"
        if (value.isEmpty() || hemisphere.isEmpty()) fail("$what fehlt")
        if (!NMEA_COORDINATE.matches(value)) fail("$what ungültig: '$value'")
        val raw = value.toDouble()
        val degrees = floor(raw / 100)          // die letzten beiden Vorkommastellen sind Minuten
        val minutes = raw - degrees * 100
        val decimal = degrees + minutes / 60.0
        if (minutes >= 60.0 || decimal > (if (isLatitude) 90.0 else 180.0)) fail("$what außerhalb des Wertebereichs: '$value'")
        val positive = if (isLatitude) "N" else "E"
        val negative = if (isLatitude) "S" else "W"
        return when (hemisphere) {
            positive -> decimal
            negative -> -decimal
            else -> fail("Richtung '$hemisphere' ungültig (erwartet $positive/$negative)")
        }
    }

    private val NMEA_COORDINATE = Regex("^\\d{3,5}(\\.\\d+)?$")
}

/** Interner Abbruch bei ungültigem Feld; [NmeaParser.parse] macht daraus [ParseResult.Invalid]. */
internal class FieldException(message: String) : Exception(message, null, false, false)

internal fun fail(reason: String): Nothing = throw FieldException(reason)

private val DECIMAL = Regex("^[-+]?(\\d+(\\.\\d*)?|\\.\\d+)$")
private val DIGITS = Regex("^\\d+$")
private val NMEA_TIME = Regex("^\\d{6}(\\.\\d{1,9})?$")
private val NMEA_DATE = Regex("^\\d{6}$")

/** Strenge Dezimalzahl (kein Exponent, kein NaN/Infinity); leeres Feld ergibt null. */
internal fun optDouble(field: String, name: String): Double? {
    if (field.isEmpty()) return null
    if (!DECIMAL.matches(field)) fail("$name ist keine Zahl: '$field'")
    return field.toDouble()
}

/** Nicht-negative Ganzzahl; leeres Feld ergibt null. */
internal fun optInt(field: String, name: String): Int? {
    if (field.isEmpty()) return null
    if (!DIGITS.matches(field)) fail("$name ist keine Ganzzahl: '$field'")
    return field.toIntOrNull() ?: fail("$name zu groß: '$field'")
}

/** "hhmmss" oder "hhmmss.sss" (UTC); leeres Feld ergibt null. */
internal fun nmeaTime(field: String): LocalTime? {
    if (field.isEmpty()) return null
    if (!NMEA_TIME.matches(field)) fail("Uhrzeit ungültig: '$field'")
    return try {
        val nanos = field.substringAfter('.', "").padEnd(9, '0').toInt()
        LocalTime.of(field.substring(0, 2).toInt(), field.substring(2, 4).toInt(), field.substring(4, 6).toInt(), nanos)
    } catch (e: DateTimeException) {
        fail("Uhrzeit ungültig: '$field'")
    }
}

/** "ddmmyy"; zweistellige Jahre ab 80 gelten als 19xx (GPS existiert erst seit 1980). Leeres Feld ergibt null. */
internal fun nmeaDate(field: String): LocalDate? {
    if (field.isEmpty()) return null
    if (!NMEA_DATE.matches(field)) fail("Datum ungültig: '$field'")
    val yy = field.substring(4, 6).toInt()
    return try {
        LocalDate.of(if (yy < 80) 2000 + yy else 1900 + yy, field.substring(2, 4).toInt(), field.substring(0, 2).toInt())
    } catch (e: DateTimeException) {
        fail("Datum ungültig: '$field'")
    }
}
