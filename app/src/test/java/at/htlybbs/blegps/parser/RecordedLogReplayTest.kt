package at.htlybbs.blegps.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Spielt aufgezeichnete Rohdaten-Logs (Export aus der App) durch Puffer, Parser und Merger.
 * Ablage: app/src/test/resources/logs (Dateiendung .log)
 *
 * - Enthält das Log "#RX"-Zeilen (Diagnosemodus), werden genau diese BLE-Pakete in der Originalstückelung
 *   eingespeist – das prüft auch die Zusammensetzung fragmentierter Sätze mit echten Daten.
 * - Sonst werden die protokollierten Zeilen in 20-Byte-Pakete zerlegt.
 *
 * Erwartung für einen sauberen Mitschnitt: keine Prüfsummenfehler, keine ungültigen Sätze.
 * Stand 20.10.2026: Das vorhandene Log raw_20261020_102633.log enthält nur die Startzeile, aber KEINE Daten
 * vom XC Tracer – der Test ist damit noch keine Verifikation am echten Gerät (siehe OPEN_ISSUES.md).
 */
class RecordedLogReplayTest {

    private data class Replay(val lines: Int, val positions: Int, val noFix: Int, val ignored: Int, val errors: List<String>)

    private fun replay(file: File): Replay {
        val content = file.readLines(Charsets.ISO_8859_1)
        val packets = content.filter { it.startsWith("#RX ") }.map { line ->
            line.split(' ').drop(2).filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()
        }
        val stream = packets.ifEmpty {
            content.filter { it.isNotBlank() && !it.startsWith("#") }
                .joinToString("") { "$it\r\n" }
                .toByteArray(Charsets.ISO_8859_1).toList().chunked(20).map { it.toByteArray() }
        }
        val buffer = SentenceBuffer()
        val merger = PositionMerger()
        var lines = 0
        var positions = 0
        var noFix = 0
        var ignored = 0
        val errors = ArrayList<String>()
        stream.forEachIndexed { i, packet ->
            buffer.append(packet).forEach { line ->
                lines++
                when (val r = NmeaParser.parse(line)) {
                    is ParseResult.Position -> {
                        positions++
                        merger.accept(r.position, i * 100L)
                    }
                    is ParseResult.NoFix -> noFix++
                    is ParseResult.Ignored -> ignored++
                    is ParseResult.ChecksumError -> errors += "${r.reason}: $line"
                    is ParseResult.Invalid -> errors += "${r.reason}: $line"
                }
            }
        }
        return Replay(lines, positions, noFix, ignored, errors)
    }

    @Test
    fun `aufgezeichnete Logs werden fehlerfrei verarbeitet`() {
        val dir = File(javaClass.getResource("/logs")!!.toURI())
        val logs = dir.listFiles { f -> f.name.endsWith(".log") }.orEmpty().sortedBy { it.name }
        assertTrue("keine Logs unter src/test/resources/logs", logs.isNotEmpty())
        for (log in logs) {
            val r = replay(log)
            println("${log.name}: ${r.lines} Zeilen, ${r.positions} Positionen, ${r.noFix} ohne Fix, ${r.ignored} ohne Position, ${r.errors.size} Fehler")
            assertEquals("${log.name}: ${r.errors.take(5)}", emptyList<String>(), r.errors)
        }
    }

    @Test
    fun `Hex-Pakete aus dem Diagnosemodus werden originalgetreu zusammengesetzt`() {
        val gga = "\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47\r\n"
        val log = File.createTempFile("replay", ".log").apply { deleteOnExit() }
        log.writeText(
            "# 10:00:00  Rohdaten-Logging gestartet\r\n" +
                gga.toByteArray().toList().chunked(20).joinToString("") { chunk ->
                    "#RX 6e400003 " + chunk.joinToString(" ") { "%02X".format(it) } + "\r\n"
                },
            Charsets.ISO_8859_1,
        )
        val r = replay(log)
        assertEquals(1, r.lines)
        assertEquals(1, r.positions)
        assertEquals(emptyList<String>(), r.errors)
    }
}
