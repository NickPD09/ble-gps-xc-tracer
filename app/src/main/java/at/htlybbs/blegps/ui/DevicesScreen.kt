package at.htlybbs.blegps.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.htlybbs.blegps.data.AppSettings
import at.htlybbs.blegps.model.BleDevice
import at.htlybbs.blegps.model.ConnectionState
import at.htlybbs.blegps.model.ProviderState

/** Geräte: Verbindungsstatus, Verbinden/Trennen und Gerätesuche. */
@Composable
fun DevicesScreen(vm: MainViewModel) {
    val provider by vm.provider.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Scan beenden, sobald der Bereich verlassen wird (Akku)
    DisposableEffect(Unit) { onDispose { vm.stopScan() } }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ConnectionCard(vm, provider, settings) }
        deviceScanItems(vm, provider, settings)
    }
}

@Composable
private fun ConnectionCard(vm: MainViewModel, provider: ProviderState, settings: AppSettings) {
    SectionCard(settings.deviceName ?: if (settings.deviceAddress != null) "Unbenanntes Gerät" else "Mein GPS-Gerät") {
        StatusBadge(friendlyStatus(provider, settings.deviceAddress != null))
        if (provider.running && provider.connection != ConnectionState.Disconnected) {
            Text(
                "Automatische Wiederverbindung ist aktiv – bei einem Abbruch verbindet sich die App selbstständig neu.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (provider.running) {
                OutlinedButton(onClick = vm::disconnect) {
                    Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Trennen", Modifier.padding(start = 8.dp))
                }
            } else {
                Button(onClick = vm::connect, enabled = settings.deviceAddress != null) { Text("Verbinden") }
            }
        }
        SwitchRow("Beim App-Start automatisch verbinden", settings.autoConnect, vm::setAutoConnect)
    }
}

/** Gerätesuche als Listeneinträge; wird auch im Einrichtungsassistenten verwendet. */
fun LazyListScope.deviceScanItems(vm: MainViewModel, provider: ProviderState, settings: AppSettings) {
    item { ScanHeader(vm) }
    item { ScanDeviceList(vm, provider, settings) }
}

@Composable
private fun ScanHeader(vm: MainViewModel) {
    val devices by vm.scanner.devices.collectAsStateWithLifecycle()
    val scanning by vm.scanner.scanning.collectAsStateWithLifecycle()
    val error by vm.scanner.error.collectAsStateWithLifecycle()
    val tracerFound = devices.any { it.looksLikeXcTracer }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            onClick = { if (scanning) vm.stopScan() else vm.startScan() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(if (scanning) Icons.AutoMirrored.Filled.BluetoothSearching else Icons.Filled.Search, contentDescription = null)
            Text(if (scanning) "Suche stoppen" else "Nach GPS-Geräten suchen", Modifier.padding(start = 8.dp))
        }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(
            when {
                scanning && tracerFound -> "XC Tracer gefunden"
                scanning -> "Suche nach GPS-Geräten … (${devices.size} gefunden)"
                devices.isNotEmpty() -> "${devices.size} Geräte gefunden"
                else -> "XC Tracer einschalten und auf „Suchen“ tippen. Er heißt ab Werk „XC-Tracer“ bzw. „XCT“."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (tracerFound) OkColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun ScanDeviceList(vm: MainViewModel, provider: ProviderState, settings: AppSettings) {
    val devices by vm.scanner.devices.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        devices.forEach { device ->
            DeviceCard(
                device = device,
                selected = device.address == settings.deviceAddress,
                connected = provider.running && provider.deviceAddress == device.address,
                onConnect = {
                    vm.selectDevice(device)
                    vm.connect()
                },
            )
        }
    }
}

@Composable
private fun DeviceCard(device: BleDevice, selected: Boolean, connected: Boolean, onConnect: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClickLabel = "verbinden", onClick = onConnect),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(device.name ?: "Unbekanntes Gerät", style = MaterialTheme.typography.titleMedium)
                if (device.looksLikeXcTracer) {
                    Text("XC Tracer", color = OkColor, style = MaterialTheme.typography.labelLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.SignalCellularAlt, contentDescription = null, modifier = Modifier.size(14.dp))
                    Text(
                        "${signalText(device.rssi)} · ${device.address}",
                        Modifier.padding(start = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (connected) {
                Icon(Icons.Filled.CheckCircle, contentDescription = "verbunden", tint = OkColor)
            } else {
                Button(onClick = onConnect) { Text("Verbinden") }
            }
        }
    }
}

private fun signalText(rssi: Int) = when {
    rssi >= -60 -> "Signal sehr gut"
    rssi >= -75 -> "Signal gut"
    rssi >= -90 -> "Signal schwach"
    else -> "Signal sehr schwach"
}
