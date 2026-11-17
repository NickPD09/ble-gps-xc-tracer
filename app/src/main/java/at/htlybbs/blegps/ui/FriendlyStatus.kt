package at.htlybbs.blegps.ui

import at.htlybbs.blegps.model.ConnectionState
import at.htlybbs.blegps.model.ProviderState

enum class StatusLevel { IDLE, BUSY, OK, WARN, ERROR }

/** Verständliche Statuszeile für Nutzer ohne Technikkenntnisse, mit konkretem Lösungsvorschlag. */
data class UserStatus(val title: String, val hint: String? = null, val level: StatusLevel)

/**
 * Übersetzt den technischen Zustand in eine kurze Meldung („Warte auf GPS-Signal …“, „GPS bereit – 9 Satelliten“).
 * Reine Funktion, daher per JUnit testbar.
 */
fun friendlyStatus(p: ProviderState, hasDevice: Boolean): UserStatus {
    if (!p.running) {
        return if (hasDevice) UserStatus("Nicht verbunden", "Tippe auf „Verbinden“, um den XC Tracer zu nutzen.", StatusLevel.IDLE)
        else UserStatus("Kein Gerät ausgewählt", "Im Reiter „Geräte“ nach dem XC Tracer suchen.", StatusLevel.IDLE)
    }
    return when (val c = p.connection) {
        ConnectionState.Disconnected -> UserStatus("Getrennt", "Tippe auf „Verbinden“.", StatusLevel.IDLE)
        is ConnectionState.Connecting -> UserStatus(
            if (c.attempt <= 1) "Verbinde mit dem Gerät …" else "Verbinde … (Versuch ${c.attempt})",
            "Der XC Tracer muss eingeschaltet und in der Nähe sein.",
            StatusLevel.BUSY,
        )
        ConnectionState.DiscoveringServices, ConnectionState.EnablingNotifications ->
            UserStatus("Bluetooth-Verbindung hergestellt", "Datenempfang wird eingerichtet …", StatusLevel.BUSY)
        is ConnectionState.WaitingToReconnect, ConnectionState.WaitingForDevice -> UserStatus(
            "Verbindung verloren – Wiederverbindung läuft",
            "Gerät eingeschaltet und in Reichweite lassen. Die App verbindet sich automatisch.",
            StatusLevel.WARN,
        )
        is ConnectionState.Failed -> UserStatus("Verbindung nicht möglich", failureHint(c.message), StatusLevel.ERROR)
        ConnectionState.Receiving -> when {
            p.fixValid -> UserStatus(
                p.lastPosition?.satellites?.let { "GPS bereit – $it Satelliten" } ?: "GPS bereit",
                "Externer GPS-Standort aktiv",
                StatusLevel.OK,
            )
            p.noDataHint != null -> UserStatus("Keine GPS-Daten vom Gerät", p.noDataHint, StatusLevel.WARN)
            else -> UserStatus(
                "Warte auf GPS-Signal …",
                "Verbunden. Der Tracer braucht freie Sicht zum Himmel; der erste Fix kann einige Minuten dauern.",
                StatusLevel.BUSY,
            )
        }
    }
}

/** Technische Fehlertexte aus BleConnectionManager in Handlungsanweisungen übersetzen. */
private fun failureHint(message: String): String = when {
    "Berechtigung" in message -> "Unter Einstellungen → Berechtigungen „Geräte in der Nähe“ erlauben."
    "ausgeschaltet" in message -> "Bluetooth einschalten und erneut verbinden."
    "Notify-Characteristic" in message ->
        "Das Gerät bietet keinen bekannten Datenkanal. Ist es der XC Tracer? Details im Expertenbereich (GPS-Daten)."
    "Geräteadresse" in message -> "Das Gerät im Reiter „Geräte“ neu suchen und auswählen."
    else -> message
}
