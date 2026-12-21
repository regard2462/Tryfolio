package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Bindung
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Lot
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.Position
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.isOption
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

// Sold options in the practice portfolio (0.77). A sold option is in the portfolio with a negative quantity, the premium
// flows into the cash balance on sale, the value of the position is a liability. Nothing is sold uncovered:
// sold calls tie up shares of the underlying (one per unit), the highest possible payment at expiry ties up
// cash. With spreads the bought leg covers the sold one, only what is at most payable at expiry is tied
// up; the free cash thereby drops by exactly the highest possible loss. Tax as for option writing:
// the premium is income when received, buyback and settlement at expiry are negative income (general pot).
object StillhalterDepot {

    const val TAG_OEFFNEN = "SELL_OPEN"
    const val TAG_RUECKKAUF = "BUY_CLOSE"
    // Stock sale if the cash balance does not carry the settlement at expiry.
    const val VIA_AUSGLEICH = "SETTLE_COVER"

    // A leg for the cover calculation: quantity (sold negative), call or put, strike in the trading currency,
    // subscription ratio (units per share).
    data class Option(val stueck: Double, val call: Boolean, val strike: Double, val ratio: Double = 1.0)

    // A leg of a strategy to be set up: stueck > 0 buy, < 0 sell to open; derivative null = stock.
    // preis: ask price on buying, bid price on selling (EUR per unit).
    data class Bein(val key: String, val name: String, val symbol: String, val stueck: Double, val derivative: Derivative?, val preis: Double)

    // Shares that sold calls need beyond the bought calls.
    fun requiredShares(optionen: List<Option>): Double = max(0.0, -optionen.filter { it.call }.sumOf { it.stueck / it.ratio })

    // Highest payment at expiry in the trading currency if aktien shares count too (at expiry they are worth the
    // price). The payoff is piecewise linear, the low is at zero or a strike. null = unlimited.
    fun maximumPayment(optionen: List<Option>, aktien: Double): Double? {
        val steigung = optionen.filter { it.call }.sumOf { it.stueck / it.ratio } + aktien
        if (steigung < -1e-9) return null
        fun valueFor(s: Double) = aktien * s + optionen.sumOf { o ->
            o.stueck * (if (o.call) max(0.0, s - o.strike) else max(0.0, o.strike - s)) / o.ratio
        }
        val tief = (listOf(0.0) + optionen.map { it.strike }).minOf { valueFor(it) }
        return max(0.0, -tief)
    }

    fun optionsOf(positionen: List<Position>, gruppe: String): List<Option> = positionen.mapNotNull { p ->
        val d = p.derivative ?: return@mapNotNull null
        if (gruppe.isBlank() || d.gruppe != gruppe || !d.kind.isOption) null
        else Option(p.qty, d.kind == DerivativeKind.CALL, d.strike, d.ratio)
    }

    fun groupFor(account: Account, gruppe: String): List<Position> =
        if (gruppe.isBlank()) emptyList() else account.positions.filter { it.derivative?.gruppe == gruppe }

    fun averageLink(account: Account, gruppe: String): Bindung? = account.bindungen.firstOrNull { it.gruppe == gruppe }

    // Recalculate a group's tie-up after a change of its legs. Without a sold option it is dropped. null if
    // the group would then be uncovered: more shares needed than tied up, unlimited payment or too little free cash
    // for a higher tie-up.
    fun rebindGroup(account: Account, gruppe: String): Account? {
        if (gruppe.isBlank()) return account
        val b = averageLink(account, gruppe)
        val opt = optionsOf(account.positions, gruppe)
        if (opt.none { it.stueck < 0 }) return if (b == null) account else account.copy(bindungen = account.bindungen - b)
        if (b == null) return null
        val bedarf = requiredShares(opt)
        if (bedarf > b.stueck + 1e-9) return null
        val zahlung = maximumPayment(opt, bedarf) ?: return null
        val neu = b.copy(betrag = zahlung, stueck = bedarf)
        val acc = account.copy(bindungen = account.bindungen.map { if (it.gruppe == gruppe) neu else it })
        if (neu.cash > b.cash + 0.005 && acc.frei < -0.005) return null
        return acc
    }

    // Tie-ups without an open sold option (e.g. after merging two backups) are dropped.
    fun tidyUp(account: Account): Account {
        val offen = account.positions.filter { it.verkauft }.mapNotNull { it.derivative?.gruppe }.toSet()
        val bleibt = account.bindungen.filter { it.gruppe in offen }.distinctBy { it.gruppe }
        return if (bleibt.size == account.bindungen.size) account else account.copy(bindungen = bleibt)
    }

    // Are all tied-up shares still in the portfolio? (E.g. after merging with transferred sales.)
    fun areSharesCovered(account: Account): Boolean = account.bindungen.map { it.symbol }.distinct().all { s ->
        (account.positions.firstOrNull { it.key == s && it.derivative == null }?.qty ?: 0.0) >= account.boundShares(s) - 1e-9
    }

    // Tied-up shares follow a split (an option then refers to r new shares).
    fun split(account: Account, symbol: String, r: Double): Account =
        if (account.bindungen.none { it.symbol == symbol }) account
        else account.copy(bindungen = account.bindungen.map { if (it.symbol == symbol) it.copy(stueck = it.stueck * r) else it })

    // Update the exchange rate of the tie-ups with fresh prices.
    fun updateFxRates(account: Account, fx: (String) -> Double?): Account {
        if (account.bindungen.isEmpty()) return account
        var geaendert = false
        val neu = account.bindungen.map { b ->
            val f = fx(b.symbol)?.takeIf { it.isFinite() && it > 0 } ?: return@map b
            if (abs(f - b.fx) < 1e-12) b else { geaendert = true; b.copy(fx = f) }
        }
        return if (geaendert) account.copy(bindungen = neu) else account
    }

    // ------------------------------------------------------------ Trading

    // Sale to open: qty units (positive) at the bid price preis. eroeffnen checks the cover.
    fun openShortOption(
        account: Account, key: String, name: String, symbol: String, qty: Double, preis: Double, derivative: Derivative,
        now: Long, fee: Double = Trading.FEE, allowance: Double = 0.0,
    ): TradeResult {
        if (!qty.isFinite() || qty <= 0.0) return TradeResult(account, Err.INVALID_QTY)
        if (qty != floor(qty)) return TradeResult(account, Err.WHOLE_PIECES)
        if (!preis.isFinite() || preis <= 0.0) return TradeResult(account, Err.NO_PRICE)
        if (!fee.isFinite() || fee < 0) return TradeResult(account, Err.INVALID_FEE)
        if (!derivative.verkauft || !derivative.kind.isOption || !Derivatives.tradable(derivative, now)) return TradeResult(account, Err.NOT_TRADABLE)
        val existing = account.positions.firstOrNull { it.key == key }
        if (existing != null && !existing.verkauft) return TradeResult(account, Err.NOT_TRADABLE)
        val praemie = qty * preis
        if (!praemie.isFinite()) return TradeResult(account, Err.TOO_LARGE)
        if (account.cash + praemie < fee) return TradeResult(account, Err.FEE_NOT_COVERED)
        val lot = Lot(-qty, preis, now, fee)
        val positions = if (existing == null) {
            account.positions + Position(key, name, symbol, -qty, preis, now, derivative, lots = listOf(lot))
        } else account.positions.map {
            if (it.key != key) it else {
                val menge = it.qty - qty
                it.copy(qty = menge, avgPrice = (it.invested - praemie) / menge, lots = Posten.addToIt(it, lot))
            }
        }
        // The premium is income when received, the fee reduces it
        val taxed = Tax.apply(account.tax, praemie - fee, Tax.Kind.GENERAL, allowance, now)
        val tx = Transaction(
            id = Trading.newId("tx", now), ts = now, type = TxType.SELL, title = name, amount = praemie - taxed.tax,
            qty = qty, price = preis, symbol = symbol, tax = taxed.tax, fee = fee, key = key, tag = TAG_OEFFNEN, derivative = derivative,
        )
        var acc = account.copy(
            cash = Trading.cashPosition(account.cash + praemie - taxed.tax), positions = positions,
            transactions = Trading.trimDown(account.transactions + tx), tax = taxed.state,
        )
        if (fee > 0) acc = Trading.addFee(acc, fee, now, name, symbol)
        return TradeResult(acc)
    }

    // Buyback of qty units (positive) at the ask price preis. The group's tie-up drops accordingly; the free
    // cash must not fall below the previous level because of it.
    fun buyBackOption(
        account: Account, key: String, qty: Double, preis: Double, now: Long, fee: Double = Trading.FEE,
        allowance: Double = 0.0, via: String = "",
    ): TradeResult = buyBackInternal(account, key, qty, preis, now, fee, allowance, via, pruefeKasse = true)

    private fun buyBackInternal(
        account: Account, key: String, qty: Double, preis: Double, now: Long, fee: Double,
        allowance: Double, via: String, pruefeKasse: Boolean,
    ): TradeResult {
        val pos = account.positions.firstOrNull { it.key == key } ?: return TradeResult(account, Err.NOT_IN_DEPOT)
        val d = pos.derivative
        if (d == null || !pos.verkauft) return TradeResult(account, Err.NOT_TRADABLE)
        if (!qty.isFinite() || qty <= 0.0) return TradeResult(account, Err.INVALID_QTY)
        if (qty > -pos.qty + 1e-9) return TradeResult(account, Err.NOT_ENOUGH_PIECES)
        if (!preis.isFinite() || preis <= 0.0) return TradeResult(account, Err.NO_PRICE)
        if (!fee.isFinite() || fee < 0) return TradeResult(account, Err.INVALID_FEE)
        val kosten = qty * preis
        if (!kosten.isFinite()) return TradeResult(account, Err.TOO_LARGE)
        // Lots as amounts, oldest first
        val ab = Posten.lotRemoval(Posten.von(pos).map { it.copy(qty = -it.qty) }, qty)
        val realized = ab.kosten - kosten
        val taxed = Tax.apply(account.tax, -(kosten + fee), Tax.Kind.GENERAL, allowance, now)
        if (pruefeKasse && account.cash - kosten - taxed.tax - fee < -0.005) return TradeResult(account, Err.NOT_ENOUGH_CASH)
        val rest = -pos.qty - qty
        val positions = if (rest <= 1e-9) account.positions.filter { it.key != key }
        else account.positions.map {
            if (it.key != key) it else it.copy(qty = -rest, avgPrice = Posten.lotCostBasis(ab.rest).takeIf { e -> e > 0 } ?: it.avgPrice, lots = ab.rest.map { l -> l.copy(qty = -l.qty) })
        }
        val tx = Transaction(
            id = Trading.newId("tx", now), ts = now, type = TxType.BUY, title = pos.name, amount = -kosten - taxed.tax,
            qty = qty, price = preis, symbol = pos.symbol, tax = taxed.tax, realized = realized, fee = fee,
            key = key, tag = TAG_RUECKKAUF, via = via, derivative = d,
        )
        var acc = account.copy(
            cash = Trading.cashPosition(account.cash - kosten - taxed.tax), positions = positions,
            transactions = Trading.trimDown(account.transactions + tx), tax = taxed.state,
            orders = if (rest <= 1e-9) account.orders.map {
                if (it.key == key && it.status == OrderStatus.OPEN) it.copy(status = OrderStatus.CANCELLED, executedAt = now, reason = Err.PRODUCT_GONE) else it
            } else account.orders,
        )
        if (fee > 0) acc = Trading.addFee(acc, fee, now, pos.name, pos.symbol)
        acc = rebindGroup(acc, d.gruppe) ?: acc
        if (pruefeKasse && acc.frei < minOf(0.0, account.frei) - 0.005) return TradeResult(account, Err.NOT_ENOUGH_CASH)
        return TradeResult(acc)
    }

    // Set up a strategy in one go, all or nothing: sold options to open, bought options, the
    // stock leg. Sold calls first cover free shares in the portfolio, only the rest is bought; without a sold call
    // the stock leg is bought entirely. Short selling of stocks and uncovered options are rejected.
    // gruppe: ID of the group (already in the products of the legs), fx: euros per unit of the trading currency.
    fun openStrategy(
        account: Account, beine: List<Bein>, gruppe: String, fx: Double, now: Long, fee: Double = Trading.FEE, allowance: Double = 0.0,
    ): TradeResult {
        if (beine.isEmpty() || beine.any { !it.stueck.isFinite() || it.stueck == 0.0 }) return TradeResult(account, Err.INVALID_QTY)
        if (beine.any { !it.preis.isFinite() || it.preis <= 0.0 }) return TradeResult(account, Err.NO_PRICE)
        val aktie = beine.filter { it.derivative == null }
        if (aktie.any { it.stueck < 0 }) return TradeResult(account, Err.LEERVERKAUF)
        val symbol = beine.first().symbol
        val opt = beine.mapNotNull { b -> b.derivative?.let { Option(b.stueck, it.kind == DerivativeKind.CALL, it.strike, it.ratio) } }
        val verkauft = opt.any { it.stueck < 0 }
        val aktienBein = aktie.sumOf { it.stueck }
        val bedarf = requiredShares(opt)
        val vorhanden = account.positions.firstOrNull { it.key == symbol && it.derivative == null }
        val frei = max(0.0, (vorhanden?.qty ?: 0.0) - account.boundShares(symbol))
        // If the shares are already in the portfolio, they are only tied up
        val kaufen = if (bedarf > 0) max(0.0, aktienBein - frei) else aktienBein
        if (bedarf > frei + kaufen + 1e-9) return TradeResult(account, Err.UNGEDECKT)
        val zahlung = if (verkauft) maximumPayment(opt, bedarf) ?: return TradeResult(account, Err.UNGEDECKT) else 0.0
        if (verkauft && !(fx.isFinite() && fx > 0)) return TradeResult(account, Err.NO_PRICE)

        var acc = account
        // First the sales, the premium is then available for the purchases
        for (b in beine) {
            val d = b.derivative ?: continue
            if (b.stueck > 0) continue
            val r = openShortOption(acc, b.key, b.name, b.symbol, -b.stueck, b.preis, d, now, fee, allowance)
            if (!r.ok) return TradeResult(account, r.error, extra = r.extra)
            acc = r.account
        }
        for (b in beine) {
            if (b.derivative == null || b.stueck < 0) continue
            val r = Trading.buy(acc, b.key, b.name, b.symbol, b.stueck, b.preis, b.derivative, now, fee)
            if (!r.ok) return TradeResult(account, r.error, extra = r.extra)
            acc = r.account
        }
        if (kaufen > 1e-9) {
            val b = aktie.first()
            val r = Trading.buy(acc, b.key, b.name, b.symbol, kaufen, b.preis, null, now, fee)
            if (!r.ok) return TradeResult(account, r.error, extra = r.extra)
            acc = r.account
        }
        if (verkauft) {
            val bis = beine.mapNotNull { it.derivative?.expiry }.maxOrNull() ?: 0L
            acc = acc.copy(bindungen = acc.bindungen + Bindung(gruppe, symbol, zahlung, fx, bedarf, bis))
        }
        if (acc.frei < -0.005) return TradeResult(account, Err.NOT_ENOUGH_CASH)
        return TradeResult(acc)
    }

    // Close all legs of a group, all or nothing: first buy back the sold options (the tie-up
    // is dropped), then sell the bought ones. Cash and free balance are only counted after all legs, so that a
    // spread in the money can be closed with the proceeds of the opposite leg.
    fun closeGroup(
        account: Account, gruppe: String, preis: (Position) -> Double, now: Long, fee: Double = Trading.FEE, allowance: Double = 0.0,
    ): TradeResult {
        val beine = groupFor(account, gruppe).filter { !it.isKnockedOut }
        if (beine.isEmpty()) return TradeResult(account, Err.NOT_IN_DEPOT)
        var acc = account
        for (p in beine.sortedBy { !it.verkauft }) {
            val r = if (p.verkauft) {
                buyBackInternal(acc, p.key, -p.qty, preis(p), now, fee, allowance, "", pruefeKasse = false)
            } else {
                val puffer = if (acc.cash < 0.0) -acc.cash else 0.0
                val s = Trading.sell(if (puffer > 0.0) acc.copy(cash = acc.cash + puffer) else acc, p.key, p.qty, preis(p), now, fee, allowance)
                if (s.ok && puffer > 0.0) s.copy(account = s.account.copy(cash = Trading.cashPosition(s.account.cash - puffer))) else s
            }
            if (!r.ok) return TradeResult(account, r.error, extra = r.extra)
            acc = r.account
        }
        if (acc.cash < -0.005 || acc.frei < minOf(0.0, account.frei) - 0.005) return TradeResult(account, Err.NOT_ENOUGH_CASH)
        return TradeResult(acc)
    }

    // If the cash balance after the settlement of a sold option at expiry is not enough, shares of the underlying are sold at the
    // bid price until it carries again (for covered calls the ones just freed up).
    // The tax on a price gain can tear a hole again, hence at most three rounds.
    internal fun settleStrategy(account: Account, symbol: String, geldkurs: Double, now: Long, allowance: Double, kostenbasis: KostenbasisMethode = KostenbasisMethode.FIFO): Account {
        var acc = account
        repeat(3) {
            if (acc.cash >= 0.0 || !(geldkurs > 0.0)) return acc
            val pos = acc.positions.firstOrNull { it.key == symbol && it.derivative == null } ?: return acc
            val frei = pos.qty - acc.boundShares(symbol)
            if (frei <= 1e-9) return acc
            val menge = minOf(frei, (-acc.cash + Trading.FEE) / geldkurs)
            val r = Trading.sell(acc, pos.key, menge, geldkurs, now, allowance = allowance, via = VIA_AUSGLEICH, kostenbasis = kostenbasis)
            if (!r.ok) return acc
            acc = r.account
        }
        return acc
    }
}
