package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [29.11. RM-2, RM-3, RM-7, RM-8, RM-9, RM-17, RM-18, RM-21, RM-22, RM-25] All expected values re-calculated by hand (Python).
class Fassung2911RechenmodelleBTest {

    // ------------------------------------------------------------ RM-2
    private fun profitOf(ende: String, netto: Double?) = Qualitaet.Jahr(ende = ende, nettogewinn = netto)

    @Test fun growthUsesCalendarDistance() {
        // 100, 110, (2019 missing), 133.1, 146.41 from end of 2017 to end of 2021: exactly 10 % over four years. With the number of values
        // (exponent 1/3) the result would be 13.5 %.
        val luecke = listOf(
            profitOf("2017-12-31", 100.0), profitOf("2018-12-31", 110.0), profitOf("2019-12-31", null),
            profitOf("2020-12-31", 133.1), profitOf("2021-12-31", 146.41),
        )
        assertEquals(10.0, Bewertungsmodelle.growthOf(luecke)!!, 1e-6)
        // without gap as before
        val voll = listOf(profitOf("2021-12-31", 100.0), profitOf("2022-12-31", 110.0), profitOf("2023-12-31", 121.0))
        assertEquals(10.0, Bewertungsmodelle.growthOf(voll)!!, 1e-6)
        // direct series: 100 to 200 in two years (end of 2020 to end of 2022) is 41.42 %
        assertEquals(41.4214, ReverseDcf.pastGrowthWithDates(listOf("2020-12-31" to 100.0, "2022-12-31" to 200.0))!!, 1e-3)
        // unreadable reference date: number of entries as before (100, 110, 121 equals 10 %)
        assertEquals(10.0, ReverseDcf.pastGrowthWithDates(listOf("a" to 100.0, "b" to 110.0, "c" to 121.0))!!, 1e-9)
        // Gap under half a year or not positive: no value
        assertNull(ReverseDcf.pastGrowthWithDates(listOf("2022-06-30" to 100.0, "2022-09-30" to 110.0)))
        assertNull(ReverseDcf.pastGrowthWithDates(listOf("2020-12-31" to -5.0, "2022-12-31" to 10.0)))
    }

    // ------------------------------------------------------------ RM-3
    private fun yearFor(ende: String, netto: Double, dividenden: Double? = null, rueckkauf: Double? = null) = Qualitaet.Jahr(
        ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, aktien = 100.0, dividenden = dividenden, rueckkauf = rueckkauf,
    )

    private fun inputFor(jahre: List<Qualitaet.Jahr>, ausschuettung: Double = 0.0) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = jahre, aktien = 100.0, kasse = null,
        schulden = null, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = ausschuettung, dividendenrendite5J = 0.0,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
    )

    // Equity 400, earnings 100, 110, 121: return on equity on average 27.5833 %, cost 7 %, book value 4 per share
    private fun threeYears(dividenden: Double? = null, rueckkauf: Double? = null) = listOf(
        yearFor("2021-12-31", 100.0), yearFor("2022-12-31", 110.0), yearFor("2023-12-31", 121.0, dividenden, rueckkauf),
    )

    @Test fun residualWithRetentionForAll() {
        fun valueFor(e: Bewertungsmodelle.Eingabe) = Bewertungsmodelle.residualIncome(e).wertJeAktie!!
        // no data: 50 % payout applies, value 14.2970 with omega 0.9 (0.90; with 0.7 it was 10.4866)
        assertEquals(14.2970, valueFor(inputFor(threeYears())), 1e-3)
        // Provider's ratio 20 %: more retention, value 17.5169 (with 0.7: 12.1043)
        assertEquals(17.5169, valueFor(inputFor(threeYears(), ausschuettung = 20.0)), 1e-3)
        // Dividend 10 plus buyback 30 with earnings 121 are 33.06 %: value 16.0160 (with 0.7: 11.3562)
        assertEquals(16.0160, valueFor(inputFor(threeYears(dividenden = 10.0, rueckkauf = 30.0))), 1e-3)
        // the higher ratio applies: provider 20 % against 33.06 % from the statement
        assertEquals(16.0160, valueFor(inputFor(threeYears(dividenden = 10.0, rueckkauf = 30.0), ausschuettung = 20.0)), 1e-3)
        // deep loss: return only down to minus 50 %, value minus 2.65, so no value
        val tief = threeYears().map { it.copy(nettogewinn = -400.0) }
        assertEquals(Bewertungsmodelle.Grund.WERT_NEGATIV, Bewertungsmodelle.residualIncome(inputFor(tief)).grund)
    }

    // ------------------------------------------------------------ RM-7
    private fun pj(ende: String, lang: Double?, gesamt: Double? = null, kurzFinanz: Double? = null) = Qualitaet.Jahr(
        ende = ende, bilanzsumme = 1000.0, umsatz = 1000.0, nettogewinn = 50.0, langfristSchulden = lang, gesamtschulden = gesamt, kurzfristFinanzschulden = kurzFinanz,
    )

    private fun debtPoint(j: Qualitaet.Jahr, v: Qualitaet.Jahr): Boolean? =
        Qualitaet.piotroski(listOf(v, j))!!.pruefungen.first { it.punkt == Qualitaet.Punkt.SCHULDEN_SINKEN }.erfuellt

    @Test fun piotroskiDebtWithoutFreePoint() {
        // both years with a value: fallen 50 against 100
        assertEquals(true, debtPoint(pj("2023-12-31", 50.0), pj("2022-12-31", 100.0)))
        // Value only in the previous year, no debt data in the year: not testable (formerly a free point)
        assertNull(debtPoint(pj("2023-12-31", null), pj("2022-12-31", 100.0)))
        // Total debt 300 with short-term financial debt 100 gives 200 long-term: risen against 100, no point
        assertEquals(false, debtPoint(pj("2023-12-31", null, gesamt = 300.0, kurzFinanz = 100.0), pj("2022-12-31", 100.0)))
        // Total debt 0 in both years: debt-free, point fulfilled
        assertEquals(true, debtPoint(pj("2023-12-31", null, gesamt = 0.0), pj("2022-12-31", null, gesamt = 0.0)))
    }

    // ------------------------------------------------------------ RM-8
    private fun candlesFor(): List<Candle> {
        val start = LocalDate.parse("2021-06-01").toEpochDay()
        return (0 until 400).map { Candle((start + it) * 86_400_000L, 100.0, 100.0, 100.0, 100.0) }
    }

    private fun bandYear(abschreibungen: Double?) = Qualitaet.Jahr(
        ende = "2020-12-31", umsatz = 1000.0, ebit = 100.0, bilanzsumme = 1000.0, verbindlichkeiten = 500.0, aktien = 10.0, nettogewinn = 80.0,
        abschreibungen = abschreibungen, gesamtschulden = 0.0, kasse = 0.0,
    )

    @Test fun evEbitdaBandWithoutDepreciationIsOmitted() {
        val ohne = Historie078.basesFromYears(listOf(bandYear(null)))
        assertTrue(Historie078.returnGrid(Historie078.Art.EV_EBITDA, ohne, candlesFor(), 1.0).isEmpty())
        // P/S stays: market value 10 times 100 = 1000 divided by revenue 1000 = 1.0
        val kuv = Historie078.returnGrid(Historie078.Art.KUV, ohne, candlesFor(), 1.0)
        assertTrue(kuv.isNotEmpty())
        kuv.forEach { assertEquals(1.0, it.wert, 1e-9) }
        // with depreciation 20: EBITDA 120, EV 1000, so 8.3333
        val mit = Historie078.basesFromYears(listOf(bandYear(20.0)))
        val ev = Historie078.returnGrid(Historie078.Art.EV_EBITDA, mit, candlesFor(), 1.0)
        assertTrue(ev.isNotEmpty())
        ev.forEach { assertEquals(1000.0 / 120.0, it.wert, 1e-9) }
    }

    // ------------------------------------------------------------ RM-9
    private fun beneishYear(ende: String, umlauf: Double, sach: Double) = Qualitaet.Jahr(
        ende = ende, umsatz = 1000.0, bilanzsumme = 1000.0, forderungen = 100.0, bruttogewinn = 400.0, umlaufvermoegen = umlauf, sachanlagen = sach,
        abschreibungen = 50.0, vertriebVerwaltung = 100.0, kurzfristSchulden = 200.0, langfristSchulden = 100.0, kasse = 50.0,
    )

    @Test fun beneishAqiWithMinimumDenominator() {
        // Remainder in the previous year 1 - 999/1000 = 0.001, in the year 1 - 900/1000 = 0.1: denominator counts at least 0.05, AQI = 2.0 (instead of 100)
        val k = Beneish.metricsFor(beneishYear("2023-12-31", 500.0, 400.0), beneishYear("2022-12-31", 600.0, 399.0))!!
        assertEquals(2.0, k.getValue(Beneish.Kennzahl.AQI), 1e-9)
        // Remainder in the previous year 0.2: no effect of the floor, AQI = 0.1 / 0.2 = 0.5
        val k2 = Beneish.metricsFor(beneishYear("2023-12-31", 500.0, 400.0), beneishYear("2022-12-31", 400.0, 400.0))!!
        assertEquals(0.5, k2.getValue(Beneish.Kennzahl.AQI), 1e-9)
    }

    // ------------------------------------------------------------ RM-17, RM-18
    private val jetzt = 1_800_000_000_000L

    private fun hasEntry(f: BullBear.Fakten, k: BullBear.Kennzahl) = BullBear.evaluate(f, emptyList(), jetzt).any { it.kennzahl == k }

    @Test fun cyclicalOnlyWithFallingEarningsOrRevenue() {
        val fallend = BullBear.Fakten(branche = "Industrials", industrie = "Specialty Industrial Machinery", gewinnWachstum = -0.2)
        assertTrue(hasEntry(fallend, BullBear.Kennzahl.ZYKLISCH))
        assertTrue(hasEntry(fallend.copy(gewinnWachstum = 0.1, umsatzWachstum = -0.03), BullBear.Kennzahl.ZYKLISCH))
        // both rising: no penalty
        assertFalse(hasEntry(fallend.copy(gewinnWachstum = 0.1, umsatzWachstum = 0.05), BullBear.Kennzahl.ZYKLISCH))
        // without growth data: no penalty
        assertFalse(hasEntry(fallend.copy(gewinnWachstum = 0.0), BullBear.Kennzahl.ZYKLISCH))
        // Semiconductors are exempt, even with falling revenue
        assertFalse(hasEntry(BullBear.Fakten(branche = "Technology", industrie = "Semiconductors", umsatzWachstum = -0.1), BullBear.Kennzahl.ZYKLISCH))
    }

    @Test fun noHighReturnWithExtremeDebt() {
        val f = BullBear.Fakten(branche = "Consumer Cyclical", industrie = "Restaurants", eigenkapitalRendite = 0.3, gewinnMarge = 0.2, marktwert = 1000.0)
        assertTrue(hasEntry(f.copy(schulden = 100.0), BullBear.Kennzahl.RENDITE_HOCH))
        // Net debt 900 above 50 % of market value: no plus item, SCHULDEN counts instead
        val hebel = f.copy(schulden = 900.0)
        assertFalse(hasEntry(hebel, BullBear.Kennzahl.RENDITE_HOCH))
        assertTrue(hasEntry(hebel, BullBear.Kennzahl.SCHULDEN))
        // Cash lowers net debt below the limit (900 minus 500 = 400): plus item stays
        assertTrue(hasEntry(f.copy(schulden = 900.0, kasse = 500.0), BullBear.Kennzahl.RENDITE_HOCH))
    }

    // ------------------------------------------------------------ RM-21, RM-22
    private fun mm(symbol: String, branche: String) = Marktmacht.Eingabe(symbol, branche, null, emptyList(), listOf(10.0, 10.0, 10.0), listOf(5.0, 5.0, 5.0))

    @Test fun marketPowerWithoutReturnOnCapitalForBanks() {
        val bank = Marktmacht.evaluate(listOf("A", "B", "C", "D", "E").map { mm(it, "BANKEN") })
        // only the calmness of the margin (coefficient of variation 0 gives 100 points)
        assertEquals(100.0, bank.getValue("A").teile.getValue(Marktmacht.Teil.BESTAENDIGKEIT), 1e-9)
        assertNull(bank.getValue("A").angaben.renditeMin)
        // Industrials: mean of return on capital (lowest 5 % gives 25) and calmness 100 equals 62.5
        val sonst = Marktmacht.evaluate(listOf("A", "B", "C", "D", "E").map { mm(it, "SOFTWARE") })
        assertEquals(62.5, sonst.getValue("A").teile.getValue(Marktmacht.Teil.BESTAENDIGKEIT), 1e-9)
    }

    @Test fun reitDebtScaleFlatter() {
        assertEquals(0.0, Aktienfinder.debtPoints(2.5), 1e-9)
        assertEquals(50.0, Aktienfinder.debtPoints(1.25), 1e-9)
        // REIT: with debt per equity 2.5 still 50 points, zero only at 5
        assertEquals(50.0, Aktienfinder.debtPoints(2.5, reit = true), 1e-9)
        assertEquals(0.0, Aktienfinder.debtPoints(5.0, reit = true), 1e-9)
    }

    // ------------------------------------------------------------ RM-25
    @Test fun registerDeductionOnlyWithSanctionRegime() {
        // 100 hits in the register, but no regime (Switzerland, United Kingdom, Cyprus, USA): no deduction, 80 stays 80
        assertEquals(80.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 80.0, openSanctions = 100))!!, 1e-9)
        assertTrue(LandRisikoBausteine.splitApart(LandRisiko.Fakten(wgi = 80.0, openSanctions = 100)).none { it.key == "REGISTER" })
        // with an EU regime: 80 minus 6 (regime) minus 5 (from 50 hits) equals 69
        assertEquals(69.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 80.0, sanktionenEu = 1, openSanctions = 100))!!, 1e-9)
        // 5 to 49 hits: minus 3 plus 6 for the regime, so 71
        assertEquals(71.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 80.0, sanktionenUs = 1, openSanctions = 20))!!, 1e-9)
        assertEquals(-3.0, LandRisikoBausteine.splitApart(LandRisiko.Fakten(wgi = 80.0, sanktionenUs = 1, openSanctions = 20)).first { it.key == "REGISTER" }.wert, 1e-9)
    }
}
