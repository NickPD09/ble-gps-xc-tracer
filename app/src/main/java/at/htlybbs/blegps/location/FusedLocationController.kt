package at.htlybbs.blegps.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices

/**
 * Optional: versetzt zusätzlich den Fused Location Provider der Google-Play-Dienste in den Mock-Modus.
 * Google Maps bezieht Standorte in der Regel über den Fused Provider. Ohne Play-Dienste bleibt der
 * Test-Provider aus [MockLocationManager] eigenständig nutzbar.
 *
 * Die Play-Dienste antworten asynchron; Fehler kommen über [onError] (auf dem Main-Thread) zurück.
 */
class FusedLocationController(private val context: Context, private val onError: (String) -> Unit) {

    @Volatile
    private var client: FusedLocationProviderClient? = null

    @Volatile
    private var errorReported = false

    val isActive: Boolean get() = client != null

    fun isAvailable(): Boolean =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

    /** @return null bei Erfolg, sonst der Grund, warum der Fused Provider nicht gemockt wird */
    @SuppressLint("MissingPermission")   // wird direkt davor geprüft
    fun start(): String? {
        if (client != null) return null
        if (!isAvailable()) return "Google-Play-Dienste nicht verfügbar – nur Test-Provider aktiv"
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return "Standortberechtigung fehlt – Fused Provider wird nicht gemockt"
        }
        return try {
            val c = LocationServices.getFusedLocationProviderClient(context)
            errorReported = false
            client = c
            c.setMockMode(true).addOnFailureListener { e ->
                client = null
                report("Fused-Mock-Modus abgelehnt: ${e.message}")
            }
            null
        } catch (e: SecurityException) {
            client = null
            "Fused-Mock-Modus nicht erlaubt: ${e.message}"
        }
    }

    @SuppressLint("MissingPermission")
    fun push(location: Location) {
        val c = client ?: return
        try {
            c.setMockLocation(location).addOnFailureListener { e -> report("Fused Provider lehnt Position ab: ${e.message}") }
        } catch (e: SecurityException) {
            report("Fused-Mock nicht erlaubt: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        val c = client ?: return
        client = null
        try {
            c.setMockMode(false)
        } catch (e: SecurityException) {
            // Freigabe bereits entzogen: es gibt nichts mehr zurückzusetzen
        }
    }

    /** Fehler nur einmal melden statt bei jeder Position (bis zu zehnmal pro Sekunde). */
    private fun report(message: String) {
        if (errorReported) return
        errorReported = true
        onError(message)
    }
}
