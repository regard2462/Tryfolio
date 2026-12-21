package app.tryfolio.engine

import app.tryfolio.i18n.Runde11Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// round 11: recovery after a network outage, disabled sources visible, entry prices after splits.
class Fassung081Runde11Test {

    private val voll = mapOf("EUR" to 1.0, "USD" to 1.09, "GBP" to 0.85)

    // ---- 2548, 2549: exchange rates

    @Test fun tableWithoutDollarIsNotComplete() {
        assertFalse(Runde11.isFxComplete(mapOf("EUR" to 1.0, "RUB" to 95.0)))
        assertTrue(Runde11.isFxComplete(voll))
    }

    @Test fun missingDollarRefetchedAfterAMinuteNotAnHour() {
        val ohneDollar = mapOf("EUR" to 1.0, "RUB" to 95.0)
        assertFalse(Runde11.shouldRefetchFx(ohneDollar, emptySet(), letzterErfolg = 1_000L, letzterVersuch = 1_000L, jetzt = 30_000L))
        assertTrue(Runde11.shouldRefetchFx(ohneDollar, emptySet(), 1_000L, 1_000L, 62_000L))
        assertTrue(Runde11.shouldRefetchFx(mapOf("EUR" to 1.0), emptySet(), 0L, 0L, 60_000L))
    }

    @Test fun completeTableLastsAnHourWithoutExtraFetches() {
        assertFalse(Runde11.shouldRefetchFx(voll, emptySet(), 1_000L, 1_000L, 1_000L + 3_599_000L))
        assertTrue(Runde11.shouldRefetchFx(voll, emptySet(), 1_000L, 1_000L, 1_000L + 3_600_000L))
    }

    @Test fun missingRareCurrencyRefetchesAfterTenMinutesNotEveryMinute() {
        assertFalse(Runde11.shouldRefetchFx(voll, setOf("TWD"), 1_000L, 1_000L, 1_000L + 120_000L))
        assertTrue(Runde11.shouldRefetchFx(voll, setOf("TWD"), 1_000L, 1_000L, 1_000L + 600_000L))
        assertFalse(Runde11.shouldRefetchFx(voll, setOf("USD", "EUR", "GBP"), 1_000L, 1_000L, 1_000L + 600_000L))
    }

    @Test fun backwardClockJumpCountsAsDue() {
        assertTrue(Runde11.shouldRefetchFx(voll, emptySet(), 10_000_000L, 10_000_000L, 5_000L))
    }

    // ---- 2548: network return

    @Test fun recoveryWithoutOutageTriggersNothing() {
        val r = Runde11.Rueckkehr()
        assertFalse(r.reportIt(10_000L, fehlerstand = false))
    }

    @Test fun recoveryAfterOutageTriggersOnceThenPauses() {
        val r = Runde11.Rueckkehr(abstandMs = 3_000L)
        r.markLost()
        assertTrue(r.reportIt(10_000L, false))
        r.markLost()
        assertFalse(r.reportIt(11_000L, false))
        assertTrue(r.reportIt(13_500L, false))
    }

    @Test fun recoveryDetectsLostErrorStateWithoutReport() {
        val r = Runde11.Rueckkehr()
        assertTrue(r.reportIt(10_000L, fehlerstand = true))
        assertFalse(r.reportIt(20_000L, fehlerstand = false))
    }

    @Test fun watchdogReportsOutageAndRecovery() {
        val w = Runde10c.Waechter()
        var aus = 0
        var zurueck = 0
        w.beiAusfall = { aus++ }
        w.beiRueckkehr = { zurueck++ }
        w.recordFailure(1_000L, "a"); w.recordFailure(1_001L, "b")
        assertEquals(0, aus)
        w.recordFailure(1_002L, "c")
        assertEquals(1, aus)
        w.recordFailure(1_003L, "a")
        assertEquals(1, aus)
        w.answerFor(7_000L)
        assertEquals(1, zurueck)
        w.answerFor(8_000L)
        assertEquals(1, zurueck)
    }

    @Test fun resettingWatchdogOpensImmediately() {
        val w = Runde10c.Waechter()
        w.recordFailure(1_000L, "a"); w.recordFailure(1_001L, "b"); w.recordFailure(1_002L, "c")
        assertTrue(w.shouldBlock(1_500L))
        w.resetState(1_600L)
        assertFalse(w.withoutNetwork(1_700L))
        assertFalse(w.shouldBlock(1_700L))
    }

    // ---- 2550, part 3: disabled sources

    @Test fun krakenOffAffectsCryptoEcbOffAffectsForex() {
        val ohneKraken: (String) -> Boolean = { it != Quellenrang.Q.KRAKEN }
        assertEquals(listOf(Quellenrang.Q.KRAKEN), Runde11.affectedSources("CRYPTO", false, ohneKraken))
        assertTrue(Runde11.affectedSources("STOCK", false, ohneKraken).isEmpty())
        val ohneEzb: (String) -> Boolean = { it != Quellenrang.Q.EZB }
        assertEquals(listOf(Quellenrang.Q.EZB), Runde11.affectedSources("CURRENCY", true, ohneEzb))
        assertTrue(Runde11.affectedSources("COMMODITY", false, ohneEzb).isEmpty())
    }

    @Test fun yahooOffAffectsOnlyPagesWithCachedPrice() {
        val ohneYahoo: (String) -> Boolean = { it != Quellenrang.Q.YAHOO }
        assertEquals(listOf(Quellenrang.Q.YAHOO), Runde11.affectedSources("STOCK", true, ohneYahoo))
        assertTrue(Runde11.affectedSources("STOCK", false, ohneYahoo).isEmpty())
    }

    @Test fun orderNamesFirstQueriedSource() {
        val stufen = listOf("yahoo", "finnhub", "massive", "tiingo")
        val ohneYahoo: (String) -> Boolean = { it != "yahoo" }
        assertEquals("finnhub" to 2, Runde11.mainAndRest(stufen, ohneYahoo))
        assertEquals("yahoo" to 3, Runde11.mainAndRest(stufen) { true })
        assertEquals(null to 0, Runde11.mainAndRest(stufen) { false })
    }

    @Test fun bothLanguagesHaveSameKeys() {
        assertEquals(Runde11Texte.keyOf(true), Runde11Texte.keyOf(false))
        for (k in Runde11Texte.keyOf(true)) {
            assertTrue(k, Runde11Texte.text(true, k, "x").isNotBlank())
            assertTrue(k, Runde11Texte.text(false, k, "x").isNotBlank())
        }
    }

    @Test fun listJoinsNamesWithAnd() {
        assertEquals("Kraken", Runde11Texte.listOfItems(listOf("Kraken"), true))
        assertEquals("Kraken und EZB", Runde11Texte.listOfItems(listOf("Kraken", "EZB"), true))
        assertEquals("A, B and C", Runde11Texte.listOfItems(listOf("A", "B", "C"), false))
    }

    @Test fun textsWithoutAnyDash() {
        for (de in listOf(true, false)) for (k in Runde11Texte.keyOf(de)) {
            val t = Runde11Texte.text(de, k, "x")
            assertFalse(t, t.contains('—') || t.contains('–'))
        }
    }

    // ---- 2518: entry prices after splits

    private fun priceDiscount(s: String, abstand: Double) = CopyUebersicht.Abschlag(s, 10.0, 10.0 * (1 + abstand), abstand, 2, 1_000_000.0)

    @Test fun lossOverNinetyFivePercentIsNotComparable() {
        assertTrue(Runde11.isNotComparable(-1.0))
        assertTrue(Runde11.isNotComparable(-0.999))
        assertTrue(Runde11.isNotComparable(-0.961))
        assertTrue(Runde11.isNotComparable(-0.95))
        assertFalse(Runde11.isNotComparable(-0.94))
        assertFalse(Runde11.isNotComparable(-0.3))
        assertTrue(Runde11.isNotComparable(Double.NaN))
    }

    @Test fun splittingSeparatesIncomparableFromRanking() {
        val l = listOf(priceDiscount("YYAI", -1.0), priceDiscount("CABO", -0.977), priceDiscount("AAA", -0.6), priceDiscount("BBB", -0.2))
        val a = Runde11.splitByActivity(l)
        assertEquals(listOf("AAA", "BBB"), a.rangliste.map { it.symbol })
        assertEquals(listOf("YYAI", "CABO"), a.nichtVergleichbar.map { it.symbol })
    }

    private fun lotCostBasis(person: String, symbol: String, einstieg: Double, jetzt: Double) = CopyUebersicht.Einstand(
        person = person, name = person, symbol = symbol, einstieg = einstieg, aktuell = jetzt, abstand = jetzt / einstieg - 1,
        erstes = 0L, letztes = 0L, kaeufe = 1, betrag = 100_000.0,
    )

    @Test fun discountsYieldAllRowsAndSplitSeparates() {
        val e = listOf(lotCostBasis("p1", "YYAI", 1.0, 0.0008), lotCostBasis("p2", "YYAI", 1.2, 0.0008), lotCostBasis("p1", "ZZZ", 10.0, 8.0))
        val ab = CopyUebersicht.discounts(e)
        assertEquals(2, ab.size)
        val a = Runde11.splitByActivity(ab)
        assertEquals(listOf("ZZZ"), a.rangliste.map { it.symbol })
        assertEquals(listOf("YYAI"), a.nichtVergleichbar.map { it.symbol })
    }

    @Test fun emptyListStaysEmpty() {
        val a = Runde11.splitByActivity(emptyList())
        assertTrue(a.rangliste.isEmpty() && a.nichtVergleichbar.isEmpty())
    }

    // ---- quarterly figures: missing connection is not an error of the source

    @Test fun nasdaqWithoutConnectionPausesBrieflyAndRemembersNothing() = kotlinx.coroutines.runBlocking {
        var zeit = 1_000_000L
        var antwort = app.tryfolio.market.MarketApi.Antwort(0, null)
        val a = app.tryfolio.market.NasdaqAbruf(netz = { _ -> antwort }, uhr = { zeit }, abstandMs = 0)
        assertEquals(null, a.fetchOrGet("x", { 60_000L }) { it })
        assertTrue(a.isPaused())
        // after ten seconds (instead of 15 minutes) the next fetch goes through again
        zeit += 11_000L
        assertFalse(a.isPaused())
        antwort = app.tryfolio.market.MarketApi.Antwort(200, "abc")
        assertEquals("abc", a.fetchOrGet("x", { 60_000L }) { it })
    }

    @Test fun networkRestoreLiftsShortNasdaqPauseRejectionStays() = kotlinx.coroutines.runBlocking {
        val zeit = 1_000_000L
        val kurz = app.tryfolio.market.NasdaqAbruf(netz = { _ -> app.tryfolio.market.MarketApi.Antwort(0, null) }, uhr = { zeit }, abstandMs = 0)
        kurz.fetchOrGet("x", { 60_000L }) { it }
        kurz.onNetworkRestored()
        assertFalse(kurz.isPaused())
        val abgelehnt = app.tryfolio.market.NasdaqAbruf(netz = { _ -> app.tryfolio.market.MarketApi.Antwort(503, null) }, uhr = { zeit }, abstandMs = 0)
        abgelehnt.fetchOrGet("x", { 60_000L }) { it }
        abgelehnt.onNetworkRestored()
        assertTrue(abgelehnt.isPaused())
    }
}
