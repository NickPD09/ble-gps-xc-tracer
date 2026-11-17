package at.htlybbs.blegps.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import java.util.UUID

/** Welche Positionsquelle Karte und Navigation verwenden. */
enum class GpsSourceMode(val label: String) {
    AUTO("Automatisch"),
    EXTERNAL("Nur externes GPS"),
    PHONE("Nur Smartphone-GPS"),
}

enum class ThemeMode(val label: String) { DARK("Dunkel"), LIGHT("Hell"), SYSTEM("Wie System") }

/** Kartenstile von OpenFreeMap (kostenlos, ohne API-Key). */
enum class MapStyle(val label: String, val url: String) {
    AUTO("Passend zum Design", ""),
    LIBERTY("Standard", "https://tiles.openfreemap.org/styles/liberty"),
    POSITRON("Hell, schlicht", "https://tiles.openfreemap.org/styles/positron"),
    DARK("Dunkel", "https://tiles.openfreemap.org/styles/dark"),
}

/** Fortbewegungsart für die Routenberechnung (je ein OSRM-Server der FOSSGIS). */
enum class TravelProfile(val label: String, val server: String) {
    CAR("Auto", "routed-car"),
    BIKE("Fahrrad", "routed-bike"),
    FOOT("Zu Fuß", "routed-foot"),
    DIRECT("Luftlinie", ""),   // gerade Linie zum Ziel, ohne Routingdienst
}

data class AppSettings(
    val deviceAddress: String? = null,
    val deviceName: String? = null,
    val mockEnabled: Boolean = false,
    val fusedEnabled: Boolean = true,
    val rawLogging: Boolean = false,   // aus Datenschutzgründen standardmäßig aus
    val autoConnect: Boolean = false,
    val packetLogging: Boolean = false,   // Diagnosemodus: jedes BLE-Paket als Hex ins Log
    val sourceMode: GpsSourceMode = GpsSourceMode.AUTO,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val mapStyle: MapStyle = MapStyle.AUTO,
    val mapRotate: Boolean = false,       // Karte in Bewegungsrichtung drehen statt Norden oben
    val showTerrain: Boolean = true,      // Höhenfarben und Schattierung
    val tiltView: Boolean = false,        // geneigte Kartenansicht (Perspektive, kein echtes 3D)
    val heightMap: Boolean = false,       // Höhenkarte: kräftige Farben je Höhenstufe mit Legende
    val showAirspace: Boolean = true,     // Lufträume auf der Karte
    val airspaceWarnings: Boolean = true, // Warnung bei Annäherung
    val warnDistanceM: Int = 2_000,       // Warnabstand zum Luftraumrand
    val travelProfile: TravelProfile = TravelProfile.CAR,
    val onboardingDone: Boolean = false,
)

/**
 * Dauerhafte Einstellungen in SharedPreferences, eine Instanz pro Prozess.
 * Oberfläche und Service beobachten denselben StateFlow. Positionen werden bewusst nicht gespeichert.
 */
class SettingsRepository private constructor(context: Context) {

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val s = _settings.updateAndGet(transform)
        prefs.edit {
            putString(KEY_ADDRESS, s.deviceAddress)
            putString(KEY_NAME, s.deviceName)
            putBoolean(KEY_MOCK, s.mockEnabled)
            putBoolean(KEY_FUSED, s.fusedEnabled)
            putBoolean(KEY_RAW_LOG, s.rawLogging)
            putBoolean(KEY_AUTO_CONNECT, s.autoConnect)
            putBoolean(KEY_PACKET_LOG, s.packetLogging)
            putString(KEY_SOURCE, s.sourceMode.name)
            putString(KEY_THEME, s.themeMode.name)
            putString(KEY_MAP_STYLE, s.mapStyle.name)
            putBoolean(KEY_MAP_ROTATE, s.mapRotate)
            putBoolean(KEY_TERRAIN, s.showTerrain)
            putBoolean(KEY_TILT, s.tiltView)
            putBoolean(KEY_HEIGHT_MAP, s.heightMap)
            putBoolean(KEY_AIRSPACE, s.showAirspace)
            putBoolean(KEY_AIRSPACE_WARN, s.airspaceWarnings)
            putInt(KEY_WARN_DISTANCE, s.warnDistanceM)
            putString(KEY_PROFILE, s.travelProfile.name)
            putBoolean(KEY_ONBOARDING, s.onboardingDone)
        }
    }

    /** Manuell gewählte Empfangs-Characteristic für ein Gerät, null = automatisch wählen. */
    fun characteristicFor(address: String): UUID? =
        prefs.getString(KEY_CHARACTERISTIC + address, null)?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    fun setCharacteristicFor(address: String, uuid: UUID?) = prefs.edit {
        if (uuid == null) remove(KEY_CHARACTERISTIC + address) else putString(KEY_CHARACTERISTIC + address, uuid.toString())
    }

    private fun load() = AppSettings(
        deviceAddress = prefs.getString(KEY_ADDRESS, null),
        deviceName = prefs.getString(KEY_NAME, null),
        mockEnabled = prefs.getBoolean(KEY_MOCK, false),
        fusedEnabled = prefs.getBoolean(KEY_FUSED, true),
        rawLogging = prefs.getBoolean(KEY_RAW_LOG, false),
        autoConnect = prefs.getBoolean(KEY_AUTO_CONNECT, false),
        packetLogging = prefs.getBoolean(KEY_PACKET_LOG, false),
        sourceMode = enumOr(prefs.getString(KEY_SOURCE, null), GpsSourceMode.AUTO),
        themeMode = enumOr(prefs.getString(KEY_THEME, null), ThemeMode.DARK),
        mapStyle = enumOr(prefs.getString(KEY_MAP_STYLE, null), MapStyle.AUTO),
        mapRotate = prefs.getBoolean(KEY_MAP_ROTATE, false),
        showTerrain = prefs.getBoolean(KEY_TERRAIN, true),
        tiltView = prefs.getBoolean(KEY_TILT, false),
        heightMap = prefs.getBoolean(KEY_HEIGHT_MAP, false),
        showAirspace = prefs.getBoolean(KEY_AIRSPACE, true),
        airspaceWarnings = prefs.getBoolean(KEY_AIRSPACE_WARN, true),
        warnDistanceM = prefs.getInt(KEY_WARN_DISTANCE, 2_000),
        travelProfile = enumOr(prefs.getString(KEY_PROFILE, null), TravelProfile.CAR),
        // Wer die App schon eingerichtet hat (Gerät gewählt), sieht den Assistenten nicht erneut
        onboardingDone = prefs.getBoolean(KEY_ONBOARDING, prefs.contains(KEY_ADDRESS)),
    )

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    companion object {
        private const val KEY_ADDRESS = "device_address"
        private const val KEY_NAME = "device_name"
        private const val KEY_MOCK = "mock_enabled"
        private const val KEY_FUSED = "fused_enabled"
        private const val KEY_RAW_LOG = "raw_logging"
        private const val KEY_AUTO_CONNECT = "auto_connect"
        private const val KEY_CHARACTERISTIC = "characteristic_"
        private const val KEY_PACKET_LOG = "packet_logging"
        private const val KEY_SOURCE = "source_mode"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_MAP_STYLE = "map_style"
        private const val KEY_MAP_ROTATE = "map_rotate"
        private const val KEY_TERRAIN = "show_terrain"
        private const val KEY_TILT = "tilt_view"
        private const val KEY_HEIGHT_MAP = "height_map"
        private const val KEY_AIRSPACE = "show_airspace"
        private const val KEY_AIRSPACE_WARN = "airspace_warnings"
        private const val KEY_WARN_DISTANCE = "warn_distance_m"
        private const val KEY_PROFILE = "travel_profile"
        private const val KEY_ONBOARDING = "onboarding_done"

        @Volatile
        private var instance: SettingsRepository? = null

        fun get(context: Context): SettingsRepository = instance ?: synchronized(this) {
            instance ?: SettingsRepository(context.applicationContext).also { instance = it }
        }
    }
}
