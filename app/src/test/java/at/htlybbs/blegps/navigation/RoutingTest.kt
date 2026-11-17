package at.htlybbs.blegps.navigation

import at.htlybbs.blegps.data.TravelProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Testdaten: echte Antwort des OSRM-Servers routing.openstreetmap.de (Fußweg in Ybbs, 20.10.2026)
 * und echte Nominatim-Antwort – siehe src/test/resources/fixtures.
 */
class RoutingTest {

    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name")!!.readText()

    private val route = OsrmRouter.parse(fixture("osrm_route_foot.json"))

    @Test
    fun `OSRM-Antwort wird vollstaendig uebernommen`() {
        assertEquals(515.3, route.distanceM, 1e-9)
        assertEquals(411.9, route.durationS, 1e-9)
        assertEquals(listOf("depart", "turn", "turn", "turn", "arrive"), route.steps.map { it.type })
        assertEquals(listOf("right", "left", "left", "left", "right"), route.steps.map { it.modifier })
        assertEquals("B3", route.steps[1].ref)
        assertEquals(48.190077, route.steps[0].location.lat, 1e-9)
        assertEquals(15.069894, route.steps[0].location.lon, 1e-9)
        assertEquals(LatLon(48.191438, 15.074819), route.destination)
    }

    @Test
    fun `Fehlercodes des Routingdienstes werden verstaendlich gemeldet`() {
        assertServiceError("""{"code":"NoRoute","message":"Impossible route between points"}""", "Keine Route")
        assertServiceError("""{"code":"NoSegment","message":"Could not find a matching segment"}""", "zu weit")
        assertServiceError("""{"code":"InvalidQuery","message":"Query string malformed"}""", "Query string malformed")
        assertServiceError("<html>Bad Gateway</html>", "unverständlich")
        assertServiceError("""{"code":"Ok","routes":[]}""", "Keine Route")
    }

    private fun assertServiceError(json: String, expected: String) {
        try {
            OsrmRouter.parse(json)
            fail("ServiceException erwartet für $json")
        } catch (e: ServiceException) {
            assertTrue("${e.message}", e.message!!.contains(expected))
        }
    }

    @Test
    fun `URL enthaelt Profil und Koordinaten in der Reihenfolge Laenge, Breite`() {
        val url = OsrmRouter.url(LatLon(48.19, 15.07), LatLon(48.1915, 15.075), TravelProfile.FOOT)
        assertEquals(
            "https://routing.openstreetmap.de/routed-foot/route/v1/driving/15.070000,48.190000;15.075000,48.191500?overview=false&geometries=geojson&steps=true",
            url,
        )
    }

    @Test
    fun `Nominatim-Antwort wird zu Suchergebnissen`() {
        val places = NominatimSearch.parse(fixture("nominatim_search.json"))
        assertEquals(1, places.size)
        assertEquals("Ybbs an der Donau", places[0].name)
        assertTrue(places[0].description.contains("Niederösterreich"))
        assertEquals(48.1772445, places[0].location.lat, 1e-9)
        assertEquals(15.0852856, places[0].location.lon, 1e-9)
        assertEquals(emptyList<Place>(), NominatimSearch.parse("[]"))
    }

    @Test
    fun `Suchbegriff wird URL-codiert`() {
        val url = NominatimSearch.url("Hauptplatz 1, Ybbs", null)
        assertTrue(url, url.contains("q=Hauptplatz+1%2C+Ybbs"))
        assertTrue(url.contains("format=jsonv2"))
    }

    @Test
    fun `Fortschritt am Start, unterwegs und am Ziel`() {
        val atStart = RouteTracker.progress(route, route.steps[0].location)
        assertEquals(0, atStart.stepIndex)
        assertEquals("turn", atStart.nextStep?.type)
        assertEquals(390.7, atStart.distanceToNextM, 390.7 * 0.01)       // Geometrie ≈ OSRM-Länge (±1 %)
        assertEquals(515.3, atStart.remainingDistanceM, 515.3 * 0.01)
        assertEquals(411.9, atStart.remainingDurationS, 0.5)
        assertTrue(atStart.offRouteM < 1.0)

        // An der zweiten Abbiegung (Beginn Abschnitt 2)
        val atTurn2 = RouteTracker.progress(route, route.steps[2].location)
        assertEquals("turn", atTurn2.nextStep?.type)
        assertEquals(47.6, atTurn2.remainingDistanceM, 2.0)               // 40,2 m + 7,4 m
        assertEquals(38.1, atTurn2.remainingDurationS, 0.5)

        val atEnd = RouteTracker.progress(route, route.destination!!)
        assertEquals(0.0, atEnd.remainingDistanceM, 1.0)
        assertEquals(0.0, atEnd.remainingDurationS, 0.1)
    }

    @Test
    fun `Abweichung von der Route wird in Metern erkannt`() {
        // ca. 111 m nördlich des Startpunkts (0,001° Breite)
        val start = route.steps[0].location
        val off = RouteTracker.progress(route, LatLon(start.lat + 0.001, start.lon))
        assertTrue("Abstand ${off.offRouteM}", off.offRouteM > NavigationController.OFF_ROUTE_M)
    }

    @Test
    fun `Entfernungs- und Zeitformat`() {
        assertEquals("350 m", Instructions.distance(347.0))
        assertEquals("1,2 km", Instructions.distance(1_234.0))
        assertEquals("12 km", Instructions.distance(12_345.0))
        assertEquals("7 min", Instructions.duration(411.9))
        assertEquals("1 h 05 min", Instructions.duration(3_900.0))
    }

    @Test
    fun `Abbiegehinweise auf Deutsch aus den OSRM-Manoevern`() {
        assertEquals("Links abbiegen auf B3", Instructions.text(route.steps[1]))
        assertEquals("Ziel erreicht – es liegt rechts", Instructions.text(route.steps[4]))
        val roundabout = route.steps[1].copy(type = "roundabout", exit = 2, ref = null, name = "Hauptstraße")
        assertEquals("Im Kreisverkehr die 2. Ausfahrt nehmen auf Hauptstraße", Instructions.text(roundabout))
        assertEquals("Weiter geradeaus", Instructions.text(route.steps[1].copy(type = "new name", modifier = "straight", ref = null)))
        assertEquals("links", Instructions.symbol(route.steps[1]))
        assertEquals("ziel", Instructions.symbol(route.steps[4]))
    }
}
