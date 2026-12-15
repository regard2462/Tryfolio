package app.tryfolio

import app.tryfolio.data.AssetType
import app.tryfolio.engine.Kursfaktoren
import app.tryfolio.market.Symbols
import app.tryfolio.ui.ExportBauer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

// [0.83] Kursfaktoren eines Werts aus den Tageskursen, die die App ohnehin laedt (kurseNativ, sechs Jahre, gemerkt):
// Leitindex der Boerse (wie im Bericht), Zinsen (^TNX), Dollar-Index, Oelpreis (WTI-Future). Aktien alle vier,
// ETFs und Krypto nur Index und Dollar, andere Arten nichts. Null ohne Ergebnis (zu kurze Reihe, keine Kurse).
suspend fun AppState.kursfaktoren(symbol: String): Kursfaktoren.Ergebnis? = coroutineScope {
    val art = Symbols.typeOf(symbol)
    if (art != AssetType.STOCK && art != AssetType.ETF && art != AssetType.CRYPTO) return@coroutineScope null
    val faktoren = Kursfaktoren.faktorenFuer(art == AssetType.STOCK)
    val wertJob = async { kurseNativ(symbol) }
    val (indexSymbol, indexName) = ExportBauer.marktIndex(symbol)
    val indexJob = async { kurseNativ(indexSymbol).takeIf { it.size >= 2 } }
    // Ohne Kurse des Landesindex gilt der S&P 500, wie im Bericht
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
