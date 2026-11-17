package at.htlybbs.blegps.parser

import at.htlybbs.blegps.model.GpsPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import at.htlybbs.blegps.model.PositionSource

class PositionMergerTest {

    private fun p(line: String): GpsPosition = (NmeaParser.parse(line) as ParseResult.Position).position

    private val rmc1 = p("\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A")
    private val gga1 = p("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47")
    private val rmc2 = p("\$GPRMC,123520,A,4807.040,N,01131.010,E,005.0,090.0,201026,,,A*70")
    private val gga2 = p("\$GPGGA,123520,4807.040,N,01131.010,E,1,09,0.8,546.0,M,46.9,M,,*44")
    private val xctrc = p("\$XCTRC,2015,8,11,10,56,23,80,48.62825,8.104885,129.4,0.01,322.76,-0.05,,,,997.79,77*66")

    @Test
    fun `nur GGA oder nur RMC wird direkt weitergegeben`() {
        assertEquals(gga1, PositionMerger().accept(gga1, 0))
        assertEquals(rmc1, PositionMerger().accept(rmc1, 0))
    }

    @Test
    fun `RMC vor GGA derselben Epoche wird zusammengefuehrt`() {
        val merger = PositionMerger()
        merger.accept(rmc1, 0)
        val merged = merger.accept(gga1, 100)!!
        assertEquals(545.4, merged.altitudeM!!, 1e-9)
        assertEquals(rmc1.speedMps!!, merged.speedMps!!, 1e-9)

        // nächste Epoche: RMC wird zurückgehalten, bis das zugehörige GGA kommt
        assertNull(merger.accept(rmc2, 1000))
        val merged2 = merger.accept(gga2, 1100)!!
        assertEquals(546.0, merged2.altitudeM!!, 1e-9)
        assertEquals(rmc2.speedMps!!, merged2.speedMps!!, 1e-9)
        assertEquals(rmc2.utcDate, merged2.utcDate)
    }

    @Test
    fun `GGA vor RMC derselben Epoche wird ergaenzt`() {
        val merger = PositionMerger()
        val first = merger.accept(gga1, 0)!!
        assertNull(first.speedMps)
        val completed = merger.accept(rmc1, 100)!!
        assertEquals(545.4, completed.altitudeM!!, 1e-9)
        assertEquals(rmc1.speedMps!!, completed.speedMps!!, 1e-9)
    }

    @Test
    fun `GGA einer anderen Epoche uebernimmt keine alte Geschwindigkeit`() {
        val merger = PositionMerger()
        merger.accept(rmc1, 0)
        assertNull(merger.accept(gga2, 1000)!!.speedMps)
    }

    @Test
    fun `XCTRC hat Vorrang vor NMEA`() {
        val merger = PositionMerger(holdMs = 2_000)
        assertNotNull(merger.accept(xctrc, 0))
        assertNull(merger.accept(gga1, 500))
        assertNotNull("nach Ablauf der Haltezeit wieder NMEA", merger.accept(gga1, 3_000))
    }

    @Test
    fun `XCTRC ohne fortschreitende Zeit wird nicht wiederholt`() {
        val merger = PositionMerger()
        assertNotNull(merger.accept(xctrc, 0))
        assertNull("gleiche GNSS-Zeit = keine neue Position", merger.accept(xctrc, 100))
        val later = xctrc.copy(utcTime = xctrc.utcTime!!.plusSeconds(1))
        assertEquals(later, merger.accept(later, 1_000))
    }

    @Test
    fun `reset vergisst alte Epochen`() {
        val merger = PositionMerger()
        merger.accept(xctrc, 0)
        merger.reset()
        assertEquals(gga1, merger.accept(gga1, 100))
    }

    @Test
    fun `zusammengefuehrte Position ist als RMC plus GGA gekennzeichnet`() {
        val merger = PositionMerger()
        merger.accept(rmc1, 0)
        val merged = merger.accept(gga1, 100)!!
        assertEquals(PositionSource.RMC_GGA, merged.source)
        assertEquals(8, merged.satellites)
        assertEquals(84.4, merged.courseDeg!!, 1e-9)
        assertEquals(rmc1.utcDate, merged.utcDate)
    }

    @Test
    fun `doppelte Saetze derselben Epoche werden nur einmal weitergegeben`() {
        val merger = PositionMerger()
        assertNotNull(merger.accept(gga1, 0))
        assertNull("gleicher GGA-Satz doppelt", merger.accept(gga1, 50))
        assertNotNull("RMC ergänzt die Epoche", merger.accept(rmc1, 100))
        assertNull("GGA nach Zusammenführung doppelt", merger.accept(gga1, 150))
    }

    @Test
    fun `aeltere Epoche nach neuerer wird verworfen`() {
        val merger = PositionMerger()
        assertNotNull(merger.accept(gga2, 0))   // 12:35:20
        val older = p("\$GPGGA,123518,4807.036,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*48")   // 12:35:18, verspätet
        assertNull(merger.accept(older, 100))
    }

    @Test
    fun `Tageswechsel um Mitternacht UTC gilt nicht als alte Epoche`() {
        val merger = PositionMerger()
        merger.accept(p("\$GNRMC,235959.00,A,4810.5000,N,01520.2500,E,0.0,,201026,,,A*61"), 0)
        assertNotNull(merger.accept(p("\$GNGGA,235959.00,4810.5000,N,01520.2500,E,1,12,0.8,215.3,M,43.1,M,,*72"), 50))
        assertNull("RMC wartet auf das GGA der neuen Epoche", merger.accept(p("\$GNRMC,000000.00,A,4810.5010,N,01520.2510,E,0.0,,211026,,,A*61"), 1000))
        val next = merger.accept(p("\$GNGGA,000000.00,4810.5010,N,01520.2510,E,1,12,0.8,215.4,M,43.1,M,,*74"), 1050)!!
        assertEquals(java.time.LocalDate.of(2026, 10, 21), next.utcDate)
        assertEquals(215.4, next.altitudeM!!, 1e-9)
    }
}
