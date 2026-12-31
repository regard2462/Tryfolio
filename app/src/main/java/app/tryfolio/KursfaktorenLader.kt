package app.tryfolio

import app.tryfolio.data.AssetType
import app.tryfolio.engine.Kursfaktoren
import app.tryfolio.market.Symbols
import app.tryfolio.ui.ExportBauer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

// [0.83] Price factors of a security from the daily prices the app loads anyway (nativePrices, six years, remembered):
// benchmark index of the exchange (as in the report), interest rates (^TNX), dollar index, oil price (WTI future). Stocks all four,
// ETFs and crypto only index and dollar, other types nothing. Null without a result (series too short, no prices).
suspend fun AppState.factorsOfPrice(symbol: String): Kursfaktoren.Ergebnis? = coroutineScope {
    val art = Symbols.typeOf(symbol)
    if (art != AssetType.STOCK && art != AssetType.ETF && art != AssetType.CRYPTO) return@coroutineScope null
    val faktoren = Kursfaktoren.factorsFor(art == AssetType.STOCK)
    val wertJob = async { nativePrices(symbol) }
    val (indexSymbol, indexName) = ExportBauer.marketIndexFor(symbol)
    val indexJob = async { nativePrices(indexSymbol).takeIf { it.size >= 2 } }
    // Without prices of the country index the S&P 500 applies, as in the report
    val ersatzJob = if (indexSymbol != "^GSPC") async { nativePrices("^GSPC") } else null
    val andere = faktoren.filter { it != Kursfaktoren.Faktor.INDEX }.map { f -> f to async { nativePrices(f.symbol!!) } }
    val wert = wertJob.await()
    var name = indexName
    var index = indexJob.await()
    if (index == null) { index = ersatzJob?.await() ?: nativePrices("^GSPC"); name = "S&P 500" }
    val reihen = HashMap<Kursfaktoren.Faktor, List<app.tryfolio.data.Candle>>()
    if (Kursfaktoren.Faktor.INDEX in faktoren) reihen[Kursfaktoren.Faktor.INDEX] = index
    for ((f, a) in andere) reihen[f] = a.await()
    withContext(Dispatchers.Default) { Kursfaktoren.calculateIt(wert, reihen, name) }
}
