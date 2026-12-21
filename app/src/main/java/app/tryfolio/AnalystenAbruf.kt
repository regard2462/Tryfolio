package app.tryfolio

import app.tryfolio.engine.Aktienkennzahlen
import app.tryfolio.engine.Analystenbilanz
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

// Analyst ratings of a stock with track record (5.92). quelle is the listing the ratings come from,
// indexName the benchmark index of the record (null without an index or without a rating history).
data class AnalystenDaten(
    val verlauf: MarketApi.Analystenverlauf,
    val bilanz: Analystenbilanz.Ergebnis?,
    val indexName: String?,
    val quelle: String,
    // Fetch time
    val stand: Long = System.currentTimeMillis(),
)

private val analystenSpeicher = ConcurrentHashMap<String, Pair<Long, AnalystenDaten>>()

// Rating history alone (without track record) with the listing it comes from; remembered for twelve hours. The scale (counter-run of the houses)
// only needs the ratings and does not have to wait for the record (prices, benchmark index, calculation). The record gets the same history from here,
// one fetch per stock. The lock keeps concurrent callers together: the second already finds the history.
private val verlaufSpeicher = ConcurrentHashMap<String, Pair<Long, Pair<String, MarketApi.Analystenverlauf>>>()
private val verlaufSperre = kotlinx.coroutines.sync.Mutex()

suspend fun AppState.analystHistory(symbol: String): Pair<String, MarketApi.Analystenverlauf>? {
    fun freshOne() = verlaufSpeicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
    analystenSpeicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second?.let { return it.quelle to it.verlauf }
    freshOne()?.let { return it }
    return verlaufSperre.withLock {
        freshOne()?.let { return@withLock it }
        val kandidaten = listOf(symbol) + (Gleichwerte.familien.value[symbol].orEmpty() - symbol).take(3)
        var bestes: Pair<String, MarketApi.Analystenverlauf>? = null
        for (s in kandidaten) {
            // rang:analysten:yahoo
            val v = runCatching { market.analystSituation(s) }.getOrNull() ?: continue
            if (bestes == null || v.urteile.size > bestes.second.urteile.size) bestes = s to v
            if (v.urteile.isNotEmpty()) break
        }
        bestes?.also { verlaufSpeicher[symbol] = System.currentTimeMillis() to it }
    }
}

// Already fetched analyst data without a new fetch, e.g. for the stock finder; null as long as there is none.
fun cachedAnalysts(symbol: String): AnalystenDaten? = analystenSpeicher[symbol]?.second

// Cached for twelve hours. If Yahoo keeps the history only for another listing of the same stock (mostly
// at the home exchange), ratings and prices come from there. land: country of headquarters according to the profile for the benchmark index.
suspend fun AppState.analystData(symbol: String, land: String?): AnalystenDaten? {
    val jetzt = System.currentTimeMillis()
    analystenSpeicher[symbol]?.takeIf { jetzt - it.first < 12 * 3_600_000L }?.let { return it.second }
    val (quelle, verlauf) = analystHistory(symbol) ?: return analystenSpeicher[symbol]?.second
    var indexName: String? = null
    val bilanz = if (verlauf.urteile.isEmpty()) null else {
        val kurse = dailyCloses(quelle)
        val idx = Aktienkennzahlen.index(quelle, land)
        val index = idx?.let { dailyCloses(it.first).takeIf { k -> k.size > 60 } }
        if (index != null) indexName = idx.second
        val kurs = quotes.value[quelle]?.nativePrice ?: 0.0
        if (kurse.size < 60) null
        else withContext(Dispatchers.Default) { Analystenbilanz.evaluate(verlauf.urteile, kurse, index, kurs, jetzt) }
    }
    val aus = AnalystenDaten(verlauf, bilanz, indexName, quelle)
    // If only the prices for the record are missing (fetch failed), the result is not remembered: the next call fetches them again
    if (bilanz != null || verlauf.urteile.isEmpty()) analystenSpeicher[symbol] = jetzt to aus
    return aus
}
