package at.htlybbs.blegps.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import at.htlybbs.blegps.model.BleDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * BLE-Gerätesuche für die Geräteliste. Stoppt nach [SCAN_DURATION_MS] automatisch
 * (Akku; Android drosselt außerdem mehr als 5 Scan-Starts innerhalb von 30 s).
 * Alle Methoden und Callbacks laufen auf dem Main-Thread.
 */
class BleScanner(private val context: Context) {

    private val _devices = MutableStateFlow<List<BleDevice>>(emptyList())
    val devices: StateFlow<List<BleDevice>> = _devices.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val found = LinkedHashMap<String, BleDevice>()   // MAC-Adresse -> Gerät, verhindert Duplikate
    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stop() }

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = add(result)

        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::add)

        override fun onScanFailed(errorCode: Int) {
            handler.removeCallbacks(stopRunnable)
            _scanning.value = false
            _error.value = scanErrorText(errorCode)
        }
    }

    @SuppressLint("MissingPermission")   // Berechtigung wird unten geprüft
    fun start() {
        if (_scanning.value) return
        // Bis Android 11 gibt es „Geräte in der Nähe“ nicht: der BLE-Scan braucht dann Standortberechtigung und
        // eingeschalteten Standort, sonst bleibt die Liste ohne Fehlermeldung leer
        val legacy = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
        val permission = if (legacy) Manifest.permission.ACCESS_FINE_LOCATION else Manifest.permission.BLUETOOTH_SCAN
        if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            _error.value = (if (legacy) "Standortberechtigung" else "Berechtigung „Geräte in der Nähe“") + " fehlt – siehe Einrichtung"
            return
        }
        if (legacy && context.getSystemService(LocationManager::class.java)?.isLocationEnabled != true) {
            _error.value = "Standort ist ausgeschaltet – bis Android 11 findet die Gerätesuche nur mit eingeschaltetem Standort Geräte"
            return
        }
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) {
            _error.value = "Bluetooth ist ausgeschaltet oder nicht verfügbar"
            return
        }
        found.clear()
        _devices.value = emptyList()
        _error.value = null
        try {
            // Ohne Filter, damit auch umbenannte Tracer und andere Geräte manuell wählbar sind
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
            _scanning.value = true
            handler.postDelayed(stopRunnable, SCAN_DURATION_MS)
        } catch (e: SecurityException) {
            _error.value = "Scan nicht erlaubt: ${e.message}"
        } catch (e: IllegalStateException) {   // Bluetooth wurde gerade ausgeschaltet
            _error.value = "Scan nicht möglich: ${e.message}"
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        handler.removeCallbacks(stopRunnable)
        if (!_scanning.value) return
        _scanning.value = false
        try {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (e: SecurityException) {
            _error.value = "Scan konnte nicht gestoppt werden: ${e.message}"
        } catch (e: IllegalStateException) {
            // Bluetooth ist aus: der Scan ist damit ohnehin beendet
        }
    }

    @SuppressLint("MissingPermission")   // device.name ist nur ein Fallback und in runCatching gekapselt
    private fun add(result: ScanResult) {
        val address = result.device.address
        val previous = found[address]
        // Name aus den Advertising-Daten; kommt teils erst mit der Scan-Response, daher alten Namen behalten
        val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull() ?: previous?.name
        found[address] = BleDevice(
            address = address,
            name = name,
            rssi = result.rssi,
            serviceUuids = result.scanRecord?.serviceUuids?.map { it.uuid.toString() } ?: previous?.serviceUuids.orEmpty(),
        )
        _devices.value = found.values.sortedWith(
            compareByDescending<BleDevice> { it.looksLikeXcTracer }.thenByDescending { it.rssi }
        )
    }

    private fun scanErrorText(code: Int) = when (code) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "Scan läuft bereits"
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "BLE-Scan wird von diesem Gerät nicht unterstützt"
        6 -> "Zu viele Scans in kurzer Zeit – bitte 30 s warten"   // SCAN_FAILED_SCANNING_TOO_FREQUENTLY
        else -> "Scan fehlgeschlagen (Code $code) – Bluetooth aus- und wieder einschalten"
    }

    companion object {
        const val SCAN_DURATION_MS = 20_000L
    }
}
