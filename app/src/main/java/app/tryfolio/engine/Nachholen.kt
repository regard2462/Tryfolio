package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Derivative
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Side
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.market.Symbols
import kotlin.math.max
import kotlin.math.min

// After a pause of the app, catches up on what was due in the meantime: limit, stop and trailing orders, savings plans
// and the monthly deposit. Calculated candle by candle in time order across all securities, so that cash balance
// and holdings are correct at every point in time; the bookings carry the time of the candle. Where a candle does not reveal
// the order of the prices, the one less favorable for the user applies. For a security without candles nothing changes;
// what is still open afterwards is handled by runOrders and runPlans with the current price.
object Nachholen {

    // The running tick covers shorter pauses.
    const val MIN_LUECKE_MS = 15 * 60_000L

    private const val TAG_MS = 86_400_000L
    private const val STUNDE_MS = 3_600_000L
    private const val NIE = Long.MAX_VALUE

    // Candles of a security in EUR, ascending. tage: daily candles; they count with day high and low at market close.
    data class Reihe(val kerzen: List<Candle>, val tage: Boolean = false)

    // Securities with an open limit, stop or trailing order or a running savings plan.
    fun allSymbols(account: Account): List<String> =
        (account.orders.filter { it.status == OrderStatus.OPEN && it.type != OrderType.MARKET }.map { it.symbol } +
            account.plans.filter { !it.paused }.map { it.symbol }).filter { it.isNotBlank() }.distinct()

    // Without a remembered last run (first start with this version) nothing is caught up.
    fun isNeeded(account: Account, now: Long): Boolean =
        account.letzterLauf > 0L && now - account.letzterLauf >= MIN_LUECKE_MS && allSymbols(account).isNotEmpty()

    // Finest candle interval the price source delivers for the whole pause: 5 minutes for almost 60 days, hours
    // for almost two years, otherwise days.
    fun intervalOf(seit: Long, now: Long): String = when {
        now - seit <= 55 * TAG_MS -> "5m"
        now - seit <= 700 * TAG_MS -> "1h"
        else -> "1d"
    }

    // Whether the delivered candles are daily candles (some sources only know these), measured by the average interval.
    fun areDailyCandles(kerzen: List<Candle>, intervall: String): Boolean {
        if (kerzen.size < 3) return intervall == "1d"
        val abstaende = kerzen.zipWithNext { a, b -> b.t - a.t }.sorted()
        return abstaende[abstaende.size / 2] >= 20 * STUNDE_MS
    }

    // kerze null: monthly deposit of month monat.
    private class Ereignis(val ts: Long, val symbol: String, val kerze: Candle?, val tage: Boolean, val monat: Int)

    // Open due date of a savings plan. vermerkt: the failure is already in the bookings; folge: the due date after it
    // (0 = not yet determined).
    private class PlanStand(val termin: Long, var folge: Long = 0L, var vermerkt: Boolean = false)

    // seit: last run of the tick. reihen: candles per security, only for securities to be caught up. fx: euros per
    // unit of the trading currency per underlying, for strike and barrier of the leveraged products.
    fun executePlan(
        account: Account,
        seit: Long,
        now: Long,
        reihen: Map<String, Reihe>,
        spread: Trading.Spread = Trading.Spread(),
        allowance: Double = 0.0,
        rate: Double = Pricing.RATE,
        fx: Map<String, Double> = emptyMap(),
        respectHours: Boolean = true,
        kostenbasis: KostenbasisMethode = KostenbasisMethode.FIFO,
    ): Account {
        if (seit <= 0L || now - seit < MIN_LUECKE_MS) return account
        val betroffen = allSymbols(account).toSet()
        val zone = MarketHours.zone
        fun dayFrom(ts: Long): java.time.LocalDate = java.time.Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()
        val ersterTag = dayFrom(seit)
        val heute = dayFrom(now)

        val ereignisse = ArrayList<Ereignis>()
        for ((symbol, reihe) in reihen) {
            if (symbol !in betroffen) continue
            val fenster = MarketHours.windowFor(Symbols.typeOf(symbol), false)
            for (k in reihe.kerzen) {
                if (!(k.open > 0.0 && k.high > 0.0 && k.low > 0.0 && k.close > 0.0) || !(k.open + k.high + k.low + k.close).isFinite()) continue
                if (!reihe.tage) {
                    // A candle that began before the last run contains prices the tick has already seen
                    if (k.t in seit..now) ereignisse += Ereignis(k.t, symbol, k, false, 0)
                } else {
                    // Only full days of the pause; today is left to the current price
                    val tag = dayFrom(k.t)
                    if (!tag.isAfter(ersterTag) || !tag.isBefore(heute)) continue
                    val schluss = if (fenster != null) tag.atTime(MarketHours.closingTimeOn(fenster, tag)).atZone(zone).toInstant().toEpochMilli()
                        else tag.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                    ereignisse += Ereignis(schluss - 1, symbol, k, true, 0)
                }
            }
        }
        if (ereignisse.isEmpty()) return account

        // Deposits whose day lay in the pause, at the start of that day: so they come before the savings plan of the same day
        account.einzahlplan?.let { plan ->
            val termine = Einzahlplaene.dueMonths(plan, now).map { it to Einzahlplaene.dateOfEvent(plan.tag, it) }
            if (termine.all { it.second in (seit + 1)..now }) termine.forEach { (m, t) -> ereignisse += Ereignis(t, "", null, false, m) }
        }
        ereignisse.sortBy { it.ts }

        var acc = account
        val gesperrt = HashSet<String>()
        val planStaende = HashMap<String, PlanStand>()
        var i = 0
        while (i < ereignisse.size) {
            val ts = ereignisse[i].ts
            var j = i
            while (j < ereignisse.size && ereignisse[j].ts == ts) j++
            val gruppe = ereignisse.subList(i, j)
            i = j
            acc = expireStaleOrders(acc, ts)
            for (e in gruppe) if (e.kerze == null) acc = Einzahlplaene.bookEntry(acc, e.monat, ts)
            // At the same instant first everything that needs cash: a sale does not pay for a purchase of the same candle
            for (e in gruppe) {
                val k = e.kerze ?: continue
                acc = runSavingsPlans(acc, e, k, now, spread, planStaende)
                acc = orders(acc, e, k, Side.BUY, spread, allowance, rate, fx[e.symbol] ?: 1.0, respectHours, gesperrt, kostenbasis)
            }
            for (e in gruppe) {
                val k = e.kerze ?: continue
                acc = orders(acc, e, k, Side.SELL, spread, allowance, rate, fx[e.symbol] ?: 1.0, respectHours, gesperrt, kostenbasis)
            }
        }
        return expireStaleOrders(acc, now)
    }

    // Expired orders lapse at their expiry, not at the time of catching up.
    private fun expireStaleOrders(account: Account, bis: Long): Account {
        if (account.orders.none { it.status == OrderStatus.OPEN && it.expiresAt in 1..bis }) return account
        return account.copy(orders = account.orders.map {
            if (it.status == OrderStatus.OPEN && it.expiresAt in 1..bis) it.copy(status = OrderStatus.EXPIRED, executedAt = it.expiresAt, reason = Err.EXPIRED)
            else it
        })
    }

    private fun dueDateOrNever(plan: SavingsPlan, now: Long): Long = Trading.planDate(plan, now).takeIf { it > 0L } ?: NIE

    // Each due date of a savings plan separately, at the ask price of the first candle from the due date (daily candle: closing price).
    // If the cash is not enough, a note per due date goes into the bookings; the purchase is retried with
    // every candle until the next due date, as the running tick does.
    private fun runSavingsPlans(konto: Account, e: Ereignis, k: Candle, now: Long, spread: Trading.Spread, staende: HashMap<String, PlanStand>): Account {
        var acc = konto
        for (p in konto.plans) {
            if (p.symbol != e.symbol || p.paused) continue
            var plan = p
            var stand = staende.getOrPut(plan.id) { PlanStand(dueDateOrNever(plan, now)) }
            if (stand.termin > e.ts) continue
            if (stand.vermerkt) {
                if (stand.folge == 0L) stand.folge = dueDateOrNever(plan.copy(lastRun = stand.termin), now)
                if (stand.folge <= e.ts) {
                    // The next due date is here: the failed one counts as past
                    plan = plan.copy(lastRun = stand.termin)
                    val neu = plan
                    acc = acc.copy(plans = acc.plans.map { if (it.id == neu.id) neu else it })
                    stand = PlanStand(stand.folge)
                    staende[plan.id] = stand
                }
            }
            val preis = Pricing.ask(if (e.tage) k.close else k.open, spread.stockBps)
            val res = Trading.buy(acc, plan.symbol, plan.name, plan.symbol, plan.amount / preis, preis, null, e.ts, fee = 0.0, via = "PLAN")
            val id = plan.id
            val betrag = plan.amount
            if (res.ok) {
                acc = res.account.copy(plans = res.account.plans.map {
                    if (it.id == id) it.copy(lastRun = e.ts, invested = it.invested + betrag, executions = it.executions + 1, lastFailed = 0L) else it
                })
                staende.remove(id)
            } else if (!stand.vermerkt) {
                stand.vermerkt = true
                val tx = Transaction(
                    id = Trading.newId("plan", e.ts), ts = e.ts, type = TxType.PLAN,
                    title = plan.name, symbol = plan.symbol, tag = "PLAN_FAILED", note = res.error ?: Err.NOT_ENOUGH_CASH, extra = betrag,
                )
                acc = acc.copy(
                    plans = acc.plans.map { if (it.id == id) it.copy(lastFailed = e.ts) else it },
                    transactions = Trading.trimDown(acc.transactions + tx),
                )
            }
        }
        return acc
    }

    // Price of the product at open, low and high of the candle. null if it cannot be derived safely from the candle:
    // sold options, knock-out within the candle, expiry, factor certificates from the next day change or on
    // a reset. The order then stays untouched for the rest of the pause.
    private fun productCandle(d: Derivative?, k: Candle, ts: Long, fx: Double, rate: Double): Triple<Double, Double, Double>? {
        val hoch = maxOf(k.high, k.open, k.close)
        val tief = minOf(k.low, k.open, k.close)
        if (d == null) return Triple(k.open, tief, hoch)
        if (d.isKnockedOut || d.verkauft || d.expiry in 1..ts + STUNDE_MS) return null
        if (d.kind.isKnockout && (Pricing.isKnockedOut(d, tief, fx) || Pricing.isKnockedOut(d, hoch, fx))) return null
        if (d.kind.isFactor) {
            if (d.factorRef <= 0.0 || d.factorRefTag <= 0L || ts / TAG_MS != d.factorRefTag) return null
            val schlecht = if (d.factor > 0) tief else hoch
            if (d.factor * (schlecht / d.factorRef - 1.0) <= -(1.0 - Pricing.RESET_REST)) return null
        }
        val auf = Pricing.price(d, k.open, ts, fx, rate)
        val a = Pricing.price(d, tief, ts, fx, rate)
        val b = Pricing.price(d, hoch, ts, fx, rate)
        if (!(auf > 0.0 && a > 0.0 && b > 0.0) || !(auf + a + b).isFinite()) return null
        // Short products and puts are high when the underlying is low
        return Triple(auf, min(a, b), max(a, b))
    }

    // Open orders of one side at the value of the candle. Limit: at the limit, on an open beyond it at
    // the open. Stop: at the stop, on a price gap at the open. Trailing stop: first the previous stop against the
    // unfavorable extreme, then trail with the favorable one; the open counts in advance, because it certainly came first.
    private fun orders(
        konto: Account, e: Ereignis, k: Candle, seite: Side, spread: Trading.Spread, allowance: Double, rate: Double,
        fx: Double, respectHours: Boolean, gesperrt: HashSet<String>, kostenbasis: KostenbasisMethode,
    ): Account {
        var acc = konto
        val kauf = seite == Side.BUY
        for (o0 in konto.orders) {
            if (o0.status != OrderStatus.OPEN || o0.symbol != e.symbol || o0.side != seite || o0.type == OrderType.MARKET || o0.id in gesperrt) continue
            val o = acc.orders.firstOrNull { it.id == o0.id && it.status == OrderStatus.OPEN } ?: continue
            // Only prices after the order was placed
            if (if (e.tage) MarketHours.dayStart(e.ts) <= o.createdAt else k.t < o.createdAt) continue
            // For held leveraged products the state of the position applies, not the one when the order was placed
            val deriv = acc.positions.firstOrNull { it.key == o.key }?.derivative ?: o.derivative
            val produkt = productCandle(deriv, k, e.ts, fx, rate)
            if (produkt == null) { gesperrt += o.id; continue }
            val (auf, tief, hoch) = produkt
            val bps = spread.forProduct(deriv)
            fun priceWithSpread(mitte: Double) = Pricing.withSpread(mitte, bps, kauf)
            val handel = !respectHours || MarketHours.isOpen(Symbols.typeOf(o.symbol), deriv != null, e.ts)
            // Execution price; 0 = not triggered
            var kurs = 0.0
            when (o.type) {
                OrderType.LIMIT -> if (handel && !OrderPaar.doesStopTakePriority(acc.orders, o, tief)) {
                    if (kauf) { if (priceWithSpread(tief) <= o.limitPrice) kurs = min(o.limitPrice, priceWithSpread(auf)) }
                    else if (priceWithSpread(hoch) >= o.limitPrice) kurs = max(o.limitPrice, priceWithSpread(auf))
                }
                OrderType.STOP -> if (handel) {
                    if (kauf) { if (hoch >= o.limitPrice) kurs = priceWithSpread(max(o.limitPrice, auf)) }
                    else if (tief <= o.limitPrice) kurs = priceWithSpread(min(o.limitPrice, auf))
                }
                OrderType.TRAILING_STOP -> {
                    val faktor = if (kauf) 1.0 + o.trailPct / 100.0 else 1.0 - o.trailPct / 100.0
                    val bezug = when {
                        o.trailRef <= 0 -> auf
                        kauf -> min(o.trailRef, auf)
                        else -> max(o.trailRef, auf)
                    }
                    val stopp = bezug * faktor
                    val erreicht = handel && (if (kauf) hoch >= stopp else tief <= stopp)
                    val neu = if (erreicht) bezug else if (kauf) min(bezug, tief) else max(bezug, hoch)
                    if (neu != o.trailRef || neu * faktor != o.limitPrice) {
                        acc = acc.copy(orders = acc.orders.map { if (it.id == o.id) it.copy(trailRef = neu, limitPrice = neu * faktor) else it })
                    }
                    if (erreicht) kurs = priceWithSpread(if (kauf) max(stopp, auf) else min(stopp, auf))
                }
                OrderType.MARKET -> {}
            }
            if (!(kurs > 0.0) || !kurs.isFinite()) continue

            val res = if (kauf) Trading.buy(acc, o.key, o.name, o.symbol, o.qty, kurs, deriv, e.ts, note = o.note, via = Trading.VIA_ORDER)
                else Trading.sell(acc, o.key, o.qty, kurs, e.ts, allowance = allowance, note = o.note, via = Trading.VIA_ORDER, kostenbasis = kostenbasis)
            acc = if (res.ok) {
                OrderPaar.cancelPartnerOrder(res.account.copy(orders = res.account.orders.map {
                    if (it.id == o.id) it.copy(status = OrderStatus.FILLED, executedAt = e.ts, executedPrice = kurs) else it
                }), o.id, e.ts)
            } else {
                acc.copy(orders = acc.orders.map {
                    if (it.id == o.id) it.copy(status = OrderStatus.REJECTED, executedAt = e.ts, reason = res.error ?: "") else it
                })
            }
        }
        return acc
    }
}
