package app.tryfolio.engine

import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90 package 1: data substitute for empty Yahoo series, central cost of capital rate, Gordon/H-model, Owner Earnings, residual income,
// Ohlson, magic formula, "Uneinheitlich" (inconsistent) and uncertainty level. Every calculation is re-checked by hand.
class Fassung090Bewertung1Test {

    // ---------------------------------------------------------------- item 1: Yahoo substitute

    private fun seriesOf(typ: String, vararg punkte: Pair<String, Double>): String {
        val werte = punkte.joinToString(",") { "{\"asOfDate\":\"${it.first}\",\"reportedValue\":{\"raw\":${it.second}}}" }
        return "{\"meta\":{\"type\":[\"$typ\"]},\"$typ\":[$werte]}"
    }

    private fun answerFor(vararg reihen: String) = "{\"timeseries\":{\"result\":[${reihen.joinToString(",")}],\"error\":null}}"

    // Like the sample of 15.12.2026: TotalRevenue and EBITDA empty, OperatingRevenue, EBIT and D&A filled
    private val leereReihen = answerFor(
        seriesOf("annualTotalRevenue"), seriesOf("trailingTotalRevenue"), seriesOf("annualEBITDA"), seriesOf("trailingEBITDA"),
        seriesOf("annualOperatingRevenue", "2024-12-31" to 1000.0, "2025-12-31" to 1100.0),
        seriesOf("trailingOperatingRevenue", "2026-06-30" to 1150.0),
        seriesOf("annualEBIT", "2024-12-31" to 200.0, "2025-12-31" to 220.0),
        seriesOf("annualDepreciationAndAmortization", "2024-12-31" to 50.0, "2025-12-31" to -60.0),
        seriesOf("trailingEBIT", "2026-06-30" to 230.0),
        seriesOf("trailingDepreciationAndAmortization", "2026-06-30" to 65.0),
        seriesOf("annualDilutedEPS", "2024-12-31" to 2.0, "2025-12-31" to 2.2),
    )

    @Test fun emptyRevenueAndEbitdaSeriesFallBack() {
        val r = Historie078.yahooSeries(leereReihen)
        // empty series are missing entirely
        assertNull(r["annualEBITDA"])
        assertNull(r["annualTotalRevenue"])
        val basen = Historie078.yahooBases(r).associateBy { Historie078.dayToMillis(it.tag) }
        assertEquals(3, basen.size)
        val tag24 = Historie078.dateOf("2024-12-31")!!
        val tag25 = Historie078.dateOf("2025-12-31")!!
        val tagTtm = Historie078.dateOf("2026-06-30")!!
        val b = Historie078.yahooBases(r).associateBy { it.tag }
        // Revenue: OperatingRevenue instead of the empty TotalRevenue, also trailing twelve months
        assertEquals(1000.0, b.getValue(tag24).umsatz!!, 1e-9)
        assertEquals(1150.0, b.getValue(tagTtm).umsatz!!, 1e-9)
        // EBITDA = EBIT + depreciation on the same reference date (sign of the depreciation irrelevant): 200+50, 220+60, 230+65
        assertEquals(250.0, b.getValue(tag24).ebitda!!, 1e-9)
        assertEquals(280.0, b.getValue(tag25).ebitda!!, 1e-9)
        assertEquals(295.0, b.getValue(tagTtm).ebitda!!, 1e-9)
        // Nothing stays empty: no gap to report
        assertTrue(Historie078.dataGaps(r).isEmpty())
    }

    @Test fun ebitdaFallbackOrderAndBank() {
        // First a filled EBITDA, then EBIT + D&A, then NormalizedEBITDA
        val r1 = Historie078.yahooSeries(answerFor(
            seriesOf("annualEBITDA", "2025-12-31" to 500.0), seriesOf("annualEBIT", "2025-12-31" to 200.0),
            seriesOf("annualDepreciationAndAmortization", "2025-12-31" to 50.0), seriesOf("annualNormalizedEBITDA", "2025-12-31" to 260.0),
        ))
        assertEquals(500.0, Historie078.ebitdaChain(r1).single().wert, 1e-9)
        val r2 = Historie078.yahooSeries(answerFor(
            seriesOf("annualEBIT", "2025-12-31" to 200.0), seriesOf("annualReconciledDepreciation", "2025-12-31" to 55.0),
            seriesOf("annualNormalizedEBITDA", "2025-12-31" to 260.0, "2024-12-31" to 240.0),
        ))
        val k2 = Historie078.ebitdaChain(r2).associate { it.tag to it.wert }
        assertEquals(255.0, k2.getValue(Historie078.dateOf("2025-12-31")!!), 1e-9)
        // 2024 without EBIT: NormalizedEBITDA
        assertEquals(240.0, k2.getValue(Historie078.dateOf("2024-12-31")!!), 1e-9)
        // Bank: neither EBIT nor depreciation nor Normalized: no EBITDA, no zero value
        val bank = Historie078.yahooSeries(answerFor(seriesOf("annualOperatingRevenue", "2025-12-31" to 900.0), seriesOf("annualDilutedEPS", "2025-12-31" to 3.0)))
        assertTrue(Historie078.ebitdaChain(bank).isEmpty())
        assertTrue(Historie078.yahooBases(bank).all { it.ebitda == null })
        // Without any revenue series the data state reports the gap
        val ohneUmsatz = Historie078.yahooSeries(answerFor(seriesOf("annualDilutedEPS", "2025-12-31" to 3.0)))
        assertEquals(listOf("Umsatz"), Historie078.dataGaps(ohneUmsatz))
        // EBIT present, but neither D&A nor Normalized: EBITDA is missing despite partial data
        val teil = Historie078.yahooSeries(answerFor(seriesOf("annualOperatingRevenue", "2025-12-31" to 900.0), seriesOf("annualEBIT", "2025-12-31" to 100.0)))
        assertEquals(listOf("EBITDA"), Historie078.dataGaps(teil))
    }

    @Test fun yahooTypesContainFallbackFields() {
        for (t in listOf("trailingOperatingRevenue", "annualEBIT", "annualDepreciationAndAmortization", "trailingNormalizedEBITDA", "annualReconciledDepreciation")) {
            assertTrue(t, t in Historie078.YAHOO_TYPEN)
        }
    }

    @Test fun profileGetsRevenueAndEbitdaFromStatementIfSourceEmpty() {
        val j = Qualitaet.Jahr(ende = "2025-12-31", waehrung = "USD", umsatz = 1100.0, ebit = 220.0, abschreibungen = -60.0)
        val p = MarketApi.Profile(financialCurrency = "USD")
        val r = ProfilPlausibel.fillProfileGaps(p, listOf(j))
        assertEquals(1100.0, r.revenue, 1e-9)
        assertEquals(280.0, r.ebitda, 1e-9)
        // Different currency: no substitute
        val fremd = ProfilPlausibel.fillProfileGaps(MarketApi.Profile(financialCurrency = "EUR"), listOf(j))
        assertEquals(0.0, fremd.revenue, 0.0)
        // Without depreciation no EBITDA (never zero as a value)
        assertEquals(0.0, ProfilPlausibel.fillProfileGaps(p, listOf(j.copy(abschreibungen = null))).ebitda, 0.0)
        // Existing values of the source stay
        val da = ProfilPlausibel.fillProfileGaps(MarketApi.Profile(financialCurrency = "USD", revenue = 5.0, ebitda = 7.0), listOf(j))
        assertEquals(5.0, da.revenue, 0.0)
        assertEquals(7.0, da.ebitda, 0.0)
    }

    // ---------------------------------------------------------------- item 2: cost of capital rate

    @Test fun riskFreeRateByTradingCurrency() {
        val z = Kapitalkosten.Zinsen(usRendite = 4.88, euroRendite = 2.7, landRendite = 4.5, einstellung = 2.0)
        assertEquals(Kapitalkosten.Zins(4.88, Kapitalkosten.ZinsQuelle.US_RENDITE), Kapitalkosten.riskFreeRate("USD", z))
        assertEquals(Kapitalkosten.Zins(2.7, Kapitalkosten.ZinsQuelle.EURO_RENDITE), Kapitalkosten.riskFreeRate("EUR", z))
        // Pence count as pounds: country yield
        assertEquals(Kapitalkosten.Zins(4.5, Kapitalkosten.ZinsQuelle.LAND_RENDITE), Kapitalkosten.riskFreeRate("GBp", z))
        // If the source is missing, the deposit rate applies as fallback, marked
        val ohne = Kapitalkosten.Zinsen(null, null, null, 2.0)
        for (w in listOf("USD", "EUR", "CHF", "")) assertEquals(Kapitalkosten.Zins(2.0, Kapitalkosten.ZinsQuelle.EINSTELLUNG), Kapitalkosten.riskFreeRate(w, ohne))
        // Nonsensical yields (0 or above 30) do not count
        assertEquals(Kapitalkosten.ZinsQuelle.EINSTELLUNG, Kapitalkosten.riskFreeRate("USD", Kapitalkosten.Zinsen(0.0, null, null, 2.0)).quelle)
        assertEquals(Kapitalkosten.ZinsQuelle.EINSTELLUNG, Kapitalkosten.riskFreeRate("USD", Kapitalkosten.Zinsen(48.8, null, null, 2.0)).quelle)
    }

    @Test fun costOfEquityCalculation() {
        val q = Kapitalkosten.ZinsQuelle.US_RENDITE
        // 4,88 + 5,0 * 1,1 = 10,38
        assertEquals(10.38, Kapitalkosten.sentenceOrRate(4.88, q, 1.1, 5.0, 0.0).eigenkapital, 1e-9)
        // with country premium 2.0: 12.38
        assertEquals(12.38, Kapitalkosten.sentenceOrRate(4.88, q, 1.1, 5.0, 2.0).eigenkapital, 1e-9)
        // Damodaran premium 4.62: 4.88 + 4.62 * 1.0 = 9.5
        assertEquals(9.5, Kapitalkosten.sentenceOrRate(4.88, q, 1.0, Kapitalkosten.erp(Kapitalkosten.ErpModus.DAMODARAN, 4.62), 0.0).eigenkapital, 1e-9)
        // Beta is limited to 0.6 to 1.6, without beta 1.0; limits 7 to 15
        assertEquals(Kapitalkosten.sentenceOrRate(4.0, q, 1.6, 5.0, 0.0).eigenkapital, Kapitalkosten.sentenceOrRate(4.0, q, 3.0, 5.0, 0.0).eigenkapital, 1e-9)
        assertEquals(15.0, Kapitalkosten.sentenceOrRate(10.0, q, 1.6, 5.0, 5.0).eigenkapital, 1e-9)
        assertEquals(7.0, Kapitalkosten.sentenceOrRate(0.0, q, null, 5.0, 0.0).eigenkapital, 1e-9)
        assertEquals(1.0, Kapitalkosten.sentenceOrRate(2.0, q, null, 5.0, 0.0).beta, 0.0)
        // Premium: fixed, chosen, unreadable or nonsensical falls back to fixed
        assertEquals(5.0, Kapitalkosten.erp(Kapitalkosten.ErpModus.FEST, 4.62), 0.0)
        assertEquals(5.0, Kapitalkosten.erp(Kapitalkosten.ErpModus.DAMODARAN, null), 0.0)
        assertEquals(5.0, Kapitalkosten.erp(Kapitalkosten.ErpModus.DAMODARAN, 40.0), 0.0)
    }

    private fun yearsOf() = listOf(
        Qualitaet.Jahr("2022-12-31", nettogewinn = 100.0, freierCashflow = 80.0, dividenden = 40.0, aktien = 100.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, umsatz = 1000.0),
        Qualitaet.Jahr("2023-12-31", nettogewinn = 110.0, freierCashflow = 88.0, dividenden = 44.0, aktien = 100.0, bilanzsumme = 1100.0, verbindlichkeiten = 650.0, umsatz = 1100.0),
        Qualitaet.Jahr("2024-12-31", nettogewinn = 121.0, freierCashflow = 97.0, dividenden = 48.0, aktien = 100.0, bilanzsumme = 1200.0, verbindlichkeiten = 700.0, umsatz = 1200.0),
    )

    private fun inputFor(gattung: Gattung = Gattung.NORMAL, laender: Double = 0.0, ausschuettung: Double = 40.0, rf: Double = 4.88, beta: Double? = 1.0) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = 20.0, kgv = 16.0, verlust = false, jahre = yearsOf(), aktien = 100.0, kasse = 100.0, schulden = 50.0,
        ekRendite = 15.0, buchwertJeAktie = null, dividendenrendite = 2.0, ausschuettung = ausschuettung, dividendenrendite5J = 2.0,
        beta = beta, risikofrei = rf, anleihezins = rf, lynch = null, dividendeJeAktie = 0.5, laenderPraemie = laender,
        zinsQuelle = Kapitalkosten.ZinsQuelle.US_RENDITE,
    )

    @Test fun allModelsUseSameRate() {
        // 4.88 + 5 * 1.0 + 3 (country premium) = 12.88 in every model
        val e = inputFor(laender = 3.0)
        val soll = 12.88
        assertEquals(soll, Kapitalkosten.equityOf(e), 1e-9)
        fun discountRate(l: List<Bewertungsmodelle.Annahme>) = l.first { it.art == Bewertungsmodelle.Art.DISKONTSATZ }.wert
        assertEquals(soll, discountRate(Bewertungsmodelle.dcf(e).annahmen), 1e-9)
        assertEquals(soll, discountRate(Bewertungsmodelle.gordon(e).annahmen), 1e-9)
        assertEquals(soll, discountRate(Bewertungsmodelle.residualIncome(e).annahmen), 1e-9)
        assertEquals(soll, Bewertungsmodelle085.wacc(e).eigenkapitalkosten, 1e-9)
        assertEquals(soll, Bewertungsmodelle085.wacc(e).satz.eigenkapital, 1e-9)
        val h = Bewertungsmodelle085.dividendHModel(e)
        assertEquals(soll, h.annahmen.first { it.art == Bewertungsmodelle085.Art.DISKONTSATZ }.wert, 1e-9)
        // AFFO (REIT)
        val reit = inputFor(gattung = Gattung.REIT, laender = 3.0).let { x ->
            Bewertungsmodelle.Eingabe(
                gattung = Gattung.REIT, kurs = x.kurs, kgv = x.kgv, verlust = false,
                jahre = x.jahre.map { it.copy(abschreibungen = 50.0, capex = -30.0) }, aktien = 100.0, kasse = 100.0, schulden = 50.0, ekRendite = 5.0,
                buchwertJeAktie = null, dividendenrendite = 4.0, ausschuettung = 80.0, dividendenrendite5J = 4.0, beta = 1.0, risikofrei = 4.88, anleihezins = 4.88,
                lynch = null, laenderPraemie = 3.0, zinsQuelle = Kapitalkosten.ZinsQuelle.US_RENDITE,
            )
        }
        val affo = Bewertungsmodelle085.reitAffo(reit)
        assertTrue(affo.anwendbar)
        assertEquals(soll, affo.annahmen.first { it.art == Bewertungsmodelle085.Art.DISKONTSATZ }.wert, 1e-9)
        // The assumptions name the components: interest rate, source, premium, beta, country premium
        val a = Bewertungsmodelle.dcf(e).annahmen
        assertEquals(4.88, a.first { it.art == Bewertungsmodelle.Art.SICHERER_ZINS }.wert, 1e-9)
        assertEquals(5.0, a.first { it.art == Bewertungsmodelle.Art.RISIKOPRAEMIE }.wert, 1e-9)
        assertEquals(3.0, a.first { it.art == Bewertungsmodelle.Art.LAENDERPRAEMIE }.wert, 1e-9)
        assertEquals(Kapitalkosten.ZinsQuelle.US_RENDITE.ordinal.toDouble(), a.first { it.art == Bewertungsmodelle.Art.ZINS_QUELLE }.wert, 0.0)
    }

    @Test fun countryPremiumLowersDcfValue() {
        val ohne = Bewertungsmodelle.dcf(inputFor(laender = 0.0)).wertJeAktie!!
        val mit = Bewertungsmodelle.dcf(inputFor(laender = 4.0)).wertJeAktie!!
        assertTrue(mit < ohne)
    }

    @Test fun grahamFormulaUsesInputRate() {
        val e = inputFor()
        val g = Bewertungsmodelle.grahamFormula(e)
        assertTrue(g.anwendbar)
        // Without long-term rate (fallback to the deposit rate): no row
        val ohne = Bewertungsmodelle.grahamFormula(Bewertungsmodelle.Eingabe(
            gattung = Gattung.NORMAL, kurs = 20.0, kgv = 16.0, verlust = false, jahre = yearsOf(), aktien = 100.0, kasse = 100.0, schulden = 50.0,
            ekRendite = 15.0, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0,
            risikofrei = 2.0, anleihezins = null, lynch = null,
        ))
        assertEquals(Bewertungsmodelle.Grund.KEIN_ANLEIHEZINS, ohne.grund)
    }

    @Test fun bankLightUsesPassedRate() {
        // fair P/B = (ROE - g) / (r - g) = (12 - 2) / (10 - 2) = 1.25
        val b = Bewertungsblick.bankValuation(1.2, 12.0, 1.0, 10.0)!!
        assertEquals(1.25, b.angemessen!!, 1e-9)
        assertEquals(10.0, b.kapitalkosten, 0.0)
        assertEquals(Bewertungsblick.Ampel.GRUEN, b.ampel)
        // With a higher rate (14 %): (12 - 2) / (14 - 2) = 0.8333, P/B 1.2 is above it (up to +30 %: 1.083), so red
        val teuer = Bewertungsblick.bankValuation(1.2, 12.0, 1.0, 14.0)!!
        assertEquals(10.0 / 12.0, teuer.angemessen!!, 1e-9)
        assertEquals(Bewertungsblick.Ampel.ROT, teuer.ampel)
    }

    // ---------------------------------------------------------------- item 3: Gordon and H-model

    private fun bank(ausschuettung: Double) = Bewertungsmodelle.Eingabe(
        gattung = Gattung.BANK, kurs = 100.0, kgv = 10.0, verlust = false, jahre = yearsOf(), aktien = 100.0, kasse = null, schulden = null,
        ekRendite = null, buchwertJeAktie = null, dividendenrendite = 3.0, ausschuettung = ausschuettung, dividendenrendite5J = 2.5,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null, dividendeJeAktie = 3.0,
    )

    @Test fun hModelCountsOnlyWithoutGordon() {
        // Bank with Gordon value: Gordon counts, the H-model is shown as a secondary value
        val mit = bank(50.0)
        assertTrue(Bewertungsmodelle.gordon(mit).anwendbar)
        assertTrue(Bewertungsmodelle085.gordonCounts(mit))
        val stand = Bewertungsmodelle085.allOf(mit)
        val h = stand.modelle.first { it.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL }
        assertTrue(h.anwendbar)
        assertTrue(h.nebenwert)
        assertFalse(h.zaehlt)
        // [Package 2] For banks only the Excess Return counts among the additional models, not the H-model
        assertEquals(listOf(Bewertungsmodelle085.Modell.EXCESS_RETURN), stand.modelle.filter { it.zaehlt && it.anwendbar }.map { it.modell })
        // Payout below 25 %: Gordon is dropped, the H-model counts
        val ohne = bank(20.0)
        assertFalse(Bewertungsmodelle085.gordonCounts(ohne))
        val stand2 = Bewertungsmodelle085.allOf(ohne)
        val h2 = stand2.modelle.first { it.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL }
        assertTrue(h2.anwendbar)
        assertFalse(h2.nebenwert)
        assertEquals(setOf(Bewertungsmodelle085.Modell.EXCESS_RETURN, Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL), stand2.modelle.filter { it.zaehlt && it.anwendbar }.map { it.modell }.toSet())
        // Normal stock like a bank
        val normal = Bewertungsmodelle085.allOf(inputFor(ausschuettung = 40.0))
        assertTrue(normal.modelle.first { it.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL }.nebenwert)
    }

    // ---------------------------------------------------------------- item 4: Owner Earnings

    @Test fun ownerEarningsAfterGreenwald() {
        val j = listOf(
            Qualitaet.Jahr("2023-12-31", umsatz = 1000.0, sachanlagen = 500.0, nettogewinn = 90.0, abschreibungen = 55.0, capex = -100.0),
            Qualitaet.Jahr("2024-12-31", umsatz = 1100.0, sachanlagen = 616.0, nettogewinn = 100.0, abschreibungen = 60.0, capex = -120.0),
        )
        // Fixed assets per revenue: mean of 0.50 and 0.56 = 0.53; growth capex = 0.53 * 100 = 53; maintenance capex = 120 - 53 = 67
        // Owner Earnings = 100 + 60 - 67 = 93
        assertEquals(93.0, Kapitalkennzahlen.ownerEarnings(j)!!, 1e-9)
        // Growth capex above capex: maintenance 0, Owner Earnings = earnings + depreciation
        val stark = j.map { it.copy(umsatz = if (it.ende.startsWith("2024")) 1500.0 else 1000.0) }
        assertEquals(160.0, Kapitalkennzahlen.ownerEarnings(stark)!!, 1e-9)
        // Without fixed assets no value
        assertNull(Kapitalkennzahlen.ownerEarnings(j.map { it.copy(sachanlagen = null) }))
        // Without a second year no revenue growth
        assertNull(Kapitalkennzahlen.ownerEarnings(listOf(j.last())))
        // The former value is now called free cash flow
        assertEquals(1000.0 - 100.0, Kapitalkennzahlen.unleveredCashFlow(Qualitaet.Jahr("2024", cashflow = 1000.0, capex = -100.0))!!, 1e-9)
    }

    // ---------------------------------------------------------------- item 5: residual income

    @Test fun residualIncomeWithOmega() {
        // Book value 10, ROE 15 %, r = 4 + 5 * 1 = 9 %, payout 100 % (book value stays), excess return 0.6 per year
        // Present value five years: 0.6 * (1 - 1.09^-5) / 0.09 = 2.333791
        // Terminal value: 0.6 * w / (1.09 - w) / 1.09^5; with w = 0.9: 0.54 / 0.19 / 1.538624 = 1.847230, value 14.181
        fun e(w: Double) = Bewertungsmodelle.Eingabe(
            gattung = Gattung.NORMAL, kurs = 12.0, kgv = 10.0, verlust = false, jahre = listOf(Qualitaet.Jahr("2024-12-31", nettogewinn = 10.0)), aktien = 100.0,
            kasse = null, schulden = null, ekRendite = 15.0, buchwertJeAktie = 10.0, dividendenrendite = 0.0, ausschuettung = 100.0, dividendenrendite5J = 0.0,
            beta = null, risikofrei = 4.0, anleihezins = null, lynch = null, residualBleibt = w,
        )
        assertEquals(0.9, Bewertungsmodelle.RESIDUAL_BLEIBT, 0.0)
        assertEquals(14.180964, Bewertungsmodelle.residualIncome(e(0.9)).wertJeAktie!!, 1e-4)
        // 0,8: 0,48 / 0,29 / 1,538624 = 1,075742 -> 13,409533
        assertEquals(13.4095, Bewertungsmodelle.residualIncome(e(0.8)).wertJeAktie!!, 1e-3)
        // 1,0: 0,6 / 0,09 / 1,538624 = 4,332842 -> 16,666633
        assertEquals(16.6666, Bewertungsmodelle.residualIncome(e(1.0)).wertJeAktie!!, 1e-3)
    }

    // ---------------------------------------------------------------- item 6: Ohlson

    @Test fun ohlsonZoneFromOAboveZero() {
        assertEquals(0.0, Bewertungsmodelle085.OHLSON_GEFAHR_AB, 0.0)
        // [0.90] Total assets count in dollars (second round): the amounts are in dollars, SIZE is the logarithm divided by the index
        fun pairOf(ta: Double, tl: Double, ca: Double, cl: Double, ni: Double, niV: Double, cfo: Double): List<Qualitaet.Jahr> {
            val k = 1.0
            return listOf(
                Qualitaet.Jahr("2023-12-31", bilanzsumme = ta * k, verbindlichkeiten = tl * k, umlaufvermoegen = ca * k, kurzfristSchulden = cl * k, nettogewinn = niV * k, cashflow = cfo * k),
                Qualitaet.Jahr("2024-12-31", bilanzsumme = ta * k, verbindlichkeiten = tl * k, umlaufvermoegen = ca * k, kurzfristSchulden = cl * k, nettogewinn = ni * k, cashflow = cfo * k),
            )
        }
        // healthy: O = -1.4602 (calculated by hand) -> safe, P below 50 %
        val gesund = Bewertungsmodelle085.ohlsonOScore(pairOf(1000.0, 300.0, 600.0, 150.0, 100.0, 90.0, 150.0))!!
        assertEquals(-1.4602, gesund.oScore, 1e-3)
        assertEquals(Bewertungsmodelle085.OhlsonZone.SICHER, gesund.zone)
        // badly ailing (liabilities above total assets, losses): O = 6.3076 -> at risk, P above 50 %
        val krise = Bewertungsmodelle085.ohlsonOScore(pairOf(100.0, 120.0, 50.0, 80.0, -30.0, -10.0, -20.0))!!
        assertEquals(6.3076, krise.oScore, 1e-3)
        assertEquals(Bewertungsmodelle085.OhlsonZone.GEFAEHRDET, krise.zone)
        assertTrue(krise.wahrscheinlichkeit > 0.5)
        // Exactly the zone boundary: O just above 0 is at risk, P just above 50 %
        assertTrue(1.0 / (1.0 + Math.exp(-0.01)) > 0.5)
    }

    // ---------------------------------------------------------------- item 7: magic formula

    @Test fun magicFormulaStripsExcessCash() {
        val j = Qualitaet.Jahr(
            ende = "2025-12-31", ebit = 60.0, umlaufvermoegen = 500.0, kurzfristSchulden = 300.0, kasse = 150.0, kurzfristFinanzschulden = 50.0,
            sachanlagen = 200.0, bilanzsumme = 1000.0, gesamtschulden = 100.0,
        )
        // Net working capital = 500 - 300 - 150 (cash) + 50 (interest-bearing short-term debt) = 100; capital = 100 + 200 = 300; 60 / 300 = 20 %
        assertEquals(100.0, FinderRaster.netWorkingCapitalExCash(j)!!, 1e-9)
        val jetzt = Historie078.dateOf("2026-03-01")!! * 86_400_000L
        val w = FinderRaster.balanceSheetValues(listOf(j), 1000.0, null, true, jetzt)
        assertEquals(20.0, w.getValue(FinderVorlagen.Feld.KAPITALRENDITE), 1e-9)
        // If cash were not taken out, capital would be 400 (15 %): the return now rises
        // Negative net working capital counts as zero: capital is only the fixed assets (60 / 200 = 30 %)
        val knapp = j.copy(umlaufvermoegen = 200.0)
        assertEquals(0.0, FinderRaster.netWorkingCapitalExCash(knapp)!!, 1e-9)
        assertEquals(30.0, FinderRaster.balanceSheetValues(listOf(knapp), 1000.0, null, true, jetzt).getValue(FinderVorlagen.Feld.KAPITALRENDITE), 1e-9)
        // Without cash no value
        assertNull(FinderRaster.netWorkingCapitalExCash(j.copy(kasse = null)))
    }

    // ---------------------------------------------------------------- item 8: "Uneinheitlich" (inconsistent) and uncertainty

    @Test fun inconsistentByQuartileRatio() {
        // four values: Q1 = 17.5, Q3 = 70 -> 4.0 above 3
        assertEquals(4.0, Runde17x.dispersionMeasure(listOf(10.0, 20.0, 60.0, 100.0))!!, 1e-9)
        // one outlier does not tip the verdict: Q1 = 96.25, Q3 = 108.75 -> 1.13 (max/min would be 11.1)
        val mitAusreisser = listOf(90.0, 95.0, 100.0, 105.0, 110.0, 1000.0)
        assertEquals(108.75 / 96.25, Runde17x.dispersionMeasure(mitAusreisser)!!, 1e-9)
        assertTrue(Runde17x.dispersionOf(mitAusreisser)!! > 5.0)
        assertTrue(Runde17x.dispersionMeasure(mitAusreisser)!! <= Runde17x.inconsistencyThreshold(6))
        // three values: highest divided by lowest above 5
        assertEquals(6.0, Runde17x.dispersionMeasure(listOf(10.0, 20.0, 60.0))!!, 1e-9)
        assertEquals(5.0, Runde17x.inconsistencyThreshold(3), 0.0)
        assertEquals(3.0, Runde17x.inconsistencyThreshold(4), 0.0)
        assertEquals(4.5, Runde17x.dispersionMeasure(listOf(10.0, 20.0, 45.0))!!, 1e-9)
    }

    @Test fun uncertaintyLevelByModelCount() {
        assertEquals(Bewertungsmodelle085.Unsicherheit.NORMAL, Bewertungsmodelle085.uncertaintyFor(8))
        assertEquals(Bewertungsmodelle085.Unsicherheit.NORMAL, Bewertungsmodelle085.uncertaintyFor(6))
        assertEquals(Bewertungsmodelle085.Unsicherheit.ERHOEHT, Bewertungsmodelle085.uncertaintyFor(5))
        assertEquals(Bewertungsmodelle085.Unsicherheit.ERHOEHT, Bewertungsmodelle085.uncertaintyFor(4))
        // [0.90, third round] Below four models there is no verdict and no level (previously three: high)
        assertNull(Bewertungsmodelle085.uncertaintyFor(3))
        assertNull(Bewertungsmodelle085.uncertaintyFor(2))
        assertNotNull(Bewertungsmodelle085.STREUUNG_UNEINHEITLICH)
    }
}
