package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Side
import app.tryfolio.data.TxType
import app.tryfolio.data.isKnockout
import kotlin.math.abs

// Own transactions in the price chart of a security (since 5.91): purchases, sales and dividends as marks on their day,
// plus horizontal lines for cost basis, open limit and stop orders, price alerts and the KO barriers of own
// knock-outs on the security. All prices in EUR like the chart prices; derivatives themselves set no marks.
object EigeneMarken {

    enum class Art { KAUF, VERKAUF, DIVIDENDE }

    // One mark per day and type: time of the first booking, units and amount combined, average price (0 for
    // dividends).
    data class Marke(val t: Long, val art: Art, val stueck: Double, val betrag: Double, val kurs: Double)

    enum class LinienArt { EINSTAND, LIMIT, STOPP, ALARM, KO }

    // ziel: limit sale linked with a stop (profit target), in the chart "Ziel" instead of "Limit" (879)
    data class Linie(val art: LinienArt, val preis: Double, val ziel: Boolean = false)

    data class Ergebnis(val marken: List<Marke>, val linien: List<Linie>) {
        val leer: Boolean get() = marken.isEmpty() && linien.isEmpty()
    }

    private const val TAG = 86_400_000L

    // Marks and lines for symbol. fx: rates per euro as in ExchangeRates; tagVon assigns a point in time to its
    // trading day (in the app the exchange time).
    fun forItem(account: Account, symbol: String, fx: Map<String, Double>, tagVon: (Long) -> Long = { Math.floorDiv(it, TAG) }): Ergebnis {
        val buchungen = account.transactions.filter { t ->
            t.symbol == symbol && t.derivative == null && (t.key.isEmpty() || t.key == symbol) &&
                (t.type == TxType.BUY || t.type == TxType.SELL || t.type == TxType.DIVIDEND)
        }
        val marken = buchungen.groupBy { tagVon(it.ts) to it.type }.map { (k, l) ->
            val art = when (k.second) { TxType.BUY -> Art.KAUF; TxType.SELL -> Art.VERKAUF; else -> Art.DIVIDENDE }
            val stueck = l.sumOf { it.qty }
            if (art == Art.DIVIDENDE) Marke(l.minOf { it.ts }, art, stueck, l.sumOf { it.amount }, 0.0)
            else {
                val betrag = l.sumOf { it.qty * it.price }
                Marke(l.minOf { it.ts }, art, stueck, betrag, if (stueck > 0) betrag / stueck else 0.0)
            }
        }.sortedBy { it.t }

        val linien = ArrayList<Linie>()
        account.positions.firstOrNull { it.key == symbol && it.derivative == null && it.qty > 0 && it.avgPrice > 0 }
            ?.let { linien += Linie(LinienArt.EINSTAND, it.avgPrice) }
        account.orders.filter { it.status == OrderStatus.OPEN && it.derivative == null && it.key == symbol && it.limitPrice > 0 }.forEach { o ->
            when (o.type) {
                OrderType.LIMIT -> linien += Linie(LinienArt.LIMIT, o.limitPrice, ziel = o.paar.isNotEmpty() && o.side == Side.SELL)
                OrderType.STOP, OrderType.TRAILING_STOP -> linien += Linie(LinienArt.STOPP, o.limitPrice)
                OrderType.MARKET -> {}
            }
        }
        // Daily alerts have no price mark
        account.alerts.filter { it.symbol == symbol && it.tagesProzent <= 0 && it.target > 0 && it.ausgeloestAm == 0L }.forEach { linien += Linie(LinienArt.ALARM, it.target) }
        account.positions.forEach { p ->
            val d = p.derivative ?: return@forEach
            if (d.underlying != symbol || !d.kind.isKnockout || d.isKnockedOut || d.barrier <= 0 || p.qty <= 0) return@forEach
            val rate = ExchangeRates.rate(d.ccy, fx) ?: return@forEach
            linien += Linie(LinienArt.KO, d.barrier / rate)
        }
        // Identical lines only once
        val einmal = linien.fold(ArrayList<Linie>()) { acc, l ->
            if (acc.none { it.art == l.art && abs(it.preis - l.preis) < 1e-9 }) acc += l
            acc
        }
        return Ergebnis(marken, einmal)
    }

    // Marks on the day of t, e.g. for the text under the crosshair.
    fun snappedToDay(marken: List<Marke>, t: Long, tagVon: (Long) -> Long = { Math.floorDiv(it, TAG) }): List<Marke> {
        val tag = tagVon(t)
        return marken.filter { tagVon(it.t) == tag }
    }
}
