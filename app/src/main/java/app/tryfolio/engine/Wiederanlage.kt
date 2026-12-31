package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType

// With and without reinvestment of dividends (0.81), retrospective and hypothetical: each dividend received (net) buys
// further shares of the same stock at the closing price of its day, which later bring dividends themselves. Without reinvestment
// the money stays as a balance. The holding without the dividends is the same in both cases and cancels out: only the
// difference is computed. Not counted are dividends that the app has already actually reinvested (they are in the
// holding), positions with a stock split (share count and price do not match) and positions that are no longer in the
// portfolio.
object Wiederanlage {

    // One point of the difference: value of the additional shares minus the dividends as a balance, in euros.
    class Ergebnis(
        val ohne: Double,          // Dividends as a balance (sum, net)
        val mit: Double,           // Value of the additional shares today
        val verlauf: List<Pair<Long, Double>>,
        val positionen: Int,
        val ausgelassen: Int,
    ) {
        val unterschied: Double get() = mit - ohne
        // Difference in percent of the dividends
        val aufschlag: Double? get() = if (ohne > 0) unterschied / ohne else null
    }

    // Price at or before t (reihe ascending), null before that.
    internal fun priceOnDay(reihe: List<Pair<Long, Double>>, t: Long): Double? {
        var lo = 0
        var hi = reihe.size - 1
        var r = -1
        while (lo <= hi) {
            val m = (lo + hi) / 2
            if (reihe[m].first <= t) { r = m; lo = m + 1 } else hi = m - 1
        }
        return if (r >= 0) reihe[r].second else null
    }

    private class Ereignis(val ts: Long, val netto: Double, val stueck: Double)

    // gehalten: position keys in the portfolio. kurse: daily closing prices (time, euros) per symbol, ascending. jetzt: today's
    // price per symbol. schritte: points of the history between the first dividend and today.
    fun calculateIt(
        txs: List<Transaction>, gehalten: Set<String>, kurse: Map<String, List<Pair<Long, Double>>>, jetzt: Map<String, Double>,
        heute: Long, schritte: Int = 24,
    ): Ergebnis? {
        val mitTeilung = txs.filter { it.type == TxType.SPLIT }.map { it.posKey }.toSet()
        var ausgelassen = 0
        val je = LinkedHashMap<String, List<Ereignis>>()
        val symbol = HashMap<String, String>()
        val dividenden = txs.filter { it.type == TxType.DIVIDEND && it.via != Trading.WIEDERANLAGE && it.amount > 0 && it.qty > 0 }
        for ((key, l) in dividenden.groupBy { it.posKey }) {
            val s = l.first().symbol.ifBlank { key }
            val ok = key in gehalten && key !in mitTeilung && !kurse[s].isNullOrEmpty() && (jetzt[s] ?: 0.0) > 0
            if (!ok) { ausgelassen++; continue }
            je[key] = l.sortedBy { it.ts }.map { Ereignis(it.ts, it.amount, it.qty) }
            symbol[key] = s
        }
        if (je.isEmpty()) return null
        val erste = je.values.minOf { l -> l.first().ts }

        // State at time t: value of the additional shares at the price of t and sum of the dividends up to t
        fun stateOf(t: Long, preis: (String) -> Double?): Pair<Double, Double>? {
            var mit = 0.0
            var ohne = 0.0
            for ((key, l) in je) {
                val reihe = kurse.getValue(symbol.getValue(key))
                var extra = 0.0
                for (e in l) {
                    if (e.ts > t) break
                    val netto = e.netto + extra * (e.netto / e.stueck)
                    val p = priceOnDay(reihe, e.ts) ?: continue
                    extra += netto / p
                    ohne += e.netto
                }
                val p = preis(symbol.getValue(key)) ?: return null
                mit += extra * p
            }
            return mit to ohne
        }

        val ende = stateOf(heute) { jetzt[it] } ?: return null
        val punkte = ArrayList<Pair<Long, Double>>()
        val n = schritte.coerceAtLeast(2)
        for (i in 0..n) {
            val t = erste + (heute - erste) * i / n
            val s = stateOf(t) { priceOnDay(kurse.getValue(it), t) } ?: continue
            punkte += t to (s.first - s.second)
        }
        punkte += heute to (ende.first - ende.second)
        return Ergebnis(ende.second, ende.first, punkte, je.size, ausgelassen)
    }
}
