package at.htlybbs.blegps.parser

import at.htlybbs.blegps.model.GpsPosition
import at.htlybbs.blegps.model.PositionSource
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Entscheidet, welche geparsten Positionen an Android weitergegeben werden.
 *
 * - $XCTRC hat Vorrang; RMC/GGA werden dann ignoriert, damit keine doppelten Positionen entstehen.
 * - $XCTRC wird nur weitergegeben, wenn seine GNSS-Zeit fortschreitet (keine wiederholten, alten Positionen).
 * - Sendet ein Gerät RMC und GGA, werden beide Sätze derselben Epoche (gleiche UTC-Zeit) zusammengeführt:
 *   GGA liefert Höhe, Satelliten und HDOP, RMC Geschwindigkeit, Kurs und Datum. Werte verschiedener
 *   Epochen werden nie vermischt.
 * - Doppelte Sätze (gleiche Epoche, gleicher Typ) und zeitlich rückwärts laufende Epochen werden verworfen.
 *
 * Nicht thread-sicher: nur vom BLE-Thread aus verwenden.
 */
class PositionMerger(private val holdMs: Long = 2_000) {

    private var lastGga: GpsPosition? = null
    private var lastGgaAtMs: Long? = null
    private var lastRmc: GpsPosition? = null
    private var lastXctrcAtMs: Long? = null
    private var lastXctrcTime: LocalDateTime? = null
    private var lastNmea: GpsPosition? = null   // zuletzt weitergegebene RMC/GGA-Position

    /**
     * @param nowMs monotone Empfangszeit (SystemClock.elapsedRealtime())
     * @return die weiterzugebende Position oder null
     */
    fun accept(p: GpsPosition, nowMs: Long): GpsPosition? = when (p.source) {
        PositionSource.XCTRC -> {
            val time = LocalDateTime.of(p.utcDate, p.utcTime)
            val previous = lastXctrcTime
            lastXctrcAtMs = nowMs
            if (previous != null && !time.isAfter(previous)) {
                null
            } else {
                lastXctrcTime = time
                p
            }
        }
        else -> if (recent(lastXctrcAtMs, nowMs)) null else acceptNmea(p, nowMs)?.let(::dropRepeated)
    }

    private fun acceptNmea(p: GpsPosition, nowMs: Long): GpsPosition? {
        if (p.source == PositionSource.GGA) {
            lastGga = p
            lastGgaAtMs = nowMs
            return lastRmc?.takeIf { sameEpoch(it, p) }?.let { merge(p, it) } ?: p
        }
        lastRmc = p
        val gga = lastGga?.takeIf { recent(lastGgaAtMs, nowMs) }
        return when {
            gga == null -> p                       // Gerät sendet kein GGA: RMC allein verwenden
            sameEpoch(gga, p) -> merge(gga, p)     // GGA dieser Epoche kam zuerst: um Geschwindigkeit/Kurs ergänzen
            else -> null                           // GGA dieser Epoche folgt noch und wird dann zusammengeführt
        }
    }

    /**
     * Verwirft Wiederholungen: dieselbe Epoche mit demselben Informationsstand (z. B. doppelt empfangener Satz)
     * und Epochen, die vor der zuletzt weitergegebenen liegen (verspätete oder alte Daten).
     * GGA allein und danach RMC+GGA derselben Epoche ist erlaubt: die zweite Position enthält mehr Werte.
     */
    private fun dropRepeated(out: GpsPosition): GpsPosition? {
        val previous = lastNmea
        val now = out.utcTime
        val before = previous?.utcTime
        if (previous != null && now != null && before != null) {
            if (now == before && (out.source == previous.source || previous.source == PositionSource.RMC_GGA)) return null
            if (isBefore(now, before)) return null
        }
        lastNmea = out
        return out
    }

    fun reset() {
        lastGga = null
        lastGgaAtMs = null
        lastRmc = null
        lastXctrcAtMs = null
        lastXctrcTime = null
        lastNmea = null
    }

    private fun recent(atMs: Long?, nowMs: Long) = atMs != null && nowMs - atMs < holdMs

    private fun sameEpoch(a: GpsPosition, b: GpsPosition) = a.utcTime != null && a.utcTime == b.utcTime

    private fun merge(gga: GpsPosition, rmc: GpsPosition) =
        gga.copy(source = PositionSource.RMC_GGA, speedMps = rmc.speedMps, courseDeg = rmc.courseDeg, utcDate = rmc.utcDate)

    private companion object {
        /** a liegt vor b; Abstände über 12 h gelten als Tageswechsel um Mitternacht UTC (23:59:59 -> 00:00:00). */
        fun isBefore(a: LocalTime, b: LocalTime): Boolean {
            val diff = Duration.between(b, a).toMillis()   // negativ, wenn a vor b liegt
            return diff < 0 && diff > -12 * 3_600_000L
        }
    }
}
