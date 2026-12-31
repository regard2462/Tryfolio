package app.tryfolio.engine

import app.tryfolio.engine.NewsThemen.Thema
import app.tryfolio.engine.WichtigThemen.Kat
import app.tryfolio.market.Quartalszahlen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

// 08.12.2026: futures bar (pre-market), topic filter of the news, prices in the bar and evening report.
class Fassung0812FunktionenTest {

    private fun utc(s: String) = Instant.parse(s)

    // ---- pre-market
    @Test fun preMarketOnTuesdayMorning() {
        // winter: 12:00 UTC is 7:00 in New York
        assertTrue(FuturesLeiste.isPreMarket(utc("2026-12-08T12:00:00Z")))
    }

    @Test fun preMarketEndsAtTheOpen() {
        assertTrue(FuturesLeiste.isPreMarket(utc("2026-12-08T14:29:59Z")))
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-12-08T14:30:00Z")))
    }

    @Test fun preMarketStartsAtFour() {
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-12-08T08:59:59Z")))
        assertTrue(FuturesLeiste.isPreMarket(utc("2026-12-08T09:00:00Z")))
    }

    @Test fun preMarketFollowsDaylightSaving() {
        // July: 8:00 UTC is 4:00 in New York, in winter it would be 3:00
        assertTrue(FuturesLeiste.isPreMarket(utc("2026-07-08T08:00:00Z")))
        assertTrue(FuturesLeiste.isPreMarket(utc("2026-07-08T13:29:59Z")))
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-07-08T13:30:00Z")))
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-12-08T08:00:00Z")))
    }

    @Test fun noPreMarketOnWeekendsAndHolidays() {
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-12-05T12:00:00Z"))) // Saturday
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-12-06T12:00:00Z"))) // Sunday
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-12-25T12:00:00Z"))) // Christmas (Friday)
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-11-26T12:00:00Z"))) // Thanksgiving
    }

    @Test fun noPreMarketInAfternoonAndAtNight() {
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-12-08T18:00:00Z")))
        assertFalse(FuturesLeiste.isPreMarket(utc("2026-12-08T23:00:00Z")))
    }

    @Test fun sixFuturesWithYahooSymbols() {
        // four indices, plus crude oil and gold (08.12.2026)
        assertEquals(listOf("ES=F", "NQ=F", "RTY=F", "YM=F", "CL=F", "GC=F"), FuturesLeiste.SYMBOLE)
    }

    // ---- topic filter
    @Test fun topicChipsByCountAndSelectedStaysVisible() {
        val z = mapOf(Thema.KRYPTO to 2, Thema.ZINSEN to 5, Thema.ROHSTOFFE to 5, Thema.UEBERNAHMEN to 0)
        assertEquals(listOf(Thema.ZINSEN, Thema.ROHSTOFFE, Thema.KRYPTO), NewsFilterPillen.topicsOf(z, null))
        assertEquals(listOf(Thema.UEBERNAHMEN, Thema.ZINSEN, Thema.ROHSTOFFE, Thema.KRYPTO), NewsFilterPillen.topicsOf(z, Thema.UEBERNAHMEN))
        assertEquals(listOf(Thema.ZINSEN, Thema.ROHSTOFFE, Thema.KRYPTO), NewsFilterPillen.topicsOf(z, Thema.ROHSTOFFE))
        assertTrue(NewsFilterPillen.topicsOf(emptyMap(), null).isEmpty())
    }

    @Test fun countingFromRealHeadlines() {
        val titel = listOf(
            "Apple beats earnings estimates as iPhone sales rise",
            "Fed holds interest rates steady, Powell signals patience",
            "Bitcoin jumps as crypto market rallies",
            "Microsoft to acquire cybersecurity startup in takeover deal",
        )
        val marken = titel.map { NewsThemen.topicsOf(it) }
        val z = NewsFilterPillen.countThem(marken)
        assertEquals(1, z[Thema.QUARTALSZAHLEN])
        assertEquals(1, z[Thema.ZINSEN])
        assertEquals(1, z[Thema.KRYPTO])
        assertEquals(1, z[Thema.UEBERNAHMEN])
        // filter: only items with the topic
        val krypto = titel.filter { Thema.KRYPTO in NewsThemen.topicsOf(it) }
        assertEquals(listOf("Bitcoin jumps as crypto market rallies"), krypto)
    }

    @Test fun categoriesInTheirOwnOrder() {
        assertEquals(listOf(Kat.POLITIK, Kat.MAERKTE), NewsFilterPillen.visibleCategories(setOf(Kat.MAERKTE, Kat.POLITIK), null))
        assertEquals(listOf(Kat.KRYPTO, Kat.POLITIK), NewsFilterPillen.visibleCategories(setOf(Kat.POLITIK), Kat.KRYPTO))
        assertEquals(Kat.POLITIK, NewsFilterPillen.categoryFromName("POLITIK"))
        assertNull(NewsFilterPillen.categoryFromName("gibtsNicht"))
        assertNull(NewsFilterPillen.categoryFromName(null))
    }

    // ---- prices in the bar
    @Test fun selectionAtMostThreeStocks() {
        assertEquals(listOf("A", "B", "C"), KursLeiste.readFrom("A, B,C,D,A"))
        assertEquals("A,B,C", KursLeiste.writeOut(listOf("A", "B", "C", "D")))
        assertEquals(listOf("A", "B"), KursLeiste.toggleIt(listOf("A", "B", "C"), "C"))
        assertEquals(listOf("B", "C", "D"), KursLeiste.toggleIt(listOf("A", "B", "C"), "D"))
        assertEquals(listOf("A", "B"), KursLeiste.toggleIt(listOf("A"), "B"))
        assertTrue(KursLeiste.readFrom("").isEmpty())
    }

    @Test fun tickerBarRows() {
        val z = listOf(KursLeiste.Zeile("SAP", "180,50 €", "+1,20 %", true), KursLeiste.Zeile("DAX", "24.100,00", "-0,40 %", false))
        assertEquals(listOf("SAP 180,50 € +1,20 %", "DAX 24.100,00 -0,40 %"), KursLeiste.linesFor(z))
        assertEquals("SAP 180,50 € +1,20 % | DAX 24.100,00 -0,40 %", KursLeiste.shortForm(z))
    }

    // ---- evening report
    private fun dayMove(s: String, p: Double) = Tagesrueckblick.Bewegung(s, s, p, p * 10)

    @Test fun biggestWinnerAndLoser() {
        val p = AbendBericht.winnersAndLosers(listOf(dayMove("A", 1.5), dayMove("B", 4.2), dayMove("C", -0.8), dayMove("D", -3.1)))
        assertEquals("B", p.gewinner?.symbol)
        assertEquals("D", p.verlierer?.symbol)
    }

    @Test fun onlyWinnersOrOnlyLosers() {
        val nur = AbendBericht.winnersAndLosers(listOf(dayMove("A", 1.0), dayMove("B", 2.0)))
        assertEquals("B", nur.gewinner?.symbol)
        assertNull(nur.verlierer)
        val leer = AbendBericht.winnersAndLosers(emptyList())
        assertNull(leer.gewinner)
        assertNull(leer.verlierer)
    }

    @Test fun nextTradingDay() {
        assertEquals(LocalDate.parse("2026-12-09"), AbendBericht.nextWorkday(LocalDate.parse("2026-12-08")))
        assertEquals(LocalDate.parse("2026-12-14"), AbendBericht.nextWorkday(LocalDate.parse("2026-12-11")))
        assertEquals(LocalDate.parse("2026-12-14"), AbendBericht.nextWorkday(LocalDate.parse("2026-12-12")))
    }

    private fun numberFrom(sym: String, tag: LocalDate) = Quartalszahlen.Termin(sym, sym + " Inc", tag.toEpochDay(), Quartalszahlen.Zeit.OFFEN)

    @Test fun datesMacroFirstThenPortfolioThenWatchlist() {
        val tag = LocalDate.parse("2026-12-09") // Fed rate decision
        val zahlen = listOf(numberFrom("MSFT", tag), numberFrom("AAPL", tag), numberFrom("NVDA", tag), numberFrom("TSLA", tag), numberFrom("XYZ", tag.plusDays(1)))
        val t = AbendBericht.eventsOf(tag, KalenderTermine.MAKRO, zahlen, depot = setOf("AAPL", "NVDA"), merkliste = setOf("MSFT", "XYZ"))
        assertEquals(3, t.size)
        assertEquals(TradeCalendar.MakroArt.FED, (t[0] as AbendBericht.Termin.Makro).art)
        assertEquals(listOf("AAPL", "NVDA"), t.drop(1).map { (it as AbendBericht.Termin.Zahlen).symbol })
    }

    @Test fun datesUnrelatedToPortfolioAreDropped() {
        val tag = LocalDate.parse("2026-12-08")
        val t = AbendBericht.eventsOf(tag, KalenderTermine.MAKRO, listOf(numberFrom("TSLA", tag)), depot = setOf("AAPL"), merkliste = emptySet())
        assertTrue(t.isEmpty())
    }

    private val tr: (String, List<String>) -> String = { k, w -> k + w.joinToString(prefix = "(", postfix = ")", separator = "|") }

    @Test fun reportRows() {
        val p = AbendBericht.winnersAndLosers(listOf(dayMove("A", 2.0), dayMove("B", -1.0)))
        val tag = LocalDate.parse("2026-12-09")
        val t = AbendBericht.eventsOf(tag, KalenderTermine.MAKRO, listOf(numberFrom("AAPL", tag)), setOf("AAPL"), emptySet())
        val z = AbendBericht.linesFor(p, t, true, name = { it.symbol }, pct = { "x" }, tr = tr)
        assertEquals(
            listOf("bericht.gewinner(A|x)", "bericht.verlierer(B|x)", "bericht.morgen(bericht.fed(), bericht.zahlen(AAPL Inc))"),
            z,
        )
        val freitag = AbendBericht.linesFor(p, t, false, name = { it.symbol }, pct = { "x" }, tr = tr)
        assertTrue(freitag.last().startsWith("bericht.montag("))
        assertTrue(AbendBericht.linesFor(AbendBericht.Paar(null, null), emptyList(), true, { it.symbol }, { "x" }, tr).isEmpty())
    }
}
