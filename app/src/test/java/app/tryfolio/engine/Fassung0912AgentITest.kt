package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Versionsstaende.Stand
import app.tryfolio.i18n.Krisen0912Texte
import app.tryfolio.i18n.Versionen0912Texte
import app.tryfolio.market.VersionsSpeicher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

// Agent I (09.12.2026): version states (no. 31) and substitute via the sector in the crash test.
class Fassung0912AgentITest {

    private fun f(wert: Double) = String.format(java.util.Locale.GERMANY, "%.2f", wert)

    // ---------------------------------------------------------------- version states

    @Test fun oneSnapshotPerDayAndLimit() {
        var l = emptyList<Stand>()
        l = Versionsstaende.capture(l, 100, 1.0)
        l = Versionsstaende.capture(l, 100, 2.0)
        assertEquals(1, l.size)
        assertEquals(2.0, l[0].wert, 0.0)
        l = Versionsstaende.capture(l, 100 + 401, 3.0)
        assertEquals(listOf(501L), l.map { it.tag })
        assertEquals(l, Versionsstaende.capture(l, 501, Double.NaN))
    }

    @Test fun reviewTakesClosestToThirtyDays() {
        val l = listOf(Stand(100, 1.0), Stand(110, 1.5), Stand(128, 1.9), Stand(139, 2.0))
        val r = Versionsstaende.lookBack(l, 140)
        // 140-110 = 30 days
        assertEquals(110L, r?.tag)
        // too recent and too old states do not count
        assertNull(Versionsstaende.lookBack(listOf(Stand(139, 2.0), Stand(50, 1.0)), 140))
    }

    @Test fun lookbackLineNamesRealGapAndSkipsEqualValue() {
        val l = listOf(Stand(113, 1.92))
        val r = Versionsstaende.lookbackLine(l, 140, 1.98, ::f)
        assertEquals(27L, r?.tage)
        assertEquals("1,92", r?.text)
        assertNull(Versionsstaende.lookbackLine(l, 140, 1.921, ::f))
        assertNull(Versionsstaende.lookbackLine(emptyList(), 140, 1.98, ::f))
    }

    @Test fun revisionShowsPreviousDifferingValue() {
        val l = listOf(Stand(10, 2.1), Stand(20, 2.1), Stand(30, 1.8))
        val r = Versionsstaende.revisionPercent(l, 31, ::f)
        assertEquals("2,10", r?.von)
        assertEquals("1,80", r?.auf)
        assertNull(Versionsstaende.revisionPercent(listOf(Stand(10, 2.1), Stand(20, 2.1)), 31, ::f))
        // Only a rounding difference: no revision
        assertNull(Versionsstaende.revisionPercent(listOf(Stand(10, 2.101), Stand(20, 2.102)), 31, ::f))
    }

    @Test fun macroKeyCarriesThePeriod() {
        assertTrue(Versionsstaende.macroOf("fred", "GDPC1", "2026-07") != Versionsstaende.macroOf("fred", "GDPC1", "2026-10"))
    }

    @Test fun encodeAndDecodeRoundTrip() {
        val m = mapOf("a:b" to listOf(Stand(1, 1.5), Stand(2, -3.25)), "x" to listOf(Stand(9, 0.0)))
        val z = Versionsstaende.decodeText(Versionsstaende.encodeText(m))
        assertEquals(m.keys, z.keys)
        assertEquals(listOf(1L, 2L), z.getValue("a:b").map { it.tag })
        assertEquals(-3.25, z.getValue("a:b")[1].wert, 0.0)
        // broken lines are skipped
        assertEquals(1, Versionsstaende.decodeText("kaputt\nk\t1:2.0,xx,3:\n").size)
    }

    @Test fun limitingEvictsOldKeysFirst() {
        val m = (0 until Versionsstaende.MAX_SCHLUESSEL + 50).associate { "k$it" to listOf(Stand(1000L + it, 1.0)) }
        val b = Versionsstaende.clampValue(m, 1100)
        assertEquals(Versionsstaende.MAX_SCHLUESSEL, b.size)
        assertFalse("k0" in b)
        assertTrue("k${Versionsstaende.MAX_SCHLUESSEL + 49}" in b)
        // too old states drop out individually
        assertTrue(Versionsstaende.clampValue(mapOf("alt" to listOf(Stand(1, 1.0))), 1000).isEmpty())
    }

    @Test fun storeSurvivesRestartAndWritesOnlyOnChange() {
        val dir = java.nio.file.Files.createTempDirectory("vs0912").toFile()
        try {
            val datei = File(dir, "versionen.bin")
            val s = VersionsSpeicher(datei)
            assertTrue(s.capture("pm:x", 500, 0.42))
            assertFalse(s.capture("pm:x", 500, 0.42))
            assertTrue(s.capture("pm:x", 520, 0.45))
            val neu = VersionsSpeicher(datei)
            assertEquals(listOf(500L, 520L), neu.cumulativeLevels("pm:x").map { it.tag })
            assertEquals(0.42, neu.cumulativeLevels("pm:x")[0].wert, 0.0)
            // without a file it stays in memory
            val mem = VersionsSpeicher(null)
            assertTrue(mem.capture("k", 1, 1.0))
            assertEquals(1, mem.cumulativeLevels("k").size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun versionTextsMatchBothLanguages() {
        assertEquals(Versionen0912Texte.keyOf(true), Versionen0912Texte.keyOf(false))
        assertEquals("vor 1 Tag 5", Versionen0912Texte.text(true, "vor.eins", "5"))
        assertEquals("vor 27 Tagen 5", Versionen0912Texte.text(true, "vor.tage", "27", "5"))
        assertEquals("27 days ago 5", Versionen0912Texte.text(false, "vor.tage", "27", "5"))
        assertEquals("revidiert von 2,1 % auf 1,8 %", Versionen0912Texte.text(true, "revidiert", "2,1 %", "1,8 %"))
    }

    // ---------------------------------------------------------------- crisis substitute

    private fun ms(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atTime(23, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    // Series with a fixed value at the start (a) and end (b) of the window, daily in between, from start to end
    private fun seriesOf(start: Long, ende: Long, von: Double, bis: Double): List<Candle> {
        val tag = 86_400_000L
        val n = ((ende - start) / tag).toInt()
        return (0..n).map { i -> val c = von + (bis - von) * i / n; Candle(start + i * tag, c, c, c, c) }
    }

    private val covid = PortfolioTools.CRASHES.first { it.key == "COVID" }
    private val dotcom = PortfolioTools.CRASHES.first { it.key == "DOTCOM" }

    @Test fun sectorAssignment() {
        assertEquals("XLK", KrisenErsatz.sectorEtfFor("Technology"))
        assertEquals("XLF", KrisenErsatz.sectorEtfFor(" Financial Services "))
        assertEquals("XLY", KrisenErsatz.sectorEtfFor("Consumer Cyclical"))
        assertNull(KrisenErsatz.sectorEtfFor(""))
        assertNull(KrisenErsatz.sectorEtfFor(null))
        assertNull(KrisenErsatz.sectorEtfFor("Unbekannt"))
    }

    @Test fun ownPriceBeatsIndustryAndBeta() {
        val eigen = seriesOf(ms(2020, 1, 1), ms(2020, 6, 1), 100.0, 60.0)
        val etf = seriesOf(ms(1999, 1, 1), ms(2025, 1, 1), 100.0, 50.0)
        val b = KrisenErsatz.reviewMove("AAA", covid, mapOf("AAA" to eigen, "XLK" to etf), emptyMap(), "XLK", -0.3, 1.0)
        assertEquals(KrisenErsatz.Art.EIGEN, b.art)
    }

    @Test fun unlistedStockGetsSectorEtf() {
        val spaet = seriesOf(ms(2021, 1, 1), ms(2025, 1, 1), 10.0, 20.0)
        val etf = seriesOf(ms(1999, 1, 1), ms(2025, 1, 1), 100.0, 200.0)
        val b = KrisenErsatz.reviewMove("NEU", covid, mapOf("NEU" to spaet, "XLK" to etf), emptyMap(), "XLK", -0.3, 1.0)
        assertEquals(KrisenErsatz.Art.BRANCHE, b.art)
        assertEquals("XLK", b.ersatz)
        assertNotNull(PortfolioTools.windowReturn(etf, covid.from, covid.to))
        assertEquals(PortfolioTools.windowReturn(etf, covid.from, covid.to)!!, b.bewegung, 1e-12)
    }

    @Test fun industryFallsBackToBetaWithoutCoverage() {
        // The sector ETF only starts in 2015: it does not cover the dot-com crisis
        val etf = seriesOf(ms(2015, 10, 8), ms(2025, 1, 1), 100.0, 200.0)
        val b = KrisenErsatz.reviewMove("NEU", dotcom, mapOf("XLRE" to etf), emptyMap(), "XLRE", -0.5, 2.0)
        assertEquals(KrisenErsatz.Art.BETA, b.art)
        // Beta 2 on minus 50 percent: 0.5 to the power of 2 minus 1
        assertEquals(-0.75, b.bewegung, 1e-9)
        // likewise without assignment
        assertEquals(KrisenErsatz.Art.BETA, KrisenErsatz.reviewMove("NEU", dotcom, emptyMap(), emptyMap(), null, -0.5, 1.0).art)
    }

    @Test fun proxyEtfIsNeverTheStockItself() {
        val etf = seriesOf(ms(2021, 1, 1), ms(2025, 1, 1), 10.0, 20.0)
        val b = KrisenErsatz.reviewMove("XLK", covid, mapOf("XLK" to etf), emptyMap(), "XLK", -0.3, 1.0)
        assertEquals(KrisenErsatz.Art.BETA, b.art)
    }

    @Test fun hasGapDetectsGapsInACrisis() {
        val voll = seriesOf(ms(1999, 1, 1), ms(2026, 1, 1), 1.0, 2.0)
        assertFalse(KrisenErsatz.hasHistoryGap("A", mapOf("A" to voll), emptyMap()))
        assertTrue(KrisenErsatz.hasHistoryGap("B", mapOf("B" to seriesOf(ms(2021, 1, 1), ms(2026, 1, 1), 1.0, 2.0)), emptyMap()))
        // The early series covers the old crises, the daily series the new ones
        assertFalse(KrisenErsatz.hasHistoryGap("C", mapOf("C" to seriesOf(ms(2016, 1, 1), ms(2026, 1, 1), 1.0, 2.0)), mapOf("C" to seriesOf(ms(1999, 1, 1), ms(2017, 1, 1), 1.0, 2.0))))
    }

    @Test fun crisisTextsMatchBothLanguages() {
        assertEquals(Krisen0912Texte.keyOf(true), Krisen0912Texte.keyOf(false))
        val t = Krisen0912Texte.text(true, "est.kopf", "3", "10")
        assertEquals("3 von 10 Werten gab es damals noch nicht.", t)
    }

    @Test fun sectorEtfSetHasNoDuplicates() {
        assertEquals(11, KrisenErsatz.ETFS.size)
    }
}
