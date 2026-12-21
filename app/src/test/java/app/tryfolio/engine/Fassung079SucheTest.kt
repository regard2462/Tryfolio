package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Search (0.79): short names for „Beliebt“ (popular) and the search history that can be switched off.
class Fassung079SucheTest {
    @Test
    fun genericTrailingWordsAreDropped() {
        assertEquals(listOf("Micron Technology", "Micron"), PopulaerKurzname.candidatesFor(listOf("Micron Technology")))
        assertEquals(listOf("Super Micro Computer", "Super Micro"), PopulaerKurzname.candidatesFor(listOf("Super Micro Computer")))
    }

    @Test
    fun otherNamesStayWhole() {
        assertEquals(listOf("Heidelberg Materials"), PopulaerKurzname.candidatesFor(listOf("Heidelberg Materials")))
        assertEquals(listOf("Commerzbank"), PopulaerKurzname.candidatesFor(listOf("Commerzbank")))
    }

    @Test
    fun passedVariantsComeFirst() {
        assertEquals(listOf("Acme Corp", "Acme"), PopulaerKurzname.candidatesFor(listOf("Acme Corp", "Acme")))
        assertEquals(listOf("Acme Holdings Group", "Acme Holdings", "Acme"), PopulaerKurzname.candidatesFor(listOf("Acme Holdings Group")))
    }

    @Test
    fun picksLongestVariantThatFits() {
        val k = PopulaerKurzname.candidatesFor(listOf("Micron Technology"))
        assertEquals("Micron Technology", PopulaerKurzname.pickFrom(k) { it.length <= 20 })
        assertEquals("Micron", PopulaerKurzname.pickFrom(k) { it.length <= 10 })
        assertNull(PopulaerKurzname.pickFrom(k) { it.length <= 3 })
    }

    @Test
    fun gridOnlyWhenEveryNameFits() {
        val namen = listOf(PopulaerKurzname.candidatesFor(listOf("Micron Technology")), PopulaerKurzname.candidatesFor(listOf("Heidelberg Materials")))
        assertTrue(PopulaerKurzname.showAsGrid(namen) { it.length <= 20 })
        assertFalse(PopulaerKurzname.showAsGrid(namen) { it.length <= 10 })
        assertFalse(PopulaerKurzname.showAsGrid(emptyList()) { true })
    }

    @Test
    fun historyOffRemembersNothing() {
        val liste = Suchverlauf.rememberIt(emptyList(), "SAP.DE", "SAP", 1_000L)
        assertEquals(2, Suchverlauf.rememberUnlessOff(false, liste, "BMW.DE", "BMW", 2_000L).size)
        assertTrue(Suchverlauf.rememberUnlessOff(true, liste, "BMW.DE", "BMW", 2_000L).isEmpty())
    }

    @Test
    fun turningOffClearsTheHistory() {
        val text = Suchverlauf.text(Suchverlauf.rememberIt(emptyList(), "SAP.DE", "SAP", 1_000L))
        assertEquals("", Suchverlauf.historyAfterToggle(true, text))
        assertEquals(text, Suchverlauf.historyAfterToggle(false, text))
    }
}
