package at.htlybbs.blegps.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceBufferTest {

    private val gga = "\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47"
    private val rmc = "\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A"

    private fun SentenceBuffer.feed(text: String) = append(text.toByteArray(Charsets.ISO_8859_1))

    @Test
    fun `aufgeteilte BLE-Pakete ergeben genau einen vollstaendigen Satz`() {
        val buffer = SentenceBuffer()
        val chunks = "$gga\r\n".chunked(20)   // typische Nutzlast einer Notification bei Standard-MTU
        assertTrue(chunks.size > 3)
        val beforeLast = chunks.dropLast(1).flatMap { buffer.feed(it) }
        assertEquals("unvollständiger Satz darf nicht ausgegeben werden", emptyList<String>(), beforeLast)
        assertEquals(listOf(gga), buffer.feed(chunks.last()))
        assertTrue(NmeaParser.parse(gga) is ParseResult.Position)
    }

    @Test
    fun `mehrere Saetze in einem Paket`() {
        assertEquals(listOf(rmc, gga), SentenceBuffer().feed("$rmc\r\n$gga\r\n"))
    }

    @Test
    fun `Satz mit Rest im selben Paket wird spaeter vervollstaendigt`() {
        val buffer = SentenceBuffer()
        assertEquals(listOf(rmc), buffer.feed("$rmc\r\n${gga.take(30)}"))
        assertEquals(listOf(gga), buffer.feed("${gga.drop(30)}\r\n"))
    }

    @Test
    fun `CRLF ueber Paketgrenze erzeugt keine Leerzeile`() {
        val buffer = SentenceBuffer()
        assertEquals(listOf(gga), buffer.feed("$gga\r"))
        assertEquals(listOf(rmc), buffer.feed("\n$rmc\r\n"))
    }

    @Test
    fun `nur LF als Zeilenende`() {
        assertEquals(listOf(gga, rmc), SentenceBuffer().feed("$gga\n$rmc\n"))
    }

    @Test
    fun `Pufferueberlauf verwirft die zu lange Zeile`() {
        val buffer = SentenceBuffer(maxLineLength = 100)
        assertEquals(emptyList<String>(), buffer.feed("A".repeat(300)))
        assertEquals(1L, buffer.overflowCount)
        // Danach wird normal weitergearbeitet
        assertEquals(listOf(gga), buffer.feed("\r\n$gga\r\n"))
    }

    @Test
    fun `Wiederherstellung nach beschaedigten Daten`() {
        val buffer = SentenceBuffer()
        val lines = buffer.feed("\u0000ÿMüll$gga\r\n")
        assertEquals(2, lines.size)
        assertTrue("Müll wird vom Parser verworfen", NmeaParser.parse(lines[0]) is ParseResult.Invalid)
        assertEquals(gga, lines[1])
        assertTrue(NmeaParser.parse(lines[1]) is ParseResult.Position)
    }

    @Test
    fun `fehlendes Zeilenende verliert keinen Satz`() {
        // '$' beginnt einen neuen Satz; der vorherige vollständige Satz bleibt erhalten
        val lines = SentenceBuffer().feed("$rmc$gga\r\n")
        assertEquals(listOf(rmc, gga), lines)
        assertTrue(lines.all { NmeaParser.parse(it) is ParseResult.Position })
    }

    @Test
    fun `abgeschnittener Satz wird bei Resynchronisation vom Parser verworfen`() {
        val lines = SentenceBuffer().feed("${rmc.take(25)}$gga\r\n")
        assertEquals(2, lines.size)
        assertTrue(NmeaParser.parse(lines[0]) is ParseResult.ChecksumError)
        assertTrue(NmeaParser.parse(lines[1]) is ParseResult.Position)
    }

    @Test
    fun `reset verwirft Reste der alten Verbindung`() {
        val buffer = SentenceBuffer()
        buffer.feed(gga.take(20))
        buffer.reset()
        assertEquals(listOf(rmc), buffer.feed("$rmc\r\n"))
    }

    @Test
    fun `nur CR als Zeilenende`() {
        assertEquals(listOf(gga, rmc), SentenceBuffer().feed("$gga\r$rmc\r"))
    }

    @Test
    fun `mit NUL aufgefuellte Pakete fester Laenge`() {
        // Manche BLE-Module senden immer 20 Byte und füllen den Rest mit 0x00 auf
        val buffer = SentenceBuffer()
        val packets = "$gga\r\n".chunked(17).map { (it.toByteArray(Charsets.ISO_8859_1) + ByteArray(20 - it.length)) }
        val lines = packets.flatMap { buffer.append(it) }
        assertEquals(listOf(gga), lines)
        assertTrue(NmeaParser.parse(lines.single()) is ParseResult.Position)
    }

    @Test
    fun `jede Paketgroesse von 1 bis 64 Byte liefert dieselben Saetze`() {
        val stream = "$rmc\r\n$gga\r\n$rmc\n$gga\r\n"
        for (size in 1..64) {
            val buffer = SentenceBuffer()
            val lines = stream.chunked(size).flatMap { buffer.feed(it) }
            assertEquals("Paketgröße $size", listOf(rmc, gga, rmc, gga), lines)
        }
    }

    @Test
    fun `Bytes werden einzeln als ASCII decodiert, auch ueber Paketgrenzen`() {
        // Byte-Array statt String: ein Paketende mitten in einem Mehrbytezeichen erzeugt keine Ersatzzeichen
        val bytes = "$gga\r\n".toByteArray(Charsets.US_ASCII)
        val buffer = SentenceBuffer()
        val lines = bytes.toList().chunked(7).flatMap { buffer.append(it.toByteArray()) }
        assertEquals(listOf(gga), lines)
    }
}
