package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.ValuedPosition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

// [0.90] Import with date: the typed purchase price is booked in euros at the rate of the purchase day, the display shows it again.
class Fassung090KaufpreisEingabeTest {
    private val tag = 86_400_000L
    private val t0 = 20_000L * tag
    private fun candleAt(tage: Long, kurs: Double) = Candle(t0 + tage * tag, kurs, kurs, kurs, kurs)

    // Day 0 to 4: 1.0747, from day 5: 1.15; today (day 10) 1.15
    private val verlauf = (0L..10L).map { candleAt(it, if (it < 5) 1.0747 else 1.15) }
    private val kauf = t0 + 2 * tag + 12 * 3_600_000L
    private val jetzt = t0 + 10 * tag + 12 * 3_600_000L

    @After fun navigateBack() = KaufTagKurs.clearAll()

    private fun isSplitBooked(preisEuro: Double, stueck: Double = 46.0) =
        Trading.importPosition(Trading.fresh(), "NVDA", "NVIDIA", stueck, preisEuro, kauf, jetzt).account.positions.single()

    @Test fun dollarInputOnBuyDayShowsEnteredPriceAgain() {
        KaufTagKurs.setTo("USD", verlauf)
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        val euro = KaufTagKurs.inputToEuro(157.99, "USD", 1.15, kauf)
        assertEquals(157.99 / 1.0747, euro, 1e-9)
        val vp = ValuedPosition(isSplitBooked(euro), price = 100.0, prevPrice = 100.0)
        // Purchase value in dollars = units times input; price per unit in dollars again 157.99
        assertEquals(46 * 157.99, vp.invested * 1.15, 1e-6)
        assertEquals(157.99, vp.position.avgPrice * KaufTagKurs.factorOf(vp.position) * 1.15, 1e-6)
        // Prefill (closing price in euros) comes back at the same rate
        assertEquals(157.99, KaufTagKurs.euroToInput(euro, "USD", 1.15, kauf), 1e-9)
        // Rounded to cents the display matches exactly
        assertEquals(157.99, Math.round(vp.position.avgPrice * KaufTagKurs.factorOf(vp.position) * 1.15 * 100.0) / 100.0, 0.0)
    }

    @Test fun withoutHistoryFallbackToTodaysRateAlsoInDisplay() {
        KaufTagKurs.anzeige = { "USD" to 1.15 }
        val euro = KaufTagKurs.inputToEuro(157.99, "USD", 1.15, kauf)
        assertEquals(157.99 / 1.15, euro, 1e-9)
        val p = isSplitBooked(euro)
        assertEquals(1.0, KaufTagKurs.factorOf(p), 0.0)
        assertEquals(157.99, p.avgPrice * KaufTagKurs.factorOf(p) * 1.15, 1e-9)
    }

    @Test fun euroInputUnchanged() {
        KaufTagKurs.setTo("USD", verlauf)
        assertEquals(147.0, KaufTagKurs.inputToEuro(147.0, "EUR", 1.0, kauf), 0.0)
        assertEquals(147.0, KaufTagKurs.euroToInput(147.0, "EUR", 1.0, kauf), 0.0)
        val p = isSplitBooked(147.0)
        assertEquals(1.0, KaufTagKurs.factorOf(p, "EUR", 1.0), 0.0)
    }

    @Test fun buyTodayStaysAtTodaysRate() {
        KaufTagKurs.setTo("USD", verlauf)
        val heute = t0 + 10 * tag + 12 * 3_600_000L
        assertEquals(100.0 / 1.15, KaufTagKurs.inputToEuro(100.0, "USD", 1.15, heute), 1e-9)
    }

    @Test fun weekendUsesLastTradingDay() {
        // Day 5 is a rate jump; a time on day 4 gets 1.0747, on day 5 gets 1.15
        KaufTagKurs.setTo("USD", verlauf)
        assertEquals(1.0747, KaufTagKurs.priceForPurchase("USD", t0 + 4 * tag + 1000, 1.15), 1e-12)
        assertEquals(1.15, KaufTagKurs.priceForPurchase("USD", t0 + 5 * tag + 1000, 1.15), 1e-12)
    }
}
