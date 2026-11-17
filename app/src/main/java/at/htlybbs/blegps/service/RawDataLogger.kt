package at.htlybbs.blegps.service

import java.io.File
import java.io.IOException
import java.io.Writer
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Schreibt empfangene Rohzeilen unverändert in eine Textdatei (Testdaten für Unit-Tests und Dauertest).
 * Ereignisse wie Verbindungsabbrüche stehen als Kommentarzeilen mit '#' dazwischen, im Diagnosemodus zusätzlich
 * jedes BLE-Paket als "#RX"-Zeile in Hex.
 * Nur aktiv, wenn in den Einstellungen eingeschaltet – die Datei enthält Positionen.
 * Nicht thread-sicher: nur vom Worker-Thread des Service aus verwenden.
 */
class RawDataLogger(private val directory: File) {

    private var writer: Writer? = null
    private var written = 0L

    var file: File? = null
        private set

    val isOpen: Boolean get() = writer != null

    /** @return null bei Erfolg, sonst eine Fehlermeldung */
    fun open(): String? = try {
        directory.mkdirs()
        val f = File(directory, "raw_${LocalDateTime.now().format(FILE_TIME)}.log")
        writer = f.bufferedWriter(Charsets.ISO_8859_1)
        file = f
        written = 0
        null
    } catch (e: IOException) {
        "Log-Datei konnte nicht angelegt werden: ${e.message}"
    }

    fun writeLine(line: String) = append(line)

    fun writeComment(text: String) = append("# $text")

    /** Diagnosemodus: ein BLE-Paket unverändert als Hex, z. B. "#RX 6e400003 24 47 50 ...". So sieht man auch Daten ohne Zeilenende. */
    fun writePacket(characteristic: String, hex: String) = append("#RX $characteristic $hex")

    private fun append(text: String) {
        val w = writer ?: return
        if (written > MAX_BYTES) return   // shortcut: bei 50 MB endet die Aufzeichnung; bei Bedarf Dateirotation ergänzen
        try {
            w.write(text)
            w.write("\r\n")
            written += text.length + 2
        } catch (e: IOException) {
            close()
        }
    }

    fun flush() {
        try {
            writer?.flush()
        } catch (e: IOException) {
            close()
        }
    }

    fun close() {
        try {
            writer?.close()
        } catch (e: IOException) {
            // Datei ist ohnehin nicht mehr beschreibbar
        }
        writer = null
        file = null
    }

    private companion object {
        const val MAX_BYTES = 50L * 1024 * 1024
        val FILE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    }
}
