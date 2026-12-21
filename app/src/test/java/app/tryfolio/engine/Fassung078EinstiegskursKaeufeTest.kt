package app.tryfolio.engine

import app.tryfolio.engine.CopyUebersicht.Geschaeft
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Entry price with buys and sells (0.78): sales reduce the holding, after a complete sale the entry starts anew;
// for insiders only market buys and sells count.
class Fassung078EinstiegskursKaeufeTest {

    private val T = CopyUebersicht.TAG
    private val jetzt = 1_000 * T

    private fun g(kauf: Boolean, tageVorJetzt: Int, betrag: Double, preis: Double? = null, person: String = "a", symbol: String = "X") =
        Geschaeft(person, person.uppercase(), symbol, kauf, jetzt - tageVorJetzt * T, betrag, preis)

    // Prices: day 900 = 10, day 950 = 20, today (day 1000) = 15
    private val kurse = KongressAuswertung.Kurse.aus(mapOf(900L to 10.0, 950L to 20.0, 1000L to 15.0))
    private fun priceQuoteOf(s: String, t: Long): Double? = if (s == "X") kurse.am(t) else null
    private fun heute(s: String): Double? = if (s == "X") kurse.letzter else null
    private val ohneSplit: (String, Long, Long) -> Double = { _, _, _ -> 1.0 }

    private fun computeCycle(l: List<Geschaeft>, aktuell: (String) -> Double? = ::heute) = CopyUebersicht.entryPrices(l, ::priceQuoteOf, aktuell, ohneSplit)

    @Test
    fun partialSaleKeepsEntryAndReducesHolding() {
        // Buy 3,000 at 10, sale 1,200 without a price: 40 % gone, entry stays 10, 1,800 remain
        val e = computeCycle(listOf(g(true, 100, 3_000.0), g(false, 60, 1_200.0))).single()
        assertEquals(10.0, e.einstieg, 1e-9)
        assertEquals(1_800.0, e.betrag, 1e-9)
        assertEquals(1, e.kaeufe)
        assertEquals(0.5, e.abstand, 1e-9)
    }

    @Test
    fun buyAfterPartialSaleWeighsAgainstRemainder() {
        // Buy 3,000 at 10, sale 2,000 (remainder 1,000 at 10), buy 1,000 at 20: (1000*10 + 1000*20) / 2000 = 15
        val e = computeCycle(listOf(g(true, 100, 3_000.0), g(false, 70, 2_000.0), g(true, 50, 1_000.0))).single()
        assertEquals(15.0, e.einstieg, 1e-9)
        assertEquals(2_000.0, e.betrag, 1e-9)
        assertEquals(2, e.kaeufe)
        assertEquals(jetzt - 100 * T, e.erstes)
        assertEquals(jetzt - 50 * T, e.letztes)
        // today 15: exactly at entry, not below
        assertTrue(CopyUebersicht.belowEntry(listOf(e)).isEmpty())
    }

    @Test
    fun fullySoldIsDropped() {
        assertTrue(computeCycle(listOf(g(true, 100, 3_000.0), g(false, 60, 3_000.0))).isEmpty())
        // more sold than bought (holding from before the data): likewise gone
        assertTrue(computeCycle(listOf(g(true, 100, 3_000.0), g(false, 60, 9_000.0))).isEmpty())
    }

    @Test
    fun rebuyAfterFullSaleStartsOver() {
        // Buy at 10, everything sold, buy at 20: entry 20 instead of the mean 12.5; today 15, so 25 % below
        val e = computeCycle(listOf(g(true, 100, 3_000.0), g(false, 70, 3_000.0), g(true, 50, 1_000.0))).single()
        assertEquals(20.0, e.einstieg, 1e-9)
        assertEquals(1_000.0, e.betrag, 1e-9)
        assertEquals(1, e.kaeufe)
        assertEquals(jetzt - 50 * T, e.erstes)
        assertEquals(-0.25, e.abstand, 1e-9)
        assertEquals(listOf("X"), CopyUebersicht.belowEntry(listOf(e)).map { it.symbol })
    }

    @Test
    fun saleBeforeFirstBuyHasNoEffect() {
        val e = computeCycle(listOf(g(false, 120, 9_000.0), g(true, 100, 3_000.0))).single()
        assertEquals(10.0, e.einstieg, 1e-9)
        assertEquals(3_000.0, e.betrag, 1e-9)
    }

    @Test
    fun buyBeforeSaleOnSameDay() {
        // The sale comes first in the list, but counts after the buy of the same day
        val e = computeCycle(listOf(g(false, 100, 1_000.0), g(true, 100, 4_000.0))).single()
        assertEquals(3_000.0, e.betrag, 1e-9)
    }

    @Test
    fun saleWithPriceCountsInShares() {
        // 100 shares bought at 10, 50 shares sold at 20 (same amount): half remains, entry 10
        val halb = computeCycle(listOf(g(true, 100, 1_000.0, 10.0), g(false, 50, 1_000.0, 20.0))).single()
        assertEquals(10.0, halb.einstieg, 1e-9)
        assertEquals(500.0, halb.betrag, 1e-9)
        // 100 shares bought at 10, 100 shares sold at 5 (half the amount): nothing remains. Without closing prices, so that
        // the price 5 does not count as unexplained
        assertTrue(CopyUebersicht.entryPoints(listOf(g(true, 100, 1_000.0, 10.0), g(false, 50, 500.0, 5.0)), { _, _ -> null }, ::heute, ohneSplit).gehalten.isEmpty())
    }

    @Test
    fun saleWithPriceConvertedAfterSplit() {
        // 100 shares at 40 before a 1:4 split (today 400 shares at 10), then 200 shares sold at 20: half remains
        val splitTag = jetzt - 80 * T
        val faktor: (String, Long, Long) -> Double = { _, nach, _ -> if (nach < splitTag) 4.0 else 1.0 }
        val l = listOf(g(true, 100, 4_000.0, 40.0), g(false, 50, 4_000.0, 20.0))
        val e = CopyUebersicht.entryPrices(l, ::priceQuoteOf, ::heute, faktor).single()
        assertEquals(10.0, e.einstieg, 1e-9)
        assertEquals(2_000.0, e.betrag, 1e-9)
    }

    @Test
    fun personsAndStocksSeparate() {
        val l = listOf(
            g(true, 100, 3_000.0, person = "a"), g(false, 60, 3_000.0, person = "a"),
            g(true, 50, 1_000.0, person = "b"),
        )
        val e = computeCycle(l).single()
        assertEquals("b", e.person)
        assertEquals(20.0, e.einstieg, 1e-9)
        // Group: only b counts, today 15 against 20
        val a = CopyUebersicht.discounts(listOf(e)).single()
        assertEquals(1, a.kaeufer)
        assertEquals(-0.25, a.abstand, 1e-9)
    }

    @Test
    fun buyWithoutPriceCountsForHoldingNotEntry() {
        // Buy before the first price (2,000) and buy at 20 (1,000); sale of 1,500 takes half of both
        val e = computeCycle(listOf(g(true, 500, 2_000.0), g(true, 50, 1_000.0), g(false, 20, 1_500.0))).single()
        assertEquals(20.0, e.einstieg, 1e-9)
        assertEquals(500.0, e.betrag, 1e-9)
        assertEquals(1, e.kaeufe)
    }

    @Test
    fun form4OnlyOpenMarketBuyAndSale() {
        fun zeile(code: String, tag: Int, stueck: Int, preis: String, nach: Int) = "<nonDerivativeTransaction><transactionDate><value>2026-03-0$tag</value></transactionDate>" +
            "<transactionCoding><transactionCode>$code</transactionCode></transactionCoding>" +
            "<transactionAmounts><transactionShares><value>${stueck * 100}</value></transactionShares>" +
            "<transactionPricePerShare><value>$preis</value></transactionPricePerShare></transactionAmounts>" +
            "<postTransactionAmounts><sharesOwnedFollowingTransaction><value>$nach</value></sharesOwnedFollowingTransaction></postTransactionAmounts>" +
            "<ownershipNature><directOrIndirectOwnership><value>D</value></directOrIndirectOwnership></ownershipNature></nonDerivativeTransaction>"
        val xml = "<ownershipDocument><issuer><issuerCik>0000000001</issuerCik><issuerName>A Corp</issuerName><issuerTradingSymbol>AAA</issuerTradingSymbol></issuer>" +
            "<reportingOwner><reportingOwnerId><rptOwnerName>Meier Anna</rptOwnerName></reportingOwnerId>" +
            "<reportingOwnerRelationship><isDirector>0</isDirector><isOfficer>1</isOfficer><officerTitle>CEO</officerTitle></reportingOwnerRelationship></reportingOwner>" +
            "<nonDerivativeTable>" +
            // Grant (A), option exercise (M), gift (G), tax withholding (F): no market buys
            zeile("A", 1, 1, "0", 1_000) + zeile("M", 1, 2, "3", 1_200) + zeile("G", 2, 3, "0", 900) + zeile("F", 2, 4, "30", 500) +
            zeile("P", 3, 5, "20", 1_000) + zeile("S", 5, 2, "40", 800) +
            "</nonDerivativeTable></ownershipDocument>"
        val l = SecInsider.parseForm4(xml, "0000000001-26-000001", "2026-03-06")
        assertEquals(2, l.size)
        val kauf = l.single { it.kauf }
        assertEquals(500.0, kauf.n, 1e-9)
        assertEquals(20.0, kauf.preis, 1e-9)
        val verkauf = l.single { !it.kauf }
        assertEquals(200.0, verkauf.n, 1e-9)
        // Entry only from the buy: 500 shares at 20, of which 200 sold; today 15
        val (trades, _) = CopyUebersicht.fromInsiders(l)
        val e = CopyUebersicht.entryPrices(trades, { _, _ -> null }, { 15.0 }, ohneSplit).single()
        assertEquals(20.0, e.einstieg, 1e-9)
        assertEquals(6_000.0, e.betrag, 1e-9)
        assertEquals(1, e.kaeufe)
        assertEquals(-0.25, e.abstand, 1e-9)
    }

    @Test
    fun insiderTradeFromRegister() {
        val k = CopyUebersicht.insiderTrade(" Anna Meier ", "SAP.DE", true, false, "2026-02-03", 50_000.0, 200.0, "EUR", "EUR")
        assertNotNull(k)
        assertEquals("anna meier", k!!.person)
        assertEquals("Anna Meier", k.name)
        assertEquals("SAP.DE", k.symbol)
        assertTrue(k.kauf)
        assertEquals(CopyUebersicht.dayOf("2026-02-03"), k.datum)
        assertEquals(200.0, k.preis!!, 1e-9)
        // without a price the amount stays, the price then comes from the day
        assertNull(CopyUebersicht.insiderTrade("Anna Meier", "SAP.DE", false, true, "2026-02-03", 50_000.0, null, "EUR", "EUR")!!.preis)
        // different currency than the prices, neither buy nor sale, without person, without amount, without day: nothing
        assertNull(CopyUebersicht.insiderTrade("Anna Meier", "SAP.DE", true, false, "2026-02-03", 50_000.0, 200.0, "USD", "EUR"))
        assertNull(CopyUebersicht.insiderTrade("Anna Meier", "SAP.DE", true, false, "2026-02-03", 50_000.0, 200.0, "", ""))
        assertNull(CopyUebersicht.insiderTrade("Anna Meier", "SAP.DE", false, false, "2026-02-03", 50_000.0, 200.0, "EUR", "EUR"))
        assertNull(CopyUebersicht.insiderTrade("", "SAP.DE", true, false, "2026-02-03", 50_000.0, 200.0, "EUR", "EUR"))
        assertNull(CopyUebersicht.insiderTrade("Anna Meier", "SAP.DE", true, false, "2026-02-03", null, 200.0, "EUR", "EUR"))
        assertNull(CopyUebersicht.insiderTrade("Anna Meier", "SAP.DE", true, false, "", 50_000.0, 200.0, "EUR", "EUR"))
    }

    private fun allEntryFacts(l: List<Geschaeft>) = CopyUebersicht.entryPoints(l, ::priceQuoteOf, ::heute, ohneSplit)

    @Test
    fun partialSaleStaysWithShare() {
        // Buy 3,000 at 10, sale 1,200 on day 940: reduced by 40 %, still held, nothing under sold
        val e = allEntryFacts(listOf(g(true, 100, 3_000.0), g(false, 60, 1_200.0)))
        val h = e.gehalten.single()
        assertEquals(0.4, h.reduziert, 1e-9)
        assertEquals(jetzt - 60 * T, h.verkauftAm)
        assertEquals(false, h.verkauft)
        assertNull(h.verkaufskurs)
        assertTrue(e.verkauft.isEmpty())
        // without a sale: no share
        assertEquals(0.0, allEntryFacts(listOf(g(true, 100, 3_000.0))).gehalten.single().reduziert, 1e-9)
        // two partial sales and one additional buy: 3,000 + 1,000 bought, remainder (3,000 * 0.5 + 1,000) * 0.8 = 2,000, so 50 %
        val m = allEntryFacts(listOf(g(true, 100, 3_000.0), g(false, 80, 1_500.0), g(true, 50, 1_000.0), g(false, 20, 500.0))).gehalten.single()
        assertEquals(0.5, m.reduziert, 1e-9)
        assertEquals(2_000.0, m.betrag, 1e-9)
    }

    @Test
    fun fullSaleStaysVisible() {
        // Buy 3,000 at 10, everything sold on day 940: no longer held, but under sold with 100 %
        val e = allEntryFacts(listOf(g(true, 100, 3_000.0), g(false, 60, 3_000.0)))
        assertTrue(e.gehalten.isEmpty())
        val v = e.verkauft.single()
        assertTrue(v.verkauft)
        assertEquals(1.0, v.reduziert, 1e-9)
        assertEquals(jetzt - 60 * T, v.verkauftAm)
        // last entry price 10, today 15: 50 % above; without a price in the filing no sale price
        assertEquals(10.0, v.einstieg, 1e-9)
        assertEquals(0.5, v.abstand, 1e-9)
        assertNull(v.verkaufskurs)
        // counts neither in „unter Einstiegskurs“ nor in the group average
        assertTrue(CopyUebersicht.belowEntry(e.verkauft).isEmpty())
        assertTrue(CopyUebersicht.discounts(e.verkauft).isEmpty())
        // einstaende still returns only what is held
        assertTrue(computeCycle(listOf(g(true, 100, 3_000.0), g(false, 60, 3_000.0))).isEmpty())
    }

    @Test
    fun fullSaleWithPriceHasSalePrice() {
        // 100 shares bought at 20; 40 shares sold at 22 and 60 at 24: sale price (880 + 1440) / 100 = 23.2
        val e = allEntryFacts(listOf(g(true, 50, 2_000.0, 20.0), g(false, 30, 880.0, 22.0), g(false, 10, 1_440.0, 24.0)))
        assertTrue(e.gehalten.isEmpty())
        val v = e.verkauft.single()
        assertEquals(20.0, v.einstieg, 1e-9)
        assertEquals(23.2, v.verkaufskurs!!, 1e-9)
        assertEquals(jetzt - 10 * T, v.verkauftAm)
        // today 15 against entry 20
        assertEquals(-0.25, v.abstand, 1e-9)
    }

    @Test
    fun rebuyAfterFullSaleShowsBoth() {
        // Round 1: buy at 10, everything sold. Round 2: buy at 20, 25 % sold.
        val l = listOf(g(true, 100, 3_000.0), g(false, 70, 3_000.0), g(true, 50, 1_000.0), g(false, 20, 250.0))
        val e = allEntryFacts(l)
        val h = e.gehalten.single()
        assertEquals(20.0, h.einstieg, 1e-9)
        assertEquals(0.25, h.reduziert, 1e-9)
        // the completed round appears exactly once under sold, with its own entry and sale day
        val v = e.verkauft.single()
        assertEquals(10.0, v.einstieg, 1e-9)
        assertEquals(jetzt - 70 * T, v.verkauftAm)
        assertEquals(jetzt - 100 * T, v.erstes)
    }

    @Test
    fun severalRoundsOnlyLatestSold() {
        // two completed rounds of the same person in the same stock: the newest remains (entry 20)
        val l = listOf(g(true, 100, 3_000.0), g(false, 70, 3_000.0), g(true, 50, 1_000.0), g(false, 20, 1_000.0))
        val e = allEntryFacts(l)
        assertTrue(e.gehalten.isEmpty())
        val v = e.verkauft.single()
        assertEquals(20.0, v.einstieg, 1e-9)
        assertEquals(jetzt - 20 * T, v.verkauftAm)
    }

    @Test
    fun saleWithoutPriorBuyGivesNoEntry() {
        // only sales (holding from before the data): no entry price known, so neither held nor sold
        val e = allEntryFacts(listOf(g(false, 60, 3_000.0)))
        assertTrue(e.gehalten.isEmpty())
        assertTrue(e.verkauft.isEmpty())
    }

    @Test
    fun exitsPerStock() {
        // a and b have sold X completely (a on day 940, b on day 980), c still holds
        val l = listOf(
            g(true, 100, 3_000.0, person = "a"), g(false, 60, 3_000.0, person = "a"),
            g(true, 50, 1_000.0, person = "b"), g(false, 20, 1_000.0, person = "b"),
            g(true, 50, 1_000.0, person = "c"),
        )
        val e = allEntryFacts(l)
        assertEquals(listOf("c"), e.gehalten.map { it.person })
        val a = CopyUebersicht.exits(e.verkauft).single()
        assertEquals("X", a.symbol)
        assertEquals(2, a.personen)
        assertEquals(jetzt - 20 * T, a.letzter)
        // Entry weighted by amount: (3000 * 10 + 1000 * 20) / 4000 = 12.5; today 15
        assertEquals(12.5, a.einstieg, 1e-9)
        assertEquals(15.0 / 12.5 - 1, a.abstand, 1e-9)
        // newest seller first
        assertEquals(listOf("B", "A"), a.namen.map { it.first })
        // the group average of those held knows only c
        assertEquals(1, CopyUebersicht.discounts(e.gehalten).single().kaeufer)
    }

    // Sale with price and reported holding before and after (as in Form 4)
    private fun v(tageVorJetzt: Int, betrag: Double, preis: Double?, vor: Double? = null, nach: Double? = null, person: String = "a", symbol: String = "X") =
        Geschaeft(person, person.uppercase(), symbol, false, jetzt - tageVorJetzt * T, betrag, preis, vor = vor, nach = nach)

    @Test
    fun sellersWithoutBuyWithRemainingHolding() {
        // never bought on the market: 50 shares at 11 (holding 200 -> 150), 50 shares at 22 (150 -> 100)
        val e = allEntryFacts(listOf(v(60, 550.0, 11.0, 200.0, 150.0), v(20, 1_100.0, 22.0, 150.0, 100.0)))
        assertTrue(e.gehalten.isEmpty())
        assertTrue(e.verkauft.isEmpty())
        val o = e.ohneKauf.single()
        assertEquals("a", o.person)
        assertEquals(1_650.0, o.betrag, 1e-9)
        assertEquals(2, o.verkaeufe)
        assertEquals(jetzt - 20 * T, o.verkauftAm)
        // Sale price 1,650 / 100 shares = 16.5; today 15; holding from 200 down to 100
        assertEquals(16.5, o.verkaufskurs!!, 1e-9)
        assertEquals(15.0 / 16.5 - 1, o.abstand!!, 1e-9)
        assertEquals(0.5, o.reduziert!!, 1e-9)
        // everything disposed of: 100 %
        assertEquals(1.0, allEntryFacts(listOf(v(20, 3_000.0, 30.0, 100.0, 0.0))).ohneKauf.single().reduziert!!, 1e-9)
    }

    @Test
    fun sellersWithoutBuyWithoutRemainingHolding() {
        // Amount range without price and without holding: sum and day, otherwise nothing invented
        val o = allEntryFacts(listOf(g(false, 60, 8_000.0), g(false, 30, 2_000.0))).ohneKauf.single()
        assertEquals(10_000.0, o.betrag, 1e-9)
        assertEquals(jetzt - 30 * T, o.verkauftAm)
        assertNull(o.verkaufskurs)
        assertNull(o.abstand)
        assertNull(o.reduziert)
        // if the holding is missing for one of the sales, there is no percentage
        assertNull(allEntryFacts(listOf(v(60, 1_000.0, 20.0, 200.0, 150.0), v(20, 1_500.0, 30.0))).ohneKauf.single().reduziert)
        // unknown stock without today's price: entry stays, without comparison
        val z = allEntryFacts(listOf(v(20, 1_500.0, 30.0, symbol = "Z"))).ohneKauf.single()
        assertEquals(30.0, z.verkaufskurs!!, 1e-9)
        assertNull(z.abstand)
    }

    @Test
    fun noDuplicationWithoutBuy() {
        // completed round, then further sales: one entry with entry price, none without
        val runde = allEntryFacts(listOf(g(true, 100, 3_000.0), g(false, 70, 3_000.0), g(false, 20, 5_000.0)))
        assertEquals(10.0, runde.verkauft.single().einstieg, 1e-9)
        assertEquals(jetzt - 20 * T, runde.verkauft.single().verkauftAm)
        assertTrue(runde.ohneKauf.isEmpty())
        // first sold, then bought and held: only the held position
        val spaeter = allEntryFacts(listOf(g(false, 120, 9_000.0), g(true, 100, 3_000.0)))
        assertEquals(1, spaeter.gehalten.size)
        assertTrue(spaeter.verkauft.isEmpty())
        assertTrue(spaeter.ohneKauf.isEmpty())
        // first sold, then bought and all sold: only the round
        val beides = allEntryFacts(listOf(g(false, 120, 9_000.0), g(true, 100, 3_000.0), g(false, 60, 3_000.0)))
        assertEquals(1, beides.verkauft.size)
        assertTrue(beides.ohneKauf.isEmpty())
        // another person in the same stock stays separate
        val zwei = allEntryFacts(listOf(g(true, 100, 3_000.0, person = "a"), g(false, 30, 2_000.0, person = "b")))
        assertEquals(listOf("a"), zwei.gehalten.map { it.person })
        assertEquals(listOf("b"), zwei.ohneKauf.map { it.person })
        // counts neither in the group average nor in „unter Einstiegskurs“
        assertEquals(1, computeCycle(listOf(g(true, 100, 3_000.0, person = "a"), g(false, 30, 2_000.0, person = "b"))).size)
    }

    @Test
    fun withoutBuyOnlyInPeriod() {
        val l = listOf(v(400, 1_000.0, 20.0), v(30, 1_500.0, 20.0))
        val o = CopyUebersicht.entryPoints(l, ::priceQuoteOf, ::heute, ohneSplit, verkaufAb = jetzt - 365 * T).ohneKauf.single()
        assertEquals(1_500.0, o.betrag, 1e-9)
        assertEquals(1, o.verkaeufe)
        assertTrue(CopyUebersicht.entryPoints(listOf(v(400, 1_000.0, 20.0)), ::priceQuoteOf, ::heute, ohneSplit, verkaufAb = jetzt - 365 * T).ohneKauf.isEmpty())
    }

    @Test
    fun disposalsPerStock() {
        val l = listOf(
            v(60, 500.0, 10.0, 200.0, 150.0, person = "a"), v(20, 2_000.0, 20.0, 100.0, 0.0, person = "b"),
            v(10, 500.0, null, person = "c", symbol = "Y"),
        )
        val a = CopyUebersicht.disposals(allEntryFacts(l).ohneKauf)
        assertEquals(listOf("X", "Y"), a.map { it.symbol })
        assertEquals(2_500.0, a[0].betrag, 1e-9)
        assertEquals(2, a[0].personen)
        assertEquals(jetzt - 20 * T, a[0].letzter)
        // 50 shares at 10 and 100 shares at 20: 2,500 / 150; today 15
        assertEquals(2_500.0 / 150, a[0].verkaufskurs!!, 1e-9)
        assertEquals(15.0 / (2_500.0 / 150) - 1, a[0].abstand!!, 1e-9)
        // largest seller first, with the reported reduction
        assertEquals(listOf("B", "A"), a[0].namen.map { it.first })
        assertEquals(1.0, a[0].namen[0].third!!, 1e-9)
        assertEquals(0.25, a[0].namen[1].third!!, 1e-9)
        // without a price: no sale price, no comparison
        assertNull(a[1].verkaufskurs)
        assertNull(a[1].abstand)
    }

    @Test
    fun form4SaleWithoutBuyOnlyCodeS() {
        fun zeile(code: String, tag: Int, stueck: Int, preis: String, nach: Int) = "<nonDerivativeTransaction><transactionDate><value>2026-03-0$tag</value></transactionDate>" +
            "<transactionCoding><transactionCode>$code</transactionCode></transactionCoding>" +
            "<transactionAmounts><transactionShares><value>$stueck</value></transactionShares>" +
            "<transactionPricePerShare><value>$preis</value></transactionPricePerShare></transactionAmounts>" +
            "<postTransactionAmounts><sharesOwnedFollowingTransaction><value>$nach</value></sharesOwnedFollowingTransaction></postTransactionAmounts>" +
            "<ownershipNature><directOrIndirectOwnership><value>D</value></directOrIndirectOwnership></ownershipNature></nonDerivativeTransaction>"
        val xml = "<ownershipDocument><issuer><issuerCik>0000000001</issuerCik><issuerName>A Corp</issuerName><issuerTradingSymbol>AAA</issuerTradingSymbol></issuer>" +
            "<reportingOwner><reportingOwnerId><rptOwnerName>Meier Anna</rptOwnerName></reportingOwnerId>" +
            "<reportingOwnerRelationship><isDirector>0</isDirector><isOfficer>1</isOfficer><officerTitle>CEO</officerTitle></reportingOwnerRelationship></reportingOwner>" +
            "<nonDerivativeTable>" +
            // Grant (A), exercise (M), shares withheld for taxes (F), gift (G): no market sales
            zeile("A", 1, 500, "0", 1_500) + zeile("M", 1, 300, "3", 1_800) + zeile("F", 2, 400, "30", 1_400) + zeile("G", 2, 400, "0", 1_000) +
            zeile("S", 3, 200, "40", 800) +
            "</nonDerivativeTable></ownershipDocument>"
        val l = SecInsider.parseForm4(xml, "0000000001-26-000002", "2026-03-04")
        val s = l.single()
        assertEquals(false, s.kauf)
        assertEquals(200.0, s.n, 1e-9)
        assertEquals(8_000.0, s.wert, 1e-9)
        val (trades, _) = CopyUebersicht.fromInsiders(l)
        val e = CopyUebersicht.entryPoints(trades, { _, _ -> null }, { 50.0 }, ohneSplit)
        assertTrue(e.gehalten.isEmpty())
        assertTrue(e.verkauft.isEmpty())
        val o = e.ohneKauf.single()
        // only the market sale: 200 shares at 40, holding from 1,000 to 800
        assertEquals(8_000.0, o.betrag, 1e-9)
        assertEquals(40.0, o.verkaufskurs!!, 1e-9)
        assertEquals(0.25, o.abstand!!, 1e-9)
        assertEquals(0.2, o.reduziert!!, 1e-9)
    }

    @Test
    fun unexplainedPriceUsesClose() {
        // Filing states 2,000 per share (old denomination before an unknown 100:1 reverse split), closing price of the
        // day 20, no split data: entry 20 instead of 2,000, the amount stays
        val e = computeCycle(listOf(g(true, 50, 10_000.0, 2_000.0))).single()
        assertEquals(20.0, e.einstieg, 1e-9)
        assertEquals(10_000.0, e.betrag, 1e-9)
        // today 15: 25 % below instead of 99 %
        assertEquals(-0.25, e.abstand, 1e-9)
        // known 100:1 reverse split afterwards (100 shares back then become 1): price 0.2 corresponds to 20 today
        val zusammen: (String, Long, Long) -> Double = { _, _, _ -> 0.01 }
        val z = CopyUebersicht.entryPrices(listOf(g(true, 50, 1_000.0, 0.2)), ::priceQuoteOf, ::heute, zusammen).single()
        assertEquals(20.0, z.einstieg, 1e-9)
        assertEquals(1_000.0, z.betrag, 1e-9)
        // several reverse splits of which the list knows only one: price stays unexplained, closing price applies
        val teil: (String, Long, Long) -> Double = { _, _, _ -> 0.1 }
        val t = CopyUebersicht.entryPrices(listOf(g(true, 50, 1_000.0, 0.02)), ::priceQuoteOf, ::heute, teil).single()
        assertEquals(20.0, t.einstieg, 1e-9)
        // small deviation (buy during the day): the reported price stays
        assertEquals(22.0, computeCycle(listOf(g(true, 50, 1_000.0, 22.0))).single().einstieg, 1e-9)
    }

    @Test
    fun unverifiablePriceDoesNotCount() {
        // Buy before the first price (day 500), price 2,000: without split data the price does not count as an entry; the row remains as
        // unverified, though, and does not disappear (Runde 15: it is listed under "Kurs nicht vergleichbar")
        val l = listOf(g(true, 500, 10_000.0, 2_000.0))
        assertTrue(CopyUebersicht.entryPoints(l, ::priceQuoteOf, ::heute, ohneSplit, splitBekannt = { false }).gehalten.single().ungeprueft)
        // with split data the converted price applies
        assertEquals(2_000.0, CopyUebersicht.entryPoints(l, ::priceQuoteOf, ::heute, ohneSplit, splitBekannt = { true }).gehalten.single().einstieg, 1e-9)
        // a second, verifiable buy carries the entry alone; the unverifiable one still counts towards the holding
        val zwei = CopyUebersicht.entryPoints(l + g(true, 50, 1_000.0, 20.0), ::priceQuoteOf, ::heute, ohneSplit, splitBekannt = { false }).gehalten.single()
        assertEquals(20.0, zwei.einstieg, 1e-9)
        assertEquals(1, zwei.kaeufe)
        assertFalse(zwei.ungeprueft)
        // a real crash stays visible: buy at 20 (closing price 20), today 0.2
        val absturz = CopyUebersicht.entryPrices(listOf(g(true, 50, 1_000.0, 20.0)), ::priceQuoteOf, { 0.2 }, ohneSplit).single()
        assertEquals(-0.99, absturz.abstand, 1e-9)
    }

    @Test
    fun unexplainedSellPrice() {
        // Sale without a prior buy with price 3,000 at closing price 20 (day 980): sale price 20, sum stays
        val o = allEntryFacts(listOf(v(20, 30_000.0, 3_000.0))).ohneKauf.single()
        assertEquals(20.0, o.verkaufskurs!!, 1e-9)
        assertEquals(30_000.0, o.betrag, 1e-9)
        assertEquals(-0.25, o.abstand!!, 1e-9)
    }
}
