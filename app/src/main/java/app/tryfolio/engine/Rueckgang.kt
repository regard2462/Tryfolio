package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.TxType
import kotlin.math.abs

// Largest drawdown of the portfolio in percent (negative, 0 without a drawdown), without deposits and withdrawals. Analytics and widget
// show the value from Portfolio Performance (period Max, drawdownFromCurve): time-weighted curve from prices and bookings with
// cash. The recorded history only applies as long as this curve is missing (no prices loaded).
object Rueckgang {

    private const val TAG = 86_400_000L

    // The recorded history begins more than two days after the first booking.
    fun gapIn(acc: Account): Boolean {
        val erste = acc.transactions.minOfOrNull { it.ts } ?: return false
        val beginn = acc.history.firstOrNull()?.ts ?: Long.MAX_VALUE
        return beginn > erste + 2 * TAG
    }

    // Start of the calculation if the oldest bookings are missing: the first booking is a sale, a portfolio transfer or
    // a transferred position (initial holding). Otherwise null.
    fun incompleteSince(acc: Account): Long? {
        val erste = acc.transactions.minByOrNull { it.ts } ?: return null
        val fehlt = (erste.type == TxType.SELL && !erste.verkaufteOption) || erste.tag == "TRANSFER_IN" || erste.via.startsWith("IMPORT")
        return if (fehlt) erste.ts else null
    }

    fun recordedCapital(acc: Account): Double {
        val fluesse = acc.transactions.mapNotNull { t -> Performanceanalyse.externalFlow(t).takeIf { it != 0.0 }?.let { t.ts to it } }
        return Performanceanalyse.maxDrawdownPercent(acc.history.map { it.ts to it.value }, fluesse)
    }

    // wertpapiere: value of the securities over time as for the performance tool; null if nothing can be computed.
    fun drawdownFromCurve(wertpapiere: List<Pair<Long, Double>>, acc: Account, jetzt: Long): Double? {
        val e = Performanceanalyse.calculate(wertpapiere, acc.transactions, acc.cash, 0L, jetzt) ?: return null
        return -abs(e.maxRueckgang) * 100.0
    }

    // Key as long as neither bookings nor holdings change.
    fun keyOf(acc: Account): String =
        "${acc.transactions.size}|${acc.positions.size}|${acc.positions.sumOf { it.qty }}|${acc.cash}|${gapIn(acc)}"
}
