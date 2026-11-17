package at.htlybbs.blegps.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksumValidatorTest {

    // Bekannte Referenzsätze aus der NMEA-Literatur bzw. dem XCSoar-Quellcode
    private val gga = "\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47"
    private val rmc = "\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A"
    private val xctrc = "\$XCTRC,2015,8,11,10,56,23,80,48.62825,8.104885,129.4,0.01,322.76,-0.05,,,,997.79,77*66"

    @Test
    fun `bekannte Referenzsaetze sind gueltig`() {
        assertTrue(ChecksumValidator.isValid(gga))
        assertTrue(ChecksumValidator.isValid(rmc))
        assertTrue(ChecksumValidator.isValid(xctrc))
    }

    @Test
    fun `XOR wird ueber den Inhalt zwischen Dollar und Stern berechnet`() {
        assertEquals(0x47, ChecksumValidator.compute("GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,"))
    }

    @Test
    fun `Kleinbuchstaben in der Pruefsumme sind erlaubt`() {
        assertEquals(ChecksumValidator.Result.VALID, ChecksumValidator.check(rmc.replace("*6A", "*6a")))
    }

    @Test
    fun `veraenderter Inhalt ergibt Pruefsummenfehler`() {
        val corrupted = gga.replace("545.4", "545.5")
        assertEquals(ChecksumValidator.Result.MISMATCH, ChecksumValidator.check(corrupted))
        assertEquals(ChecksumValidator.Result.MISMATCH, ChecksumValidator.check(gga.replace("*47", "*48")))
    }

    @Test
    fun `fehlende Pruefsumme wird erkannt`() {
        assertEquals(ChecksumValidator.Result.MISSING, ChecksumValidator.check("\$GPGGA,123519,4807.038,N"))
    }

    @Test
    fun `fehlerhafter Aufbau wird erkannt`() {
        assertEquals(ChecksumValidator.Result.MALFORMED, ChecksumValidator.check(gga.removePrefix("$")))
        assertEquals(ChecksumValidator.Result.MALFORMED, ChecksumValidator.check(gga.dropLast(1)))
        assertEquals(ChecksumValidator.Result.MALFORMED, ChecksumValidator.check("\$GPGGA,1*ZZ"))
        assertEquals(ChecksumValidator.Result.MALFORMED, ChecksumValidator.check("\$GPGGA,1*47*47"))
    }
}
