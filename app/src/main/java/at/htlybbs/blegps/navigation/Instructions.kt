package at.htlybbs.blegps.navigation

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Übersetzt die OSRM-Manöver (maneuver.type/modifier, siehe OSRM-API-Dokumentation "StepManeuver") in deutsche
 * Abbiegehinweise. Es wird nichts hinzugefügt, was nicht in der Antwort des Routingdienstes steht.
 */
object Instructions {

    fun text(step: RouteStep): String {
        val direction = direction(step.modifier)
        val street = streetName(step)
        val onto = street?.let { " auf $it" } ?: ""
        return when (step.type) {
            "depart" -> "Starten" + (street?.let { " auf $it" } ?: "")
            "arrive" -> when (step.modifier) {
                "left", "slight left", "sharp left" -> "Ziel erreicht – es liegt links"
                "right", "slight right", "sharp right" -> "Ziel erreicht – es liegt rechts"
                else -> "Ziel erreicht"
            }
            "roundabout", "rotary" -> step.exit?.let { "Im Kreisverkehr die $it. Ausfahrt nehmen$onto" } ?: "In den Kreisverkehr fahren$onto"
            "exit roundabout", "exit rotary" -> "Kreisverkehr verlassen$onto"
            "roundabout turn" -> "Am Kreisverkehr $direction$onto"
            "merge" -> "Einfädeln$onto"
            "on ramp" -> "Auffahrt nehmen$onto"
            "off ramp" -> "Ausfahrt nehmen$onto"
            "fork" -> "An der Gabelung ${keep(step.modifier)}$onto"
            "end of road" -> "Am Straßenende $direction$onto"
            "continue", "new name", "notification", "use lane" -> when (step.modifier) {
                null, "straight" -> "Weiter geradeaus$onto"
                "uturn" -> "Wenden$onto"
                else -> "${keep(step.modifier).replaceFirstChar { it.titlecase(Locale.GERMANY) }}$onto"
            }
            else -> when (step.modifier) {   // "turn" und unbekannte Typen
                null, "straight" -> "Geradeaus$onto"
                "uturn" -> "Wenden$onto"
                else -> "${direction.replaceFirstChar { it.titlecase(Locale.GERMANY) }}$onto"
            }
        }
    }

    /** Kurzform für das Symbol: links, rechts, geradeaus, wenden, kreisverkehr, ziel. */
    fun symbol(step: RouteStep): String = when {
        step.type == "arrive" -> "ziel"
        step.type == "roundabout" || step.type == "rotary" -> "kreisverkehr"
        step.modifier == "uturn" -> "wenden"
        step.modifier == "sharp left" -> "scharf links"
        step.modifier == "left" -> "links"
        step.modifier == "slight left" -> "leicht links"
        step.modifier == "sharp right" -> "scharf rechts"
        step.modifier == "right" -> "rechts"
        step.modifier == "slight right" -> "leicht rechts"
        else -> "geradeaus"
    }

    private fun direction(modifier: String?) = when (modifier) {
        "sharp left" -> "scharf links abbiegen"
        "left" -> "links abbiegen"
        "slight left" -> "leicht links abbiegen"
        "sharp right" -> "scharf rechts abbiegen"
        "right" -> "rechts abbiegen"
        "slight right" -> "leicht rechts abbiegen"
        "uturn" -> "wenden"
        else -> "geradeaus fahren"
    }

    private fun keep(modifier: String?) = when (modifier) {
        "sharp left", "left", "slight left" -> "links halten"
        "sharp right", "right", "slight right" -> "rechts halten"
        else -> "geradeaus halten"
    }

    private fun streetName(step: RouteStep): String? {
        val name = step.name.trim()
        val ref = step.ref?.trim().orEmpty()
        return when {
            name.isNotEmpty() && ref.isNotEmpty() -> "$name ($ref)"
            name.isNotEmpty() -> name
            ref.isNotEmpty() -> ref
            else -> null
        }
    }

    /** "245° WSW" – Kurs mit Himmelsrichtung (16 Richtungen). */
    fun course(deg: Double): String {
        val d = (deg.roundToInt() % 360 + 360) % 360
        return "$d° ${COMPASS[((d + 11.25) / 22.5).toInt() % 16]}"
    }

    private val COMPASS = listOf("N", "NNO", "NO", "ONO", "O", "OSO", "SO", "SSO", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

    /** "350 m", "1,2 km", "12 km". */
    fun distance(meters: Double): String = when {
        meters < 1_000 -> "${(Math.round(meters / 10.0) * 10).coerceAtLeast(0)} m"
        meters < 10_000 -> String.format(Locale.GERMANY, "%.1f km", meters / 1000)
        else -> "${Math.round(meters / 1000)} km"
    }

    /** "4 min", "1 h 05 min". */
    fun duration(seconds: Double): String {
        val minutes = Math.round(seconds / 60.0).coerceAtLeast(if (seconds > 0) 1 else 0)
        return if (minutes < 60) "$minutes min" else String.format(Locale.GERMANY, "%d h %02d min", minutes / 60, minutes % 60)
    }
}
