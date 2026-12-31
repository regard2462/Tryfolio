package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.Historie078Abruf
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.INSIDER_FRIST_MS
import app.tryfolio.ui.MODELL_FRIST_MS
import app.tryfolio.ui.ModellRoh
import app.tryfolio.ui.ModellRohSpeicher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// 0.90, fourth round: the page's models wait for the history bands (no jumping from 6 to 10 models), SEC fetch with retry and backoff before
// falling back to Yahoo, the source line names the failure.
private const val KUERZEL_TEST = "{\"0\":{\"cik_str\":34088,\"ticker\":\"TST\",\"title\":\"Test Corp\"}}"

class Fassung090Befunde4Test {

    @Before fun beforeState() { Historie078Abruf.resetState(); ModellRohSpeicher.clearAll() }
    @After fun afterState() { Historie078Abruf.resetState(); ModellRohSpeicher.clearAll() }

    private fun quickLinkViews() { Historie078Abruf.secRueckoffMs = 0L; Historie078Abruf.secPauseMs = 0L }

    // ---------------------------------------------------------------- models: stable state

    private fun spreadSeries() = mapOf(Historie078.Art.KGV to Historie078.Spanne(10.0, 30.0, 20.0, 22.0, 100, 0L, 1L, 8.0, 35.0))

    @Test fun modelDeadlineEqualsBalanceAndAtMostTenSeconds() {
        assertEquals(10_000L, MODELL_FRIST_MS)
        assertTrue(MODELL_FRIST_MS >= INSIDER_FRIST_MS)
    }

    @Test fun pageIsInstantWhenBandsAreCached() {
        assertFalse(ModellRohSpeicher.hasModelData("AAPL"))
        ModellRohSpeicher.rememberIt("AAPL", ModellRoh(null, emptyList(), null, null, spreadSeries()), jetzt = 1_000_000L)
        assertTrue(ModellRohSpeicher.hasModelData("AAPL", jetzt = 1_000_000L + 9 * 60_000L))
        // after ten minutes the page fetches the state again
        assertFalse(ModellRohSpeicher.hasModelData("AAPL", jetzt = 1_000_000L + 11 * 60_000L))
        assertFalse(ModellRohSpeicher.hasModelData("MSFT", jetzt = 1_000_000L))
    }

    @Test fun stateWithoutBandsIsNotComplete() {
        ModellRohSpeicher.rememberIt("XYZ", ModellRoh(null, emptyList(), null, null, emptyMap()), jetzt = 1_000_000L)
        assertFalse(ModellRohSpeicher.hasModelData("XYZ", jetzt = 1_000_000L))
        assertTrue(ModellRohSpeicher.fetchOrGet("XYZ", jetzt = 1_000_000L + 60_000L) != null)
        assertNull(ModellRohSpeicher.fetchOrGet("XYZ", jetzt = 1_000_000L + 3 * 60_000L))
    }

    // ---------------------------------------------------------------- SEC: retry with backoff

    private fun sec(
        zaehler: IntArray, kuerzelAb: Int = Int.MAX_VALUE, fehlerCode: Int = 503,
    ): suspend (String, Map<String, String>) -> MarketApi.Antwort? = { url, _ ->
        zaehler[0]++
        if (url.contains("company_tickers")) {
            zaehler[1]++
            if (zaehler[1] >= kuerzelAb) MarketApi.Antwort(200, KUERZEL_TEST) else MarketApi.Antwort(fehlerCode, null)
        } else MarketApi.Antwort(404, null)
    }

    @Test fun serverErrorRetriesWithBackoffAndReportsOutage() {
        quickLinkViews()
        val z = IntArray(2)
        Historie078Abruf.secAnfrage = sec(z)
        val r = runBlocking { Historie078Abruf.secSeries("TST", "kennung", emptyList()) }
        assertNull(r)
        // two rounds of two attempts each
        assertEquals(4, z[1])
        assertTrue(Historie078Abruf.hasSecFailed("TST"))
    }

    @Test fun secondRoundSucceedsAfterOutage() {
        quickLinkViews()
        val z = IntArray(2)
        // Round 1 (attempts 1 and 2) fails, round 2 reads the ticker list; the concepts do not exist (404): no series, but no failure
        Historie078Abruf.secAnfrage = sec(z, kuerzelAb = 3)
        val r = runBlocking { Historie078Abruf.secSeries("TST", "kennung", emptyList()) }
        assertNull(r)
        assertEquals(3, z[1])
        assertFalse(Historie078Abruf.hasSecFailed("TST"))
        assertTrue(z[0] > 3)
    }

    @Test fun aBlockIsNeverRetried() {
        quickLinkViews()
        for (code in listOf(403, 429)) {
            Historie078Abruf.resetState(); quickLinkViews()
            val z = IntArray(2)
            Historie078Abruf.secAnfrage = sec(z, fehlerCode = code)
            assertNull(runBlocking { Historie078Abruf.secSeries("TST", "kennung", emptyList()) })
            assertEquals("Code $code", 1, z[1])
            assertTrue(Historie078Abruf.hasSecFailed("TST"))
        }
    }

    @Test fun networkErrorCountsLikeServerError() {
        quickLinkViews()
        val z = IntArray(2)
        Historie078Abruf.secAnfrage = sec(z, fehlerCode = 0)
        assertNull(runBlocking { Historie078Abruf.secSeries("TST", "kennung", emptyList()) })
        assertEquals(4, z[1])
        assertTrue(Historie078Abruf.hasSecFailed("TST"))
    }

    @Test fun sourceLineNamesSecOutage() {
        val n = app.tryfolio.i18n.Quelle086Texte.t("q.yahooSecAus")
        assertNotEquals("q.yahooSecAus", n)
        assertTrue(n.contains("SEC"))
        assertTrue(n.contains("Yahoo"))
        assertNotEquals(app.tryfolio.i18n.Quelle086Texte.t("q.yahoo"), n)
    }

    // ---------------------------------------------------------------- EV/EBIT, EV/FCF and P/FFO from the SEC history

    private fun dayOf(iso: String) = Historie078.dateOf(iso)!!

    // Eight report years at the SEC (2018 to 2025): shares 10, price 100, EBIT 50, free cash flow 100, FFO 200, no debt, no cash
    private fun secBases() = (2018..2025).map { y ->
        Historie078.Basis(dayOf("$y-12-31"), 5.0, 1000.0, 120.0, 150.0, 10.0, 0.0, 0.0, null, 500.0, ebit = 50.0, fcf = 100.0, ffo = 200.0)
    }

    private fun yahooYears() = (2022..2025).map {
        Qualitaet.Jahr("$it-12-31", nettogewinn = 100.0, aktien = 10.0, ebit = 50.0, abschreibungen = 100.0, freierCashflow = 100.0, gesamtschulden = 0.0, kasse = 0.0, umsatz = 1000.0)
    }

    private fun inputFor(sec: Boolean, gattung: Bewertungsmodelle.Gattung = Bewertungsmodelle.Gattung.NORMAL, stichtage: Int = 8) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = 100.0, kgv = 20.0, verlust = false, jahre = yahooYears(), aktien = 10.0, kasse = 0.0, schulden = 0.0, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 4.0, anleihezins = null, lynch = null,
        kursHistorie = (2017..2026).map { Candle(Historie078.dayToMillis(dayOf("$it-12-31")), 100.0, 100.0, 100.0, 100.0) },
        ebitdaBasen = if (sec) secBases().takeLast(stichtage) else emptyList(), ebitdaBasenSec = sec,
    )

    private fun yearsOf(r: Bewertungsmodelle085.Ergebnis) = r.annahmen.first { it.art == Bewertungsmodelle085.Art.JAHRE }.wert

    @Test fun evEbitUsesSecHistoryInsteadOfFourYahooYears() {
        // Multiple 100 times 10 divided by 50 equals 20, on eight reference dates from 2018 to 2025: a good seven years plus one report
        val mit = Bewertungsmodelle.historicalEvEbit(inputFor(true))
        assertTrue(mit.anwendbar)
        assertEquals(20.0, mit.annahmen.first { it.art == Bewertungsmodelle.Art.EV_EBIT }.wert, 1e-9)
        assertTrue(mit.annahmen.first { it.art == Bewertungsmodelle.Art.JAHRE }.wert >= Bewertungsrouter.HISTORIE_JAHRE_MIN)
        // Value: 20 times EBIT 50 divided by 10 shares equals 100
        assertEquals(100.0, mit.wertJeAktie!!, 1e-9)
        // without SEC series only Yahoo's four years: too short for the range
        val ohne = Bewertungsmodelle.historicalEvEbit(inputFor(false))
        assertTrue(ohne.anwendbar)
        assertTrue(ohne.annahmen.first { it.art == Bewertungsmodelle.Art.JAHRE }.wert < Bewertungsrouter.HISTORIE_JAHRE_MIN)
    }

    @Test fun evFcfUsesSecHistory() {
        val mit = Bewertungsmodelle085.historicalEvFcf(inputFor(true))
        assertTrue(mit.anwendbar)
        // 1000 divided by 100 equals 10, times free cash flow 100 divided by 10 shares equals 100
        assertEquals(10.0, mit.annahmen.first { it.art == Bewertungsmodelle085.Art.EV_FCF }.wert, 1e-9)
        assertTrue(yearsOf(mit) >= Bewertungsrouter.HISTORIE_JAHRE_MIN)
        assertEquals(100.0, mit.wertJeAktie!!, 1e-9)
        val ohne = Bewertungsmodelle085.historicalEvFcf(inputFor(false))
        assertTrue(yearsOf(ohne) < Bewertungsrouter.HISTORIE_JAHRE_MIN)
    }

    @Test fun pFfoUsesSecHistory() {
        val reit = Bewertungsmodelle.Gattung.REIT
        val mit = Bewertungsmodelle085.reitPFfo(inputFor(true, reit))
        assertTrue(mit.anwendbar)
        // 1000 divided by 200 equals 5, times FFO per share (100 plus 100) divided by 10 equals 20: 100
        assertEquals(5.0, mit.annahmen.first { it.art == Bewertungsmodelle085.Art.P_FFO }.wert, 1e-9)
        assertTrue(yearsOf(mit) >= Bewertungsrouter.HISTORIE_JAHRE_MIN)
        assertEquals(100.0, mit.wertJeAktie!!, 1e-9)
        assertTrue(yearsOf(Bewertungsmodelle085.reitPFfo(inputFor(false, reit))) < Bewertungsrouter.HISTORIE_JAHRE_MIN)
    }

    @Test fun tooFewSecDatesFallBackToYahoo() {
        assertEquals(null, Bewertungsmodelle.secMultipleHistory(inputFor(true, stichtage = 3), true, { it.ebit }, 100.0))
        assertTrue(Bewertungsmodelle.secMultipleHistory(inputFor(true, stichtage = 4), true, { it.ebit }, 100.0) != null)
        // a model without EBIT in the SEC series (Exxon) keeps calculating with Yahoo
        val ohneEbit = Bewertungsmodelle.secMultipleHistory(inputFor(true), true, { null }, 100.0)
        assertEquals(null, ohneEbit)
    }
}
