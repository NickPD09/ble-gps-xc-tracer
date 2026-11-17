package at.htlybbs.blegps.ui

import at.htlybbs.blegps.airspace.Airspace
import at.htlybbs.blegps.airspace.AirspaceCategory
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

private const val AIRSPACE_SOURCE = "airspace-source"
// Beschriftung aus eigener Quelle: Solange MapLibre auf Schriften wartet (offline, Ersatzstil ohne Schriften), liefert es
// keine Kachel dieser Quelle aus – mit gemeinsamer Quelle fehlten dann ab Zoom 8 auch Flächen und Ränder.
private const val AIRSPACE_LABEL_SOURCE = "airspace-label-source"
private val AIRSPACE_LAYERS = listOf("airspace-fill", "airspace-line", "airspace-label")

/** Untergrenze darüber (in m, vorsichtig gerechnet): für Gleitschirme meist nicht relevant, daher blasser gezeichnet. */
private const val HIGH_LOWER_LIMIT_M = 3_000.0

private fun byCategory(values: (AirspaceCategory) -> String, default: String): Expression = Expression.raw(
    "[\"match\",[\"get\",\"cat\"]," +
        AirspaceCategory.entries.joinToString(",") { "\"${it.name}\",${values(it)}" } + ",$default]"
)

/**
 * Lufträume als eigene Ebenen über der Grundkarte, unter Route und Positionspfeil:
 * kräftiger Rand und Füllung je Gefahrenklasse, Beschriftung (Name und Höhenband) in der Fläche.
 */
fun addAirspaceLayers(style: Style, dark: Boolean, geoJson: String?) {
    if (style.getSource(AIRSPACE_SOURCE) != null) return
    // Daten gleich beim Anlegen mitgeben: jeder neue Stil (Hell/Dunkel, Ersatzstil) hat sofort alle Lufträume
    for (id in listOf(AIRSPACE_SOURCE, AIRSPACE_LABEL_SOURCE)) style.addSource(if (geoJson != null) GeoJsonSource(id, geoJson) else GeoJsonSource(id))
    val color = byCategory({ "\"${it.color}\"" }, "\"#888888\"")
    val opacity = Expression.raw(
        "[\"case\",[\"get\",\"high\"],0.04," +
            "[\"match\",[\"get\",\"cat\"],\"FORBIDDEN\",0.24,\"DANGER\",0.16,\"MANDATORY\",0.12,0.08]]"
    )
    val width = Expression.raw(
        "[\"interpolate\",[\"linear\"],[\"zoom\"],6,[\"case\",[\"get\",\"high\"],0.6,1.2],12," +
            "[\"case\",[\"get\",\"high\"],1.5,[\"match\",[\"get\",\"cat\"],\"FORBIDDEN\",4.5,3.0]]]"
    )
    addBelowLocation(style, FillLayer("airspace-fill", AIRSPACE_SOURCE).withProperties(
        PropertyFactory.fillColor(color),
        PropertyFactory.fillOpacity(opacity),
    ))
    addBelowLocation(style, LineLayer("airspace-line", AIRSPACE_SOURCE).withProperties(
        PropertyFactory.lineColor(color),
        PropertyFactory.lineWidth(width),
        PropertyFactory.lineOpacity(Expression.raw("[\"case\",[\"get\",\"high\"],0.45,0.95]")),
    ))
    addBelowLocation(style, SymbolLayer("airspace-label", AIRSPACE_LABEL_SOURCE).withProperties(
        PropertyFactory.textField(Expression.get("label")),
        PropertyFactory.textFont(arrayOf("Noto Sans Regular")),   // Schrift der Grundkarte: ihre Zeichensätze lädt MapLibre ohnehin
        PropertyFactory.textSize(Expression.raw("[\"interpolate\",[\"linear\"],[\"zoom\"],8,10,13,13]")),
        PropertyFactory.textColor(color),
        PropertyFactory.textHaloColor(if (dark) "#101418" else "#ffffff"),
        PropertyFactory.textHaloWidth(1.6f),
    ).withFilter(Expression.raw("[\"!\",[\"get\",\"high\"]]")).also { it.minZoom = 8f })
}

/**
 * Neue Ebenen unter die Positionsanzeige legen. Beim ersten Stil gibt es sie noch nicht (dann obenauf); nach einem
 * Stilwechsel (Hell/Dunkel, Ersatzstil ohne Internet) legt MapLibre die Positionsebenen vor unserem Rückruf neu an.
 */
fun addBelowLocation(style: Style, layer: org.maplibre.android.style.layers.Layer) {
    val below = org.maplibre.android.location.LocationComponentConstants.SHADOW_LAYER.takeIf { style.getLayer(it) != null }
    if (below != null) style.addLayerBelow(layer, below) else style.addLayer(layer)
}

/**
 * Baut das GeoJSON der Lufträume als Text (im Hintergrund aufrufen: ~90 000 Eckpunkte). Ein Text wird von MapLibre
 * in C++ gelesen – deutlich schneller als zigtausend Java-Objekte über JNI. Schwerere Kategorien kommen zuletzt,
 * werden also obenauf gezeichnet.
 */
fun airspaceGeoJson(airspaces: List<Airspace>): String = buildString(airspaces.size * 2_000) {
    append("{\"type\":\"FeatureCollection\",\"features\":[")
    var first = true
    for (a in airspaces.sortedByDescending { it.category.ordinal }) {
        val high = !a.lower.aboveGround && a.lower.meters - 250 >= HIGH_LOWER_LIMIT_M
        for (rings in a.polygons) {
            if (!first) append(',')
            first = false
            append("{\"type\":\"Feature\",\"properties\":{\"cat\":\"").append(a.category.name)
            append("\",\"high\":").append(high)
            append(",\"label\":").append(jsonString("${a.name}  ${a.limitsText}"))
            append("},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[")
            rings.forEachIndexed { r, ring ->
                if (r > 0) append(',')
                append('[')
                ring.forEachIndexed { i, p ->
                    if (i > 0) append(',')
                    append('[').append(p.lon).append(',').append(p.lat).append(']')
                }
                append(']')
            }
            append("]}}")
        }
    }
    append("]}")
}

private fun jsonString(s: String): String = buildString {
    append('"')
    for (c in s) when {
        c == '"' || c == '\\' -> append('\\').append(c)
        c < ' ' -> append(' ')
        else -> append(c)
    }
    append('"')
}

fun setAirspaceGeoJson(style: Style, geoJson: String) {
    for (id in listOf(AIRSPACE_SOURCE, AIRSPACE_LABEL_SOURCE)) style.getSourceAs<GeoJsonSource>(id)?.setGeoJson(geoJson)
}

fun setAirspaceVisible(style: Style, visible: Boolean) {
    val value = PropertyFactory.visibility(if (visible) Property.VISIBLE else Property.NONE)
    AIRSPACE_LAYERS.forEach { style.getLayer(it)?.setProperties(value) }
}
