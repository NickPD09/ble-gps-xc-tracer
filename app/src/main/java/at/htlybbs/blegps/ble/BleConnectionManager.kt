package at.htlybbs.blegps.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import at.htlybbs.blegps.model.ConnectionState
import at.htlybbs.blegps.model.GattCharacteristicInfo
import at.htlybbs.blegps.model.GattServiceInfo
import at.htlybbs.blegps.model.NotifySelection
import java.util.UUID
import kotlin.math.min

/**
 * Verwaltet genau EINE GATT-Verbindung: Verbinden, Service-Discovery, Notifications (CCCD), MTU und Reconnect.
 *
 * Threading: Alle GATT-Callbacks laufen über [handler] (eigener HandlerThread des Service), und auch alle
 * öffentlichen Methoden müssen auf diesem Thread aufgerufen werden. So greifen nie zwei Threads gleichzeitig
 * auf den Zustand dieser Klasse zu, und GATT-Operationen laufen strikt nacheinander.
 */
@SuppressLint("MissingPermission")   // BLUETOOTH_CONNECT prüft die Oberfläche vor dem Start; SecurityException wird abgefangen
class BleConnectionManager(
    private val context: Context,
    private val handler: Handler,
    private val listener: Listener,
) {
    interface Listener {
        fun onStateChanged(state: ConnectionState)
        fun onServicesDiscovered(services: List<GattServiceInfo>, selection: NotifySelection?)
        fun onSubscribed(characteristics: List<UUID>)
        fun onMtuChanged(mtu: Int)
        fun onData(characteristic: UUID, bytes: ByteArray)
        fun onEvent(message: String)
    }

    private var gatt: BluetoothGatt? = null
    private var address: String? = null
    private var preferred: UUID? = null
    private val pending = ArrayDeque<GattCharacteristicInfo>()   // CCCD-Schreibvorgänge, strikt nacheinander
    private val subscribed = LinkedHashSet<UUID>()               // Characteristics mit aktiven Notifications
    private var failures = 0                 // aufeinanderfolgende Fehlversuche, steuert den Backoff
    private var stopped = true               // true = kein automatischer Reconnect
    private var sessionEstablished = false   // seit connect() schon einmal Daten-bereit gewesen

    private val reconnect = Runnable { openGatt(autoConnect = sessionEstablished) }
    private val setupTimeout = Runnable { retry("Zeitüberschreitung beim Verbindungsaufbau") }

    /** Verbindet bzw. verbindet neu; [preferredCharacteristic] ist die manuelle Auswahl oder null (automatisch). */
    fun connect(address: String, preferredCharacteristic: UUID?) {
        this.address = address
        preferred = preferredCharacteristic
        stopped = false
        failures = 0
        sessionEstablished = false
        openGatt(autoConnect = false)
    }

    /** Trennt sauber, gibt den GATT-Client frei und beendet alle Reconnect-Versuche. */
    fun disconnect() {
        stopped = true
        closeGatt()
        listener.onStateChanged(ConnectionState.Disconnected)
    }

    /**
     * autoConnect=false: schneller Direktaufbau mit Zeitlimit, für den ersten Verbindungsaufbau aus der App.
     * autoConnect=true: der Bluetooth-Controller wartet ohne Zeitlimit und verbindet, sobald das Gerät wieder
     * sendet – auch bei ausgeschaltetem Bildschirm, ohne dass die App die CPU wach halten muss.
     */
    private fun openGatt(autoConnect: Boolean) {
        closeGatt()   // nie zwei GATT-Verbindungen gleichzeitig
        val target = address ?: return
        listener.onStateChanged(if (autoConnect) ConnectionState.WaitingForDevice else ConnectionState.Connecting(failures + 1))
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            retry("Bluetooth ist ausgeschaltet")
            return
        }
        val opened = try {
            adapter.getRemoteDevice(target).connectGatt(
                context, autoConnect, callback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler,
            )
        } catch (e: IllegalArgumentException) {
            fail("Ungültige Geräteadresse $target")
            return
        } catch (e: SecurityException) {
            fail("Bluetooth-Berechtigung fehlt")
            return
        }
        if (opened == null) {
            retry("connectGatt fehlgeschlagen")
            return
        }
        gatt = opened
        if (!autoConnect) handler.postDelayed(setupTimeout, SETUP_TIMEOUT_MS)
    }

    private val callback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) return   // verspäteter Callback einer bereits geschlossenen Verbindung
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                // Zeitlimit (neu) für Service-Discovery und CCCD – auch nach einer Hintergrund-Verbindung
                handler.removeCallbacks(setupTimeout)
                handler.postDelayed(setupTimeout, SETUP_TIMEOUT_MS)
                listener.onEvent("Verbunden, lese GATT-Services")
                listener.onStateChanged(ConnectionState.DiscoveringServices)
                if (!g.discoverServices()) retry("Service-Discovery konnte nicht gestartet werden")
            } else {
                // Häufig: 8 = Verbindung abgelaufen (außer Reichweite), 19 = vom Gerät getrennt, 133 = allgemeiner GATT-Fehler
                retry("Verbindung getrennt (Status $status)")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                retry("Service-Discovery fehlgeschlagen (Status $status)")
                return
            }
            val services = GattServiceDiscovery.describe(g.services)
            val selection = GattServiceDiscovery.selectNotifyCandidates(services, preferred)
            listener.onServicesDiscovered(services, selection)
            if (selection == null) {
                fail("Gerät bietet keine passende Notify-Characteristic – siehe Diagnose")
                return
            }
            pending.clear()
            pending.addAll(selection.characteristics)
            subscribed.clear()
            listener.onStateChanged(ConnectionState.EnablingNotifications)
            enableNext(g)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (g !== gatt || descriptor.uuid != GattServiceDiscovery.CCCD) return
            val uuid = descriptor.characteristic.uuid
            if (status == BluetoothGatt.GATT_SUCCESS) {
                subscribed += uuid
                listener.onEvent("Notifications aktiv auf $uuid")
            } else {
                // 5/15/137: Gerät verlangt Kopplung bzw. Verschlüsselung für diese Characteristic
                listener.onEvent("Notifications auf $uuid abgelehnt (Status $status)")
            }
            enableNext(g)
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g !== gatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                listener.onMtuChanged(mtu)
                listener.onEvent("MTU $mtu (Nutzlast bis ${mtu - 3} Byte pro Notification)")
            } else {
                listener.onEvent("MTU-Anfrage abgelehnt (Status $status)")
            }
        }

        // Ab Android 13 (API 33): der Wert wird als eigene Kopie übergeben
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (g === gatt && c.uuid in subscribed) listener.onData(c.uuid, value)
        }

        // Android 12/12L: der Wert steckt im wiederverwendeten Characteristic-Objekt und muss sofort kopiert werden
        @Deprecated("Wird vom System nur bis API 32 aufgerufen")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            if (g === gatt && c.uuid in subscribed) c.value?.copyOf()?.let { listener.onData(c.uuid, it) }
        }
    }

    /**
     * Aktiviert die Notifications der nächsten Characteristic aus [pending]. Android erlaubt pro Verbindung nur
     * einen laufenden GATT-Vorgang; die nächste folgt deshalb erst in onDescriptorWrite.
     * Sind alle erledigt, läuft der Empfang, sofern mindestens eine Characteristic abonniert wurde.
     */
    private fun enableNext(g: BluetoothGatt) {
        while (true) {
            val info = pending.removeFirstOrNull() ?: return finishSubscriptions(g)
            val characteristic = g.getService(info.serviceUuid)?.getCharacteristic(info.uuid)
            val cccd = characteristic?.getDescriptor(GattServiceDiscovery.CCCD)
            if (characteristic == null || cccd == null) {
                listener.onEvent("Characteristic ${info.uuid} hat keinen CCCD-Deskriptor – übersprungen")
                continue
            }
            // 1. lokal beim Android-Bluetooth-Stack anmelden …
            if (!g.setCharacteristicNotification(characteristic, true)) {
                listener.onEvent("setCharacteristicNotification für ${info.uuid} fehlgeschlagen – übersprungen")
                continue
            }
            // 2. … und dem Gerät über den CCCD mitteilen, dass es senden soll (Antwort kommt in onDescriptorWrite)
            val value = if (info.supportsNotify) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = value
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
            if (started) return
            listener.onEvent("CCCD-Schreibvorgang für ${info.uuid} konnte nicht gestartet werden – übersprungen")
        }
    }

    private fun finishSubscriptions(g: BluetoothGatt) {
        if (subscribed.isEmpty()) {
            retry("Keine Notification konnte aktiviert werden")
            return
        }
        handler.removeCallbacks(setupTimeout)
        failures = 0   // erfolgreich: Backoff zurücksetzen
        sessionEstablished = true
        listener.onSubscribed(subscribed.toList())
        listener.onStateChanged(ConnectionState.Receiving)
        // Größere Pakete anfragen = weniger Fragmente pro Satz. Optional: der Puffer setzt auch 20-Byte-Pakete zusammen.
        if (!g.requestMtu(DESIRED_MTU)) listener.onEvent("MTU-Anfrage nicht möglich – Standard-MTU 23 bleibt")
    }

    /**
     * Verbindung schließen und, falls nicht vom Nutzer getrennt, neu verbinden:
     * nach dem ersten Abbruch einer laufenden Verbindung sofort per Hintergrund-Verbindung (autoConnect),
     * sonst nach begrenztem Backoff.
     */
    private fun retry(reason: String) {
        closeGatt()
        listener.onEvent(reason)
        if (stopped) {
            listener.onStateChanged(ConnectionState.Disconnected)
            return
        }
        if (sessionEstablished && failures == 0) {
            failures++   // scheitert auch dieser Versuch, greift der Backoff
            openGatt(autoConnect = true)
            return
        }
        val delay = BACKOFF_MS[min(failures, BACKOFF_MS.lastIndex)]
        failures++
        listener.onStateChanged(ConnectionState.WaitingToReconnect(failures + 1, delay))
        handler.postDelayed(reconnect, delay)
    }

    /** Dauerhafter Fehler: kein automatischer Neuversuch, der Grund wird angezeigt. */
    private fun fail(reason: String) {
        stopped = true
        closeGatt()
        listener.onEvent(reason)
        listener.onStateChanged(ConnectionState.Failed(reason))
    }

    private fun closeGatt() {
        handler.removeCallbacks(reconnect)
        handler.removeCallbacks(setupTimeout)
        pending.clear()
        subscribed.clear()
        val g = gatt ?: return
        gatt = null
        try {
            g.disconnect()
            g.close()   // GATT-Client freigeben; sonst gehen dem Stack nach vielen Versuchen die Clients aus (Status 133)
        } catch (e: SecurityException) {
            listener.onEvent("Verbindung konnte nicht sauber geschlossen werden: ${e.message}")
        }
    }

    private companion object {
        /** Begrenzter Backoff: höchstens 10 s Pause, damit ein erreichbares Gerät nach < 30 s wieder verbunden ist. */
        val BACKOFF_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 10_000)
        const val SETUP_TIMEOUT_MS = 20_000L
        const val DESIRED_MTU = 247   // verbreiteter Maximalwert von BLE-4.2/5-Chips
    }
}
