package app.tryfolio.engine

import app.tryfolio.engine.LangeReihen.Anlage
import app.tryfolio.engine.LangeReihen.Klasse
import app.tryfolio.engine.LangeReihen.Monatsreihe
import app.tryfolio.engine.LangeReihen.Reihe
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.LangeSichtTexte
import app.tryfolio.ui.PortfolioTool
import app.tryfolio.ui.WERKZEUG_GRUPPEN
import app.tryfolio.ui.toolShapes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

// Long monthly series and the tool „Lange Sicht“ (long view): file against individual values of the source files, calculation paths with fixed
// examples, chaining with daily prices, mixes in yearly steps, texts and place in the list.
class Fassung078ReihenTest {
    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val datei by lazy { LangeReihen.readFrom(asset(LangeReihen.DATEI).readText(Charsets.UTF_8))!! }
    private val jst get() = JstTestdaten.datei
    private fun m(jahr: Int, monat: Int) = LangeReihen.monthOf(jahr, monat)

    // ------------------------------------------------------------ File

    @Test fun fileCarriesTheSourceValues() {
        fun valueFor(r: Reihe, jahr: Int, monat: Int) = datei.reihen.getValue(r).valueFor(m(jahr, monat))
        // Looked up in the source files (BLS table CUUR0000SA0, H.15 of the Federal Reserve Board, World Bank price table)
        assertEquals(9.8, valueFor(Reihe.PREISE, 1913, 1)!!, 0.0)
        assertEquals(29.3, valueFor(Reihe.PREISE, 1960, 1)!!, 0.0)
        assertEquals(210.228, valueFor(Reihe.PREISE, 2008, 12)!!, 0.0)
        assertEquals(336.94, valueFor(Reihe.PREISE, 2026, 9)!!, 0.0)
        assertEquals(0.72, valueFor(Reihe.SCHATZWECHSEL, 1934, 1)!!, 0.0)
        assertEquals(12.0, valueFor(Reihe.SCHATZWECHSEL, 1980, 1)!!, 0.0)
        assertEquals(0.03, valueFor(Reihe.SCHATZWECHSEL, 2008, 12)!!, 0.0)
        assertEquals(2.62, valueFor(Reihe.RENDITE_5, 1953, 4)!!, 0.0)
        assertEquals(15.93, valueFor(Reihe.RENDITE_5, 1981, 9)!!, 0.0)
        assertEquals(2.83, valueFor(Reihe.RENDITE_10, 1953, 4)!!, 0.0)
        assertEquals(15.32, valueFor(Reihe.RENDITE_10, 1981, 9)!!, 0.0)
        assertEquals(2.42, valueFor(Reihe.RENDITE_10, 2008, 12)!!, 0.0)
        assertEquals(35.0, valueFor(Reihe.GOLD, 1960, 1)!!, 0.0)
        assertEquals(675.0, valueFor(Reihe.GOLD, 1980, 1)!!, 0.0)
        assertEquals(4319.0, valueFor(Reihe.GOLD, 2026, 9)!!, 0.0)
        // Before the start of the series and in a month without publication there is nothing
        assertNull(valueFor(Reihe.GOLD, 1959, 12))
        assertNull(valueFor(Reihe.RENDITE_10, 1953, 3))
        assertNull(valueFor(Reihe.PREISE, 2025, 10))
        assertNotNull(valueFor(Reihe.PREISE, 2025, 11))
    }

    @Test fun seriesStartLikeSourcesAndHaveOnlyOneGap() {
        assertEquals(m(1913, 1), datei.reihen.getValue(Reihe.PREISE).ab)
        assertEquals(m(1934, 1), datei.reihen.getValue(Reihe.SCHATZWECHSEL).ab)
        assertEquals(m(1953, 4), datei.reihen.getValue(Reihe.RENDITE_5).ab)
        assertEquals(m(1953, 4), datei.reihen.getValue(Reihe.RENDITE_10).ab)
        assertEquals(m(1960, 1), datei.reihen.getValue(Reihe.GOLD).ab)
        assertEquals(1, datei.reihen.getValue(Reihe.PREISE).werte.count { it == null })
        for (r in listOf(Reihe.SCHATZWECHSEL, Reihe.RENDITE_5, Reihe.RENDITE_10, Reihe.GOLD)) {
            assertTrue(r.name, datei.reihen.getValue(r).werte.none { it == null })
            assertTrue(r.name, datei.reihen.getValue(r).bis >= m(2026, 9))
        }
        assertTrue(asset(LangeReihen.DATEI).length() < 60_000)
        // Maintained like the other files: profile, schema, copy in the data folder, check on loading
        assertTrue(LangeReihen.DATEI in Alter.listedFiles())
        assertEquals(1, Datenbuendel.SCHEMA[LangeReihen.DATEI])
        val im = listOf(File("../daten/${LangeReihen.DATEI}"), File("daten/${LangeReihen.DATEI}")).first { it.exists() }
        assertEquals(asset(LangeReihen.DATEI).readText(Charsets.UTF_8), im.readText(Charsets.UTF_8))
        assertTrue(app.tryfolio.market.Daten.isValidDataFile(LangeReihen.DATEI, asset(LangeReihen.DATEI).readText(Charsets.UTF_8)))
    }

    @Test fun sourcesAndLicensesAreInFileAndSourceList() {
        assertEquals("2026-11-12", datei.stand)
        assertEquals("U.S. Bureau of Labor Statistics", datei.quelle(Reihe.PREISE)!!.name)
        assertEquals("public domain", datei.quelle(Reihe.PREISE)!!.lizenz)
        assertEquals("Board of Governors of the Federal Reserve System", datei.quelle(Reihe.RENDITE_10)!!.name)
        assertEquals("public domain", datei.quelle(Reihe.SCHATZWECHSEL)!!.lizenz)
        assertEquals("World Bank", datei.quelle(Reihe.GOLD)!!.name)
        assertTrue(datei.quelle(Reihe.GOLD)!!.lizenz.startsWith("CC BY 4.0"))
        for (r in Reihe.entries) assertTrue(datei.quelle(r)!!.url.startsWith("https://"))
        val notice = listOf("NOTICE", "../NOTICE").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(notice.contains("indikatoren/lange_reihen.json"))
        assertTrue(notice.contains("Bureau of Labor") && notice.contains("Board of Governors") && notice.contains("The Pink Sheet (CC BY 4.0"))
        assertTrue(notice.contains("model series"))
    }

    @Test fun brokenFileIsRejected() {
        assertNull(LangeReihen.readFrom(""))
        assertNull(LangeReihen.readFrom("{}"))
        assertNull(LangeReihen.readFrom("""{"stand":"2026-11-12","quellen":{},"r":{"gold":{"ab":"1960-01","w":[35]}}}"""))
        val gut = LangeReihen.readFrom(
            """{"stand":"2026-11-12","quellen":{"gold":{"name":"N","url":"https://x","reihe":"R","lizenz":"L"}},"r":{"gold":{"ab":"1960-01","w":[35,null,36.5]}}}""",
        )!!
        assertEquals(listOf(35.0, null, 36.5), gut.reihen.getValue(Reihe.GOLD).werte)
    }

    // ------------------------------------------------------------ Calculation paths

    @Test fun treasuryBillYieldFromDiscountRate() {
        // 3.6 %: price 1 - 0.036 * 91/360 = 0.9909; per month the cube root of 1 / 0.9909
        assertEquals(0.0030518667979535508, LangeReihen.monthlyBillReturn(3.6), 1e-12)
        assertEquals(0.0, LangeReihen.monthlyBillReturn(0.0), 0.0)
        assertEquals((1.0 / (1.0 - 0.12 * 91.0 / 360.0)).pow(1.0 / 3.0) - 1.0, LangeReihen.monthlyBillReturn(12.0), 1e-12)
    }

    @Test fun bondPriceAndMonthlyReturn() {
        // Coupon equals yield: price 1, at any term
        assertEquals(1.0, LangeReihen.bondPrice(0.04, 0.04, 10.0), 1e-12)
        assertEquals(1.0, LangeReihen.bondPrice(0.04, 0.04, 9.0 + 11.0 / 12.0), 1e-12)
        // Yield zero: all payments without discounting
        assertEquals(1.4, LangeReihen.bondPrice(0.04, 0.0, 10.0), 1e-12)
        // If the yield stays, only the coupon of one month remains
        assertEquals(0.04 / 12.0, LangeReihen.bondMonthReturn(4.0, 4.0, 10), 1e-12)
        // From 4 % to 5 % at 10 years (computed independently)
        assertEquals(-0.07410913693906385, LangeReihen.bondMonthReturn(4.0, 5.0, 10), 1e-12)
        // A rising yield costs, a falling one gains; the long term reacts more strongly
        assertTrue(LangeReihen.bondMonthReturn(4.0, 3.0, 10) > LangeReihen.bondMonthReturn(4.0, 3.0, 5))
        assertTrue(LangeReihen.bondMonthReturn(4.0, 5.0, 10) < LangeReihen.bondMonthReturn(4.0, 5.0, 5))
        assertTrue(LangeReihen.bondMonthReturn(4.0, 3.0, 5) > 0.04 / 12.0)
        // A negative yield stays computable
        assertTrue(LangeReihen.bondMonthReturn(-0.5, -0.5, 10) < 0.0)
    }

    @Test fun historiesFromTheFile() {
        fun yearFor(k: Klasse, j: Int) = LangeReihen.annualReturns(LangeReihen.historyOf(datei, k)!!).getValue(j)
        // Computed independently from the file (Python)
        assertEquals(0.36160605500907206, yearFor(Klasse.ANLEIHEN_10, 1982), 1e-9)
        assertEquals(-0.14923053630448202, yearFor(Klasse.ANLEIHEN_10, 2022), 1e-9)
        assertEquals(-0.07379344482829286, yearFor(Klasse.ANLEIHEN_10, 1994), 1e-9)
        assertEquals(0.2875014698248606, yearFor(Klasse.ANLEIHEN_5, 1982), 1e-9)
        assertEquals(-0.08523822751442256, yearFor(Klasse.ANLEIHEN_5, 2022), 1e-9)
        assertEquals(0.15536834847060277, yearFor(Klasse.GELDMARKT, 1981), 1e-9)
        assertEquals(0.0015181662733370072, yearFor(Klasse.GELDMARKT, 2009), 1e-9)
        assertEquals(1858.0 / 1479.0 - 1.0, yearFor(Klasse.GOLD, 2020), 1e-12)
        // Start: 1 in the first month; the money market begins one month before the first interest
        val a = LangeReihen.historyOf(datei, Klasse.ANLEIHEN_10)!!
        assertEquals(m(1953, 4), a.ab)
        assertEquals(1.0, a.werte.first()!!, 0.0)
        assertEquals(1.0 + LangeReihen.bondMonthReturn(2.83, 3.05, 10), a.valueFor(m(1953, 5))!!, 1e-12)
        val g = LangeReihen.historyOf(datei, Klasse.GELDMARKT)!!
        assertEquals(m(1933, 12), g.ab)
        assertEquals(1.0 + LangeReihen.monthlyBillReturn(0.72), g.valueFor(m(1934, 1))!!, 1e-12)
        assertTrue(Klasse.ANLEIHEN_5.modell && Klasse.ANLEIHEN_10.modell)
        assertFalse(Klasse.GOLD.modell || Klasse.GELDMARKT.modell)
    }

    @Test fun realAndNominal() {
        val preise = Monatsreihe(m(2000, 1), listOf(100.0, 110.0, null, 121.0))
        val r = Monatsreihe(m(2000, 1), listOf(50.0, 55.0, 60.0, 60.5))
        val real = LangeReihen.realValue(r, preise)
        // Relative to the last month with a price index
        assertEquals(listOf(60.5, 60.5, null, 60.5), real.werte.map { it?.let { x -> Math.round(x * 1e9) / 1e9 } })
        val zurueck = LangeReihen.nominalPercent(real, preise)
        assertEquals(50.0, zurueck.werte[0]!!, 1e-9)
        assertEquals(55.0, zurueck.werte[1]!!, 1e-9)
        assertNull(zurueck.werte[2])
        // Own reference month
        assertEquals(50.0, LangeReihen.realValue(r, preise, m(2000, 1)).werte[0]!!, 1e-12)
        // Gold in real terms from the file against the source values: December 1974 184 after 107, price index 51.9 after 46.2
        val gold = LangeReihen.annualReturns(LangeReihen.realValue(datei.reihen.getValue(Reihe.GOLD), datei.reihen.getValue(Reihe.PREISE)))
        assertEquals((184.0 / 107.0) / (51.9 / 46.2) - 1.0, gold.getValue(1974), 1e-12)
        assertEquals(-0.30034406390888235, gold.getValue(1981), 1e-9)
        assertEquals(1961, gold.keys.first())
    }

    @Test fun annualReturnsNeedBothDecembers() {
        val w = ArrayList<Double?>()
        repeat(12) { w += 100.0 }
        w += 110.0
        repeat(12) { w += null }
        repeat(11) { w += 1.0 }
        w += 121.0
        val r = Monatsreihe(m(2000, 12), w)
        val j = LangeReihen.annualReturns(r)
        assertEquals(setOf(2001), j.keys)
        assertEquals(0.10, j.getValue(2001), 1e-12)
    }

    // ------------------------------------------------------------ Days and months

    @Test fun monthAndLastDay() {
        assertEquals(m(1970, 1), LangeReihen.monthOfMonthIndex(0))
        assertEquals(m(1969, 12), LangeReihen.monthOfMonthIndex(-1))
        assertEquals(m(2004, 11), LangeReihen.monthOfMonthIndex(12740))
        assertEquals(m(2004, 11), LangeReihen.monthOfMonthIndex(12752))
        assertEquals(m(2004, 12), LangeReihen.monthOfMonthIndex(12753))
        assertEquals(m(1960, 2), LangeReihen.monthOfMonthIndex(-3594))
        assertEquals(-3594L, LangeReihen.lastDayOfMonthIndex(m(1960, 2)))
        assertEquals(12752L, LangeReihen.lastDayOfMonthIndex(m(2004, 11)))
        assertEquals(30L, LangeReihen.lastDayOfMonthIndex(m(1970, 1)))
        assertEquals(-1L, LangeReihen.lastDayOfMonthIndex(m(1969, 12)))
        // Every day over 200 years lies in the month whose last day is not before it
        var tag = LangeReihen.lastDayOfMonthIndex(m(1869, 12)) + 1
        for (monat in m(1870, 1)..m(2070, 12)) {
            val ende = LangeReihen.lastDayOfMonthIndex(monat)
            assertTrue((ende - tag) in 27L..30L)
            assertEquals(monat, LangeReihen.monthOfMonthIndex(tag))
            assertEquals(monat, LangeReihen.monthOfMonthIndex(ende))
            tag = ende + 1
        }
        assertEquals(1999, LangeReihen.yearFor(m(1999, 12)))
        assertEquals(2000, LangeReihen.yearFor(m(2000, 1)))
    }

    // ------------------------------------------------------------ Chaining

    @Test fun chainingAnchorsAtFirstSharedMonthEnd() {
        // Long series January to November 2004: 100 to 110; real prices from 18.11.2004
        val lang = Monatsreihe(m(2004, 1), (0..10).map { 100.0 + it })
        val tage = longArrayOf(12740, 12752, 12753, 12754)
        val kurse = doubleArrayOf(44.0, 45.0, 46.0, 47.0)
        val v = LangeReihen.chainSeries(lang, tage, kurse)!!
        assertEquals(45.0 / 110.0, v.faktor, 1e-12)
        assertEquals(12752L, v.echtAb)
        // Ten months of lead-in, then the real prices from the investment day; the price of 18.11. is dropped
        assertEquals(13, v.tage.size)
        assertEquals(10, v.vorlauf)
        assertEquals(12448L, v.tage[0])
        assertEquals(100.0 * 45.0 / 110.0, v.werte[0], 1e-12)
        assertEquals(LangeReihen.lastDayOfMonthIndex(m(2004, 10)), v.tage[9])
        assertEquals(109.0 * 45.0 / 110.0, v.werte[9], 1e-12)
        assertEquals(listOf(45.0, 46.0, 47.0), v.werte.toList().subList(10, 13))
        assertFalse(v.isMeasured(9))
        assertTrue(v.isMeasured(10))
        assertTrue(v.tage.toList().zipWithNext().all { (a, b) -> a < b })
        // Returns of the long series are preserved
        assertEquals(101.0 / 100.0, v.werte[1] / v.werte[0], 1e-12)
    }

    @Test fun chainingWithoutGapOrInventedMonths() {
        // Gap in March: only the months after the gap go into the lead-in
        val lang = Monatsreihe(m(2004, 1), listOf(1.0, 2.0, null, 4.0, 5.0, 6.0))
        val tage = longArrayOf(LangeReihen.lastDayOfMonthIndex(m(2004, 6)), LangeReihen.lastDayOfMonthIndex(m(2004, 6)) + 1)
        val v = LangeReihen.chainSeries(lang, tage, doubleArrayOf(12.0, 13.0))!!
        assertEquals(2, v.vorlauf)
        assertEquals(listOf(8.0, 10.0, 12.0, 13.0), v.werte.toList())
        // First month of the prices without a value of the long series: the next common month counts
        val spaeter = LangeReihen.chainSeries(
            Monatsreihe(m(2004, 1), listOf(1.0, null, 3.0)), longArrayOf(LangeReihen.lastDayOfMonthIndex(m(2004, 2)), LangeReihen.lastDayOfMonthIndex(m(2004, 3))), doubleArrayOf(7.0, 9.0),
        )!!
        assertEquals(3.0, spaeter.faktor, 1e-12)
        assertEquals(0, spaeter.vorlauf)
        assertEquals(listOf(9.0), spaeter.werte.toList())
        // No common month, empty inputs or inputs of unequal length
        assertNull(LangeReihen.chainSeries(lang, longArrayOf(LangeReihen.lastDayOfMonthIndex(m(2010, 1))), doubleArrayOf(1.0)))
        assertNull(LangeReihen.chainSeries(lang, longArrayOf(), doubleArrayOf()))
        assertNull(LangeReihen.chainSeries(lang, longArrayOf(1, 2), doubleArrayOf(1.0)))
    }

    @Test fun chainingWithTheGoldSeries() {
        // Real prices from November 2004 (invented values): the lead-in reaches back to January 1960
        val gold = LangeReihen.historyOf(datei, Klasse.GOLD)!!
        val v = LangeReihen.chainSeries(gold, longArrayOf(12740, 12752, 12753), doubleArrayOf(44.0, 45.0, 44.5))!!
        assertEquals(m(2004, 11) - m(1960, 1), v.vorlauf)
        assertEquals(LangeReihen.lastDayOfMonthIndex(m(1960, 1)), v.tage[0])
        assertEquals(35.0 * 45.0 / gold.valueFor(m(2004, 11))!!, v.werte[0], 1e-12)
    }

    // ------------------------------------------------------------ Mixes

    private fun yearsOf(von: Int, vararg r: Double?) = LangeReihen.Jahre(von, r.toList())

    @Test fun mixWithFixedShares() {
        val anlagen = mapOf(
            Anlage.AKTIEN_USA to yearsOf(2000, 0.10, -0.50, 1.00, 0.20),
            Anlage.ANLEIHEN to yearsOf(2001, 0.00, 0.10, 0.00, 0.05),
        )
        // Stocks only: 1 -> 1.1 -> 0.55 -> 1.1 -> 1.32
        val a = LangeReihen.assetMix(anlagen, mapOf(Anlage.AKTIEN_USA to 1.0))!!
        assertEquals(2000, a.von)
        assertEquals(2003, a.bis)
        assertEquals(listOf(1.0, 1.1, 0.55, 1.1, 1.32), a.verlauf.map { Math.round(it * 1e9) / 1e9 })
        assertEquals((1.32.pow(0.25) - 1.0) * 100.0, a.rendite, 1e-9)
        val r = a.rueckgang!!
        assertEquals(-50.0, r.tiefe, 1e-9)
        assertEquals(2000, r.hoch)
        assertEquals(2001, r.tief)
        assertEquals(2002, r.erholt)
        assertEquals(2, r.jahreBisErholt)
        // Half and half, only the common years 2001 to 2003; shares are normalised to a sum of 1
        val h = LangeReihen.assetMix(anlagen, mapOf(Anlage.AKTIEN_USA to 2.0, Anlage.ANLEIHEN to 2.0, Anlage.GOLD to 0.0))!!
        assertEquals(2001, h.von)
        assertEquals(2003, h.bis)
        assertEquals(-0.25, h.renditen[0], 1e-12)
        assertEquals(0.55, h.renditen[1], 1e-12)
        assertEquals(0.10, h.renditen[2], 1e-12)
        // Missing asset, no shares
        assertNull(LangeReihen.assetMix(anlagen, mapOf(Anlage.GOLD to 1.0)))
        assertNull(LangeReihen.assetMix(anlagen, emptyMap()))
    }

    @Test fun mixTakesLastRunWithoutGap() {
        val anlagen = mapOf(Anlage.AKTIEN_USA to yearsOf(1990, 0.5, null, 0.1, 0.2, null))
        val e = LangeReihen.assetMix(anlagen, mapOf(Anlage.AKTIEN_USA to 1.0))!!
        assertEquals(1992, e.von)
        assertEquals(1993, e.bis)
        assertNull(e.rueckgang)
    }

    @Test fun drawdownWithoutRecovery() {
        val r = LangeReihen.declineOf(doubleArrayOf(1.0, 2.0, 1.5, 1.0, 1.9), 1950)!!
        assertEquals(-50.0, r.tiefe, 1e-9)
        assertEquals(1950, r.hoch)
        assertEquals(1952, r.tief)
        assertNull(r.erholt)
        assertNull(r.jahreBisErholt)
        assertNull(LangeReihen.declineOf(doubleArrayOf(1.0, 1.0, 2.0), 1950))
    }

    @Test fun holdingPeriodDistribution() {
        // Annual returns +100 %, -50 %, +100 %, -50 %, +300 %
        val verlauf = doubleArrayOf(1.0, 2.0, 1.0, 2.0, 1.0, 4.0)
        val eins = LangeReihen.holdingPeriodStats(verlauf, 1)!!
        assertEquals(5, eins.faelle)
        assertEquals(-50.0, eins.min, 1e-9)
        assertEquals(-50.0, eins.q1, 1e-9)
        assertEquals(100.0, eins.median, 1e-9)
        assertEquals(100.0, eins.q3, 1e-9)
        assertEquals(300.0, eins.max, 1e-9)
        assertEquals(0.4, eins.verlust, 1e-12)
        // Two years: 0 %, 0 %, 0 %, +100 % in total
        val zwei = LangeReihen.holdingPeriodStats(verlauf, 2)!!
        assertEquals(4, zwei.faelle)
        assertEquals(0.0, zwei.min, 1e-9)
        assertEquals(0.0, zwei.median, 1e-9)
        assertEquals((2.0.pow(0.5) - 1.0) * 100.0, zwei.max, 1e-9)
        assertEquals((2.0.pow(0.5) - 1.0) * 100.0 * 0.25, zwei.q3, 1e-9)
        assertEquals(0.0, zwei.verlust, 0.0)
        assertEquals(1, LangeReihen.holdingPeriodStats(verlauf, 5)!!.faelle)
        assertNull(LangeReihen.holdingPeriodStats(verlauf, 6))
        assertNull(LangeReihen.holdingPeriodStats(verlauf, 0))
    }

    @Test fun assetsFromTheFiles() {
        val a = LangeReihen.assetClassYears(jst, datei)
        assertEquals(Anlage.entries.toSet() - Anlage.AKTIEN_KLEIN_WERT, a.keys)
        // US stocks only: the same return as the country history over the same years
        val usa = LangeReihen.assetMix(a, mapOf(Anlage.AKTIEN_USA to 1.0))!!
        assertEquals(2020, usa.bis)
        assertTrue(usa.von <= 1872)
        val vergleich = HistorieJst.spreadOf(jst.laender.getValue("USA"), HistorieJst.Art.AKTIEN, usa.von, usa.bis)!!
        assertEquals(vergleich.rendite * 100.0, usa.rendite, 1e-9)
        assertEquals(usa.bis - usa.von + 1, vergleich.jahre)
        assertEquals(LangeReihen.HALTEDAUERN, usa.haltedauern.map { it.jahre })
        assertEquals(usa.renditen.size - 29, usa.haltedauern.last().faelle)
        val r = usa.rueckgang!!
        assertTrue(r.tiefe < -10.0 && r.hoch < r.tief && r.erholt!! > r.tief)
        // With gold the calculation starts in 1961 (December 1960 is the first December of the gold series)
        val gold = LangeReihen.assetMix(a, LangeReihen.VORGABEN.first { it.name == "VIER" }.sharesOf(Anlage.AKTIEN_USA))!!
        assertEquals(1961, gold.von)
        assertEquals(2020, gold.bis)
        assertEquals(31, gold.haltedauern.first { it.jahre == 30 }.faelle)
        // World without USA: mean of the other countries, too few in the first years
        val welt = a.getValue(Anlage.AKTIEN_WELT)
        val uebrige = jst.laender.values.filter { it.a3 != "USA" && it.reihen[HistorieJst.Art.AKTIEN] != null }
        val werte2000 = uebrige.mapNotNull { it.reihen.getValue(HistorieJst.Art.AKTIEN).getOrNull(2000 - it.von) }
        assertTrue(werte2000.size >= LangeReihen.MIN_LAENDER)
        assertEquals(werte2000.average(), welt.valueFor(2000)!!, 1e-12)
        // Without the monthly file only gold is missing
        assertEquals(Anlage.entries.toSet() - Anlage.GOLD - Anlage.ROHSTOFFE - Anlage.AKTIEN_KLEIN_WERT, LangeReihen.assetClassYears(jst, null).keys)
    }

    @Test fun presetsAreComplete() {
        assertEquals(8, LangeReihen.VORGABEN.size)
        for (v in LangeReihen.VORGABEN) {
            assertEquals(v.name, 100.0, v.prozent.values.sum(), 1e-9)
            assertEquals(1.0, v.sharesOf(Anlage.AKTIEN_WELT).values.sum(), 1e-12)
            // Small-cap value comes by fetch, without it only the rest is computed
            if (LangeReihen.Teil.KLEIN_WERT !in v.prozent) assertNotNull(v.name, LangeReihen.assetMix(LangeReihen.assetClassYears(jst, datei), v.sharesOf(Anlage.AKTIEN_WELT)))
        }
    }

    // ------------------------------------------------------------ Texts and list

    @Test fun textsInBothLanguages() {
        assertEquals(LangeSichtTexte.keyOf(true), LangeSichtTexte.keyOf(false))
        for (k in LangeSichtTexte.keyOf(true)) for (d in listOf(true, false)) {
            val t = LangeSichtTexte.text(d, k, listOf("1", "2", "3", "4"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{') || t.contains('?') || t.contains('–') || t.contains('—') || t.contains('…'))
        }
        for (a in Anlage.entries) assertTrue(a.name, "n." + a.name in LangeSichtTexte.keyOf(true))
        assertEquals("real pro Jahr, 1871 bis 2020", LangeSichtTexte.text(true, "kern", listOf("1871", "2020")))
        assertEquals("1929 to 1932, regained 1936 after 7 years", LangeSichtTexte.text(false, "rueckgang.erholt", listOf("1929", "1932", "1936", "7 years")))
        assertTrue(LangeSichtTexte.text(true, "hinweis", listOf("15")).startsWith("Rückrechnung, historisch und hypothetisch."))
        assertTrue(LangeSichtTexte.text(false, "hinweis", listOf("15")).startsWith("Back-calculation, historical and hypothetical."))
    }

    @Test fun factorToolIsListed() {
        val name = PortfolioTool.LANGSICHT.name
        assertEquals(1, WERKZEUG_GRUPPEN.count { g -> g.second.any { name in it.werkzeuge } })
        assertTrue(toolShapes(name).isNotEmpty())
        assertEquals("Börsengeschichte", De.ptTitle(name))
        assertEquals("Market history", En.ptTitle(name))
        for (s in listOf(De, En)) {
            assertTrue(s.ptSubtitle(name).isNotBlank())
            assertFalse(s.ptSubtitle(name).contains('?'))
        }
    }

    // ------------------------------------------------------------ All Weather and Golden Butterfly

    @Test fun allWeatherAndGoldenButterflyWeights() {
        val aw = LangeReihen.VORGABEN.first { it.name == "ALLWEATHER" }
        val gb = LangeReihen.VORGABEN.first { it.name == "GOLDEN" }
        for (v in listOf(aw, gb)) assertEquals(v.name, 1.0, v.sharesOf(Anlage.AKTIEN_USA).values.sum(), 1e-12)
        // 30 stocks, 40 long and 15 medium bonds (each half long and money market), 7.5 each of gold and commodities
        val a = aw.sharesOf(Anlage.AKTIEN_USA)
        assertEquals(0.30, a.getValue(Anlage.AKTIEN_USA), 1e-12)
        assertEquals(0.40 + 0.075, a.getValue(Anlage.ANLEIHEN), 1e-12)
        assertEquals(0.075, a.getValue(Anlage.GELDMARKT), 1e-12)
        assertEquals(0.075, a.getValue(Anlage.GOLD), 1e-12)
        assertEquals(0.075, a.getValue(Anlage.ROHSTOFFE), 1e-12)
        assertEquals(listOf("ROH", "MITTEL"), aw.naeherungen)
        // Golden Butterfly: five equal parts, short bonds as money market
        val g = gb.sharesOf(Anlage.AKTIEN_USA)
        assertEquals(setOf(Anlage.AKTIEN_USA, Anlage.AKTIEN_KLEIN_WERT, Anlage.ANLEIHEN, Anlage.GELDMARKT, Anlage.GOLD), g.keys)
        assertTrue(g.values.all { Math.abs(it - 0.2) < 1e-12 })
        assertEquals(listOf("KURZ", "KLEIN"), gb.naeherungen)
    }

    @Test fun commoditiesArePricePlusInterest() {
        val ab = m(2000, 1)
        val d = LangeReihen.Datei(
            "2026-01-01",
            mapOf(Reihe.ROHSTOFFE to Monatsreihe(ab, listOf(100.0, 110.0, 110.0)), Reihe.SCHATZWECHSEL to Monatsreihe(ab, listOf(2.0, 2.0, 2.0))),
            emptyMap(),
        )
        val r = LangeReihen.commoditiesWithInterest(d)!!
        val z = LangeReihen.monthlyBillReturn(2.0)
        assertEquals(ab, r.ab)
        assertEquals(1.0, r.werte[0]!!, 1e-12)
        assertEquals(1.0 + 0.10 + z, r.werte[1]!!, 1e-12)
        // Unchanged price: only the interest
        assertEquals((1.0 + 0.10 + z) * (1.0 + z), r.werte[2]!!, 1e-12)
        // Without an interest series no approximation
        assertNull(LangeReihen.commoditiesWithInterest(LangeReihen.Datei("2026-01-01", mapOf(Reihe.ROHSTOFFE to Monatsreihe(ab, listOf(1.0, 2.0))), emptyMap())))
    }

    @Test fun smallValueFromTheFrenchFile() {
        val csv = """
            The portfolios include utilities.

              Average Value Weighted Returns -- Monthly
            ,SMALL LoBM,ME1 BM2,SMALL HiBM,BIG LoBM,ME2 BM2,BIG HiBM
            192607,  1.0,  2.0,  3.0,  4.0,  5.0,  6.0

              Average Equal Weighted Returns -- Monthly
            ,SMALL LoBM,ME1 BM2,SMALL HiBM,BIG LoBM,ME2 BM2,BIG HiBM
            192607,  9.0,  9.0,  9.0,  9.0,  9.0,  9.0

              Average Value Weighted Returns -- Annual
            ,SMALL LoBM,ME1 BM2,SMALL HiBM,BIG LoBM,ME2 BM2,BIG HiBM
              1927,  30.9145,  26.1386,  34.9750,  44.3751,  23.2026,  33.5957
              1928,  39.5399,  40.8589,  41.4624,  45.9858,  31.1411,  33.5404
              1929, -45.1676, -32.4379, -99.99,  -19.0256,   0.0345,  -3.5265

              Average Equal Weighted Returns -- Annual
            ,SMALL LoBM,ME1 BM2,SMALL HiBM,BIG LoBM,ME2 BM2,BIG HiBM
              1927,  25.0,  27.0,  31.0,  38.0,  26.0,  41.0
        """.trimIndent()
        val j = LangeReihen.parseSmallValue(csv)
        assertEquals(listOf(1927, 1928), j.keys.toList())
        assertEquals(0.349750, j.getValue(1927), 1e-12)
        assertEquals(0.414624, j.getValue(1928), 1e-12)
        // Real: through the price change December against December
        val preise = Monatsreihe(m(1926, 12), List(12) { 10.0 } + 11.0)
        val real = LangeReihen.realSmallValue(mapOf(1927 to 0.21), preise)
        assertEquals(1.21 / 1.1 - 1.0, real.getValue(1927), 1e-12)
        assertTrue(LangeReihen.realSmallValue(mapOf(1927 to 0.21), Monatsreihe(m(1928, 1), listOf(1.0))).isEmpty())
    }

    @Test fun mixesWithCommoditiesAndSmallValue() {
        // Bundle: commodities present, small-cap value only with data
        val ohne = LangeReihen.assetClassYears(jst, datei)
        assertTrue(Anlage.ROHSTOFFE in ohne)
        assertFalse(Anlage.AKTIEN_KLEIN_WERT in ohne)
        val aw = LangeReihen.VORGABEN.first { it.name == "ALLWEATHER" }
        val e = LangeReihen.assetMix(ohne, aw.sharesOf(Anlage.AKTIEN_USA))!!
        // Start 1961 (first December of the gold series and December 1960 of the commodities), end with the country history
        assertEquals(1961, e.von)
        assertEquals(2020, e.bis)
        // With loaded data there is small-cap value from 1927, real
        val nominal = (1927..2025).associateWith { 0.10 }
        val mit = LangeReihen.assetClassYears(jst, datei, nominal)
        assertTrue(Anlage.AKTIEN_KLEIN_WERT in mit)
        assertEquals(1927, mit.getValue(Anlage.AKTIEN_KLEIN_WERT).von)
        val gb = LangeReihen.assetMix(mit, LangeReihen.VORGABEN.first { it.name == "GOLDEN" }.sharesOf(Anlage.AKTIEN_USA))!!
        assertEquals(1961, gb.von)
        assertEquals(2020, gb.bis)
        // Without the data Golden Butterfly does not compute
        assertNull(LangeReihen.assetMix(ohne, LangeReihen.VORGABEN.first { it.name == "GOLDEN" }.sharesOf(Anlage.AKTIEN_USA)))
    }
}
