package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Einzahlplan
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.Position
import app.tryfolio.data.Quote
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Side
import app.tryfolio.data.TxType
import app.tryfolio.data.Validity
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.util.TimeZone

// Orders and savings plans that were due during a pause of the app are caught up with candles. 2 March 2026 is
// a Monday; trading is on weekdays from 7:30 to 23:00 Berlin time.
class Fassung078NachholenTest {
    private val zone = java.time.ZoneId.of("Europe/Berlin")
    private var zoneVorher: TimeZone? = null
    private var zeitenVorher: MarketHours.Zeiten? = null

    @Before fun beforeThat() {
        zoneVorher = TimeZone.getDefault()
        zeitenVorher = MarketHours.zeiten
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        MarketHours.zeiten = MarketHours.DEUTSCHLAND
    }

    @After fun nach() {
        TimeZone.setDefault(zoneVorher)
        zeitenVorher?.let { MarketHours.zeiten = it }
    }

    private fun timeOf(tag: String, stunde: Int, minute: Int = 0): Long =
        LocalDate.parse(tag).atTime(stunde, minute).atZone(zone).toInstant().toEpochMilli()

    private fun candleAt(t: Long, auf: Double, hoch: Double, tief: Double, schluss: Double) = Candle(t, auf, hoch, tief, schluss)
    private fun seriesOf(vararg k: Candle, symbol: String = "TEST") = mapOf(symbol to Nachholen.Reihe(k.toList()))

    private val aufgabe = timeOf("2026-03-02", 10)
    private val seit = timeOf("2026-03-02", 10, 1)
    private val jetzt = timeOf("2026-03-04", 12)

    private fun order(
        seite: Side, art: OrderType, marke: Double, stueck: Double = 10.0, id: String = "o1", symbol: String = "TEST",
        key: String = symbol, gueltig: Validity = Validity.GTC, produkt: Derivative? = null,
    ) = Order(id, key, "Test", symbol, seite, art, stueck, marke, createdAt = aufgabe, validity = gueltig, derivative = produkt)

    private fun accountOf(cash: Double, vararg orders: Order, positionen: List<Position> = emptyList()): Account =
        orders.fold(Account(cash = cash, positions = positionen, letzterLauf = seit)) { a, o -> Trading.placeOrder(a, o) }

    private fun holdingOf(symbol: String = "TEST", stueck: Double = 10.0, einstand: Double = 100.0) =
        Position(symbol, "Test", symbol, stueck, einstand, aufgabe - 86_400_000L)

    private fun runOnce(a: Account, reihen: Map<String, Nachholen.Reihe>, bis: Long = jetzt) = Nachholen.executePlan(a, seit, bis, reihen)

    // ------------------------------------------------------------ Limit

    @Test fun limitBuyReachedAndBackAbove() {
        val t = timeOf("2026-03-02", 14, 5)
        val a = runOnce(accountOf(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), seriesOf(
            candleAt(timeOf("2026-03-02", 14), 100.0, 101.0, 99.0, 100.0),
            candleAt(t, 99.0, 99.0, 94.0, 96.0),
            candleAt(timeOf("2026-03-02", 14, 10), 97.0, 100.0, 97.0, 100.0),
        ))
        val o = a.orders.single()
        assertEquals(OrderStatus.FILLED, o.status)
        // Timestamp of the candle on order, booking, position and purchase lot
        assertEquals(t, o.executedAt)
        assertEquals(95.0, o.executedPrice, 1e-9)
        val p = a.positions.single()
        assertEquals(10.0, p.qty, 1e-9)
        assertEquals(95.0, p.avgPrice, 1e-9)
        assertEquals(t, p.openedAt)
        assertEquals(t, p.lots.single().ts)
        val kauf = a.transactions.single { it.type == TxType.BUY }
        assertEquals(t, kauf.ts)
        assertEquals(Trading.VIA_ORDER, kauf.via)
        assertTrue(a.transactions.all { it.ts == t })
        assertEquals(10_000.0 - 950.0 - Trading.FEE, a.cash, 1e-9)
        // The running cycle would have done nothing on opening: the price is above the limit again
        val live = Trading.runOrders(accountOf(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), mapOf("TEST" to Quote("TEST", price = 100.0, updatedAt = jetzt)), jetzt)
        assertEquals(OrderStatus.OPEN, live.orders.single().status)
    }

    @Test fun limitBuyNotReachedStaysOpen() {
        // The ask price counts: 95.00 at the low is above the limit with the spread
        val a = runOnce(accountOf(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), seriesOf(candleAt(timeOf("2026-03-02", 14), 100.0, 101.0, 95.0, 100.0)))
        assertEquals(OrderStatus.OPEN, a.orders.single().status)
        assertTrue(a.positions.isEmpty())
    }

    @Test fun priceGapBelowTheLimit() {
        val a = runOnce(accountOf(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), seriesOf(candleAt(timeOf("2026-03-03", 9), 90.0, 93.0, 89.0, 92.0)))
        // Open below the limit: at the open, with spread
        assertEquals(Pricing.ask(90.0, 20.0), a.orders.single().executedPrice, 1e-9)
        assertEquals(timeOf("2026-03-03", 9), a.orders.single().executedAt)
    }

    @Test fun limitSellWithAndWithoutGap() {
        val start = accountOf(10.0, order(Side.SELL, OrderType.LIMIT, 105.0), positionen = listOf(holdingOf()))
        val a = runOnce(start, seriesOf(candleAt(timeOf("2026-03-02", 15), 100.0, 106.0, 99.0, 101.0)))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(105.0, a.orders.single().executedPrice, 1e-9)
        assertTrue(a.positions.isEmpty())
        val b = runOnce(start, seriesOf(candleAt(timeOf("2026-03-03", 9), 110.0, 111.0, 108.0, 109.0)))
        assertEquals(Pricing.bid(110.0, 20.0), b.orders.single().executedPrice, 1e-9)
    }

    // ------------------------------------------------------------ Stop

    @Test fun stopSellWithGap() {
        val start = accountOf(10.0, order(Side.SELL, OrderType.STOP, 95.0), positionen = listOf(holdingOf()))
        // Passed during trading: at the stop, with spread
        val a = runOnce(start, seriesOf(candleAt(timeOf("2026-03-02", 15), 96.0, 97.0, 94.0, 96.5)))
        assertEquals(Pricing.bid(95.0, 20.0), a.orders.single().executedPrice, 1e-9)
        // Open below the stop: the gap is at the user's expense
        val b = runOnce(start, seriesOf(candleAt(timeOf("2026-03-03", 9), 90.0, 92.0, 88.0, 91.0)))
        assertEquals(OrderStatus.FILLED, b.orders.single().status)
        assertEquals(Pricing.bid(90.0, 20.0), b.orders.single().executedPrice, 1e-9)
        assertEquals(timeOf("2026-03-03", 9), b.transactions.single { it.type == TxType.SELL }.ts)
        // Not reached
        val c = runOnce(start, seriesOf(candleAt(timeOf("2026-03-02", 15), 96.0, 99.0, 95.5, 98.0)))
        assertEquals(OrderStatus.OPEN, c.orders.single().status)
    }

    @Test fun stopBuyMirrored() {
        val start = accountOf(10_000.0, order(Side.BUY, OrderType.STOP, 105.0))
        val a = runOnce(start, seriesOf(candleAt(timeOf("2026-03-02", 15), 104.0, 106.0, 103.0, 105.5)))
        assertEquals(Pricing.ask(105.0, 20.0), a.orders.single().executedPrice, 1e-9)
        val b = runOnce(start, seriesOf(candleAt(timeOf("2026-03-03", 9), 110.0, 112.0, 109.0, 111.0)))
        assertEquals(Pricing.ask(110.0, 20.0), b.orders.single().executedPrice, 1e-9)
    }

    // ------------------------------------------------------------ Trailing stop

    @Test fun trailingStopNotTriggeredByOwnHigh() {
        val trailing = Trading.trailingStop(order(Side.SELL, OrderType.TRAILING_STOP, 0.0).copy(trailPct = 5.0), 100.0)
        assertEquals(95.0, trailing.limitPrice, 1e-9)
        val start = accountOf(10.0, trailing, positionen = listOf(holdingOf()))
        // High 110 would pull the stop to 104.50, the low 96 would be below it: still not triggered, because the
        // previous stop at 95 was not reached
        val erste = candleAt(timeOf("2026-03-02", 15), 100.0, 110.0, 96.0, 108.0)
        val a = runOnce(start, seriesOf(erste))
        assertEquals(OrderStatus.OPEN, a.orders.single().status)
        assertEquals(110.0, a.orders.single().trailRef, 1e-9)
        assertEquals(104.5, a.orders.single().limitPrice, 1e-9)
        // The next candle reaches the trailed stop
        val t2 = timeOf("2026-03-02", 15, 5)
        val b = runOnce(start, seriesOf(erste, candleAt(t2, 108.0, 109.0, 104.0, 105.0)))
        assertEquals(OrderStatus.FILLED, b.orders.single().status)
        assertEquals(t2, b.orders.single().executedAt)
        assertEquals(Pricing.bid(104.5, 20.0), b.orders.single().executedPrice, 1e-9)
    }

    @Test fun trailingStopPreviousStopFirst() {
        val trailing = Trading.trailingStop(order(Side.SELL, OrderType.TRAILING_STOP, 0.0).copy(trailPct = 5.0), 100.0)
        val start = accountOf(10.0, trailing, positionen = listOf(holdingOf()))
        // Low 94 reaches the previous stop 95, even if the candle then closes higher
        val a = runOnce(start, seriesOf(candleAt(timeOf("2026-03-02", 15), 99.0, 112.0, 94.0, 111.0)))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(Pricing.bid(95.0, 20.0), a.orders.single().executedPrice, 1e-9)
    }

    // ------------------------------------------------------------ Validity, trading hours

    @Test fun dayOrderExpires() {
        val tagesorder = order(Side.BUY, OrderType.LIMIT, 95.0, gueltig = Validity.DAY)
        val start = accountOf(10_000.0, tagesorder)
        val ablauf = start.orders.single().expiresAt
        assertEquals(timeOf("2026-03-02", 23), ablauf)
        // Not reached on the day of placement, but the next day: the order has then expired
        val morgen = seriesOf(candleAt(timeOf("2026-03-02", 16), 100.0, 101.0, 99.0, 100.0), candleAt(timeOf("2026-03-03", 10), 96.0, 96.0, 90.0, 91.0))
        val a = runOnce(start, morgen)
        assertEquals(OrderStatus.EXPIRED, a.orders.single().status)
        assertEquals(ablauf, a.orders.single().executedAt)
        assertTrue(a.positions.isEmpty())
        assertEquals(10_000.0, a.cash, 1e-9)
        // The same candles with an order without time limit
        assertEquals(OrderStatus.FILLED, runOnce(accountOf(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), morgen).orders.single().status)
        // Reached on the day of placement: executed
        val heute = runOnce(start, seriesOf(candleAt(timeOf("2026-03-02", 16), 96.0, 96.0, 90.0, 91.0)))
        assertEquals(OrderStatus.FILLED, heute.orders.single().status)
    }

    @Test fun outsideTradingHoursAndBeforePlacement() {
        val start = accountOf(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0))
        // No trading on Saturday and at 3 a.m.
        val a = runOnce(start, seriesOf(candleAt(timeOf("2026-03-03", 3), 90.0, 91.0, 89.0, 90.0)), bis = timeOf("2026-03-09", 12))
        assertEquals(OrderStatus.OPEN, a.orders.single().status)
        val b = runOnce(start, seriesOf(candleAt(timeOf("2026-03-07", 12), 90.0, 91.0, 89.0, 90.0)), bis = timeOf("2026-03-09", 12))
        assertEquals(OrderStatus.OPEN, b.orders.single().status)
        // Candles before the last run do not count
        val c = runOnce(start, seriesOf(candleAt(timeOf("2026-03-02", 9, 55), 90.0, 91.0, 89.0, 90.0), candleAt(timeOf("2026-03-02", 10), 90.0, 91.0, 89.0, 90.0)))
        assertEquals(OrderStatus.OPEN, c.orders.single().status)
    }

    // ------------------------------------------------------------ Order of execution and cash

    @Test fun saleFundsLaterBuyNotReverse() {
        fun start() = accountOf(
            5.0,
            order(Side.SELL, OrderType.LIMIT, 110.0, id = "vk", symbol = "AAA"),
            order(Side.BUY, OrderType.LIMIT, 50.0, stueck = 5.0, id = "kf", symbol = "BBB"),
            positionen = listOf(holdingOf("AAA")),
        )
        val frueh = timeOf("2026-03-02", 11)
        val spaet = timeOf("2026-03-02", 14)
        val hochA = { t: Long -> candleAt(t, 109.0, 112.0, 109.0, 111.0) }
        val tiefB = { t: Long -> candleAt(t, 51.0, 51.0, 48.0, 49.0) }
        // Sale at 11:00, purchase at 14:00: the proceeds are enough
        val a = runOnce(start(), mapOf("BBB" to Nachholen.Reihe(listOf(tiefB(spaet))), "AAA" to Nachholen.Reihe(listOf(hochA(frueh)))))
        assertEquals(OrderStatus.FILLED, a.orders.first { it.id == "vk" }.status)
        assertEquals(OrderStatus.FILLED, a.orders.first { it.id == "kf" }.status)
        assertEquals(spaet, a.positions.single().openedAt)
        // Purchase at 11:00, sale at 14:00: rejected with the timestamp of the candle
        val b = runOnce(start(), mapOf("AAA" to Nachholen.Reihe(listOf(hochA(spaet))), "BBB" to Nachholen.Reihe(listOf(tiefB(frueh)))))
        val kauf = b.orders.first { it.id == "kf" }
        assertEquals(OrderStatus.REJECTED, kauf.status)
        assertEquals(Err.NOT_ENOUGH_CASH, kauf.reason)
        assertEquals(frueh, kauf.executedAt)
        assertEquals(OrderStatus.FILLED, b.orders.first { it.id == "vk" }.status)
        assertTrue(b.positions.isEmpty())
        // Same candle: the sale does not pay for the purchase
        val c = runOnce(start(), mapOf("AAA" to Nachholen.Reihe(listOf(hochA(frueh))), "BBB" to Nachholen.Reihe(listOf(tiefB(frueh)))))
        assertEquals(OrderStatus.REJECTED, c.orders.first { it.id == "kf" }.status)
        assertEquals(OrderStatus.FILLED, c.orders.first { it.id == "vk" }.status)
    }

    @Test fun cashAndHoldingsAreInsufficient() {
        val t = timeOf("2026-03-02", 14)
        val a = runOnce(accountOf(100.0, order(Side.BUY, OrderType.LIMIT, 95.0)), seriesOf(candleAt(t, 96.0, 96.0, 94.0, 95.0)))
        assertEquals(OrderStatus.REJECTED, a.orders.single().status)
        assertEquals(Err.NOT_ENOUGH_CASH, a.orders.single().reason)
        assertEquals(t, a.orders.single().executedAt)
        assertEquals(100.0, a.cash, 1e-9)
        assertTrue(a.transactions.isEmpty())
        val b = runOnce(accountOf(100.0, order(Side.SELL, OrderType.STOP, 95.0)), seriesOf(candleAt(t, 96.0, 96.0, 94.0, 95.0)))
        assertEquals(OrderStatus.REJECTED, b.orders.single().status)
        assertEquals(Err.NOT_IN_DEPOT, b.orders.single().reason)
    }

    // ------------------------------------------------------------ Savings plans

    private fun planOf(uhrzeit: Int = -1) = SavingsPlan(
        "p1", "TEST", "Test", 100.0, 2, lastRun = timeOf("2026-02-02", 10), createdAt = timeOf("2026-01-10", 10),
        interval = PlanInterval.MONTHLY, invested = 100.0, executions = 1, uhrzeit = uhrzeit,
    )
    private val planSeit = timeOf("2026-02-03", 12)
    private val planJetzt = timeOf("2026-05-20", 12)
    // Dates on 2 March (Monday), 2 April (Thursday) and 2 May (Saturday, so Monday, 4 May)
    private val planKerzen = listOf(
        candleAt(timeOf("2026-02-20", 9), 45.0, 46.0, 44.0, 45.0),
        candleAt(timeOf("2026-03-02", 9), 50.0, 51.0, 49.0, 50.5),
        candleAt(timeOf("2026-03-02", 9, 5), 51.0, 52.0, 50.0, 51.0),
        candleAt(timeOf("2026-03-10", 9), 55.0, 56.0, 54.0, 55.0),
        candleAt(timeOf("2026-04-02", 9), 40.0, 41.0, 39.0, 40.0),
        candleAt(timeOf("2026-04-02", 15), 42.0, 43.0, 41.0, 42.0),
        candleAt(timeOf("2026-04-30", 9), 70.0, 71.0, 69.0, 70.0),
        candleAt(timeOf("2026-05-04", 9), 80.0, 81.0, 79.0, 80.0),
        candleAt(timeOf("2026-05-04", 15), 82.0, 83.0, 81.0, 82.0),
        candleAt(timeOf("2026-05-19", 9), 85.0, 86.0, 84.0, 85.0),
    )

    private fun savingsPlanRun(a: Account) = Nachholen.executePlan(a.copy(letzterLauf = planSeit), planSeit, planJetzt, mapOf("TEST" to Nachholen.Reihe(planKerzen)))

    @Test fun threeMissedSavingsPlanDatesIndividually() {
        val a = savingsPlanRun(Account(cash = 1_000.0, plans = listOf(planOf())))
        val kaeufe = a.transactions.filter { it.type == TxType.BUY }
        assertEquals(listOf(timeOf("2026-03-02", 9), timeOf("2026-04-02", 9), timeOf("2026-05-04", 9)), kaeufe.map { it.ts })
        // Ask price of the first candle from the date on
        assertEquals(listOf(50.0, 40.0, 80.0).map { Pricing.ask(it, 20.0) }, kaeufe.map { it.price })
        assertTrue(kaeufe.all { it.via == "PLAN" && kotlin.math.abs(it.qty * it.price - 100.0) < 1e-9 })
        val p = a.plans.single()
        assertEquals(4, p.executions)
        assertEquals(400.0, p.invested, 1e-9)
        assertEquals(timeOf("2026-05-04", 9), p.lastRun)
        assertEquals(700.0, a.cash, 1e-9)
        // Every purchase its own lot with its time
        assertEquals(kaeufe.map { it.ts }, a.positions.single().lots.map { it.ts })
        // No note about skipped dates, and the running cycle has nothing left to do afterwards
        assertTrue(a.transactions.none { it.tag == "PLAN_SKIPPED" })
        val danach = Trading.runPlans(a, mapOf("TEST" to Quote("TEST", price = 85.0, updatedAt = planJetzt)), planJetzt)
        assertSame(a, danach)
    }

    @Test fun dateOnWeekendAndWithTime() {
        // 2 May 2026 is a Saturday
        assertEquals(java.time.DayOfWeek.SATURDAY, LocalDate.parse("2026-05-02").dayOfWeek)
        val a = savingsPlanRun(Account(cash = 1_000.0, plans = listOf(planOf(uhrzeit = 14 * 60))))
        val kaeufe = a.transactions.filter { it.type == TxType.BUY }
        // With time 14:00: on 2 March there is no candle after it, so the next one (10 March); on 2 April the
        // candle at 15:00; the Saturday date falls on Monday morning
        assertEquals(listOf(timeOf("2026-03-10", 9), timeOf("2026-04-02", 15), timeOf("2026-05-04", 9)), kaeufe.map { it.ts })
        assertEquals(listOf(55.0, 42.0, 80.0).map { Pricing.ask(it, 20.0) }, kaeufe.map { it.price })
    }

    @Test fun savingsPlanWithoutCashOneNotePerDate() {
        val a = savingsPlanRun(Account(cash = 150.0, plans = listOf(planOf())))
        // First date bought, second and third fail; one note per date, even if further candles follow
        assertEquals(listOf(timeOf("2026-03-02", 9)), a.transactions.filter { it.type == TxType.BUY }.map { it.ts })
        val fehl = a.transactions.filter { it.tag == "PLAN_FAILED" }
        assertEquals(listOf(timeOf("2026-04-02", 9), timeOf("2026-05-04", 9)), fehl.map { it.ts })
        assertTrue(fehl.all { it.note == Err.NOT_ENOUGH_CASH && it.extra == 100.0 })
        assertEquals(2, a.plans.single().executions)
        assertEquals(timeOf("2026-05-04", 9), a.plans.single().lastFailed)
        assertEquals(50.0, a.cash, 1e-9)
    }

    @Test fun depositBeforeSavingsPlanOfSameDay() {
        val ez = Einzahlplan(betrag = 500.0, tag = 2, letzterMonat = Einzahlplaene.monthOf(timeOf("2026-02-02", 10)), erstellt = timeOf("2026-01-10", 10))
        val a = savingsPlanRun(Account(cash = 0.0, plans = listOf(planOf()), einzahlplan = ez))
        val einzahlungen = a.transactions.filter { it.type == TxType.DEPOSIT }
        // Three months, each at the start of its day
        assertEquals(listOf(timeOf("2026-03-02", 0), timeOf("2026-04-02", 0), timeOf("2026-05-02", 0)), einzahlungen.map { it.ts })
        assertTrue(einzahlungen.all { it.via == "PLAN" && it.amount == 500.0 })
        assertEquals(3, a.transactions.count { it.type == TxType.BUY })
        assertTrue(a.transactions.none { it.tag == "PLAN_FAILED" })
        assertEquals(Einzahlplaene.monthOf(timeOf("2026-05-02", 10)), a.einzahlplan!!.letzterMonat)
        assertEquals(3, a.einzahlplan!!.ausfuehrungen)
        assertEquals(1_200.0, a.cash, 1e-9)
        // The running cycle does not book any month twice afterwards
        assertSame(a, Einzahlplaene.executePlan(a, planJetzt))
    }

    @Test fun savingsPlanCatchesUpOnceDepositArrives() {
        // Deposit on the 5th, savings plan on the 2nd: the purchase fails on the 2nd and succeeds with the first candle after the deposit
        val ez = Einzahlplan(betrag = 500.0, tag = 5, letzterMonat = Einzahlplaene.monthOf(timeOf("2026-02-05", 10)), erstellt = timeOf("2026-01-10", 10))
        val a = savingsPlanRun(Account(cash = 0.0, plans = listOf(planOf()), einzahlplan = ez))
        val kaeufe = a.transactions.filter { it.type == TxType.BUY }
        assertEquals(timeOf("2026-03-10", 9), kaeufe.first().ts)
        assertEquals(timeOf("2026-03-02", 9), a.transactions.first { it.tag == "PLAN_FAILED" }.ts)
    }

    @Test fun planDate() {
        assertEquals(timeOf("2026-03-02", 0), Trading.planDate(planOf(), planJetzt))
        assertEquals(timeOf("2026-03-02", 14), Trading.planDate(planOf(uhrzeit = 14 * 60), planJetzt))
        assertEquals(0L, Trading.planDate(planOf(), timeOf("2026-02-20", 12)))
        assertEquals(0L, Trading.planDate(planOf().copy(paused = true), planJetzt))
        val woche = planOf().copy(interval = PlanInterval.WEEKLY)
        assertEquals(timeOf("2026-02-09", 0), Trading.planDate(woche, planJetzt))
    }

    // ------------------------------------------------------------ Nothing to do

    @Test fun missingCandlesLeaveEverythingAsIs() {
        val start = accountOf(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)).copy(plans = listOf(planOf()))
        assertSame(start, runOnce(start, emptyMap()))
        assertSame(start, runOnce(start, mapOf("TEST" to Nachholen.Reihe(emptyList()))))
        // Candles only for another security
        assertSame(start, runOnce(start, seriesOf(candleAt(timeOf("2026-03-02", 14), 90.0, 91.0, 89.0, 90.0), symbol = "XYZ")))
        // The running cycle then catches up one date as before and notes the others
        val live = Trading.runPlans(start.copy(cash = 1_000.0, orders = emptyList()), mapOf("TEST" to Quote("TEST", price = 85.0, updatedAt = planJetzt)), planJetzt)
        assertEquals(1, live.transactions.count { it.type == TxType.BUY })
        assertEquals(2.0, live.transactions.single { it.tag == "PLAN_SKIPPED" }.extra, 1e-9)
    }

    @Test fun noGapOrNoTimestampNothingHappens() {
        val start = accountOf(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0))
        val kerzen = seriesOf(candleAt(timeOf("2026-03-02", 10, 5), 90.0, 91.0, 89.0, 90.0))
        assertSame(start, Nachholen.executePlan(start, 0L, jetzt, kerzen))
        assertSame(start, Nachholen.executePlan(start, seit, seit + 10 * 60_000L, kerzen))
        assertFalse(Nachholen.isNeeded(start.copy(letzterLauf = 0L), jetzt))
        assertFalse(Nachholen.isNeeded(start, seit + 10 * 60_000L))
        assertTrue(Nachholen.isNeeded(start, seit + 20 * 60_000L))
        // Without an open order and without a running savings plan
        assertFalse(Nachholen.isNeeded(Account(cash = 5.0, letzterLauf = seit), jetzt))
        assertFalse(Nachholen.isNeeded(Account(letzterLauf = seit, plans = listOf(planOf().copy(paused = true))), jetzt))
        assertTrue(Nachholen.isNeeded(Account(letzterLauf = seit, plans = listOf(planOf())), jetzt))
        assertEquals(listOf("TEST"), Nachholen.allSymbols(start.copy(plans = listOf(planOf()))))
    }

    @Test fun oldStateWithoutTimestamp() {
        val a = Json { ignoreUnknownKeys = true }.decodeFromString(Account.serializer(), """{"cash":5.0,"lastMaintainDay":20000}""")
        assertEquals(0L, a.letzterLauf)
        assertEquals(20_000L, a.lastMaintainDay)
    }

    // ------------------------------------------------------------ Daily candles, gap

    @Test fun dailyCandlesWithDayHighAndLow() {
        val start = accountOf(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0))
        val bis = timeOf("2026-03-06", 12)
        fun daysOf(vararg k: Candle) = mapOf("TEST" to Nachholen.Reihe(k.toList(), tage = true))
        // Reached on Tuesday: the timestamp is the market close
        val a = Nachholen.executePlan(start, seit, bis, daysOf(candleAt(timeOf("2026-03-03", 9), 100.0, 101.0, 94.0, 99.0)))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(timeOf("2026-03-03", 23) - 1, a.orders.single().executedAt)
        assertEquals(95.0, a.orders.single().executedPrice, 1e-9)
        // The day of the last run and today do not count
        val b = Nachholen.executePlan(start, seit, bis, daysOf(candleAt(timeOf("2026-03-02", 9), 100.0, 101.0, 90.0, 99.0), candleAt(timeOf("2026-03-06", 9), 100.0, 101.0, 90.0, 99.0)))
        assertSame(start, b)
    }

    @Test fun gapAndDailyCandles() {
        val tag = 86_400_000L
        assertEquals("5m", Nachholen.intervalOf(0L, 20 * 60_000L))
        assertEquals("5m", Nachholen.intervalOf(0L, 55 * tag))
        assertEquals("1h", Nachholen.intervalOf(0L, 56 * tag))
        assertEquals("1h", Nachholen.intervalOf(0L, 700 * tag))
        assertEquals("1d", Nachholen.intervalOf(0L, 701 * tag))
        val minuten = (0 until 10).map { candleAt(it * 300_000L, 1.0, 1.0, 1.0, 1.0) }
        val tage = (0 until 10).map { candleAt(it * tag, 1.0, 1.0, 1.0, 1.0) }
        assertFalse(Nachholen.areDailyCandles(minuten, "5m"))
        assertTrue(Nachholen.areDailyCandles(tage, "5m"))
        assertTrue(Nachholen.areDailyCandles(emptyList(), "1d"))
        assertFalse(Nachholen.areDailyCandles(emptyList(), "1h"))
    }

    // ------------------------------------------------------------ Leveraged products

    private val turbo = Derivative("KO1", "TEST", "Test", DerivativeKind.KO_LONG, strike = 80.0, barrier = 85.0, ratio = 1.0, createdAt = aufgabe - 86_400_000L)
    private fun turboAccount(o: Order) = accountOf(10.0, o, positionen = listOf(Position("KO1", "Turbo", "TEST", 10.0, 20.0, aufgabe - 86_400_000L, turbo)))

    @Test fun knockOutProductWithoutTouchingBarrier() {
        // Price of the product: underlying minus strike. Limit 30 is reached at 111 in the underlying with spread
        val a = runOnce(turboAccount(order(Side.SELL, OrderType.LIMIT, 30.0, key = "KO1", produkt = turbo)), seriesOf(candleAt(timeOf("2026-03-02", 15), 105.0, 111.0, 104.0, 110.0)))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(30.0, a.orders.single().executedPrice, 1e-9)
        assertTrue(a.positions.isEmpty())
        // Stop at 12: underlying 91 falls below it, the barrier 85 stays untouched
        val b = runOnce(turboAccount(order(Side.SELL, OrderType.STOP, 12.0, key = "KO1", produkt = turbo)), seriesOf(candleAt(timeOf("2026-03-02", 15), 95.0, 96.0, 91.0, 92.0)))
        assertEquals(Pricing.bid(12.0, 50.0), b.orders.single().executedPrice, 1e-9)
    }

    @Test fun knockOutDuringPauseKeepsCurrentBehavior() {
        val start = turboAccount(order(Side.SELL, OrderType.LIMIT, 30.0, key = "KO1", produkt = turbo))
        // The first candle touches the barrier: from then on nothing more is caught up for the product
        val a = runOnce(start, seriesOf(candleAt(timeOf("2026-03-02", 15), 90.0, 91.0, 84.0, 90.0), candleAt(timeOf("2026-03-02", 16), 105.0, 115.0, 104.0, 110.0)))
        assertSame(start, a)
    }

    @Test fun factorCertificateOnlyOnDayOfLastState() {
        val tagNr = seit / 86_400_000L
        fun factorOf(refTag: Long) = Derivative("F1", "TEST", "Test", DerivativeKind.FACTOR_LONG, factor = 3.0, factorPrice = 10.0, factorRef = 100.0, factorRefTag = refTag, createdAt = aufgabe - 86_400_000L)
        fun start(d: Derivative) = accountOf(10.0, order(Side.SELL, OrderType.STOP, 9.0, key = "F1", produkt = d), positionen = listOf(Position("F1", "Faktor", "TEST", 10.0, 10.0, aufgabe - 86_400_000L, d)))
        // Underlying falls by 4 %: level 10 * (1 - 0.12) = 8.80, the stop at 9 is reached
        val k = candleAt(timeOf("2026-03-02", 15), 99.0, 99.0, 96.0, 97.0)
        val a = runOnce(start(factorOf(tagNr)), seriesOf(k))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(Pricing.bid(9.0, 50.0), a.orders.single().executedPrice, 1e-9)
        // State from an earlier day: the change of day is missing, the order stays open
        val alt = start(factorOf(tagNr - 1))
        assertSame(alt, runOnce(alt, seriesOf(k)))
    }
}
