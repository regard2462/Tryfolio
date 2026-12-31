package app.tryfolio.market

import app.tryfolio.data.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Yahoo stream (0.88): protobuf reader, subscription messages, selection, pauses and feeding in a price. All bytes computed by hand.
class YahooStromTest {

    // 0A 04 "AAPL" | 15 00 00 C9 42 (price 100.5 as float: 0x42C90000) | 18 + varint of 2 * 1700000000000 (sint64, ZigZag) |
    // 22 03 "USD" | 2A 03 "NMS" | 38 01 (regular session) | 48 A4 13 (sint64 2468 = 1234 shares) | 55 00 00 20 41 (field 10, is skipped)
    private val umschlag = "{\"type\":\"pricing\",\"message\":\"CgRBQVBMFQAAyUIYgKCr/vliIgNVU0QqA05NUzgBSKQTVQAAIEE=\"}"

    @Test
    fun readsSymbolPriceTimeCurrencySessionVolume() {
        val p = YahooStrom.readFrom(umschlag)!!
        assertEquals("AAPL", p.symbol)
        assertEquals(100.5, p.preis, 0.0)
        assertEquals(1_700_000_000_000L, p.zeit)
        assertEquals("USD", p.waehrung)
        assertEquals("NMS", p.boerse)
        assertEquals(1, p.sitzung)
        assertEquals(1234L, p.volumen)
    }

    // Real message of 08.12.2026 (BTC-USD): price 47832 as float 0x473AD800, time ZigZag 3593461532000 = 1796730766000 ms.
    // Also contains fields with fixed 8 bytes (wire type 1) and text (field 30), which are skipped.
    @Test
    fun readsRealMessageWithUnknownFields() {
        val roh = "{\"type\":\"pricing\",\"message\":\"CgdCVEMtVVNEFQDYOkcY4Ir+18poIgNVU0QqA0NDQzApOAFFV+IOP0iAwNabhwJVW0M7R1012zVHZYC+hEN9uik5R7ABgMDWm4cC2AEE4AGAwNabhwLoAYDA1puHAvIBA0JUQ4ECAAAAQBcwc0GJAgAAQOCrA2xC9QKAvoRD/QJX4g4/\"}"
        val p = YahooStrom.readFrom(roh)!!
        assertEquals("BTC-USD", p.symbol)
        assertEquals(47832.0, p.preis, 0.0)
        assertEquals(1_796_730_766_000L, p.zeit)
        assertEquals("USD", p.waehrung)
        assertEquals("CCC", p.boerse)
        assertEquals(1, p.sitzung)
    }

    @Test
    fun timeInSecondsBecomesMilliseconds() {
        val b = byteArrayOf(0x0A, 1, 'X'.code.toByte(), 0x15, 0, 0, 0x80.toByte(), 0x3F, 0x18, 0x02)
        // Time = ZigZag(2) = 1 second -> 1000 ms; price 1.0 (0x3F800000)
        val p = YahooStrom.sentenceOrRate(b)!!
        assertEquals(1.0, p.preis, 0.0)
        assertEquals(1000L, p.zeit)
    }

    @Test
    fun negativeTimeAndMissingFieldsGiveNull() {
        // ZigZag(-1) = 1 -> 18 01 gives -1: invalid
        assertNull(YahooStrom.sentenceOrRate(byteArrayOf(0x0A, 1, 'X'.code.toByte(), 0x15, 0, 0, 0x80.toByte(), 0x3F, 0x18, 0x01)))
        // without time
        assertNull(YahooStrom.sentenceOrRate(byteArrayOf(0x0A, 1, 'X'.code.toByte(), 0x15, 0, 0, 0x80.toByte(), 0x3F)))
        // without symbol
        assertNull(YahooStrom.sentenceOrRate(byteArrayOf(0x15, 0, 0, 0x80.toByte(), 0x3F, 0x18, 0x02)))
    }

    @Test
    fun truncatedMessageAndGarbageGiveNullWithoutCrash() {
        assertNull(YahooStrom.sentenceOrRate(byteArrayOf(0x0A, 9, 'X'.code.toByte())))
        assertNull(YahooStrom.sentenceOrRate(byteArrayOf(0x15, 0, 0)))
        assertNull(YahooStrom.sentenceOrRate(byteArrayOf(0x1F)))
        assertNull(YahooStrom.readFrom("kein json"))
        assertNull(YahooStrom.readFrom("{\"type\":\"pricing\",\"message\":\"!!!\"}"))
        assertNull(YahooStrom.readFrom(null))
    }

    @Test
    fun onlyRegularSessionBecomesTrade() {
        val p = YahooStrom.readFrom(umschlag)!!
        val h = YahooStrom.toTrade(p, "AAPL")!!
        assertEquals(100.5, h.preis, 0.0)
        assertNull(YahooStrom.toTrade(YahooStrom.Preis("AAPL", 1.0, 5L, sitzung = 0), "AAPL"))
        assertNull(YahooStrom.toTrade(YahooStrom.Preis("AAPL", 1.0, 5L, sitzung = 2), "AAPL"))
    }

    @Test
    fun subscriptionMessages() {
        assertEquals("{\"subscribe\":[\"AAPL\",\"SAP.DE\"]}", YahooStrom.subscribeMessage(listOf("AAPL", "SAP.DE")))
        assertEquals("{\"unsubscribe\":[\"BTC-USD\"]}", YahooStrom.unsubscribeMessage(listOf("BTC-USD")))
        val (neu, weg) = YahooStrom.matchUp(listOf("A", "B"), listOf("B", "C"))
        assertEquals(listOf("C"), neu)
        assertEquals(listOf("A"), weg)
    }

    @Test
    fun pausesGrowUpTo60SecondsAndStay() {
        assertEquals(listOf(2_000L, 5_000L, 15_000L, 60_000L, 60_000L, 60_000L), (0..5).map { YahooStrom.pauseMillisFor(it) })
        assertEquals(2_000L, YahooStrom.pauseMillisFor(-3))
    }

    @Test
    fun giveUpOnlyOnRejection() {
        assertTrue(YahooStrom.shouldGiveUp(403)); assertTrue(YahooStrom.shouldGiveUp(429)); assertTrue(YahooStrom.shouldGiveUp(401))
        assertEquals(false, YahooStrom.shouldGiveUp(500)); assertEquals(false, YahooStrom.shouldGiveUp(null))
    }

    @Test
    fun connectionOnlyWithToggleForegroundAndSymbol() {
        val mit = FinnhubStrom.Abos(listOf("A"), mapOf("A" to listOf("A")))
        val leer = FinnhubStrom.Abos(emptyList(), emptyMap())
        assertTrue(YahooStrom.isWanted(true, true, mit))
        assertEquals(false, YahooStrom.isWanted(false, true, mit))
        assertEquals(false, YahooStrom.isWanted(true, false, mit))
        assertEquals(false, YahooStrom.isWanted(true, true, leer))
    }

    @Test
    fun selectionOpenThenPortfolioThenWatchlistCapped() {
        val a = YahooStrom.selectItems(listOf("O1", "O2"), listOf("D1"), listOf("M1", "M2"), max = 4)
        // The last opened page first (open reversed)
        assertEquals(listOf("O2", "O1", "D1", "M1"), a.anbieter)
        // Two app symbols on the same provider symbol both stay mapped
        val b = YahooStrom.selectItems(listOf("X.DE", "X"), emptyList(), emptyList(), abbilden = { it.substringBefore('.') })
        assertEquals(listOf("X"), b.anbieter)
        assertEquals(listOf("X", "X.DE"), b.zuordnung["X"])
        assertEquals(20, YahooStrom.MAX_SYMBOLE)
    }

    @Test
    fun applyingUsesTheQuoteFactor() {
        // Price in euros 90, trade price 100 dollars: factor 100/90; new dollar price 110 gives 99 euros
        val q = Quote(symbol = "AAPL", price = 90.0, nativePrice = 100.0, nativeCurrency = "USD", marketTime = 1_000L)
        val k = YahooStrom.applyTo(q, 110.0, 2_000L, 5_000L, "USD")!!
        assertEquals(99.0, k.price, 1e-9)
        assertEquals(110.0, k.nativePrice, 0.0)
        assertEquals(2_000L, k.marketTime)
        assertNotNull(k)
        // same or older time, wrong currency, outlier, price without a price
        assertNull(YahooStrom.applyTo(q, 110.0, 1_000L, 5_000L, "USD"))
        assertNull(YahooStrom.applyTo(q, 110.0, 2_000L, 5_000L, "EUR"))
        assertNull(YahooStrom.applyTo(q, 126.1, 2_000L, 5_000L, "USD"))
        assertNull(YahooStrom.applyTo(q.copy(nativePrice = 0.0), 110.0, 2_000L, 5_000L, ""))
    }
}
