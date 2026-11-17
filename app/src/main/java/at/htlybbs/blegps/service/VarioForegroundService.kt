package at.htlybbs.blegps.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import at.htlybbs.blegps.MainActivity
import at.htlybbs.blegps.R
import at.htlybbs.blegps.airspace.AirspaceAlert
import at.htlybbs.blegps.airspace.AirspaceAlertTracker
import at.htlybbs.blegps.airspace.AirspaceMonitor
import at.htlybbs.blegps.airspace.AirspaceRepository
import at.htlybbs.blegps.airspace.AlertLevel
import at.htlybbs.blegps.ble.BleConnectionManager
import at.htlybbs.blegps.data.AppSettings
import at.htlybbs.blegps.data.SettingsRepository
import at.htlybbs.blegps.location.FusedLocationController
import at.htlybbs.blegps.location.MockLocationManager
import at.htlybbs.blegps.model.ConnectionState
import at.htlybbs.blegps.model.GattServiceInfo
import at.htlybbs.blegps.model.GpsPosition
import at.htlybbs.blegps.model.MockStatus
import at.htlybbs.blegps.model.NotifySelection
import at.htlybbs.blegps.model.ParserStats
import at.htlybbs.blegps.model.ProviderState
import at.htlybbs.blegps.navigation.Instructions
import at.htlybbs.blegps.navigation.LatLon
import at.htlybbs.blegps.parser.NmeaParser
import at.htlybbs.blegps.parser.ParseResult
import at.htlybbs.blegps.parser.PositionMerger
import at.htlybbs.blegps.parser.SentenceBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Foreground Service: hält die BLE-Verbindung, wertet die Daten aus und speist die Position als simulierten
 * Standort ein – auch bei ausgeschaltetem Bildschirm oder wenn Google Maps im Vordergrund läuft.
 *
 * Datenfluss (alles auf dem eigenen Worker-Thread, nie auf dem UI-Thread):
 * BLE-Notification -> SentenceBuffer je Characteristic (Zeilen) -> NmeaParser (Prüfsumme, Validierung)
 * -> PositionMerger -> ProviderState (Karte, Anzeige) und MockLocationManager/Fused (andere Apps)
 *
 * Gestartet wird der Dienst nur aus der sichtbaren App ("Verbinden"), nie selbstständig im Hintergrund.
 */
class VarioForegroundService : Service() {

    private lateinit var workerThread: HandlerThread
    private lateinit var worker: Handler
    private lateinit var scope: CoroutineScope
    private lateinit var settings: SettingsRepository
    private lateinit var ble: BleConnectionManager
    private lateinit var mock: MockLocationManager
    private lateinit var fused: FusedLocationController
    private lateinit var logger: RawDataLogger
    private lateinit var airspaces: AirspaceRepository
    private val airspaceTracker = AirspaceAlertTracker()

    // Ab hier nur auf dem Worker-Thread verwendet
    private val buffers = HashMap<UUID, SentenceBuffer>()   // je abonnierter Characteristic ein eigener Zeilenpuffer
    private var dataCharacteristic: UUID? = null             // liefert nachweislich gültige Sätze
    private val merger = PositionMerger()
    private var stats = ParserStats()
    private var overflowsBefore = 0L                         // Überläufe bereits verworfener Puffer
    private var linesThisSecond = 0
    private var validThisSecond = 0
    private var bytesThisSecond = 0
    private var receivingSinceMs = 0L
    private var lastBytesAtMs = 0L
    private var lastValidAtMs = 0L
    private val recentLines = ArrayDeque<String>()
    private val events = ArrayDeque<String>()
    private var shownNotification = ""
    private var stopping = false
    private var generation = 0

    private val notifications get() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        workerThread = HandlerThread("ble-gps-worker").apply { start() }
        worker = Handler(workerThread.looper)
        scope = CoroutineScope(SupervisorJob() + worker.asCoroutineDispatcher())
        settings = SettingsRepository.get(this)
        mock = MockLocationManager(this)
        fused = FusedLocationController(this) { message -> worker.post { onFusedError(message) } }
        logger = RawDataLogger(logDirectory(this))
        airspaces = AirspaceRepository.get(this)
        ble = BleConnectionManager(this, worker, bleListener)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "GPS-Provider", NotificationManager.IMPORTANCE_LOW)
        )
        // Eigener, lauter Kanal: Luftraumwarnungen sollen auch bei ausgeschaltetem Bildschirm auffallen
        notifications.createNotificationChannel(
            NotificationChannel(AIRSPACE_CHANNEL_ID, "Luftraumwarnungen", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Warnt bei Annäherung an Sperr-, Gefahren- und Kontrollzonen"
                enableVibration(false)   // vibriert direkt (Alarm), damit es auch ohne Benachrichtigungs-Erlaubnis spürbar ist
            }
        )
        generation = ++latestGeneration
        _state.value = ProviderState(running = true)
        scope.launch { settings.settings.collect { applySettings(it) } }
        scope.launch { tickEverySecond() }
        scope.launch { airspaces.load() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Nach startForegroundService() muss sofort startForeground() folgen, sonst beendet Android die App
        if (intent?.action == ACTION_CONNECT && startInForeground()) {
            val address = intent.getStringExtra(EXTRA_ADDRESS)
            if (address != null) {
                val name = intent.getStringExtra(EXTRA_NAME)
                worker.post { connect(address, name) }
                return START_NOT_STICKY
            }
        }
        // ACTION_STOP (Benachrichtigung) oder ungültiger Start. START_NOT_STICKY: kein Neustart im Hintergrund.
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        worker.post {
            stopping = true
            ble.disconnect()
            fused.stop()
            mock.stop()   // Test-Provider entfernen: Android nutzt wieder das Handy-GPS
            logger.close()
            notifications.cancel(NOTIFICATION_ID)
            notifications.cancel(AIRSPACE_NOTIFICATION_ID)
            // Wurde der Dienst inzwischen neu gestartet, gehört der Zustand bereits der neuen Instanz
            if (generation == latestGeneration) _state.value = ProviderState()
        }
        workerThread.quitSafely()   // erledigt noch die Aufräumarbeit oben, danach endet der Thread
        super.onDestroy()
    }

    private fun connect(address: String, name: String?) {
        resetBuffers()
        merger.reset()
        _state.update {
            it.copy(
                deviceAddress = address, deviceName = name, gattServices = emptyList(), notifySelection = null,
                subscribed = emptyList(), dataCharacteristic = null, mtu = null,
            )
        }
        event("Verbinde mit ${name ?: address}")
        ble.connect(address, settings.characteristicFor(address))
    }

    private val bleListener = object : BleConnectionManager.Listener {
        override fun onStateChanged(state: ConnectionState) {
            if (state == ConnectionState.Receiving) {
                receivingSinceMs = SystemClock.elapsedRealtime()
            } else {
                resetBuffers()   // Bruchstücke einer unterbrochenen Verbindung verwerfen
                merger.reset()
            }
            _state.update { it.copy(connection = state, noDataHint = null) }
            updateNotification()
        }

        override fun onServicesDiscovered(services: List<GattServiceInfo>, selection: NotifySelection?) {
            _state.update { it.copy(gattServices = services, notifySelection = selection) }
            if (selection != null) event(selection.reason)
        }

        override fun onSubscribed(characteristics: List<UUID>) {
            // Bei nur einer Characteristic (z. B. manuelle Wahl) steht die Datenquelle schon fest; eine bereits
            // während der Anmeldung erkannte Quelle bleibt erhalten
            dataCharacteristic = characteristics.singleOrNull() ?: dataCharacteristic
            _state.update { it.copy(subscribed = characteristics, dataCharacteristic = dataCharacteristic) }
        }

        override fun onMtuChanged(mtu: Int) = _state.update { it.copy(mtu = mtu) }

        override fun onData(characteristic: UUID, bytes: ByteArray) {
            bytesThisSecond += bytes.size
            lastBytesAtMs = SystemClock.elapsedRealtime()
            stats = stats.copy(bytes = stats.bytes + bytes.size)
            val hex = bytes.joinToString(" ") { "%02X".format(it) }
            if (settings.settings.value.packetLogging) logger.writePacket(characteristic.toString().take(8), hex)
            _state.update { it.copy(lastPacketHex = hex) }
            val locked = dataCharacteristic
            if (locked != null && locked != characteristic) return   // andere Kandidaten: nur zählen
            buffers.getOrPut(characteristic) { SentenceBuffer() }.append(bytes).forEach { handleLine(characteristic, it) }
        }

        override fun onEvent(message: String) = event(message)
    }

    private fun handleLine(characteristic: UUID, line: String) {
        linesThisSecond++
        logger.writeLine(line)
        recentLines.addLast(line)
        if (recentLines.size > MAX_RAW_LINES) recentLines.removeFirst()

        val result = NmeaParser.parse(line)
        val wellFormed = result is ParseResult.Position || result is ParseResult.NoFix || result is ParseResult.Ignored
        if (wellFormed) {
            validThisSecond++
            lastValidAtMs = SystemClock.elapsedRealtime()
            // Erster Satz mit gültiger Prüfsumme: diese Characteristic ist die Datenquelle, andere werden ignoriert
            if (dataCharacteristic == null) {
                dataCharacteristic = characteristic
                event("Datenquelle erkannt: Characteristic $characteristic")
            }
        }
        stats = count(stats, result).copy(lines = stats.lines + 1, bufferOverflows = overflowsBefore + buffers.values.sumOf { it.overflowCount })
        val status = statusText(result)
        _state.update {
            it.copy(
                lastRawLine = line,
                lastSentenceType = sentenceType(line),
                recentRawLines = recentLines.toList(),
                parserStatus = status ?: it.parserStatus,
                stats = stats,
                dataCharacteristic = dataCharacteristic,
                fixValid = if (result is ParseResult.NoFix) false else it.fixValid,
            )
        }
        if (result is ParseResult.Position) {
            merger.accept(result.position, SystemClock.elapsedRealtime())?.let(::publish)
        }
    }

    /** Gibt eine gültige, aktuelle Position an Android weiter (Test-Provider und optional Fused Provider). */
    private fun publish(p: GpsPosition) {
        val location = MockLocationManager.toLocation(p)
        var pushed = false
        if (mock.isActive) {
            val error = mock.push(location)
            if (error == null) pushed = true else setMockFailure(error)
        }
        if (pushed) fused.push(location)
        checkAirspace(p)
        val now = SystemClock.elapsedRealtime()
        _state.update {
            it.copy(
                lastPosition = p,
                lastPositionAtMs = now,
                fixValid = true,
                mockUpdates = if (pushed) it.mockUpdates + 1 else it.mockUpdates,
                lastMockUpdateAtMs = if (pushed) now else it.lastMockUpdateAtMs,
                mockStatus = if (pushed) MockStatus.UPDATING else it.mockStatus,
            )
        }
    }

    /**
     * Luftraumprüfung für jede neue Tracer-Position. Die Benachrichtigung zeigt immer die schwerste aktuelle Warnung;
     * laut (Vibration, Ton) nur bei neuen Warnungen, still aktualisiert sonst, entfernt, sobald nichts mehr betroffen ist.
     */
    private fun checkAirspace(p: GpsPosition) {
        val s = settings.settings.value
        val alerts = if (!s.airspaceWarnings) emptyList() else AirspaceMonitor.check(
            airspaces.data.value.airspaces, LatLon(p.latitude, p.longitude), p.altitudeM, s.warnDistanceM.toDouble(),
        )
        if (alerts != _state.value.airspaceAlerts) _state.update { it.copy(airspaceAlerts = alerts) }
        val alarms = alerts.filter { it.airspace.category.alarm }
        val fresh = airspaceTracker.update(alarms, SystemClock.elapsedRealtime())
        when {
            alarms.isEmpty() -> clearAirspaceNotification()
            fresh.isNotEmpty() -> {
                vibrateAlarm()
                showAirspaceNotification(alarms, fresh, silent = false)
            }
            alarms.first().airspace.id != shownAirspaceId -> showAirspaceNotification(alarms, emptyList(), silent = true)
        }
    }

    private var shownAirspaceId: String? = null

    private fun clearAirspaceNotification() {
        if (shownAirspaceId == null) return
        shownAirspaceId = null
        notifications.cancel(AIRSPACE_NOTIFICATION_ID)
    }

    /** Vibration mit Alarm-Priorität – unabhängig davon, ob Benachrichtigungen erlaubt bzw. stummgeschaltet sind. */
    private fun vibrateAlarm() {
        val vibrator = getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator ?: return
        val effect = android.os.VibrationEffect.createWaveform(longArrayOf(0, 500, 250, 500, 250, 500), -1)
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(effect, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build())
            }
        }
    }

    private fun showAirspaceNotification(alarms: List<AirspaceAlert>, fresh: List<AirspaceAlert>, silent: Boolean) {
        val top = alarms.first()
        shownAirspaceId = top.airspace.id
        val a = top.airspace
        val title = if (top.level == AlertLevel.INSIDE) "⚠ Im Luftraum: ${a.name}" else "⚠ Luftraum in ${Instructions.distance(top.distanceM)}: ${a.name}"
        val text = "${a.category.label} · ${a.limitsText}" + if (alarms.size > 1) " · insgesamt ${alarms.size} Lufträume" else ""
        // Alle neuen Warnungen auflisten, damit z. B. ein nahes Sperrgebiet neben einer Kontrollzone nicht untergeht
        val lines = (listOf(top) + fresh.filter { it !== top }).distinctBy { it.airspace.id }.take(5).map {
            (if (it.level == AlertLevel.INSIDE) "Im Luftraum: " else "In ${Instructions.distance(it.distanceM)}: ") +
                "${it.airspace.name} (${it.airspace.limitsText})"
        }
        val openApp = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, AIRSPACE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_gps)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.InboxStyle().also { style -> lines.forEach(style::addLine) }.setSummaryText(a.category.label))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(silent)
            .setSilent(silent)
            .build()
        try {
            notifications.notify(AIRSPACE_NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Benachrichtigung nicht erlaubt", e)   // ohne Berechtigung bleibt die Anzeige in der App
        }
        if (!silent) event("Luftraumwarnung: $title")
    }

    private fun applySettings(s: AppSettings) {
        if (s.rawLogging && !logger.isOpen) {
            event(logger.open() ?: "Rohdaten-Logging gestartet: ${logger.file?.name}")
        } else if (!s.rawLogging && logger.isOpen) {
            logger.close()
            event("Rohdaten-Logging beendet")
        }
        _state.update { it.copy(rawLogFile = logger.file?.path) }
        updateMock(s)
    }

    /** Startet bzw. stoppt die Einspeisung passend zu den Einstellungen. */
    private fun updateMock(s: AppSettings) {
        if (!s.mockEnabled) {
            if (mock.isActive) event("Mock Location gestoppt – Android nutzt wieder das Handy-GPS")
            fused.stop()
            mock.stop()
            _state.update { it.copy(mockStatus = MockStatus.OFF, mockMessage = null, fusedMessage = null) }
            return
        }
        if (!mock.isActive) {
            val error = mock.start()
            if (error != null) {
                setMockFailure(error)
                return
            }
            event("Mock Location gestartet (Test-Provider „${MockLocationManager.PROVIDER}“)")
        }
        val fusedMessage = when {
            !s.fusedEnabled -> {
                fused.stop()
                "Aus (Einstellung)"
            }
            fused.isActive -> "Aktiv (Mock-Modus)"
            else -> fused.start() ?: "Aktiv (Mock-Modus)"
        }
        _state.update {
            it.copy(
                mockStatus = if (isFresh()) MockStatus.UPDATING else MockStatus.WAITING,
                mockMessage = null,
                fusedMessage = fusedMessage,
            )
        }
    }

    private fun setMockFailure(error: String) {
        fused.stop()
        mock.stop()
        val status = if (MockLocationManager.isSelectedMockApp(this)) MockStatus.ERROR else MockStatus.SETUP_REQUIRED
        if (_state.value.mockMessage != error) event(error)
        _state.update { it.copy(mockStatus = status, mockMessage = error, fusedMessage = null) }
    }

    private fun onFusedError(message: String) {
        event(message)
        _state.update { it.copy(fusedMessage = message) }
    }

    private suspend fun tickEverySecond() {
        while (true) {
            delay(1_000)
            val rate = linesThisSecond
            val valid = validThisSecond
            val bytes = bytesThisSecond
            linesThisSecond = 0
            validThisSecond = 0
            bytesThisSecond = 0
            logger.flush()
            val s = settings.settings.value
            if (s.mockEnabled) {
                val selected = MockLocationManager.isSelectedMockApp(this)
                when {
                    // Freigabe wurde in den Entwickleroptionen entzogen
                    mock.isActive && !selected -> setMockFailure("Mock-App-Auswahl wurde in den Entwickleroptionen aufgehoben")
                    // Freigabe wurde gerade erteilt: Einspeisung automatisch starten
                    !mock.isActive && selected && _state.value.mockStatus == MockStatus.SETUP_REQUIRED -> updateMock(s)
                }
            }
            val fresh = isFresh()
            val hint = noDataHint()
            // Ohne aktuelle Position bzw. bei ausgeschalteter Warnung keine Luftraumwarnung stehen lassen
            if ((!fresh || !s.airspaceWarnings) && _state.value.airspaceAlerts.isNotEmpty()) {
                _state.update { it.copy(airspaceAlerts = emptyList()) }
            }
            if (!fresh || !s.airspaceWarnings) clearAirspaceNotification()
            _state.update {
                it.copy(
                    sentencesPerSecond = rate,
                    validPerSecond = valid,
                    bytesPerSecond = bytes,
                    noDataHint = hint,
                    fixValid = it.fixValid && fresh,
                    mockStatus = if (it.mockActive) (if (fresh) MockStatus.UPDATING else MockStatus.WAITING) else it.mockStatus,
                )
            }
            updateNotification()
        }
    }

    /** Erklärt, warum trotz aktiver Notifications nichts Brauchbares ankommt; null = alles in Ordnung. */
    private fun noDataHint(): String? {
        if (_state.value.connection != ConnectionState.Receiving) return null
        val now = SystemClock.elapsedRealtime()
        val since = now - maxOf(receivingSinceMs, lastBytesAtMs)
        val sinceValid = now - maxOf(receivingSinceMs, lastValidAtMs)
        return when {
            since > NO_DATA_MS -> "Seit ${since / 1000} s keine Daten vom Gerät. Tracer eingeschaltet und Ausgabeformat " +
                "(stringToSend) gesetzt? Sonst im Expertenbereich eine andere Characteristic wählen."
            sinceValid > NO_DATA_MS -> "Es kommen Daten an, aber seit ${sinceValid / 1000} s keine gültigen NMEA-Sätze. " +
                "Diagnosemodus einschalten und das Log prüfen."
            else -> null
        }
    }

    private fun resetBuffers() {
        overflowsBefore += buffers.values.sumOf { it.overflowCount }
        buffers.clear()
        dataCharacteristic = null
    }

    private fun isFresh(): Boolean =
        _state.value.lastPositionAtMs?.let { SystemClock.elapsedRealtime() - it <= STALE_MS } == true

    private fun count(s: ParserStats, r: ParseResult) = when (r) {
        is ParseResult.Position -> s.copy(positions = s.positions + 1)
        is ParseResult.NoFix -> s.copy(noFix = s.noFix + 1)
        is ParseResult.Ignored -> s.copy(ignored = s.ignored + 1)
        is ParseResult.ChecksumError -> s.copy(checksumErrors = s.checksumErrors + 1)
        is ParseResult.Invalid -> s.copy(invalid = s.invalid + 1)
    }

    /** null = bisherigen Status behalten, damit Sätze ohne Position eine gültige Anzeige nicht überschreiben. */
    private fun statusText(r: ParseResult): String? = when (r) {
        is ParseResult.Position -> "OK – ${r.position.source.label}-Position"
        is ParseResult.NoFix -> "Gerät meldet keinen GPS-Fix (${r.type})"
        is ParseResult.Ignored -> when {
            isFresh() -> null
            r.type in NO_POSITION_FORMATS -> "${r.type} enthält keine Position – am Tracer stringToSend=XCTRACER einstellen"
            else -> "Nur Sätze ohne Position empfangen (${r.type})"
        }
        is ParseResult.ChecksumError -> r.reason
        is ParseResult.Invalid -> r.reason
    }

    /** Satztyp für die Anzeige, z. B. "GNRMC" oder "XCTRC". */
    private fun sentenceType(line: String): String? =
        line.trim().takeIf { it.startsWith('$') }?.substringBefore(',')?.substringBefore('*')?.drop(1)?.take(8)?.ifEmpty { null }

    private fun event(message: String) {
        Log.i(TAG, message)
        val stamped = "${LocalTime.now().format(EVENT_TIME)}  $message"
        events.addFirst(stamped)
        if (events.size > MAX_EVENTS) events.removeLast()
        logger.writeComment(stamped)
        _state.update { it.copy(events = events.toList()) }
    }

    private fun startInForeground(): Boolean {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        // Typ "location" nur mit erteilter Standortberechtigung, sonst wirft Android 14+ eine SecurityException
        if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) || hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        val (title, text) = notificationContent()
        return try {
            startForeground(NOTIFICATION_ID, buildNotification(title, text), types)
            true
        } catch (e: Exception) {   // SecurityException bzw. ForegroundServiceStartNotAllowedException
            Log.e(TAG, "startForeground fehlgeschlagen", e)
            false
        }
    }

    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun notificationContent(): Pair<String, String> {
        val s = _state.value
        val title = if (s.mockActive) "Simulierter Standort aktiv" else "BLE GPS Provider"
        val position = s.lastPosition?.takeIf { s.fixValid }
            ?.let { String.format(Locale.GERMANY, "%.5f, %.5f", it.latitude, it.longitude) }
            ?: "keine aktuelle Position"
        return title to "${s.connection.label} · $position"
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, VarioForegroundService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_gps)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp)
            .addAction(0, "Beenden", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** Aktualisiert die Dauer-Benachrichtigung nur bei geändertem Text (Android begrenzt die Update-Rate). */
    private fun updateNotification() {
        if (stopping) return
        val (title, text) = notificationContent()
        if ("$title|$text" == shownNotification) return
        shownNotification = "$title|$text"
        notifications.notify(NOTIFICATION_ID, buildNotification(title, text))
    }

    companion object {
        private const val TAG = "BleGpsService"
        private const val ACTION_CONNECT = "at.htlybbs.blegps.action.CONNECT"
        private const val ACTION_STOP = "at.htlybbs.blegps.action.STOP"
        private const val EXTRA_ADDRESS = "address"
        private const val EXTRA_NAME = "name"
        private const val CHANNEL_ID = "gps_provider"
        private const val NOTIFICATION_ID = 1
        private const val AIRSPACE_CHANNEL_ID = "airspace_alerts"
        private const val AIRSPACE_NOTIFICATION_ID = 2
        private const val MAX_RAW_LINES = 30
        private const val MAX_EVENTS = 50

        /** Ohne neue gültige Position länger als 5 s gilt die letzte als veraltet und wird nicht mehr als aktuell angezeigt. */
        const val STALE_MS = 5_000L

        /** Nach so langer Zeit ohne (gültige) Daten erscheint ein Hinweis mit Lösungsvorschlag. */
        private const val NO_DATA_MS = 10_000L

        private val NO_POSITION_FORMATS = setOf("LK8EX1", "LXWP0", "LXWPW")
        private val EVENT_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

        private val _state = MutableStateFlow(ProviderState())
        val state: StateFlow<ProviderState> = _state.asStateFlow()

        @Volatile
        private var latestGeneration = 0   // nur im Main-Thread erhöht (onCreate)

        /** Startet den Dienst bzw. verbindet neu. Nur aus der sichtbaren App aufrufen (Android-Vorgabe). */
        fun connect(context: Context, address: String, name: String?) {
            context.startForegroundService(
                Intent(context, VarioForegroundService::class.java)
                    .setAction(ACTION_CONNECT)
                    .putExtra(EXTRA_ADDRESS, address)
                    .putExtra(EXTRA_NAME, name)
            )
        }

        @SuppressLint("ImplicitSamInstance")   // Fehlalarm: stopService erkennt den Dienst am Komponentennamen, nicht an der Intent-Instanz
        fun stop(context: Context) {
            context.stopService(Intent(context, VarioForegroundService::class.java))
        }

        fun logDirectory(context: Context): File = context.getExternalFilesDir("logs") ?: File(context.filesDir, "logs")
    }
}
