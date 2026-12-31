package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Backup
import app.tryfolio.data.Candle
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Order
import app.tryfolio.data.OrderType
import app.tryfolio.data.Position
import app.tryfolio.data.Quote
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Settings
import app.tryfolio.data.Side
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.pow

// Fixes to the portfolio that need new parameters or functions: day change of the factor certificates per product,
// expiry and knock-out after days without the app, stop orders, savings plan after the pause, splits of taken-over portfolios,
// drawdown of total assets, exchange rate of the respective day and backups with rounding remainders.
class DepotBehebungNeuTest {

    private val zone: ZoneId = ZoneId.of("Europe/Berlin")
    private val tag = 86_400_000L
    private fun at(date: String, hour: Int = 12, minute: Int = 0): Long =
        LocalDate.parse(date).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun utc(date: String, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(LocalDate.parse(date), java.time.LocalTime.of(hour, minute)).toInstant(ZoneOffset.UTC).toEpochMilli()

    private val now = at("2026-03-04")
    private val heute = now / tag

    private fun tripleLeverageDerivative(refTag: Long) = Derivative(
        id = "f3", underlying = "X", underlyingName = "X", kind = DerivativeKind.FACTOR_LONG, factor = 3.0,
        factorPrice = 100.0, factorRef = 100.0, factorRefTag = refTag, createdAt = at("2026-01-01"),
    )
    private fun accountOf(d: Derivative, openedAt: Long = now - 10 * tag, lastDay: Long = 0L) =
        Account(positions = listOf(Position(d.id, "F", "X", 1.0, 100.0, openedAt, d)), lastMaintainDay = lastDay)
    private fun priceQuoteOf(preis: Double, t: Long = now) = mapOf("X" to Quote("X", price = preis, prevClose = preis, updatedAt = t))

    // M4: day change per product

    @Test fun dayChangeIsNotLostWithoutFreshPrice() {
        val d = tripleLeverageDerivative(heute - 1)
        val a1 = Trading.maintain(accountOf(d), priceQuoteOf(105.0, now - 3_600_000L), now, dayChanged = true)
        assertEquals(d, a1.positions.single().derivative)
        // Later in the day with a fresh price and a used-up day hint: the change is made up
        val a2 = Trading.maintain(a1, priceQuoteOf(105.0), now + 60_000L, dayChanged = false)
        val r = a2.positions.single().derivative!!
        assertEquals(100.0 * 1.15 * Pricing.dailyFinancing(3.0, Pricing.RATE), r.factorPrice, 1e-9)
        assertEquals(105.0, r.factorRef, 1e-9)
        assertEquals(heute, r.factorRefTag)
    }

    @Test fun missedDaysAreRolledWithDailyCloses() {
        // Monday +5 percent, Tuesday -5 percent, app closed: 3x long rolls daily, 1.15 * 0.85 = 0.9775 (not 0.9925)
        val s = heute - 3
        val kerzen = listOf(
            Candle(s * tag + 12 * 3_600_000L, 100.0, 100.0, 100.0, 100.0),
            Candle((s + 1) * tag + 12 * 3_600_000L, 105.0, 105.0, 105.0, 105.0),
            Candle((s + 2) * tag + 12 * 3_600_000L, 99.75, 99.75, 99.75, 99.75),
        )
        val d = tripleLeverageDerivative(s)
        val a = Trading.maintain(accountOf(d), priceQuoteOf(99.75), now, dayChanged = true, schluesse = mapOf("X" to kerzen))
        val r = a.positions.single().derivative!!
        val kosten = Pricing.dailyFinancing(3.0, Pricing.RATE)
        assertEquals(100.0 * kosten.pow(3) * 1.15 * 0.85, r.factorPrice, 1e-9)
        assertEquals(99.75, r.factorRef, 1e-9)
        assertEquals(heute, r.factorRefTag)
    }

    @Test fun closesAreOnlyNeededForMissedDays() {
        assertEquals(listOf("X"), Trading.neededCloses(accountOf(tripleLeverageDerivative(heute - 3)), now))
        assertTrue(Trading.neededCloses(accountOf(tripleLeverageDerivative(heute - 1)), now).isEmpty())
        assertTrue(Trading.neededCloses(accountOf(tripleLeverageDerivative(0L)), now).isEmpty())
    }

    // M8: expiry and knock-out after days without the app

    private fun warrantDerivative() = Derivative(
        id = "c100", underlying = "X", underlyingName = "X", kind = DerivativeKind.CALL, strike = 100.0, ratio = 1.0,
        expiry = at("2026-03-06", 17, 30), createdAt = at("2026-01-01"),
    )

    @Test fun warrantSettlesAtExpiryDayClose() {
        // Expiry Friday, underlying Friday 95, on Monday at opening 108: the warrant expires worthless
        val montag = at("2026-03-09", 10)
        val kerzen = listOf(
            Candle(utc("2026-03-05", 8), 99.0, 99.0, 99.0, 99.0),
            Candle(utc("2026-03-06", 8), 95.0, 95.0, 95.0, 95.0),
            Candle(utc("2026-03-09", 8), 108.0, 108.0, 108.0, 108.0),
        )
        val acc = Account(positions = listOf(Position("c100", "Call", "X", 10.0, 1.0, at("2026-03-02"), warrantDerivative())), tax = TaxState(year = 2026))
        val mitVerlauf = Trading.maintain(acc, priceQuoteOf(108.0, montag), montag, schluesse = mapOf("X" to kerzen))
        val tx = mitVerlauf.transactions.single()
        assertEquals("EXPIRY_WORTHLESS", tx.tag)
        assertEquals(0.0, tx.price, 1e-9)
        // Without history it stays at the price of the opening
        val ohne = Trading.maintain(acc, priceQuoteOf(108.0, montag), montag)
        assertEquals(8.0, ohne.transactions.single().price, 1e-9)
    }

    @Test fun knockoutOnDayWithoutRunningAppIsDetected() {
        val ko = Derivative(
            id = "ko90", underlying = "X", underlyingName = "X", kind = DerivativeKind.KO_LONG, strike = 80.0, barrier = 90.0, ratio = 1.0,
            createdAt = at("2026-01-01"),
        )
        val freitag = at("2026-03-06", 10)
        val mittwoch = utc("2026-03-04", 8)
        val kerzen = listOf(
            Candle(utc("2026-03-03", 8), 100.0, 100.0, 98.0, 99.0),
            Candle(mittwoch, 95.0, 96.0, 85.0, 94.0),
            Candle(utc("2026-03-05", 8), 94.0, 96.0, 93.0, 95.0),
        )
        val acc = Account(
            positions = listOf(Position("ko90", "KO", "X", 10.0, 5.0, at("2026-03-02"), ko)),
            lastMaintainDay = at("2026-03-03", 20) / tag,
        )
        val a = Trading.maintain(acc, priceQuoteOf(95.0, freitag), freitag, schluesse = mapOf("X" to kerzen))
        val d = a.positions.single().derivative!!
        assertTrue(d.isKnockedOut)
        assertEquals(mittwoch, d.knockedOutAt)
        // Opening 95 is above the barrier: residual value = intrinsic value at the barrier (90 - 80)
        assertEquals(10.0, d.restwert, 1e-9)
        // Without history the product stays alive
        assertFalse(Trading.maintain(acc, priceQuoteOf(95.0, freitag), freitag).positions.single().isKnockedOut)
    }

    // M12: stop orders on the wrong side

    private fun suggestedStop(side: Side, preis: Double) =
        Order("o", "SAP.DE", "SAP", "SAP.DE", side, OrderType.STOP, 1.0, preis, createdAt = now)

    @Test fun stopOnWrongSideIsRejected() {
        assertEquals(Err.INVALID_STOP, Trading.orderError(suggestedStop(Side.SELL, 210.0), 200.0))
        assertNull(Trading.orderError(suggestedStop(Side.SELL, 190.0), 200.0))
        assertEquals(Err.INVALID_STOP, Trading.orderError(suggestedStop(Side.BUY, 190.0), 200.0))
        assertNull(Trading.orderError(suggestedStop(Side.BUY, 210.0), 200.0))
        // Without a price and for limit orders there is nothing to check
        assertNull(Trading.orderError(suggestedStop(Side.SELL, 210.0)))
        assertNull(Trading.orderError(suggestedStop(Side.SELL, 210.0).copy(type = OrderType.LIMIT), 200.0))
    }

    @Test fun sameRuleAppliesWhenEditing() {
        val acc = Trading.placeOrder(Account(cash = 1_000.0), suggestedStop(Side.BUY, 210.0))
        assertEquals(Err.INVALID_STOP, Trading.modifyOrder(acc, "o", 1.0, 190.0, 0.0, acc.orders.single().validity, now, 200.0).error)
        assertTrue(Trading.modifyOrder(acc, "o", 1.0, 220.0, 0.0, acc.orders.single().validity, now, 200.0).ok)
    }

    // M10: savings plan after the pause

    private fun planOf(lastRun: Long) = SavingsPlan("p", "SAP.DE", "SAP", 100.0, 2, lastRun = lastRun, createdAt = at("2026-01-01"), paused = true)

    @Test fun savingsPlanAfterPauseDoesNotBuyImmediately() {
        // Pause January to April, resume on 20.04.: next date is 02.05.
        val p = Trading.resumePlan(planOf(at("2026-01-02", 9)), at("2026-04-20"))
        assertFalse(p.paused)
        assertFalse(Trading.planDue(p, at("2026-04-20", 13)))
        assertFalse(Trading.planDue(p, at("2026-05-01", 12)))
        assertTrue(Trading.planDue(p, at("2026-05-02", 10)))
    }

    @Test fun savingsPlanBeforeDateKeepsAprilDate() {
        val p = Trading.resumePlan(planOf(at("2026-01-02", 9)), at("2026-04-01", 9))
        assertEquals(at("2026-01-02", 9), p.lastRun)
        assertTrue(Trading.planDue(p, at("2026-04-02", 10)))
    }

    @Test fun savingsPlanWithoutDueDateStaysUnchanged() {
        val p = Trading.resumePlan(planOf(at("2026-04-02", 9)), at("2026-04-20"))
        assertEquals(at("2026-04-02", 9), p.lastRun)
        assertFalse(Trading.planDue(p, at("2026-04-20", 13)))
    }

    // M6: splits of taken-over portfolios in the breakdown

    @Test fun decompositionKnowsForeignSplits() {
        val d0 = LocalDate.of(2026, 5, 4).toEpochDay() * tag
        val d1 = d0 + tag
        // Taken over: 10 shares before the 10:1 split, then 100 (broker's booking on the split day, price 0)
        val kauf = Transaction("k", d0 + 10 * 3_600_000L, TxType.BUY, "A", qty = 10.0, price = 500.0, symbol = "AAA", key = "AAA", tag = "TRANSFER_IN", via = "IMPORT_TR")
        val split = Transaction("c", d1 + 6 * 3_600_000L, TxType.BUY, "A", qty = 90.0, price = 0.0, symbol = "AAA", key = "AAA", tag = "CORPORATE", via = "IMPORT_TR")
        val acc = Account(positions = listOf(Position("AAA", "A", "AAA", 100.0, 50.0, d0, importedAt = d1)), transactions = listOf(kauf, split))
        val extern = mapOf("AAA" to listOf(Splits.Split(d1, 10.0, 1.0)))
        assertEquals(100.0, Depotzerlegung.holdingOf(acc, d1 - 1, extern)["AAA"]!!, 1e-9)
        assertEquals(100.0, Depotzerlegung.holdingOf(acc, d1 + 20 * 3_600_000L, extern)["AAA"]!!, 1e-9)
        // Without split information as before: before the split only the 10 shares count
        assertEquals(10.0, Depotzerlegung.holdingOf(acc, d1 - 1)["AAA"]!!, 1e-9)
    }

    // M5: drawdown of total assets with ongoing deposits

    @Test fun drawdownStaysRelativeToCapitalAtThatTime() {
        // 10,000 -> 9,000 (-10 %), then 90,000 deposited (99,000), end 100,000: the drawdown stays -10 percent
        val verlauf = listOf(0L to 10_000.0, 1L to 9_000.0, 2L to 99_000.0, 3L to 100_000.0)
        assertEquals(-10.0, Performanceanalyse.maxDrawdownPercent(verlauf, listOf(2L to 90_000.0)), 1e-9)
        assertEquals(-25.0, Performanceanalyse.maxDrawdownPercent(listOf(0L to 100.0, 1L to 120.0, 2L to 90.0, 3L to 110.0), emptyList()), 1e-9)
        assertEquals(0.0, Performanceanalyse.maxDrawdownPercent(listOf(0L to 100.0, 1L to 110.0), emptyList()), 1e-9)
    }

    // Exchange rate of the respective day

    @Test fun historyUsesPriceOfPurchaseDay() {
        // 10 MSFT at 400 dollars, EURUSD at the buy 1.05, today 1.17, price unchanged. Candles converted at today's rate: 400 / 1.17
        val d0 = LocalDate.of(2026, 1, 5).toEpochDay() * tag
        val verlauf = listOf(Candle(d0, 1.05, 1.05, 1.05, 1.05), Candle(d0 + 30 * tag, 1.10, 1.10, 1.10, 1.10), Candle(d0 + 60 * tag, 1.17, 1.17, 1.17, 1.17))
        fun eur(t: Long) = Candle(t, 400 / 1.17, 400 / 1.17, 400 / 1.17, 400 / 1.17)
        val kerzen = listOf(eur(d0 + 12 * 3_600_000L), eur(d0 + 30 * tag + 12 * 3_600_000L), eur(d0 + 60 * tag + 12 * 3_600_000L))
        val a = ExchangeRates.withDailyRate(kerzen, 1.17, verlauf)
        assertEquals(400 / 1.05, a[0].close, 1e-9)
        assertEquals(400 / 1.10, a[1].close, 1e-9)
        assertEquals(400 / 1.17, a[2].close, 1e-9)
        // Cost basis 3,809.52 euros, value today 3,418.80: curve and position show the same -10.3 percent
        val einstand = 10 * 400 / 1.05
        assertEquals(10 * a.last().close / einstand - 1.0, 10 * a.last().close / (10 * a.first().close) - 1.0, 1e-12)
        assertEquals(-0.1026, a.last().close / a.first().close - 1.0, 1e-4)
    }

    @Test fun withoutRateHistoryCandlesStaySame() {
        val kerzen = listOf(Candle(1_000L, 1.0, 2.0, 0.5, 1.5))
        assertEquals(kerzen, ExchangeRates.withDailyRate(kerzen, 1.17, emptyList()))
        assertEquals(kerzen, ExchangeRates.withDailyRate(kerzen, 0.0, listOf(Candle(0L, 1.0, 1.0, 1.0, 1.0), Candle(5L, 1.0, 1.0, 1.0, 1.0))))
    }

    @Test fun baseCurrencyMergesPenceAndCents() {
        assertNull(ExchangeRates.baseCurrencyOf("EUR"))
        assertNull(ExchangeRates.baseCurrencyOf(""))
        assertEquals("GBP", ExchangeRates.baseCurrencyOf("GBp"))
        assertEquals("GBP", ExchangeRates.baseCurrencyOf("GBX"))
        assertEquals("USD", ExchangeRates.baseCurrencyOf("USd"))
        assertEquals("ILS", ExchangeRates.baseCurrencyOf("ILA"))
        assertEquals("ZAR", ExchangeRates.baseCurrencyOf("ZAc"))
        assertEquals("JPY", ExchangeRates.baseCurrencyOf("JPY"))
    }

    // M9: backups with rounding remainders

    @Test fun backupWithTinyNegativeCashIsReadable() {
        val text = Backup.export(Account(cash = -3.6e-12, deposited = 100.0), Settings(), now)
        val p = (Backup.parse(text) as Backup.Outcome.Ok).payload
        assertEquals(0.0, p.account.cash, 0.0)
        assertEquals(100.0, p.account.deposited, 1e-9)
        assertTrue(Backup.parse(Backup.export(Account(cash = -1.0), Settings(), now)) is Backup.Outcome.Error)
    }

    @Test fun cashTreatsTinyAmountsAsZero() {
        assertEquals(0.0, Trading.cashPosition(-1e-12), 0.0)
        assertEquals(0.0, Trading.cashPosition(0.004), 0.0)
        assertEquals(0.01, Trading.cashPosition(0.01), 0.0)
        assertEquals(-5.0, Trading.cashPosition(-5.0), 0.0)
    }
}
