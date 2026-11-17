package at.htlybbs.blegps.ble

import android.bluetooth.BluetoothGattService
import at.htlybbs.blegps.model.GattCharacteristicInfo
import at.htlybbs.blegps.model.GattServiceInfo
import at.htlybbs.blegps.model.NotifySelection
import java.util.Locale
import java.util.UUID

/**
 * Wertet die GATT-Services eines Geräts aus und wählt die Characteristic, deren Notifications die Daten liefern.
 *
 * Die Service-/Characteristic-UUIDs des XC Tracer Mini IV sind NICHT dokumentiert und hier NICHT hinterlegt.
 * Die automatische Wahl abonniert alle herstellerspezifischen Notify-Characteristics; die Diagnoseansicht zeigt
 * alle Kandidaten zur manuellen Auswahl.
 */
object GattServiceDiscovery {

    /** Client Characteristic Configuration Descriptor: schaltet Notifications/Indications ein. */
    val CCCD: UUID = uuid16(0x2902)

    // Nordic UART Service (öffentliches Nordic-Profil). Für den XC Tracer NICHT bestätigt.
    val NUS_SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
    val NUS_RX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    val NUS_TX: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")   // Gerät -> Telefon

    // Serielles Profil der HM-10/CC254x-Module (Service FFE0, Characteristic FFE1). Für den XC Tracer NICHT bestätigt.
    val HM10_SERVICE: UUID = uuid16(0xFFE0)
    val HM10_DATA: UUID = uuid16(0xFFE1)

    private val NAMES = mapOf(
        uuid16(0x1800) to "Generic Access",
        uuid16(0x1801) to "Generic Attribute",
        uuid16(0x180A) to "Device Information",
        uuid16(0x180F) to "Battery Service",
        uuid16(0x2A00) to "Device Name",
        uuid16(0x2A01) to "Appearance",
        uuid16(0x2A05) to "Service Changed",
        uuid16(0x2A19) to "Battery Level",
        uuid16(0x2A24) to "Model Number",
        uuid16(0x2A26) to "Firmware Revision",
        uuid16(0x2A29) to "Manufacturer Name",
        NUS_SERVICE to "Nordic UART Service (Profil bekannt, für XC Tracer unbestätigt)",
        NUS_RX to "Nordic UART RX",
        NUS_TX to "Nordic UART TX",
        HM10_SERVICE to "HM-10 Serial (Profil bekannt, für XC Tracer unbestätigt)",
        HM10_DATA to "HM-10 Serial Data",
    )

    private val STANDARD_SERVICE = Regex("^000018[0-9a-f]{2}-0000-1000-8000-00805f9b34fb$")

    fun nameOf(uuid: UUID): String? = NAMES[uuid]

    /** Übersetzt die Android-Objekte in testbare Datenklassen. */
    fun describe(services: List<BluetoothGattService>): List<GattServiceInfo> = services.map { service ->
        GattServiceInfo(
            uuid = service.uuid,
            name = nameOf(service.uuid),
            characteristics = service.characteristics.map { c ->
                GattCharacteristicInfo(service.uuid, c.uuid, c.properties, nameOf(c.uuid))
            },
        )
    }

    /** Obergrenze gleichzeitig abonnierter Characteristics (jede CCCD-Konfiguration ist ein eigener GATT-Vorgang). */
    const val MAX_CANDIDATES = 6

    /**
     * Wählt die Characteristics, deren Notifications abonniert werden.
     * - Manuell gespeicherte Wahl: nur diese.
     * - Automatisch: alle Notify-Characteristics außerhalb der Bluetooth-Standardservices (0x18xx), bekannte serielle
     *   Profile (Nordic UART TX, HM-10 FFE1) zuerst. Welche davon wirklich NMEA-Daten sendet, erkennt erst der
     *   Service an gültigen Prüfsummen – so muss keine herstellerspezifische UUID geraten werden.
     * Null, wenn das Gerät keine passende Notify-Characteristic hat.
     */
    fun selectNotifyCandidates(services: List<GattServiceInfo>, preferred: UUID?): NotifySelection? {
        val notify = services.flatMap { it.characteristics }.filter { it.canNotify }
        if (preferred != null) {
            notify.firstOrNull { it.uuid == preferred }?.let { return NotifySelection(listOf(it), "Manuell gewählt", manual = true) }
        }
        val missing = if (preferred != null) "Gespeicherte Characteristic $preferred nicht vorhanden. " else ""
        val candidates = notify
            .filter { !STANDARD_SERVICE.matches(it.serviceUuid.toString()) }
            .sortedBy { if (it.uuid == NUS_TX || it.uuid == HM10_DATA) 0 else 1 }
            .take(MAX_CANDIDATES)
        if (candidates.isEmpty()) return null
        val profile = when {
            candidates.any { it.uuid == NUS_TX } -> " Nordic-UART-Profil vorhanden (für XC Tracer nicht bestätigt)."
            candidates.any { it.uuid == HM10_DATA } -> " HM-10-Profil FFE1 vorhanden (für XC Tracer nicht bestätigt)."
            else -> ""
        }
        return NotifySelection(
            candidates,
            "${missing}Automatisch: ${candidates.size} Kandidat(en) abonniert; Datenquelle wird an gültigen Sätzen erkannt.$profile",
            manual = false,
        )
    }

    /** 16-Bit-UUID der Bluetooth SIG auf die 128-Bit-Basis-UUID erweitern. */
    private fun uuid16(value: Int): UUID = UUID.fromString(String.format(Locale.ROOT, "0000%04x-0000-1000-8000-00805f9b34fb", value))
}
