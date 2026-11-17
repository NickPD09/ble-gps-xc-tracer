package at.htlybbs.blegps.navigation

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

/** Suchergebnis bzw. auf der Karte gewähltes Ziel. */
data class Place(val name: String, val description: String, val location: LatLon)

/**
 * Ein Routenabschnitt laut OSRM: das Manöver am Anfang ([type], [modifier]) und die Strecke bis zum nächsten Manöver.
 * Alle Werte stammen unverändert aus der Antwort des Routingdienstes.
 */
data class RouteStep(
    val type: String,
    val modifier: String?,
    val name: String,
    val ref: String?,
    val exit: Int?,
    val distanceM: Double,
    val durationS: Double,
    val location: LatLon,
    val geometry: List<LatLon>,
)

data class Route(val steps: List<RouteStep>, val distanceM: Double, val durationS: Double, val direct: Boolean = false) {
    /** Gesamte Linie für die Kartendarstellung (Abschnitte aneinandergehängt, doppelte Stoßpunkte entfernt). */
    val points: List<LatLon> by lazy {
        steps.flatMap { it.geometry }.fold(ArrayList()) { acc, p -> if (acc.lastOrNull() != p) acc.add(p); acc }
    }
    val destination: LatLon? get() = points.lastOrNull()

    companion object {
        /**
         * Luftlinie: gerade Strecke ohne Routingdienst (funktioniert auch offline). Die Dauer ist unbekannt (0) –
         * sie hängt von der eigenen Geschwindigkeit ab.
         * shortcut: auf der Karte als gerade Linie gezeichnet, nicht als Großkreis; erst ab einigen 100 km sichtbar anders
         */
        fun direct(from: LatLon, to: LatLon): Route {
            val d = Geo.distanceM(from, to)
            return Route(listOf(RouteStep("depart", null, "", null, null, d, 0.0, from, listOf(from, to))), d, 0.0, direct = true)
        }
    }
}

/** Kugelformeln (Erdradius 6 371 km); auf Routenlängen von wenigen hundert km genauer als 0,5 %. */
object Geo {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceM(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Anfangskurs von [a] nach [b] in Grad (0 = Nord, 90 = Ost) auf dem Großkreis. */
    fun bearingDeg(a: LatLon, b: LatLon): Double {
        val la = Math.toRadians(a.lat)
        val lb = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(lb)
        val x = cos(la) * sin(lb) - sin(la) * cos(lb) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /**
     * Lotfußpunkt von [p] auf die Strecke [a]–[b]: liefert den Anteil 0..1 entlang der Strecke und den Abstand in Metern.
     * Lokal eben gerechnet (Längengrade mit cos(Breite) gestaucht) – für Abschnitte unter einigen km ausreichend genau.
     */
    fun project(p: LatLon, a: LatLon, b: LatLon): Pair<Double, Double> {
        val k = cos(Math.toRadians(p.lat))
        val bx = (b.lon - a.lon) * k
        val by = b.lat - a.lat
        val px = (p.lon - a.lon) * k
        val py = p.lat - a.lat
        val len2 = bx * bx + by * by
        val t = if (len2 == 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
        val foot = LatLon(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon))
        return t to distanceM(p, foot)
    }
}
