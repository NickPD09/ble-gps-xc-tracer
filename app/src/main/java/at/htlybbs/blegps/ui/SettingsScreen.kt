package at.htlybbs.blegps.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.htlybbs.blegps.data.GpsSourceMode
import at.htlybbs.blegps.data.MapStyle
import at.htlybbs.blegps.data.ThemeMode
import at.htlybbs.blegps.model.MockStatus
import at.htlybbs.blegps.navigation.NominatimSearch
import at.htlybbs.blegps.navigation.OsrmRouter

/** Einstellungen: aufklappbare Bereiche (GPS-Quelle, Mock Location, Berechtigungen, Karte, Design, Einrichtungshilfe). */
@Composable
fun SettingsScreen(vm: MainViewModel, onRestartOnboarding: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val setup by vm.setup.collectAsStateWithLifecycle()
    val provider by vm.provider.collectAsStateWithLifecycle()
    val blockedByMock by vm.phoneBlockedByMock.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        var query by rememberSaveable { mutableStateOf("") }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Einstellungen durchsuchen") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Suche leeren") }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
        )
        // Stichwörter je Bereich: Titel plus die Begriffe, die erst im aufgeklappten Bereich stehen
        val showSource = matchesSearch(query, "GPS-Quelle für Karte und Navigation XC Tracer Smartphone Handy automatisch extern")
        val showMock = matchesSearch(query, "Mock Location und Entwickleroptionen Entwicklerfunktionen simulierter Standort Google Maps Fused Build-Nummer Telefoninfo")
        val showPermissions = matchesSearch(query, "Berechtigungen Bluetooth Standort Benachrichtigungen Akku-Optimierung erlauben")
        val showMap = matchesSearch(query, "Karte Kartenstil Gelände Höhen geneigte Ansicht Bewegungsrichtung drehen Norden " + MapStyle.entries.joinToString(" ") { it.label })
        val showDesign = matchesSearch(query, "Design Farben Theme " + ThemeMode.entries.joinToString(" ") { it.label })
        val showHelp = matchesSearch(query, "Einrichtungshilfe Einrichtungsassistent Assistent Verbindung GPS-Test")
        val showNote = matchesSearch(query, "Wichtiger Hinweis Navigation Luft Gleitschirm Segelflug")
        if (!(showSource || showMock || showPermissions || showMap || showDesign || showHelp || showNote)) {
            Text("Keine Einstellung zu „${query.trim()}“ gefunden.", style = MaterialTheme.typography.bodyMedium)
        }

        if (showSource) ExpandableCard("GPS-Quelle für Karte und Navigation", settings.sourceMode.label) {
            GpsSourceMode.entries.forEach { mode ->
                ChoiceRow(
                    label = mode.label,
                    description = when (mode) {
                        GpsSourceMode.AUTO -> "XC Tracer bevorzugt, sonst Smartphone-GPS"
                        GpsSourceMode.EXTERNAL -> "Nur Positionen vom XC Tracer"
                        GpsSourceMode.PHONE -> "Nur das GPS des Smartphones"
                    },
                    selected = settings.sourceMode == mode,
                    onSelect = { vm.setSourceMode(mode) },
                )
            }
            if (blockedByMock) {
                Text(
                    "Solange Mock Location aktiv ist, liefert Android statt des Smartphone-GPS die Position dieser App – " +
                        "der Smartphone-Fallback ist dann nicht verfügbar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarnColor,
                )
            }
        }

        val mockLabel = when {
            provider.running -> provider.mockStatus.label
            settings.mockEnabled -> "Bereit – startet beim Verbinden"
            else -> MockStatus.OFF.label
        }
        if (showMock) MockLocationSection(vm, settings.mockEnabled, settings.fusedEnabled, setup, mockLabel, provider.mockMessage, context)

        if (showPermissions) PermissionSection(vm, setup, context)

        if (showMap) ExpandableCard("Karte", settings.mapStyle.label) {
            MapStyle.entries.forEach { style ->
                ChoiceRow(style.label, null, settings.mapStyle == style) { vm.setMapStyle(style) }
            }
            SwitchRow("Karte in Bewegungsrichtung drehen", settings.mapRotate, vm::setMapRotate, "Sonst ist Norden immer oben.")
            SwitchRow(
                "Gelände anzeigen",
                settings.showTerrain,
                vm::setShowTerrain,
                "Höhen in Farben (Tal grün, Gebirge braun, Gipfel weiß) und Schattierung",
            )
            SwitchRow(
                "Geneigte Ansicht",
                settings.tiltView,
                vm::setTiltView,
                "Schräger Blick auf die Karte. Echtes 3D-Gelände kann die Kartenbibliothek auf Android nicht darstellen.",
            )
            Text(
                "Kartendaten: OpenFreeMap, © OpenMapTiles, © OpenStreetMap-Mitwirkende. $TERRAIN_ATTRIBUTION. " +
                    "${NominatimSearch.ATTRIBUTION}. ${OsrmRouter.ATTRIBUTION}. Karte, Suche und Routen benötigen Internet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (showDesign) ExpandableCard("Design", settings.themeMode.label) {
            ThemeSelector(settings.themeMode, vm::setThemeMode)
        }

        if (showHelp) ExpandableCard("Einrichtungshilfe", "Assistent für Berechtigungen, Verbindung und GPS-Test") {
            Text("Der Assistent führt Schritt für Schritt durch Berechtigungen, Verbindung und GPS-Test.", style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onRestartOnboarding) { Text("Einrichtungsassistent starten") }
        }

        if (showNote) SectionCard("Wichtiger Hinweis") {
            Text(
                "Die Navigation nutzt Straßen-, Rad- und Fußwegrouting (OpenStreetMap). Sie ist nicht für die Navigation " +
                    "in der Luft geeignet (Gleitschirm, Segelflug) und ersetzt keine zugelassene Luftfahrtnavigation.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun MockLocationSection(
    vm: MainViewModel,
    enabled: Boolean,
    fusedEnabled: Boolean,
    setup: SetupStatus,
    status: String,
    message: String?,
    context: Context,
) {
    ExpandableCard("Mock Location und Entwickleroptionen", status) {
        Text(
            "Stellt die Position des XC Tracer als Android-Standort bereit, z. B. für Google Maps. " +
                "Für die Karte in dieser App ist das nicht nötig.",
            style = MaterialTheme.typography.bodyMedium,
        )
        SwitchRow("Simulierten Standort bereitstellen", enabled, vm::setMockEnabled, if (enabled) status else null)
        message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Step("Entwickleroptionen aktivieren", setup.developerOptionsEnabled,
            "Einstellungen → Telefoninfo → 7× auf „Build-Nummer“ tippen (je nach Hersteller unter „Softwareinformationen“).") {
            OutlinedButton(onClick = { openSettings(context, Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }) { Text("Telefoninfo") }
        }
        Step("Diese App als Mock-App auswählen", setup.mockAppSelected,
            "Entwickleroptionen → „App für simulierte Standorte auswählen“ → „BLE GPS Provider“.") {
            OutlinedButton(onClick = { openSettings(context, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }) {
                Text("Entwickleroptionen")
            }
        }
        Text(
            "Test: Google Maps öffnen – der blaue Punkt folgt dem XC Tracer. Zum Nachweis den Tracer bewegen, " +
                "während das Handy liegen bleibt. Wie andere Apps simulierte Standorte behandeln, kann nicht garantiert werden.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SwitchRow(
            "Fused Location Provider zusätzlich mocken",
            fusedEnabled,
            vm::setFusedEnabled,
            if (setup.playServicesAvailable) "Empfohlen für Google Maps" else "Google-Play-Dienste nicht verfügbar",
        )
    }
}

@Composable
private fun PermissionSection(vm: MainViewModel, setup: SetupStatus, context: Context) {
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refreshSetup() }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.refreshSetup() }
    val ok = setup.missingPermissions.isEmpty() && setup.bluetoothEnabled && setup.locationEnabled
    ExpandableCard("Berechtigungen", if (ok) "Alles erlaubt und eingeschaltet" else "Etwas fehlt – antippen") {
        Step(
            "App-Berechtigungen",
            setup.missingPermissions.isEmpty(),
            if (setup.missingPermissions.isEmpty()) "Bluetooth, Standort und Benachrichtigungen sind erlaubt."
            else "Fehlt: " + setup.missingPermissions.map(::permissionLabel).distinct().joinToString(),
        ) {
            if (setup.missingPermissions.isNotEmpty()) {
                Button(onClick = { permissionLauncher.launch(REQUIRED_PERMISSIONS.toTypedArray()) }) { Text("Erlauben") }
            }
            // Nach zweimaligem Ablehnen fragt Android nicht mehr nach – dann nur noch über die App-Einstellungen
            TextButton(onClick = {
                openSettings(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }) { Text("App-Einstellungen") }
        }
        Step("Bluetooth und Standort eingeschaltet", setup.bluetoothEnabled && setup.locationEnabled,
            "Bluetooth: ${onOff(setup.bluetoothEnabled)} · Standort: ${onOff(setup.locationEnabled)}") {
            if (!setup.bluetoothEnabled) {
                Button(onClick = {
                    val allowed = Manifest.permission.BLUETOOTH_CONNECT !in setup.missingPermissions   // bis Android 11 nie fehlend
                    if (allowed) enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    else openSettings(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }) { Text("Bluetooth an") }
            }
            if (!setup.locationEnabled) {
                Button(onClick = { openSettings(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) { Text("Standort an") }
            }
        }
        Step("Akku-Optimierung aus (empfohlen)", setup.ignoringBatteryOptimizations,
            "Sonst kann Android die Verbindung im Hintergrund beenden.") {
            if (!setup.ignoringBatteryOptimizations) {
                OutlinedButton(onClick = { openSettings(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) {
                    Text("Akku-Einstellungen")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSelector(mode: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ThemeMode.entries.forEachIndexed { i, m ->
            SegmentedButton(
                selected = mode == m,
                onClick = { onSelect(m) },
                shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
            ) { Text(m.label) }
        }
    }
}

@Composable
private fun ChoiceRow(label: String, description: String?, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Ein Einrichtungsschritt mit Häkchen (erledigt) bzw. leerem Kreis (offen) und passenden Aktionen. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Step(title: String, done: Boolean, text: String, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Icon(
            if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = if (done) "erledigt" else "offen",
            tint = if (done) OkColor else WarnColor,
        )
        Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
    }
}

private fun onOff(on: Boolean) = if (on) "an" else "aus"

/** Suche in den Einstellungen: Jedes Suchwort muss in den Stichwörtern des Bereichs vorkommen; leere Suche zeigt alles. */
internal fun matchesSearch(query: String, keywords: String): Boolean =
    query.trim().split(Regex("\\s+")).all { keywords.contains(it, ignoreCase = true) }

/** Einstellungsseiten fehlen bei manchen Herstellern; dann die allgemeinen Einstellungen öffnen. */
fun openSettings(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}
