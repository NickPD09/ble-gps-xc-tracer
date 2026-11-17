package at.htlybbs.blegps.navigation

import at.htlybbs.blegps.data.TravelProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Fehler mit verständlicher Meldung für die Oberfläche. */
class ServiceException(message: String) : Exception(message)

fun interface Router {
    suspend fun route(from: LatLon, to: LatLon, profile: TravelProfile): Route
}

fun interface PlaceSearch {
    suspend fun search(query: String, near: LatLon?): List<Place>
}

/**
 * Routenberechnung über die öffentlichen OSRM-Server der FOSSGIS (routing.openstreetmap.de, auch von
 * openstreetmap.org genutzt). Kein API-Key; erlaubt ist geringe, nicht-kommerzielle Nutzung mit Quellenangabe.
 * Straßen-, Rad- und Fußwegrouting – NICHT für Luftfahrtnavigation geeignet.
 */
class OsrmRouter(private val get: suspend (String) -> String = Http::get) : Router {

    override suspend fun route(from: LatLon, to: LatLon, profile: TravelProfile): Route = parse(get(url(from, to, profile)))

    companion object {
        const val ATTRIBUTION = "Routen: OSRM / FOSSGIS, Daten © OpenStreetMap-Mitwirkende"

        fun url(from: LatLon, to: LatLon, profile: TravelProfile): String = String.format(
            Locale.ROOT,
            "https://routing.openstreetmap.de/%s/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=false&geometries=geojson&steps=true",
            profile.server, from.lon, from.lat, to.lon, to.lat,
        )

        /** Wertet die OSRM-Antwort aus (Format: OSRM HTTP API v1, "route"-Dienst). */
        fun parse(json: String): Route = try {
            val root = JSONObject(json)
            when (val code = root.optString("code")) {
                "Ok" -> Unit
                "NoRoute" -> throw ServiceException("Keine Route gefunden – Ziel ist mit diesem Verkehrsmittel nicht erreichbar")
                "NoSegment" -> throw ServiceException("Start oder Ziel liegt zu weit von einer Straße bzw. einem Weg entfernt")
                else -> throw ServiceException("Routingdienst meldet: ${root.optString("message", code)}")
            }
            val route = root.getJSONArray("routes").optJSONObject(0) ?: throw ServiceException("Keine Route gefunden")
            val steps = route.getJSONArray("legs").objects().flatMap { leg -> leg.getJSONArray("steps").objects() }.map { s ->
                val maneuver = s.getJSONObject("maneuver")
                val loc = maneuver.getJSONArray("location")
                RouteStep(
                    type = maneuver.getString("type"),
                    modifier = maneuver.optString("modifier").ifEmpty { null },
                    name = s.optString("name"),
                    ref = s.optString("ref").ifEmpty { null },
                    exit = if (maneuver.has("exit")) maneuver.getInt("exit") else null,
                    distanceM = s.getDouble("distance"),
                    durationS = s.getDouble("duration"),
                    location = LatLon(loc.getDouble(1), loc.getDouble(0)),
                    geometry = s.getJSONObject("geometry").getJSONArray("coordinates").let { c ->
                        (0 until c.length()).map { i -> c.getJSONArray(i).let { LatLon(it.getDouble(1), it.getDouble(0)) } }
                    },
                )
            }
            if (steps.isEmpty()) throw ServiceException("Routingdienst lieferte eine leere Route")
            Route(steps, route.getDouble("distance"), route.getDouble("duration"))
        } catch (e: JSONException) {
            throw ServiceException("Antwort des Routingdienstes unverständlich")
        }
    }
}

/**
 * Orts- und Adresssuche über Nominatim (nominatim.openstreetmap.org). Nutzungsregeln: höchstens 1 Anfrage pro Sekunde,
 * eindeutige App-Kennung im User-Agent, keine Suche während des Tippens, Quellenangabe.
 */
class NominatimSearch(private val get: suspend (String) -> String = Http::get) : PlaceSearch {

    override suspend fun search(query: String, near: LatLon?): List<Place> = parse(get(url(query, near)))

    companion object {
        const val ATTRIBUTION = "Suche: Nominatim, Daten © OpenStreetMap-Mitwirkende"

        fun url(query: String, near: LatLon?): String {
            val q = URLEncoder.encode(query.trim(), "UTF-8")
            // Ergebnisse in der Nähe bevorzugen (viewbox ohne bounded: weiter entfernte Orte bleiben auffindbar)
            val bias = near?.let { String.format(Locale.ROOT, "&viewbox=%.4f,%.4f,%.4f,%.4f", it.lon - 0.5, it.lat + 0.5, it.lon + 0.5, it.lat - 0.5) } ?: ""
            return "https://nominatim.openstreetmap.org/search?q=$q&format=jsonv2&limit=8&accept-language=de$bias"
        }

        fun parse(json: String): List<Place> = try {
            JSONArray(json).objects().map { o ->
                val display = o.optString("display_name")
                Place(
                    name = o.optString("name").ifEmpty { display.substringBefore(',') },
                    description = display,
                    location = LatLon(o.getString("lat").toDouble(), o.getString("lon").toDouble()),
                )
            }
        } catch (e: JSONException) {
            throw ServiceException("Antwort der Ortssuche unverständlich")
        } catch (e: NumberFormatException) {
            throw ServiceException("Antwort der Ortssuche unverständlich")
        }
    }
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

/** Minimaler HTTP-GET mit App-Kennung und Mindestabstand zwischen Anfragen (Nutzungsregeln der freien Dienste). */
object Http {
    private const val USER_AGENT = "BleGpsProvider/1.0 (HTL-Schulprojekt, Android)"
    private const val MIN_INTERVAL_MS = 1_100L
    private val mutex = Mutex()
    private var lastRequestAt = 0L

    suspend fun get(url: String): String = mutex.withLock {
        val wait = lastRequestAt + MIN_INTERVAL_MS - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        try {
            withContext(Dispatchers.IO) { download(url) }
        } finally {
            lastRequestAt = System.currentTimeMillis()
        }
    }

    /** Ohne Mindestabstand und ohne gemeinsame Sperre – für große Dateien, die Suche und Routing nicht blockieren sollen. */
    suspend fun getUnthrottled(url: String): String = withContext(Dispatchers.IO) { download(url) }

    private fun download(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept-Language", "de")
            val status = connection.responseCode
            // OSRM antwortet bei NoRoute/NoSegment mit 400 und JSON-Text: den Inhalt trotzdem auswerten
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return when {
                status in 200..299 -> body
                status == 400 && body.trimStart().startsWith("{") -> body
                status == 429 -> throw ServiceException("Dienst ist gerade überlastet – bitte in einer Minute erneut versuchen")
                else -> throw IOException("HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }
}
