package app.tryfolio.engine

import app.tryfolio.market.Handelnde
import app.tryfolio.market.Investoren
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Stock splits for filings with share count and price in the unit of their day (13F, Form 4).
class CopySplitTest {
    private fun dayOf(iso: String) = CopyUebersicht.dayOf(iso)
    private val nvda = listOf(Splits.Split(dayOf("2024-06-10"), 10.0, 1.0))
    private fun factorOf(s: String, nach: Long, bis: Long): Double =
        if (s == "NVDA") nvda.filter { it.t > nach && it.t <= bis }.fold(1.0) { a, x -> a * x.verhaeltnis } else 1.0

    private fun positionOrValue(k: String, stueck: Double, wert: Double) = Investoren.Position("N $k", k, "C$k", wert, stueck, "aktie")
    private fun investor(vor: Investoren.Position, jetzt: Investoren.Position) = Investoren.Investor(
        "x", "Xaver", "X Inc", "1", "", "",
        listOf(Investoren.Quartal("2024-06-30", "2024-08-14", 0.0, listOf(jetzt)), Investoren.Quartal("2024-03-31", "2024-05-15", 0.0, listOf(vor))),
    )

    @Test(timeout = 20_000)
    fun factorCountsSplitsOnlyAfterDay() {
        SplitFaktoren.setTo("ZZSPLIT", nvda)
        assertEquals(10.0, SplitFaktoren.factorBetween("ZZSPLIT", dayOf("2024-03-31")), 1e-9)
        assertEquals(1.0, SplitFaktoren.factorBetween("ZZSPLIT", dayOf("2024-06-10")), 1e-9)
        assertEquals(10.0, SplitFaktoren.factorBetween("ZZSPLIT", dayOf("2024-03-31"), dayOf("2024-06-30")), 1e-9)
        assertEquals(1.0, SplitFaktoren.factorBetween("ZZSPLIT", dayOf("2024-03-31"), dayOf("2024-06-09")), 1e-9)
        assertEquals(1.0, SplitFaktoren.factorBetween("ANDERE", 0L), 1e-9)
        SplitFaktoren.setTo("BRK-B", nvda)
        assertEquals(10.0, SplitFaktoren.factorBetween("BRK.B", dayOf("2024-01-01")), 1e-9)
        SplitFaktoren.deleteItem()
    }

    @Test(timeout = 20_000)
    fun splitJumpIsNoBuy() {
        // 100 shares at 903 (31.03.2024), 1000 shares at 123.54 (30.06.2024): same amount after the split
        val inv = investor(positionOrValue("NVDA", 100.0, 90_300.0), positionOrValue("NVDA", 1_000.0, 123_540.0))
        val ohne = CopyUebersicht.fromInvestors(listOf(inv), { it }, { _, _, _ -> 1.0 }).first
        assertEquals(1, ohne.size)
        assertTrue(ohne.single().kauf)
        val mit = CopyUebersicht.fromInvestors(listOf(inv), { it }, ::factorOf).first
        assertTrue(mit.isEmpty())
        // 10 % bought additionally: only these 100 shares count, at the price of the reporting date
        val mehr = investor(positionOrValue("NVDA", 100.0, 90_300.0), positionOrValue("NVDA", 1_100.0, 135_894.0))
        val t = CopyUebersicht.fromInvestors(listOf(mehr), { it }, ::factorOf).first.single()
        assertTrue(t.kauf)
        assertEquals(100 * 123.54, t.betrag, 1e-6)
    }

    @Test(timeout = 20_000)
    fun reverseSplitIsNoSale() {
        val rev = listOf(Splits.Split(dayOf("2024-05-01"), 1.0, 10.0))
        val f = { s: String, nach: Long, bis: Long -> rev.filter { it.t > nach && it.t <= bis }.fold(1.0) { a, x -> a * x.verhaeltnis } }
        val inv = investor(positionOrValue("ABC", 1_000.0, 1_000.0), positionOrValue("ABC", 100.0, 1_000.0))
        assertFalse(CopyUebersicht.fromInvestors(listOf(inv), { it }, { _, _, _ -> 1.0 }).first.single().kauf)
        assertTrue(CopyUebersicht.fromInvestors(listOf(inv), { it }, f).first.isEmpty())
    }

    @Test(timeout = 20_000)
    fun entryPriceIsSplitAdjusted() {
        // Entry 903 (31.03.2024, unit of that time), today 140: adjusted 90.3, i.e. +55 %
        val kaeufe = CopyUebersicht.fromInvestors(listOf(Investoren.Investor("x", "X", "X", "1", "", "", listOf(
            Investoren.Quartal("2024-03-31", "2024-05-15", 0.0, listOf(positionOrValue("NVDA", 200.0, 180_600.0))),
            Investoren.Quartal("2023-12-31", "2024-02-14", 0.0, listOf(positionOrValue("NVDA", 100.0, 50_000.0)))))), { it }, { _, _, _ -> 1.0 }).first
        val ohne = CopyUebersicht.entryPrices(kaeufe, { _, _ -> null }, { 140.0 }, { _, _, _ -> 1.0 }).single()
        assertTrue(ohne.abstand < -0.8)
        val mit = CopyUebersicht.entryPrices(kaeufe, { _, _ -> null }, { 140.0 }, ::factorOf).single()
        assertEquals(90.3, mit.einstieg, 1e-9)
        assertEquals(140.0 / 90.3 - 1, mit.abstand, 1e-9)
        assertTrue(CopyUebersicht.belowEntry(listOf(mit)).isEmpty())
    }

    @Test(timeout = 20_000)
    fun insiderBuyBeforeSplit() {
        val l = listOf(SecInsider.Geschaeft("a1", "NVDA", "Nvidia", "1", "Meier", "S", "CEO", true, "2024-03-01", "2024-03-01", 10.0, 800.0, 8_000.0, 110.0))
        val (trades, _) = CopyUebersicht.fromInsiders(l)
        val e = CopyUebersicht.entryPrices(trades, { _, _ -> null }, { 120.0 }, ::factorOf).single()
        assertEquals(80.0, e.einstieg, 1e-9)
        assertEquals(0.5, e.abstand, 1e-9)
    }

    @Test(timeout = 20_000)
    fun quarterComparisonInRowsAndTraders() {
        val inv = investor(positionOrValue("NVDA", 100.0, 90_300.0), positionOrValue("NVDA", 1_000.0, 123_540.0))
        assertEquals(Investoren.Wandel.ERHOEHT, Investoren.linesFor(inv, { _, _, _ -> 1.0 }).first().wandel)
        val z = Investoren.linesFor(inv, { k, a, b -> factorOf(k, a, b) }).first()
        assertEquals(Investoren.Wandel.GLEICH, z.wandel)
        assertEquals(1_000.0, z.stueckVorher, 1e-9)
        assertEquals(Investoren.Wandel.GLEICH, Handelnde.investorEntries(listOf(inv), ::factorOf) { it == "NVDA" }.single().wandel)
        assertEquals(1_000.0, Handelnde.investorEntries(listOf(inv), ::factorOf) { it == "NVDA" }.single().stueckVorher!!, 1e-9)
    }

    @Test(timeout = 20_000)
    fun candidatesOnlyOnSplitLikeJump() {
        val nv = investor(positionOrValue("NVDA", 100.0, 90_300.0), positionOrValue("NVDA", 1_000.0, 123_540.0))
        val ruhig = investor(positionOrValue("AAA", 100.0, 1_000.0), positionOrValue("AAA", 130.0, 1_400.0))
        assertEquals(setOf("NVDA"), SplitFaktoren.candidatesFor(listOf(nv, ruhig)))
    }
}
