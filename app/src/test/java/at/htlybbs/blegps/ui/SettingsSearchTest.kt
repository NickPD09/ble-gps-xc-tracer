package at.htlybbs.blegps.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {

    private val mock = "Mock Location und Entwickleroptionen simulierter Standort"

    @Test
    fun `leere Suche zeigt jeden Bereich`() {
        assertTrue(matchesSearch("", mock))
        assertTrue(matchesSearch("   ", mock))
    }

    @Test
    fun `Wortteil ohne Gross- und Kleinschreibung`() {
        assertTrue(matchesSearch("entwickler", mock))
        assertTrue(matchesSearch(" MOCK ", mock))
    }

    @Test
    fun `alle Suchwoerter muessen vorkommen`() {
        assertTrue(matchesSearch("standort mock", mock))
        assertFalse(matchesSearch("mock karte", mock))
        assertFalse(matchesSearch("design", mock))
    }
}
