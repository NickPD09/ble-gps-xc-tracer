package at.htlybbs.blegps.ui

import at.htlybbs.blegps.model.ConnectionState
import at.htlybbs.blegps.model.GpsPosition
import at.htlybbs.blegps.model.PositionSource
import at.htlybbs.blegps.model.ProviderState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendlyStatusTest {

    private val receiving = ProviderState(running = true, connection = ConnectionState.Receiving)

    @Test
    fun `GPS bereit mit Satellitenanzahl`() {
        val s = friendlyStatus(
            receiving.copy(fixValid = true, lastPosition = GpsPosition(48.0, 15.0, PositionSource.GGA, satellites = 9)),
            hasDevice = true,
        )
        assertEquals("GPS bereit – 9 Satelliten", s.title)
        assertEquals(StatusLevel.OK, s.level)
    }

    @Test
    fun `ohne Fix wird gewartet`() {
        assertEquals("Warte auf GPS-Signal …", friendlyStatus(receiving, true).title)
    }

    @Test
    fun `Verbindungsverlust zeigt laufende Wiederverbindung`() {
        val s = friendlyStatus(receiving.copy(connection = ConnectionState.WaitingToReconnect(2, 2_000)), true)
        assertEquals("Verbindung verloren – Wiederverbindung läuft", s.title)
        assertEquals(StatusLevel.WARN, s.level)
    }

    @Test
    fun `technische Fehler werden in Handlungsanweisungen uebersetzt`() {
        val s = friendlyStatus(receiving.copy(connection = ConnectionState.Failed("Bluetooth-Berechtigung fehlt")), true)
        assertEquals(StatusLevel.ERROR, s.level)
        assertTrue(s.hint!!.contains("Geräte in der Nähe"))
    }

    @Test
    fun `keine Daten trotz Verbindung zeigt den Diagnosehinweis`() {
        val s = friendlyStatus(receiving.copy(noDataHint = "Seit 12 s keine Daten"), true)
        assertEquals("Keine GPS-Daten vom Gerät", s.title)
        assertEquals("Seit 12 s keine Daten", s.hint)
    }

    @Test
    fun `ohne Geraet und ohne Verbindung`() {
        assertEquals("Kein Gerät ausgewählt", friendlyStatus(ProviderState(), hasDevice = false).title)
        assertEquals("Nicht verbunden", friendlyStatus(ProviderState(), hasDevice = true).title)
    }
}
