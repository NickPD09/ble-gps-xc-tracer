package at.htlybbs.blegps.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.htlybbs.blegps.model.ConnectionState

private const val STEPS = 6

/** Einrichtungsassistent für neue Nutzer. Jeder Schritt sagt, was gerade passiert und was zu tun ist. */
@Composable
fun OnboardingScreen(vm: MainViewModel, onFinish: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = step > 0) { step-- }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(progress = { (step + 1f) / STEPS }, modifier = Modifier.weight(1f))
                Text("${step + 1}/$STEPS", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = onFinish) { Text("Überspringen") }
            }
            AnimatedContent(step, label = "schritt", transitionSpec = { fadeIn() togetherWith fadeOut() }, modifier = Modifier.weight(1f)) { s ->
                when (s) {
                    0 -> WelcomeStep()
                    1 -> PermissionStep(vm)
                    2 -> ConnectStep(vm)
                    3 -> FixStep(vm)
                    4 -> MockStep(vm)
                    else -> DoneStep()
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (step > 0) OutlinedButton(onClick = { step-- }, modifier = Modifier.weight(1f)) { Text("Zurück") }
                Button(
                    onClick = { if (step < STEPS - 1) step++ else onFinish() },
                    modifier = Modifier.weight(1f),
                ) { Text(if (step < STEPS - 1) "Weiter" else "Zur Karte") }
            }
        }
    }
}

@Composable
private fun StepPage(icon: ImageVector, title: String, text: String, content: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.size(8.dp))
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

@Composable
private fun WelcomeStep() = StepPage(
    Icons.Filled.WavingHand,
    "Willkommen",
    "Diese App verbindet sich per Bluetooth mit deinem XC Tracer Mini IV GPS und zeigt seine Position auf der Karte. " +
        "Auf Wunsch stellt sie den Standort auch anderen Apps wie Google Maps bereit.\n\nDie Einrichtung dauert etwa zwei Minuten.",
)

@Composable
private fun PermissionStep(vm: MainViewModel) {
    val setup by vm.setup.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refreshSetup() }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.refreshSetup() }
    StepPage(
        Icons.Filled.Security,
        "Berechtigungen",
        "Für die Verbindung braucht die App „Geräte in der Nähe“, für die Karte den Standort und für den " +
            "Hintergrundbetrieb Benachrichtigungen.",
    ) {
        Step("Berechtigungen erteilt", setup.missingPermissions.isEmpty(),
            if (setup.missingPermissions.isEmpty()) "Alles erlaubt."
            else "Fehlt: " + setup.missingPermissions.map(::permissionLabel).distinct().joinToString()) {
            if (setup.missingPermissions.isNotEmpty()) {
                Button(onClick = { launcher.launch(REQUIRED_PERMISSIONS.toTypedArray()) }) { Text("Berechtigungen erteilen") }
            }
        }
        Step("Bluetooth eingeschaltet", setup.bluetoothEnabled, if (setup.bluetoothEnabled) "Bluetooth ist an." else "Bluetooth ist aus.") {
            if (!setup.bluetoothEnabled) {
                Button(onClick = {
                    val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                    if (allowed) enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    else openSettings(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }) { Text("Bluetooth einschalten") }
            }
        }
        Step("Standort eingeschaltet", setup.locationEnabled, if (setup.locationEnabled) "Standort ist an." else "Standort ist aus.") {
            if (!setup.locationEnabled) {
                Button(onClick = { openSettings(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) { Text("Standort einschalten") }
            }
        }
    }
}

@Composable
private fun ConnectStep(vm: MainViewModel) {
    val provider by vm.provider.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scanning by vm.scanner.scanning.collectAsStateWithLifecycle()
    // Suche automatisch starten, sobald der Schritt erscheint (nur wenn noch keine Verbindung läuft)
    DisposableEffect(Unit) {
        if (!provider.running && !scanning) vm.startScan()
        onDispose { vm.stopScan() }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Spacer(Modifier.size(8.dp))
                Icon(Icons.Filled.Bluetooth, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                Text("XC Tracer verbinden", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                Text(
                    "Tracer einschalten und in die Nähe legen. Dann in der Liste auf „Verbinden“ tippen.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (provider.running) StatusBadge(friendlyStatus(provider, true))
            }
        }
        deviceScanItems(vm, provider, settings)
    }
}

@Composable
private fun FixStep(vm: MainViewModel) {
    val provider by vm.provider.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    StepPage(
        Icons.Filled.GpsFixed,
        "GPS-Signal",
        "Der XC Tracer braucht freie Sicht zum Himmel. Beim ersten Einschalten kann der GPS-Fix einige Minuten dauern.",
    ) {
        StatusBadge(friendlyStatus(provider, settings.deviceAddress != null))
        if (provider.connection == ConnectionState.Receiving && provider.fixValid) {
            provider.lastPosition?.let {
                Text(
                    "Position: ${formatNumber(it.latitude, 5)}°, ${formatNumber(it.longitude, 5)}°",
                    style = MaterialTheme.typography.bodyLarge,
                    color = OkColor,
                )
            }
        }
    }
}

@Composable
private fun MockStep(vm: MainViewModel) {
    val setup by vm.setup.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    StepPage(
        Icons.Filled.ShareLocation,
        "Standort für andere Apps (optional)",
        "Soll z. B. Google Maps die Position des XC Tracer verwenden, muss diese App als „App für simulierte " +
            "Standorte“ ausgewählt sein. Für die Karte in dieser App ist das nicht nötig – du kannst den Schritt überspringen.",
    ) {
        Step("Entwickleroptionen aktiv", setup.developerOptionsEnabled,
            "Einstellungen → Telefoninfo → 7× auf „Build-Nummer“ tippen.") {
            OutlinedButton(onClick = { openSettings(context, Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }) { Text("Telefoninfo") }
        }
        Step("App als Mock-App ausgewählt", setup.mockAppSelected,
            "Entwickleroptionen → „App für simulierte Standorte auswählen“ → „BLE GPS Provider“.") {
            OutlinedButton(onClick = { openSettings(context, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }) {
                Text("Entwickleroptionen")
            }
        }
        SwitchRow("Simulierten Standort bereitstellen", settings.mockEnabled, vm::setMockEnabled)
    }
}

@Composable
private fun DoneStep() = StepPage(
    Icons.Filled.Map,
    "Fertig!",
    "Auf der Karte siehst du jetzt deine Position. Tippe oben auf die Suche oder lange auf die Karte, um ein Ziel " +
        "zu wählen, und starte die Navigation.\n\nHinweis: Die Navigation ist für Straßen und Wege gedacht, nicht für die Luftfahrt.",
)
