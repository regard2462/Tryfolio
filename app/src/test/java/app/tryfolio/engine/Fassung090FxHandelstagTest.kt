package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Portfolioverlauf.Waehrung
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

// [0.90] Portfolio history and reporting currency assign FX candles to the same trading day as the purchase value (KaufTagKurs):
// summer 23:00 UTC of the previous day, winter 00:00 UTC (real timestamps from pruef090/kauftag/eurusd10.json).
class Fassung090FxHandelstagTest {
    private fun ms(s: String) = Instant.parse(s).toEpochMilli()
    private fun candleAt(stempel: String, kurs: Double) = Candle(ms(stempel), kurs, kurs, kurs, kurs)
    private fun dayMillis(iso: String) = LocalDate.parse(iso).toEpochDay() * 86_400_000L

    private val fx = listOf(
        candleAt("2025-01-06T00:00:00Z", 1.0305347442626953), // Winter: trading day Mon 06.01.
        candleAt("2025-01-07T00:00:00Z", 1.0386372804641724), // Di 07.01.
        candleAt("2025-01-08T00:00:00Z", 1.034554123878479),  // Mi 08.01.
        candleAt("2025-07-17T23:00:00Z", 1.161548137664795),  // Summer: Fri 18.07.
        candleAt("2025-07-20T23:00:00Z", 1.1630746126174927), // Mo 21.07.
        candleAt("2025-07-21T23:00:00Z", 1.1694538593292236), // Di 22.07.
    )

    @After fun navigateBack() = KaufTagKurs.clearAll()

    private fun fxConverted(tag: String): Double =
        Portfolioverlauf.convertAmount(listOf(dayMillis(tag) to 100.0), Waehrung.USD, Waehrung.EUR, fx).single().second

    @Test fun portfolioHistoryUsesTradingDayRateInSummer() {
        KaufTagKurs.setTo("USD", fx)
        val kauf = ms("2025-07-21T10:00:00Z")
        val kaufKurs = KaufTagKurs.priceForPurchase("USD", kauf, 9.99)
        assertEquals(1.1630746126174927, kaufKurs, 1e-12)
        assertEquals(100.0 / kaufKurs, fxConverted("2025-07-21"), 1e-9)
        assertEquals(100.0 / 1.1694538593292236, fxConverted("2025-07-22"), 1e-9)
    }

    @Test fun portfolioHistoryUsesTradingDayRateInWinter() {
        KaufTagKurs.setTo("USD", fx)
        val kauf = ms("2025-01-07T10:00:00Z")
        assertEquals(1.0386372804641724, KaufTagKurs.priceForPurchase("USD", kauf, 9.99), 1e-12)
        assertEquals(100.0 / 1.0386372804641724, fxConverted("2025-01-07"), 1e-9)
    }

    @Test fun weekendUsesTheLastTradingDay() {
        KaufTagKurs.setTo("USD", fx)
        // Sat 19.07. and Sun 20.07. have no candle: Fri 18.07. applies
        assertEquals(100.0 / 1.161548137664795, fxConverted("2025-07-19"), 1e-9)
        assertEquals(100.0 / 1.161548137664795, fxConverted("2025-07-20"), 1e-9)
        assertEquals(KaufTagKurs.priceForPurchase("USD", ms("2025-07-20T10:00:00Z"), 9.99), 1.161548137664795, 1e-12)
    }

    @Test fun tradingDayCandlesGiveOnePerDayWithDayStart() {
        val k = KaufTagKurs.tradingDayCandles(fx)
        assertEquals(dayMillis("2025-07-21"), k[4].t)
        assertEquals(1.1630746126174927, k[4].close, 0.0)
        assertEquals(dayMillis("2025-01-07"), k[1].t)
    }

    @Test fun reportingCurrencyAssignsSummerCandleToTradingDay() {
        // Stock candle Mon 21.07. 13:30 UTC (US exchange): rate of trading day 21.07. (timestamp 20.07. 23:00), not that of 22.07.
        val aktie = listOf(Candle(ms("2025-07-21T13:30:00Z"), 10.0, 10.0, 10.0, 10.0))
        val p = Historie078.FxPaar("USDEUR=X", false, 1.0)
        val r = Historie078.inReportingCurrency(aktie, fx, p).single()
        assertEquals(10.0 * 1.1630746126174927, r.close, 1e-9)
    }
}
