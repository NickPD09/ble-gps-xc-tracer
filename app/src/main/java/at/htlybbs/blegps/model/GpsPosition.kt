package at.htlybbs.blegps.model

import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.max

/** Satztyp, aus dem eine Position stammt. RMC_GGA = RMC und GGA derselben GPS-Epoche zusammengeführt. */
enum class PositionSource(val label: String) {
    RMC("RMC"),
    GGA("GGA"),
    RMC_GGA("RMC + GGA"),
    XCTRC("XCTRC"),
}

/**
 * Einheitliches Datenmodell für eine gültige GPS-Position.
 * Optionale Felder sind null, wenn der Datensatz den Wert nicht enthält – es werden keine Werte erfunden.
 */
data class GpsPosition(
    val latitude: Double,              // Dezimalgrad, Süd negativ
    val longitude: Double,             // Dezimalgrad, West negativ
    val source: PositionSource,
    val altitudeM: Double? = null,     // Höhe über Meer laut GNSS
    val speedMps: Double? = null,      // Geschwindigkeit über Grund
    val courseDeg: Double? = null,     // Kurs über Grund, 0 bis 360°
    val satellites: Int? = null,
    val hdop: Double? = null,
    val utcTime: LocalTime? = null,
    val utcDate: LocalDate? = null,
    val batteryPercent: Int? = null,   // Akku des Trackers (nur $XCTRC)
) {
    /**
     * Geschätzte horizontale Genauigkeit in Metern (Android: Radius mit 68 % Wahrscheinlichkeit).
     * Mit HDOP: HDOP × 5 m (typischer Entfernungsfehler eines Einfrequenz-GNSS-Empfängers), mindestens 3 m.
     * Ohne HDOP (z. B. $XCTRC) liefert das Gerät keinen Genauigkeitswert, daher konservativ 10 m.
     */
    fun estimatedAccuracyM(): Float = if (hdop != null) max(3.0, hdop * 5.0).toFloat() else 10f
}
