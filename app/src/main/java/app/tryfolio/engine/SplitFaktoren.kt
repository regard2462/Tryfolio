package app.tryfolio.engine

import app.tryfolio.market.Investoren
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

// Stock splits for filings that give share count and price in the unit of their day (13F, Form 4). Yahoo delivers
// prices retroactively converted to today's denomination; price and share count of a filing must match that.
// The app fetches the split lists per ticker (see AppState.fetchSplits) and stores them here.
object SplitFaktoren {
    private const val TAG = 86_400_000L
    private val liste = ConcurrentHashMap<String, List<Splits.Split>>()

    // Counts up as soon as new split lists are there (displays then recalculate).
    val stand = MutableStateFlow(0)

    // Share classes like BRK.B of the filings are called BRK-B at Yahoo.
    private val KLASSE = Regex("^([A-Z0-9]+)[./]([A-KM-Z])$")
    private fun keyOf(symbol: String) = symbol.trim().replace(KLASSE, "$1-$2")

    fun setTo(symbol: String, l: List<Splits.Split>) {
        val k = keyOf(symbol)
        if (liste[k] == l) return
        liste[k] = l
        stand.value = stand.value + 1
    }

    fun deleteItem() { liste.clear(); stand.value = stand.value + 1 }

    fun knownFor(symbol: String) = liste.containsKey(keyOf(symbol))

    // Ratio of all splits that took effect after the end of day nach and up to the end of day bis
    // (split day t counts as start of the new denomination: holdings and transactions of this day are already new).
    // 1 share back then becomes this many today. 1 without known splits.
    fun factorBetween(symbol: String, nach: Long, bis: Long = Long.MAX_VALUE): Double {
        val l = liste[keyOf(symbol)] ?: return 1.0
        var f = 1.0
        for (s in l) if (s.t > nach / TAG * TAG && s.t <= bis / TAG * TAG && s.verhaeltnis.isFinite() && s.verhaeltnis > 0) f *= s.verhaeltnis
        return f
    }

    // Common split ratios (more shares per share); reverse splits are the reciprocals.
    private val SCHONE = doubleArrayOf(1.25, 4.0 / 3, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 10.0, 12.0, 15.0, 20.0, 25.0, 30.0, 40.0, 50.0, 100.0)

    private fun isNearSplitRatio(r: Double, toleranz: Double): Boolean {
        if (!r.isFinite() || r <= 0) return false
        return SCHONE.any { abs(r / it - 1) <= toleranz || abs(r * it - 1) <= toleranz }
    }

    // Tickers for which the two stored quarters suggest a split: the share count jumps to a
    // common split ratio, or the price (value divided by shares) falls by one while the share count differs too.
    fun candidatesFor(liste: List<Investoren.Investor>, symbol: (String) -> String = { it }): Set<String> {
        val aus = HashSet<String>()
        for (inv in liste) {
            val q = inv.aktuell ?: continue
            val v = inv.vorher ?: continue
            fun cardOf(qu: Investoren.Quartal) = qu.positionen.filter { it.art == "aktie" && !it.kuerzel.isNullOrBlank() && it.stueck > 0 && it.wert > 0 }
                .groupBy { symbol(it.kuerzel!!) }.mapValues { (_, l) -> l.sumOf { it.stueck } to l.sumOf { it.wert } }
            val jetzt = cardOf(q)
            val vorher = cardOf(v)
            for ((s, n) in jetzt) {
                val a = vorher[s] ?: continue
                val st = n.first / a.first
                val kurs = (a.second / a.first) / (n.second / n.first)
                if (isNearSplitRatio(st, 0.02) && abs(st - 1) > 0.2) aus += s
                else if (abs(st - 1) > 0.12 && isNearSplitRatio(kurs, 0.3) && abs(kurs - 1) > 0.3) aus += s
            }
        }
        return aus
    }
}
