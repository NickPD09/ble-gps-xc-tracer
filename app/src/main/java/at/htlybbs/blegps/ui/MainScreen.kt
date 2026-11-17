package at.htlybbs.blegps.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.htlybbs.blegps.model.MockStatus
import at.htlybbs.blegps.model.ProviderState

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
    val airspaceAlerts by vm.airspaceAlerts.collectAsStateWithLifecycle()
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

    Scaffold(
        topBar = {
            // Nur einfügen, wenn etwas zu zeigen ist: eine leere Kopfzeile würde dem Inhalt den Abstand zur
            // Statusleiste nehmen (Scaffold rechnet dann mit der Kopfzeilenhöhe 0)
            val airspaceBar = airspaceAlerts.isNotEmpty() && tab != Tab.MAP
            val mockBar = provider.mockActive && tab != Tab.MAP
            if (airspaceBar || mockBar) {
                Column {
                    // Luftraumwarnung in jedem Bereich sichtbar (auf der Karte groß im Kartenbereich)
                    if (airspaceBar) AirspaceBanner(airspaceAlerts, compact = true, modifier = Modifier.statusBarsPadding())
                    // Auf der Karte zeigt ein eigener Hinweis den simulierten Standort an
                    if (mockBar) MockBanner(provider, statusBarPadding = !airspaceBar)
                }
            }
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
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
fun MockBanner(provider: ProviderState, modifier: Modifier = Modifier, statusBarPadding: Boolean = true) {
    Surface(
        modifier,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (statusBarPadding) Modifier.statusBarsPadding() else Modifier)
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
