package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Withdrawal plan: target assets as input, axis when the money is used up early, selection rows; Levermann threshold descriptive.
class Fassung078EntnahmeplanZielTest {
    @Test fun targetWealthIsDefault() {
        assertEquals(2, PortfolioTools.withdrawalWealth(-1, 24_900.0, 800_000.0))
        // Without a target as before
        assertEquals(0, PortfolioTools.withdrawalWealth(-1, 24_900.0, null))
        assertEquals(1, PortfolioTools.withdrawalWealth(-1, 500.0, 0.0))
        // Own choice stays
        assertEquals(0, PortfolioTools.withdrawalWealth(0, 24_900.0, 800_000.0))
        assertEquals(3, PortfolioTools.withdrawalWealth(3, 24_900.0, 800_000.0))
    }

    @Test fun axisWhenMoneyRunsOutEarly() {
        val median = doubleArrayOf(24_900.0, 900.0, 0.0, 0.0, 0.0, 0.0)
        val oben = doubleArrayOf(24_900.0, 3_000.0, 1_200.0, 0.0, 0.0, 0.0)
        assertEquals(3_000.0, PortfolioTools.withdrawalAxisMax(median, oben)!!, 0.0)
        // Money lasts long: normal axis
        assertNull(PortfolioTools.withdrawalAxisMax(doubleArrayOf(100.0, 90.0, 80.0, 70.0), doubleArrayOf(100.0, 120.0, 140.0, 150.0)))
        assertNull(PortfolioTools.withdrawalAxisMax(doubleArrayOf(0.0, 0.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 0.0, 0.0)))
    }

    @Test fun choiceRowWrapsWhenTooWide() {
        assertTrue(PortfolioTools.isSelectionTooWide(listOf("Fester Betrag", "Fester Prozentsatz", "Leitplanken", "Nach Restlaufzeit")))
        assertFalse(PortfolioTools.isSelectionTooWide(listOf("15J", "20J", "25J")))
        // Long lists (countries, years) stay horizontally scrollable
        assertFalse(PortfolioTools.isSelectionTooWide((1..20).map { "Land $it lang" }))
    }

    @Test fun levermannThresholdIsDescriptive() {
        val texte = listOf(
            De.levBuyFrom(4, true), De.levBuyFrom(7, false), En.levBuyFrom(4, true), En.levBuyFrom(7, false),
        )
        texte.forEach {
            assertFalse(it, it.contains("Kauf ab") || it.contains("Buy from"))
            assertTrue(it, it.contains("4") || it.contains("7"))
        }
        assertEquals("Schwelle der Methode: 4 Punkte bei großen Werten", De.levBuyFrom(4, true))
        assertNotNull(En.levBuyFrom(7, false))
    }
}
