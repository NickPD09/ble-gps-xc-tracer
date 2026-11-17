package at.htlybbs.blegps.location

import at.htlybbs.blegps.data.GpsSourceMode
import at.htlybbs.blegps.model.GpsPosition
import at.htlybbs.blegps.model.PositionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsSourceSelectorTest {

    private fun ext(atMs: Long) = PositionFix.external(GpsPosition(48.19, 15.07, PositionSource.XCTRC, altitudeM = 250.0), atMs)
    private fun phone(atMs: Long) = PositionFix(FixSource.PHONE, 48.20, 15.08, atMs, accuracyM = 8f)

    @Test
    fun `automatisch bevorzugt den aktuellen XC-Tracer-Fix`() {
        val e = ext(10_000)
        val s = GpsSourceSelector.select(GpsSourceMode.AUTO, e, phone(10_500), nowMs = 11_000)
        assertSame(e, s.fix)
        assertTrue(s.fresh)
        assertFalse(s.fallback)
        assertEquals("Externer GPS-Standort aktiv", s.message)
    }

    @Test
    fun `automatisch wechselt bei verlorenem XC-Tracer-Fix sichtbar auf das Smartphone`() {
        val p = phone(20_000)
        val s = GpsSourceSelector.select(GpsSourceMode.AUTO, ext(10_000), p, nowMs = 20_500)
        assertSame(p, s.fix)
        assertTrue(s.fresh)
        assertTrue("Wechsel muss erkennbar sein", s.fallback)
        assertTrue(s.message.contains("Smartphone-GPS"))
    }

    @Test
    fun `automatisch kehrt zum XC Tracer zurueck, sobald er wieder aktuelle Daten liefert`() {
        val e = ext(30_000)
        val s = GpsSourceSelector.select(GpsSourceMode.AUTO, e, phone(30_000), nowMs = 30_100)
        assertSame(e, s.fix)
        assertFalse(s.fallback)
    }

    @Test
    fun `nur externes GPS nutzt nie das Smartphone`() {
        val s = GpsSourceSelector.select(GpsSourceMode.EXTERNAL, ext(0), phone(9_900), nowMs = 10_000)
        assertEquals(FixSource.EXTERNAL, s.fix?.source)
        assertFalse("10 s alte Position ist veraltet", s.fresh)
        assertNull(s.usable)
    }

    @Test
    fun `nur Smartphone-GPS ignoriert den XC Tracer`() {
        val s = GpsSourceSelector.select(GpsSourceMode.PHONE, ext(9_900), phone(9_800), nowMs = 10_000)
        assertEquals(FixSource.PHONE, s.fix?.source)
        assertTrue(s.fresh)
    }

    @Test
    fun `veraltete Positionen werden nie als aktuell weitergegeben`() {
        val s = GpsSourceSelector.select(GpsSourceMode.AUTO, ext(0), phone(1_000), nowMs = 60_000)
        assertFalse(s.fresh)
        assertNull("Navigation darf veraltete Positionen nicht verwenden", s.usable)
        assertEquals("zuletzt bekannte Position bleibt sichtbar", FixSource.PHONE, s.fix?.source)
    }

    @Test
    fun `Grenze der Aktualitaet liegt bei MAX_AGE_MS`() {
        val e = ext(0)
        assertTrue(GpsSourceSelector.select(GpsSourceMode.EXTERNAL, e, null, GpsSourceSelector.MAX_AGE_MS).fresh)
        assertFalse(GpsSourceSelector.select(GpsSourceMode.EXTERNAL, e, null, GpsSourceSelector.MAX_AGE_MS + 1).fresh)
    }

    @Test
    fun `neue externe Position aktualisiert Quelle und Werte`() {
        val first = GpsSourceSelector.select(GpsSourceMode.AUTO, ext(1_000), null, 1_100)
        val second = GpsSourceSelector.select(GpsSourceMode.AUTO, ext(2_000), null, 2_100)
        assertEquals(1_000L, first.fix?.receivedAtMs)
        assertEquals("Karte erkennt neue Messung an der Empfangszeit", 2_000L, second.fix?.receivedAtMs)
        assertEquals(250.0, second.fix?.altitudeM!!, 1e-9)
        assertEquals(10f, second.fix?.accuracyM!!, 1e-6f)   // XCTRC ohne HDOP: konservative Schätzung
    }

    @Test
    fun `ohne jede Position`() {
        val s = GpsSourceSelector.select(GpsSourceMode.AUTO, null, null, 0)
        assertNull(s.fix)
        assertFalse(s.fresh)
    }
}
