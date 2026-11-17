package at.htlybbs.blegps.ui

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import at.htlybbs.blegps.airspace.AirspaceAlert
import at.htlybbs.blegps.airspace.AirspaceAlertTracker
import at.htlybbs.blegps.airspace.AirspaceData
import at.htlybbs.blegps.airspace.AirspaceMonitor
import at.htlybbs.blegps.airspace.AirspaceRepository
import at.htlybbs.blegps.ble.BleScanner
import at.htlybbs.blegps.data.AppSettings
import at.htlybbs.blegps.data.GpsSourceMode
import at.htlybbs.blegps.data.MapStyle
import at.htlybbs.blegps.data.SettingsRepository
import at.htlybbs.blegps.data.ThemeMode
import at.htlybbs.blegps.data.TravelProfile
import at.htlybbs.blegps.location.GpsSourceSelector
import at.htlybbs.blegps.location.MockLocationManager
import at.htlybbs.blegps.location.PhoneLocationSource
import at.htlybbs.blegps.location.PositionFix
import at.htlybbs.blegps.location.SourceState
import at.htlybbs.blegps.model.BleDevice
import at.htlybbs.blegps.model.ProviderState
import at.htlybbs.blegps.navigation.LatLon
import at.htlybbs.blegps.navigation.NavigationController
import at.htlybbs.blegps.navigation.NavigationState
import at.htlybbs.blegps.navigation.NominatimSearch
import at.htlybbs.blegps.navigation.OsrmRouter
import at.htlybbs.blegps.navigation.Place
import at.htlybbs.blegps.service.VarioForegroundService
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID

/** Laufzeitberechtigungen ab Android 12 (Benachrichtigungen erst ab Android 13). */
val REQUIRED_PERMISSIONS: List<String> = buildList {
    add(Manifest.permission.BLUETOOTH_SCAN)
    add(Manifest.permission.BLUETOOTH_CONNECT)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}

fun permissionLabel(permission: String): String = when (permission) {
    Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT -> "Geräte in der Nähe (Bluetooth)"
    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION -> "Standort (genau)"
    Manifest.permission.POST_NOTIFICATIONS -> "Benachrichtigungen"
    else -> permission
}

/** Ergebnis der Einrichtungsprüfung; wird bei jeder Rückkehr in die App neu ermittelt. */
data class SetupStatus(
    val missingPermissions: List<String> = emptyList(),
    val bluetoothEnabled: Boolean = false,
    val locationEnabled: Boolean = false,
    val developerOptionsEnabled: Boolean = false,
    val mockAppSelected: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val playServicesAvailable: Boolean = false,
) {
    val complete: Boolean
        get() = missingPermissions.isEmpty() && bluetoothEnabled && locationEnabled && mockAppSelected
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Application get() = getApplication()
    private val settingsRepository = SettingsRepository.get(application)

    val settings: StateFlow<AppSettings> = settingsRepository.settings
    val provider: StateFlow<ProviderState> = VarioForegroundService.state
    val scanner = BleScanner(application)

    private val _setup = MutableStateFlow(SetupStatus())
    val setup: StateFlow<SetupStatus> = _setup.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var autoConnectChecked = false

    // ---------- Zentrale Positionsquelle für Karte und Navigation (unabhängig von Mock Location) ----------

    private val phone = PhoneLocationSource(application)
    val phoneBlockedByMock: StateFlow<Boolean> = phone.blockedByMock
    private var uiVisible = false

    private val ticker = flow {
        while (true) {
            emit(SystemClock.elapsedRealtime())
            delay(1_000)
        }
    }

    /** Externe Position aus dem Service (BLE -> Parser), unabhängig davon, ob Mock Location aktiv ist. */
    private val externalFix = provider.toExternalFix()

    val source: StateFlow<SourceState> = combine(externalFix, phone.fix, settings, ticker) { ext, ph, s, _ ->
        GpsSourceSelector.select(s.sourceMode, ext, ph, SystemClock.elapsedRealtime())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SourceState(null, false, "Kein GPS-Signal"))

    // ---------- Luftraum ----------

    private val airspaceRepo = AirspaceRepository.get(application)
    val airspaceData: StateFlow<AirspaceData> = airspaceRepo.data
    private val airspaceTracker = AirspaceAlertTracker()

    /**
     * Lufträume um die gerade verwendete Position (XC Tracer oder Smartphone), nur bei aktueller Position.
     * Unabhängig von Mock Location; der Hintergrunddienst prüft die Tracer-Position zusätzlich für Benachrichtigungen.
     */
    val airspaceAlerts: StateFlow<List<AirspaceAlert>> = combine(source, airspaceRepo.data, settings) { src, data, s ->
        val fix = src.usable
        if (!s.airspaceWarnings || fix == null) emptyList()
        else AirspaceMonitor.check(data.airspaces, LatLon(fix.latitude, fix.longitude), fix.altitudeM, s.warnDistanceM.toDouble())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ---------- Navigation ----------

    val navigation = NavigationController(OsrmRouter())
    val navState: StateFlow<NavigationState> = navigation.state
    private val placeSearch = NominatimSearch()

    private val _searchResults = MutableStateFlow<List<Place>>(emptyList())
    val searchResults: StateFlow<List<Place>> = _searchResults.asStateFlow()
    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()
    private var searchJob: Job? = null

    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()
    private val connectivity = application.getSystemService(ConnectivityManager::class.java)
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            _online.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

        override fun onLost(network: Network) {
            _online.value = false
        }
    }

    init {
        _online.value = connectivity?.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        runCatching { connectivity?.registerDefaultNetworkCallback(networkCallback) }
        // Jede neue (oder veraltete) Position an die Navigation weitergeben; bei Routenabweichung neu berechnen
        viewModelScope.launch {
            source.collect { src ->
                val fix = src.usable
                val position = fix?.let { LatLon(it.latitude, it.longitude) }
                val now = SystemClock.elapsedRealtime()
                if (navigation.update(position, fix != null, now) && position != null) {
                    // eigene Coroutine: Positionen laufen weiter, während die neue Route geladen wird
                    launch { navigation.reroute(position, settings.value.travelProfile, now) }
                }
            }
        }
        // Smartphone-GPS nur bei Bedarf: Quelle erlaubt es und die Oberfläche ist sichtbar
        viewModelScope.launch { settings.collect { updatePhoneSource() } }
        // Luftraumdaten laden und wöchentlich aktualisieren (eingebauter Stand gilt bis dahin)
        viewModelScope.launch {
            airspaceRepo.load()
            if (_online.value) airspaceRepo.updateIfOld()
        }
        // Neue Luftraumwarnungen spürbar machen. Läuft der Dienst, warnt er selbst (Vibration + Benachrichtigung,
        // auch bei ausgeschaltetem Bildschirm); sonst – also nur mit Smartphone-GPS – vibriert die App.
        viewModelScope.launch {
            airspaceAlerts.collect { alerts ->
                val fresh = airspaceTracker.update(alerts.filter { it.airspace.category.alarm }, SystemClock.elapsedRealtime())
                if (fresh.isNotEmpty() && !provider.value.running && uiVisible) vibrate()
            }
        }
    }

    /** Von der Activity: Oberfläche sichtbar bzw. verdeckt (Akku: Smartphone-GPS nur im Vordergrund). */
    fun updateAirspace() {
        viewModelScope.launch {
            airspaceRepo.update()?.let(::showMessage) ?: showMessage("Luftraumdaten aktualisiert (Stand ${airspaceRepo.data.value.dateText})")
        }
    }

    fun setShowAirspace(show: Boolean) = settingsRepository.update { it.copy(showAirspace = show) }

    fun setAirspaceWarnings(enabled: Boolean) = settingsRepository.update { it.copy(airspaceWarnings = enabled) }

    fun setWarnDistance(meters: Int) = settingsRepository.update { it.copy(warnDistanceM = meters) }

    private fun vibrate() {
        val vibrator = app.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        runCatching { vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 250, 500, 250, 500), -1)) }
    }

    fun setUiVisible(visible: Boolean) {
        uiVisible = visible
        updatePhoneSource()
    }

    private fun updatePhoneSource() {
        if (uiVisible && settings.value.sourceMode != GpsSourceMode.EXTERNAL) phone.start() else phone.stop()
    }

    fun search(query: String) {
        if (query.isBlank()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _searching.value = true
            try {
                val near = source.value.fix?.let { LatLon(it.latitude, it.longitude) }
                val results = placeSearch.search(query, near)
                _searchResults.value = results
                if (results.isEmpty()) showMessage("Keine Treffer für „$query“")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(NavigationController.userMessage(e))
            } finally {
                _searching.value = false
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchResults.value = emptyList()
    }

    /** Ziel aus der Suche oder per Tippen auf die Karte wählen; die Route wird sofort berechnet. */
    fun selectDestination(place: Place) {
        clearSearch()
        navigation.selectDestination(place)
        calculateRoute()
    }

    fun selectMapPoint(lat: Double, lon: Double) = selectDestination(
        Place("Gewählter Punkt", String.format(Locale.GERMANY, "%.5f, %.5f", lat, lon), LatLon(lat, lon))
    )

    fun calculateRoute() {
        viewModelScope.launch {
            val from = source.value.usable?.let { LatLon(it.latitude, it.longitude) }
            navigation.calculateRoute(from, settings.value.travelProfile, SystemClock.elapsedRealtime())
        }
    }

    fun startNavigation() = navigation.startNavigation()

    fun stopNavigation() = navigation.stop()

    fun setTravelProfile(profile: TravelProfile) {
        settingsRepository.update { it.copy(travelProfile = profile) }
        if (navState.value.destination != null && !navState.value.navigating) calculateRoute()
    }

    fun setSourceMode(mode: GpsSourceMode) = settingsRepository.update { it.copy(sourceMode = mode) }

    fun setThemeMode(mode: ThemeMode) = settingsRepository.update { it.copy(themeMode = mode) }

    fun setMapStyle(style: MapStyle) = settingsRepository.update { it.copy(mapStyle = style) }

    fun setMapRotate(rotate: Boolean) = settingsRepository.update { it.copy(mapRotate = rotate) }

    fun setShowTerrain(show: Boolean) = settingsRepository.update { it.copy(showTerrain = show) }

    fun setTiltView(tilt: Boolean) = settingsRepository.update { it.copy(tiltView = tilt) }

    fun setHeightMap(on: Boolean) = settingsRepository.update { it.copy(heightMap = on) }

    fun setPacketLogging(enabled: Boolean) = settingsRepository.update { it.copy(packetLogging = enabled) }

    fun setOnboardingDone(done: Boolean) = settingsRepository.update { it.copy(onboardingDone = done) }

    fun refreshSetup() {
        _setup.value = checkSetup(app)
    }

    fun showMessage(text: String) {
        _message.value = text
    }

    fun consumeMessage() {
        _message.value = null
    }

    /** Einmal pro App-Start (Zusatzziel laut Projekthandbuch): automatisch verbinden, wenn eingestellt. */
    fun autoConnectOnce() {
        if (autoConnectChecked) return
        autoConnectChecked = true
        val s = settings.value
        if (s.autoConnect && s.deviceAddress != null && !provider.value.running) connect()
    }

    fun startScan() = scanner.start()

    fun stopScan() = scanner.stop()

    fun selectDevice(device: BleDevice) {
        settingsRepository.update { it.copy(deviceAddress = device.address, deviceName = device.name) }
    }

    fun connect() {
        val s = settings.value
        val address = s.deviceAddress ?: return showMessage("Bitte zuerst im Reiter „Geräte“ ein Gerät auswählen")
        refreshSetup()
        val setup = _setup.value
        // Ohne diese Voraussetzungen würde startForeground() im Service mit einer SecurityException scheitern
        if (Manifest.permission.BLUETOOTH_CONNECT in setup.missingPermissions) {
            return showMessage("Berechtigung „Geräte in der Nähe“ fehlt – siehe Einrichtung")
        }
        if (!setup.bluetoothEnabled) return showMessage("Bluetooth ist ausgeschaltet")
        scanner.stop()   // gleichzeitiger Scan verlangsamt den Verbindungsaufbau
        try {
            VarioForegroundService.connect(app, address, s.deviceName)
        } catch (e: IllegalStateException) {   // z. B. ForegroundServiceStartNotAllowedException
            showMessage("Dienst konnte nicht gestartet werden: ${e.message}")
        }
    }

    fun disconnect() = VarioForegroundService.stop(app)

    fun setMockEnabled(enabled: Boolean) {
        settingsRepository.update { it.copy(mockEnabled = enabled) }
        if (enabled && !provider.value.running && settings.value.deviceAddress != null) connect()
    }

    fun setFusedEnabled(enabled: Boolean) = settingsRepository.update { it.copy(fusedEnabled = enabled) }

    fun setRawLogging(enabled: Boolean) = settingsRepository.update { it.copy(rawLogging = enabled) }

    fun setAutoConnect(enabled: Boolean) = settingsRepository.update { it.copy(autoConnect = enabled) }

    /** Manuelle Wahl der Empfangs-Characteristic (null = automatisch); wirkt sofort per Neuverbindung. */
    fun useCharacteristic(uuid: UUID?) {
        val address = settings.value.deviceAddress ?: return
        settingsRepository.setCharacteristicFor(address, uuid)
        if (provider.value.running) connect()
    }

    fun logFiles(): List<File> = VarioForegroundService.logDirectory(app).listFiles()
        ?.filter { it.isFile }
        ?.sortedByDescending { it.lastModified() }
        .orEmpty()

    fun deleteLogs() {
        val active = provider.value.rawLogFile
        val deleted = logFiles().count { it.path != active && it.delete() }
        showMessage("$deleted Log-Datei(en) gelöscht" + if (active != null) " – die aktive Datei bleibt bestehen" else "")
    }

    override fun onCleared() {
        scanner.stop()
        phone.stop()
        runCatching { connectivity?.unregisterNetworkCallback(networkCallback) }
    }
}

/** Nur gültige Positionen des Service, mit Empfangszeit; ohne Position null. */
private fun StateFlow<ProviderState>.toExternalFix() = map { p ->
    val position = p.lastPosition
    val at = p.lastPositionAtMs
    if (p.running && position != null && at != null) PositionFix.external(position, at) else null
}

private fun checkSetup(context: Context): SetupStatus = SetupStatus(
    missingPermissions = REQUIRED_PERMISSIONS.filter {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    },
    bluetoothEnabled = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true,
    locationEnabled = (context.getSystemService(Context.LOCATION_SERVICE) as LocationManager).isLocationEnabled,
    developerOptionsEnabled = Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1,
    mockAppSelected = MockLocationManager.isSelectedMockApp(context),
    ignoringBatteryOptimizations = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .isIgnoringBatteryOptimizations(context.packageName),
    playServicesAvailable = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS,
)
