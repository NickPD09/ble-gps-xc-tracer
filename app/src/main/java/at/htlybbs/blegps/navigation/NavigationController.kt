package at.htlybbs.blegps.navigation

import at.htlybbs.blegps.data.TravelProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class NavigationState(
    val destination: Place? = null,
    val route: Route? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val navigating: Boolean = false,
    val progress: RouteProgress? = null,
    val waitingForPosition: Boolean = false,   // Navigation läuft, aber gerade keine aktuelle Position (z. B. Reconnect)
    val offRoute: Boolean = false,
    val rerouting: Boolean = false,
    val arrived: Boolean = false,
)

/**
 * Ablauf der Navigation: Ziel wählen -> Route berechnen -> starten -> Fortschritt verfolgen -> beenden.
 * Ohne Android-Abhängigkeit; der Routingdienst wird übergeben, damit Tests einen Ersatz verwenden können.
 * Alle Methoden auf demselben Thread aufrufen (Main-Thread über viewModelScope).
 */
class NavigationController(private val router: Router) {

    private val _state = MutableStateFlow(NavigationState())
    val state: StateFlow<NavigationState> = _state.asStateFlow()

    private var offRouteCount = 0
    private var lastRouteAtMs = Long.MIN_VALUE / 2

    fun selectDestination(place: Place) {
        offRouteCount = 0
        _state.value = NavigationState(destination = place)
    }

    /** Berechnet die Route vom aktuellen Standort. [from] = null: keine aktuelle Position vorhanden. */
    suspend fun calculateRoute(from: LatLon?, profile: TravelProfile, nowMs: Long) {
        val destination = _state.value.destination ?: return
        if (from == null) {
            _state.update { it.copy(error = "Keine aktuelle Position – die Route kann erst mit GPS-Signal berechnet werden") }
            return
        }
        _state.update { it.copy(loading = true, error = null) }
        val result = runCatchingService { route(from, destination.location, profile) }
        lastRouteAtMs = nowMs
        _state.update { s ->
            // Inzwischen anderes Ziel gewählt oder abgebrochen: Ergebnis verwerfen
            if (s.destination != destination) return@update s
            result.fold(
                onSuccess = { s.copy(route = it, loading = false, progress = RouteTracker.progress(it, from)) },
                onFailure = { s.copy(loading = false, error = it.message) },
            )
        }
    }

    fun startNavigation() {
        if (_state.value.route == null) return
        offRouteCount = 0
        _state.update { it.copy(navigating = true, arrived = false, error = null) }
    }

    fun stop() {
        offRouteCount = 0
        _state.value = NavigationState()
    }

    /**
     * Neue Position während der Navigation. [fresh] = false (veraltete oder keine Position, z. B. während einer
     * Bluetooth-Wiederverbindung): Route und letzter Fortschritt bleiben, es wird nichts neu berechnet.
     * @return true, wenn die Route verlassen wurde und neu berechnet werden soll ([reroute] aufrufen)
     */
    fun update(position: LatLon?, fresh: Boolean, nowMs: Long): Boolean {
        val s = _state.value
        val planned = s.route ?: return false
        if (!s.navigating) return false
        if (position == null || !fresh) {
            if (!s.waitingForPosition) _state.value = s.copy(waitingForPosition = true)
            return false
        }
        val destination = s.destination?.location ?: planned.destination
        // Luftlinie gilt immer ab dem aktuellen Standort – daher nie „abseits der Route“
        val route = if (planned.direct && destination != null) Route.direct(position, destination) else planned
        val progress = RouteTracker.progress(route, position)
        val arrived = progress.remainingDistanceM < ARRIVED_M || (destination != null && Geo.distanceM(position, destination) < ARRIVED_M)
        if (arrived) {
            _state.value = s.copy(route = route, progress = progress, navigating = false, arrived = true, waitingForPosition = false, offRoute = false)
            return false
        }
        val off = progress.offRouteM > OFF_ROUTE_M
        offRouteCount = if (off) offRouteCount + 1 else 0
        _state.value = s.copy(route = route, progress = progress, waitingForPosition = false, offRoute = off)
        // Mehrere Positionen in Folge abseits und Mindestabstand zur letzten Berechnung (Nutzungsregeln des Dienstes)
        return off && offRouteCount >= OFF_ROUTE_FIXES && !s.rerouting && nowMs - lastRouteAtMs >= REROUTE_INTERVAL_MS
    }

    /** Neuberechnung ab [from]; schlägt sie fehl, bleibt die alte Route mit Hinweis bestehen. */
    suspend fun reroute(from: LatLon, profile: TravelProfile, nowMs: Long) {
        val destination = _state.value.destination ?: return
        _state.update { it.copy(rerouting = true) }
        lastRouteAtMs = nowMs   // schon vor der Anfrage: verhindert eine zweite parallele Neuberechnung
        val result = runCatchingService { route(from, destination.location, profile) }
        offRouteCount = 0
        _state.update { s ->
            if (s.destination != destination || !s.navigating) return@update s.copy(rerouting = false)
            result.fold(
                onSuccess = { s.copy(route = it, progress = RouteTracker.progress(it, from), rerouting = false, offRoute = false, error = null) },
                onFailure = { s.copy(rerouting = false, error = "Neuberechnung fehlgeschlagen: ${it.message}") },
            )
        }
    }

    private suspend fun route(from: LatLon, to: LatLon, profile: TravelProfile): Route =
        if (profile == TravelProfile.DIRECT) Route.direct(from, to) else router.route(from, to, profile)

    private suspend fun <T> runCatchingService(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(Exception(userMessage(e)))
    }

    companion object {
        const val ARRIVED_M = 25.0
        const val OFF_ROUTE_M = 50.0
        const val OFF_ROUTE_FIXES = 3
        const val REROUTE_INTERVAL_MS = 15_000L

        fun userMessage(e: Exception): String = when (e) {
            is ServiceException -> e.message ?: "Dienst nicht verfügbar"
            is UnknownHostException -> "Keine Internetverbindung – Suche und Routenberechnung brauchen Internet"
            is SocketTimeoutException -> "Zeitüberschreitung – Internetverbindung prüfen"
            is IOException -> "Dienst nicht erreichbar (${e.message})"
            else -> "Unerwarteter Fehler: ${e.message}"
        }
    }
}
