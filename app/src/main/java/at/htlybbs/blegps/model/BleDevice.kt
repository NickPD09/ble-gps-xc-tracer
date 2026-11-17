package at.htlybbs.blegps.model

/** Ein beim Scan gefundenes BLE-Gerät. */
data class BleDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val serviceUuids: List<String> = emptyList(),
) {
    /**
     * Namensheuristik: Werkseinstellung "XC-Tracer" (Mini III) bzw. "XCT" (Mini V) laut Herstellerhandbuch.
     * Der Name ist am Tracer per bleName änderbar – andere Geräte bleiben deshalb manuell wählbar.
     */
    val looksLikeXcTracer: Boolean
        get() = name != null && XC_TRACER_NAME.containsMatchIn(name)

    private companion object {
        val XC_TRACER_NAME = Regex("^XC[-_ ]?T", RegexOption.IGNORE_CASE)
    }
}
