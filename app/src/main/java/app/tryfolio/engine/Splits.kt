package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Derivative
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import kotlin.math.abs

// Stock splits in the practice portfolio. Yahoo retroactively converts old prices and dividends to the new share count;
// so that portfolio value, cost basis, orders and alerts match, a split is applied to everything attached to the security:
// share count times ratio, cost basis, limit and stop prices, alert marks and watchlist prices divided by the ratio.
// Derivatives on the security get, as with real issuers, adjusted strikes, thresholds and
// subscription ratios, their price stays the same. Only what existed before the split counts; transferred positions
// only from the transfer on, because the broker has already booked the split there. Each split is booked once
// (booking SPLIT on the split day), a second call changes nothing.
object Splits {
    private const val TAG = 86_400_000L

    // t start of the split day; zaehler:nenner as at Yahoo, 10:1 means one share becomes ten.
    data class Split(val t: Long, val zaehler: Double, val nenner: Double) {
        val verhaeltnis: Double get() = zaehler / nenner
        val text: String get() = "${numberFrom(zaehler)}:${numberFrom(nenner)}"

        private fun numberFrom(x: Double) = if (x == Math.rint(x)) x.toLong().toString() else x.toString()
    }

    fun isSplitBooked(account: Account, symbol: String, s: Split): Boolean =
        account.transactions.any { it.type == TxType.SPLIT && it.symbol == symbol && it.ts / TAG == s.t / TAG }

    fun applyTo(account: Account, symbol: String, name: String, s: Split, txId: String): Account {
        val r = s.verhaeltnis
        if (!r.isFinite() || r <= 0.0 || abs(r - 1.0) < 1e-9 || isSplitBooked(account, symbol, s)) return account
        var betroffen = false

        val positionen = account.positions.map { p ->
            val d = p.derivative
            when {
                d == null && p.key == symbol && p.openedAt < s.t && (p.importedAt < s.t || account.transactions.any { it.posKey == symbol && it.importedAt > 0 }) -> {
                    // Shares that were added only after the split are already in new units; likewise transfers after the
                    // split whose booking carries the old purchase date (importedAt)
                    val nachSplitUebernommen = account.transactions
                        .filter { it.posKey == symbol && it.type == TxType.BUY && it.importedAt >= s.t && it.ts < s.t }.sumOf { it.qty }
                    val danach = account.transactions.filter { it.posKey == symbol && it.ts >= s.t }
                        .sumOf { it.bestandsDelta } + nachSplitUebernommen
                    val alt = (p.qty - danach).coerceAtLeast(0.0)
                    val qty = alt * r + (p.qty - alt)
                    betroffen = true
                    // Lots do not carry the transfer time: with a mixed holding the cost basis counts as one lot
                    val posten = if (p.lots.isEmpty() || nachSplitUebernommen > 0) emptyList() else Posten.split(p.lots, r, s.t)
                    if (qty > 0) p.copy(qty = qty, avgPrice = p.invested / qty, lots = posten) else p
                }
                d != null && d.underlying == symbol && d.createdAt < s.t -> { betroffen = true; p.copy(derivative = derivativeOf(d, r)) }
                else -> p
            }
        }
        val orders = account.orders.map { o ->
            val d = o.derivative
            when {
                o.status != OrderStatus.OPEN || o.createdAt >= s.t -> o
                d == null && o.key == symbol -> { betroffen = true; o.copy(qty = o.qty * r, limitPrice = o.limitPrice / r, trailRef = o.trailRef / r) }
                d != null && d.underlying == symbol -> { betroffen = true; o.copy(derivative = derivativeOf(d, r)) }
                else -> o
            }
        }
        val alarme = account.alerts.map { a ->
            if (a.symbol != symbol || a.createdAt >= s.t) a
            else { betroffen = true; a.copy(target = a.target / r, referencePrice = a.referencePrice / r) }
        }
        val watch = account.watchMeta[symbol]?.let { m ->
            val neu = m.copy(
                price = if (m.addedAt < s.t) m.price / r else m.price,
                firstPrice = if (m.firstAddedAt in 1 until s.t) m.firstPrice / r else m.firstPrice,
            )
            if (neu != m) betroffen = true
            account.watchMeta + (symbol to neu)
        } ?: account.watchMeta
        val hebelWatch = Watchlisten.splitLeverageProducts(account, symbol, r, s.t)
        if (hebelWatch !== account) betroffen = true
        if (!betroffen) return account

        val pos = positionen.firstOrNull { it.key == symbol && it.derivative == null }
        val tx = Transaction(
            id = txId, ts = s.t, type = TxType.SPLIT, title = name, subtitle = s.text, qty = pos?.qty ?: 0.0,
            symbol = symbol, key = symbol, tag = "SPLIT", extra = r,
        )
        // Shares that cover sold calls, in new units
        return StillhalterDepot.split(
            hebelWatch.copy(positions = positionen, orders = orders, alerts = alarme, watchMeta = watch, transactions = account.transactions + tx), symbol, r,
        )
    }

    // The value of a derivative stays the same: strike and threshold divided by r, subscription ratio divided by r (a certificate
    // then refers to r times as many new shares), reference price of factor certificates divided by r.
    private fun derivativeOf(d: Derivative, r: Double): Derivative =
        d.copy(strike = d.strike / r, barrier = d.barrier / r, ratio = d.ratio / r, factorRef = d.factorRef / r)
}
