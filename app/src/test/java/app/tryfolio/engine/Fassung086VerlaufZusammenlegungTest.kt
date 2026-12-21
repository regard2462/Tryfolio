package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Basis
import app.tryfolio.engine.Historie078.Fakt
import app.tryfolio.engine.Historie078.Punkt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.86: the valuation against its own history takes over everything the bands of 0.84 could do: price-to-book ratio,
// choice of period, rank, "heute nicht bewertbar" (not assessable today), prices in the reporting currency and the annual statements as source.
// All numbers and companies are invented.
class Fassung086VerlaufZusammenlegungTest {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    private fun pricesOf(von: String, bis: String, wert: Double = 100.0): List<Candle> {
        var t = dayOf(von)
        val ende = dayOf(bis)
        val aus = ArrayList<Candle>()
        while (t <= ende) { aus += Candle(t * 86_400_000L, wert, wert, wert, wert); t++ }
        return aus
    }

    // ------------------------------------------------------------ P/B

    @Test fun priceToBookIsMarketCapOverEquityAtEnd() {
        assertEquals(4, Art.KBV.ordinal)
        val b = Basis(dayOf("2024-12-31"), null, null, null, null, 10.0, null, null, null, 50.0)
        assertEquals(4.0, Historie078.valuationMultiple(Art.KBV, b, 20.0)!!, 1e-9)
        // negative or missing equity: no value
        assertNull(Historie078.valuationMultiple(Art.KBV, Basis(dayOf("2024-12-31"), null, null, null, null, 10.0, null, null, null, -5.0), 20.0))
        assertNull(Historie078.valuationMultiple(Art.KBV, Basis(dayOf("2024-12-31"), null, null, null, null, 10.0, null, null), 20.0))
        assertEquals(100.0, Historie078.upperCap(Art.KBV), 0.0)
    }

    @Test fun yahooEquityGoesIntoReferenceDates() {
        val r = mapOf(
            "annualDilutedEPS" to listOf(Punkt(dayOf("2023-12-31"), 2.0), Punkt(dayOf("2024-12-31"), 3.0)),
            "annualOrdinarySharesNumber" to listOf(Punkt(dayOf("2023-12-31"), 10.0), Punkt(dayOf("2024-12-31"), 10.0)),
            "annualStockholdersEquity" to listOf(Punkt(dayOf("2023-12-31"), 40.0)),
            "quarterlyStockholdersEquity" to listOf(Punkt(dayOf("2024-12-31"), 55.0)),
        )
        val basen = Historie078.yahooBases(r)
        assertEquals(40.0, basen.first().eigenkapital!!, 0.0)
        assertEquals(55.0, basen.last().eigenkapital!!, 0.0)
        assertTrue("stockholders" in Historie078.YAHOO_TYPEN.joinToString().lowercase())
    }

    private fun fy(j: Int, v: Double, filed: String, form: String = "20-F", accn: String = "A$j") =
        Fakt(dayOf("$j-01-01"), dayOf("$j-12-31"), v, dayOf(filed), form, "FY", accn)

    private fun stateOf(j: Int, v: Double, filed: String, form: String = "20-F") =
        Fakt(null, dayOf("$j-12-31"), v, dayOf(filed), form, "FY", "E$j")

    @Test fun secReadsEquityByUsGaapAndIfrs() {
        // US GAAP: StockholdersEquity
        val us: suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            if (ns != "us-gaap") emptyList() else when (begriff) {
                "EarningsPerShareDiluted" -> listOf(fy(2023, 5.0, "2024-02-10", "10-K"))
                "StockholdersEquity" -> listOf(stateOf(2023, 300.0, "2024-02-10", "10-K"))
                else -> emptyList()
            }
        }
        val e = runBlocking { Historie078.buildSecHistory(us, emptyList()) }!!
        assertEquals(300.0, e.basen.last().eigenkapital!!, 0.0)
        assertEquals("10-K", e.quellen.getValue("eigenkapital").form)
        // IFRS: the term of the owners of the parent company has priority, "Equity" applies only if it is missing
        fun ifrs(mitMutter: Boolean): suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            if (ns != "ifrs-full") emptyList() else when (begriff) {
                "DilutedEarningsLossPerShare" -> listOf(fy(2022, 4.0, "2023-02-15"), fy(2023, 5.0, "2024-02-15"))
                "EquityAttributableToOwnersOfParent" -> if (mitMutter) listOf(stateOf(2022, 180.0, "2023-02-15"), stateOf(2023, 200.0, "2024-02-15")) else emptyList()
                "Equity" -> listOf(stateOf(2022, 190.0, "2023-02-15"), stateOf(2023, 210.0, "2024-02-15"))
                else -> emptyList()
            }
        }
        val i = runBlocking { Historie078.buildSecHistory(ifrs(true), emptyList()) }!!
        assertEquals(Rechnungslegung.Standard.IFRS, i.standard)
        assertEquals(200.0, i.basen.last().eigenkapital!!, 0.0)
        assertEquals(180.0, i.basen.first().eigenkapital!!, 0.0)
        assertNotNull(i.quellen["eigenkapital"])
        val ohneMutter = runBlocking { Historie078.buildSecHistory(ifrs(false), emptyList()) }!!
        assertEquals(210.0, ohneMutter.basen.last().eigenkapital!!, 0.0)
        assertEquals(190.0, ohneMutter.basen.first().eigenkapital!!, 0.0)
    }

    @Test fun ifrsTermsByRealSecResponses() {
        // Novartis names revenue RevenueFromSaleOfGoods, Novo Nordisk uses the term DepreciationAndAmortisationExpense only since 2022
        // and before that the long term including impairments: the one with the most entries applies
        val lesen: suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            if (ns != "ifrs-full") emptyList() else when (begriff) {
                "DilutedEarningsLossPerShare" -> (2020..2023).map { fy(it, 5.0, "${it + 1}-02-15") }
                "RevenueFromSaleOfGoods" -> (2020..2023).map { fy(it, 1000.0 + it, "${it + 1}-02-15") }
                "ProfitLossFromOperatingActivities" -> (2020..2023).map { fy(it, 200.0, "${it + 1}-02-15") }
                "DepreciationAndAmortisationExpense" -> listOf(fy(2023, 50.0, "2024-02-15"))
                "DepreciationAmortisationAndImpairmentLossReversalOfImpairmentLossRecognisedInProfitOrLoss" -> (2020..2023).map { fy(it, 40.0, "${it + 1}-02-15") }
                else -> emptyList()
            }
        }
        val e = runBlocking { Historie078.buildSecHistory(lesen, emptyList()) }!!
        assertEquals(1000.0 + 2023, e.basen.last().umsatz!!, 0.0)
        // EBITDA from operating result plus depreciation, also for the years before 2022
        assertEquals(240.0, e.basen.first().ebitda!!, 0.0)
        assertTrue(Historie078.BEGRIFFE_IFRS.umsatz.contains("RevenueFromSaleOfGoods"))
        assertTrue(Historie078.BEGRIFFE_IFRS.eigenkapital.containsAll(listOf("EquityAttributableToOwnersOfParent", "Equity")))
    }

    // ------------------------------------------------------------ annual statements as source

    private fun yearFor(j: Int, gewinn: Double, umsatz: Double = 1000.0) = Qualitaet.Jahr(
        ende = "$j-12-31", waehrung = "EUR", nettogewinn = gewinn, bilanzsumme = 800.0, verbindlichkeiten = 500.0, aktien = 10.0, umsatz = umsatz,
        ebit = 120.0, abschreibungen = 30.0, kasse = 20.0, langfristSchulden = 100.0, cashflow = 90.0,
    )

    @Test fun annualStatementsBecomeReferenceDates() {
        val b = Historie078.basesFromYears(listOf(yearFor(2022, 50.0), yearFor(2023, 60.0)))
        assertEquals(2, b.size)
        val l = b.last()
        assertEquals(dayOf("2023-12-31"), l.tag)
        assertEquals(dayOf("2023-12-31") + Historie078.MELDE_VERZUG_JAHR, l.bekannt)
        assertEquals(6.0, l.eps!!, 1e-9)
        assertEquals(150.0, l.ebitda!!, 1e-9)
        assertEquals(300.0, l.eigenkapital!!, 1e-9)
        assertEquals(100.0, l.schulden!!, 1e-9)
        // without depreciation no EBITDA, with a loss no EPS
        val ohne = Historie078.basesFromYears(listOf(yearFor(2023, -5.0).copy(abschreibungen = null))).single()
        assertNull(ohne.ebitda)
        assertNull(ohne.eps)
        assertTrue(Historie078.basesFromYears(emptyList()).isEmpty())
    }

    // ------------------------------------------------------------ period, rank, not assessable today

    private fun quartale(von: Int, bis: Int, eps: Double = 5.0): List<Basis> =
        (von..bis).flatMap { j -> listOf("03-31", "06-30", "09-30", "12-31").map { md ->
            val t = dayOf("$j-$md")
            Basis(t, eps, null, null, null, null, null, null, t + 30)
        } }

    @Test fun periodOfferOnlyShorterThanSeries() {
        assertEquals(listOf(3, 5, 10), Historie078.availableWindows(12 * 365L))
        assertEquals(listOf(3), Historie078.availableWindows(4 * 365L))
        assertTrue(Historie078.availableWindows(3 * 365L).isEmpty())
    }

    @Test fun periodCutsWeeklySeriesAndRecomputesRange() {
        // eight years of price that jumps from 100 to 200 in the last year: the last year has a completely different multiple than everything before
        val k = pricesOf("2016-01-01", "2023-11-30").map { c -> if (c.t >= dayOf("2023-01-01") * 86_400_000L) c.copy(close = 200.0) else c }
        val b = quartale(2016, 2023)
        val alle = Historie078.historyOf(Art.KGV, b, k, 1.0, 200.0, 40.0)!!
        val eins = Historie078.historyOf(Art.KGV, b, k, 1.0, 200.0, 40.0, jahre = 1)!!
        assertTrue(eins.raster.size < alle.raster.size)
        assertTrue(eins.raster.first().tag >= eins.raster.last().tag - 365L)
        assertTrue(eins.spanne!!.median > alle.spanne!!.median)
        assertEquals(40.0, eins.spanne!!.median, 1.0)
        // rank: share of weeks in which the multiple was not above today's. Today 40, before 20 and 40
        assertEquals(100.0, eins.rang!!, 0.0)
        assertTrue(alle.rang!! in 90.0..100.0)
        assertEquals(50.0, Historie078.rankOf(listOf(Historie078.RasterPunkt(1, 10.0, 1), Historie078.RasterPunkt(2, 30.0, 1)), 20.0)!!, 0.0)
        assertNull(Historie078.rankOf(emptyList(), 20.0))
    }

    @Test fun notRatableTodayIfLastYearWasALoss() {
        val k = pricesOf("2019-01-01", "2023-12-31")
        val gut = quartale(2019, 2023)
        assertFalse(Historie078.historyOf(Art.KGV, gut, k, 1.0, 100.0, 20.0)!!.veraltet)
        // the latest reports show a loss: the last multiple is months back
        val verlust = gut.dropLast(3) + gut.takeLast(3).map { Basis(it.tag, -1.0, null, null, null, null, null, null, it.bekannt) }
        val v = Historie078.historyOf(Art.KGV, verlust, k, 1.0, 100.0, 20.0)!!
        assertTrue(v.veraltet)
        assertTrue(v.raster.last().tag < dayOf("2023-12-31"))
    }

    // ------------------------------------------------------------ reporting currency

    @Test fun currencyPairAndConversionPerDay() {
        val p = Historie078.fxPairs("USD", "EUR")
        assertEquals(listOf("USDEUR=X", "EURUSD=X"), p.map { it.symbol })
        assertFalse(p[0].invers)
        assertTrue(p[1].invers)
        assertTrue(Historie078.fxPairs("EUR", "EUR").isEmpty())
        // sub-currency: pence against dollar computes via pound times 0.01
        assertEquals("GBPUSD=X", Historie078.fxPairs("GBp", "USD")[0].symbol)
        assertEquals(0.01, Historie078.fxPairs("GBp", "USD")[0].malKurs, 0.0)
        val k = pricesOf("2024-01-01", "2024-01-10", 100.0)
        val fx = pricesOf("2024-01-01", "2024-01-10", 0.9)
        val e = Historie078.inReportingCurrency(k, fx, p[0])
        assertEquals(k.size, e.size)
        assertEquals(90.0, e.last().close, 1e-9)
        // the pair in the opposite direction: dollar per euro 1.25 gives 0.8 euro per dollar
        val inv = Historie078.inReportingCurrency(k, pricesOf("2024-01-01", "2024-01-10", 1.25), p[1])
        assertEquals(80.0, inv.last().close, 1e-9)
        assertEquals(0.8, Historie078.currentFx(pricesOf("2024-01-01", "2024-01-10", 1.25), p[1])!!, 1e-9)
        assertTrue(Historie078.inReportingCurrency(k, emptyList(), p[0]).isEmpty())
    }

    @Test fun depositaryReceiptWithOtherRatioIsDetected() {
        assertTrue(Historie078.isAdsConsistent(25.0, 24.0))
        assertTrue(Historie078.isAdsConsistent(null, 24.0))
        assertTrue(Historie078.isAdsConsistent(25.0, null))
        // one certificate for five shares: the price is five times as high as the earnings per share would give
        assertFalse(Historie078.isAdsConsistent(120.0, 24.0))
        assertFalse(Historie078.isAdsConsistent(12.0, 24.0))
    }
}
