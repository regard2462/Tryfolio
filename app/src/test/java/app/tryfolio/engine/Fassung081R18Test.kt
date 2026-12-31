package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.Praesidialdokumente
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 18: crash of the presidential documents (3800), blocked per-share figures (3801), plausibility of the metrics (3712), names (3713),
// free cash flow (3702), heatmap names (3807).
class Fassung081R18Test {

    @Test fun normalizationWithoutRegexAndCapped() {
        assertEquals(" eli lilly and company ", Praesidialdokumente.norm("Eli Lilly, and Company!"))
        assertEquals(" a b ", Praesidialdokumente.norm("  A -- B  "))
        assertEquals(" ", Praesidialdokumente.norm("..."))
        // umlauts and digits stay
        assertEquals(" müller 2026 ", Praesidialdokumente.norm("Müller (2026)"))
        // very long input is limited
        assertTrue(Praesidialdokumente.norm("x".repeat(100_000)).length <= 4_002)
    }

    @Test fun companiesWithPreparedList() {
        val vorb = Praesidialdokumente.prepareFor(listOf("Micron Technology", "Intel", "Visa"))
        assertEquals(1, vorb.size)
        val d = Praesidialdokumente.Dokument("1", "2026-01-01", Praesidialdokumente.Art.ERLASS, "Tariffs on Micron Technology chips", "https://www.federalregister.gov/x")
        assertEquals(listOf("Micron Technology"), Praesidialdokumente.matchPreparedCompanies(d, vorb))
        assertEquals(listOf("Micron Technology"), Praesidialdokumente.companiesOf(d, listOf("Micron Technology", "Intel")))
    }

    private fun profileOf(boersenwert: Double) = MarketApi.Profile(
        financialCurrency = "EUR", eps = 10.24, trailingPe = 3.1, currentPrice = 32.0, marketCap = boersenwert,
        equity = 11.5e9, priceToBook = 2.0, netIncome = 1.9e9,
        quarterly = List(4) { MarketApi.FinPeriod("q$it", 0L, 0.0, 475e6) },
        mehr = MarketApi.MehrKennzahlen(aktien = 712e6, buchwertJeAktie = 16.15),
    )

    @Test fun blockedProfileWithoutCurrentMarketCapHasNoPe() {
        // market cap only from the remembered profile: blocked, but no P/E and no P/B
        val p = ProfilPlausibel.cleaned(profileOf(22.8e9), kurs = 32.0, boersenwert = null, handelsWaehrung = "EUR")
        assertTrue(p.jeAktieGesperrt)
        assertEquals(0.0, p.trailingPe, 0.0)
        assertEquals(0.0, p.priceToBook, 0.0)
        // with current market cap from the totals as before
        val q = ProfilPlausibel.cleaned(profileOf(22.8e9), kurs = 32.0, boersenwert = 22.8e9, handelsWaehrung = "EUR")
        assertEquals(22.8e9 / 1.9e9, q.trailingPe, 1e-9)
    }

    private fun yearFor(ende: String, netto: Double) = Qualitaet.Jahr(ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, umsatz = 500.0, aktien = 100.0)

    private fun inputFor(gesperrt: Boolean) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false,
        jahre = listOf(yearFor("2021-12-31", 100.0), yearFor("2022-12-31", 110.0), yearFor("2023-12-31", 121.0)),
        aktien = 100.0, kasse = null, schulden = null, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0,
        dividendenrendite5J = 0.0, beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null, jeAktieGesperrt = gesperrt,
    )

    @Test fun blockedPerShareFiguresGiveNoModelsAndNoVerdict() {
        val frei = Bewertungsmodelle.allOf(inputFor(false))
        assertTrue(Bewertungsmodelle.valuesOf(frei).isNotEmpty())
        val gesperrt = Bewertungsmodelle.allOf(inputFor(true))
        assertTrue(gesperrt.none { it.anwendbar })
        assertTrue(gesperrt.filter { it.grund != Bewertungsmodelle.Grund.BANK && it.grund != Bewertungsmodelle.Grund.REIT }.all { it.grund == Bewertungsmodelle.Grund.KEINE_DATEN })
        assertNull(Bewertungsmodelle.overallOf(gesperrt, 100.0))
    }

    @Test fun marginsAndEbitdaAgainstStatements() {
        // NVIDIA: net income 120.07 on revenue 215.94 is 55.6 %, stated 63.7 %
        assertFalse(Runde18.isMarginPlausible(63.7, 120.07, 215.94))
        assertTrue(Runde18.isMarginPlausible(55.9, 120.07, 215.94))
        // without revenue or amount the margin counts as usable
        assertTrue(Runde18.isMarginPlausible(63.7, null, 215.94))
        assertTrue(Runde18.isMarginPlausible(63.7, 120.07, 0.0))
        // EBITDA 201.27 with gross profit 161.3 and revenue 215.94 is impossible, 120 is possible
        assertFalse(Runde18.isEbitdaPlausible(201.27, 215.94, 161.3))
        assertTrue(Runde18.isEbitdaPlausible(120.0, 215.94, 161.3))
        assertFalse(Runde18.isEbitdaPlausible(300.0, 215.94, null))
    }

    @Test fun shareCountAgainstMarketCapByPrice() {
        // 3,648.8 billion divided by 152.11 are 24.0 billion shares; 15.6 billion do not fit, 24.3 billion do
        assertFalse(Runde18.isShareCountPlausible(15.6e9, 3_648.8e9, 152.11))
        assertTrue(Runde18.isShareCountPlausible(24.3e9, 3_648.8e9, 152.11))
        assertTrue(Runde18.isShareCountPlausible(15.6e9, null, 152.11))
    }

    @Test fun freeCashFlowOneCalculation() {
        assertEquals(136.06, Runde18.unleveredCashFlow(null, 145.10, -9.04)!!, 1e-9)
        assertEquals(136.06, Runde18.unleveredCashFlow(null, 145.10, 9.04)!!, 1e-9)
        assertEquals(105.66, Runde18.unleveredCashFlow(105.66, 145.10, 9.04)!!, 1e-9)
        assertNull(Runde18.unleveredCashFlow(null, 145.10, null))
    }

    @Test fun companyNameWithoutTrailingConjunction() {
        assertEquals("Eli Lilly", NportBestand.shortSecurityName("Eli Lilly and Co"))
        assertEquals("Eli Lilly", NportBestand.shortSecurityName("Eli Lilly & Co"))
        assertEquals("Procter & Gamble", NportBestand.shortSecurityName("Procter & Gamble Co"))
        assertEquals("Johnson & Johnson", NportBestand.shortSecurityName("Johnson & Johnson"))
    }

    @Test fun heatmapNameInsteadOfRawId() {
        assertEquals("EUR/USD", HeatmapBeschriftung.displayLabel("EURUSD=X", "EUR/USD"))
        assertEquals("US Treasury 2 Jahre", HeatmapBeschriftung.displayLabel("BOND:US:2:20261118:4875", "US Treasury 2 Jahre"))
        assertNull(HeatmapBeschriftung.displayLabel("EURUSD=X", "EURUSD=X"))
        assertEquals("AAPL", HeatmapBeschriftung.displayLabel("AAPL", "Apple"))
        assertEquals("SAP", HeatmapBeschriftung.displayLabel("SAP.DE", "SAP"))
    }
}
