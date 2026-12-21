package app.tryfolio.engine

import app.tryfolio.i18n.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.77: Congress and upgrades/downgrades as points of the balance scale, same direction as in the signals row.
class Fassung077WaageKongressPunkteTest {

    private val jetzt = 1_800_000_000_000L

    private fun metricsFor(f: BullBear.Fakten) = BullBear.evaluate(f, emptyList(), jetzt).mapNotNull { it.kennzahl }

    @Test fun congressBuyingCountsForSellingAgainst() {
        val kauft = BullBear.evaluate(BullBear.Fakten(kongress = 5 to 1), emptyList(), jetzt).single()
        assertEquals(BullBear.Kennzahl.KONGRESS_KAUFT, kauft.kennzahl)
        assertEquals(BullBear.Seite.BULL, kauft.seite)
        assertEquals(listOf(5.0, 1.0), kauft.werte)
        val verkauft = BullBear.evaluate(BullBear.Fakten(kongress = 1 to 7), emptyList(), jetzt).single()
        assertEquals(BullBear.Kennzahl.KONGRESS_VERKAUFT, verkauft.kennzahl)
        assertEquals(BullBear.Seite.BEAR, verkauft.seite)
    }

    @Test fun ratingsFollowLargerSide() {
        assertEquals(listOf(BullBear.Kennzahl.STUFEN_HOCH), metricsFor(BullBear.Fakten(stufen = 3 to 1)))
        assertEquals(listOf(BullBear.Kennzahl.STUFEN_AB), metricsFor(BullBear.Fakten(stufen = 0 to 1)))
    }

    @Test fun tieAndMissingDataGiveNoPoint() {
        assertTrue(metricsFor(BullBear.Fakten(kongress = 2 to 2, stufen = 1 to 1)).isEmpty())
        assertTrue(metricsFor(BullBear.Fakten()).isEmpty())
    }

    @Test fun insiderIsAlreadyInBalanceAndNotAddedTwice() {
        val k = metricsFor(BullBear.Fakten(insider = -80, kongress = 1 to 7, stufen = 0 to 1))
        assertEquals(1, k.count { it == BullBear.Kennzahl.INSIDER_VERKAUFEN })
        assertEquals(3, k.size)
    }

    @Test fun balanceCountsNewPoints() {
        val ohne = BullBear.balanceScale(BullBear.evaluate(BullBear.Fakten(umsatzWachstum = 0.2), emptyList(), jetzt))!!
        val mit = BullBear.balanceScale(BullBear.evaluate(BullBear.Fakten(umsatzWachstum = 0.2, kongress = 1 to 7, stufen = 0 to 2), emptyList(), jetzt))!!
        assertTrue(mit.wert < ohne.wert)
    }

    @Test fun textsExistForGermanAndEnglish() {
        val w = listOf("1", "7")
        listOf("KONGRESS_KAUFT", "KONGRESS_VERKAUFT", "STUFEN_HOCH", "STUFEN_AB").forEach { k ->
            assertTrue(k, S.bbMetric(k, w).isNotBlank() && S.bbMetric(k, w) != k)
            assertNotNull(S.bbWhy(k))
            assertTrue(k, S.bbWhy(k).isNotBlank())
        }
        assertTrue(S.sgHighsLowsShort(0, 1).startsWith("0 ") && S.sgHighsLowsShort(0, 1).contains(" 1 "))
    }

    @Test fun trendRowNamesRankAndChange() {
        assertTrue(S.sgTrendValue(12, "+35 %").contains("12") && S.sgTrendValue(12, "+35 %").contains("+35 %"))
        assertTrue(S.sgTrendValue(12, null).contains("12") && !S.sgTrendValue(12, null).contains("  "))
        assertTrue(S.sgTrends.isNotBlank())
    }
}
