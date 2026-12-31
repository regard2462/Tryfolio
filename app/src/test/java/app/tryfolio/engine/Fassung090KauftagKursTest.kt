package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Position
import app.tryfolio.data.ValuedPosition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

// [0.90] Purchase value in the display currency at the exchange rate of the purchase day.
class Fassung090KauftagKursTest {
    private val tag = 86_400_000L
    private val t0 = 20_000L * tag

    private fun candleAt(tage: Long, kurs: Double) = Candle(t0 + tage * tag, kurs, kurs, kurs, kurs)

    // Day 0 to 10: 1.05 on day 0 to 4, 1.10 from day 5 to 9, 1.15 on day 10 (today)
    private val verlauf = (0L..10L).map { candleAt(it, if (it < 5) 1.05 else if (it < 10) 1.10 else 1.15) }

    private fun position(vararg lots: Lot, qty: Double = lots.sumOf { it.qty }, avg: Double = lots.sumOf { it.qty * it.price } / qty) =
        Position(key = "SAP.DE", name = "SAP", symbol = "SAP.DE", qty = qty, avgPrice = avg, openedAt = lots.first().ts, lots = lots.toList())

    @After fun navigateBack() = KaufTagKurs.clearAll()

    private fun usdDisplay() {
        KaufTagKurs.setTo("USD", verlauf)
        KaufTagKurs.anzeige = { "USD" to 1.15 }
    }

    @Test fun euroStockInDollarsUsesBuyDayRate() {
        usdDisplay()
        val p = position(Lot(10.0, 100.0, t0 + 2 * tag))
        val vp = ValuedPosition(p, price = 100.0, prevPrice = 100.0)
        // Purchase value in dollars: 10 x 100 x 1.05; rate today 1.15
        assertEquals(1050.0, vp.invested * 1.15, 1e-6)
        // Stock unchanged at 100 euros: in dollars 1150 vs. bought at 1050, result +100 dollars (+9.52 %), not 0
        assertEquals(100.0, vp.profit * 1.15, 1e-6)
        assertEquals(100.0 / 1050.0 * 100.0, vp.profitPct, 1e-6)
    }

    @Test fun todaysRateAppliesWithoutHistory() {
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        val p = position(Lot(10.0, 100.0, t0 + 2 * tag))
        val vp = ValuedPosition(p, price = 100.0, prevPrice = 100.0)
        assertEquals(1000.0, vp.invested, 1e-9)
        assertEquals(0.0, vp.profit, 1e-9)
    }

    @Test fun euroDisplayUnchanged() {
        KaufTagKurs.setTo("USD", verlauf)
        val p = position(Lot(10.0, 100.0, t0 + 2 * tag))
        assertEquals(1.0, KaufTagKurs.factorOf(p), 0.0)
        assertEquals(1000.0, ValuedPosition(p, 100.0, 100.0).invested, 1e-9)
    }

    @Test fun dollarStockInDollarsKeepsDollarBuyPrice() {
        usdDisplay()
        // Bought at 100 dollars per unit with 1.05 dollars per euro: booked in euros 95.238
        val p = position(Lot(10.0, 100.0 / 1.05, t0 + 2 * tag))
        val vp = ValuedPosition(p, price = 100.0 / 1.15, prevPrice = 100.0 / 1.15)
        assertEquals(1000.0, vp.invested * 1.15, 1e-6)
        // Price in dollars unchanged: result 0
        assertEquals(0.0, vp.profit * 1.15, 1e-6)
    }

    @Test fun severalBuysConvertedPerBuy() {
        usdDisplay()
        val p = position(Lot(10.0, 100.0, t0 + 1 * tag), Lot(5.0, 120.0, t0 + 7 * tag))
        // 10 x 100 x 1,05 + 5 x 120 x 1,10
        assertEquals(1050.0 + 660.0, KaufTagKurs.purchaseValueInDisplayCurrency(p.lots, PortfolioHistoryCardRate(), 1.15), 1e-6)
        assertEquals(1710.0, ValuedPosition(p, 110.0, 110.0).invested * 1.15, 1e-6)
    }

    @Test fun weekendUsesLastTradingDayBefore() {
        // Days 0 to 3 and 5 to 10: day 4 is missing, on day 4 the rate of day 3 applies
        val luecke = verlauf.filter { it.t != t0 + 4 * tag }.map { if (it.t == t0 + 3 * tag) it.copy(close = 1.02) else it }
        val karte = app.tryfolio.market.Portfolioverlauf.cardOf(luecke)
        assertEquals(1.02, KaufTagKurs.priceOnDay(karte, t0 + 4 * tag + 3_600_000L)!!, 1e-12)
    }

    @Test fun buyTodayBeforeSeriesAndWithoutTime() {
        val karte = app.tryfolio.market.Portfolioverlauf.cardOf(verlauf)
        // Purchase on the last day of the series: today's rate, no factor
        assertEquals(1.0, KaufTagKurs.factorOf(listOf(Lot(1.0, 100.0, t0 + 10 * tag + 1000)), karte, 1.15), 1e-12)
        // Purchase before the start of the series: first rate
        assertEquals(1.05 / 1.15, KaufTagKurs.factorOf(listOf(Lot(1.0, 100.0, t0 - 400 * tag)), karte, 1.15), 1e-12)
        // Purchase without time (older states): today's rate
        assertEquals(1.0, KaufTagKurs.factorOf(listOf(Lot(1.0, 100.0, 0L)), karte, 1.15), 1e-12)
        // broken rate of today: no change
        assertEquals(1.0, KaufTagKurs.factorOf(listOf(Lot(1.0, 100.0, t0)), karte, 0.0), 1e-12)
    }

    @Test fun costBasisCountsAsOneBuyWithoutLots() {
        usdDisplay()
        val p = Position(key = "A", name = "A", symbol = "A", qty = 4.0, avgPrice = 50.0, openedAt = t0 + 6 * tag)
        assertEquals(4 * 50.0 * 1.10, ValuedPosition(p, 50.0, 50.0).invested * 1.15, 1e-6)
    }

    private fun PortfolioHistoryCardRate() = app.tryfolio.market.Portfolioverlauf.cardOf(verlauf)
}
