package at.htlybbs.blegps.model

/** Zustand der BLE-Verbindung, wie er in der Oberfläche angezeigt wird. */
sealed interface ConnectionState {
    val label: String

    data object Disconnected : ConnectionState {
        override val label = "Getrennt"
    }

    data class Connecting(val attempt: Int) : ConnectionState {
        override val label get() = if (attempt <= 1) "Verbinde …" else "Verbinde (Versuch $attempt) …"
    }

    data object DiscoveringServices : ConnectionState {
        override val label = "Verbunden – lese GATT-Services …"
    }

    data object EnablingNotifications : ConnectionState {
        override val label = "Aktiviere Notifications …"
    }

    data object Receiving : ConnectionState {
        override val label = "Verbunden – Notifications aktiv"
    }

    data class WaitingToReconnect(val attempt: Int, val delayMs: Long) : ConnectionState {
        override val label get() = "Verbindung verloren – Versuch $attempt in ${delayMs / 1000} s"
    }

    /** Hintergrund-Verbindung des Bluetooth-Stacks: verbindet selbst, sobald das Gerät wieder erreichbar ist. */
    data object WaitingForDevice : ConnectionState {
        override val label = "Verbindung verloren – verbinde automatisch, sobald das Gerät erreichbar ist"
    }

    /** Fehler, bei dem ein automatischer Neuversuch nichts bringt (z. B. fehlende Berechtigung). */
    data class Failed(val message: String) : ConnectionState {
        override val label get() = "Fehler: $message"
    }
}
