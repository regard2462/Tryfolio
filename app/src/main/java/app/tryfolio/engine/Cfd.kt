package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Quote
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType

// CFDs no longer exist in the app (trading and display are removed). Old saves and backups may still contain open
// positions (Account.cfds, TxType.CFD); they are closed out on the first run so that nothing remains tied up
// and nothing crashes. Result per position: quantity times price difference to the last known price, without spread and without
// tax; without a price at cost basis, so without a result. The balance never falls below zero in the process.
object Cfd {
    const val TAG_ABWICKLUNG = "CFD_CLOSE"

    fun settleCfds(account: Account, quotes: Map<String, Quote>, now: Long): Account {
        if (account.cfds.isEmpty()) return account
        var cash = account.cash
        var tx = account.transactions
        for (c in account.cfds) {
            val q = quotes[c.symbol]
            val nativ = q?.nativePrice?.takeIf { it.isFinite() && it > 0.0 } ?: q?.price?.takeIf { it.isFinite() && it > 0.0 }
            val fx = if (q != null && q.nativePrice.isFinite() && q.nativePrice > 0.0 && q.price.isFinite() && q.price > 0.0) q.price / q.nativePrice else 1.0
            val roh = if (nativ == null) 0.0 else c.qty * (if (c.long) nativ - c.openNative else c.openNative - nativ) * fx
            val gewinn = if (roh.isFinite()) roh else 0.0
            val neu = Trading.cashPosition(maxOf(0.0, cash + gewinn))
            tx = Trading.trimDown(
                tx + Transaction(
                    id = Trading.newId("tx", now), ts = now, type = TxType.CFD, title = c.name, amount = neu - cash, qty = c.qty,
                    price = nativ ?: c.openNative, symbol = c.symbol, key = c.id, tag = TAG_ABWICKLUNG, realized = gewinn,
                    via = if (c.long) "LONG" else "SHORT",
                ),
            )
            cash = neu
        }
        return account.copy(cash = cash, cfds = emptyList(), transactions = tx)
    }
}
