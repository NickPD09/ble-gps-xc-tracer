package at.htlybbs.blegps.navigation

import at.htlybbs.blegps.data.TravelProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

/** Ablauf der Navigation mit einem Ersatz-Routingdienst (echte OSRM-Antwort aus den Testdaten). */
class NavigationControllerTest {

    private val route = OsrmRouter.parse(javaClass.getResource("/fixtures/osrm_route_foot.json")!!.readText())
    private val start = route.steps[0].location
    private val target = Place("Ziel", "Testziel", route.destination!!)

    /** Zählt Anfragen und liefert die Testroute bzw. wirft den vorgegebenen Fehler. */
    private class FakeRouter(val result: () -> Route) : Router {
        var calls = 0
        override suspend fun route(from: LatLon, to: LatLon, profile: TravelProfile): Route {
            calls++
            return result()
        }
    }

    private fun navigatingController(router: FakeRouter = FakeRouter { route }): Pair<NavigationController, FakeRouter> {
        val nav = NavigationController(router)
        nav.selectDestination(target)
        runBlocking { nav.calculateRoute(start, TravelProfile.FOOT, nowMs = 0) }
        nav.startNavigation()
        return nav to router
    }

    @Test
    fun `Luftlinie braucht keinen Routingdienst und gilt immer ab dem aktuellen Standort`() {
        val router = FakeRouter { throw UnknownHostException("offline") }
        val nav = NavigationController(router)
        val ziel = Place("Ziel", "", LatLon(48.0, 16.5))
        nav.selectDestination(ziel)
        runBlocking { nav.calculateRoute(LatLon(48.1, 16.5), TravelProfile.DIRECT, nowMs = 0) }
        val route = nav.state.value.route!!
        assertTrue(route.direct)
        assertEquals(0, router.calls)
        assertEquals(Geo.distanceM(LatLon(48.1, 16.5), ziel.location), route.distanceM, 0.01)

        nav.startNavigation()
        // 2 km seitlich versetzt: neue Linie ab hier, nie „abseits der Route“, keine Neuberechnung
        val seitlich = LatLon(48.05, 16.53)
        assertFalse(nav.update(seitlich, fresh = true, nowMs = 1_000))
        val s = nav.state.value
        assertFalse(s.offRoute)
        assertEquals(seitlich, s.route!!.points.first())
        assertEquals(Geo.distanceM(seitlich, ziel.location), s.progress!!.remainingDistanceM, 1.0)

        assertFalse(nav.update(LatLon(48.0001, 16.5), fresh = true, nowMs = 2_000))   // ca. 11 m vor dem Ziel
        assertTrue(nav.state.value.arrived)
        assertEquals(0, router.calls)
    }

    @Test
    fun `Kurs und Himmelsrichtung`() {
        val wien = LatLon(48.2, 16.37)
        assertEquals(0.0, Geo.bearingDeg(wien, LatLon(48.5, 16.37)), 0.01)
        assertEquals(180.0, Geo.bearingDeg(wien, LatLon(47.9, 16.37)), 0.01)
        assertEquals(90.0, Geo.bearingDeg(wien, LatLon(48.2, 16.6)), 0.2)    // Großkreis: minimal unter 90°
        assertEquals(270.0, Geo.bearingDeg(wien, LatLon(48.2, 16.1)), 0.2)
        assertEquals("0° N", Instructions.course(359.6))
        assertEquals("350° N", Instructions.course(350.0))
        assertEquals("90° O", Instructions.course(90.0))
        assertEquals("245° WSW", Instructions.course(245.0))
    }

    @Test
    fun `Route berechnen, Navigation starten und beenden`() {
        val nav = NavigationController(FakeRouter { route })
        nav.selectDestination(target)
        runBlocking { nav.calculateRoute(start, TravelProfile.FOOT, nowMs = 0) }
        assertSame(route, nav.state.value.route)
        assertFalse(nav.state.value.navigating)

        nav.startNavigation()
        assertTrue(nav.state.value.navigating)
        assertFalse(nav.update(start, fresh = true, nowMs = 1_000))
        assertEquals("turn", nav.state.value.progress?.nextStep?.type)

        nav.stop()
        assertNull(nav.state.value.destination)
        assertNull(nav.state.value.route)
        assertFalse(nav.state.value.navigating)
    }

    @Test
    fun `ohne aktuelle Position wird keine Route erfunden`() {
        val router = FakeRouter { route }
        val nav = NavigationController(router)
        nav.selectDestination(target)
        runBlocking { nav.calculateRoute(null, TravelProfile.CAR, nowMs = 0) }
        assertEquals(0, router.calls)
        assertNull(nav.state.value.route)
        assertTrue(nav.state.value.error!!.contains("Keine aktuelle Position"))
    }

    @Test
    fun `fehlende Internetverbindung wird verstaendlich gemeldet`() {
        val nav = NavigationController(FakeRouter { throw UnknownHostException("routing.openstreetmap.de") })
        nav.selectDestination(target)
        runBlocking { nav.calculateRoute(start, TravelProfile.CAR, nowMs = 0) }
        assertNull(nav.state.value.route)
        assertFalse(nav.state.value.loading)
        assertTrue(nav.state.value.error!!.contains("Keine Internetverbindung"))
        nav.startNavigation()
        assertFalse("ohne Route kein Navigationsstart", nav.state.value.navigating)
    }

    @Test
    fun `Fehler des Routingdienstes werden angezeigt`() {
        val nav = NavigationController(FakeRouter { throw ServiceException("Keine Route gefunden") })
        nav.selectDestination(target)
        runBlocking { nav.calculateRoute(start, TravelProfile.CAR, nowMs = 0) }
        assertEquals("Keine Route gefunden", nav.state.value.error)
    }

    @Test
    fun `Ziel erreicht beendet die Fuehrung`() {
        val (nav, _) = navigatingController()
        nav.update(route.destination, fresh = true, nowMs = 5_000)
        assertTrue(nav.state.value.arrived)
        assertFalse(nav.state.value.navigating)
    }

    @Test
    fun `Reconnect waehrend der Navigation – Route bleibt, nichts wird neu berechnet`() {
        val (nav, router) = navigatingController()
        nav.update(start, fresh = true, nowMs = 1_000)
        val before = nav.state.value.progress
        assertNotNull(before)

        // BLE-Verbindung weg: keine bzw. nur veraltete Positionen
        assertFalse(nav.update(null, fresh = false, nowMs = 2_000))
        assertFalse(nav.update(LatLon(start.lat + 0.01, start.lon), fresh = false, nowMs = 30_000))
        assertTrue(nav.state.value.waitingForPosition)
        assertTrue(nav.state.value.navigating)
        assertSame("Fortschritt bleibt bis zur nächsten echten Position", before, nav.state.value.progress)
        assertEquals("veraltete Position löst keine Neuberechnung aus", 1, router.calls)

        // Wieder verbunden: nächste aktuelle Position aktualisiert den Fortschritt
        nav.update(route.steps[2].location, fresh = true, nowMs = 31_000)
        assertFalse(nav.state.value.waitingForPosition)
        assertEquals(47.6, nav.state.value.progress!!.remainingDistanceM, 2.0)
    }

    @Test
    fun `Routenabweichung loest nach mehreren Positionen eine Neuberechnung aus`() {
        val (nav, router) = navigatingController()
        val off = LatLon(start.lat + 0.001, start.lon)   // ca. 111 m neben der Route
        val t = NavigationController.REROUTE_INTERVAL_MS
        assertFalse(nav.update(off, fresh = true, nowMs = t + 1))
        assertFalse(nav.update(off, fresh = true, nowMs = t + 2))
        assertTrue(nav.state.value.offRoute)
        assertTrue("dritte Position abseits", nav.update(off, fresh = true, nowMs = t + 3))

        runBlocking { nav.reroute(off, TravelProfile.FOOT, nowMs = t + 3) }
        assertEquals(2, router.calls)
        assertFalse(nav.state.value.rerouting)
        assertNull(nav.state.value.error)
        // Mindestabstand: sofort danach keine weitere Neuberechnung
        repeat(5) { assertFalse(nav.update(off, fresh = true, nowMs = t + 10 + it)) }
    }

    @Test
    fun `fehlgeschlagene Neuberechnung behaelt die alte Route`() {
        var fail = false
        val (nav, _) = navigatingController(FakeRouter { if (fail) throw IOException("HTTP 502") else route })
        fail = true
        runBlocking { nav.reroute(start, TravelProfile.FOOT, nowMs = 60_000) }
        assertSame(route, nav.state.value.route)
        assertTrue(nav.state.value.navigating)
        assertTrue(nav.state.value.error!!.startsWith("Neuberechnung fehlgeschlagen"))
    }
}
