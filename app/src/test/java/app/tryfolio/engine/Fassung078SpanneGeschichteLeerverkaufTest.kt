package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Punkt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Version 0.78: range against the own history, TTM from XBRL, short sale, fail-to-deliver, Reg SHO, CSV.
// All numbers are invented.
class Fassung078SpanneGeschichteLeerverkaufTest {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    @Test fun percentileInterpolated() {
        val l = listOf(1.0, 2.0, 3.0, 4.0, 5.0)
        assertEquals(3.0, Historie078.percentileOf(l, 0.5), 1e-9)
        assertEquals(1.4, Historie078.percentileOf(l, 0.1), 1e-9)
        assertEquals(4.6, Historie078.percentileOf(l, 0.9), 1e-9)
    }

    @Test fun spanNeedsSixPointsAndMedian() {
        val reihe = (1..10).map { Punkt(it.toLong(), it * 2.0) }
        assertNull(Historie078.spreadOf(reihe.take(5), 10.0))
        assertNull(Historie078.spreadOf(reihe, null))
        val s = Historie078.spreadOf(reihe, 22.0)!!
        assertEquals(11.0, s.median, 1e-9)
        assertEquals(2.0, s.min, 1e-9)
        assertEquals(20.0, s.max, 1e-9)
        assertEquals(100.0, s.abstand, 1e-9)
        assertEquals(10, s.n)
        assertEquals(100.0, Historie078.shareBelow(reihe, 22.0), 1e-9)
    }

    @Test fun multiplesFromBasis() {
        val b = Historie078.Basis(0, eps = 5.0, umsatz = 1000.0, cashflow = 200.0, ebitda = 300.0, aktien = 100.0, schulden = 400.0, kasse = 100.0)
        assertEquals(20.0, Historie078.valuationMultiple(Art.KGV, b, 100.0)!!, 1e-9)
        assertEquals(10.0, Historie078.valuationMultiple(Art.KUV, b, 100.0)!!, 1e-9)
        assertEquals(50.0, Historie078.valuationMultiple(Art.KCV, b, 100.0)!!, 1e-9)
        assertEquals((10000.0 + 400 - 100) / 300, Historie078.valuationMultiple(Art.EV_EBITDA, b, 100.0)!!, 1e-9)
        // Loss: no P/E
        assertNull(Historie078.valuationMultiple(Art.KGV, Historie078.Basis(0, -1.0, null, null, null, null, null, null), 100.0))
        // without a share count no P/S
        assertNull(Historie078.valuationMultiple(Art.KUV, Historie078.Basis(0, 1.0, 1000.0, null, null, null, null, null), 100.0))
    }

    @Test fun seriesTakesPriceAtReferenceDate() {
        val t1 = dayOf("2024-03-31")
        val kerzen = listOf(Candle(dayOf("2024-03-28") * 86_400_000L, 0.0, 0.0, 0.0, 50.0), Candle(dayOf("2024-06-28") * 86_400_000L, 0.0, 0.0, 0.0, 60.0))
        val basen = listOf(Historie078.Basis(t1, 5.0, null, null, null, null, null, null), Historie078.Basis(dayOf("2020-01-01"), 5.0, null, null, null, null, null, null))
        val r = Historie078.seriesOf(Art.KGV, basen, kerzen, 1.0)
        assertEquals(1, r.size)
        assertEquals(10.0, r[0].wert, 1e-9)
        // Pence against pound
        assertEquals(1.0, Historie078.currencyFactor("USD", "USD")!!, 1e-9)
        assertEquals(0.01, Historie078.currencyFactor("GBp", "GBP")!!, 1e-9)
        assertNull(Historie078.currencyFactor("USD", "EUR"))
    }

    @Test fun yahooResponseBecomesBases() {
        val text = """{"timeseries":{"result":[
            {"meta":{"type":["trailingDilutedEPS"]},"trailingDilutedEPS":[{"asOfDate":"2025-06-30","reportedValue":{"raw":6.0}},{"asOfDate":"2025-09-30","reportedValue":{"raw":7.0}}]},
            {"meta":{"type":["annualDilutedEPS"]},"annualDilutedEPS":[{"asOfDate":"2024-09-30","reportedValue":{"raw":5.0}},{"asOfDate":"2025-09-30","reportedValue":{"raw":7.5}}]},
            {"meta":{"type":["annualOrdinarySharesNumber"]},"annualOrdinarySharesNumber":[{"asOfDate":"2024-09-30","reportedValue":{"raw":1000.0}}]}
        ]}}"""
        val r = Historie078.yahooSeries(text)
        assertEquals(2, r["annualDilutedEPS"]!!.size)
        val basen = Historie078.yahooBases(r)
        assertEquals(3, basen.size)
        // the TTM type takes precedence over the annual value
        assertEquals(7.0, basen.last().eps!!, 1e-9)
        assertEquals(1000.0, basen.first().aktien!!, 1e-9)
        // Figure too old: no share count
        assertNull(basen.last().aktien)
        assertTrue(Historie078.yahooSeries("kaputt").isEmpty())
    }

    private fun parseFact(s: String?, e: String, w: Double, f: String = e) = Historie078.Fakt(s?.let { dayOf(it) }, dayOf(e), w, dayOf(f))

    @Test fun ttmFromYearAndYearToDate() {
        val fakten = listOf(
            parseFact("2023-01-01", "2023-12-31", 400.0),
            parseFact("2024-01-01", "2024-12-31", 480.0),
            parseFact("2023-01-01", "2023-06-30", 180.0),
            parseFact("2024-01-01", "2024-06-30", 220.0),
        )
        val r = Historie078.ttm(fakten)
        assertEquals(400.0, r.first { it.tag == dayOf("2023-12-31") }.wert, 1e-9)
        assertEquals(480.0, r.first { it.tag == dayOf("2024-12-31") }.wert, 1e-9)
        // 400 + 220 - 180
        assertEquals(440.0, r.first { it.tag == dayOf("2024-06-30") }.wert, 1e-9)
        // the first half year has no year before it
        assertTrue(r.none { it.tag == dayOf("2023-06-30") })
    }

    @Test fun parsingFactsTakesLatestReportAndUnit() {
        val text = """{"units":{"USD":[
            {"start":"2023-01-01","end":"2023-12-31","val":100,"filed":"2024-02-01"},
            {"start":"2023-01-01","end":"2023-12-31","val":110,"filed":"2025-02-01"},
            {"end":"2023-12-31","val":5,"filed":"2024-02-01"}],"EUR":[{"start":"2023-01-01","end":"2023-12-31","val":1,"filed":"2024-02-01"}]}}"""
        val f = Historie078.parseFacts(text, "USD")
        assertEquals(2, f.size)
        assertEquals(110.0, f.first { it.start != null }.wert, 1e-9)
        assertEquals(1, Historie078.parseFacts(text, "EUR").size)
        assertEquals(1, Historie078.holdingsByPerson(f).size)
        assertTrue(Historie078.parseFacts("{}", "USD").isEmpty())
    }

    @Test fun splitsAdjustEpsAndShareCount() {
        val splits = listOf(Splits.Split(dayOf("2024-06-10") * 86_400_000L, 10.0, 1.0))
        val f = listOf(parseFact("2023-01-01", "2023-12-31", 20.0, "2024-02-01"), parseFact("2024-07-01", "2024-09-30", 3.0, "2024-11-01"))
        val eps = Historie078.splitAdjustedFacts(f, splits, true)
        assertEquals(2.0, eps[0].wert, 1e-9)
        assertEquals(3.0, eps[1].wert, 1e-9)
        val aktien = Historie078.splitAdjustedFacts(f, splits, false)
        assertEquals(200.0, aktien[0].wert, 1e-9)
    }

    @Test fun parsesNasdaqShortInterest() {
        val text = """{"data":{"symbol":"aapl","shortInterestTable":{"rows":[
            {"settlementDate":"10/30/2026","interest":"144,791,472","avgDailyShareVolume":"43,085,075","daysToCover":3.36},
            {"settlementDate":"10/15/2026","interest":"131,591,865","avgDailyShareVolume":"35,498,663","daysToCover":"3.7"}]}},"status":{"rCode":200}}"""
        val l = Historie078.readShortInterest(text)!!
        assertEquals(2, l.size)
        assertEquals(dayOf("2026-10-15"), l.first().tag)
        assertEquals(131_591_865.0, l.first().aktien, 1e-9)
        assertEquals(3.7, l.first().deckung!!, 1e-9)
        // not listed on the Nasdaq: data null, but a valid response
        assertEquals(0, Historie078.readShortInterest("""{"data":null,"message":"x","status":{"rCode":200}}""")!!.size)
        // Error
        assertNull(Historie078.readShortInterest("""{"data":null,"status":{"rCode":400}}"""))
        assertNull(Historie078.readShortInterest("kaputt"))
        assertEquals(1.0e8, Historie078.freeFloatShares(5_000_000.0, 5.0)!!, 1e-3)
        assertNull(Historie078.freeFloatShares(0.0, 5.0))
        assertTrue(Historie078.isNasdaqExchange("NMS"))
        assertTrue(!Historie078.isNasdaqExchange("NYQ"))
    }

    @Test fun ftdUrlsAndLines() {
        val a = Historie078.ftdUrls(LocalDate.of(2026, 11, 11), 4)
        assertEquals(Historie078.FTD_BASIS + "cnsfails202610b.zip", a[0])
        assertEquals(Historie078.FTD_BASIS + "cnsfails202610a.zip", a[1])
        assertEquals(Historie078.FTD_BASIS + "cnsfails202609b.zip", a[2])
        // Turn of the year
        val b = Historie078.ftdUrls(LocalDate.of(2026, 1, 20), 3)
        assertEquals(Historie078.FTD_BASIS + "cnsfails202601a.zip", b[0])
        assertEquals(Historie078.FTD_BASIS + "cnsfails202512b.zip", b[1])
        val text = "SETTLEMENT DATE|CUSIP|SYMBOL|QUANTITY (FAILS)|DESCRIPTION|PRICE\r\n" +
            "20261001|037833100|AAPL|1200|APPLE INC|230.1\r\n20261002|037833100|AAPL|900|APPLE INC|231.0\r\n20261002|594918104|MSFT|50|MICROSOFT|400\r\n"
        val z = Historie078.parseFtd(text, Historie078.ftdTickers("AAPL"))
        assertEquals(2, z.size)
        assertEquals(900.0, z.last().menge, 1e-9)
        assertEquals(dayOf("2026-10-02"), z.last().tag)
        assertTrue("BRK.B" in Historie078.ftdTickers("BRK-B"))
    }

    @Test fun regShoList() {
        val text = "Symbol|Security Name|Market Category|Reg SHO Threshold Flag|Rule 3210|Filler\nAAPD|X|G|Y|N|\nZNB|Y|S|Y|N|\nQQQ|Z|G|N|N|\n20261109230005"
        val s = Historie078.parseRegSho(text)!!
        assertEquals(setOf("AAPD", "ZNB"), s)
        assertNull(Historie078.parseRegSho("<html>"))
        assertEquals("https://www.nasdaqtrader.com/dynamic/symdir/regsho/nasdaqth20261109.txt", Historie078.regShoUrl(LocalDate.of(2026, 11, 9)))
        // Weekend is skipped: Monday 9.11. then Friday 6.11.
        val tage = Historie078.regShoDays(LocalDate.of(2026, 11, 9), 2)
        assertEquals(LocalDate.of(2026, 11, 6), tage[1])
    }

    @Test fun csvGermanAndEnglish() {
        val k = listOf(Candle(dayOf("2024-03-28") * 86_400_000L, 10.5, 11.0, 10.0, 10.75, 1234.0))
        assertEquals("\uFEFFDatum;Eröffnung;Hoch;Tief;Schluss;Volumen\r\n2024-03-28;10,5;11;10;10,75;1234\r\n", Historie078.ohlcvCsv(k, true))
        assertEquals("Date,Open,High,Low,Close,Volume\r\n2024-03-28,10.5,11,10,10.75,1234\r\n", Historie078.ohlcvCsv(k, false))
        val f = Historie078.financialsCsv(listOf(Historie078.FinZeile("Y", "2024-12-31", 100.0, 40.0, 20.0, 15.5)), "USD", false)
        assertEquals(
            "Type,Period,Currency,Revenue,Gross profit,Operating income,Net income,Total assets,Total liabilities,Equity,Long-term debt,Operating cash flow,Capital expenditure,Free cash flow\r\n" +
                "Y,2024-12-31,USD,100,40,20,15.5,,,,,,,\r\n",
            f,
        )
        // Years from the statements with balance sheet and cash flow, unknown left empty, quarters from the profile
        val z = Historie078.financialRows(
            listOf(Qualitaet.Jahr("2025-09-30", "USD", nettogewinn = 112.0, bilanzsumme = 360.0, cashflow = 111.0, umsatz = 416.0, verbindlichkeiten = 286.0, capex = -13.0)),
            listOf(Historie078.FinZeile("Y", "2025", 416.0, null, null, 112.0)),
            listOf(Historie078.FinZeile("Q", "Q3 2026", 114.0, null, null, 30.0)),
        )
        assertEquals(listOf("Y", "Q"), z.map { it.art })
        assertEquals(
            "\uFEFFArt;Periode;Währung;Umsatz;Bruttogewinn;Betriebsergebnis;Gewinn;Bilanzsumme;Verbindlichkeiten;Eigenkapital;Langfristige Schulden;Operativer Cashflow;Investitionen;Freier Cashflow\r\n" +
                "Y;2025-09-30;USD;416;;;112;360;286;74;;111;-13;98\r\n" + "Q;Q3 2026;EUR;114;;;30;;;;;;;\r\n",
            Historie078.financialsCsv(z, "EUR", true),
        )
        // Without statements the years of the profile remain
        assertEquals("2025", Historie078.financialRows(emptyList(), listOf(Historie078.FinZeile("Y", "2025", 416.0, null, null, 112.0)), emptyList()).single().ende)
    }
}
