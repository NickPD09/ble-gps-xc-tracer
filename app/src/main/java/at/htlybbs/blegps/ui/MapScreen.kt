package at.htlybbs.blegps.ui

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.view.Gravity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RoundaboutRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Straight
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material.icons.filled.TurnSharpLeft
import androidx.compose.material.icons.filled.TurnSharpRight
import androidx.compose.material.icons.filled.TurnSlightLeft
import androidx.compose.material.icons.filled.TurnSlightRight
import androidx.compose.material.icons.filled.UTurnLeft
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.htlybbs.blegps.data.MapStyle
import at.htlybbs.blegps.data.TravelProfile
import at.htlybbs.blegps.location.FixSource
import at.htlybbs.blegps.location.GpsSourceSelector
import at.htlybbs.blegps.location.PositionFix
import at.htlybbs.blegps.location.SourceState
import at.htlybbs.blegps.navigation.Geo
import at.htlybbs.blegps.navigation.Http
import at.htlybbs.blegps.navigation.Instructions
import at.htlybbs.blegps.navigation.NavigationState
import at.htlybbs.blegps.navigation.Place
import at.htlybbs.blegps.navigation.Route
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val ROUTE_SOURCE = "route-source"
private const val DEST_SOURCE = "dest-source"

/**
 * Karte mit Live-Position und Navigation. Die Position kommt direkt aus der zentralen Quelle
 * (XC Tracer per BLE oder Smartphone-GPS) – Mock Location wird dafür nicht gebraucht.
 */
@Composable
fun MapScreen(vm: MainViewModel, onOpenDevices: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val provider by vm.provider.collectAsStateWithLifecycle()
    val source by vm.source.collectAsStateWithLifecycle()
    val nav by vm.navState.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val airspaceData by vm.airspaceData.collectAsStateWithLifecycle()
    val airspaceAlerts by vm.airspaceAlerts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val styleUrl = when (settings.mapStyle) {
        MapStyle.AUTO -> if (dark) MapStyle.DARK.url else MapStyle.LIBERTY.url
        else -> settings.mapStyle.url
    }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var follow by rememberSaveable { mutableStateOf(true) }
    var zoomedToFix by remember { mutableStateOf(false) }
    var styleFailed by remember { mutableStateOf(false) }
    var airspaceJson by remember { mutableStateOf<String?>(null) }
    var appliedAirspaceJson by remember { mutableStateOf<String?>(null) }
    val density = LocalDensity.current
    val routeColor = MaterialTheme.colorScheme.primary.toArgb()
    val destColor = MaterialTheme.colorScheme.tertiary.toArgb()

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MapLibreView(
                onStyleFailed = {
                    styleFailed = true
                },
                onMapReady = { m ->
                    map = m
                    // Langes Tippen wählt ein Ziel (kurzes Tippen bleibt frei zum Verschieben/Zoomen)
                    m.addOnMapLongClickListener { p ->
                        if (!vm.navState.value.navigating) vm.selectMapPoint(p.latitude, p.longitude)
                        true
                    }
                    m.locationComponent.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
                        override fun onCameraTrackingDismissed() {
                            follow = false   // Nutzer hat die Karte verschoben: manuelle Steuerung
                        }

                        override fun onCameraTrackingChanged(currentMode: Int) = Unit
                    })
                },
            )

            // Kartenstil laden (auch bei Wechsel Hell/Dunkel); danach Route-, Ziel- und Positionsebenen einrichten
            // Kein Internet und kein zwischengespeicherter Stil: schlichter Ersatzstil, damit Lufträume, Route und
            // Position trotzdem sichtbar sind. Kommt das Netz zurück, wird der normale Stil erneut versucht.
            // Ohne Netz meldet MapLibre oft keinen Fehler, sondern wartet – daher zusätzlich ein Zeitlimit. Den
            // Online-Stil erst wieder laden, wenn sein Server antwortet (ein Fehlversuch leert die Karte für Sekunden).
            LaunchedEffect(online, styleFailed) {
                while (online && styleFailed) {
                    delay(30_000)
                    if (runCatching { Http.getUnthrottled(styleUrl) }.isSuccess) styleFailed = false
                }
            }
            LaunchedEffect(airspaceData.airspaces) {
                airspaceJson = withContext(Dispatchers.Default) { airspaceGeoJson(airspaceData.airspaces) }
            }
            LaunchedEffect(map, styleUrl, styleFailed) {
                val m = map ?: return@LaunchedEffect
                style = null
                val builder = if (styleFailed) Style.Builder().fromJson(offlineStyle(dark)) else Style.Builder().fromUri(styleUrl)
                m.setStyle(builder) { loaded ->
                    addTerrainLayers(loaded, dark)
                    setTerrain(loaded, settings.showTerrain, settings.heightMap, dark)
                    addAirspaceLayers(loaded, dark, airspaceJson)
                    appliedAirspaceJson = airspaceJson
                    setAirspaceVisible(loaded, settings.showAirspace)
                    addRouteLayers(loaded, routeColor, destColor)
                    activateLocation(context, m, loaded)
                    style = loaded
                }
                if (!styleFailed) {
                    delay(8_000)
                    if (style == null) {
                        styleFailed = true
                    }
                }
            }
            LaunchedEffect(style, settings.showTerrain, settings.heightMap) {
                style?.let { setTerrain(it, settings.showTerrain, settings.heightMap, dark) }
            }
            // Geänderte Luftraumdaten (Aktualisierung) in den bestehenden Stil übernehmen
            LaunchedEffect(style, airspaceJson) {
                val s = style ?: return@LaunchedEffect
                val json = airspaceJson ?: return@LaunchedEffect
                if (json !== appliedAirspaceJson) {
                    setAirspaceGeoJson(s, json)
                    appliedAirspaceJson = json
                }
            }
            LaunchedEffect(style, settings.showAirspace) { style?.let { setAirspaceVisible(it, settings.showAirspace) } }
            // Geneigte Ansicht; beim Folgen über die Positionsanzeige, damit das Folgen nicht abbricht
            LaunchedEffect(style, settings.tiltView) {
                val m = map ?: return@LaunchedEffect
                if (style == null) return@LaunchedEffect
                val tilt = if (settings.tiltView) 55.0 else 0.0
                val lc = m.locationComponent
                if (lc.isLocationComponentActivated && lc.cameraMode != CameraMode.NONE) lc.tiltWhileTracking(tilt)
                else m.animateCamera(CameraUpdateFactory.tiltTo(tilt))
            }
            // Folgen bzw. manuelle Steuerung, Drehung in Bewegungsrichtung (vor dem Positions-Effekt ausgeführt)
            LaunchedEffect(style, follow, settings.mapRotate, nav.navigating) {
                val m = map ?: return@LaunchedEffect
                if (style == null) return@LaunchedEffect
                setCameraMode(m, follow, settings.mapRotate || nav.navigating)
            }
            // Neue Position in die Karte übernehmen – nur aktuelle Messungen, nie veraltete als neu
            LaunchedEffect(style, source.fix?.receivedAtMs, source.fresh) {
                val m = map ?: return@LaunchedEffect
                if (style == null) return@LaunchedEffect
                val fix = source.usable ?: return@LaunchedEffect
                updateLocation(m, fix)
                // Erste Position: von der Weltansicht auf Straßenniveau heranzoomen
                if (!zoomedToFix && follow) {
                    zoomedToFix = true
                    zoomToStreetLevel(m)
                }
            }
            // Route und Ziel zeichnen; neue Route (Vorschau) vollständig zeigen
            LaunchedEffect(style, nav.route, nav.destination) {
                val s = style ?: return@LaunchedEffect
                drawRoute(s, nav.route, nav.destination)
                val route = nav.route
                if (route != null && !nav.navigating && route.points.size >= 2) {
                    follow = false
                    val bounds = LatLngBounds.Builder().includes(route.points.map { LatLng(it.lat, it.lon) }).build()
                    // Ränder freihalten: oben Suchleiste und Quellenanzeige, rechts die Kartentasten
                    val (l, t, r, b) = with(density) { listOf(32.dp, 190.dp, 88.dp, 32.dp).map { it.roundToPx() } }
                    map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, l, t, r, b))
                } else if (route == null) {
                    nav.destination?.let { map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.location.lat, it.location.lon), 14.0)) }
                }
            }
            LaunchedEffect(nav.navigating) { if (nav.navigating) follow = true }

            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Luftraumwarnung hat Vorrang vor allem anderen
                AirspaceBanner(airspaceAlerts)
                if (nav.navigating || nav.arrived) InstructionCard(nav) else SearchPanel(vm)
                SourceChip(source, provider.mockActive)
                if (!online) Banner(Icons.Filled.CloudOff, "Keine Internetverbindung – Karte nur aus dem Zwischenspeicher, Suche und Routen nicht verfügbar")
                if (!source.fresh) NoFixBanner(source, provider.running, onOpenDevices, settings.airspaceWarnings)
            }

            if (settings.heightMap) HeightLegend(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 40.dp))

            Column(
                Modifier.align(Alignment.BottomEnd).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.End,
            ) {
                SmallFloatingActionButton(
                    onClick = { vm.setHeightMap(!settings.heightMap) },
                    containerColor = if (settings.heightMap) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Icon(Icons.Filled.Terrain, contentDescription = if (settings.heightMap) "Höhenkarte ausschalten" else "Höhenkarte einschalten")
                }
                SmallFloatingActionButton(onClick = { map?.animateCamera(CameraUpdateFactory.zoomIn()) }) {
                    Icon(Icons.Filled.Add, contentDescription = "Hineinzoomen")
                }
                SmallFloatingActionButton(onClick = { map?.animateCamera(CameraUpdateFactory.zoomOut()) }) {
                    Icon(Icons.Filled.Remove, contentDescription = "Herauszoomen")
                }
                SmallFloatingActionButton(
                    onClick = {
                        // Kein animateCamera: eine Kamerafahrt der App würde das Folgen sofort wieder beenden
                        if (follow) map?.let(::zoomToStreetLevel)
                        follow = true
                    },
                    containerColor = if (follow) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Icon(
                        if (follow) Icons.Filled.GpsFixed else Icons.Filled.MyLocation,
                        contentDescription = if (follow) "Karte folgt der Position" else "Position zentrieren und folgen",
                    )
                }
            }
        }
        BottomPanel(vm, source, nav, settings.travelProfile, online)
    }
}

/** MapView mit Weiterleitung des Activity-Lebenszyklus (Pflicht für MapLibre). */
@Composable
private fun MapLibreView(onStyleFailed: () -> Unit, onMapReady: (MapLibreMap) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply {
            onCreate(null)
            addOnDidFailLoadingMapListener { onStyleFailed() }
        }
    }
    DisposableEffect(lifecycle, mapView) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!started) { mapView.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> if (!resumed) { mapView.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> if (resumed) { mapView.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> if (started) { mapView.onStop(); started = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)   // liefert ON_START/ON_RESUME sofort nach, wenn die Activity schon läuft
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }
    AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            // MapView.onStart() erreicht die Karte samt Positionsanzeige nur, wenn sie schon existiert. In Compose
            // entsteht sie aber erst nach dem (sofort weitergeleiteten) Start – ohne Nachholen bliebe der Punkt unsichtbar.
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
            val px = with(density) { 12.dp.roundToPx() }
            // Kompass unten links über der Quellenangabe, damit die Bedienelemente oben frei bleiben
            m.uiSettings.compassGravity = Gravity.BOTTOM or Gravity.START
            m.uiSettings.setCompassMargins(px, 0, 0, px * 4)
            m.uiSettings.isRotateGesturesEnabled = true
            onMapReady(m)
        }
    }
}

/** Ersatzstil ohne Internet: nur Hintergrund; Schriften kommen, wenn zwischengespeichert, vom selben Server. */
private fun offlineStyle(dark: Boolean) = """{"version":8,"name":"offline",
    "glyphs":"https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf","sources":{},
    "layers":[{"id":"background","type":"background","paint":{"background-color":"${if (dark) "#1c2226" else "#eef0f2"}"}}]}"""

private fun addRouteLayers(style: Style, routeColor: Int, destColor: Int) {
    style.addSource(GeoJsonSource(ROUTE_SOURCE))
    style.addSource(GeoJsonSource(DEST_SOURCE))
    addBelowLocation(
        style,
        LineLayer("route-line", ROUTE_SOURCE).withProperties(
            PropertyFactory.lineColor(routeColor),
            PropertyFactory.lineWidth(7f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
    )
    addBelowLocation(
        style,
        CircleLayer("dest-point", DEST_SOURCE).withProperties(
            PropertyFactory.circleRadius(9f),
            PropertyFactory.circleColor(destColor),
            PropertyFactory.circleStrokeWidth(3f),
            PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
        )
    )
}

private fun drawRoute(style: Style, route: Route?, destination: Place?) {
    val routeFeatures = route?.points?.takeIf { it.size >= 2 }?.let { pts ->
        listOf(Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.lon, it.lat) })))
    }.orEmpty()
    style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(routeFeatures))
    val destFeatures = destination?.let { listOf(Feature.fromGeometry(Point.fromLngLat(it.location.lon, it.location.lat))) }.orEmpty()
    style.getSourceAs<GeoJsonSource>(DEST_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(destFeatures))
}

/**
 * Positionsanzeige von MapLibre ohne eigene Standortermittlung: die App übergibt jede Position selbst
 * (forceLocationUpdate). Nach 5 s ohne neue Position wird der Punkt grau dargestellt (veraltet).
 */
@SuppressLint("MissingPermission")   // keine eigene Standortabfrage durch MapLibre (useDefaultLocationEngine = false)
private fun activateLocation(context: Context, m: MapLibreMap, style: Style) {
    val options = LocationComponentOptions.builder(context)
        .enableStaleState(true)
        .staleStateTimeout(GpsSourceSelector.MAX_AGE_MS)
        .build()
    // Bei erneutem Stil-Laden (Hell/Dunkel) ist die Komponente schon aktiv und übernimmt den neuen Stil selbst
    m.locationComponent.activateLocationComponent(
        LocationComponentActivationOptions.builder(context, style)
            .useDefaultLocationEngine(false)
            .locationComponentOptions(options)
            .build()
    )
    m.locationComponent.isLocationComponentEnabled = true
}

@SuppressLint("MissingPermission")
private fun updateLocation(m: MapLibreMap, fix: PositionFix) {
    val lc = m.locationComponent
    if (!lc.isLocationComponentActivated) return
    lc.renderMode = if (fix.bearingDeg != null) RenderMode.GPS else RenderMode.NORMAL
    lc.forceLocationUpdate(
        Location(fix.source.name).apply {
            latitude = fix.latitude
            longitude = fix.longitude
            fix.altitudeM?.let { altitude = it }
            fix.speedMps?.let { speed = it.toFloat() }
            fix.bearingDeg?.let { bearing = it.toFloat() }
            fix.accuracyM?.let { accuracy = it }
            time = System.currentTimeMillis()
        }
    )
}

/** Heranzoomen, ohne das Folgen zu beenden (nur wenn die Karte weiter herausgezoomt ist). */
private fun zoomToStreetLevel(m: MapLibreMap) {
    val lc = m.locationComponent
    if (lc.isLocationComponentActivated && lc.cameraMode != CameraMode.NONE && m.cameraPosition.zoom < 14.0) {
        lc.zoomWhileTracking(15.5)
    }
}

@SuppressLint("MissingPermission")
private fun setCameraMode(m: MapLibreMap, follow: Boolean, rotate: Boolean) {
    val lc = m.locationComponent
    if (!lc.isLocationComponentActivated) return
    val mode = when {
        !follow -> CameraMode.NONE
        rotate -> CameraMode.TRACKING_GPS
        else -> CameraMode.TRACKING
    }
    // Beim Einschalten des Folgens gleich auf Straßenniveau: zoomWhileTracking würde während des Übergangs ignoriert
    val zoom = if (follow && m.cameraPosition.zoom < 14.0) 15.5 else null
    lc.setCameraMode(mode, 750L, zoom, null, null, null)
}

@Composable
private fun SearchPanel(vm: MainViewModel) {
    val results by vm.searchResults.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    Surface(shape = RoundedCornerShape(28.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Ziel suchen – Ort, Adresse …") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    when {
                        searching -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        query.isNotEmpty() -> IconButton(onClick = {
                            query = ""
                            vm.clearSearch()
                        }) { Icon(Icons.Filled.Close, contentDescription = "Suche leeren") }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedIndicatorColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                // Nominatim-Regeln: Suche erst beim Bestätigen, nicht bei jedem Tastendruck
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focus.clearFocus()
                    vm.search(query)
                }),
            )
            AnimatedVisibility(results.isNotEmpty()) {
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(results) { place ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(onClickLabel = "als Ziel wählen") {
                                    query = place.name
                                    vm.selectDestination(place)
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(place.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    place.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** Abbiegehinweis während der Navigation. */
@Composable
private fun InstructionCard(nav: NavigationState) {
    val progress = nav.progress
    val next = progress?.nextStep
    Surface(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when {
                    nav.arrived -> Icons.Filled.Flag
                    nav.route?.direct == true -> Icons.Filled.Flight
                    next != null -> maneuverIcon(Instructions.symbol(next))
                    else -> Icons.Filled.Navigation
                },
                contentDescription = null,
                modifier = Modifier.size(48.dp),
            )
            Column(Modifier.padding(start = 16.dp)) {
                when {
                    nav.arrived -> Text("Ziel erreicht", style = MaterialTheme.typography.headlineMedium)
                    nav.route?.direct == true && progress != null -> {
                        Text(Instructions.distance(progress.remainingDistanceM), style = MaterialTheme.typography.headlineMedium)
                        Text("Luftlinie · Kurs ${Instructions.course(courseOf(nav.route))}", style = MaterialTheme.typography.titleMedium)
                    }
                    next != null -> {
                        Text(Instructions.distance(progress.distanceToNextM), style = MaterialTheme.typography.headlineMedium)
                        Text(Instructions.text(next), style = MaterialTheme.typography.titleMedium)
                    }
                    else -> Text("Route wird verfolgt …", style = MaterialTheme.typography.titleMedium)
                }
                when {
                    nav.waitingForPosition -> Text("Warte auf aktuelle Position …", style = MaterialTheme.typography.bodySmall)
                    nav.rerouting -> Text("Route verlassen – neue Route wird berechnet …", style = MaterialTheme.typography.bodySmall)
                    nav.offRoute -> Text("Du bist abseits der Route", style = MaterialTheme.typography.bodySmall)
                }
                nav.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

private fun maneuverIcon(symbol: String): ImageVector = when (symbol) {
    "links" -> Icons.Filled.TurnLeft
    "leicht links" -> Icons.Filled.TurnSlightLeft
    "scharf links" -> Icons.Filled.TurnSharpLeft
    "rechts" -> Icons.Filled.TurnRight
    "leicht rechts" -> Icons.Filled.TurnSlightRight
    "scharf rechts" -> Icons.Filled.TurnSharpRight
    "wenden" -> Icons.Filled.UTurnLeft
    "kreisverkehr" -> Icons.Filled.RoundaboutRight
    "ziel" -> Icons.Filled.Flag
    else -> Icons.Filled.Straight
}

/** Zeigt jederzeit, woher die Position stammt. */
@Composable
private fun SourceChip(source: SourceState, mockActive: Boolean) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 3.dp) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (source.fresh) Icons.Filled.GpsFixed else Icons.Filled.GpsNotFixed,
                contentDescription = null,
                tint = if (source.fresh && !source.fallback) OkColor else WarnColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                buildString {
                    append(source.fix?.source?.let { if (it == FixSource.EXTERNAL) "Quelle: XC Tracer" else "Quelle: Smartphone-GPS" } ?: "Keine GPS-Quelle")
                    if (mockActive) append(" · Mock aktiv")
                },
                Modifier.padding(start = 8.dp),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun Banner(icon: ImageVector, text: String) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null)
            Text(text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun NoFixBanner(source: SourceState, connected: Boolean, onOpenDevices: () -> Unit, airspaceWarnings: Boolean) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
        Column(Modifier.padding(12.dp)) {
            Text(source.message, style = MaterialTheme.typography.titleSmall)
            Text(
                if (source.fix != null) "Die Karte zeigt die zuletzt bekannte Position (grau). Sie wird nicht als aktuelle Messung verwendet."
                else "Sobald ein GPS-Fix vorliegt, erscheint deine Position.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (airspaceWarnings) {
                Text("Luftraumwarnungen sind ohne aktuelle Position ausgesetzt.", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            }
            if (!connected) {
                Text(
                    "XC Tracer verbinden",
                    Modifier.clickable(onClick = onOpenDevices).padding(top = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** Untere Leiste: Live-Werte und – sobald ein Ziel gewählt ist – Route, Fahrzeit und Start/Ende der Navigation. */
@Composable
private fun BottomPanel(vm: MainViewModel, source: SourceState, nav: NavigationState, profile: TravelProfile, online: Boolean) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveValues(source)
            val destination = nav.destination ?: return@Column
            HorizontalDivider()
            when {
                nav.arrived -> {
                    Text("Du hast „${destination.name}“ erreicht.", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = vm::stopNavigation, modifier = Modifier.fillMaxWidth()) { Text("Navigation beenden") }
                }
                nav.navigating -> {
                    nav.progress?.let { if (nav.route?.direct == true) DirectFacts(nav.route, source) else RouteFacts(it.remainingDistanceM, it.remainingDurationS) }
                    OutlinedButton(onClick = vm::stopNavigation, modifier = Modifier.fillMaxWidth()) { Text("Navigation beenden") }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Place, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(destination.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(destination.description, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = vm::stopNavigation) { Icon(Icons.Filled.Close, contentDescription = "Ziel verwerfen") }
                    }
                    ProfileSelector(profile, vm::setTravelProfile)
                    when {
                        nav.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Route wird berechnet …", Modifier.padding(start = 12.dp))
                        }
                        nav.route != null -> if (nav.route.direct) DirectFacts(nav.route, source) else RouteFacts(nav.route.distanceM, nav.route.durationS)
                    }
                    nav.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (nav.route == null && !nav.loading) {
                            FilledTonalButton(onClick = vm::calculateRoute, enabled = online || profile == TravelProfile.DIRECT, modifier = Modifier.weight(1f)) { Text("Route berechnen") }
                        }
                        Button(onClick = vm::startNavigation, enabled = nav.route != null, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Navigation starten", Modifier.padding(start = 8.dp))
                        }
                    }
                    Text(
                        if (profile == TravelProfile.DIRECT) "Gerade Linie – ohne Rücksicht auf Lufträume, Gelände und Wind. Eingezeichnete Lufträume beachten."
                        else "Straßen- und Wegnavigation – nicht für die Luftfahrt geeignet.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveValues(source: SourceState) {
    val fix = source.fix
    val dim = if (source.fresh) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        LiveValue("km/h", fix?.speedMps?.let { (it * 3.6).roundToInt().toString() } ?: "–", dim)
        LiveValue("Höhe m", fix?.altitudeM?.roundToInt()?.toString() ?: "–", dim)
        LiveValue("Genauigkeit", fix?.accuracyM?.let { "±${it.roundToInt()} m" } ?: "–", dim)
        LiveValue("Richtung", fix?.bearingDeg?.let { "${it.roundToInt()}°" } ?: "–", dim)
    }
}

@Composable
private fun LiveValue(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RouteFacts(distanceM: Double, durationS: Double) {
    val eta = LocalTime.now().plusSeconds(durationS.roundToInt().toLong()).format(DateTimeFormatter.ofPattern("HH:mm"))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        LiveValue("Entfernung", Instructions.distance(distanceM), MaterialTheme.colorScheme.onSurface)
        LiveValue("Restzeit", Instructions.duration(durationS), MaterialTheme.colorScheme.onSurface)
        LiveValue("Ankunft", eta, MaterialTheme.colorScheme.onSurface)
    }
}

/** Luftlinie: Entfernung, Kurs und – nur in Bewegung – Restzeit nach der aktuellen Geschwindigkeit. */
@Composable
private fun DirectFacts(route: Route, source: SourceState) {
    val color = MaterialTheme.colorScheme.onSurface
    val speed = source.usable?.speedMps?.toDouble()?.takeIf { it > 1.5 }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        LiveValue("Entfernung", Instructions.distance(route.distanceM), color)
        LiveValue("Kurs", Instructions.course(courseOf(route)), color)
        LiveValue("Restzeit", speed?.let { Instructions.duration(route.distanceM / it) } ?: "–", color)
    }
}

private fun courseOf(route: Route) = Geo.bearingDeg(route.points.first(), route.points.last())

/** Farbskala der Höhenkarte – dieselben Stufen wie auf der Karte. */
@Composable
private fun HeightLegend(modifier: Modifier) {
    val max = HEIGHT_STOPS.last().first.toFloat()
    val brush = Brush.horizontalGradient(*HEIGHT_STOPS.map { (m, c) -> m / max to Color(android.graphics.Color.parseColor(c)) }.toTypedArray())
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 3.dp) {
        Column(Modifier.width(210.dp).padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text("Höhe über Meer", style = MaterialTheme.typography.labelMedium)
            Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(brush))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("0", "1000", "2000", "3000", "4000 m").forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileSelector(profile: TravelProfile, onSelect: (TravelProfile) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        TravelProfile.entries.forEachIndexed { i, p ->
            SegmentedButton(
                selected = profile == p,
                onClick = { onSelect(p) },
                shape = SegmentedButtonDefaults.itemShape(i, TravelProfile.entries.size),
                icon = {},   // ohne Häkchen: vier Optionen passen sonst nicht in eine Zeile
            ) { Text(p.label, maxLines = 1) }
        }
    }
}
