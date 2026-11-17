package at.htlybbs.blegps.parser

/**
 * Setzt den BLE-Datenstrom wieder zu ganzen Zeilen zusammen.
 *
 * Eine Notification enthält oft nur ~20 Byte, ein NMEA-Satz ist aber bis zu ~100 Zeichen lang.
 * Ein Paket kann daher einen halben Satz, genau einen oder mehrere Sätze enthalten.
 * Nicht thread-sicher: nur vom BLE-Thread aus verwenden.
 */
class SentenceBuffer(private val maxLineLength: Int = 256) {

    private val line = StringBuilder()
    private var discarding = false

    /** Anzahl verworfener, zu langer Zeilen (z. B. fehlendes Zeilenende oder Binärdaten). */
    var overflowCount = 0L
        private set

    /** Hängt ein BLE-Paket an und liefert alle dadurch vollständig gewordenen Zeilen (ohne CR/LF). */
    fun append(chunk: ByteArray): List<String> {
        val complete = ArrayList<String>(2)
        for (byte in chunk) {
            // ISO-8859-1: jedes Byte ergibt genau ein Zeichen, auch wenn ein Paket mitten in einem Zeichen endet
            val c = (byte.toInt() and 0xFF).toChar()
            when {
                // Manche BLE-Geräte füllen Notifications auf eine feste Länge mit 0x00 auf; NUL kommt in NMEA nie vor
                c == '\u0000' -> Unit
                // CRLF, LF und CR beenden eine Zeile; dadurch entstehende Leerzeilen entfallen
                c == '\r' || c == '\n' -> {
                    if (!discarding && line.isNotEmpty()) complete += line.toString()
                    line.setLength(0)
                    discarding = false
                }
                // '$' beginnt immer einen neuen Satz. Ein Rest ohne Zeilenende wird trotzdem ausgegeben:
                // war er ein vollständiger Satz, besteht er die Prüfsumme, sonst verwirft ihn der Parser.
                c == '$' -> {
                    if (line.isNotEmpty()) complete += line.toString()
                    line.setLength(0)
                    line.append(c)
                    discarding = false
                }
                discarding -> Unit
                line.length >= maxLineLength -> {
                    overflowCount++
                    line.setLength(0)
                    discarding = true   // Rest bis zum nächsten Zeilenende bzw. '$' überspringen
                }
                else -> line.append(c)
            }
        }
        return complete
    }

    /** Nach einem Verbindungswechsel aufrufen, damit keine Bruchstücke der alten Verbindung übrig bleiben. */
    fun reset() {
        line.setLength(0)
        discarding = false
    }
}
