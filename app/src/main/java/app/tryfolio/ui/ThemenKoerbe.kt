package app.tryfolio.ui

import app.tryfolio.AppState
import app.tryfolio.engine.Branchentrends
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

// Change in percent over tage for many securities from closing prices: one query per 20 securities, three
// concurrent, cached for 30 minutes. For theme baskets and the movers over longer periods.
internal object ZeitraumKurse {
    private val cache = ConcurrentHashMap<String, Pair<Long, Map<String, Double>>>()

    suspend fun aenderungen(state: AppState, symbole: List<String>, tage: Int): Map<String, Double> {
        if (symbole.isEmpty()) return emptyMap()
        val liste = symbole.distinct()
        val schluessel = "$tage|" + liste.sorted().joinToString(",").hashCode()
        val jetzt = System.currentTimeMillis()
        cache[schluessel]?.takeIf { jetzt - it.first < 30 * 60_000L }?.let { return it.second }
        // Daily up to one year, weekly beyond that: otherwise Spark delivers very long series for ten years
        val (bereich, intervall) = when {
            tage <= 7 -> "1mo" to "1d"
            tage <= 30 -> "3mo" to "1d"
            tage <= 91 -> "6mo" to "1d"
            tage <= 182 -> "1y" to "1d"
            tage <= 365 -> "2y" to "1wk"
            else -> "10y" to "1wk"
        }
        val aus = HashMap<String, Double>()
        for (gruppe in liste.chunked(20).chunked(3)) {
            val teile = coroutineScope { gruppe.map { c -> async { state.schlusskurse(c, bereich, intervall) } }.awaitAll() }
            for (t in teile) for ((s, k) in t) Branchentrends.veraenderung(k, tage)?.let { aus[s] = it }
        }
        if (aus.isNotEmpty()) cache[schluessel] = jetzt to aus
        return aus
    }
}
