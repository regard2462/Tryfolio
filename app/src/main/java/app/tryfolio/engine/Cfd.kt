package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Quote
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType

// CFDs gibt es in der App nicht mehr (Handel und Anzeige sind entfernt). Alte Staende und Sicherungen koennen noch offene
// Positionen enthalten (Account.cfds, TxType.CFD); sie werden beim ersten Lauf glattgestellt, damit nichts gebunden bleibt
// und nichts abstuerzt. Ergebnis je Position: Menge mal Kursdifferenz zum letzten bekannten Kurs, ohne Spanne und ohne
// Steuer; ohne Kurs zum Einstand, also ohne Ergebnis. Das Guthaben faellt dabei nie unter null.
object Cfd {
    const val TAG_ABWICKLUNG = "CFD_CLOSE"

    fun abwickeln(account: Account, quotes: Map<String, Quote>, now: Long): Account {
        if (account.cfds.isEmpty()) return account
        var cash = account.cash
        var tx = account.transactions
        for (c in account.cfds) {
            val q = quotes[c.symbol]
            val nativ = q?.nativePrice?.takeIf { it.isFinite() && it > 0.0 } ?: q?.price?.takeIf { it.isFinite() && it > 0.0 }
            val fx = if (q != null && q.nativePrice.isFinite() && q.nativePrice > 0.0 && q.price.isFinite() && q.price > 0.0) q.price / q.nativePrice else 1.0
            val roh = if (nativ == null) 0.0 else c.qty * (if (c.long) nativ - c.openNative else c.openNative - nativ) * fx
            val gewinn = if (roh.isFinite()) roh else 0.0
            val neu = Trading.kasse(maxOf(0.0, cash + gewinn))
            tx = Trading.kuerzen(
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
