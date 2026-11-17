package at.htlybbs.blegps.airspace

import at.htlybbs.blegps.navigation.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Testdaten: der in der App enthaltene openAIP-Export für Österreich (assets/airspace/at_asp.geojson). */
class AirspaceTest {

    private val austria by lazy { OpenAipParser.parse(File("src/main/assets/airspace/at_asp.geojson").readText()) }

    // Quadrat von ca. 2,2 × 2,2 km um 48,0° N / 16,0° E mit Loch in der Mitte
    private fun square(d: Double) = listOf(
        LatLon(48.0 - d, 16.0 - d * 1.5), LatLon(48.0 - d, 16.0 + d * 1.5),
        LatLon(48.0 + d, 16.0 + d * 1.5), LatLon(48.0 + d, 16.0 - d * 1.5), LatLon(48.0 - d, 16.0 - d * 1.5),
    )

    private fun airspace(
        lower: AltitudeLimit = AltitudeLimit(0.0, AltitudeLimit.UNIT_FT, AltitudeLimit.DATUM_GND),
        upper: AltitudeLimit = AltitudeLimit(1500.0, AltitudeLimit.UNIT_FT, AltitudeLimit.DATUM_MSL),
        holes: Boolean = false,
        category: AirspaceCategory = AirspaceCategory.FORBIDDEN,
    ) = Airspace(
        id = "test", name = "LOR TEST", type = 1, icaoClass = 8, category = category, lower = lower, upper = upper,
        polygons = listOf(listOf(square(0.01)) + if (holes) listOf(square(0.002)) else emptyList()),
    )

    private val center = LatLon(48.0, 16.0)

    @Test
    fun `echte oesterreichische Daten werden eingelesen und eingeteilt`() {
        assertTrue("Anzahl ${austria.size}", austria.size > 150)
        assertEquals("alle Gefahrenklassen kommen in Österreich vor", AirspaceCategory.entries.toSet(), austria.map { it.category }.toSet())

        val seibersdorf = austria.first { it.name.startsWith("LOR1") }
        assertEquals(AirspaceCategory.FORBIDDEN, seibersdorf.category)
        assertTrue(seibersdorf.lower.isGround)
        assertEquals(1500.0 * 0.3048, seibersdorf.upper.meters, 1e-6)
        assertEquals("GND – 1.500 ft", seibersdorf.limitsText)
        assertEquals(AirspaceCategory.CONTROLLED, austria.first { it.name == "CTR LOWG" }.category)   // Kontrollzone Graz
    }

    @Test
    fun `nicht relevante Luftraumtypen werden nicht dargestellt`() {
        assertEquals(AirspaceCategory.CONTROLLED, OpenAipParser.categoryOf(7, 3))   // TMA Klasse D
        assertNull(OpenAipParser.categoryOf(7, 4))                                   // TMA Klasse E: ohne Freigabe befliegbar
        assertEquals(AirspaceCategory.CONTROLLED, OpenAipParser.categoryOf(7, 8))   // unklassifiziert: vorsichtshalber
        assertEquals(AirspaceCategory.PROTECTED, OpenAipParser.categoryOf(29, 8))   // Nationalpark
        assertEquals(AirspaceCategory.MANDATORY, OpenAipParser.categoryOf(5, 8))    // TMZ
        assertNull(OpenAipParser.categoryOf(10, 8))                                  // FIR
        assertEquals(AirspaceCategory.CONTROLLED, OpenAipParser.categoryOf(0, 2))   // "Sonstige" Klasse C (Bratislava TMA)
        assertEquals(AirspaceCategory.CONTROLLED, OpenAipParser.categoryOf(36, 8))  // MCTR
        assertEquals(AirspaceCategory.MANDATORY, OpenAipParser.categoryOf(23, 6))   // TIZ
        assertEquals(AirspaceCategory.MANDATORY, OpenAipParser.categoryOf(13, 6))   // ATZ Klasse G: Funkkontakt
        assertEquals(AirspaceCategory.DANGER, OpenAipParser.categoryOf(28, 8))      // Fallschirm-Absprunggebiet
        assertEquals(AirspaceCategory.MANDATORY, OpenAipParser.categoryOf(0, 6, "RMZ SEKTOR PFARRKIRCHEN"))
        assertNull(OpenAipParser.categoryOf(0, 4, "ALPINE AREA"))                    // Klasse E ohne Pflichten
        assertNull(OpenAipParser.categoryOf(21, 8))                                  // Segelflugsektor
    }

    @Test
    fun `Bratislava TMA 2 (Typ Sonstige, Klasse C) wird erkannt und warnt bei Hainburg`() {
        val slovakia = OpenAipParser.parse(File("src/main/assets/airspace/sk_asp.geojson").readText())
        val tma2 = slovakia.first { it.name == "BRATISLAVA TMA 2" }
        assertEquals(AirspaceCategory.CONTROLLED, tma2.category)
        val alerts = AirspaceMonitor.check(slovakia, LatLon(48.2882, 16.9629), 1000.0, 2000.0)
        assertTrue(alerts.any { it.airspace.name == "BRATISLAVA TMA 2" && it.level == AlertLevel.INSIDE })
    }

    @Test
    fun `Warnung hat Vorrang vor blossem Hinweis`() {
        val park = airspace(
            upper = AltitudeLimit(1640.0, AltitudeLimit.UNIT_FT, AltitudeLimit.DATUM_GND),
            category = AirspaceCategory.PROTECTED,
        ).copy(id = "park", polygons = listOf(listOf(square(0.05))))
        val restricted = airspace().copy(id = "lor", polygons = listOf(listOf(
            listOf(LatLon(48.02, 16.0), LatLon(48.02, 16.02), LatLon(48.04, 16.02), LatLon(48.04, 16.0), LatLon(48.02, 16.0)),
        )))
        val alerts = AirspaceMonitor.check(listOf(park, restricted), LatLon(48.015, 16.01), 300.0, 2000.0)
        assertEquals(listOf("lor", "park"), alerts.map { it.airspace.id })
        assertEquals(AlertLevel.NEAR, alerts.first().level)
    }

    @Test
    fun `Flugflaechen-Puffer waechst mit der Hoehe`() {
        assertEquals(250.0, AirspaceMonitor.flightLevelBuffer(1000.0), 1e-9)
        assertEquals(381.0, AirspaceMonitor.flightLevelBuffer(3810.0), 1e-9)
        val cta = listOf(airspace(
            lower = AltitudeLimit(125.0, AltitudeLimit.UNIT_FL, AltitudeLimit.DATUM_STD),   // 3810 m
            upper = AltitudeLimit(195.0, AltitudeLimit.UNIT_FL, AltitudeLimit.DATUM_STD),
            category = AirspaceCategory.CONTROLLED,
        ))
        assertEquals("Winter: wahre FL 125 liegt tiefer – schon bei 3500 m warnen", 1, AirspaceMonitor.check(cta, center, 3500.0, 2000.0).size)
        assertTrue(AirspaceMonitor.check(cta, center, 3300.0, 2000.0).isEmpty())
    }

    @Test
    fun `nach echtem Verlassen wird beim Wiedereintritt sofort gewarnt`() {
        val tracker = AirspaceAlertTracker(repeatAfterMs = 300_000, forgetAfterMs = 60_000)
        val inside = AirspaceAlert(airspace(), AlertLevel.INSIDE, 0.0, true)
        assertEquals(1, tracker.update(listOf(inside), 0).size)
        assertTrue("kurz draußen (Flackern)", tracker.update(emptyList(), 20_000).isEmpty())
        assertTrue(tracker.update(listOf(inside), 40_000).isEmpty())
        tracker.update(emptyList(), 50_000)
        assertTrue(tracker.update(emptyList(), 120_000).isEmpty())   // über 60 s weg: wirklich verlassen
        assertEquals("Wiedereintritt", 1, tracker.update(listOf(inside), 130_000).size)
    }

    @Test
    fun `Hoehenangaben werden umgerechnet und lesbar dargestellt`() {
        val fl95 = AltitudeLimit(95.0, AltitudeLimit.UNIT_FL, AltitudeLimit.DATUM_STD)
        assertEquals(95 * 100 * 0.3048, fl95.meters, 1e-9)
        assertEquals("FL 95", fl95.text)
        assertTrue(fl95.isFlightLevel)
        assertEquals("1.640 ft über Grund", AltitudeLimit(1640.0, AltitudeLimit.UNIT_FT, AltitudeLimit.DATUM_GND).text)
        assertEquals("GND", AltitudeLimit(0.0, AltitudeLimit.UNIT_FT, AltitudeLimit.DATUM_GND).text)
        assertEquals("2500 m", AltitudeLimit(2500.0, AltitudeLimit.UNIT_M, AltitudeLimit.DATUM_MSL).text)
    }

    @Test
    fun `im Luftraum, in der Naehe und weit weg`() {
        val a = listOf(airspace())
        val inside = AirspaceMonitor.check(a, center, 200.0, 2000.0).single()
        assertEquals(AlertLevel.INSIDE, inside.level)
        assertTrue(inside.altitudeKnown)

        val oneKmNorth = LatLon(48.01 + 1000 / 110_540.0, 16.0)
        val near = AirspaceMonitor.check(a, oneKmNorth, 200.0, 2000.0).single()
        assertEquals(AlertLevel.NEAR, near.level)
        assertEquals(1000.0, near.distanceM, 15.0)

        val threeKmNorth = LatLon(48.01 + 3000 / 110_540.0, 16.0)
        assertTrue(AirspaceMonitor.check(a, threeKmNorth, 200.0, 2000.0).isEmpty())
    }

    @Test
    fun `Hoehenband mit vorsichtigem Puffer`() {
        val a = listOf(airspace(
            lower = AltitudeLimit(1500.0, AltitudeLimit.UNIT_FT, AltitudeLimit.DATUM_MSL),   // 457 m
            upper = AltitudeLimit(95.0, AltitudeLimit.UNIT_FL, AltitudeLimit.DATUM_STD),     // 2896 m
        ))
        assertTrue("deutlich darunter", AirspaceMonitor.check(a, center, 300.0, 2000.0).isEmpty())
        assertEquals("knapp darunter (100-m-Puffer)", 1, AirspaceMonitor.check(a, center, 400.0, 2000.0).size)
        assertEquals("knapp über FL 95 (250-m-Puffer)", 1, AirspaceMonitor.check(a, center, 3100.0, 2000.0).size)
        assertTrue("deutlich darüber", AirspaceMonitor.check(a, center, 3200.0, 2000.0).isEmpty())
    }

    @Test
    fun `Grenze ueber Grund oder unbekannte Hoehe warnt hoehenunabhaengig`() {
        val park = listOf(airspace(
            upper = AltitudeLimit(1640.0, AltitudeLimit.UNIT_FT, AltitudeLimit.DATUM_GND),
            category = AirspaceCategory.PROTECTED,
        ))
        val high = AirspaceMonitor.check(park, center, 5000.0, 2000.0).single()
        assertFalse(high.altitudeKnown)

        val unknown = AirspaceMonitor.check(listOf(airspace()), center, null, 2000.0).single()
        assertFalse("ohne Höhe trotzdem gewarnt", unknown.altitudeKnown)
        assertEquals(AlertLevel.INSIDE, unknown.level)
    }

    @Test
    fun `Loch im Luftraum zaehlt nicht als innen`() {
        val alert = AirspaceMonitor.check(listOf(airspace(holes = true)), center, 200.0, 2000.0).single()
        assertEquals(AlertLevel.NEAR, alert.level)
        assertEquals(0.002 * 110_540, alert.distanceM, 15.0)
    }

    @Test
    fun `Position im echten Sperrgebiet LOR1 Seibersdorf`() {
        val lor1 = austria.first { it.name.startsWith("LOR1") }
        val ring = lor1.polygons.first().first()
        val inner = LatLon(ring.dropLast(1).map { it.lat }.average(), ring.dropLast(1).map { it.lon }.average())
        val alerts = AirspaceMonitor.check(austria, inner, 250.0, 2000.0)
        val first = alerts.first()
        assertEquals("LOR1 zuerst (im Gebiet, höchste Gefahrenklasse)", lor1.id, first.airspace.id)
        assertEquals(AlertLevel.INSIDE, first.level)
        assertNotNull(alerts.firstOrNull { it.airspace.category == AirspaceCategory.FORBIDDEN })
        assertTrue("über 1500 ft + Puffer kein LOR1 mehr", AirspaceMonitor.check(listOf(lor1), inner, 600.0, 2000.0).isEmpty())
    }

    @Test
    fun `GeoJSON fuer die Karte ist gueltig und vollstaendig`() {
        val tricky = airspace().copy(id = "tricky", name = "TEST \"ZONE\" \\ X")   // Anführungszeichen und Backslash
        val json = org.json.JSONObject(at.htlybbs.blegps.ui.airspaceGeoJson(austria + tricky))
        val features = json.getJSONArray("features")
        assertEquals(austria.sumOf { it.polygons.size } + 1, features.length())
        val props = (0 until features.length()).map { features.getJSONObject(it).getJSONObject("properties") }
        assertEquals("schwerste Kategorie zuletzt (obenauf)", "FORBIDDEN", props.last().getString("cat"))
        assertTrue(props.any { it.getString("label") == "TEST \"ZONE\" \\ X  GND – 1.500 ft" })
    }

    @Test
    fun `Warnungen werden nicht bei jeder Position wiederholt`() {
        val tracker = AirspaceAlertTracker(repeatAfterMs = 300_000)
        val a = airspace()
        val near = AirspaceAlert(a, AlertLevel.NEAR, 800.0, true)
        val inside = AirspaceAlert(a, AlertLevel.INSIDE, 0.0, true)
        assertEquals(1, tracker.update(listOf(near), 0).size)
        assertTrue("gleiche Warnung kurz danach", tracker.update(listOf(near), 1_000).isEmpty())
        assertEquals("Verschärfung sofort", 1, tracker.update(listOf(inside), 2_000).size)
        assertTrue("Flackern am Rand", tracker.update(listOf(near), 3_000).isEmpty())
        assertTrue(tracker.update(listOf(inside), 4_000).isEmpty())
        assertEquals("Erinnerung nach 5 min", 1, tracker.update(listOf(inside), 305_000).size)
    }
}
