package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Valuation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.90] Sale proceeds, realized gain, deposits and dividends with the exchange rate of the respective day (display in dollars).
class Fassung090VerkaufTagKursTest {
    private val tag = 86_400_000L
    private val t0 = 20_000L * tag

    private fun candleAt(tage: Long, kurs: Double) = Candle(t0 + tage * tag, kurs, kurs, kurs, kurs)

    // Day 0 to 4: 1.05; day 5 to 9: 1.10; day 10 (today): 1.15
    private val verlauf = (0L..10L).map { candleAt(it, if (it < 5) 1.05 else if (it < 10) 1.10 else 1.15) }

    @After fun navigateBack() { KaufTagKurs.clearAll(); VerkaufTagKurs.quelle = { emptyList() } }

    private fun usd(txs: List<Transaction>) {
        KaufTagKurs.setTo("USD", verlauf)
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        VerkaufTagKurs.quelle = { txs }
    }

    private fun purchaseOf(id: String, tage: Long, qty: Double, preis: Double) = Transaction(
        id = id, ts = if (tage < 0) 0L else t0 + tage * tag, type = TxType.BUY, title = "SAP", amount = -qty * preis, qty = qty, price = preis,
        symbol = "SAP.DE", key = "SAP.DE", tag = "BUY",
    )

    private fun saleOf(id: String, tage: Long, qty: Double, preis: Double, realisiert: Double) = Transaction(
        id = id, ts = t0 + tage * tag, type = TxType.SELL, title = "SAP", amount = qty * preis, qty = qty, price = preis,
        symbol = "SAP.DE", key = "SAP.DE", tag = "SELL", realized = realisiert,
    )

    @Test fun profitContainsCurrencyEffect() {
        // Bought day 2 at 100 (rate 1.05), sold day 7 at 110 (rate 1.10): euro gain 100
        val k = purchaseOf("k", 2, 10.0, 100.0)
        val v = saleOf("v", 7, 10.0, 110.0, 100.0)
        usd(listOf(k, v))
        // Dollar: 1100 x 1.10 minus 1000 x 1.05 = 160 (euro gain times today's rate would be 115)
        assertEquals(160.0, VerkaufTagKurs.realizedVolatility(v) * 1.15, 1e-6)
        assertEquals(1210.0, VerkaufTagKurs.saleProceeds(v) * 1.15, 1e-6)
        assertEquals(1050.0, VerkaufTagKurs.saleCostValue(v)!! * 1.15, 1e-6)
        assertEquals(160.0 - 115.0, VerkaufTagKurs.fxEffect(v) * 1.15, 1e-6)
    }

    @Test fun partialSaleByFifo() {
        val k1 = purchaseOf("k1", 1, 10.0, 100.0)
        val k2 = purchaseOf("k2", 6, 10.0, 120.0)
        // 15 units at 130: FIFO takes 10 from lot 1 and 5 from lot 2, euro gain 1950 - (1000 + 600) = 350
        val v = saleOf("v", 8, 15.0, 130.0, 350.0)
        usd(listOf(k1, k2, v))
        assertEquals(15.0 * 130.0 * 1.10 - (10.0 * 100.0 * 1.05 + 5.0 * 120.0 * 1.10), VerkaufTagKurs.realizedVolatility(v) * 1.15, 1e-6)
        // Remainder: 5 units from lot 2 at 120, then a second sale on day 9 at 140 with purchase value 5 x 120 x 1.10
        val v2 = saleOf("v2", 9, 5.0, 140.0, 100.0)
        usd(listOf(k1, k2, v, v2))
        assertEquals(5.0 * 140.0 * 1.10 - 5.0 * 120.0 * 1.10, VerkaufTagKurs.realizedVolatility(v2) * 1.15, 1e-6)
    }

    @Test fun euroDisplayUnchanged() {
        val k = purchaseOf("k", 2, 10.0, 100.0)
        val v = saleOf("v", 7, 10.0, 110.0, 100.0)
        KaufTagKurs.setTo("USD", verlauf)
        VerkaufTagKurs.quelle = { listOf(k, v) }
        assertEquals(100.0, VerkaufTagKurs.realizedVolatility(v), 0.0)
        assertEquals(1100.0, VerkaufTagKurs.saleProceeds(v), 0.0)
        assertEquals(null, VerkaufTagKurs.saleCostValue(v))
    }

    @Test fun missingDateUsesTodaysRate() {
        // Purchase without date: purchase value at today's rate (1.15), sale on day 7 at 1.10
        val k = purchaseOf("k", -1, 10.0, 100.0)
        val v = saleOf("v", 7, 10.0, 110.0, 100.0)
        usd(listOf(k, v))
        assertEquals(1100.0 * 1.10 - 1000.0 * 1.15, VerkaufTagKurs.realizedVolatility(v) * 1.15, 1e-6)
        // Sale without booking of the lots (truncated): booked euro value
        val ohne = saleOf("o", 7, 10.0, 110.0, 100.0)
        usd(listOf(ohne))
        assertEquals(100.0, VerkaufTagKurs.realizedVolatility(ohne), 0.0)
    }

    @Test fun todaysPriceAppliesWithoutHistory() {
        val k = purchaseOf("k", 2, 10.0, 100.0)
        val v = saleOf("v", 7, 10.0, 110.0, 100.0)
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        VerkaufTagKurs.quelle = { listOf(k, v) }
        assertEquals(100.0, VerkaufTagKurs.realizedVolatility(v), 0.0)
    }

    @Test fun saleTodayUsesTodaysRate() {
        val k = purchaseOf("k", 2, 10.0, 100.0)
        val v = saleOf("v", 10, 10.0, 110.0, 100.0)
        usd(listOf(k, v))
        assertEquals(1100.0 * 1.15 - 1000.0 * 1.05, VerkaufTagKurs.realizedVolatility(v) * 1.15, 1e-6)
    }

    @Test fun depositAtBookingDayRate() {
        val dep = Transaction(id = "d", ts = t0 + 2 * tag, type = TxType.DEPOSIT, title = "", amount = 1000.0, tag = "DEPOSIT")
        // Deposit on day 2 at 1.05; today 1.15; the money sits there unchanged as balance
        usd(listOf(dep))
        val v = Valuation(cash = 1000.0, deposited = 1000.0, buchungen = listOf(dep), eingezahlt = 1000.0)
        assertEquals(1050.0, v.depositedAnzeige * 1.15, 1e-6)
        // Dollar: 1000 euros are 1150 dollars today, paid in 1050 dollars, result 100
        assertEquals(100.0, v.profit * 1.15, 1e-6)
        assertEquals(100.0 / 1050.0 * 100.0, v.profitPct, 1e-6)
        // Euro display: no result
        KaufTagKurs.anzeige = { "EUR" to 1.0 }
        assertEquals(0.0, v.profit, 1e-9)
    }

    @Test fun depositAt108TodayAt115() {
        val eigen = (0L..10L).map { candleAt(it, if (it < 5) 1.08 else if (it < 10) 1.10 else 1.15) }
        val dep = Transaction(id = "d", ts = t0 + 2 * tag, type = TxType.DEPOSIT, title = "", amount = 1000.0, tag = "DEPOSIT")
        KaufTagKurs.setTo("USD", eigen)
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        val v = Valuation(cash = 1000.0, deposited = 1000.0, buchungen = listOf(dep), eingezahlt = 1000.0)
        assertEquals(70.0, v.profit * 1.15, 1e-6)
    }

    @Test fun withdrawalAtBookingDayRateRestAtToday() {
        val dep = Transaction(id = "d", ts = t0 + 2 * tag, type = TxType.DEPOSIT, title = "", amount = 1000.0, tag = "DEPOSIT")
        val wd = Transaction(id = "w", ts = t0 + 7 * tag, type = TxType.WITHDRAWAL, title = "", amount = -200.0, tag = "WITHDRAWAL")
        KaufTagKurs.setTo("USD", verlauf)
        // Paid in 1500 (500 without booking: today's rate), paid out 200 on day 7 (1.10)
        val z = VerkaufTagKurs.expectedPayments(listOf(dep, wd), 1500.0, 0.0, 200.0, "USD", 1.15)
        assertEquals(1050.0 + 500.0 * 1.15, z.eingezahlt * 1.15, 1e-6)
        assertEquals(220.0, z.ausgezahlt * 1.15, 1e-6)
        // Bookings larger than the sum (truncated or merged): everything at today's rate
        val z2 = VerkaufTagKurs.expectedPayments(listOf(dep), 500.0, 0.0, 0.0, "USD", 1.15)
        assertEquals(500.0, z2.eingezahlt, 1e-9)
    }

    @Test fun dividendAtCreditDayRate() {
        val d = Transaction(id = "x", ts = t0 + 7 * tag, type = TxType.DIVIDEND, title = "SAP", amount = 100.0, symbol = "SAP.DE", tag = "DIVIDEND")
        usd(listOf(d))
        assertEquals(1.10 / 1.15, VerkaufTagKurs.dividendFactor(d), 1e-9)
        assertEquals(100.0 * 1.10, TradeCalendar.dividendOf(d).netto * 1.15, 1e-6)
        KaufTagKurs.anzeige = { "EUR" to 1.0 }
        assertEquals(1.0, VerkaufTagKurs.dividendFactor(d), 0.0)
    }

    @Test fun tradingCalendarShowsRateEffect() {
        val k = purchaseOf("k", 2, 10.0, 100.0)
        val v = saleOf("v", 7, 10.0, 110.0, 100.0)
        usd(listOf(k, v))
        val t = TradeCalendar.asTrade(v)
        assertEquals(160.0, t.realisiert * 1.15, 1e-6)
        assertEquals(1050.0, t.einsatz * 1.15, 1e-6)
        assertTrue(t.prozent > 0.0)
    }
}
