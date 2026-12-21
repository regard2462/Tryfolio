package app.tryfolio.engine

import app.tryfolio.engine.CopyUebersicht.Bestand
import app.tryfolio.engine.CopyUebersicht.Geschaeft
import app.tryfolio.market.Investoren
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Overview per group: positions, most traded, entry price and discount with small fixed data.
class CopyUebersichtTest {

    private val T = CopyUebersicht.TAG
    private val jetzt = 1_000 * T

    private fun g(person: String, symbol: String, kauf: Boolean, tageVorJetzt: Int, betrag: Double, preis: Double? = null) =
        Geschaeft(person, person.uppercase(), symbol, kauf, jetzt - tageVorJetzt * T, betrag, preis)

    @Test
    fun positionsSumBuysMinusSales() {
        val l = listOf(
            g("a", "X", true, 50, 10_000.0), g("a", "X", false, 40, 4_000.0),
            g("b", "X", true, 30, 2_000.0),
            g("c", "Y", true, 20, 5_000.0),
        )
        val p = CopyUebersicht.copyPositions(l)
        assertEquals(listOf("X", "Y"), p.map { it.symbol })
        assertEquals(8_000.0, p[0].wert, 1e-9)
        assertEquals(2, p[0].personen)
        // largest holder first
        assertEquals("a", p[0].halter[0].person)
        assertEquals(6_000.0, p[0].halter[0].wert, 1e-9)
        assertEquals(5_000.0, p[1].wert, 1e-9)
    }

    @Test
    fun saleWithoutPriorBuyDoesNotGoNegative() {
        // Sell before the data: a later buy counts in full
        val l = listOf(g("a", "X", false, 60, 9_000.0), g("a", "X", true, 30, 3_000.0))
        assertEquals(3_000.0, CopyUebersicht.copyPositions(l).single().wert, 1e-9)
        // sold completely: no position
        val weg = listOf(g("a", "X", true, 60, 3_000.0), g("a", "X", false, 30, 5_000.0))
        assertTrue(CopyUebersicht.copyPositions(weg).isEmpty())
    }

    @Test
    fun reportedHoldingTakesPriority() {
        val l = listOf(g("a", "X", true, 10, 1_000.0))
        val p = CopyUebersicht.copyPositions(l, listOf(Bestand("a", "A", "X", 50_000.0), Bestand("b", "B", "X", 20_000.0)))
        assertEquals(70_000.0, p.single().wert, 1e-9)
        assertEquals(2, p.single().personen)
        assertEquals(1, CopyUebersicht.copyPositions(l, listOf(Bestand("b", "B", "Y", 0.0))).size)
    }

    @Test
    fun holdersLimitedToThree() {
        val l = (1..5).map { g("p$it", "X", true, 10, it * 1_000.0) }
        val p = CopyUebersicht.copyPositions(l).single()
        assertEquals(5, p.personen)
        assertEquals(listOf("p5", "p4", "p3"), p.halter.map { it.person })
    }

    @Test
    fun mostTradedByPeriodAndSeparately() {
        val l = listOf(
            g("a", "X", true, 10, 1_000.0), g("b", "X", true, 20, 3_000.0), g("a", "X", false, 25, 500.0),
            g("a", "X", true, 200, 9_999.0),
            g("c", "Y", false, 5, 7_000.0),
        )
        val d30 = CopyUebersicht.mostTraded(l, jetzt, 30)
        assertEquals(listOf("X", "Y"), d30.map { it.symbol })
        val x = d30[0]
        assertEquals(2, x.kaeufe)
        assertEquals(1, x.verkaeufe)
        assertEquals(4_000.0, x.kaufVolumen, 1e-9)
        assertEquals(500.0, x.verkaufVolumen, 1e-9)
        assertEquals(2, x.personen)
        // ahead by volume: Y with 7,000 before X with 4,500
        assertEquals("Y", CopyUebersicht.mostTraded(l, jetzt, 30, CopyUebersicht.Ordnung.VOLUMEN)[0].symbol)
        // a long period includes the old transaction
        assertEquals(3, CopyUebersicht.mostTraded(l, jetzt, 365).first { it.symbol == "X" }.kaeufe)
        // empty period
        assertTrue(CopyUebersicht.mostTraded(l, jetzt, 1).isEmpty())
    }

    @Test
    fun periodFollowsFilingDateWhenSet() {
        val l = listOf(Geschaeft("i:x", "X", "AAA", true, jetzt - 120 * T, 100.0, 10.0, gemeldet = jetzt - 10 * T))
        assertEquals(1, CopyUebersicht.mostTraded(l, jetzt, 30).size)
    }

    // Prices: day 900 = 10, day 950 = 20, today (day 1000) = 15
    private val kurse = mapOf("X" to mapOf(900L to 10.0, 950L to 20.0, 1000L to 15.0), "Y" to mapOf(900L to 10.0, 1000L to 12.0))
    private fun priceQuoteOf(s: String, t: Long): Double? = kurse[s]?.let { KongressAuswertung.Kurse.aus(it).am(t) }
    private fun heute(s: String): Double? = kurse[s]?.let { KongressAuswertung.Kurse.aus(it).letzter }

    @Test
    fun entryPriceWeightedByAmount() {
        // Buys on day 900 (price 10, amount 3,000) and day 950 (price 20, amount 1,000): (3000*10 + 1000*20) / 4000 = 12.5
        val l = listOf(g("a", "X", true, 100, 3_000.0), g("a", "X", true, 50, 1_000.0))
        val e = CopyUebersicht.entryPrices(l, ::priceQuoteOf, ::heute).single()
        assertEquals(12.5, e.einstieg, 1e-9)
        assertEquals(15.0, e.aktuell, 1e-9)
        assertEquals(15.0 / 12.5 - 1, e.abstand, 1e-9)
        assertEquals(2, e.kaeufe)
        assertEquals(4_000.0, e.betrag, 1e-9)
        assertEquals(jetzt - 100 * T, e.erstes)
        assertEquals(jetzt - 50 * T, e.letztes)
        // above the entry: not in the list „unter“ (below)
        assertTrue(CopyUebersicht.belowEntry(listOf(e)).isEmpty())
    }

    @Test
    fun belowEntryOnlyBelowLargestDiscountFirst() {
        // X: entry on day 950 at 20, today 15 (-25 %); Y: entry at 10, today 12 (+20 %)
        val l = listOf(g("a", "X", true, 50, 1_000.0), g("a", "Y", true, 100, 1_000.0), g("b", "Y", true, 100, 500.0))
        val u = CopyUebersicht.belowEntry(CopyUebersicht.entryPrices(l, ::priceQuoteOf, ::heute))
        assertEquals(listOf("X"), u.map { it.symbol })
        assertEquals(-0.25, u[0].abstand, 1e-9)
    }

    @Test
    fun soldAssetsNoLongerCount() {
        val l = listOf(g("a", "X", true, 50, 1_000.0), g("a", "X", false, 10, 1_000.0))
        assertTrue(CopyUebersicht.entryPrices(l, ::priceQuoteOf, ::heute).isEmpty())
        // partly sold: stays
        val teil = listOf(g("a", "X", true, 50, 1_000.0), g("a", "X", false, 10, 400.0))
        assertEquals(1, CopyUebersicht.entryPrices(teil, ::priceQuoteOf, ::heute).size)
    }

    @Test
    fun withoutPriceOrWithOwnPrice() {
        // Buy before the first price: without entry
        assertTrue(CopyUebersicht.entryPrices(listOf(g("a", "X", true, 500, 1_000.0)), ::priceQuoteOf, ::heute).isEmpty())
        // unknown stock
        assertTrue(CopyUebersicht.entryPrices(listOf(g("a", "Z", true, 50, 1_000.0)), ::priceQuoteOf, ::heute).isEmpty())
        // own price takes precedence over the closing price: 24 instead of 20
        val e = CopyUebersicht.entryPrices(listOf(g("a", "X", true, 50, 1_000.0, preis = 24.0)), ::priceQuoteOf, ::heute).single()
        assertEquals(24.0, e.einstieg, 1e-9)
        assertEquals(15.0 / 24.0 - 1, e.abstand, 1e-9)
    }

    @Test
    fun groupDiscountWithBuyers() {
        // X: a bought at 10 (amount 1,000), b at 20 (amount 1,000): average 15, today 15 -> no discount
        // Y: a bought at 10 (3,000), b at 10 (1,000), c at 10 (1,000): today 12 -> no discount
        // Z: three buyers, entry 20 (amount 1,000) and 20 (1,000) and 10 (2,000): average 15, today 12 -> -20 %
        val k = mapOf(
            "X" to KongressAuswertung.Kurse.aus(mapOf(900L to 10.0, 950L to 20.0, 1000L to 15.0)),
            "Z" to KongressAuswertung.Kurse.aus(mapOf(900L to 10.0, 950L to 20.0, 1000L to 12.0)),
        )
        val l = listOf(
            g("a", "X", true, 100, 1_000.0), g("b", "X", true, 50, 1_000.0),
            g("a", "Z", true, 50, 1_000.0), g("b", "Z", true, 50, 1_000.0), g("c", "Z", true, 100, 2_000.0),
        )
        val e = CopyUebersicht.entryPrices(l, { s, t -> k[s]?.am(t) }, { s -> k[s]?.letzter })
        val a = CopyUebersicht.discounts(e)
        assertEquals(listOf("Z"), a.map { it.symbol })
        assertEquals(15.0, a[0].einstieg, 1e-9)
        assertEquals(-0.2, a[0].abstand, 1e-9)
        assertEquals(3, a[0].kaeufer)
        assertEquals(4_000.0, a[0].betrag, 1e-9)
    }

    @Test
    fun discountsSortedByDiscount() {
        val k = mapOf(
            "P" to KongressAuswertung.Kurse.aus(mapOf(900L to 10.0, 1000L to 9.0)),
            "Q" to KongressAuswertung.Kurse.aus(mapOf(900L to 10.0, 1000L to 5.0)),
        )
        val l = listOf(g("a", "P", true, 100, 1_000.0), g("a", "Q", true, 100, 1_000.0))
        val a = CopyUebersicht.discounts(CopyUebersicht.entryPrices(l, { s, t -> k[s]?.am(t) }, { s -> k[s]?.letzter }))
        assertEquals(listOf("Q", "P"), a.map { it.symbol })
    }

    private fun positionOrValue(k: String, stueck: Double, wert: Double, art: String = "aktie") = Investoren.Position("N $k", k, "C$k", wert, stueck, art)

    @Test
    fun investorsFromQuarterComparison() {
        val neu = Investoren.Quartal("2026-06-30", "2026-08-14", 0.0, listOf(positionOrValue("A", 200.0, 4_000.0), positionOrValue("B", 100.0, 1_000.0), positionOrValue("C", 50.0, 500.0), positionOrValue("O", 10.0, 99.0, "call")))
        val alt = Investoren.Quartal("2026-03-31", "2026-05-15", 0.0, listOf(positionOrValue("A", 100.0, 1_500.0), positionOrValue("B", 100.0, 900.0), positionOrValue("D", 40.0, 800.0)))
        val inv = Investoren.Investor("x", "Xaver", "X Inc", "0000000001", "", "", listOf(neu, alt))
        val (trades, bestand) = CopyUebersicht.fromInvestors(listOf(inv))
        // Holdings: stocks of the last quarter, no options
        assertEquals(setOf("A", "B", "C"), bestand.map { it.symbol }.toSet())
        assertEquals(4_000.0, bestand.first { it.symbol == "A" }.wert, 1e-9)
        // A increased by 100 shares at 20, C new with 50 at 10, D sold (40 shares at 20); B unchanged
        val a = trades.first { it.symbol == "A" }
        assertTrue(a.kauf)
        assertEquals(2_000.0, a.betrag, 1e-9)
        assertEquals(20.0, a.preis!!, 1e-9)
        assertEquals(CopyUebersicht.dayOf("2026-08-14"), a.gemeldet)
        assertEquals(CopyUebersicht.dayOf("2026-06-30"), a.datum)
        assertEquals(500.0, trades.first { it.symbol == "C" }.betrag, 1e-9)
        val d = trades.first { it.symbol == "D" }
        assertFalse(d.kauf)
        assertEquals(800.0, d.betrag, 1e-9)
        assertTrue(trades.none { it.symbol == "B" })
    }

    @Test
    fun investorWithoutPriorQuarterHasOnlyHolding() {
        val q = Investoren.Quartal("2026-06-30", "2026-08-14", 0.0, listOf(positionOrValue("A", 10.0, 100.0)))
        val (trades, bestand) = CopyUebersicht.fromInvestors(listOf(Investoren.Investor("x", "X", "X", "1", "", "", listOf(q))))
        assertTrue(trades.isEmpty())
        assertEquals(1, bestand.size)
    }

    @Test
    fun insiderWithPriceAndHolding() {
        fun s(d: String, kauf: Boolean, n: Double, preis: Double, nach: Double?) =
            SecInsider.Geschaeft("a$d$kauf", "AAA", "A Corp", "1", "Meier", "S", "CEO", kauf, d, d, n, preis, n * preis, nach)
        val l = listOf(s("2026-05-01", true, 100.0, 10.0, 600.0), s("2026-06-01", true, 50.0, 12.0, 650.0), s("2026-07-01", false, 10.0, 15.0, 640.0))
        val (trades, bestand) = CopyUebersicht.fromInsiders(l)
        assertEquals(3, trades.size)
        assertEquals(10.0, trades[0].preis!!, 1e-9)
        assertEquals("s:Meier", trades[0].person)
        // Holdings after the last transaction: 640 shares at 15
        assertEquals(9_600.0, bestand.single().wert, 1e-9)
        // Entry from the reported price: (1000 * 10 + 600 * 12) / 1600 = 10.75; price today 9
        val e = CopyUebersicht.entryPrices(trades, { _, _ -> null }, { 9.0 }).single()
        assertEquals(10.75, e.einstieg, 1e-9)
        assertTrue(e.abstand < 0)
    }

    @Test
    fun priceStorageRoundTrip() {
        val e1 = KurseSpeicher.Eintrag("AAA", 123_456L, 365, KongressAuswertung.Kurse.aus(mapOf(100L to 1.5, 101L to 2.5)))
        val e2 = KurseSpeicher.Eintrag("BBB", 5L, 180, KongressAuswertung.Kurse(IntArray(0), FloatArray(0)))
        val l = KurseSpeicher.readFrom(KurseSpeicher.writeOut(listOf(e1, e2)))!!
        assertEquals(listOf("AAA", "BBB"), l.map { it.symbol })
        assertEquals(123_456L, l[0].am)
        assertEquals(365, l[0].tage)
        assertEquals(2.5, l[0].kurse.letzter!!, 1e-6)
        assertEquals(1.5, l[0].kurse.am(100 * T)!!, 1e-6)
        assertTrue(l[1].kurse.leer)
        assertNull(KurseSpeicher.readFrom(byteArrayOf(1, 2, 3)))
        assertNotNull(KurseSpeicher.readFrom(KurseSpeicher.writeOut(emptyList())))
    }

    @Test
    fun priceRangeAndFreshness() {
        assertEquals("6mo" to 180, KurseSpeicher.rangeOf(100))
        assertEquals("1y" to 365, KurseSpeicher.rangeOf(300))
        assertEquals("2y" to 730, KurseSpeicher.rangeOf(600))
        assertEquals("5y" to 1825, KurseSpeicher.rangeOf(1500))
        val e = KurseSpeicher.Eintrag("A", 1_000_000L, 365, KongressAuswertung.Kurse(IntArray(0), FloatArray(0)))
        assertTrue(KurseSpeicher.freshOne(e, 1_000_000L + 3_600_000L, 180))
        // too old
        assertFalse(KurseSpeicher.freshOne(e, 1_000_000L + 7 * 3_600_000L, 180))
        // does not reach back far enough
        assertFalse(KurseSpeicher.freshOne(e, 1_000_000L + 3_600_000L, 730))
        assertFalse(KurseSpeicher.freshOne(null, 0L, 1))
    }
}
