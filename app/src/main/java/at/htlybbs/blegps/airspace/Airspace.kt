package at.htlybbs.blegps.airspace

import at.htlybbs.blegps.navigation.LatLon
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Gefahrenklasse eines Luftraums für Darstellung und Warnung. Sortiert nach Schwere (höchste zuerst).
 * [alarm]: Warnung mit Vibration bzw. Benachrichtigung; sonst nur Hinweis in der App.
 */
enum class AirspaceCategory(val label: String, val color: String, val alarm: Boolean) {
    FORBIDDEN("Sperr- bzw. Flugbeschränkungsgebiet", "#E53935", true),
    DANGER("Gefahrengebiet, zeitweise aktiv", "#FB8C00", true),
    CONTROLLED("Kontrollierter Luftraum – Freigabe nötig", "#3D7BFF", true),
    MANDATORY("Transponder- bzw. Funkpflicht", "#F9C800", true),
    PROTECTED("Schutzgebiet, Überflug beschränkt", "#2EAA4A", false),
}

/**
 * Ober- bzw. Untergrenze laut OpenAIP: Einheit 0 = Meter, 1 = Fuß, 6 = Flugfläche;
 * Bezug 0 = über Grund (GND), 1 = über Meer (MSL), 2 = Standarddruck (Flugfläche).
 */
data class AltitudeLimit(val value: Double, val unit: Int, val datum: Int) {

    val aboveGround: Boolean get() = datum == DATUM_GND
    val isGround: Boolean get() = datum == DATUM_GND && value <= 0.0
    val isFlightLevel: Boolean get() = unit == UNIT_FL || datum == DATUM_STD

    /** Höhe in Metern; bei Flugflächen die Druckhöhe (≈ MSL bei Standarddruck), bei GND die Höhe über Grund. */
    val meters: Double
        get() = when (unit) {
            UNIT_M -> value
            UNIT_FL -> value * 100 * FT
            else -> value * FT
        }

    val text: String
        get() = when {
            isGround -> "GND"
            isFlightLevel -> "FL ${value.roundToInt()}"
            aboveGround -> "${number()} über Grund"
            else -> number()
        }

    private fun number() = if (unit == UNIT_M) "${value.roundToInt()} m" else String.format(Locale.GERMANY, "%,d ft", value.roundToInt())

    companion object {
        const val UNIT_M = 0
        const val UNIT_FT = 1
        const val UNIT_FL = 6
        const val DATUM_GND = 0
        const val DATUM_MSL = 1
        const val DATUM_STD = 2
        const val FT = 0.3048
    }
}

/** Ein Luftraum mit äußerem Rand und ggf. Aussparungen (Ringe in Längen-/Breitengrad). */
data class Airspace(
    val id: String,
    val name: String,
    val type: Int,
    val icaoClass: Int,
    val category: AirspaceCategory,
    val lower: AltitudeLimit,
    val upper: AltitudeLimit,
    val polygons: List<List<List<LatLon>>>,   // je Polygon: [Außenring, Loch, Loch …]
    val byNotam: Boolean = false,
) {
    val minLat = polygons.minOf { p -> p.first().minOf { it.lat } }
    val maxLat = polygons.maxOf { p -> p.first().maxOf { it.lat } }
    val minLon = polygons.minOf { p -> p.first().minOf { it.lon } }
    val maxLon = polygons.maxOf { p -> p.first().maxOf { it.lon } }

    val limitsText: String get() = "${lower.text} – ${upper.text}"
}

/**
 * Liest die openAIP-Exporte (GeoJSON, ein Feature je Luftraum). Lizenz der Daten: CC BY-NC 4.0, Quelle openaip.net.
 * Luftraumtypen laut openAIP-Datenmodell; nicht dargestellte Typen (FIR, Sektoren, Luftraum E/F/G …) werden übersprungen.
 */
object OpenAipParser {

    /** Region, für die Lufträume geladen werden (Ostalpen: Österreich mit Grenzgebieten der Nachbarländer). */
    val REGION_LAT = 45.4..50.2
    val REGION_LON = 8.0..18.8

    fun parse(json: String): List<Airspace> = try {
        val features = JSONObject(json).getJSONArray("features")
        (0 until features.length()).mapNotNull { i -> feature(features.getJSONObject(i)) }
    } catch (e: JSONException) {
        throw IllegalArgumentException("Luftraumdaten unverständlich: ${e.message}")
    }

    private fun feature(f: JSONObject): Airspace? {
        val p = f.optJSONObject("properties") ?: return null
        val type = p.optInt("type", -1)
        val icaoClass = p.optInt("icaoClass", 8)
        val category = categoryOf(type, icaoClass, p.optString("name")) ?: return null
        val polygons = polygons(f.optJSONObject("geometry") ?: return null)
        if (polygons.isEmpty()) return null
        val a = Airspace(
            id = p.optString("_id").ifEmpty { p.optString("name") },
            name = p.optString("name").trim().ifEmpty { "Unbenannt" },
            type = type,
            icaoClass = icaoClass,
            category = category,
            lower = limit(p.optJSONObject("lowerLimit")) ?: return null,
            upper = limit(p.optJSONObject("upperLimit")) ?: return null,
            polygons = polygons,
            byNotam = p.optBoolean("byNotam"),
        )
        val inRegion = a.maxLat >= REGION_LAT.start && a.minLat <= REGION_LAT.endInclusive &&
            a.maxLon >= REGION_LON.start && a.minLon <= REGION_LON.endInclusive
        return a.takeIf { inRegion }
    }

    /**
     * openAIP-Typen: 0 Other, 1 Restricted, 2 Danger, 3 Prohibited, 4 CTR, 5 TMZ, 6 RMZ, 7 TMA, 8 TRA, 9 TSA, 10 FIR,
     * 13 ATZ, 14 MATZ, 15 Airway, 16 MTR, 17 Alert, 18 Warning, 19 Protected, 21 Gliding Sector, 23 TIZ, 25 MTA, 26 CTA,
     * 28 Aerial Sporting (z. B. Fallschirm-Absprunggebiete), 29 Low Altitude Overflight Restriction, 33 FIS, 36 MCTR.
     * ICAO-Klasse: 0 A, 1 B, 2 C, 3 D, 4 E, 5 F, 6 G, 8 nicht klassifiziert.
     * Grundsatz: im Zweifel darstellen und warnen. Nicht dargestellt werden nur Typen, die keine Einschränkung bedeuten
     * (FIR, FIS-Sektoren, Segelflugsektoren) sowie Luftraum E/F/G ohne Funk- oder Transponderpflicht.
     */
    internal fun categoryOf(type: Int, icaoClass: Int, name: String = ""): AirspaceCategory? {
        val clearanceClass = icaoClass in 0..3   // A–D: Freigabe nötig
        return when (type) {
            1, 3 -> AirspaceCategory.FORBIDDEN
            2, 8, 9, 16, 17, 18, 25, 28 -> AirspaceCategory.DANGER
            4, 14, 36 -> AirspaceCategory.CONTROLLED
            13 -> if (clearanceClass) AirspaceCategory.CONTROLLED else AirspaceCategory.MANDATORY   // ATZ: mind. Funkkontakt
            // TMA/CTA/Luftstraße nur, wenn Freigabe nötig; unklassifiziert vorsichtshalber wie kontrolliert
            7, 26, 15 -> if (clearanceClass || icaoClass == 8) AirspaceCategory.CONTROLLED else null
            5, 6, 23 -> AirspaceCategory.MANDATORY
            19, 29 -> AirspaceCategory.PROTECTED
            // "Sonstige": z. B. Bratislava TMA/CTA (Klasse C) oder RMZ-Sektoren – nach Klasse bzw. Name einordnen
            0 -> when {
                clearanceClass -> AirspaceCategory.CONTROLLED
                Regex("\\b(RMZ|TMZ|TIZ)\\b").containsMatchIn(name.uppercase()) -> AirspaceCategory.MANDATORY
                else -> null
            }
            else -> null
        }
    }

    private fun limit(o: JSONObject?): AltitudeLimit? {
        o ?: return null
        if (!o.has("value")) return null
        return AltitudeLimit(o.getDouble("value"), o.optInt("unit", AltitudeLimit.UNIT_FT), o.optInt("referenceDatum", AltitudeLimit.DATUM_MSL))
    }

    private fun polygons(g: JSONObject): List<List<List<LatLon>>> {
        val coords = g.optJSONArray("coordinates") ?: return emptyList()
        return when (g.optString("type")) {
            "Polygon" -> listOfNotNull(polygon(coords))
            "MultiPolygon" -> (0 until coords.length()).mapNotNull { polygon(coords.getJSONArray(it)) }
            else -> emptyList()
        }
    }

    private fun polygon(rings: JSONArray): List<List<LatLon>>? {
        val result = (0 until rings.length()).map { r ->
            val ring = rings.getJSONArray(r)
            (0 until ring.length()).map { i -> ring.getJSONArray(i).let { LatLon(it.getDouble(1), it.getDouble(0)) } }
        }
        // Außenring muss gültig sein (geschlossen, mind. 3 Ecken); unbrauchbare Löcher werden ignoriert
        if (result.isEmpty() || result.first().size < 4) return null
        return listOf(result.first()) + result.drop(1).filter { it.size >= 4 }
    }
}
