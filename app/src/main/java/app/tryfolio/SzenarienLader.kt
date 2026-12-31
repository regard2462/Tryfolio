package app.tryfolio

import app.tryfolio.engine.Empfindlichkeit.Faktor
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.Szenarien
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// [Szenarien 0.74] Measurements for the calculation examples "Was waere, wenn" (what if): per position the substantiated slopes against the
// influencing quantities, computed from the daily candles of the price source (cached like the candles themselves). The result
// stays remembered for the session, so that the sheet is there immediately when reopened.
object SzenarienMerk {
    // At most this many positions (by market value) are measured; the rest counts without a substantiated relationship
    const val MAX_POSITIONEN = 20
    private const val GUELTIG_MS = 6L * 3_600_000L
    private val sperre = Mutex()
    private val speicher = HashMap<String, Pair<Long, Szenarien.Messung>>()

    suspend fun remembered(symbol: String, jetzt: Long): Szenarien.Messung? = sperre.withLock {
        speicher[symbol]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second
    }

    suspend fun rememberIt(symbol: String, jetzt: Long, m: Szenarien.Messung) = sperre.withLock { speicher[symbol] = jetzt to m }
}

// Measurements of the given positions (symbols by market value descending). fortschritt(erledigt, gesamt) is called after every
// position. Positions with a series that is too short are missing from the result.
suspend fun AppState.scenarioMeasurements(symbols: List<String>, fortschritt: (Int, Int) -> Unit): Map<String, Szenarien.Messung> = coroutineScope {
    val wahl = symbols.distinct().take(SzenarienMerk.MAX_POSITIONEN)
    val jetzt = System.currentTimeMillis()
    val aus = HashMap<String, Szenarien.Messung>()
    val offen = ArrayList<String>()
    for (s in wahl) SzenarienMerk.remembered(s, jetzt)?.let { aus[s] = it } ?: run { offen += s }
    fortschritt(aus.size, wahl.size)
    if (offen.isEmpty()) return@coroutineScope aus

    val markt = async { nativePrices(Faktor.MARKT.symbol) }
    val groessen = Szenarien.GROESSEN.map { f -> f to async { nativePrices(f.symbol) } }
    val m = markt.await()
    val reihen = groessen.mapNotNull { (f, a) -> a.await().takeIf { it.size >= 200 }?.let { f to it } }.toMap()
    // Trading currency per position and once per currency the history of the exchange rate to the dollar
    val waehrungen = runCatching { market.snapshot(offen) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        .getOrDefault(emptyMap()).mapValues { it.value.nativeCurrency }
    val fxSperre = Mutex()
    val fxReihen = HashMap<String, List<app.tryfolio.data.Candle>>()
    suspend fun exchangeRateHistory(haupt: String): List<app.tryfolio.data.Candle> = fxSperre.withLock {
        fxReihen.getOrPut(haupt) { nativePrices(haupt + "USD=X") }
    }
    var erledigt = aus.size
    val gleichzeitig = Semaphore(3)
    val mess = Mutex()
    offen.map { s ->
        async {
            val messung = gleichzeitig.withPermit {
                val w = nativePrices(s)
                // Securities in another currency: the exchange rate to the dollar goes into the estimate as a further series; without it
                // there is no measurement. The dollar itself does not count as a quantity there (it would move in step with the exchange rate).
                val haupt = waehrungen[s]?.takeIf { it.isNotBlank() }?.let { ExchangeRates.majorCurrency(it) }
                val fx = if (haupt == null || haupt == "USD") null else exchangeRateHistory(haupt).takeIf { it.size >= 200 }
                if (haupt == null || (haupt != "USD" && fx == null) || w.size < 200 || m.size < 200) null else withContext(Dispatchers.Default) {
                    Szenarien.measureUp(w, m, if (fx == null) reihen else reihen - Faktor.DOLLAR, fx)
                }
            }
            mess.withLock {
                if (messung != null) aus[s] = messung
                erledigt++
                fortschritt(erledigt, wahl.size)
            }
            if (messung != null) SzenarienMerk.rememberIt(s, jetzt, messung)
        }
    }.awaitAll()
    aus
}
