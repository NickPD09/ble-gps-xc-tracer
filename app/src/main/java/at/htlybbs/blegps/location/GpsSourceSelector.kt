package at.htlybbs.blegps.location

import at.htlybbs.blegps.data.GpsSourceMode
import at.htlybbs.blegps.model.GpsPosition

enum class FixSource(val label: String) {
    EXTERNAL("XC Tracer"),
    PHONE("Smartphone-GPS"),
}

/** Eine Positionsmessung aus einer der beiden Quellen, mit monotoner Empfangszeit (SystemClock.elapsedRealtime()). */
data class PositionFix(
    val source: FixSource,
    val latitude: Double,
    val longitude: Double,
    val receivedAtMs: Long,
    val altitudeM: Double? = null,
    val speedMps: Double? = null,
    val bearingDeg: Double? = null,
    val accuracyM: Float? = null,
    val satellites: Int? = null,
) {
    companion object {
        fun external(p: GpsPosition, receivedAtMs: Long) = PositionFix(
            source = FixSource.EXTERNAL,
            latitude = p.latitude,
            longitude = p.longitude,
            receivedAtMs = receivedAtMs,
            altitudeM = p.altitudeM,
            speedMps = p.speedMps,
            bearingDeg = p.courseDeg,
            accuracyM = p.estimatedAccuracyM(),
            satellites = p.satellites,
        )
    }
}

/**
 * Ergebnis der Quellenwahl.
 * [fix] ist die anzuzeigende Position; bei [fresh] = false ist sie veraltet und darf nur als "zuletzt bekannt"
 * dargestellt, aber nie als aktuelle Messung verwendet werden (Navigation ignoriert sie).
 */
data class SourceState(
    val fix: PositionFix?,
    val fresh: Boolean,
    val message: String,
    val fallback: Boolean = false,   // AUTO, aber das externe GPS liefert gerade nichts
) {
    val usable: PositionFix? get() = fix?.takeIf { fresh }
}

/**
 * Wählt die Position für Karte und Navigation – unabhängig von Mock Location.
 * Automatisch: ein aktueller XC-Tracer-Fix hat immer Vorrang; nur wenn er fehlt oder veraltet ist, wird das
 * Smartphone-GPS verwendet. Reine Funktion ohne Android-Abhängigkeit, daher per JUnit testbar.
 */
object GpsSourceSelector {

    /** Ältere Positionen gelten als veraltet (Gerät sendet typischerweise 1–10 Positionen pro Sekunde). */
    const val MAX_AGE_MS = 5_000L

    fun select(mode: GpsSourceMode, external: PositionFix?, phone: PositionFix?, nowMs: Long): SourceState {
        val extFresh = external?.isFresh(nowMs) == true
        val phoneFresh = phone?.isFresh(nowMs) == true
        return when (mode) {
            GpsSourceMode.EXTERNAL -> when {
                extFresh -> SourceState(external, true, "Externer GPS-Standort aktiv")
                else -> SourceState(external, false, "Warte auf Position vom XC Tracer …")
            }
            GpsSourceMode.PHONE -> when {
                phoneFresh -> SourceState(phone, true, "Smartphone-GPS aktiv")
                else -> SourceState(phone, false, "Warte auf Smartphone-GPS …")
            }
            GpsSourceMode.AUTO -> when {
                extFresh -> SourceState(external, true, "Externer GPS-Standort aktiv")
                phoneFresh -> SourceState(
                    phone, true,
                    if (external == null) "Smartphone-GPS aktiv – XC Tracer noch ohne Position"
                    else "XC Tracer ohne aktuelle Position – Smartphone-GPS wird verwendet",
                    fallback = true,
                )
                // Nichts Aktuelles: die jüngste Position nur noch als "zuletzt bekannt" anzeigen
                else -> SourceState(
                    listOfNotNull(external, phone).maxByOrNull { it.receivedAtMs }, false,
                    "Kein aktuelles GPS-Signal",
                )
            }
        }
    }

    private fun PositionFix.isFresh(nowMs: Long) = nowMs - receivedAtMs in 0..MAX_AGE_MS
}
