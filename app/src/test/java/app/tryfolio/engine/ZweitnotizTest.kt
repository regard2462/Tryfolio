package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.market.Zweitnotiz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

// German secondary listing: outside the trading hours of the home venue the more recent German price counts.
// Example Novo Nordisk, Copenhagen only opens at 9.
class ZweitnotizTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private fun ts(d: Int, h: Int, min: Int = 0) = LocalDateTime.of(2026, 10, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun onlyForeignStocksNeedASecondListing() {
        assertTrue(Zweitnotiz.needsSecondListing("NOVO-B.CO", AssetType.STOCK))
        assertTrue(Zweitnotiz.needsSecondListing("AAPL", AssetType.STOCK))
        assertFalse(Zweitnotiz.needsSecondListing("SAP.DE", AssetType.STOCK))
        assertFalse(Zweitnotiz.needsSecondListing("SAP.F", AssetType.STOCK))
        assertFalse(Zweitnotiz.needsSecondListing("BTC-EUR", AssetType.CRYPTO))
        assertFalse(Zweitnotiz.needsSecondListing("EUNL.DE", AssetType.ETF))
        assertFalse(Zweitnotiz.needsSecondListing("^GDAXI", AssetType.INDEX))
    }

    @Test
    fun searchTermDropsShareClassAndLegalForm() {
        assertEquals("Novo Nordisk", Zweitnotiz.searchTerm("Novo Nordisk (B)"))
        assertEquals("Alphabet", Zweitnotiz.searchTerm("Alphabet (A)"))
        assertEquals("Apple", Zweitnotiz.searchTerm("Apple Inc."))
        assertEquals("Umicore", Zweitnotiz.searchTerm("Umicore SA"))
    }

    @Test
    fun picksGermanListingWithMatchingPriceAndSkipsDepositaryReceipts() {
        // Umicore: in Frankfurt only a depositary receipt is listed (5.10 EUR), in Munich the share
        val umicore = listOf(
            Zweitnotiz.Kandidat("UMI.BR", "BRU", 21.10),
            Zweitnotiz.Kandidat("UMICY", "PNK", 5.87),
            Zweitnotiz.Kandidat("NVJ.F", "FRA", 5.10),
            Zweitnotiz.Kandidat("NVJP.MU", "MUN", 21.30),
        )
        assertEquals("NVJP.MU", Zweitnotiz.chooseListing(umicore, 21.10))
        // Novo Nordisk: Frankfurt fits and takes precedence over Xetra (opens only at 9)
        val novo = listOf(
            Zweitnotiz.Kandidat("NOV.DE", "GER", 33.05),
            Zweitnotiz.Kandidat("NOV.F", "FRA", 33.10),
        )
        assertEquals("NOV.F", Zweitnotiz.chooseListing(novo, 33.0))
        // Alphabet: two share classes in Frankfurt, the more obvious one wins
        val alphabet = listOf(
            Zweitnotiz.Kandidat("ABEC.F", "FRA", 214.0),
            Zweitnotiz.Kandidat("ABEA.F", "FRA", 212.5),
        )
        assertEquals("ABEA.F", Zweitnotiz.chooseListing(alphabet, 212.4))
        assertNull(Zweitnotiz.chooseListing(listOf(Zweitnotiz.Kandidat("X.F", "FRA", 50.0)), 100.0))
    }

    private fun priceQuoteOf(symbol: String, preis: Double, zeit: Long, zustand: String, prev: Double = 0.0, native: Double = preis) =
        Quote(symbol, price = preis, prevClose = prev, marketState = zustand, marketTime = zeit, nativePrice = native, exchange = "Frankfurt")

    @Test
    fun morningPriceComesFromGermanListingWhileHomeIsClosed() {
        // 8:30: Copenhagen shows yesterday's 17:00 close, Frankfurt the price of 8:29
        val heimat = priceQuoteOf("NOVO-B.CO", 33.0, ts(6, 17), "CLOSED", prev = 32.5, native = 246.4)
        val zweit = priceQuoteOf("NOV.F", 33.4, ts(7, 8, 29), "REGULAR")
        val q = Zweitnotiz.chooseValue(heimat, zweit)
        assertEquals(33.4, q.price, 1e-9)
        // Previous day's close at the home venue remains the reference; trading currency is converted
        assertEquals(32.5, q.prevClose, 1e-9)
        assertEquals(33.4 / (33.0 / 246.4), q.nativePrice, 1e-6)
        assertTrue(q.isOpen)
        assertEquals("Frankfurt", q.secondaryExchange)
    }

    @Test
    fun homeExchangeWinsWhileItTrades() {
        val heimat = priceQuoteOf("NOVO-B.CO", 33.0, ts(7, 10), "REGULAR")
        val zweit = priceQuoteOf("NOV.F", 33.4, ts(7, 10, 1), "REGULAR")
        assertSame(heimat, Zweitnotiz.chooseValue(heimat, zweit))
    }

    @Test
    fun staleOrImplausibleGermanPriceIsIgnored() {
        val heimat = priceQuoteOf("NOVO-B.CO", 33.0, ts(6, 17), "CLOSED")
        // Older than the home price
        assertSame(heimat, Zweitnotiz.chooseValue(heimat, priceQuoteOf("NOV.F", 33.4, ts(6, 16), "CLOSED")))
        // Wrong price: more than 15 % off
        assertSame(heimat, Zweitnotiz.chooseValue(heimat, priceQuoteOf("NOV.F", 40.0, ts(7, 8, 29), "REGULAR")))
        assertSame(heimat, Zweitnotiz.chooseValue(heimat, null))
    }

    private fun seriesOf(vararg zeiten: Long, start: Long = 0L, ende: Long = 0L) =
        Series(zeiten.map { Candle(it, 1.0, 1.0, 1.0, 1.0) }, start, ende)

    @Test
    fun beforeHomeOpensTheDayChartShowsTheGermanListingAlone() {
        // 8:30: Yahoo still delivers the previous day for Copenhagen, Frankfurt this morning
        val heimat = seriesOf(ts(6, 9), ts(6, 12), ts(6, 16, 58))
        val zweit = seriesOf(ts(7, 8), ts(7, 8, 14), ts(7, 8, 28), start = ts(7, 8), ende = ts(7, 22))
        val m = Zweitnotiz.interpolateBounds(heimat, zweit, zone)
        assertEquals(zweit.candles, m.candles)
        assertEquals(ts(7, 8), m.dayStart)
    }

    @Test
    fun sameDayGermanPricesFillBeforeOpenAndAfterClose() {
        val heimat = seriesOf(ts(7, 9), ts(7, 12), ts(7, 16, 58), start = ts(7, 9), ende = ts(7, 17))
        val zweit = seriesOf(ts(7, 8), ts(7, 8, 30), ts(7, 9, 30), ts(7, 17, 30), ts(7, 21), start = ts(7, 8), ende = ts(7, 22))
        val m = Zweitnotiz.interpolateBounds(heimat, zweit, zone)
        assertEquals(listOf(ts(7, 8), ts(7, 8, 30), ts(7, 9), ts(7, 12), ts(7, 16, 58), ts(7, 17, 30), ts(7, 21)), m.candles.map { it.t })
        assertEquals(ts(7, 8), m.dayStart)
        assertEquals(ts(7, 22), m.dayEnd)
    }

    @Test
    fun atNightTheAxisIgnoresTheNextDayWindowOfTheHomeExchange() {
        // 0:40: Apple with after-market prices up to 0:38, but Yahoo already reports the next day as the window
        val heimat = seriesOf(ts(6, 10), ts(6, 18), ts(7, 0, 38), start = ts(7, 10), ende = ts(8, 2))
        val zweit = seriesOf(ts(6, 8), ts(6, 9), ts(6, 21, 58), start = ts(6, 8), ende = ts(6, 22))
        val m = Zweitnotiz.interpolateBounds(heimat, zweit, zone)
        assertEquals(ts(6, 8), m.dayStart)
        // The last trading day fills the whole width: axis up to the last price
        assertEquals(ts(7, 0, 38), m.dayEnd)
    }

    @Test
    fun germanListingWithoutTradesTodayChangesNothing() {
        val heimat = seriesOf(ts(7, 9), ts(7, 12))
        val zweit = seriesOf(ts(6, 8), ts(6, 21))
        assertSame(heimat, Zweitnotiz.interpolateBounds(heimat, zweit, zone))
        assertSame(heimat, Zweitnotiz.interpolateBounds(heimat, Series(emptyList()), zone))
    }
}
