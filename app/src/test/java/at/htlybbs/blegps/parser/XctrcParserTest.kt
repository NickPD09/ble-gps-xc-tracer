package at.htlybbs.blegps.parser

import at.htlybbs.blegps.model.PositionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * Feldzuordnung laut XCSoar-Treiber (siehe XctrcParser). Der erste Testsatz stammt aus dem XCSoar-Quellcode,
 * seine Prüfsumme *66 ist korrekt. Ein Mitschnitt vom eigenen XC Tracer Mini IV fehlt noch (OPEN_ISSUES.md).
 */
class XctrcParserTest {

    private fun invalidReason(line: String): String {
        val result = NmeaParser.parse(line)
        if (result !is ParseResult.Invalid) fail("Invalid erwartet, war $result")
        return (result as ParseResult.Invalid).reason
    }

    @Test
    fun `Beispielsatz aus dem XCSoar-Treiber`() {
        val result = NmeaParser.parse("\$XCTRC,2015,8,11,10,56,23,80,48.62825,8.104885,129.4,0.01,322.76,-0.05,,,,997.79,77*66")
        val p = (result as? ParseResult.Position)?.position ?: return fail("Position erwartet, war $result")
        assertEquals(PositionSource.XCTRC, p.source)
        assertEquals(48.62825, p.latitude, 1e-9)
        assertEquals(8.104885, p.longitude, 1e-9)
        assertEquals(129.4, p.altitudeM!!, 1e-9)
        assertEquals(0.01, p.speedMps!!, 1e-9)
        assertEquals(322.76, p.courseDeg!!, 1e-9)
        assertEquals(LocalDate.of(2015, 8, 11), p.utcDate)
        assertEquals(LocalTime.of(10, 56, 23, 800_000_000), p.utcTime)
        assertEquals(77, p.batteryPercent)
    }

    @Test
    fun `suedliche und westliche Koordinaten bleiben negativ`() {
        val result = NmeaParser.parse("\$XCTRC,2026,10,20,9,15,30,50,-33.8688,-151.2093,58.0,12.35,270.4,2.78,,,,1009.5,98*45")
        val p = (result as? ParseResult.Position)?.position ?: return fail("Position erwartet, war $result")
        assertEquals(-33.8688, p.latitude, 1e-9)
        assertEquals(-151.2093, p.longitude, 1e-9)
        assertEquals(12.35, p.speedMps!!, 1e-9)
        assertEquals(98, p.batteryPercent)
    }

    @Test
    fun `leere Koordinaten bedeuten keinen Fix`() {
        assertEquals(ParseResult.NoFix("XCTRC"), NmeaParser.parse("\$XCTRC,2026,10,20,9,15,30,60,,,,0.00,,0.00,,,,1009.5,98*71"))
    }

    @Test
    fun `Nullposition gilt als kein Fix`() {
        assertEquals(
            ParseResult.NoFix("XCTRC"),
            NmeaParser.parse("\$XCTRC,2026,10,20,9,15,30,70,0.0,0.0,0.0,0.00,0.0,0.00,,,,1009.5,98*70"),
        )
    }

    @Test
    fun `abweichende Feldanzahl wird nicht geraten`() {
        val reason = invalidReason("\$XCTRC,2026,10,20,9,15,30,80,48.62825,8.104885,129.4,0.01,322.76,-0.05,,,,997.79*4C")
        assertTrue(reason, reason.contains("Format weicht ab"))
    }

    @Test
    fun `ungueltige Werte werden verworfen`() {
        invalidReason("\$XCTRC,2026,10,20,9,15,30,90,95.0,8.104885,129.4,0.01,322.76,-0.05,,,,997.79,77*6A")   // Breite 95°
        invalidReason("\$XCTRC,2026,13,20,9,15,30,90,48.62825,8.104885,129.4,0.01,322.76,-0.05,,,,997.79,77*62") // Monat 13
        invalidReason("\$XCTRC,2026,10,20,9,15,31,0,48.62830,8.104890,130.0,-1.5,322.76,-0.05,,,,997.79,77*4D")  // v < 0
    }

    @Test
    fun `falsche Pruefsumme wird verworfen`() {
        val result = NmeaParser.parse("\$XCTRC,2015,8,11,10,56,23,80,48.62825,8.104885,129.4,0.01,322.76,-0.05,,,,997.79,77*67")
        assertTrue(result is ParseResult.ChecksumError)
    }
}
