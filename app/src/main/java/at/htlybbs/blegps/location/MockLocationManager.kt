package at.htlybbs.blegps.location

import android.app.AppOpsManager
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Process
import android.os.SystemClock
import at.htlybbs.blegps.model.GpsPosition

/**
 * Speist Positionen über einen Test-Provider für [LocationManager.GPS_PROVIDER] in Android ein.
 * Voraussetzung: Diese App ist in den Entwickleroptionen als "App für simulierte Standorte" ausgewählt.
 * Alle Methoden auf dem Worker-Thread des Service aufrufen.
 */
class MockLocationManager(private val context: Context) {

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    var isActive = false
        private set

    /** Legt den Test-Provider an. @return null bei Erfolg, sonst eine verständliche Fehlermeldung */
    fun start(): String? {
        if (isActive) return null
        // Ohne Freigabe ignoriert Android die Aufrufe je nach Version still oder wirft – daher vorher prüfen
        if (!isSelectedMockApp(context)) return "App ist nicht als „App für simulierte Standorte“ ausgewählt"
        return try {
            // Rest eines abgebrochenen Laufs entfernen; wirft, wenn keiner existiert
            runCatching { locationManager.removeTestProvider(PROVIDER) }
            addTestProvider()
            locationManager.setTestProviderEnabled(PROVIDER, true)
            isActive = true
            null
        } catch (e: SecurityException) {
            "Android verweigert simulierte Standorte: ${e.message}"
        } catch (e: IllegalArgumentException) {
            "Test-Provider konnte nicht angelegt werden: ${e.message}"
        }
    }

    /** @return null bei Erfolg, sonst Fehlermeldung (der Provider gilt dann als inaktiv) */
    fun push(location: Location): String? {
        if (!isActive) return "Test-Provider nicht aktiv"
        return try {
            locationManager.setTestProviderLocation(PROVIDER, location)
            null
        } catch (e: SecurityException) {
            isActive = false
            "Freigabe für simulierte Standorte wurde entzogen"
        } catch (e: IllegalArgumentException) {
            isActive = false
            "Test-Provider existiert nicht mehr: ${e.message}"
        }
    }

    /** Entfernt den Test-Provider; danach liefert wieder das GPS des Handys. */
    fun stop() {
        if (!isActive) return
        isActive = false
        runCatching { locationManager.setTestProviderEnabled(PROVIDER, false) }
        runCatching { locationManager.removeTestProvider(PROVIDER) }
    }

    @Suppress("DEPRECATION")   // Android 10/11 kennen ProviderProperties noch nicht
    private fun addTestProvider() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        locationManager.addTestProvider(
            PROVIDER,
            ProviderProperties.Builder()
                .setHasSatelliteRequirement(true)
                .setHasAltitudeSupport(true)
                .setHasSpeedSupport(true)
                .setHasBearingSupport(true)
                .setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
                .setAccuracy(ProviderProperties.ACCURACY_FINE)
                .build(),
        )
    } else {
        // gleiche Eigenschaften: Netz, Satellit, Mobilfunk, Kosten, Höhe, Geschwindigkeit, Richtung, Strom, Genauigkeit
        locationManager.addTestProvider(PROVIDER, false, true, false, false, true, true, true, ProviderProperties.POWER_USAGE_LOW, ProviderProperties.ACCURACY_FINE)
    }

    companion object {
        val PROVIDER: String = LocationManager.GPS_PROVIDER

        /** Prüft per AppOps, ob die App in den Entwickleroptionen als Mock-App ausgewählt ist. */
        fun isSelectedMockApp(context: Context): Boolean = try {
            (context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager).unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), context.packageName,
            ) == AppOpsManager.MODE_ALLOWED
        } catch (e: SecurityException) {
            false
        }

        /** Baut das Android-Location-Objekt. Nur vorhandene Messwerte werden gesetzt, nichts wird ergänzt. */
        fun toLocation(p: GpsPosition): Location = Location(PROVIDER).apply {
            latitude = p.latitude
            longitude = p.longitude
            p.altitudeM?.let { altitude = it }
            p.speedMps?.let { speed = it.toFloat() }
            p.courseDeg?.let { bearing = it.toFloat() }
            accuracy = p.estimatedAccuracyM()
            // Empfangszeitpunkt: so gilt die Position genau dann als aktuell, wenn sie gerade empfangen wurde.
            // Die GNSS-Zeit des Trackers bleibt in GpsPosition erhalten und wird angezeigt.
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
    }
}
