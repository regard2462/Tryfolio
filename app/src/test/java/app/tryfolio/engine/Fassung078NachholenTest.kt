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

    @Before fun vor() {
        zoneVorher = TimeZone.getDefault()
        zeitenVorher = MarketHours.zeiten
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        MarketHours.zeiten = MarketHours.DEUTSCHLAND
    }

    @After fun nach() {
        TimeZone.setDefault(zoneVorher)
        zeitenVorher?.let { MarketHours.zeiten = it }
    }

    private fun zeit(tag: String, stunde: Int, minute: Int = 0): Long =
        LocalDate.parse(tag).atTime(stunde, minute).atZone(zone).toInstant().toEpochMilli()

    private fun kerze(t: Long, auf: Double, hoch: Double, tief: Double, schluss: Double) = Candle(t, auf, hoch, tief, schluss)
    private fun reihe(vararg k: Candle, symbol: String = "TEST") = mapOf(symbol to Nachholen.Reihe(k.toList()))

    private val aufgabe = zeit("2026-03-02", 10)
    private val seit = zeit("2026-03-02", 10, 1)
    private val jetzt = zeit("2026-03-04", 12)

    private fun order(
        seite: Side, art: OrderType, marke: Double, stueck: Double = 10.0, id: String = "o1", symbol: String = "TEST",
        key: String = symbol, gueltig: Validity = Validity.GTC, produkt: Derivative? = null,
    ) = Order(id, key, "Test", symbol, seite, art, stueck, marke, createdAt = aufgabe, validity = gueltig, derivative = produkt)

    private fun konto(cash: Double, vararg orders: Order, positionen: List<Position> = emptyList()): Account =
        orders.fold(Account(cash = cash, positions = positionen, letzterLauf = seit)) { a, o -> Trading.placeOrder(a, o) }

    private fun bestand(symbol: String = "TEST", stueck: Double = 10.0, einstand: Double = 100.0) =
        Position(symbol, "Test", symbol, stueck, einstand, aufgabe - 86_400_000L)

    private fun lauf(a: Account, reihen: Map<String, Nachholen.Reihe>, bis: Long = jetzt) = Nachholen.ausfuehren(a, seit, bis, reihen)

    // ------------------------------------------------------------ Limit

    @Test fun limitKaufErreichtUndWiederDarueber() {
        val t = zeit("2026-03-02", 14, 5)
        val a = lauf(konto(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), reihe(
            kerze(zeit("2026-03-02", 14), 100.0, 101.0, 99.0, 100.0),
            kerze(t, 99.0, 99.0, 94.0, 96.0),
            kerze(zeit("2026-03-02", 14, 10), 97.0, 100.0, 97.0, 100.0),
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
        val live = Trading.runOrders(konto(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), mapOf("TEST" to Quote("TEST", price = 100.0, updatedAt = jetzt)), jetzt)
        assertEquals(OrderStatus.OPEN, live.orders.single().status)
    }

    @Test fun limitKaufNichtErreichtBleibtOffen() {
        // The ask price counts: 95.00 at the low is above the limit with the spread
        val a = lauf(konto(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), reihe(kerze(zeit("2026-03-02", 14), 100.0, 101.0, 95.0, 100.0)))
        assertEquals(OrderStatus.OPEN, a.orders.single().status)
        assertTrue(a.positions.isEmpty())
    }

    @Test fun kurslueckeUnterDasLimit() {
        val a = lauf(konto(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), reihe(kerze(zeit("2026-03-03", 9), 90.0, 93.0, 89.0, 92.0)))
        // Open below the limit: at the open, with spread
        assertEquals(Pricing.ask(90.0, 20.0), a.orders.single().executedPrice, 1e-9)
        assertEquals(zeit("2026-03-03", 9), a.orders.single().executedAt)
    }

    @Test fun limitVerkaufMitUndOhneLuecke() {
        val start = konto(10.0, order(Side.SELL, OrderType.LIMIT, 105.0), positionen = listOf(bestand()))
        val a = lauf(start, reihe(kerze(zeit("2026-03-02", 15), 100.0, 106.0, 99.0, 101.0)))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(105.0, a.orders.single().executedPrice, 1e-9)
        assertTrue(a.positions.isEmpty())
        val b = lauf(start, reihe(kerze(zeit("2026-03-03", 9), 110.0, 111.0, 108.0, 109.0)))
        assertEquals(Pricing.bid(110.0, 20.0), b.orders.single().executedPrice, 1e-9)
    }

    // ------------------------------------------------------------ Stop

    @Test fun stoppVerkaufMitLuecke() {
        val start = konto(10.0, order(Side.SELL, OrderType.STOP, 95.0), positionen = listOf(bestand()))
        // Passed during trading: at the stop, with spread
        val a = lauf(start, reihe(kerze(zeit("2026-03-02", 15), 96.0, 97.0, 94.0, 96.5)))
        assertEquals(Pricing.bid(95.0, 20.0), a.orders.single().executedPrice, 1e-9)
        // Open below the stop: the gap is at the user's expense
        val b = lauf(start, reihe(kerze(zeit("2026-03-03", 9), 90.0, 92.0, 88.0, 91.0)))
        assertEquals(OrderStatus.FILLED, b.orders.single().status)
        assertEquals(Pricing.bid(90.0, 20.0), b.orders.single().executedPrice, 1e-9)
        assertEquals(zeit("2026-03-03", 9), b.transactions.single { it.type == TxType.SELL }.ts)
        // Not reached
        val c = lauf(start, reihe(kerze(zeit("2026-03-02", 15), 96.0, 99.0, 95.5, 98.0)))
        assertEquals(OrderStatus.OPEN, c.orders.single().status)
    }

    @Test fun stoppKaufSpiegelbildlich() {
        val start = konto(10_000.0, order(Side.BUY, OrderType.STOP, 105.0))
        val a = lauf(start, reihe(kerze(zeit("2026-03-02", 15), 104.0, 106.0, 103.0, 105.5)))
        assertEquals(Pricing.ask(105.0, 20.0), a.orders.single().executedPrice, 1e-9)
        val b = lauf(start, reihe(kerze(zeit("2026-03-03", 9), 110.0, 112.0, 109.0, 111.0)))
        assertEquals(Pricing.ask(110.0, 20.0), b.orders.single().executedPrice, 1e-9)
    }

    // ------------------------------------------------------------ Trailing stop

    @Test fun trailingStoppLoestNichtDurchDasEigeneHochAus() {
        val trailing = Trading.trailingStop(order(Side.SELL, OrderType.TRAILING_STOP, 0.0).copy(trailPct = 5.0), 100.0)
        assertEquals(95.0, trailing.limitPrice, 1e-9)
        val start = konto(10.0, trailing, positionen = listOf(bestand()))
        // High 110 would pull the stop to 104.50, the low 96 would be below it: still not triggered, because the
        // previous stop at 95 was not reached
        val erste = kerze(zeit("2026-03-02", 15), 100.0, 110.0, 96.0, 108.0)
        val a = lauf(start, reihe(erste))
        assertEquals(OrderStatus.OPEN, a.orders.single().status)
        assertEquals(110.0, a.orders.single().trailRef, 1e-9)
        assertEquals(104.5, a.orders.single().limitPrice, 1e-9)
        // The next candle reaches the trailed stop
        val t2 = zeit("2026-03-02", 15, 5)
        val b = lauf(start, reihe(erste, kerze(t2, 108.0, 109.0, 104.0, 105.0)))
        assertEquals(OrderStatus.FILLED, b.orders.single().status)
        assertEquals(t2, b.orders.single().executedAt)
        assertEquals(Pricing.bid(104.5, 20.0), b.orders.single().executedPrice, 1e-9)
    }

    @Test fun trailingStoppBisherigerStoppZuerst() {
        val trailing = Trading.trailingStop(order(Side.SELL, OrderType.TRAILING_STOP, 0.0).copy(trailPct = 5.0), 100.0)
        val start = konto(10.0, trailing, positionen = listOf(bestand()))
        // Low 94 reaches the previous stop 95, even if the candle then closes higher
        val a = lauf(start, reihe(kerze(zeit("2026-03-02", 15), 99.0, 112.0, 94.0, 111.0)))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(Pricing.bid(95.0, 20.0), a.orders.single().executedPrice, 1e-9)
    }

    // ------------------------------------------------------------ Validity, trading hours

    @Test fun tagesorderVerfaellt() {
        val tagesorder = order(Side.BUY, OrderType.LIMIT, 95.0, gueltig = Validity.DAY)
        val start = konto(10_000.0, tagesorder)
        val ablauf = start.orders.single().expiresAt
        assertEquals(zeit("2026-03-02", 23), ablauf)
        // Not reached on the day of placement, but the next day: the order has then expired
        val morgen = reihe(kerze(zeit("2026-03-02", 16), 100.0, 101.0, 99.0, 100.0), kerze(zeit("2026-03-03", 10), 96.0, 96.0, 90.0, 91.0))
        val a = lauf(start, morgen)
        assertEquals(OrderStatus.EXPIRED, a.orders.single().status)
        assertEquals(ablauf, a.orders.single().executedAt)
        assertTrue(a.positions.isEmpty())
        assertEquals(10_000.0, a.cash, 1e-9)
        // The same candles with an order without time limit
        assertEquals(OrderStatus.FILLED, lauf(konto(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)), morgen).orders.single().status)
        // Reached on the day of placement: executed
        val heute = lauf(start, reihe(kerze(zeit("2026-03-02", 16), 96.0, 96.0, 90.0, 91.0)))
        assertEquals(OrderStatus.FILLED, heute.orders.single().status)
    }

    @Test fun ausserhalbDerHandelszeitenUndVorDerAufgabe() {
        val start = konto(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0))
        // No trading on Saturday and at 3 a.m.
        val a = lauf(start, reihe(kerze(zeit("2026-03-03", 3), 90.0, 91.0, 89.0, 90.0)), bis = zeit("2026-03-09", 12))
        assertEquals(OrderStatus.OPEN, a.orders.single().status)
        val b = lauf(start, reihe(kerze(zeit("2026-03-07", 12), 90.0, 91.0, 89.0, 90.0)), bis = zeit("2026-03-09", 12))
        assertEquals(OrderStatus.OPEN, b.orders.single().status)
        // Candles before the last run do not count
        val c = lauf(start, reihe(kerze(zeit("2026-03-02", 9, 55), 90.0, 91.0, 89.0, 90.0), kerze(zeit("2026-03-02", 10), 90.0, 91.0, 89.0, 90.0)))
        assertEquals(OrderStatus.OPEN, c.orders.single().status)
    }

    // ------------------------------------------------------------ Order of execution and cash

    @Test fun verkaufBezahltSpaeterenKaufNichtUmgekehrt() {
        fun start() = konto(
            5.0,
            order(Side.SELL, OrderType.LIMIT, 110.0, id = "vk", symbol = "AAA"),
            order(Side.BUY, OrderType.LIMIT, 50.0, stueck = 5.0, id = "kf", symbol = "BBB"),
            positionen = listOf(bestand("AAA")),
        )
        val frueh = zeit("2026-03-02", 11)
        val spaet = zeit("2026-03-02", 14)
        val hochA = { t: Long -> kerze(t, 109.0, 112.0, 109.0, 111.0) }
        val tiefB = { t: Long -> kerze(t, 51.0, 51.0, 48.0, 49.0) }
        // Sale at 11:00, purchase at 14:00: the proceeds are enough
        val a = lauf(start(), mapOf("BBB" to Nachholen.Reihe(listOf(tiefB(spaet))), "AAA" to Nachholen.Reihe(listOf(hochA(frueh)))))
        assertEquals(OrderStatus.FILLED, a.orders.first { it.id == "vk" }.status)
        assertEquals(OrderStatus.FILLED, a.orders.first { it.id == "kf" }.status)
        assertEquals(spaet, a.positions.single().openedAt)
        // Purchase at 11:00, sale at 14:00: rejected with the timestamp of the candle
        val b = lauf(start(), mapOf("AAA" to Nachholen.Reihe(listOf(hochA(spaet))), "BBB" to Nachholen.Reihe(listOf(tiefB(frueh)))))
        val kauf = b.orders.first { it.id == "kf" }
        assertEquals(OrderStatus.REJECTED, kauf.status)
        assertEquals(Err.NOT_ENOUGH_CASH, kauf.reason)
        assertEquals(frueh, kauf.executedAt)
        assertEquals(OrderStatus.FILLED, b.orders.first { it.id == "vk" }.status)
        assertTrue(b.positions.isEmpty())
        // Same candle: the sale does not pay for the purchase
        val c = lauf(start(), mapOf("AAA" to Nachholen.Reihe(listOf(hochA(frueh))), "BBB" to Nachholen.Reihe(listOf(tiefB(frueh)))))
        assertEquals(OrderStatus.REJECTED, c.orders.first { it.id == "kf" }.status)
        assertEquals(OrderStatus.FILLED, c.orders.first { it.id == "vk" }.status)
    }

    @Test fun guthabenUndBestandReichenNicht() {
        val t = zeit("2026-03-02", 14)
        val a = lauf(konto(100.0, order(Side.BUY, OrderType.LIMIT, 95.0)), reihe(kerze(t, 96.0, 96.0, 94.0, 95.0)))
        assertEquals(OrderStatus.REJECTED, a.orders.single().status)
        assertEquals(Err.NOT_ENOUGH_CASH, a.orders.single().reason)
        assertEquals(t, a.orders.single().executedAt)
        assertEquals(100.0, a.cash, 1e-9)
        assertTrue(a.transactions.isEmpty())
        val b = lauf(konto(100.0, order(Side.SELL, OrderType.STOP, 95.0)), reihe(kerze(t, 96.0, 96.0, 94.0, 95.0)))
        assertEquals(OrderStatus.REJECTED, b.orders.single().status)
        assertEquals(Err.NOT_IN_DEPOT, b.orders.single().reason)
    }

    // ------------------------------------------------------------ Savings plans

    private fun plan(uhrzeit: Int = -1) = SavingsPlan(
        "p1", "TEST", "Test", 100.0, 2, lastRun = zeit("2026-02-02", 10), createdAt = zeit("2026-01-10", 10),
        interval = PlanInterval.MONTHLY, invested = 100.0, executions = 1, uhrzeit = uhrzeit,
    )
    private val planSeit = zeit("2026-02-03", 12)
    private val planJetzt = zeit("2026-05-20", 12)
    // Dates on 2 March (Monday), 2 April (Thursday) and 2 May (Saturday, so Monday, 4 May)
    private val planKerzen = listOf(
        kerze(zeit("2026-02-20", 9), 45.0, 46.0, 44.0, 45.0),
        kerze(zeit("2026-03-02", 9), 50.0, 51.0, 49.0, 50.5),
        kerze(zeit("2026-03-02", 9, 5), 51.0, 52.0, 50.0, 51.0),
        kerze(zeit("2026-03-10", 9), 55.0, 56.0, 54.0, 55.0),
        kerze(zeit("2026-04-02", 9), 40.0, 41.0, 39.0, 40.0),
        kerze(zeit("2026-04-02", 15), 42.0, 43.0, 41.0, 42.0),
        kerze(zeit("2026-04-30", 9), 70.0, 71.0, 69.0, 70.0),
        kerze(zeit("2026-05-04", 9), 80.0, 81.0, 79.0, 80.0),
        kerze(zeit("2026-05-04", 15), 82.0, 83.0, 81.0, 82.0),
        kerze(zeit("2026-05-19", 9), 85.0, 86.0, 84.0, 85.0),
    )

    private fun planLauf(a: Account) = Nachholen.ausfuehren(a.copy(letzterLauf = planSeit), planSeit, planJetzt, mapOf("TEST" to Nachholen.Reihe(planKerzen)))

    @Test fun dreiVerpassteSparplantermineEinzeln() {
        val a = planLauf(Account(cash = 1_000.0, plans = listOf(plan())))
        val kaeufe = a.transactions.filter { it.type == TxType.BUY }
        assertEquals(listOf(zeit("2026-03-02", 9), zeit("2026-04-02", 9), zeit("2026-05-04", 9)), kaeufe.map { it.ts })
        // Ask price of the first candle from the date on
        assertEquals(listOf(50.0, 40.0, 80.0).map { Pricing.ask(it, 20.0) }, kaeufe.map { it.price })
        assertTrue(kaeufe.all { it.via == "PLAN" && kotlin.math.abs(it.qty * it.price - 100.0) < 1e-9 })
        val p = a.plans.single()
        assertEquals(4, p.executions)
        assertEquals(400.0, p.invested, 1e-9)
        assertEquals(zeit("2026-05-04", 9), p.lastRun)
        assertEquals(700.0, a.cash, 1e-9)
        // Every purchase its own lot with its time
        assertEquals(kaeufe.map { it.ts }, a.positions.single().lots.map { it.ts })
        // No note about skipped dates, and the running cycle has nothing left to do afterwards
        assertTrue(a.transactions.none { it.tag == "PLAN_SKIPPED" })
        val danach = Trading.runPlans(a, mapOf("TEST" to Quote("TEST", price = 85.0, updatedAt = planJetzt)), planJetzt)
        assertSame(a, danach)
    }

    @Test fun terminAmWochenendeUndMitUhrzeit() {
        // 2 May 2026 is a Saturday
        assertEquals(java.time.DayOfWeek.SATURDAY, LocalDate.parse("2026-05-02").dayOfWeek)
        val a = planLauf(Account(cash = 1_000.0, plans = listOf(plan(uhrzeit = 14 * 60))))
        val kaeufe = a.transactions.filter { it.type == TxType.BUY }
        // With time 14:00: on 2 March there is no candle after it, so the next one (10 March); on 2 April the
        // candle at 15:00; the Saturday date falls on Monday morning
        assertEquals(listOf(zeit("2026-03-10", 9), zeit("2026-04-02", 15), zeit("2026-05-04", 9)), kaeufe.map { it.ts })
        assertEquals(listOf(55.0, 42.0, 80.0).map { Pricing.ask(it, 20.0) }, kaeufe.map { it.price })
    }

    @Test fun sparplanOhneGuthabenJeTerminEinVermerk() {
        val a = planLauf(Account(cash = 150.0, plans = listOf(plan())))
        // First date bought, second and third fail; one note per date, even if further candles follow
        assertEquals(listOf(zeit("2026-03-02", 9)), a.transactions.filter { it.type == TxType.BUY }.map { it.ts })
        val fehl = a.transactions.filter { it.tag == "PLAN_FAILED" }
        assertEquals(listOf(zeit("2026-04-02", 9), zeit("2026-05-04", 9)), fehl.map { it.ts })
        assertTrue(fehl.all { it.note == Err.NOT_ENOUGH_CASH && it.extra == 100.0 })
        assertEquals(2, a.plans.single().executions)
        assertEquals(zeit("2026-05-04", 9), a.plans.single().lastFailed)
        assertEquals(50.0, a.cash, 1e-9)
    }

    @Test fun einzahlungVorSparplanDesselbenTages() {
        val ez = Einzahlplan(betrag = 500.0, tag = 2, letzterMonat = Einzahlplaene.monat(zeit("2026-02-02", 10)), erstellt = zeit("2026-01-10", 10))
        val a = planLauf(Account(cash = 0.0, plans = listOf(plan()), einzahlplan = ez))
        val einzahlungen = a.transactions.filter { it.type == TxType.DEPOSIT }
        // Three months, each at the start of its day
        assertEquals(listOf(zeit("2026-03-02", 0), zeit("2026-04-02", 0), zeit("2026-05-02", 0)), einzahlungen.map { it.ts })
        assertTrue(einzahlungen.all { it.via == "PLAN" && it.amount == 500.0 })
        assertEquals(3, a.transactions.count { it.type == TxType.BUY })
        assertTrue(a.transactions.none { it.tag == "PLAN_FAILED" })
        assertEquals(Einzahlplaene.monat(zeit("2026-05-02", 10)), a.einzahlplan!!.letzterMonat)
        assertEquals(3, a.einzahlplan!!.ausfuehrungen)
        assertEquals(1_200.0, a.cash, 1e-9)
        // The running cycle does not book any month twice afterwards
        assertSame(a, Einzahlplaene.ausfuehren(a, planJetzt))
    }

    @Test fun sparplanHoltNachSobaldDieEinzahlungDaIst() {
        // Deposit on the 5th, savings plan on the 2nd: the purchase fails on the 2nd and succeeds with the first candle after the deposit
        val ez = Einzahlplan(betrag = 500.0, tag = 5, letzterMonat = Einzahlplaene.monat(zeit("2026-02-05", 10)), erstellt = zeit("2026-01-10", 10))
        val a = planLauf(Account(cash = 0.0, plans = listOf(plan()), einzahlplan = ez))
        val kaeufe = a.transactions.filter { it.type == TxType.BUY }
        assertEquals(zeit("2026-03-10", 9), kaeufe.first().ts)
        assertEquals(zeit("2026-03-02", 9), a.transactions.first { it.tag == "PLAN_FAILED" }.ts)
    }

    @Test fun planTermin() {
        assertEquals(zeit("2026-03-02", 0), Trading.planTermin(plan(), planJetzt))
        assertEquals(zeit("2026-03-02", 14), Trading.planTermin(plan(uhrzeit = 14 * 60), planJetzt))
        assertEquals(0L, Trading.planTermin(plan(), zeit("2026-02-20", 12)))
        assertEquals(0L, Trading.planTermin(plan().copy(paused = true), planJetzt))
        val woche = plan().copy(interval = PlanInterval.WEEKLY)
        assertEquals(zeit("2026-02-09", 0), Trading.planTermin(woche, planJetzt))
    }

    // ------------------------------------------------------------ Nothing to do

    @Test fun fehlendeKerzenLassenAllesWieEsIst() {
        val start = konto(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0)).copy(plans = listOf(plan()))
        assertSame(start, lauf(start, emptyMap()))
        assertSame(start, lauf(start, mapOf("TEST" to Nachholen.Reihe(emptyList()))))
        // Candles only for another security
        assertSame(start, lauf(start, reihe(kerze(zeit("2026-03-02", 14), 90.0, 91.0, 89.0, 90.0), symbol = "XYZ")))
        // The running cycle then catches up one date as before and notes the others
        val live = Trading.runPlans(start.copy(cash = 1_000.0, orders = emptyList()), mapOf("TEST" to Quote("TEST", price = 85.0, updatedAt = planJetzt)), planJetzt)
        assertEquals(1, live.transactions.count { it.type == TxType.BUY })
        assertEquals(2.0, live.transactions.single { it.tag == "PLAN_SKIPPED" }.extra, 1e-9)
    }

    @Test fun ohneLueckeOderOhneZeitpunktGeschiehtNichts() {
        val start = konto(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0))
        val kerzen = reihe(kerze(zeit("2026-03-02", 10, 5), 90.0, 91.0, 89.0, 90.0))
        assertSame(start, Nachholen.ausfuehren(start, 0L, jetzt, kerzen))
        assertSame(start, Nachholen.ausfuehren(start, seit, seit + 10 * 60_000L, kerzen))
        assertFalse(Nachholen.noetig(start.copy(letzterLauf = 0L), jetzt))
        assertFalse(Nachholen.noetig(start, seit + 10 * 60_000L))
        assertTrue(Nachholen.noetig(start, seit + 20 * 60_000L))
        // Without an open order and without a running savings plan
        assertFalse(Nachholen.noetig(Account(cash = 5.0, letzterLauf = seit), jetzt))
        assertFalse(Nachholen.noetig(Account(letzterLauf = seit, plans = listOf(plan().copy(paused = true))), jetzt))
        assertTrue(Nachholen.noetig(Account(letzterLauf = seit, plans = listOf(plan())), jetzt))
        assertEquals(listOf("TEST"), Nachholen.symbole(start.copy(plans = listOf(plan()))))
    }

    @Test fun alterStandOhneZeitpunkt() {
        val a = Json { ignoreUnknownKeys = true }.decodeFromString(Account.serializer(), """{"cash":5.0,"lastMaintainDay":20000}""")
        assertEquals(0L, a.letzterLauf)
        assertEquals(20_000L, a.lastMaintainDay)
    }

    // ------------------------------------------------------------ Daily candles, gap

    @Test fun tageskerzenMitTageshochUndTief() {
        val start = konto(10_000.0, order(Side.BUY, OrderType.LIMIT, 95.0))
        val bis = zeit("2026-03-06", 12)
        fun tage(vararg k: Candle) = mapOf("TEST" to Nachholen.Reihe(k.toList(), tage = true))
        // Reached on Tuesday: the timestamp is the market close
        val a = Nachholen.ausfuehren(start, seit, bis, tage(kerze(zeit("2026-03-03", 9), 100.0, 101.0, 94.0, 99.0)))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(zeit("2026-03-03", 23) - 1, a.orders.single().executedAt)
        assertEquals(95.0, a.orders.single().executedPrice, 1e-9)
        // The day of the last run and today do not count
        val b = Nachholen.ausfuehren(start, seit, bis, tage(kerze(zeit("2026-03-02", 9), 100.0, 101.0, 90.0, 99.0), kerze(zeit("2026-03-06", 9), 100.0, 101.0, 90.0, 99.0)))
        assertSame(start, b)
    }

    @Test fun abstandUndTageskerzen() {
        val tag = 86_400_000L
        assertEquals("5m", Nachholen.intervall(0L, 20 * 60_000L))
        assertEquals("5m", Nachholen.intervall(0L, 55 * tag))
        assertEquals("1h", Nachholen.intervall(0L, 56 * tag))
        assertEquals("1h", Nachholen.intervall(0L, 700 * tag))
        assertEquals("1d", Nachholen.intervall(0L, 701 * tag))
        val minuten = (0 until 10).map { kerze(it * 300_000L, 1.0, 1.0, 1.0, 1.0) }
        val tage = (0 until 10).map { kerze(it * tag, 1.0, 1.0, 1.0, 1.0) }
        assertFalse(Nachholen.tageskerzen(minuten, "5m"))
        assertTrue(Nachholen.tageskerzen(tage, "5m"))
        assertTrue(Nachholen.tageskerzen(emptyList(), "1d"))
        assertFalse(Nachholen.tageskerzen(emptyList(), "1h"))
    }

    // ------------------------------------------------------------ Leveraged products

    private val turbo = Derivative("KO1", "TEST", "Test", DerivativeKind.KO_LONG, strike = 80.0, barrier = 85.0, ratio = 1.0, createdAt = aufgabe - 86_400_000L)
    private fun turboKonto(o: Order) = konto(10.0, o, positionen = listOf(Position("KO1", "Turbo", "TEST", 10.0, 20.0, aufgabe - 86_400_000L, turbo)))

    @Test fun knockOutProduktOhneBeruehrungDerSchwelle() {
        // Price of the product: underlying minus strike. Limit 30 is reached at 111 in the underlying with spread
        val a = lauf(turboKonto(order(Side.SELL, OrderType.LIMIT, 30.0, key = "KO1", produkt = turbo)), reihe(kerze(zeit("2026-03-02", 15), 105.0, 111.0, 104.0, 110.0)))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(30.0, a.orders.single().executedPrice, 1e-9)
        assertTrue(a.positions.isEmpty())
        // Stop at 12: underlying 91 falls below it, the barrier 85 stays untouched
        val b = lauf(turboKonto(order(Side.SELL, OrderType.STOP, 12.0, key = "KO1", produkt = turbo)), reihe(kerze(zeit("2026-03-02", 15), 95.0, 96.0, 91.0, 92.0)))
        assertEquals(Pricing.bid(12.0, 50.0), b.orders.single().executedPrice, 1e-9)
    }

    @Test fun knockOutInDerPauseBleibtBeimHeutigenVerhalten() {
        val start = turboKonto(order(Side.SELL, OrderType.LIMIT, 30.0, key = "KO1", produkt = turbo))
        // The first candle touches the barrier: from then on nothing more is caught up for the product
        val a = lauf(start, reihe(kerze(zeit("2026-03-02", 15), 90.0, 91.0, 84.0, 90.0), kerze(zeit("2026-03-02", 16), 105.0, 115.0, 104.0, 110.0)))
        assertSame(start, a)
    }

    @Test fun faktorZertifikatNurAmTagDesLetztenStands() {
        val tagNr = seit / 86_400_000L
        fun faktor(refTag: Long) = Derivative("F1", "TEST", "Test", DerivativeKind.FACTOR_LONG, factor = 3.0, factorPrice = 10.0, factorRef = 100.0, factorRefTag = refTag, createdAt = aufgabe - 86_400_000L)
        fun start(d: Derivative) = konto(10.0, order(Side.SELL, OrderType.STOP, 9.0, key = "F1", produkt = d), positionen = listOf(Position("F1", "Faktor", "TEST", 10.0, 10.0, aufgabe - 86_400_000L, d)))
        // Underlying falls by 4 %: level 10 * (1 - 0.12) = 8.80, the stop at 9 is reached
        val k = kerze(zeit("2026-03-02", 15), 99.0, 99.0, 96.0, 97.0)
        val a = lauf(start(faktor(tagNr)), reihe(k))
        assertEquals(OrderStatus.FILLED, a.orders.single().status)
        assertEquals(Pricing.bid(9.0, 50.0), a.orders.single().executedPrice, 1e-9)
        // State from an earlier day: the change of day is missing, the order stays open
        val alt = start(faktor(tagNr - 1))
        assertSame(alt, lauf(alt, reihe(k)))
    }
}
