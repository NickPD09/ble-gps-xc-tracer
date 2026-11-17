package at.htlybbs.blegps.model

import at.htlybbs.blegps.airspace.AirspaceAlert
import java.util.UUID

enum class MockStatus(val label: String) {
    OFF("Inaktiv"),
    SETUP_REQUIRED("Einrichtung erforderlich"),
    WAITING("Aktiv – warte auf gültige Position"),
    UPDATING("Aktiv – Systemstandort wird aktualisiert"),
    ERROR("Fehler"),
}

data class ParserStats(
    val bytes: Long = 0,
    val lines: Long = 0,
    val positions: Long = 0,
    val noFix: Long = 0,
    val ignored: Long = 0,
    val checksumErrors: Long = 0,
    val invalid: Long = 0,
    val bufferOverflows: Long = 0,
) {
    val errors: Long get() = checksumErrors + invalid + bufferOverflows
}

/** Laufzeitzustand des Foreground Service; die Oberfläche liest ihn über einen StateFlow. */
data class ProviderState(
    val running: Boolean = false,
    val deviceAddress: String? = null,
    val deviceName: String? = null,
    val connection: ConnectionState = ConnectionState.Disconnected,
    val gattServices: List<GattServiceInfo> = emptyList(),
    val notifySelection: NotifySelection? = null,
    val subscribed: List<UUID> = emptyList(),   // Characteristics mit aktiven Notifications
    val dataCharacteristic: UUID? = null,       // liefert nachweislich gültige Sätze
    val mtu: Int? = null,
    val lastPosition: GpsPosition? = null,
    val lastPositionAtMs: Long? = null,     // SystemClock.elapsedRealtime() beim Empfang
    val fixValid: Boolean = false,
    val sentencesPerSecond: Int = 0,
    val validPerSecond: Int = 0,
    val bytesPerSecond: Int = 0,
    val lastPacketHex: String? = null,
    val lastSentenceType: String? = null,
    val noDataHint: String? = null,         // Notifications aktiv, aber seit Sekunden keine Bytes
    val lastRawLine: String? = null,
    val recentRawLines: List<String> = emptyList(),
    val parserStatus: String = "–",
    val stats: ParserStats = ParserStats(),
    val mockStatus: MockStatus = MockStatus.OFF,
    val mockMessage: String? = null,
    val fusedMessage: String? = null,
    val mockUpdates: Long = 0,
    val lastMockUpdateAtMs: Long? = null,   // SystemClock.elapsedRealtime() der letzten erfolgreichen Einspeisung
    val rawLogFile: String? = null,
    val events: List<String> = emptyList(),
    val airspaceAlerts: List<AirspaceAlert> = emptyList(),   // Lufträume um die Tracer-Position (nur bei aktueller Position)
) {
    /** Test-Provider ist aktiv: Android verwendet simulierte Standorte dieser App. */
    val mockActive: Boolean get() = mockStatus == MockStatus.WAITING || mockStatus == MockStatus.UPDATING
}
