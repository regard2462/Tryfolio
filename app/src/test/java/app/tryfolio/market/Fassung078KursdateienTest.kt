package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.KursDatei
import app.tryfolio.engine.Splits
import app.tryfolio.i18n.KursDateiTexte
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

// 0.78: reading own price files (Stooq text files, Yahoo CSV, German semicolon CSV, ZIP) and hooking them in as fallback and
// supplement of the price series.
class Fassung078KursdateienTest {
    private val tag = 86_400_000L

    private fun fileOf(name: String): ByteArray = javaClass.classLoader!!.getResourceAsStream("kursdatei/$name")!!.readBytes()

    private fun readIn(name: String) = KursDatei.readIn(name, fileOf(name))

    private fun daysSince(j: Int, m: Int, t: Int) = KursDatei.daysSince1970(j, m, t)!!

    @Test fun stooqTextFile() {
        val e = readIn("aapl.us.txt")
        assertEquals(1, e.reihen.size)
        assertEquals(0, e.uebersprungen)
        val r = e.reihen.first()
        assertEquals("AAPL", r.symbol)
        assertEquals("USD", r.waehrung)
        assertEquals(3, r.kerzen.size)
        assertEquals(daysSince(1984, 12, 7) * tag, r.kerzen.first().t)
        assertEquals(0.11, r.kerzen[1].close, 1e-9)
        assertEquals(0.11, r.kerzen[1].high, 1e-9)
        assertEquals(200.0, r.kerzen[1].volume, 1e-9)
        assertEquals(listOf(1984, 12, 7), KursDatei.dateFromDays(daysSince(1984, 12, 7)).toList())
    }

    @Test fun simpleFormWithoutTickerTakesSymbolFromFileName() {
        val e = readIn("einfach.txt")
        val r = e.reihen.single()
        assertEquals("EINFACH", r.symbol)
        assertEquals(2, r.kerzen.size)
        assertEquals(11.5, r.kerzen.last().close, 1e-9)
        assertEquals(12.0, r.kerzen.last().high, 1e-9)
    }

    @Test fun yahooCsvTakesCloseNotAdjClose() {
        val e = readIn("yahoo.csv")
        val r = e.reihen.single()
        assertEquals(3, r.kerzen.size)
        assertEquals(1, e.uebersprungen)
        assertEquals(185.6, r.kerzen.first().close, 1e-9)
        assertEquals(82_488_700.0, r.kerzen.first().volume, 1e-9)
        assertEquals(daysSince(2024, 1, 4) * tag, r.kerzen.last().t)
    }

    @Test fun germanSemicolonCsvWithCommaAndDot() {
        val e = readIn("deutsch.csv")
        val r = e.reihen.single()
        assertEquals(2, r.kerzen.size)
        assertEquals(0, e.uebersprungen)
        val k = r.kerzen.first()
        assertEquals(daysSince(2024, 1, 2) * tag, k.t)
        assertEquals(1234.5, k.open, 1e-9)
        assertEquals(1250.0, k.high, 1e-9)
        assertEquals(1230.0, k.low, 1e-9)
        assertEquals(1245.75, k.close, 1e-9)
        assertEquals(1_200_000.0, k.volume, 1e-9)
    }

    @Test fun zipReadsAllSeriesIgnoringPathsAndOtherFiles() {
        val e = readIn("zwei.zip")
        assertEquals(listOf("AAPL", "SAP.DE"), e.reihen.map { it.symbol })
        assertEquals(listOf("USD", "EUR"), e.reihen.map { it.waehrung })
        assertEquals(listOf(3, 2), e.reihen.map { it.kerzen.size })
        assertEquals(0, e.uebersprungen)
        assertFalse(e.zuGross)
    }

    @Test fun brokenRowsAreSkippedAndCounted() {
        val e = readIn("kaputt.csv")
        assertEquals(2, e.reihen.single().kerzen.size)
        assertEquals(3, e.uebersprungen)
        assertEquals(2.5, e.reihen.single().kerzen.last().close, 1e-9)
    }

    @Test fun noPricesAndNoHeader() {
        assertTrue(KursDatei.readIn("x.txt", "hallo welt\nnoch eine zeile".encodeToByteArray()).reihen.isEmpty())
        assertTrue(KursDatei.readIn("x.txt", ByteArray(0)).reihen.isEmpty())
        val r = KursDatei.readIn("msft.csv", "20240102,10\n20240103,11\n".encodeToByteArray()).reihen.single()
        assertEquals("MSFT", r.symbol)
        assertEquals(listOf(10.0, 11.0), r.kerzen.map { it.close })
    }

    @Test fun variousDateFormats() {
        val soll = daysSince(2024, 1, 2)
        for (s in listOf("2024-01-02", "02.01.2024", "20240102", "Jan 2, 2024", "2 Jan 2024", "01/02/2024", "2024-01-02 00:00:00", "2024/01/02")) {
            assertEquals(s, soll, KursDatei.epochDaysFromText(s, false))
        }
        assertEquals(soll, KursDatei.epochDaysFromText("02/01/2024", true))
        assertTrue(KursDatei.detectDayFirst(listOf("01/02/2024", "13/01/2024")))
        assertFalse(KursDatei.detectDayFirst(listOf("01/02/2024", "01/13/2024")))
        assertNull(KursDatei.epochDaysFromText("2024-02-30", false))
        assertNull(KursDatei.epochDaysFromText("abc", false))
    }

    @Test fun numbersInBothNotations() {
        assertEquals(1234.56, KursDatei.numberFrom("1.234,56", true)!!, 1e-9)
        assertEquals(1234.56, KursDatei.numberFrom("1,234.56", false)!!, 1e-9)
        assertEquals(1234.56, KursDatei.numberFrom("1234.56", false)!!, 1e-9)
        assertEquals(0.5, KursDatei.numberFrom("0,5", true)!!, 1e-9)
        assertEquals(1_200_000.0, KursDatei.numberFrom("1.2M", false)!!, 1e-6)
        assertNull(KursDatei.numberFrom("abc", false))
        assertNull(KursDatei.numberFrom("", false))
    }

    @Test fun symbolFromFileNameAndTicker() {
        assertEquals("AAPL", KursDatei.normalizeSymbol("aapl.us"))
        assertEquals("VOD.L", KursDatei.normalizeSymbol("vod.uk"))
        assertEquals("SAP.DE", KursDatei.normalizeSymbol("sap.de"))
        assertEquals("AAPL", KursDatei.symbolFromName("aapl.us.txt"))
        assertEquals("NVDA", KursDatei.symbolFromName("NVDA Historical Data.csv"))
        assertEquals("BRK-B", KursDatei.symbolFromName("BRK-B.csv"))
        assertEquals("PASSWD", KursDatei.symbolFromName("../../etc/passwd.txt"))
        assertEquals("GBp", KursDatei.currencyOf("VOD.L"))
        assertEquals("EUR", KursDatei.currencyOf("SAP.DE"))
        assertEquals("USD", KursDatei.currencyOf("AAPL"))
    }

    // ------------------------------------------------------------ Storage and hooking in

    private fun seriesOf(symbol: String, vararg tage: Pair<Int, Double>) =
        KursDatei.Reihe(symbol, tage.map { (d, c) -> Candle(d * tag, c, c, c, c, 10.0) }, "USD")

    @Test fun saveListDeleteAndReload() {
        val ordner = Files.createTempDirectory("kursdatei").toFile()
        try {
            EigeneKurse.setUp(ordner)
            assertEquals(0, EigeneKurse.eintraege.value.size)
            val e = readIn("zwei.zip")
            assertEquals(2, EigeneKurse.persist(e.reihen))
            assertEquals(listOf("AAPL", "SAP.DE"), EigeneKurse.eintraege.value.map { it.symbol })
            val a = EigeneKurse.eintraege.value.first()
            assertEquals(3, a.anzahl)
            assertEquals(daysSince(1984, 12, 7), a.vonTag)
            assertEquals(daysSince(1984, 12, 11), a.bisTag)
            assertEquals(3, EigeneKurse.seriesOf("aapl").size)
            // New start from the list and from the files (list is missing)
            EigeneKurse.setUp(ordner)
            assertEquals(2, EigeneKurse.eintraege.value.size)
            java.io.File(ordner, "liste.txt").delete()
            EigeneKurse.setUp(ordner)
            assertEquals(listOf("AAPL", "SAP.DE"), EigeneKurse.eintraege.value.map { it.symbol })
            assertEquals("EUR", EigeneKurse.currencyOf("SAP.DE"))
            // Renaming for one series, merging with existing days
            assertEquals(1, EigeneKurse.persist(listOf(seriesOf("X", 20_000 to 5.0)), "aapl"))
            assertEquals(4, EigeneKurse.seriesOf("AAPL").size)
            EigeneKurse.deleteItem("AAPL")
            assertFalse(EigeneKurse.hasEntry("AAPL"))
            assertEquals(listOf("SAP.DE"), EigeneKurse.eintraege.value.map { it.symbol })
            assertTrue(EigeneKurse.seriesOf("AAPL").isEmpty())
        } finally {
            EigeneKurse.setUp(null)
            ordner.deleteRecursively()
        }
    }

    private object LeereQuelle : KursQuelle {
        override val praefix = ""
        override val waehrung = ""
        override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> = emptyMap()
        override suspend fun candlesFor(kennung: String, range: String, interval: String) = Series(emptyList())
        override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String) = Series(emptyList())
        override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()
        override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
    }

    @Test fun ownSourceAsFallbackBehindEmptyMainSource() = runBlocking {
        val ordner = Files.createTempDirectory("kursdatei").toFile()
        try {
            EigeneKurse.setUp(ordner)
            EigeneKurse.persist(readIn("sap.de.txt").reihen)
            val kette = KursQuellenKette(listOf(LeereQuelle, EigeneQuelle()))
            val q = kette.pricesOf(listOf("SAP.DE"))["SAP.DE"]
            assertNotNull(q)
            assertEquals(120.6, q!!.price, 1e-9)
            assertEquals(121.4, q.prevClose, 1e-9)
            assertEquals(EigeneKurse.NAME, q.exchange)
            assertEquals("EUR", q.nativeCurrency)
            assertEquals(2, kette.candlesFor("SAP.DE", "max", "1d").candles.size)
            assertEquals(1, kette.candlesInRange("SAP.DE", daysSince(2020, 1, 3) * tag, daysSince(2020, 2, 1) * tag, "1d").candles.size)
            // Intraday candles and unknown symbols: nothing
            assertTrue(kette.candlesFor("SAP.DE", "1d", "2m").candles.isEmpty())
            assertTrue(kette.pricesOf(listOf("NIX")).isEmpty())
            assertTrue(kette.candlesFor("NIX", "max", "1d").candles.isEmpty())
        } finally {
            EigeneKurse.setUp(null)
            ordner.deleteRecursively()
        }
    }

    private fun daysOf(vonTag: Int, bisTag: Int, kurs: Double = 100.0) = (vonTag..bisTag).map { Candle(it * tag, kurs, kurs, kurs, kurs, 1.0) }

    @Test fun gaps_before_start_and_in_the_middle() {
        val basis = daysOf(30_010, 30_020).filter { it.t / tag !in 30_014L..30_016L }
        val eigen = daysOf(30_000, 30_030)
        val neu = KursDatei.supplement(basis, eigen, 0L)
        val tageNeu = neu.map { it.t / tag }
        assertEquals((30_000L..30_030L).toList(), tageNeu)
        assertTrue(neu.zipWithNext().all { (a, b) -> a.t < b.t })
        // Window limits the supplement
        val fenster = KursDatei.supplement(basis, eigen, 30_005 * tag, 30_012 * tag)
        assertEquals(30_005L, fenster.first().t / tag)
        assertEquals(30_020L, fenster.last().t / tag)
    }

    @Test fun oneDayEarlierTradingDayEntryIsCompensated() {
        fun priceQuoteOf(d: Int) = 100.0 + (d % 7) * 3
        val eigen = (30_000..30_030).map { Candle(it * tag, priceQuoteOf(it), priceQuoteOf(it), priceQuoteOf(it), priceQuoteOf(it), 1.0) }
        // The provider records the day at 23:00 of the previous day
        val basis = (30_010..30_030).map { Candle((it - 1) * tag + 23 * 3_600_000L, priceQuoteOf(it), priceQuoteOf(it), priceQuoteOf(it), priceQuoteOf(it), 1.0) }
        assertEquals(-1, KursDatei.dayShift(basis, eigen))
        val neu = KursDatei.supplement(basis, eigen, 0L)
        assertEquals(31, neu.size)
        assertEquals(31, neu.map { it.t / tag }.toSet().size)
        assertEquals(0, KursDatei.dayShift(daysOf(30_010, 30_030), daysOf(30_000, 30_030)))
    }

    @Test fun scaleMustFitOrNothingIsAdded() {
        val basis = daysOf(30_010, 30_020, 100.0)
        // Other currency or splits: all common days in the same ratio, the supplement is converted
        val doppelt = daysOf(30_000, 30_020, 200.0)
        val skaliert = KursDatei.supplement(basis, doppelt, 0L)
        assertEquals(21, skaliert.size)
        assertEquals(100.0, skaliert.first().close, 1e-9)
        // Uneven ratios: base stays as it is
        val wirr = daysOf(30_000, 30_009, 100.0) + (30_010..30_020).map { Candle(it * tag, 100.0 + (it % 5) * 40, 1.0, 1.0, 100.0 + (it % 5) * 40, 1.0) }
        assertSame(basis, KursDatei.supplement(basis, wirr, 0L))
        // Without common days and without connection
        val fern = daysOf(30_000, 30_005, 1000.0)
        assertSame(basis, KursDatei.supplement(basis, fern, 0L))
        // Without common days with connection
        assertEquals(17, KursDatei.supplement(basis, daysOf(30_000, 30_005, 98.0), 0L).size)
    }

    @Test fun filledInMemoryAndForWeeklyCandles() {
        val ordner = Files.createTempDirectory("kursdatei").toFile()
        try {
            EigeneKurse.setUp(ordner)
            EigeneKurse.persist(listOf(KursDatei.Reihe("ABC", daysOf(30_000, 30_030), "USD")))
            val basis = Series(daysOf(30_015, 30_030), 1L, 2L)
            val tag1 = EigeneKurse.supplemented("ABC", basis, 0L, Long.MAX_VALUE, "1d")
            assertEquals(31, tag1.candles.size)
            assertEquals(1L, tag1.dayStart)
            // Weekly candles: only before the first candle, without its week
            val woche = EigeneKurse.supplemented("ABC", Series(KursDatei.densify(daysOf(30_015, 30_030), "1wk")), 0L, Long.MAX_VALUE, "1wk")
            assertTrue(woche.candles.size > 3)
            assertTrue(woche.candles.zipWithNext().all { (a, b) -> a.t < b.t })
            // Intraday, other symbol, Moscow Exchange: unchanged
            assertSame(basis, EigeneKurse.supplemented("ABC", basis, 0L, Long.MAX_VALUE, "5m"))
            assertSame(basis, EigeneKurse.supplemented("XYZ", basis, 0L, Long.MAX_VALUE, "1d"))
            assertSame(basis, EigeneKurse.supplemented("MOEX:ABC", basis, 0L, Long.MAX_VALUE, "1d"))
        } finally {
            EigeneKurse.setUp(null)
            ordner.deleteRecursively()
        }
    }

    @Test fun textsMatchInBothLanguagesWithoutDashes() {
        assertEquals(KursDateiTexte.keyOf(true), KursDateiTexte.keyOf(false))
        for (de in listOf(true, false)) for (k in KursDateiTexte.keyOf(de)) {
            val t = KursDateiTexte.text(de, k, listOf("1", "2"))
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k $de", t.contains('–') || t.contains('—') || t.contains(" - "))
        }
        assertEquals("Eigene Datei", KursDateiTexte.text(true, "quelle"))
        assertEquals("Own file", KursDateiTexte.text(false, "quelle"))
        assertEquals("3 Zeilen übersprungen", KursDateiTexte.text(true, "uebersprungen", listOf("3")))
    }
}
