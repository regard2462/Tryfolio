package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.FinderRueckblick.Abschluss
import app.tryfolio.engine.FinderRueckblick.Feld
import app.tryfolio.engine.FinderRueckblick.Wert
import app.tryfolio.engine.FinderRueckblickMessung.Stichtag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Version 5.92: backtest of the stock finder. Cut-off date logic (no figure after the cut-off date), return and
// rank correlation, walk-forward and reading the SEC bulk file (members as of the cut-off date: Fassung078H1).
class Fassung592FinderRueckblickTest {

    private val tagMs = FinderRueckblick.TAG_MS
    private fun t(d: String) = LocalDate.parse(d).toEpochDay()

    // Daily prices (also on weekends, enough for the calculation) from a to b, price from the day.
    private fun pricesOf(von: String, bis: String, preis: (Long) -> Double): List<Candle> =
        (t(von)..t(bis)).map { d -> preis(d).let { Candle(d * tagMs + 14 * 3_600_000L, it, it, it, it) } }

    @Test fun statementOnlyWithKnownFields() {
        val a = listOf(
            Abschluss("2020-12-31", mapOf(Feld.NETTOGEWINN to Wert(t("2021-02-20"), 100.0), Feld.EPS to Wert(t("2021-02-20"), 2.0))),
            Abschluss("2021-12-31", mapOf(Feld.NETTOGEWINN to Wert(t("2022-02-20"), 120.0), Feld.EPS to Wert(t("2022-02-20"), 2.4),
                Feld.EIGENKAPITAL to Wert(t("2022-05-01"), 900.0))),
        )
        // Before the filing of the second year only the first counts
        val vorher = FinderRueckblick.statementAsOf(a, t("2022-02-19"))!!
        assertEquals(listOf("2020-12-31"), vorher.enden)
        assertEquals(2.0, vorher.letztes[Feld.EPS]!!, 1e-9)
        // After that the second, but equity only from May
        val maerz = FinderRueckblick.statementAsOf(a, t("2022-03-01"))!!
        assertEquals(2.4, maerz.letztes[Feld.EPS]!!, 1e-9)
        assertNull(maerz.letztes[Feld.EIGENKAPITAL])
        assertEquals(900.0, FinderRueckblick.statementAsOf(a, t("2022-05-01"))!!.letztes[Feld.EIGENKAPITAL]!!, 1e-9)
        // Before any filing nothing, and too old statements no longer apply
        assertNull(FinderRueckblick.statementAsOf(a, t("2021-01-15")))
        assertNull(FinderRueckblick.statementAsOf(a, t("2024-01-01")))
    }

    @Test fun yahooAppliesNinetyDaysAfterPeriodEnd() {
        val text = """{"timeseries":{"result":[
            {"meta":{"type":["annualDilutedEPS"]},"annualDilutedEPS":[{"asOfDate":"2023-09-30","reportedValue":{"raw":6.13}}]},
            {"meta":{"type":["annualNetIncome"]},"annualNetIncome":[{"asOfDate":"2023-09-30","reportedValue":{"raw":97.0}},null]}
        ]}}"""
        val a = FinderRueckblick.statementsFromYahoo(text).single()
        assertEquals("2023-09-30", a.ende)
        assertEquals(t("2023-09-30") + 90, a.felder.getValue(Feld.EPS).bekannt)
        assertNull(FinderRueckblick.statementAsOf(listOf(a), t("2023-12-28")))
        assertNotNull(FinderRueckblick.statementAsOf(listOf(a), t("2023-12-29")))
    }

    @Test fun noFigureAfterReferenceDate() {
        val stichtag = t("2020-06-30")
        val ruhig = pricesOf("2018-01-01", "2020-06-30") { 100.0 + (it - t("2018-01-01")) * 0.05 }
        // Same past, afterwards a price jump, a late upgrade and a late statement
        val zukunft = ruhig + pricesOf("2020-07-01", "2021-06-30") { 500.0 }
        val urteil = Analystenbilanz.Urteil("Haus A", t("2020-05-01") * tagMs, "Buy", "Hold", "up", 150.0)
        val spaet = Analystenbilanz.Urteil("Haus B", t("2020-07-02") * tagMs, "Buy", "Sell", "up", 900.0)
        val abschluss = Abschluss("2020-03-31", mapOf(Feld.NETTOGEWINN to Wert(t("2020-08-15"), 10.0), Feld.EPS to Wert(t("2020-08-15"), 5.0)))
        val ohne = FinderRueckblick.Eingaben("X", "X", "BAU", ruhig, urteile = listOf(urteil))
        val mit = FinderRueckblick.Eingaben("X", "X", "BAU", zukunft, listOf(abschluss), listOf(urteil, spaet))
        val a = FinderRueckblick.finderDataOn(ohne, stichtag, null)!!
        val b = FinderRueckblick.finderDataOn(mit, stichtag, null)!!
        assertEquals(a, b)
        assertNull(b.kgv)
        // One upgrade in the last 90 days: rating a quarter better than 2.5
        assertEquals(2.25, b.note!!, 1e-9)
        assertNotNull(b.jahr)
        assertNotNull(b.linie200)
        // After the filing the statement counts: P/E from price and EPS
        val spaeter = FinderRueckblick.finderDataOn(mit, t("2020-08-20"), null)!!
        assertEquals(100.0, spaeter.kgv!!, 1e-9)
        // Without a price on the cut-off date no data
        assertNull(FinderRueckblick.finderDataOn(ohne, t("2020-07-20"), null))
    }

    @Test fun fallbackGradeFromNetUpgrades() {
        assertEquals(2.5, FinderRueckblick.fallbackGrade(0), 1e-9)
        assertEquals(2.0, FinderRueckblick.fallbackGrade(2), 1e-9)
        assertEquals(3.5, FinderRueckblick.fallbackGrade(-4), 1e-9)
        assertEquals(1.0, FinderRueckblick.fallbackGrade(20), 1e-9)
    }

    @Test fun returnUpToHorizon() {
        val k = pricesOf("2020-01-01", "2021-03-31") { if (it < t("2020-04-30")) 100.0 else 110.0 }
        assertEquals(0.10, FinderRueckblick.yieldOf(k, t("2020-01-31"), 3, t("2021-03-31"))!!, 1e-9)
        assertEquals(0.0, FinderRueckblick.yieldOf(k, t("2020-01-31"), 1, t("2021-03-31"))!!, 1e-9)
        // Horizon after the last price day: open
        assertNull(FinderRueckblick.yieldOf(k, t("2021-01-31"), 3, t("2021-03-31")))
        // Security no longer traded: last price applies
        val kurz = pricesOf("2020-01-01", "2020-03-15") { if (it < t("2020-03-01")) 100.0 else 80.0 }
        assertEquals(-0.2, FinderRueckblick.yieldOf(kurz, t("2020-01-31"), 6, t("2021-03-31"))!!, 1e-9)
    }

    @Test fun splitsBringValuesUpToDate() {
        val s = listOf(Splits.Split(t("2020-08-31") * tagMs, 4.0, 1.0))
        assertEquals(4.0, FinderRueckblick.cumulativeSplitFactor(s, t("2020-01-01")), 1e-9)
        assertEquals(1.0, FinderRueckblick.cumulativeSplitFactor(s, t("2020-09-01")), 1e-9)
    }

    @Test fun spearmanAndRanks() {
        val a = (1..12).map { it.toDouble() }
        assertEquals(1.0, FinderRueckblickMessung.spearman(a, a.map { it * it })!!, 1e-9)
        assertEquals(-1.0, FinderRueckblickMessung.spearman(a, a.map { -it })!!, 1e-9)
        assertEquals(listOf(1.0, 2.5, 2.5, 4.0), FinderRueckblickMessung.percentileRanks(listOf(1.0, 5.0, 5.0, 9.0)).toList())
        assertNull(FinderRueckblickMessung.spearman(a.take(5), a.take(5)))
        // Without overlap the error equals the simple standard error (variance by n)
        val (m, se) = FinderRueckblickMessung.meanAndStandardError(listOf(1.0, 3.0), 0)!!
        assertEquals(2.0, m, 1e-9)
        assertEquals(Math.sqrt(1.0 / 2), se, 1e-9)
    }

    // Cut-off date with n securities: trend points i, return by f(i).
    private fun referenceDay(tag: Long, n: Int = 40, msci: Double = 0.0, rendite: (Int) -> Double): Stichtag {
        val werte = (0 until n).map { i ->
            FinderRueckblickMessung.Wert("S$i", mapOf(Bereich.TREND to i.toDouble(), Bereich.ANALYSTEN to (n - i).toDouble()),
                listOf(1, 3, 6, 12).associateWith { rendite(i) })
        }
        val m = listOf(1, 3, 6, 12).associateWith { msci }
        return Stichtag(tag, werte, m, m, n)
    }

    @Test fun topReturnIcAndSpread() {
        val g = mapOf(Bereich.TREND to 1.0)
        val s = referenceDay(t("2015-01-30")) { it / 100.0 }
        // Top 20 are S20 to S39: average 0.295
        assertEquals(0.295, FinderRueckblickMessung.topPicksReturn(s, g, 20, 6)!!, 1e-9)
        assertEquals(1.0, FinderRueckblickMessung.ic(s, g, 6)!!, 1e-9)
        assertEquals(-1.0, FinderRueckblickMessung.categoryIc(s, Bereich.ANALYSTEN, 6)!!, 1e-9)
        assertNull(FinderRueckblickMessung.categoryIc(s, Bereich.BEWERTUNG, 6))
        // Upper fifth S32..S39 minus lower S0..S7
        assertEquals(0.32, FinderRueckblickMessung.spreadOf(s, g, 6)!!, 1e-9)
        val h = FinderRueckblickMessung.bestHorizon(listOf(s, referenceDay(t("2015-02-27")) { it / 100.0 }), g, 6)!!
        assertEquals(1.0, h.treffer, 1e-9)
        assertEquals(1.0, h.ic, 1e-9)
    }

    @Test fun walkForwardLearnsOnlyFromPast() {
        val standard = FinderRueckblick.testWeights()
        // Up to 2018 the trend predicts the return, from 2019 the analysts
        val st = (0 until 120).map { m ->
            val tag = LocalDate.of(2012, 1, 31).plusMonths(m.toLong()).toEpochDay()
            val trend = LocalDate.ofEpochDay(tag).year < 2019
            referenceDay(tag) { i -> if (trend) i / 100.0 else (40 - i) / 100.0 }
        }
        // Learned for 2019: the trend counts more, the analysts less than in the standard (June 2018 is the last
        // cut-off date whose six months ended before 2019)
        val l = FinderRueckblickMessung.walkForward(st, standard)!!
        val g2019 = l.jeJahr.getValue(2019)
        assertTrue(g2019.getValue("TREND") > standard.getValue(Bereich.TREND))
        assertTrue((g2019["ANALYSTEN"] ?: 0.0) < standard.getValue(Bereich.ANALYSTEN))
        // Sum of the tested weights stays
        assertEquals(FinderRueckblick.IM_TEST.sumOf { standard.getValue(it) }, g2019.values.sum(), 1e-9)
        // In test year 2019 the learned weights are off: no clear advantage
        assertFalse(l.klarBesser)
        // Without data on an area its standard weight stays
        val gelernt = FinderRueckblickMessung.learnedWeights(emptyList(), standard)
        assertEquals(standard.getValue(Bereich.BEWERTUNG), gelernt.getValue(Bereich.BEWERTUNG), 1e-9)
    }

    @Test fun monthlyRebalancingWithCosts() {
        val st = (0 until 13).map { m -> referenceDay(LocalDate.of(2015, 1, 31).plusMonths(m.toLong()).toEpochDay(), msci = 0.01) { 0.02 } }
        val g = mapOf(Bereich.TREND to 1.0)
        val m = FinderRueckblickMessung.monthsOf(st, g)
        // Always the same 20: costs only in the first month (half spread)
        assertEquals(0.0, m[1].umschlag, 1e-9)
        assertEquals(1.02 * (1 - FinderRueckblickMessung.SPREAD_BPS / 20_000.0) - 1, m[0].netto, 1e-12)
        assertEquals(0.02, m[1].netto, 1e-12)
        val s = FinderRueckblickMessung.strategyOf(m)!!
        assertEquals(0.0, s.rueckstand, 1e-9)
        val d = FinderRueckblickMessung.summarize(st, g, "2026-10-28", false)
        // The values of MSCI World and S&P 500 (jahre, haltenHeute, krisen) are not in the file: they are missing after reading
        val ohneIndex = d.copy(
            jahre = d.jahre.map { it.copy(msci = 0.0, spx = 0.0) }, haltenHeute = d.haltenHeute?.copy(msci = null, spx = null),
            risiko = d.risiko?.copy(krisen = d.risiko!!.krisen.map { it.copy(msci = null, spx = null) }),
        )
        assertEquals(ohneIndex, FinderRueckblickMessung.readFrom(FinderRueckblickMessung.writeOut(d)))
    }

    // Small companyfacts file in the structure of the SEC (values made up).
    private val fakten = """{"cik":1234,"entityName":"Beispiel Werke Inc.","facts":{
        "dei":{"EntityCommonStockSharesOutstanding":{"units":{"shares":[
            {"end":"2020-02-01","val":100,"accn":"a1","fy":2019,"fp":"FY","form":"10-K","filed":"2020-02-20"}]}}},
        "us-gaap":{
        "NetIncomeLoss":{"units":{"USD":[
            {"start":"2019-01-01","end":"2019-12-31","val":50,"accn":"a1","fy":2019,"fp":"FY","form":"10-K","filed":"2020-02-20"},
            {"start":"2019-10-01","end":"2019-12-31","val":15,"accn":"a1","fy":2019,"fp":"FY","form":"10-K","filed":"2020-02-20"},
            {"start":"2019-01-01","end":"2019-12-31","val":45,"accn":"a2","fy":2020,"fp":"FY","form":"10-K","filed":"2021-02-20"},
            {"start":"2020-01-01","end":"2020-12-31","val":60,"accn":"a2","fy":2020,"fp":"FY","form":"10-K","filed":"2021-02-20"},
            {"start":"2020-01-01","end":"2020-03-31","val":12,"accn":"q1","fy":2020,"fp":"Q1","form":"10-Q","filed":"2020-05-01"}]}},
        "EarningsPerShareDiluted":{"units":{"USD/shares":[
            {"start":"2019-01-01","end":"2019-12-31","val":0.5,"accn":"a1","fy":2019,"fp":"FY","form":"10-K","filed":"2020-02-20"},
            {"start":"2020-01-01","end":"2020-12-31","val":0.15,"accn":"a2","fy":2020,"fp":"FY","form":"10-K","filed":"2021-02-20"}]}},
        "StockholdersEquity":{"units":{"USD":[
            {"end":"2019-12-31","val":500,"accn":"a1","fy":2019,"fp":"FY","form":"10-K","filed":"2020-02-20"}]}}
        }}}"""

    @Test fun factsWithFilingDayAndSplits() {
        // 4:1 split in summer 2020: values from before are brought to today's state
        val splits = listOf(Splits.Split(t("2020-08-31") * tagMs, 4.0, 1.0))
        val (name, l) = FinderRueckblick.statementsFromFacts(fakten, splits)!!
        assertEquals("Beispiel Werke Inc.", name)
        assertEquals(listOf("2019-12-31", "2020-12-31"), l.map { it.ende })
        val j2019 = l[0].felder
        // First filed value (50, not the later correction 45), quarter does not count
        assertEquals(50.0, j2019.getValue(Feld.NETTOGEWINN).wert, 1e-9)
        assertEquals(t("2020-02-20"), j2019.getValue(Feld.NETTOGEWINN).bekannt)
        assertEquals(0.125, j2019.getValue(Feld.EPS).wert, 1e-9)
        // Share count from the cover page of the same report, times 4
        assertEquals(400.0, j2019.getValue(Feld.AKTIEN).wert, 1e-9)
        assertEquals(0.15, l[1].felder.getValue(Feld.EPS).wert, 1e-9)
        // As of cut-off date end of 2020 only 2019 applies
        assertEquals(listOf("2019-12-31"), FinderRueckblick.statementAsOf(l, t("2020-12-31"))!!.enden)
    }

    @Test fun parseZip() {
        val datei = File.createTempFile("companyfacts", ".zip")
        try {
            ZipOutputStream(datei.outputStream()).use { z ->
                z.putNextEntry(ZipEntry("CIK0000001234.json")); z.write(fakten.toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("CIK0000009999.json")); z.write("""{"cik":9999,"entityName":"Andere Firma","facts":{}}""".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("liesmich.txt")); z.write("x".toByteArray()); z.closeEntry()
            }
            val gefragt = ArrayList<Pair<Long, String>>()
            val m = FinderRueckblick.statementsFromZip(datei, { cik, name -> gefragt += cik to name; if (cik == 1234L) "BSP" else null })
            assertEquals(setOf("BSP"), m.keys)
            assertEquals(2, m.getValue("BSP").size)
            assertEquals(listOf(1234L to "Beispiel Werke Inc.", 9999L to "Andere Firma"), gefragt)
        } finally {
            datei.delete()
        }
    }

    @Test fun totalLikeTheEngine() {
        val d = listOf(Aktienfinder.Daten("A", "A", jahr = 10.0, linie200 = 5.0, note = 2.0), Aktienfinder.Daten("B", "B", jahr = -5.0, linie200 = -3.0))
        val g = FinderRueckblick.testWeights()
        Aktienfinder.assess(d, g).forEach { e -> assertEquals(e.gesamt, Aktienfinder.overallOf(e.bereiche, g), 1e-9) }
        assertEquals(0.0, g.getValue(Bereich.INSIDER), 0.0)
    }
}
