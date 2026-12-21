package app.tryfolio

import app.tryfolio.data.AssetType
import app.tryfolio.engine.Kursfaktoren
import app.tryfolio.market.Symbols
import app.tryfolio.ui.ExportBauer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

// [0.83] Price factors of a security from the daily prices the app loads anyway (kurseNativ, six years, remembered):
// benchmark index of the exchange (as in the report), interest rates (^TNX), dollar index, oil price (WTI future). Stocks all four,
// ETFs and crypto only index and dollar, other types nothing. Null without a result (series too short, no prices).
suspend fun AppState.kursfaktoren(symbol: String): Kursfaktoren.Ergebnis? = coroutineScope {
    val art = Symbols.typeOf(symbol)
    if (art != AssetType.STOCK && art != AssetType.ETF && art != AssetType.CRYPTO) return@coroutineScope null
    val faktoren = Kursfaktoren.faktorenFuer(art == AssetType.STOCK)
    val wertJob = async { kurseNativ(symbol) }
    val (indexSymbol, indexName) = ExportBauer.marktIndex(symbol)
    val indexJob = async { kurseNativ(indexSymbol).takeIf { it.size >= 2 } }
    // Without prices of the country index the S&P 500 applies, as in the report
    val ersatzJob = if (indexSymbol != "^GSPC") async { kurseNativ("^GSPC") } else null
    val andere = faktoren.filter { it != Kursfaktoren.Faktor.INDEX }.map { f -> f to async { kurseNativ(f.symbol!!) } }
    val wert = wertJob.await()
    var name = indexName
    var index = indexJob.await()
    if (index == null) { index = ersatzJob?.await() ?: kurseNativ("^GSPC"); name = "S&P 500" }
    val reihen = HashMap<Kursfaktoren.Faktor, List<app.tryfolio.data.Candle>>()
    if (Kursfaktoren.Faktor.INDEX in faktoren) reihen[Kursfaktoren.Faktor.INDEX] = index
    for ((f, a) in andere) reihen[f] = a.await()
    withContext(Dispatchers.Default) { Kursfaktoren.rechnen(wert, reihen, name) }
}
