package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.FinderRueckblickMessung.Monat
import app.tryfolio.engine.FinderRueckblickMessung.Stichtag
import app.tryfolio.engine.FinderRueckblickMessung.Wert
import app.tryfolio.i18n.FinderRisikoTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.sqrt

// Version 0.80: crises, volatility and diversification in the stock finder review, computed with artificial series.
class Fassung080FinderRisikoTest {

    private fun t(d: String) = LocalDate.parse(d).toEpochDay()

    private fun dayOf(i: Int) = LocalDate.of(2012, 1, 31).plusMonths(i.toLong()).let { it.withDayOfMonth(it.lengthOfMonth()) }.toEpochDay()

    // Months from the returns per series, reference dates at the month ends from January 2012.
    private fun monthsOf(top: List<Double>, msci: List<Double>, spx: List<Double>, umschlag: Double = 0.2): List<Monat> =
        top.indices.map { Monat(dayOf(it), top[it], top[it], msci[it], spx[it], 0.0, umschlag) }

    private fun seriesOf(vararg v: Double): List<Pair<Long, Double>> = v.mapIndexed { i, x -> dayOf(i) to x }

    // ------------------------------------------------------------ Slumps

    @Test fun crashesAreDetected() {
        // First slump of 18 % or more from the high of 120, return only at 121, second slump open until the end
        val r = seriesOf(100.0, 110.0, 120.0, 105.0, 98.0, 102.0, 119.0, 121.0, 130.0, 125.0, 100.0, 110.0)
        val f = FinderRisiko.marketDrawdowns(r)
        assertEquals(2, f.size)
        assertEquals(Triple(dayOf(2), dayOf(4), dayOf(7)), Triple(f[0].hoch, f[0].tief, f[0].erholt))
        assertEquals(Triple(dayOf(8), dayOf(10), null), Triple(f[1].hoch, f[1].tief, f[1].erholt))
    }

    @Test fun smallerDeclinesDoNotCount() {
        // 14.9 % from the high is not enough, 15.1 % is
        assertTrue(FinderRisiko.marketDrawdowns(seriesOf(100.0, 90.0, 85.1, 95.0, 101.0)).isEmpty())
        assertEquals(1, FinderRisiko.marketDrawdowns(seriesOf(100.0, 90.0, 84.9, 95.0, 101.0)).size)
        assertTrue(FinderRisiko.marketDrawdowns(seriesOf(100.0)).isEmpty())
    }

    @Test fun interimHighDoesNotEndCrash() {
        // Recovery to 110 is below the high of 120, then lower: one slump with the low 80
        val f = FinderRisiko.marketDrawdowns(seriesOf(100.0, 120.0, 95.0, 110.0, 80.0, 125.0))
        assertEquals(1, f.size)
        assertEquals(dayOf(4), f[0].tief)
        assertEquals(dayOf(5), f[0].erholt)
    }

    @Test fun phaseLossAndRecovery() {
        val l = doubleArrayOf(1.0, 1.2, 1.0, 0.9, 1.1, 1.25)
        val p = FinderRisiko.phase(l, 0, 4)
        assertEquals(0.25, p.verlust, 1e-9)
        assertEquals(2, p.erholung)
        // Never reached again
        assertNull(FinderRisiko.phase(doubleArrayOf(1.0, 1.2, 0.9, 1.0), 0, 3).erholung)
        // Without a decline no loss
        val s = FinderRisiko.phase(doubleArrayOf(1.0, 1.1, 1.2), 0, 2)
        assertEquals(0.0, s.verlust, 0.0)
        assertEquals(0, s.erholung)
    }

    @Test fun crisesWithMonthEnds() {
        val spx = listOf(0.1, 0.1, -0.1, -0.1, -0.1, 0.2, 0.2, 0.2, 0.05, 0.05, 0.05, 0.05)
        val top = listOf(0.1, 0.1, -0.05, -0.05, -0.05, 0.1, 0.1, 0.1, 0.05, 0.05, 0.05, 0.05)
        val msci = List(12) { 0.01 }
        val k = FinderRisiko.crisisPeriods(monthsOf(top, msci, spx))
        assertEquals(1, k.size)
        val x = k[0]
        assertEquals(1.0 - 1.1 * 1.1 * 0.9 * 0.9 * 0.9 / (1.1 * 1.1), x.spx!!.verlust, 1e-9)
        assertEquals(2, x.spx!!.erholung)
        assertEquals(1.0 - (1.0 - 0.05).pow(3), x.top20.verlust, 1e-9)
        assertEquals(2, x.top20.erholung)
        // The MSCI World rises throughout
        assertEquals(0.0, x.msci!!.verlust, 0.0)
        assertEquals(0, x.msci!!.erholung)
        assertEquals(FinderRueckblick.dateOf(dayOf(2)), x.hoch)
        assertEquals(FinderRueckblick.dateOf(dayOf(5)), x.tief)
    }

    @Test fun crisesFromDailyPrices() {
        // High and low come from the daily prices, points after the last month do not count
        val m = monthsOf(List(12) { 0.0 }, List(12) { 0.0 }, listOf(0.0, 0.0, 0.1, -0.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))
        val tag = listOf(
            t("2012-01-31") to 100.0, t("2012-03-15") to 120.0, t("2012-05-10") to 95.0, t("2012-08-01") to 125.0,
            t("2030-01-01") to 10.0,
        )
        val k = FinderRisiko.crisisPeriods(m, tag)
        assertEquals(1, k.size)
        assertEquals("2012-03-15", k[0].hoch)
        assertEquals("2012-05-10", k[0].tief)
        // Without a slump (flat series) no crisis
        assertTrue(FinderRisiko.crisisPeriods(monthsOf(List(12) { 0.0 }, List(12) { 0.0 }, List(12) { 0.01 })).isEmpty())
    }

    // ------------------------------------------------------------ Direction

    @Test fun downsideAndUpsideShare() {
        val spx = List(12) { if (it % 2 == 0) -0.02 else 0.04 }
        val top = List(12) { if (it % 2 == 0) -0.03 else 0.05 }
        val msci = List(12) { if (it % 2 == 0) -0.01 else 0.03 }
        val r = FinderRisiko.directionOf(monthsOf(top, msci, spx))!!
        assertEquals(6, r.monateAb)
        assertEquals(6, r.monateAuf)
        assertEquals(-0.03, r.top20.ab, 1e-12)
        assertEquals(0.04, r.spx.auf, 1e-12)
        assertEquals(1.5, r.downCaptureRatio(r.top20)!!, 1e-9)
        assertEquals(0.5, r.downCaptureRatio(r.msci)!!, 1e-9)
        assertEquals(1.25, r.upCaptureRatio(r.top20)!!, 1e-9)
        assertEquals(0.75, r.upCaptureRatio(r.msci)!!, 1e-9)
        assertEquals(1.0, r.downCaptureRatio(r.spx)!!, 1e-9)
        // Too short or without falling months
        assertNull(FinderRisiko.directionOf(monthsOf(top.take(6), msci.take(6), spx.take(6))))
        assertNull(FinderRisiko.directionOf(monthsOf(List(12) { 0.01 }, List(12) { 0.01 }, List(12) { 0.01 })))
    }

    // ------------------------------------------------------------ Volatility

    @Test fun volatilityAndDrawdown() {
        val r = List(12) { if (it % 2 == 0) 0.1 else -0.1 }
        val k = FinderRisiko.metricOf(r)
        assertEquals(sqrt(0.12 / 11) * sqrt(12.0), k.schwankung, 1e-9)
        // The levels fall by 1 % with every pair, the lowest is at the end, the high is 1.1
        assertEquals(1.0 - 0.99.pow(6) / 1.1, k.rueckgang, 1e-9)
        assertEquals(0.99.pow(6) - 1.0, k.schlecht12, 1e-9)
        assertEquals(0.99.pow(6) - 1.0, k.rendite, 1e-9)
        assertEquals(k.rendite / k.schwankung, k.jeSchwankung, 1e-9)
        // Steady rise: no volatility, no drawdown
        val s = FinderRisiko.metricOf(List(12) { 0.01 })
        assertEquals(0.0, s.schwankung, 1e-12)
        assertEquals(0.0, s.rueckgang, 0.0)
        assertEquals(1.01.pow(12) - 1.0, s.schlecht12, 1e-9)
        assertEquals(0.0, s.jeSchwankung, 0.0)
    }

    @Test fun worstTwelveMonthsInHistory() {
        // First window +10 %, second window (with the slump in the 13th month) -20 %
        val r = listOf(0.1) + List(11) { 0.0 } + listOf(-0.2)
        assertEquals(-0.2, FinderRisiko.metricOf(r).schlecht12, 1e-9)
        // Below twelve months there is no window
        assertEquals(0.0, FinderRisiko.metricOf(listOf(-0.5, 0.1)).schlecht12, 0.0)
        assertNull(FinderRisiko.fluctuationOf(monthsOf(List(11) { 0.0 }, List(11) { 0.0 }, List(11) { 0.0 })))
        assertEquals(12, FinderRisiko.fluctuationOf(monthsOf(List(12) { 0.0 }, List(12) { 0.0 }, List(12) { 0.0 }))!!.monate)
    }

    // ------------------------------------------------------------ Diversification

    private val gewichte = mapOf(Bereich.TREND to 1.0)

    // One reference date: the first 20 securities have many points, the others few. Per security (symbol, industry).
    private fun referenceDay(i: Int, top: List<Pair<String, String>>, rest: List<Pair<String, String>>): Stichtag {
        val werte = top.map { (s, b) -> Wert(s, mapOf(Bereich.TREND to 90.0), mapOf(1 to 0.01), branche = b) } +
            rest.map { (s, b) -> Wert(s, mapOf(Bereich.TREND to 10.0), mapOf(1 to 0.01), branche = b) }
        return Stichtag(dayOf(i), werte, mapOf(1 to 0.01), mapOf(1 to 0.01), werte.size)
    }

    private fun allSymbols(p: String, von: Int, bis: Int) = (von..bis).map { "$p$it" }

    private fun diversificationReferenceDates(): List<Stichtag> {
        val f = (1..5).map { "f$it" to "D" }
        // Reference date 1: s1..s20, 10 A, 5 B, 5 C
        val t1 = allSymbols("s", 1, 20).mapIndexed { i, s -> s to (if (i < 10) "A" else if (i < 15) "B" else "C") }
        // Reference date 2: s6..s20 and n1..n5 (5 new), 12 A, 8 B
        val t2 = (allSymbols("s", 6, 20) + allSymbols("n", 1, 5)).mapIndexed { i, s -> s to (if (i < 12) "A" else "B") }
        // Reference date 3: s11..s20 and m1..m10 (10 new), 10 B, 5 A, 5 C
        val t3 = (allSymbols("s", 11, 20) + allSymbols("m", 1, 10)).mapIndexed { i, s -> s to (if (i < 10) "B" else if (i < 15) "A" else "C") }
        return listOf(referenceDay(0, t1, f), referenceDay(1, t2, f), referenceDay(2, t3, f))
    }

    @Test fun industryShareAndSwapping() {
        val st = diversificationReferenceDates()
        val m = FinderRueckblickMessung.monthsOf(st, gewichte)
        assertEquals(3, m.size)
        val s = FinderRisiko.dispersionOf(st, gewichte, m)!!
        assertEquals(3, s.stichtage)
        assertEquals((3 + 2 + 3) / 3.0, s.branchen, 1e-9)
        assertEquals((0.5 + 0.6 + 0.5) / 3, s.anteil, 1e-9)
        assertEquals(0.6, s.anteilMax, 1e-9)
        assertEquals("A", s.vorn)
        assertEquals(2.0 / 3, s.vornAnteil, 1e-9)
        // All rated securities (with the five securities of industry D)
        assertEquals((4 + 3 + 4) / 3.0, s.spxBranchen, 1e-9)
        assertEquals((0.4 + 0.48 + 0.4) / 3, s.spxAnteil, 1e-9)
        assertEquals(0.48, s.spxAnteilMax, 1e-9)
        assertEquals("A", s.spxVorn)
        // Turnover without the first month: 5 of 20 and 10 of 20 new
        assertEquals((0.25 + 0.5) / 2, s.austausch, 1e-9)
        assertEquals(1.0, s.bekannt, 1e-9)
    }

    @Test fun unknownIndustriesDoNotCount() {
        assertFalse(FinderRisiko.knownFor(""))
        assertFalse(FinderRisiko.knownFor("?ABC"))
        assertTrue(FinderRisiko.knownFor("SOFTWARE"))
        // Only four securities with an industry: the reference date does not count, without others there is no diversification
        val top = allSymbols("s", 1, 20).mapIndexed { i, s -> s to (if (i < 4) "A" else "?$s") }
        val st = listOf(referenceDay(0, top, emptyList()))
        assertNull(FinderRisiko.dispersionOf(st, gewichte, FinderRueckblickMessung.monthsOf(st, gewichte)))
        // With five known ones it does, and the share of the known ones is in the file
        val top5 = allSymbols("s", 1, 20).mapIndexed { i, s -> s to (if (i < 5) "A" else "?$s") }
        val st5 = listOf(referenceDay(0, top5, emptyList()))
        val s = FinderRisiko.dispersionOf(st5, gewichte, FinderRueckblickMessung.monthsOf(st5, gewichte))!!
        assertEquals(0.25, s.bekannt, 1e-9)
        assertEquals(1.0, s.branchen, 1e-9)
        assertEquals(1.0, s.anteil, 1e-9)
    }

    // ------------------------------------------------------------ File

    @Test fun calculationNeeds12Months() {
        val kurz = monthsOf(List(11) { 0.0 }, List(11) { 0.0 }, List(11) { 0.0 })
        assertNull(FinderRisiko.calculate(emptyList(), gewichte, kurz))
        val lang = monthsOf(List(12) { 0.01 }, List(12) { 0.01 }, List(12) { if (it % 2 == 0) -0.02 else 0.04 })
        val b = FinderRisiko.calculate(emptyList(), gewichte, lang)!!
        assertNotNull(b.schwankung)
        assertNotNull(b.richtung)
        // Without reference dates no diversification
        assertNull(b.streuung)
        assertFalse(b.leer)
    }

    @Test fun parserForOldAndNewFiles() {
        // Older file without a block
        val alt = FinderRueckblickMessung.readFrom("""{"stand":"2026-01-01","von":"2012-01-31","bis":"2025-01-31","stichtage":3}""")!!
        assertNull(alt.risiko)
        assertEquals(3, alt.stichtage)
        // A block with missing fields gets defaults
        val teil = FinderRueckblickMessung.readFrom("""{"stichtage":3,"risiko":{"krisen":[{"hoch":"2020-02-19"}]}}""")!!
        assertEquals(1, teil.risiko!!.krisen.size)
        assertEquals("2020-02-19", teil.risiko!!.krisen[0].hoch)
        assertEquals(0.0, teil.risiko!!.krisen[0].top20.verlust, 0.0)
        assertNull(teil.risiko!!.krisen[0].top20.erholung)
        assertNull(teil.risiko!!.schwankung)
        // Unknown fields do not interfere, writing and reading gives the same
        val spx = List(12) { if (it % 2 == 0) -0.02 else 0.04 }
        val block = FinderRisiko.calculate(emptyList(), gewichte, monthsOf(List(12) { 0.01 }, List(12) { 0.01 }, spx))!!
        val neu = FinderRueckblickMessung.Datei(stand = "2026-11-14", stichtage = 12, risiko = block)
        val zurueck = FinderRueckblickMessung.readFrom(FinderRueckblickMessung.writeOut(neu))!!
        assertEquals(block, zurueck.risiko)
        // A file without risk writes null and remains readable
        assertNull(FinderRueckblickMessung.readFrom(FinderRueckblickMessung.writeOut(FinderRueckblickMessung.Datei(stichtage = 5)))!!.risiko)
    }

    @Test fun bundledFileStaysReadable() {
        val datei = listOf("src/main/assets/indikatoren/finder_rueckblick.json", "../app/src/main/assets/indikatoren/finder_rueckblick.json")
            .map { java.io.File(it) }.first { it.exists() }
        val d = FinderRueckblickMessung.readFrom(datei.readText(Charsets.UTF_8))!!
        assertTrue(d.stichtage > 0)
        // If the file has the block, the values are consistent
        d.risiko?.let { r ->
            // The values of the indices are not in the file, the app computes them from the price series
            r.krisen.forEach { k -> assertTrue(k.hoch < k.tief); assertTrue(k.top20.verlust > 0); assertNull(k.spx); assertNull(k.msci) }
            r.schwankung?.let { s -> assertTrue(s.spx.schwankung > 0 && s.top20.schwankung > 0) }
            r.streuung?.let { s -> assertTrue(s.branchen >= 1 && s.anteil in 0.0..1.0 && s.austausch in 0.0..1.0) }
        }
    }

    // ------------------------------------------------------------ Texts

    @Test fun textsInBothLanguages() {
        assertEquals(FinderRisikoTexte.keyOf(true), FinderRisikoTexte.keyOf(false))
        for (k in FinderRisikoTexte.keyOf(true)) for (d in listOf(true, false)) {
            val text = FinderRisikoTexte.text(d, k, listOf("1", "2", "3", "4"))
            assertTrue(k, text.isNotBlank())
            assertFalse(k, text.contains("{"))
            listOf("—", "–", "…", ";", "▲", "▼").forEach { assertFalse("$k: $it", text.contains(it)) }
        }
    }
}
