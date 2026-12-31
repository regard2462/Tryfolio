package app.tryfolio.market

import app.tryfolio.data.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Core logic of the Finnhub stream without network (test keys are invented)
class Fassung081FinnhubStromTest {
    private val schluessel = "testschluessel12345"

    @Test fun urlWithKeyAndMasked() {
        val a = FinnhubStrom.addressFrom(" $schluessel ")
        assertEquals("wss://ws.finnhub.io?token=$schluessel", a)
        assertNull(FinnhubStrom.addressFrom(""))
        assertNull(FinnhubStrom.addressFrom("kurz"))
        assertNull(FinnhubStrom.addressFrom("mit leerzeichen und mehr"))
        val m = FinnhubStrom.maskSeparators("Failed $a und $schluessel", schluessel)
        assertFalse(m.contains(schluessel))
        assertFalse(FinnhubStrom.maskSeparators("x?token=abc123&y=1").contains("abc123"))
        assertEquals("", FinnhubStrom.maskSeparators(null))
    }

    @Test fun selectionWithPriorityAndLimit() {
        val a = FinnhubStrom.selectItems(listOf("MSFT", "AAPL"), listOf("TSLA", "SAP.DE", "AAPL"), listOf("NVDA", "^GSPC", "GC=F"))
        // open page first (the last opened in front), then portfolio, then list; foreign exchanges and indices are dropped
        assertEquals(listOf("AAPL", "MSFT", "TSLA", "NVDA"), a.anbieter)
        val viele = (0 until 80).map { "A" + ('A' + it / 26) + ('A' + it % 26) }
        val b = FinnhubStrom.selectItems(listOf("ZZ"), viele, emptyList())
        assertEquals(50, b.anbieter.size)
        assertEquals("ZZ", b.anbieter.first())
        // when space is short the open page wins over the watchlist
        val c = FinnhubStrom.selectItems(listOf("OFFEN"), viele.take(50), listOf("LISTE"))
        assertTrue("OFFEN" in c.anbieter)
        assertFalse("LISTE" in c.anbieter)
    }

    @Test fun selectionCryptoAndShareClasses() {
        val a = FinnhubStrom.selectItems(emptyList(), listOf("BTC-USD", "BTC-EUR", "BRK-B"), emptyList())
        assertEquals(listOf("BINANCE:BTCUSDT", "BRK.B"), a.anbieter)
        assertEquals(listOf("BTC-USD", "BTC-EUR"), a.zuordnung["BINANCE:BTCUSDT"])
        assertTrue(FinnhubStrom.selectItems(emptyList(), emptyList(), emptyList()).leer)
    }

    @Test fun matchUp() {
        val (neu, weg) = FinnhubStrom.matchUp(listOf("A", "B"), listOf("B", "C"))
        assertEquals(listOf("C"), neu)
        assertEquals(listOf("A"), weg)
        assertEquals("{\"type\":\"subscribe\",\"symbol\":\"BRK.B\"}", FinnhubStrom.subscribeMessage("BRK.B"))
        assertEquals("{\"type\":\"unsubscribe\",\"symbol\":\"AAPL\"}", FinnhubStrom.unsubscribeMessage("AAPL"))
    }

    @Test fun parsesNews() {
        val n = FinnhubStrom.readFrom("""{"type":"trade","data":[{"s":"AAPL","p":190.5,"t":1700000000123,"v":10},{"s":"MSFT","p":0,"t":1,"v":1},{"p":1.0,"t":5}]}""")
        assertEquals("trade", n.art)
        assertEquals(1, n.handel.size)
        assertEquals("AAPL", n.handel[0].symbol)
        assertEquals(190.5, n.handel[0].preis, 1e-9)
        assertEquals(1700000000123L, n.handel[0].zeit)
        assertEquals("ping", FinnhubStrom.readFrom("""{"type":"ping"}""").art)
        val e = FinnhubStrom.readFrom("""{"type":"error","msg":"Limit"}""")
        assertEquals("error", e.art)
        assertEquals("Limit", e.fehler)
        assertEquals("andere", FinnhubStrom.readFrom("kein json").art)
        assertEquals("andere", FinnhubStrom.readFrom(null).art)
        assertTrue(FinnhubStrom.readFrom("""{"type":"trade"}""").handel.isEmpty())
    }

    @Test fun pausesAndGivingUp() {
        assertEquals(listOf(2_000L, 5_000L, 15_000L, 60_000L, 60_000L), (0..4).map { FinnhubStrom.pauseMillisFor(it) })
        assertEquals(2_000L, FinnhubStrom.pauseMillisFor(-3))
        assertTrue(listOf(401, 403, 429).all { FinnhubStrom.shouldGiveUp(it) })
        assertFalse(FinnhubStrom.shouldGiveUp(500))
        assertFalse(FinnhubStrom.shouldGiveUp(null))
        assertEquals(NewsRepository.SCHLUESSEL, FinnhubStrom.messageOf(401))
        assertEquals(NewsRepository.SCHLUESSEL, FinnhubStrom.messageOf(403))
        assertEquals(NewsRepository.LIMIT, FinnhubStrom.messageOf(429))
        assertNull(FinnhubStrom.messageOf(502))
    }

    @Test fun connectionOnlyWithKeyForegroundAndSymbol() {
        val mit = FinnhubStrom.selectItems(listOf("AAPL"), emptyList(), emptyList())
        val ohne = FinnhubStrom.selectItems(emptyList(), emptyList(), emptyList())
        assertTrue(FinnhubStrom.isWanted(schluessel, true, mit))
        assertFalse(FinnhubStrom.isWanted(schluessel, false, mit))
        assertFalse(FinnhubStrom.isWanted("", true, mit))
        assertFalse(FinnhubStrom.isWanted(schluessel, true, ohne))
    }

    @Test fun throttleOncePerSecondAndLatestTrade() {
        val d = FinnhubStrom.Drossel(1_000L)
        d.turnOn(FinnhubStrom.Handel("AAPL", 1.0, 10, 1.0))
        d.turnOn(FinnhubStrom.Handel("AAPL", 2.0, 20, 1.0))
        d.turnOn(FinnhubStrom.Handel("MSFT", 5.0, 15, 1.0))
        val a = d.ab(100_000L)
        assertEquals(setOf("AAPL", "MSFT"), a.map { it.symbol }.toSet())
        assertEquals(2.0, a.first { it.symbol == "AAPL" }.preis, 1e-9)
        d.turnOn(FinnhubStrom.Handel("AAPL", 3.0, 30, 1.0))
        assertTrue(d.ab(100_500L).isEmpty())
        val b = d.ab(101_000L)
        assertEquals(1, b.size)
        assertEquals(3.0, b[0].preis, 1e-9)
        // an older trade does not displace a newer one
        d.turnOn(FinnhubStrom.Handel("AAPL", 9.0, 50, 1.0))
        d.turnOn(FinnhubStrom.Handel("AAPL", 8.0, 40, 1.0))
        assertEquals(9.0, d.ab(103_000L).single().preis, 1e-9)
        assertTrue(d.ab(110_000L).isEmpty())
    }

    private fun quote(waehrung: String = "USD", nativ: Double = 100.0, rate: Double = 1.25, zeit: Long = 1_000L) = Quote(
        symbol = "AAPL", price = nativ / rate, prevClose = 90.0 / rate, dayHigh = 105.0 / rate, dayLow = 95.0 / rate,
        currency = "EUR", nativeCurrency = waehrung, nativePrice = nativ, exchange = "NMS", marketTime = zeit, updatedAt = 5L,
    )

    @Test fun tradeConvertedToQuoteWithDailyValues() {
        val q = FinnhubStrom.applyTo(quote(), 110.0, 2_000L, 9_000L, 1.25, false)
        assertNotNull(q)
        q!!
        assertEquals(110.0, q.nativePrice, 1e-9)
        assertEquals(88.0, q.price, 1e-9)
        assertEquals(2_000L, q.marketTime)
        assertEquals(9_000L, q.updatedAt)
        assertEquals(90.0 / 1.25, q.prevClose, 1e-9)
        assertEquals(105.0 / 1.25, q.dayHigh, 1e-9)
    }

    @Test fun tradeIsRejected() {
        val q = quote()
        assertNull(FinnhubStrom.applyTo(q, 110.0, 1_000L, 9L, 1.25, false)) // not newer
        assertNull(FinnhubStrom.applyTo(q, 110.0, 2_000L, 9L, 0.0, false)) // Dollar rate unknown
        assertNull(FinnhubStrom.applyTo(q, 0.0, 2_000L, 9L, 1.25, false))
        assertNull(FinnhubStrom.applyTo(q, 200.0, 2_000L, 9L, 1.25, false)) // Outlier
        assertNull(FinnhubStrom.applyTo(quote("GBp"), 110.0, 2_000L, 9L, 1.25, false))
        assertNull(FinnhubStrom.applyTo(quote("EUR", 100.0, 1.0), 110.0, 2_000L, 9L, 1.25, false)) // EUR only for crypto
    }

    @Test fun cryptoInEuro() {
        val q = FinnhubStrom.applyTo(quote("EUR", 80.0, 1.0), 100.0, 2_000L, 9L, 1.25, true)
        assertNotNull(q)
        q!!
        assertEquals(80.0, q.price, 1e-9)
        assertEquals(80.0, q.nativePrice, 1e-9)
    }

    @Test fun mergeHttpQuoteAndStream() {
        val http = quote(nativ = 100.0, zeit = 1_000L).copy(dayHigh = 99.0)
        val strom = FinnhubStrom.applyTo(http, 101.0, 2_000L, 9L, 1.25, false)!!
        val neuerHttp = http.copy(dayHigh = 120.0, marketTime = 1_500L)
        val m = FinnhubStrom.blendColors(strom, neuerHttp)
        assertEquals(strom.price, m.price, 1e-9)
        assertEquals(2_000L, m.marketTime)
        assertEquals(120.0, m.dayHigh, 1e-9)
        val juenger = neuerHttp.copy(marketTime = 3_000L)
        assertEquals(juenger, FinnhubStrom.blendColors(strom, juenger))
        assertEquals(neuerHttp, FinnhubStrom.blendColors(null, neuerHttp))
    }

    @Test fun liveIndicator() {
        assertTrue(FinnhubStrom.live(5L, 5L, 1_000L, 30_000L))
        assertFalse(FinnhubStrom.live(5L, 5L, 1_000L, 70_000L))
        assertFalse(FinnhubStrom.live(6L, 5L, 1_000L, 2_000L))
        assertFalse(FinnhubStrom.live(5L, null, null, 2_000L))
    }
}
