package at.htlybbs.blegps.parser

import at.htlybbs.blegps.model.GpsPosition
import at.htlybbs.blegps.model.PositionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Alle Testsätze haben korrekte Prüfsummen (nachgerechnet), sofern nicht ausdrücklich ein Fehler getestet wird. */
class NmeaParserTest {

    private fun position(line: String): GpsPosition {
        val result = NmeaParser.parse(line)
        if (result !is ParseResult.Position) fail("Position erwartet, war $result")
        return (result as ParseResult.Position).position
    }

    private fun invalidReason(line: String): String {
        val result = NmeaParser.parse(line)
        if (result !is ParseResult.Invalid) fail("Invalid erwartet, war $result")
        return (result as ParseResult.Invalid).reason
    }

    @Test
    fun `Umrechnung in Dezimalgrad laut Aufgabenstellung`() {
        assertEquals(48.1173, NmeaParser.coordinate("4807.038", "N", isLatitude = true), 1e-9)
        assertEquals(11.5166667, NmeaParser.coordinate("01131.000", "E", isLatitude = false), 1e-7)
    }

    @Test
    fun `gueltiger GGA-Datensatz`() {
        val p = position("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47")
        assertEquals(PositionSource.GGA, p.source)
        assertEquals(48.1173, p.latitude, 1e-9)
        assertEquals(11.516666667, p.longitude, 1e-9)
        assertEquals(545.4, p.altitudeM!!, 1e-9)
        assertEquals(8, p.satellites)
        assertEquals(0.9, p.hdop!!, 1e-9)
        assertEquals(LocalTime.of(12, 35, 19), p.utcTime)
        assertNull("GGA enthält keine Geschwindigkeit", p.speedMps)
    }

    @Test
    fun `gueltiger RMC-Datensatz`() {
        val p = position("\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A")
        assertEquals(PositionSource.RMC, p.source)
        assertEquals(48.1173, p.latitude, 1e-9)
        assertEquals(11.516666667, p.longitude, 1e-9)
        assertEquals(22.4 * 1852.0 / 3600.0, p.speedMps!!, 1e-9)   // Knoten -> m/s
        assertEquals(84.4, p.courseDeg!!, 1e-9)
        assertEquals(LocalDate.of(1994, 3, 23), p.utcDate)
        assertNull("RMC enthält keine Höhe", p.altitudeM)
    }

    @Test
    fun `GN-Talker mit Sekundenbruchteilen und Modus-Feld`() {
        val gga = position("\$GNGGA,101530.00,4810.5000,N,01520.2500,E,1,12,0.8,215.3,M,43.1,M,,*75")
        assertEquals(48.175, gga.latitude, 1e-9)
        assertEquals(15.3375, gga.longitude, 1e-9)
        assertEquals(LocalTime.of(10, 15, 30), gga.utcTime)

        val rmc = position("\$GNRMC,101530.00,A,4810.5000,N,01520.2500,E,10.0,270.0,201026,,,A*7C")
        assertEquals(10.0 * 1852.0 / 3600.0, rmc.speedMps!!, 1e-9)
        assertEquals(270.0, rmc.courseDeg!!, 1e-9)
        assertEquals(LocalDate.of(2026, 10, 20), rmc.utcDate)
    }

    @Test
    fun `fehlerhafte Pruefsumme wird verworfen`() {
        val result = NmeaParser.parse("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*48")
        assertTrue(result is ParseResult.ChecksumError)
    }

    @Test
    fun `fehlende Koordinaten`() {
        val reason = invalidReason("\$GPGGA,123519,,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*59")
        assertTrue(reason, reason.contains("Breitengrad fehlt"))
    }

    @Test
    fun `ungueltiger GPS-Fix`() {
        assertEquals(ParseResult.NoFix("GPGGA"), NmeaParser.parse("\$GPGGA,123519,,,,,0,00,99.9,,,,,,*7C"))
        assertEquals(ParseResult.NoFix("GPRMC"), NmeaParser.parse("\$GPRMC,123519,V,,,,,,,201026,,,N*59"))
        // NMEA 2.0 ohne Modusfeld: nur der Status V kennzeichnet die Warnung, Koordinaten sind trotzdem befüllt
        assertEquals(
            ParseResult.NoFix("GPRMC"),
            NmeaParser.parse("\$GPRMC,123519,V,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*7D"),
        )
        // Status A, aber Modus E (geschätzt/Koppelnavigation) ist keine Messung
        assertEquals(
            ParseResult.NoFix("GPRMC"),
            NmeaParser.parse("\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,201026,,,E*70"),
        )
    }

    @Test
    fun `suedliche und westliche Koordinaten sind negativ`() {
        val gga = position("\$GPGGA,120000,3436.000,S,05822.000,W,1,07,1.2,25.0,M,14.0,M,,*77")
        assertEquals(-34.6, gga.latitude, 1e-9)
        assertEquals(-(58 + 22.0 / 60), gga.longitude, 1e-9)

        val rmc = position("\$GPRMC,120000,A,3436.000,S,05822.000,W,0.0,,201026,,,A*5A")
        assertEquals(-34.6, rmc.latitude, 1e-9)
        assertEquals(-(58 + 22.0 / 60), rmc.longitude, 1e-9)
        assertEquals(0.0, rmc.speedMps!!, 0.0)
        assertNull("leerer Kurs bleibt leer", rmc.courseDeg)
    }

    @Test
    fun `ungueltige Zahlen`() {
        assertTrue(invalidReason("\$GPGGA,123519,48A7.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*36").contains("Breitengrad"))
        assertTrue(invalidReason("\$GPRMC,123519,A,4807.038,N,01131.000,E,abc,084.4,201026,,,A*3E").contains("Geschwindigkeit"))
    }

    @Test
    fun `Koordinaten ausserhalb des Wertebereichs und falsche Richtung`() {
        invalidReason("\$GPGGA,123519,9107.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*43")   // 91° Breite
        invalidReason("\$GPGGA,123519,4867.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*41")   // 67 Minuten
        assertTrue(
            invalidReason("\$GPGGA,123519,4807.038,X,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*51").contains("Richtung")
        )
    }

    @Test
    fun `unvollstaendiger NMEA-Satz`() {
        // abgeschnitten während der Übertragung: keine Prüfsumme
        assertTrue(NmeaParser.parse("\$GPGGA,123519,4807.0") is ParseResult.ChecksumError)
        // formal korrekt, aber zu wenige Felder
        assertTrue(invalidReason("\$GPGGA,123519,4807.038,N*27").contains("unvollständig"))
    }

    @Test
    fun `ungueltige Hoehe`() {
        assertTrue(invalidReason("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,5x5.4,M,46.9,M,,*0B").contains("Höhe"))
        assertTrue(invalidReason("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,99999.0,M,46.9,M,,*4E").contains("unplausibel"))
    }

    @Test
    fun `fehlende Hoehe ist erlaubt und bleibt leer`() {
        val p = position("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,,M,46.9,M,,*69")
        assertNull(p.altitudeM)
    }

    @Test
    fun `Saetze ohne Position werden ignoriert`() {
        assertEquals(ParseResult.Ignored("LK8EX1"), NmeaParser.parse("\$LK8EX1,99000,99999,-35,24,999*22"))
        assertEquals(ParseResult.Ignored("GPGSA"), NmeaParser.parse("\$GPGSA,A,3,04,05,,09,12,,,24,,,,,2.5,1.3,2.1*39"))
    }

    @Test
    fun `Zeilenende und Leerzeichen stoeren nicht`() {
        position("  \$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47\r\n")
    }

    @Test
    fun `kein NMEA-Satz`() {
        assertTrue(NmeaParser.parse("Hallo Welt") is ParseResult.Invalid)
        assertTrue(NmeaParser.parse("") is ParseResult.Invalid)
    }

    @Test
    fun `weitere Talker-IDs und NMEA-4_1-RMC mit Navigationsstatus`() {
        val rmc = position("\$GLRMC,083015.20,A,4811.2500,N,01504.8000,E,3.5,123.0,201026,,,A,V*37")
        assertEquals(48.1875, rmc.latitude, 1e-9)
        assertEquals(15.08, rmc.longitude, 1e-9)
        assertEquals(LocalTime.of(8, 30, 15, 200_000_000), rmc.utcTime)
        val gga = position("\$GAGGA,083015.20,4811.2500,N,01504.8000,E,1,10,0.7,231.5,M,43.2,M,,*75")
        assertEquals(10, gga.satellites)
        assertEquals(0.7, gga.hdop!!, 1e-9)
    }

    @Test
    fun `Geschwindigkeit in Knoten wird in m_s umgerechnet`() {
        // 1 Knoten = 1 Seemeile (1852 m) pro Stunde = 0,51444 m/s
        assertEquals(0.514444, position("\$GPRMC,123519,A,4807.038,N,01131.000,E,1.0,084.4,230394,003.1,W*6F").speedMps!!, 1e-6)
        assertEquals(11.523556, position("\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A").speedMps!!, 1e-6)
    }

    @Test
    fun `Zeitstempel und Datum werden geprueft`() {
        assertTrue(invalidReason("\$GPGGA,256199,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*4A").contains("Uhrzeit"))
        assertTrue(invalidReason("\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,320126,003.1,W*61").contains("Datum"))
    }

    @Test
    fun `geschaetzte GGA-Position (Qualitaet 6) ist kein Fix`() {
        assertEquals(ParseResult.NoFix("GPGGA"), NmeaParser.parse("\$GPGGA,123519,4807.038,N,01131.000,E,6,08,0.9,545.4,M,46.9,M,,*40"))
    }

    @Test
    fun `alle vier Himmelsrichtungen`() {
        assertEquals(48.1173, NmeaParser.coordinate("4807.038", "N", isLatitude = true), 1e-9)
        assertEquals(-48.1173, NmeaParser.coordinate("4807.038", "S", isLatitude = true), 1e-9)
        assertEquals(11.5166667, NmeaParser.coordinate("01131.000", "E", isLatitude = false), 1e-7)
        assertEquals(-11.5166667, NmeaParser.coordinate("01131.000", "W", isLatitude = false), 1e-7)
        assertEquals(179.999, NmeaParser.coordinate("17959.940", "E", isLatitude = false), 1e-9)
    }
}
