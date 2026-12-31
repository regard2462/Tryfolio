package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

// Recording of the intraday candles: saving, cleanup and merging. All prices are invented, no network.
class Fassung0712IntradayspurTest {
    private val TAG = 86_400_000L
    private val MIN = 60_000L
    private val ZWEI = 2 * MIN
    private lateinit var dir: File

    // Today is day 20_800 since 1970, 20:00 UTC
    private val heute = 20_800L
    private val jetzt = heute * TAG + 20 * 3_600_000L

    // Candle of a day at h:m UTC
    private fun k(tag: Long, h: Int, m: Int, c: Double) = Candle(tag * TAG + h * 3_600_000L + m * MIN, c, c + 0.5, c - 0.5, c, 100.0)
    // Candles from 14:30 to 14:30 + n * 2 minutes, price rises by 0.1 per candle
    private fun dayOf(tag: Long, n: Int, start: Double = 100.0) = (0 until n).map { k(tag, 14, 30, start + it * 0.1).let { c -> c.copy(t = c.t + it * ZWEI) } }

    @Before fun beforeState() {
        dir = Files.createTempDirectory("intraspur").toFile()
        Intradayspur.setUp(dir)
        Kursspur.erlaubt = { it in setOf("ABC", "XYZ.DE") }
        Intradayspur.maxDateien = Intradayspur.MAX_DATEIEN
        Intradayspur.schreibungen = 0
        Intradayspur.schreibPause = 0L
    }

    @After fun afterState() {
        Kursspur.erlaubt = { false }
        Intradayspur.setUp(null)
        Intradayspur.schreibPause = Intradayspur.SCHREIB_PAUSE_MS
        dir.deleteRecursively()
    }

    // ------------------------------------------------------------ Merging

    @Test fun onlyFinishedCandlesWithPositivePrice() {
        val neu = listOf(k(heute, 14, 30, 10.0), k(heute, 14, 32, 0.0), k(heute, 14, 34, Double.NaN), k(heute, 19, 58, 11.0), k(heute, 19, 59, 12.0))
        val r = Intradayspur.joinTogether(emptyList(), neu, ZWEI, jetzt - 30_000L)
        // The candle 19:58 only ends at 20:00, i.e. after now - 30 s: still running
        assertEquals(listOf(k(heute, 14, 30, 10.0).t), r.map { it.t })
    }

    @Test fun newCandleOverwritesOldAtSameTime() {
        val alt = Intradayspur.joinTogether(emptyList(), dayOf(heute - 1, 5), ZWEI, jetzt)
        val neu = listOf(alt[2].copy(close = alt[2].close + 0.02))
        val r = Intradayspur.joinTogether(alt, neu, ZWEI, jetzt)
        assertEquals(5, r.size)
        assertEquals(alt[2].close + 0.02, r[2].close, 1e-9)
    }

    @Test fun atMostTenTradingDaysAndGapsRemain() {
        var r = emptyList<Candle>()
        for (t in 1L..14L) r = Intradayspur.joinTogether(r, dayOf(heute - 20 + t, 3), ZWEI, jetzt)
        val tage = r.map { it.t / TAG }.distinct()
        assertEquals(10, tage.size)
        assertEquals(heute - 20 + 14, tage.last())
        assertEquals(30, r.size)
    }

    @Test fun atMostMaxCandles() {
        val viele = (0 until 100).map { k(heute - 1, 8, 0, 50.0).let { c -> c.copy(t = c.t + it * ZWEI) } }
        val r = Intradayspur.joinTogether(emptyList(), viele, ZWEI, jetzt, maxKerzen = 40)
        assertEquals(40, r.size)
        assertEquals(viele.last().t, r.last().t)
    }

    @Test fun splitDiscardsTheOldSeries() {
        val alt = dayOf(heute - 2, 6, 200.0)
        val neu = dayOf(heute - 2, 6, 100.0).drop(3) + dayOf(heute - 1, 4, 100.0)
        val r = Intradayspur.joinTogether(alt, neu, ZWEI, jetzt)
        assertEquals(neu.map { it.t }, r.map { it.t })
    }

    @Test fun oldSeriesStaysOnSmallJumpWithoutOverlap() {
        val alt = dayOf(heute - 3, 4, 100.0)
        val r = Intradayspur.joinTogether(alt, dayOf(heute - 1, 4, 101.0), ZWEI, jetzt)
        assertEquals(8, r.size)
        val gross = Intradayspur.joinTogether(alt, dayOf(heute - 1, 4, 50.0), ZWEI, jetzt)
        assertEquals(4, gross.size)
    }

    // ------------------------------------------------------------ Filling gaps

    @Test fun tradingDayGapFilledWithStoredCandles() {
        val voll = dayOf(heute - 1, 30)
        val frisch = voll.filterIndexed { i, _ -> i !in 10..14 }
        val r = Intradayspur.mergeByPriority(frisch, voll, ZWEI)
        assertEquals(voll.map { it.t }, r.map { it.t })
        assertEquals(voll[12].close, r[12].close, 0.0)
    }

    @Test fun nothingIsInventedWhenArchiveLacksTheGap() {
        val voll = dayOf(heute - 1, 30)
        val frisch = voll.filterIndexed { i, _ -> i !in 10..14 }
        val archiv = voll.filterIndexed { i, _ -> i !in 10..14 }
        assertSame(frisch, Intradayspur.mergeByPriority(frisch, archiv, ZWEI))
    }

    @Test fun edgeCandlesAreNeverAdded() {
        val voll = dayOf(heute - 1, 30)
        val frisch = voll.subList(5, 25)
        val r = Intradayspur.mergeByPriority(frisch, voll, ZWEI)
        assertSame(frisch, r)
    }

    @Test fun nightsAndWeekendsAreNotFilled() {
        // Fresh: day 1 up to 14:40 and day 2 from 14:30; the archive contains candles in the middle of the night (same grid)
        val t1 = dayOf(heute - 2, 6)
        val t2 = dayOf(heute - 1, 6)
        val nacht = (1..5).map { k(heute - 2, 21, 30, 100.0).let { c -> c.copy(t = c.t + it * ZWEI) } }
        val r = Intradayspur.mergeByPriority(t1 + t2, t1 + nacht + t2, ZWEI)
        // The day today - 2 is present in the response, the night is not in a short gap
        assertEquals(12, r.size)
    }

    @Test fun wholeMissingDayBetweenFreshDaysIsFilled() {
        val t1 = dayOf(heute - 3, 6, 100.0)
        val t2 = dayOf(heute - 2, 6, 101.0)
        val t3 = dayOf(heute - 1, 6, 102.0)
        val r = Intradayspur.mergeByPriority(t1 + t3, t1 + t2 + t3, ZWEI)
        assertEquals(18, r.size)
        assertEquals(t2.map { it.t }, r.filter { it.t / TAG == heute - 2 }.map { it.t })
    }

    @Test fun offGridCandlesAreNotInserted() {
        val voll = dayOf(heute - 1, 20)
        val frisch = voll.filterIndexed { i, _ -> i != 8 }
        val schief = voll.map { if (it.t == voll[8].t) it.copy(t = it.t + 30_000L) else it }
        assertSame(frisch, Intradayspur.mergeByPriority(frisch, schief, ZWEI))
    }

    @Test fun differentScaleDoesNotFill() {
        val voll = dayOf(heute - 1, 20, 100.0)
        val frisch = voll.filterIndexed { i, _ -> i !in 8..9 }.map { it.copy(open = it.open / 2, high = it.high / 2, low = it.low / 2, close = it.close / 2) }
        assertSame(frisch, Intradayspur.mergeByPriority(frisch, voll, ZWEI))
    }

    // ------------------------------------------------------------ Fallback on missing response

    @Test fun fallbackOnlyForMultiDayRangesWhenFresh() {
        val archiv = (1L..6L).flatMap { dayOf(heute - 7 + it, 3) }
        assertTrue(Intradayspur.fallbackFor(archiv, "1d", jetzt).isEmpty())
        val fuenf = Intradayspur.fallbackFor(archiv, "5d", jetzt)
        assertEquals(5, fuenf.map { it.t / TAG }.distinct().size)
        assertEquals(archiv.last().t, fuenf.last().t)
        assertEquals(archiv.size, Intradayspur.fallbackFor(archiv, "1mo", jetzt).size)
        // Last candle more than three days ago: nothing
        assertTrue(Intradayspur.fallbackFor(archiv, "5d", jetzt + 5 * TAG).isEmpty())
        assertTrue(Intradayspur.fallbackFor(emptyList(), "5d", jetzt).isEmpty())
    }

    // ------------------------------------------------------------ Save, read, clean up

    @Test fun recordingWritesAndRereadsFromDisk() {
        val n = Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 10), "2m", null, jetzt)
        assertEquals(10, n)
        assertEquals(10, Intradayspur.seriesOf("ABC", "2m").size)
        // New start: read from the file
        Intradayspur.setUp(dir)
        val r = Intradayspur.seriesOf("ABC", "2m")
        assertEquals(10, r.size)
        assertEquals(dayOf(heute - 1, 10)[3].close, r[3].close, 1e-9)
        assertEquals(dayOf(heute - 1, 10)[3].volume, r[3].volume, 1e-9)
        // Unchanged response: no change, no writing
        val s = Intradayspur.schreibungen
        assertEquals(0, Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 10), "2m", null, jetzt))
        assertEquals(s, Intradayspur.schreibungen)
    }

    @Test fun otherStocksSourcesAndIntervalsNotRecorded() {
        assertEquals(0, Intradayspur.recordIntraday("FREMD", dayOf(heute - 1, 5), "2m", null, jetzt))
        assertEquals(0, Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 5), "1d", null, jetzt))
        assertEquals(0, Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 5), "2m", app.tryfolio.engine.Quellenrang.Q.EIGENE, jetzt))
        assertEquals(0, Intradayspur.recordIntraday("ABC", emptyList(), "2m", null, jetzt))
        assertFalse(Intradayspur.hasEntry("ABC", "2m"))
    }

    @Test fun ownSeriesPerInterval() {
        Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 5), "2m", null, jetzt)
        Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 3), "15m", null, jetzt)
        assertEquals(5, Intradayspur.seriesOf("ABC", "2m").size)
        assertEquals(3, Intradayspur.seriesOf("ABC", "15m").size)
    }

    @Test fun writePauseHoldsFromOneAndSavesLater() {
        Intradayspur.schreibPause = 10 * 60_000L
        Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 5), "2m", null, jetzt)
        val s = Intradayspur.schreibungen
        Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 8), "2m", null, jetzt + 60_000L)
        assertEquals(s, Intradayspur.schreibungen)
        assertEquals(8, Intradayspur.seriesOf("ABC", "2m").size)
        Intradayspur.backUp()
        assertEquals(s + 1, Intradayspur.schreibungen)
        Intradayspur.setUp(dir)
        assertEquals(8, Intradayspur.seriesOf("ABC", "2m").size)
    }

    @Test fun atMostMaxFilesOldestDropsOut() {
        Kursspur.erlaubt = { it in setOf("A", "B", "C") }
        Intradayspur.maxDateien = 2
        Intradayspur.recordIntraday("A", dayOf(heute - 1, 3), "2m", null, jetzt)
        File(dir, dir.listFiles()!!.first { it.name.startsWith("intra-") }.name).setLastModified(1_000_000L)
        Intradayspur.recordIntraday("B", dayOf(heute - 1, 3), "2m", null, jetzt)
        Intradayspur.recordIntraday("C", dayOf(heute - 1, 3), "2m", null, jetzt)
        assertEquals(2, dir.listFiles()!!.count { it.name.startsWith("intra-") })
        Intradayspur.setUp(dir)
        assertFalse(Intradayspur.hasEntry("A", "2m"))
        assertTrue(Intradayspur.hasEntry("B", "2m"))
        assertTrue(Intradayspur.hasEntry("C", "2m"))
    }

    @Test fun fillsSeriesGapsAndLeavesOtherSeries() {
        val voll = dayOf(heute - 1, 30)
        Intradayspur.recordIntraday("ABC", voll, "2m", null, jetzt)
        val frisch = Series(voll.filterIndexed { i, _ -> i !in 10..14 }, dayStart = 5L, dayEnd = 9L, platz = "X")
        val r = Intradayspur.supplemented("ABC", frisch, "1d", "2m", jetzt)
        assertEquals(30, r.candles.size)
        assertEquals(5L, r.dayStart)
        assertEquals("X", r.platz)
        // Security outside the recording and daily interval: the same series
        assertSame(frisch, Intradayspur.supplemented("FREMD", frisch, "1d", "2m", jetzt))
        assertSame(frisch, Intradayspur.supplemented("ABC", frisch, "1d", "1d", jetzt))
        // Without response: day chart stays empty, 5d takes the stored candles
        val leer = Series(emptyList())
        assertSame(leer, Intradayspur.supplemented("ABC", leer, "1d", "2m", jetzt))
        assertEquals(30, Intradayspur.supplemented("ABC", leer, "5d", "2m", jetzt).candles.size)
    }

    @Test fun cleanupDeletesOnlyOldUnusedFiles() {
        Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 5), "2m", null, jetzt)
        Intradayspur.recordIntraday("XYZ.DE", dayOf(heute - 1, 5), "15m", null, jetzt)
        val alle = dir.listFiles()!!.filter { it.name.startsWith("intra-") }
        assertEquals(2, alle.size)
        // Changed recently: stays, even without reference
        assertEquals(0, Intradayspur.cleanUp(emptySet(), System.currentTimeMillis()))
        // 31 days later: only the security without reference is dropped
        val spaeter = System.currentTimeMillis() + 31 * TAG
        assertEquals(1, Intradayspur.cleanUp(setOf("ABC"), spaeter))
        assertTrue(Intradayspur.hasEntry("ABC", "2m"))
        assertFalse(Intradayspur.hasEntry("XYZ.DE", "15m"))
    }

    @Test fun priceTrailFilesSurviveCleanup() {
        File(dir, "spur-414243.txt").writeText("v1;ABC\n20700;10.0\n")
        Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 5), "2m", null, jetzt)
        Intradayspur.cleanUp(emptySet(), System.currentTimeMillis() + 400 * TAG)
        assertTrue(File(dir, "spur-414243.txt").exists())
    }

    @Test fun reloadDiscardsTheCache() {
        Intradayspur.recordIntraday("ABC", dayOf(heute - 1, 5), "2m", null, jetzt)
        dir.listFiles()!!.forEach { it.delete() }
        Intradayspur.reloadIntent()
        assertTrue(Intradayspur.seriesOf("ABC", "2m").isEmpty())
    }
}
