package at.htlybbs.blegps.ui

import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.ColorReliefLayer
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.RasterDemSource
import org.maplibre.android.style.sources.TileSet

private const val DEM_SOURCE = "terrain-dem"
private const val RELIEF_LAYER = "terrain-color-relief"
private const val HILLSHADE_LAYER = "terrain-hillshade"

/** Freie Höhendaten (Mapzen/Tilezen „Terrain Tiles“ im AWS-Open-Data-Programm), Terrarium-Kodierung, bis Zoom 15. */
private const val DEM_TILES = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"
const val TERRAIN_ATTRIBUTION = "Höhendaten: Mapzen Terrain Tiles (AWS Open Data; SRTM, EU-DEM u. a.)"

// Höhenstufen in Metern. Dezent: Tal grün -> Mittelgebirge gelb/orange -> Hochgebirge braun -> Fels grau -> Schnee weiß
private val RELIEF_STOPS = listOf(
    0 to "#9cc78a", 400 to "#c3d68f", 800 to "#e3dd94", 1200 to "#e6c27d", 1600 to "#d39d63",
    2000 to "#b98055", 2500 to "#a3958c", 3000 to "#d9d9d9", 3400 to "#ffffff",
)

/** Höhenkarte: kräftige Stufen alle 500 m (grün -> gelb -> orange -> rot -> lila -> weiß); auch für die Legende. */
val HEIGHT_STOPS = listOf(
    0 to "#1a9850", 500 to "#91cf60", 1000 to "#ffd84d", 1500 to "#fdae61", 2000 to "#f46d43",
    2500 to "#d73027", 3000 to "#a50026", 3500 to "#762a83", 4000 to "#ffffff",
)

/**
 * Farbige Höhenstufen (Farbrelief) plus Schattierung (Hillshade) aus einem Höhenmodell.
 * Die Ebenen liegen unter Gewässern, Straßen und Beschriftungen, damit die Karte lesbar bleibt.
 * Echtes 3D-Gelände kann MapLibre Native für Android nicht darstellen; die geneigte Ansicht ist nur Perspektive.
 */
fun addTerrainLayers(style: Style, dark: Boolean) {
    if (style.getSource(DEM_SOURCE) != null) return
    val tiles = TileSet("2.2.0", DEM_TILES).apply {
        encoding = "terrarium"
        setMaxZoom(15f)
        attribution = TERRAIN_ATTRIBUTION
    }
    style.addSource(RasterDemSource(DEM_SOURCE, tiles, 256))
    val relief = ColorReliefLayer(RELIEF_LAYER, DEM_SOURCE)   // Farben setzt setTerrain()
    val hillshade = HillshadeLayer(HILLSHADE_LAYER, DEM_SOURCE).withProperties(
        PropertyFactory.hillshadeExaggeration(0.45f),
        // Seit MapLibre 13 je Lichtrichtung eine Farbe (Liste); hier eine Richtung
        PropertyFactory.hillshadeShadowColor(arrayOf(if (dark) "#000000" else "#3d3326")),
        PropertyFactory.hillshadeHighlightColor(arrayOf(if (dark) "#3a3f44" else "#ffffff")),
    )
    // Unter Wasserflächen einfügen (sonst unter der ersten Linie bzw. Beschriftung), Reihenfolge: Relief, Schatten, Rest
    val anchor = style.layers.firstOrNull { it.id.startsWith("water") }
        ?: style.layers.firstOrNull { it is LineLayer }
        ?: style.layers.firstOrNull { it is SymbolLayer }
    if (anchor != null) {
        style.addLayerBelow(relief, anchor.id)
        style.addLayerBelow(hillshade, anchor.id)
    } else {
        style.addLayer(relief)
        style.addLayer(hillshade)
    }
}

/** Gelände dezent ([show]) oder als Höhenkarte ([heightMap], hat Vorrang); beides aus blendet die Ebenen aus. */
fun setTerrain(style: Style, show: Boolean, heightMap: Boolean, dark: Boolean) {
    val visibility = PropertyFactory.visibility(if (show || heightMap) Property.VISIBLE else Property.NONE)
    val stops = if (heightMap) HEIGHT_STOPS else RELIEF_STOPS
    style.getLayer(RELIEF_LAYER)?.setProperties(
        visibility,
        PropertyFactory.colorReliefColor(
            Expression.raw("[\"interpolate\",[\"linear\"],[\"elevation\"]," + stops.joinToString(",") { (m, c) -> "$m,\"$c\"" } + "]")
        ),
        PropertyFactory.colorReliefOpacity(if (heightMap) 0.8f else if (dark) 0.38f else 0.55f),
    )
    style.getLayer(HILLSHADE_LAYER)?.setProperties(visibility)
}
