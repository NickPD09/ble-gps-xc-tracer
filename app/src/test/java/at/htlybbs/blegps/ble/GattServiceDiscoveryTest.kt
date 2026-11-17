package at.htlybbs.blegps.ble

import at.htlybbs.blegps.model.GattCharacteristicInfo
import at.htlybbs.blegps.model.GattCharacteristicInfo.Companion.PROPERTY_NOTIFY
import at.htlybbs.blegps.model.GattCharacteristicInfo.Companion.PROPERTY_READ
import at.htlybbs.blegps.model.GattCharacteristicInfo.Companion.PROPERTY_WRITE
import at.htlybbs.blegps.model.GattServiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class GattServiceDiscoveryTest {

    private val battery = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    private val batteryLevel = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    private val customService = UUID.fromString("12345678-1234-1234-1234-123456789abc")
    private val customNotify = UUID.fromString("12345678-1234-1234-1234-123456789abd")
    private val customNotify2 = UUID.fromString("12345678-1234-1234-1234-123456789abe")

    private fun service(uuid: UUID, vararg chars: Pair<UUID, Int>) =
        GattServiceInfo(uuid, null, chars.map { (c, p) -> GattCharacteristicInfo(uuid, c, p) })

    private val batteryService = service(battery, batteryLevel to (PROPERTY_READ or PROPERTY_NOTIFY))

    @Test
    fun `Standardservices wie Battery werden nicht automatisch gewaehlt`() {
        assertNull(GattServiceDiscovery.selectNotifyCandidates(listOf(batteryService), preferred = null))
    }

    @Test
    fun `alle herstellerspezifischen Notify-Characteristics werden abonniert, Battery nicht`() {
        val services = listOf(
            batteryService,
            service(customService, customNotify to PROPERTY_NOTIFY, customNotify2 to PROPERTY_NOTIFY),
        )
        val selection = GattServiceDiscovery.selectNotifyCandidates(services, preferred = null)!!
        assertEquals(listOf(customNotify, customNotify2), selection.characteristics.map { it.uuid })
        assertFalse(selection.manual)
    }

    @Test
    fun `Anzahl der Kandidaten ist begrenzt`() {
        val many = (0 until 10).map { UUID.fromString("12345678-1234-1234-1234-0000000000%02d".format(it)) to PROPERTY_NOTIFY }
        val selection = GattServiceDiscovery.selectNotifyCandidates(listOf(service(customService, *many.toTypedArray())), null)!!
        assertEquals(GattServiceDiscovery.MAX_CANDIDATES, selection.characteristics.size)
    }

    @Test
    fun `bekannte serielle Profile haben Vorrang, sind aber als unbestaetigt gekennzeichnet`() {
        val services = listOf(
            service(customService, customNotify to PROPERTY_NOTIFY),
            service(GattServiceDiscovery.NUS_SERVICE, GattServiceDiscovery.NUS_TX to PROPERTY_NOTIFY, GattServiceDiscovery.NUS_RX to PROPERTY_WRITE),
        )
        val selection = GattServiceDiscovery.selectNotifyCandidates(services, preferred = null)!!
        assertEquals(listOf(GattServiceDiscovery.NUS_TX, customNotify), selection.characteristics.map { it.uuid })
        assertTrue(selection.reason.contains("nicht bestätigt"))
    }

    @Test
    fun `manuelle Wahl abonniert nur diese, fehlt sie, wird automatisch gewaehlt`() {
        val services = listOf(service(customService, customNotify to PROPERTY_NOTIFY, customNotify2 to PROPERTY_NOTIFY))
        val manual = GattServiceDiscovery.selectNotifyCandidates(services, preferred = customNotify2)!!
        assertEquals(listOf(customNotify2), manual.characteristics.map { it.uuid })
        assertTrue(manual.manual)

        val fallback = GattServiceDiscovery.selectNotifyCandidates(services, preferred = UUID.randomUUID())!!
        assertEquals(listOf(customNotify, customNotify2), fallback.characteristics.map { it.uuid })
        assertTrue(fallback.reason.contains("nicht vorhanden"))
    }

    @Test
    fun `Characteristic ohne Notify kann nicht gewaehlt werden`() {
        val services = listOf(service(customService, customNotify to PROPERTY_WRITE))
        assertNull(GattServiceDiscovery.selectNotifyCandidates(services, preferred = customNotify))
    }
}
