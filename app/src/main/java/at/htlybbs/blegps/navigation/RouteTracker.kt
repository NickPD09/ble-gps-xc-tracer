package at.htlybbs.blegps.navigation

/**
 * Fortschritt entlang einer Route für eine Position.
 * [nextStep] ist das nächste Manöver (z. B. "links abbiegen"), [distanceToNextM] die Strecke bis dorthin.
 */
data class RouteProgress(
    val stepIndex: Int,
    val nextStep: RouteStep?,
    val distanceToNextM: Double,
    val remainingDistanceM: Double,
    val remainingDurationS: Double,
    val offRouteM: Double,
)

object RouteTracker {

    /**
     * Sucht den nächstgelegenen Punkt auf der Routenlinie und rechnet von dort die Reststrecke.
     * Die Restzeit stammt aus den OSRM-Zeiten der Abschnitte; im aktuellen Abschnitt anteilig zur Reststrecke.
     */
    fun progress(route: Route, position: LatLon): RouteProgress {
        var bestStep = 0
        var bestSegment = 0
        var bestFraction = 0.0
        var bestDistance = Double.MAX_VALUE
        route.steps.forEachIndexed { i, step ->
            for (j in 0 until step.geometry.size - 1) {
                val (t, d) = Geo.project(position, step.geometry[j], step.geometry[j + 1])
                if (d < bestDistance) {
                    bestDistance = d
                    bestStep = i
                    bestSegment = j
                    bestFraction = t
                }
            }
        }
        if (bestDistance == Double.MAX_VALUE) {   // Route ohne Liniensegmente
            val end = route.destination
            val d = end?.let { Geo.distanceM(position, it) } ?: 0.0
            return RouteProgress(route.steps.lastIndex.coerceAtLeast(0), null, d, d, 0.0, d)
        }

        val step = route.steps[bestStep]
        val geometryLength = length(step.geometry)
        val seg = Geo.distanceM(step.geometry[bestSegment], step.geometry[bestSegment + 1])
        val inStep = (1 - bestFraction) * seg + length(step.geometry.subList(bestSegment + 1, step.geometry.size))
        val later = route.steps.drop(bestStep + 1)
        val stepShare = if (geometryLength > 0) inStep / geometryLength else 0.0
        return RouteProgress(
            stepIndex = bestStep,
            nextStep = later.firstOrNull(),
            distanceToNextM = inStep,
            remainingDistanceM = inStep + later.sumOf { length(it.geometry) },
            remainingDurationS = step.durationS * stepShare + later.sumOf { it.durationS },
            offRouteM = bestDistance,
        )
    }

    private fun length(points: List<LatLon>): Double = points.zipWithNext { a, b -> Geo.distanceM(a, b) }.sum()
}
