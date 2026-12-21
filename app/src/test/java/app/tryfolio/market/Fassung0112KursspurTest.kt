package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import app.tryfolio.engine.SpeicherVerwaltung085
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

// Recording of the daily closing prices: only completed days, only securities in portfolio and watchlist, limits, split, cleanup and
// storage management. All prices are invented, no network.
class Fassung0112KursspurTest {
    private val TAG = 86_400_000L
    private lateinit var dir: File

    // Today is day 20_800 since 1970
    private val heute = 20_800L
    private val jetzt = heute * TAG + 12 * 3_600_000L

    private fun candleAt(tag: Long, c: Double) = Candle(tag * TAG + 14 * 3_600_000L, c, c + 1, c - 1, c)
    private fun seriesOf(von: Long, bis: Long, start: Double = 100.0) = (von..bis).map { candleAt(it, start + (it - von)) }

    @Before fun beforeState() {
        dir = Files.createTempDirectory("kursspur").toFile()
        Kursspur.setUp(dir)
        Kursspur.erlaubt = { it in setOf("ABC", "XYZ.DE", "OHL", "CL=F") }
        Kursspur.maxSymbole = Kursspur.MAX_SYMBOLE
        Kursspur.schreibungen = 0
    }

    @After fun afterState() {
        Kursspur.erlaubt = { false }
        Kursspur.setUp(null)
        dir.deleteRecursively()
    }

    // ------------------------------------------------------------ Pure rules

    @Test fun onlyFinishedDaysWithPositivePrice() {
        val neu = listOf(candleAt(heute - 3, 10.0), candleAt(heute - 2, 0.0), candleAt(heute - 1, Double.NaN), candleAt(heute - 1, 12.0), candleAt(heute, 13.0), candleAt(heute + 1, 14.0))
        val r = Kursspur.joinTogether(emptyList(), neu, heute)
        assertEquals(listOf(heute - 3, heute - 1), r.map { it.t / TAG })
        assertEquals(listOf(10.0, 12.0), r.map { it.close })
        assertTrue(r.all { it.open == it.close && it.high == it.close && it.low == it.close })
    }

    @Test fun newPriceOverwritesPerDayAndGapsRemain() {
        val alt = Kursspur.joinTogether(emptyList(), listOf(candleAt(100, 10.0), candleAt(103, 13.0)), heute)
        val r = Kursspur.joinTogether(alt, listOf(candleAt(103, 13.04), candleAt(105, 15.0)), heute)
        // No interpolation: 101, 102 and 104 are still missing
        assertEquals(listOf(100L, 103L, 105L), r.map { it.t / TAG })
        assertEquals(13.04, r[1].close, 1e-9)
    }

    @Test fun atMostMaxDaysOldestDropOut() {
        val r = Kursspur.joinTogether(emptyList(), seriesOf(1, 50), heute, maxTage = 10)
        assertEquals(10, r.size)
        assertEquals(41L, r.first().t / TAG)
        assertEquals(50L, r.last().t / TAG)
        // Also when merging with an old series
        val r2 = Kursspur.joinTogether(r, seriesOf(51, 60, 150.0), heute, maxTage = 10)
        assertEquals((51L..60L).toList(), r2.map { it.t / TAG })
    }

    @Test fun splitConvertsOlderDays() {
        // Old: before the split 200 to 209, then 2 for 1: the source now delivers 100 to 104.5 for the same days
        val alt = Kursspur.joinTogether(emptyList(), (1L..10L).map { candleAt(it, 200.0 + it) }, heute)
        val neu = (6L..10L).map { candleAt(it, (200.0 + it) / 2) } + candleAt(11, 106.0)
        val r = Kursspur.joinTogether(alt, neu, heute)
        assertEquals((1L..11L).toList(), r.map { it.t / TAG })
        assertEquals(100.5, r[0].close, 1e-9)
        assertEquals(103.0, r[5].close, 1e-9)
        assertEquals(106.0, r.last().close, 1e-9)
    }

    @Test fun inconsistentRatiosKeepOnlyNewSeries() {
        val alt = Kursspur.joinTogether(emptyList(), (1L..6L).map { candleAt(it, 100.0) }, heute)
        val neu = listOf(candleAt(4, 50.0), candleAt(5, 80.0), candleAt(6, 120.0))
        val r = Kursspur.joinTogether(alt, neu, heute)
        assertEquals(listOf(4L, 5L, 6L), r.map { it.t / TAG })
        assertEquals(listOf(50.0, 80.0, 120.0), r.map { it.close })
    }

    @Test fun oldSeriesStaysWithoutCommonDays() {
        val alt = Kursspur.joinTogether(emptyList(), seriesOf(1, 5), heute)
        val r = Kursspur.joinTogether(alt, seriesOf(10, 12, 500.0), heute)
        assertEquals(8, r.size)
        assertEquals(alt.first().close, r.first().close, 1e-9)
    }

    // ------------------------------------------------------------ Recording

    @Test fun onlyStocksInPortfolioAndWatchlist() {
        assertEquals(0, Kursspur.recordIntraday("FREMD", seriesOf(1, 5), "1d", "yahoo", jetzt))
        assertFalse(Kursspur.hasEntry("FREMD"))
        assertTrue(Kursspur.recordIntraday("ABC", seriesOf(1, 5), "1d", "yahoo", jetzt) > 0)
        assertTrue(Kursspur.hasEntry("ABC"))
        assertEquals(5, Kursspur.seriesOf("ABC").size)
    }

    @Test fun onlyIntradayAndOnlyRealSources() {
        assertEquals(0, Kursspur.recordIntraday("ABC", seriesOf(1, 5), "1wk", "yahoo", jetzt))
        assertEquals(0, Kursspur.recordIntraday("ABC", seriesOf(1, 5), "5m", "yahoo", jetzt))
        assertEquals(0, Kursspur.recordIntraday("ABC", emptyList(), "1d", "yahoo", jetzt))
        // Own price file and EIA deliver nothing to write back
        assertEquals(0, Kursspur.recordIntraday("ABC", seriesOf(1, 5), "1d", "eigene", jetzt))
        assertEquals(0, Kursspur.recordIntraday("ABC", seriesOf(1, 5), "1d", "eia", jetzt))
        // Candles from the futures ticker CL=F count only from the main source
        assertEquals(0, Kursspur.recordIntraday("CL=F", seriesOf(1, 5), "1d", null, jetzt))
        assertEquals(0, Kursspur.recordIntraday("CL=F", seriesOf(1, 5), "1d", "tiingo", jetzt))
        assertTrue(Kursspur.recordIntraday("CL=F", seriesOf(1, 5), "1d", "yahoo", jetzt) > 0)
        assertFalse(Kursspur.hasEntry("ABC"))
        // Further exchanges with prefix stay outside
        Kursspur.erlaubt = { true }
        assertEquals(0, Kursspur.recordIntraday("MOEX:GAZP", seriesOf(1, 5), "1d", "moex", jetzt))
    }

    @Test fun currentDayIsNeverRecorded() {
        Kursspur.recordIntraday("ABC", seriesOf(heute - 3, heute), "1d", "yahoo", jetzt)
        assertEquals(listOf(heute - 3, heute - 2, heute - 1), Kursspur.seriesOf("ABC").map { it.t / TAG })
    }

    @Test fun noWriteWithoutNewDays() {
        Kursspur.recordIntraday("ABC", seriesOf(1, 5), "1d", "yahoo", jetzt)
        val n = Kursspur.schreibungen
        Kursspur.recordIntraday("ABC", seriesOf(1, 5), "1d", "yahoo", jetzt)
        // An excerpt with the same prices changes nothing
        Kursspur.recordIntraday("ABC", (2L..4L).map { candleAt(it, 99.0 + it) }, "1d", "yahoo", jetzt)
        assertEquals(n, Kursspur.schreibungen)
        Kursspur.recordIntraday("ABC", seriesOf(1, 6), "1d", "yahoo", jetzt)
        assertEquals(n + 1, Kursspur.schreibungen)
    }

    @Test fun survivesRestart() {
        Kursspur.recordIntraday("XYZ.DE", seriesOf(1, 5), "1d", "yahoo", jetzt)
        Kursspur.setUp(dir)
        assertEquals(listOf(100.0, 101.0, 102.0, 103.0, 104.0), Kursspur.seriesOf("XYZ.DE").map { it.close })
    }

    @Test fun atMostMaxSymbolsThe_oldest_is_dropped() {
        Kursspur.maxSymbole = 2
        Kursspur.erlaubt = { true }
        Kursspur.recordIntraday("A1", seriesOf(1, 3), "1d", "yahoo", jetzt)
        File(dir, dir.list()!!.first()).setLastModified(1_000L)
        Kursspur.recordIntraday("A2", seriesOf(1, 3), "1d", "yahoo", jetzt)
        Kursspur.recordIntraday("A3", seriesOf(1, 3), "1d", "yahoo", jetzt)
        assertFalse(Kursspur.hasEntry("A1"))
        assertTrue(Kursspur.hasEntry("A2") && Kursspur.hasEntry("A3"))
        assertEquals(2, dir.list()!!.count { it.startsWith("spur-") })
    }

    // ------------------------------------------------------------ Supplementing on outage

    @Test fun sourceOutageFillsHistoryWithRealPrices() {
        Kursspur.recordIntraday("ABC", (1L..20L).filter { it % 7 != 0L }.map { candleAt(it, 100.0 + it) }, "1d", "yahoo", jetzt)
        val leer = Series(emptyList())
        val s = Kursspur.supplemented("ABC", leer, 0L, heute * TAG, "1d")
        // Only the recorded days, nothing invented in between
        assertEquals(18, s.candles.size)
        assertFalse(s.candles.any { it.t / TAG == 7L })
        // Source only delivers the last days: the recording connects before them, on the same scale
        val kurz = Series((15L..20L).map { candleAt(it, 100.0 + it) })
        val voll = Kursspur.supplemented("ABC", kurz, 0L, heute * TAG, "1d")
        assertEquals(18, voll.candles.size)
        assertEquals(101.0, voll.candles.first().close, 1e-9)
    }

    @Test fun mismatchedScaleAddsNothing() {
        Kursspur.recordIntraday("ABC", (1L..10L).map { candleAt(it, 400.0) }, "1d", "yahoo", jetzt)
        // Source reports 100 after a split (without common days, connection outside 30 percent)
        val s = Kursspur.supplemented("ABC", Series((20L..22L).map { candleAt(it, 100.0) }), 0L, heute * TAG, "1d")
        assertEquals(3, s.candles.size)
    }

    @Test fun otherStocksWithoutRecordingStayUnchanged() {
        val s = Series(listOf(candleAt(5, 10.0)))
        assertTrue(Kursspur.supplemented("OHL", s, 0L, heute * TAG, "1d") === s)
        assertTrue(Kursspur.supplemented("ABC", s, 0L, heute * TAG, "5m") === s)
        Kursspur.erlaubt = { false }
        assertTrue(Kursspur.supplemented("ABC", s, 0L, heute * TAG, "1d") === s)
    }

    // ------------------------------------------------------------ Cleanup and storage management

    @Test fun cleanupDeletesOnlyForgottenStocksAfterNinetyDays() {
        Kursspur.erlaubt = { true }
        for (s in listOf("BEHALTEN", "ALT", "NEU")) Kursspur.recordIntraday(s, seriesOf(1, 3), "1d", "yahoo", jetzt)
        val dateien = dir.listFiles()!!.filter { it.name.startsWith("spur-") }
        // Two files are 100 days old, one fresh
        val alt = jetzt - 100 * TAG
        for (f in dateien) if (!f.name.contains("4e4555")) f.setLastModified(alt)
        assertEquals(1, Kursspur.cleanUp(setOf("BEHALTEN"), jetzt))
        assertTrue(Kursspur.hasEntry("BEHALTEN"))
        assertFalse(Kursspur.hasEntry("ALT"))
        assertTrue(Kursspur.hasEntry("NEU"))
    }

    @Test fun storageManagerCountsRecordingClearsOnRequest() {
        val daten = Files.createTempDirectory("daten").toFile()
        try {
            Kursspur.setUp(File(daten, Kursspur.ORDNER))
            Kursspur.recordIntraday("ABC", seriesOf(1, 30), "1d", "yahoo", jetzt)
            File(daten, "logos").mkdirs(); File(daten, "logos/a.png").writeBytes(ByteArray(300))
            val stand = SpeicherVerwaltung085.measureUp(daten)
            val spur = stand.first { it.kategorie == SpeicherVerwaltung085.Kategorie.AUFZEICHNUNG }
            assertEquals(1, spur.dateien)
            assertTrue(spur.bytes > 100)
            // Emptying all caches leaves the recording in place
            SpeicherVerwaltung085.clearAll(daten, null)
            assertEquals(0L, SpeicherVerwaltung085.measureUp(daten).first { it.kategorie == SpeicherVerwaltung085.Kategorie.LOGOS }.bytes)
            assertEquals(1, SpeicherVerwaltung085.measureUp(daten).first { it.kategorie == SpeicherVerwaltung085.Kategorie.AUFZEICHNUNG }.dateien)
            // Only explicitly
            assertTrue(SpeicherVerwaltung085.clearAll(daten, SpeicherVerwaltung085.Kategorie.AUFZEICHNUNG) > 0)
            Kursspur.reloadIntent()
            assertFalse(Kursspur.hasEntry("ABC"))
        } finally {
            daten.deleteRecursively()
        }
    }
}
