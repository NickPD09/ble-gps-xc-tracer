package at.htlybbs.blegps.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.htlybbs.blegps.data.GpsSourceMode
import at.htlybbs.blegps.model.MockStatus
import at.htlybbs.blegps.model.ProviderState
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority

enum class Tab(val label: String, val icon: ImageVector) {
    MAP("Karte", Icons.Filled.Map),
    DEVICES("Geräte", Icons.Filled.Bluetooth),
    GPS("GPS-Daten", Icons.Filled.Speed),
    SETTINGS("Einstellungen", Icons.Filled.Settings),
}

/** Einstieg der Oberfläche: beim ersten Start der Einrichtungsassistent, danach vier Bereiche mit Bottom-Navigation. */
@Composable
fun MainScreen(vm: MainViewModel) {
    val provider by vm.provider.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.MAP) }
    val snackbar = remember { SnackbarHostState() }

    // Bei jeder Rückkehr in die App neu prüfen, z. B. nach den Entwickleroptionen oder den Berechtigungen
    LifecycleResumeEffect(Unit) {
        vm.refreshSetup()
        vm.autoConnectOnce()
        vm.setUiVisible(true)
        onPauseOrDispose { vm.setUiVisible(false) }
    }
    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        vm.consumeMessage()
        snackbar.showSnackbar(text)
    }

    if (!settings.onboardingDone) {
        Box(Modifier.fillMaxSize()) {
            OnboardingScreen(vm, onFinish = {
                vm.setOnboardingDone(true)
                tab = Tab.MAP
            })
            // Meldungen (z. B. „Bluetooth ist ausgeschaltet“) auch im Assistenten zeigen
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp))
        }
        return
    }

    PhoneGpsPrompt(vm, settings.sourceMode)

    Scaffold(
        topBar = {
            // Nur einfügen, wenn etwas zu zeigen ist: eine leere Kopfzeile würde dem Inhalt den Abstand zur
            // Statusleiste nehmen (Scaffold rechnet dann mit der Kopfzeilenhöhe 0)
            // Auf der Karte zeigt ein eigener Hinweis den simulierten Standort an
            if (provider.mockActive && tab != Tab.MAP) MockBanner(provider)
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        // Einzeilig und ohne Zeichenabstand: „Einstellungen“ brach auf 360 dp breiten Handys um
                        label = { Text(t.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, letterSpacing = 0.sp) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            // Bewusst ohne Überblendung: die Karte ist eine OpenGL-Fläche, die sich nicht sauber ausblenden lässt
            when (tab) {
                Tab.MAP -> MapScreen(vm, onOpenDevices = { tab = Tab.DEVICES })
                Tab.DEVICES -> DevicesScreen(vm)
                Tab.GPS -> GpsDataScreen(vm)
                Tab.SETTINGS -> SettingsScreen(vm, onRestartOnboarding = { vm.setOnboardingDone(false) })
            }
        }
    }
}

/** Unübersehbarer Hinweis, solange Android simulierte Standorte dieser App verwendet. */
@Composable
fun MockBanner(provider: ProviderState, modifier: Modifier = Modifier) {
    Surface(
        modifier,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.WarningAmber, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                if (provider.mockStatus == MockStatus.UPDATING) "Simulierter Standort aktiv – Android nutzt die Position des XC Tracer"
                else "Simulierter Standort aktiv – derzeit keine aktuelle Position vom Gerät",
                Modifier.padding(start = 10.dp),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/**
 * Smartphone-GPS (Quelle „Automatisch“ oder „Smartphone“): Fehlt die Standortberechtigung, fragt Android nach
 * („Während der Nutzung der App“); ist der Standort am Handy aus, bietet der Systemdialog das Einschalten an.
 * Nur einmal je App-Start bzw. Quellenwechsel – wer ablehnt, wird nicht ständig erneut gefragt.
 */
@Composable
private fun PhoneGpsPrompt(vm: MainViewModel, mode: GpsSourceMode) {
    val context = LocalContext.current
    var askedFor by rememberSaveable { mutableStateOf<GpsSourceMode?>(null) }
    val enableLocation = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.refreshSetup() }

    fun askLocationOn() {
        if (context.getSystemService(LocationManager::class.java).isLocationEnabled) return
        val request = LocationSettingsRequest.Builder()
            .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000).build())
            .build()
        LocationServices.getSettingsClient(context).checkLocationSettings(request).addOnFailureListener { e ->
            if (e is ResolvableApiException) {
                enableLocation.launch(IntentSenderRequest.Builder(e.resolution).build())
            } else {
                // Ohne Google-Play-Dienste (z. B. Huawei) gibt es den Dialog nicht: direkt zur Standort-Einstellung
                vm.showMessage("Standort ist ausgeschaltet – bitte einschalten, damit das Smartphone-GPS funktioniert")
                openSettings(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        vm.refreshSetup()
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) askLocationOn()
    }

    LaunchedEffect(mode) {
        if (mode == GpsSourceMode.EXTERNAL) askedFor = null
        if (mode == GpsSourceMode.EXTERNAL || askedFor == mode) return@LaunchedEffect
        askedFor = mode   // gespeichert: Drehen des Bildschirms fragt nicht erneut
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine) askLocationOn()
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
}
