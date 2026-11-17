package at.htlybbs.blegps.model

import java.util.UUID

/** Beschreibung einer GATT-Characteristic für Diagnose und Auswahl (ohne Android-Abhängigkeit, daher testbar). */
data class GattCharacteristicInfo(
    val serviceUuid: UUID,
    val uuid: UUID,
    val properties: Int,
    val name: String? = null,
) {
    val canNotify: Boolean get() = properties and (PROPERTY_NOTIFY or PROPERTY_INDICATE) != 0
    val supportsNotify: Boolean get() = properties and PROPERTY_NOTIFY != 0

    /** Lesbare Eigenschaften, z. B. "READ, NOTIFY". */
    val propertyText: String
        get() = PROPERTY_NAMES.filter { (bit, _) -> properties and bit != 0 }
            .joinToString { (_, label) -> label }
            .ifEmpty { "–" }

    companion object {
        // Bitwerte laut Bluetooth Core Specification (identisch mit BluetoothGattCharacteristic.PROPERTY_*)
        const val PROPERTY_READ = 0x02
        const val PROPERTY_WRITE_NO_RESPONSE = 0x04
        const val PROPERTY_WRITE = 0x08
        const val PROPERTY_NOTIFY = 0x10
        const val PROPERTY_INDICATE = 0x20

        private val PROPERTY_NAMES = listOf(
            PROPERTY_READ to "READ",
            PROPERTY_WRITE_NO_RESPONSE to "WRITE NO RESPONSE",
            PROPERTY_WRITE to "WRITE",
            PROPERTY_NOTIFY to "NOTIFY",
            PROPERTY_INDICATE to "INDICATE",
        )
    }
}

data class GattServiceInfo(
    val uuid: UUID,
    val name: String?,
    val characteristics: List<GattCharacteristicInfo>,
)

/**
 * Characteristics, deren Notifications abonniert werden, samt Begründung für die Diagnoseansicht.
 * Automatisch: alle Kandidaten; die erste, die gültige NMEA-/XCTRC-Sätze liefert, wird zur Datenquelle.
 * Manuell: genau die gespeicherte Characteristic.
 */
data class NotifySelection(
    val characteristics: List<GattCharacteristicInfo>,
    val reason: String,
    val manual: Boolean,
)
