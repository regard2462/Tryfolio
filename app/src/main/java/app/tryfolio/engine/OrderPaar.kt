package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Side

// Stop sell with profit target (0.78): two sell orders for the same shares, a stop below and a limit above
// the price, linked via Order.paar. If one is executed, the other is canceled. If both could have triggered in the same
// candle, the stop counts. Orders without paar (also all from older versions) stay single.
object OrderPaar {
    // Reason of the canceled order
    const val GRUND = "LINKED"

    // null if the pair can be placed like this. kurs: current price in euros (0 = unknown).
    fun fehler(stopp: Order, ziel: Order, kurs: Double = 0.0): String? = when {
        stopp.side != Side.SELL || ziel.side != Side.SELL || stopp.type != OrderType.STOP || ziel.type != OrderType.LIMIT -> Err.INVALID_LIMIT
        stopp.key != ziel.key || stopp.qty != ziel.qty -> Err.INVALID_QTY
        else -> Trading.orderError(stopp, kurs) ?: Trading.orderError(ziel, kurs)
            ?: Err.INVALID_LIMIT.takeIf { ziel.limitPrice <= stopp.limitPrice || (kurs > 0 && ziel.limitPrice <= kurs) }
    }

    // Create both orders linked, the stop first. On an error the account stays as it is.
    fun createEntry(account: Account, stopp: Order, ziel: Order): Account {
        if (fehler(stopp, ziel) != null || stopp.id == ziel.id) return account
        if (account.orders.any { it.id == stopp.id || it.id == ziel.id }) return account
        return Trading.placeOrder(Trading.placeOrder(account, stopp.copy(paar = ziel.id)), ziel.copy(paar = stopp.id))
    }

    // The still open counter order; null without a pair.
    fun contagionPartners(orders: List<Order>, o: Order): Order? =
        if (o.paar.isEmpty()) null else orders.firstOrNull { it.id == o.paar && it.status == OrderStatus.OPEN && it.paar == o.id }

    // After the execution of order id: cancel the open counter order.
    fun cancelPartnerOrder(account: Account, id: String, now: Long): Account {
        val o = account.orders.firstOrNull { it.id == id } ?: return account
        val p = contagionPartners(account.orders, o) ?: return account
        return account.copy(orders = account.orders.map {
            if (it.id == p.id) it.copy(status = OrderStatus.CANCELLED, executedAt = now, reason = GRUND) else it
        })
    }

    // Catch-up: the target waits if the linked stop is reached in the same candle (tief: low of the candle).
    fun doesStopTakePriority(orders: List<Order>, o: Order, tief: Double): Boolean {
        if (o.type != OrderType.LIMIT) return false
        val p = contagionPartners(orders, o) ?: return false
        return p.type == OrderType.STOP && tief <= p.limitPrice
    }

    // Transfer a changed quantity of one order to the open counter order.
    fun alignQuantity(account: Account, id: String): Account {
        val o = account.orders.firstOrNull { it.id == id } ?: return account
        val p = contagionPartners(account.orders, o) ?: return account
        if (p.qty == o.qty) return account
        return account.copy(orders = account.orders.map { if (it.id == p.id) it.copy(qty = o.qty) else it })
    }
}
