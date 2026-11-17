package at.htlybbs.blegps.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.htlybbs.blegps.data.AppSettings
import at.htlybbs.blegps.location.FixSource
import at.htlybbs.blegps.location.SourceState
import at.htlybbs.blegps.model.GattServiceInfo
import at.htlybbs.blegps.model.MockStatus
import at.htlybbs.blegps.model.ProviderState
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

/** GPS-Daten: verständliches Live-Dashboard oben, technische Details im aufklappbaren Expertenbereich. */
@Composable
fun GpsDataScreen(vm: MainViewModel) {
    val provider by vm.provider.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val source by vm.source.collectAsStateWithLifecycle()
    val now = rememberElapsedRealtime()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SourceCard(provider, settings, source, now) }
        item { Dashboard(source) }
        item { PositionCard(provider, source) }
        item { MockCard(provider, settings, now) }
        item { ExpertSection(vm, provider, settings) }
    }
}

@Composable
private fun SourceCard(provider: ProviderState, settings: AppSettings, source: SourceState, now: Long) {
    SectionCard("Status") {
        StatusBadge(friendlyStatus(provider, settings.deviceAddress != null))
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            AssistChip(
                onClick = {},
                label = { Text(source.fix?.source?.label ?: "Keine GPS-Quelle") },
                leadingIcon = { Icon(Icons.Filled.GpsFixed, contentDescription = null, tint = if (source.fresh) OkColor else WarnColor) },
            )
            Text(
                source.message,
                Modifier.padding(start = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = if (source.fallback || !source.fresh) WarnColor else MaterialTheme.colorScheme.onSurface,
            )
        }
        InfoRow("Letzte GPS-Aktualisierung", ago(now, source.fix?.receivedAtMs))
    }
}

@Composable
private fun Dashboard(source: SourceState) {
    val fix = source.fix
    val dim = !source.fresh
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTile("Geschwindigkeit", fix?.speedMps?.let { (it * 3.6).roundToInt().toString() } ?: "–", "km/h", Icons.Filled.Speed, Modifier.weight(1f), dim)
            MetricTile("Höhe", fix?.altitudeM?.roundToInt()?.toString() ?: "–", "m", Icons.Filled.Height, Modifier.weight(1f), dim)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTile("Genauigkeit", fix?.accuracyM?.let { "±${it.roundToInt()}" } ?: "–", "m", Icons.Filled.TrackChanges, Modifier.weight(1f), dim)
            MetricTile("Satelliten", fix?.satellites?.toString() ?: "–", "", Icons.Filled.SatelliteAlt, Modifier.weight(1f), dim)
        }
        if (fix?.source == FixSource.EXTERNAL && fix.satellites == null) {
            Text(
                "Satellitenanzahl: Das Format \$XCTRC enthält keine Satelliten und keinen HDOP. Die Genauigkeit ist dann ein Schätzwert.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PositionCard(provider: ProviderState, source: SourceState) {
    SectionCard("Position") {
        val fix = source.fix
        InfoRow("GPS-Fix", if (source.fresh) "gültig" else "kein aktueller Fix", if (source.fresh) OkColor else WarnColor)
        InfoRow("Breitengrad", fix?.let { formatNumber(it.latitude, 6) + "°" } ?: "–")
        InfoRow("Längengrad", fix?.let { formatNumber(it.longitude, 6) + "°" } ?: "–")
        InfoRow("Bewegungsrichtung", fix?.bearingDeg?.let { "${it.roundToInt()}° " + compass(it) } ?: "–")
        val p = provider.lastPosition
        if (fix?.source == FixSource.EXTERNAL && p != null) {
            p.utcTime?.let { InfoRow("GPS-Zeit (UTC)", listOfNotNull(p.utcDate, it.withNano(0)).joinToString(" ")) }
            p.hdop?.let { InfoRow("HDOP", formatNumber(it, 1)) }
            p.batteryPercent?.let { InfoRow("Akku XC Tracer", "$it %") }
            InfoRow("Datensatz", p.source.label)
        }
    }
}

@Composable
private fun MockCard(provider: ProviderState, settings: AppSettings, now: Long) {
    SectionCard("Mock Location (für andere Apps)") {
        val status = when {
            provider.running -> provider.mockStatus.label
            settings.mockEnabled -> "Bereit – startet beim Verbinden"
            else -> MockStatus.OFF.label
        }
        InfoRow(
            "Status",
            status,
            when (provider.mockStatus) {
                MockStatus.UPDATING -> OkColor
                MockStatus.ERROR -> MaterialTheme.colorScheme.error
                MockStatus.SETUP_REQUIRED, MockStatus.WAITING -> WarnColor
                MockStatus.OFF -> MaterialTheme.colorScheme.onSurface
            },
        )
        InfoRow("Letzte Standortaktualisierung", ago(now, provider.lastMockUpdateAtMs))
        provider.mockMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text(
            "Ein- und ausschalten unter Einstellungen → Mock Location. Die Karte dieser App braucht Mock Location nicht.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Technische Diagnose: Bluetooth, NMEA, GATT, Rohdaten und Fehlerprotokoll. */
@Composable
private fun ExpertSection(vm: MainViewModel, provider: ProviderState, settings: AppSettings) {
    val context = LocalContext.current
    ExpandableCard("Expertenbereich", "NMEA-Rohdaten, GATT-UUIDs, Parserfehler, Log-Export") {
        Text("Bluetooth", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        InfoRow("Verbindung", if (provider.running) provider.connection.label else "Dienst gestoppt")
        InfoRow("Gerät", provider.deviceName ?: provider.deviceAddress ?: "–")
        InfoRow("Datenquelle (Characteristic)", provider.dataCharacteristic?.toString() ?: "noch nicht erkannt")
        InfoRow("Abonniert", if (provider.subscribed.isEmpty()) "–" else provider.subscribed.joinToString("\n"))
        InfoRow("MTU", provider.mtu?.toString() ?: "23 (Standard)")
        InfoRow("Empfangene Bytes/s", provider.bytesPerSecond.toString())
        InfoRow("Bytes gesamt", provider.stats.bytes.toString())
        provider.notifySelection?.let { Text(it.reason, style = MaterialTheme.typography.bodySmall) }
        provider.noDataHint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = WarnColor) }
        if (provider.notifySelection?.manual == true) {
            TextButton(onClick = { vm.useCharacteristic(null) }) { Text("Wieder automatisch wählen") }
        }
        HorizontalDivider()

        Text("NMEA", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        InfoRow("Erkannter Satztyp", provider.lastSentenceType ?: "–")
        InfoRow("Sätze/s (gültig/alle)", "${provider.validPerSecond} / ${provider.sentencesPerSecond}")
        InfoRow("Parserstatus", provider.parserStatus)
        val s = provider.stats
        InfoRow("Zeilen gesamt", s.lines.toString())
        InfoRow("Gültige Positionen", s.positions.toString())
        InfoRow("Kein GPS-Fix", s.noFix.toString())
        InfoRow("Ohne Position (ignoriert)", s.ignored.toString())
        InfoRow("Prüfsummenfehler", s.checksumErrors.toString(), if (s.checksumErrors > 0) WarnColor else Color.Unspecified)
        InfoRow("Fehlerhafte Sätze", s.invalid.toString(), if (s.invalid > 0) WarnColor else Color.Unspecified)
        InfoRow("Pufferüberläufe", s.bufferOverflows.toString())
        InfoRow("An Android übergeben", provider.mockUpdates.toString())
        Text("Letzter Rohdatensatz", style = MaterialTheme.typography.labelMedium)
        SelectionContainer { MonoText(provider.lastRawLine?.let(::printable) ?: "–") }
        Text("Letztes BLE-Paket (Hex)", style = MaterialTheme.typography.labelMedium)
        SelectionContainer { MonoText(provider.lastPacketHex ?: "–") }
        HorizontalDivider()

        Text("GATT-Services", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (provider.gattServices.isEmpty()) Text("Noch keine Services gelesen – zuerst mit dem Gerät verbinden.", style = MaterialTheme.typography.bodySmall)
        provider.gattServices.forEach { service ->
            ServiceBlock(service, provider.dataCharacteristic, provider.subscribed, onUse = vm::useCharacteristic)
        }
        Text(
            "Die UUIDs des XC Tracer sind nicht dokumentiert. Die App abonniert automatisch alle Kandidaten und nutzt den, " +
                "der gültige Sätze liefert. Hier lässt sich eine Characteristic fest einstellen.",
            style = MaterialTheme.typography.bodySmall,
        )
        HorizontalDivider()

        Text("Rohdaten-Log", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        SwitchRow("Rohdaten in Datei protokollieren", settings.rawLogging, vm::setRawLogging, "Die Datei enthält Positionen.")
        SwitchRow(
            "Diagnosemodus: BLE-Pakete als Hex",
            settings.packetLogging,
            vm::setPacketLogging,
            "Schreibt zusätzlich jedes Paket unverändert ins Log – auch Daten ohne Zeilenende.",
        )
        provider.rawLogFile?.let { InfoRow("Aktuelle Datei", File(it).name) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { shareLatestLog(context, vm) }) { Text("Log exportieren") }
            OutlinedButton(onClick = vm::deleteLogs) { Text("Logs löschen") }
        }
        Text("Zuletzt empfangene Zeilen", style = MaterialTheme.typography.labelMedium)
        SelectionContainer {
            MonoText(provider.recentRawLines.joinToString("\n") { printable(it) }.ifEmpty { "–" })
        }
        HorizontalDivider()

        Text("Ereignisse und Fehler", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (provider.events.isEmpty()) Text("–")
        provider.events.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun ServiceBlock(service: GattServiceInfo, data: UUID?, subscribed: List<UUID>, onUse: (UUID) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(service.name ?: "Unbekannter Service", style = MaterialTheme.typography.bodyMedium)
        MonoText(service.uuid.toString())
        service.characteristics.forEach { c ->
            Row(Modifier.padding(start = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name ?: "Characteristic", style = MaterialTheme.typography.bodySmall)
                    MonoText(c.uuid.toString())
                    Text(c.propertyText, style = MaterialTheme.typography.labelSmall)
                }
                when {
                    c.uuid == data -> Text("Daten", color = OkColor)
                    c.uuid in subscribed -> TextButton(onClick = { onUse(c.uuid) }) { Text("Fest wählen") }
                    c.canNotify -> TextButton(onClick = { onUse(c.uuid) }) { Text("Verwenden") }
                }
            }
        }
    }
}

private fun compass(deg: Double): String =
    listOf("N", "NO", "O", "SO", "S", "SW", "W", "NW")[(((deg % 360) + 360) % 360 / 45.0).roundToInt() % 8]

/** Teilt die neueste Log-Datei (z. B. per Mail oder Drive) als Testdaten für die Unit-Tests. */
private fun shareLatestLog(context: Context, vm: MainViewModel) {
    val file = vm.logFiles().firstOrNull() ?: return vm.showMessage("Noch keine Log-Datei vorhanden – zuerst „Rohdaten protokollieren“ einschalten")
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, file.name)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(send, "Rohdaten-Log exportieren"))
    } catch (e: ActivityNotFoundException) {
        vm.showMessage("Keine App zum Teilen gefunden")
    }
}
