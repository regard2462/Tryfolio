package app.tryfolio

import app.tryfolio.engine.PrognoseWert
import app.tryfolio.market.Prognose
import app.tryfolio.market.Symbols
import java.util.concurrent.ConcurrentHashMap

// Prediction markets on a security (PrognoseWert): search at Polymarket with the company name and the symbol, cached for five minutes
// per security. Only Polymarket: the terms of Kalshi could not be read.
private val prognoseWertSpeicher = ConcurrentHashMap<String, Pair<Long, List<Prognose.Ereignis>>>()

internal suspend fun AppState.predictionsForStock(symbol: String): List<Prognose.Ereignis> {
    val jetzt = System.currentTimeMillis()
    prognoseWertSpeicher[symbol]?.takeIf { jetzt - it.first < 5 * 60_000L }?.let { return it.second }
    val name = Symbols.find(symbol)?.name ?: symbol
    var antwort = false
    val alle = ArrayList<Prognose.Ereignis>()
    for (b in PrognoseWert.searchTerms(symbol, name)) {
        val l = runCatching { prognose.suche(Prognose.Quelle.POLYMARKET, b) }.getOrNull() ?: continue
        antwort = true
        alle += l
    }
    val liste = PrognoseWert.pickFrom(alle, symbol, name, jetzt)
    if (antwort) prognoseWertSpeicher[symbol] = jetzt to liste
    return liste
}
