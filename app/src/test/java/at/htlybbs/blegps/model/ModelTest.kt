package at.htlybbs.blegps.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {

    private fun position(hdop: Double?) = GpsPosition(48.0, 11.0, PositionSource.GGA, hdop = hdop)

    @Test
    fun `Genauigkeit wird aus HDOP geschaetzt und nie unrealistisch klein`() {
        assertEquals(4.5f, position(0.9).estimatedAccuracyM(), 1e-6f)
        assertEquals(3.0f, position(0.4).estimatedAccuracyM(), 1e-6f)
        assertEquals(10.0f, position(null).estimatedAccuracyM(), 1e-6f)
    }

    @Test
    fun `XC-Tracer-Namen laut Handbuch werden erkannt`() {
        assertTrue(BleDevice("AA", "XC-Tracer", -60).looksLikeXcTracer)
        assertTrue(BleDevice("AA", "XCT", -60).looksLikeXcTracer)
        assertTrue(BleDevice("AA", "xctracer 2", -60).looksLikeXcTracer)
        assertFalse(BleDevice("AA", "UltraBip", -60).looksLikeXcTracer)
        assertFalse(BleDevice("AA", null, -60).looksLikeXcTracer)
    }

    @Test
    fun `Notify-Eigenschaften werden aus den Bits gelesen`() {
        val uuid = java.util.UUID.randomUUID()
        val notify = GattCharacteristicInfo(uuid, uuid, GattCharacteristicInfo.PROPERTY_READ or GattCharacteristicInfo.PROPERTY_NOTIFY)
        assertTrue(notify.canNotify)
        assertEquals("READ, NOTIFY", notify.propertyText)
        assertFalse(GattCharacteristicInfo(uuid, uuid, GattCharacteristicInfo.PROPERTY_WRITE).canNotify)
        assertTrue(GattCharacteristicInfo(uuid, uuid, GattCharacteristicInfo.PROPERTY_INDICATE).canNotify)
    }
}
