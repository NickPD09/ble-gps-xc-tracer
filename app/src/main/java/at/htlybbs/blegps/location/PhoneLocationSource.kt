package at.htlybbs.blegps.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.LocationListenerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Internes Smartphone-GPS als Fallback für Karte und Navigation. Läuft nur, solange die Oberfläche es braucht.
 *
 * Wichtig: Ist Mock Location aktiv, liefert der GPS-Provider die simulierten Positionen DIESER App.
 * Solche Positionen (Location.isMock) werden verworfen – sonst würde der XC Tracer als "Smartphone-GPS" erscheinen.
 */
class PhoneLocationSource(private val context: Context) {

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val _fix = MutableStateFlow<PositionFix?>(null)
    val fix: StateFlow<PositionFix?> = _fix.asStateFlow()

    private val _blockedByMock = MutableStateFlow(false)
    val blockedByMock: StateFlow<Boolean> = _blockedByMock.asStateFlow()

    private var running = false

    // Compat: bis Android 10 sind onProviderDisabled/-Enabled/onStatusChanged abstrakt – ein reines Lambda stürzt dort ab
    private val listener = LocationListenerCompat { location -> onLocation(location) }

    /** @return null bei Erfolg, sonst der Grund, warum das Smartphone-GPS nicht verfügbar ist */
    @SuppressLint("MissingPermission")   // wird direkt davor geprüft
    fun start(): String? {
        if (running) return null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return "Standortberechtigung fehlt"
        }
        return try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, INTERVAL_MS, 0f, listener, Looper.getMainLooper())
            running = true
            null
        } catch (e: SecurityException) {
            "Standortzugriff verweigert"
        } catch (e: IllegalArgumentException) {
            "Smartphone-GPS nicht vorhanden"
        }
    }

    fun stop() {
        if (!running) return
        running = false
        locationManager.removeUpdates(listener)
    }

    private fun onLocation(location: Location) {
        if (LocationCompat.isMock(location)) {
            _blockedByMock.value = true
            return
        }
        _blockedByMock.value = false
        // Alter der Messung aus der monotonen Uhr; so gilt auch eine verspätet zugestellte Position korrekt als alt
        val ageMs = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000
        _fix.value = PositionFix(
            source = FixSource.PHONE,
            latitude = location.latitude,
            longitude = location.longitude,
            receivedAtMs = SystemClock.elapsedRealtime() - ageMs.coerceAtLeast(0),
            altitudeM = mslAltitude(location),
            speedMps = location.speed.toDouble().takeIf { location.hasSpeed() },
            bearingDeg = location.bearing.toDouble().takeIf { location.hasBearing() },
            accuracyM = location.accuracy.takeIf { location.hasAccuracy() },
        )
    }

    /**
     * Höhe über Meer. Location.altitude ist die Ellipsoidhöhe (in Österreich ca. 45–50 m über MSL); ab Android 14
     * liefert das System die Meereshöhe direkt. Sonst bleibt die Ellipsoidhöhe – die Luftraumprüfung hat dafür Puffer.
     */
    private fun mslAltitude(location: Location): Double? = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude() -> location.mslAltitudeMeters
        location.hasAltitude() -> location.altitude
        else -> null
    }

    private companion object {
        const val INTERVAL_MS = 1_000L
    }
}
