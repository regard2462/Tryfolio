package app.tryfolio.engine

import org.junit.Test
import org.junit.Assert.assertEquals

// [Laenderblatt 0.70] Conflict sides in the app language
class LaenderblattTest {
    private fun countryOf(a2: String, a3: String, en: String, de: String) = GlobusLand(a2, a3, de, en, emptyArray(), IntArray(0))
    private val karte = GlobusKarte(
        listOf(countryOf("RU", "RUS", "Russia", "Russland"), countryOf("UA", "UKR", "Ukraine", "Ukraine"), countryOf("MM", "MMR", "Myanmar", "Myanmar")),
        emptyList(),
    )

    @Test
    fun governmentsBecomeCountryNames() {
        assertEquals("Russland", Konflikte.displayConflictSide("Government of Russia (Soviet Union)", karte, true))
        assertEquals("Ukraine", Konflikte.displayConflictSide("Government of Ukraine", karte, true))
        assertEquals("Russia", Konflikte.displayConflictSide("Government of Russia (Soviet Union)", karte, false))
        assertEquals("Myanmar", Konflikte.displayConflictSide("Government of Myanmar (Burma)", karte, true))
    }

    @Test
    fun unknownStaysShort() {
        assertEquals("Regierung Freedonia", Konflikte.displayConflictSide("Government of Freedonia (Old)", karte, true))
        assertEquals("KNU", Konflikte.displayConflictSide("KNU", karte, true))
    }
}
