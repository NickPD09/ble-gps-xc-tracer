package at.htlybbs.blegps.airspace

import at.htlybbs.blegps.navigation.LatLon
import kotlin.math.cos
import kotlin.math.hypot

enum class AlertLevel { NEAR, INSIDE }

/**
 * Ein Luftraum in der Nähe bzw. um die aktuelle Position.
 * [altitudeKnown] = false: Höhe unbekannt oder Grenze über Grund – die Warnung gilt dann unabhängig von der Höhe.
 */
data class AirspaceAlert(
    val airspace: Airspace,
    val level: AlertLevel,
    val distanceM: Double,
    val altitudeKnown: Boolean,
)

/**
 * Prüft, welche Lufträume die Position betreffen. Vorsichtig ausgelegt: im Zweifel wird gewarnt.
 *
 * - Waagrecht: im Luftraum (Punkt im Polygon, ohne Löcher) oder näher als [nearM] an seinem Rand.
 * - Senkrecht: nur Lufträume, deren Höhenband die eigene Höhe (± Puffer) enthält.
 *   Flugflächen sind Druckhöhen und weichen je nach Luftdruck (QNH) um bis zu ~250 m von der GPS-Höhe ab, daher größerer
 *   Puffer. Grenzen „über Grund“ lassen sich ohne Geländehöhe nicht umrechnen: Untergrenze gilt dann als Boden,
 *   Obergrenze als unbegrenzt – die Warnung erscheint unabhängig von der Höhe.
 * - Ohne Höhe (z. B. Gerät liefert keine) wird ebenfalls höhenunabhängig gewarnt.
 *
 * Rechnet lokal eben (gültig für Abstände bis einige 10 km); reine Funktion ohne Android, daher per JUnit testbar.
 */
object AirspaceMonitor {

    const val MSL_BUFFER_M = 100.0
    const val FL_BUFFER_M = 250.0

    /**
     * Flugflächen sind Druckhöhen: QNH (±250 m) und Temperatur (bis ~±10 % der Höhe) verschieben sie gegenüber der
     * GPS-Höhe. Daher mindestens 250 m, bei großen Höhen 10 % (FL 125 ≈ 380 m, FL 195 ≈ 590 m).
     */
    internal fun flightLevelBuffer(meters: Double) = maxOf(FL_BUFFER_M, 0.1 * meters)

    fun check(airspaces: List<Airspace>, position: LatLon, altitudeMslM: Double?, nearM: Double): List<AirspaceAlert> {
        val latMargin = nearM / 110_540.0
        val lonMargin = nearM / (111_320.0 * cos(Math.toRadians(position.lat)))
        return airspaces.asSequence()
            .filter {
                position.lat in (it.minLat - latMargin)..(it.maxLat + latMargin) &&
                    position.lon in (it.minLon - lonMargin)..(it.maxLon + lonMargin)
            }
            .mapNotNull { a ->
                val vertical = verticalRelevance(a, altitudeMslM) ?: return@mapNotNull null
                val distance = horizontalDistance(a, position)
                when {
                    distance <= 0.0 -> AirspaceAlert(a, AlertLevel.INSIDE, 0.0, vertical)
                    distance <= nearM -> AirspaceAlert(a, AlertLevel.NEAR, distance, vertical)
                    else -> null
                }
            }
            // Warnungen (alarm) vor bloßen Hinweisen, dann „im Luftraum“ vor „in der Nähe“, dann Schwere und Abstand
            .sortedWith(compareBy<AirspaceAlert>(
                { !it.airspace.category.alarm }, { it.level != AlertLevel.INSIDE }, { it.airspace.category.ordinal }, { it.distanceM },
            ))
            .toList()
    }

    /**
     * @return null = Luftraum liegt sicher über bzw. unter der eigenen Höhe; true = Höhe liegt im Band;
     *         false = höhenunabhängig relevant (Höhe oder Grenze nicht vergleichbar)
     */
    internal fun verticalRelevance(a: Airspace, altitudeMslM: Double?): Boolean? {
        if (altitudeMslM == null) return false
        val comparable = !(a.lower.aboveGround && !a.lower.isGround) && !a.upper.aboveGround
        val lower = when {
            a.lower.aboveGround -> Double.NEGATIVE_INFINITY   // GND bzw. unbekannte Geländehöhe: bis zum Boden
            else -> a.lower.meters - buffer(a.lower)
        }
        val upper = when {
            a.upper.aboveGround -> Double.POSITIVE_INFINITY   // ohne Geländehöhe nicht umrechenbar: nach oben offen
            else -> a.upper.meters + buffer(a.upper)
        }
        if (altitudeMslM !in lower..upper) return null
        return comparable
    }

    private fun buffer(limit: AltitudeLimit) = if (limit.isFlightLevel) flightLevelBuffer(limit.meters) else MSL_BUFFER_M

    /** Abstand zum Rand in Metern; 0, wenn die Position innerhalb liegt (Außenring, nicht in einem Loch). */
    internal fun horizontalDistance(a: Airspace, p: LatLon): Double {
        var best = Double.MAX_VALUE
        for (polygon in a.polygons) {
            val rings = polygon.map { ring -> ring.map { project(it, p) } }
            if (inside(rings.first()) && rings.drop(1).none { inside(it) }) return 0.0
            for (ring in rings) best = minOf(best, distanceToRing(ring))
        }
        return best
    }

    /** Lokale ebene Projektion in Metern, Ursprung = aktuelle Position. */
    private fun project(q: LatLon, origin: LatLon): DoubleArray = doubleArrayOf(
        (q.lon - origin.lon) * 111_320.0 * cos(Math.toRadians(origin.lat)),
        (q.lat - origin.lat) * 110_540.0,
    )

    /** Strahlverfahren: liegt der Ursprung (0,0) im Ring? */
    private fun inside(ring: List<DoubleArray>): Boolean {
        var result = false
        var j = ring.lastIndex
        for (i in ring.indices) {
            val (xi, yi) = ring[i].let { it[0] to it[1] }
            val (xj, yj) = ring[j].let { it[0] to it[1] }
            if ((yi > 0) != (yj > 0) && 0 < (xj - xi) * (0 - yi) / (yj - yi) + xi) result = !result
            j = i
        }
        return result
    }

    private fun distanceToRing(ring: List<DoubleArray>): Double {
        var best = Double.MAX_VALUE
        for (i in 0 until ring.lastIndex) {
            val a = ring[i]
            val b = ring[i + 1]
            val dx = b[0] - a[0]
            val dy = b[1] - a[1]
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else ((-a[0]) * dx + (-a[1]) * dy).div(len2).coerceIn(0.0, 1.0)
            best = minOf(best, hypot(a[0] + t * dx, a[1] + t * dy))
        }
        return best
    }
}

/**
 * Entscheidet, wann eine Warnung gemeldet wird (Vibration/Benachrichtigung), damit nicht bei jeder Position erneut
 * gewarnt wird: neu in der Nähe, Verschärfung von „in der Nähe“ zu „im Luftraum“ sofort; dieselbe Warnung erst nach
 * [repeatAfterMs] erneut. Kurzes Flackern am Rand bzw. an einer Höhengrenze wird so unterdrückt; war ein Luftraum aber
 * länger als [forgetAfterMs] nicht mehr betroffen (wirklich verlassen), wird beim Wiedereintritt sofort gewarnt.
 * Nicht thread-sicher.
 */
class AirspaceAlertTracker(
    private val repeatAfterMs: Long = 5 * 60_000L,
    private val forgetAfterMs: Long = 60_000L,
) {
    private class Entry(var level: AlertLevel, var notifiedAt: Long, var lastSeen: Long)

    private val entries = HashMap<String, Entry>()

    /** @return die Warnungen, die jetzt gemeldet werden sollen */
    fun update(alerts: List<AirspaceAlert>, nowMs: Long): List<AirspaceAlert> {
        entries.values.removeIf { nowMs - it.lastSeen > forgetAfterMs }
        val fresh = alerts.filter { a ->
            val e = entries[a.airspace.id]
            e == null || (a.level == AlertLevel.INSIDE && e.level == AlertLevel.NEAR) || nowMs - e.notifiedAt >= repeatAfterMs
        }
        alerts.forEach { a -> entries[a.airspace.id]?.lastSeen = nowMs }
        fresh.forEach { a -> entries[a.airspace.id] = Entry(a.level, nowMs, nowMs) }
        return fresh
    }

    fun reset() = entries.clear()
}
