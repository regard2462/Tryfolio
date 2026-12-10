package app.tryfolio

import app.tryfolio.engine.PrognoseWert
import app.tryfolio.market.Prognose
import app.tryfolio.market.Symbols
import java.util.concurrent.ConcurrentHashMap

// Prognosemaerkte zu einem Wert (PrognoseWert): Suche bei Polymarket mit dem Firmennamen und dem Kuerzel, fuenf Minuten
// zwischengespeichert je Wert. Nur Polymarket: die Bedingungen von Kalshi liessen sich nicht lesen.
private val prognoseWertSpeicher = ConcurrentHashMap<String, Pair<Long, List<Prognose.Ereignis>>>()

internal suspend fun AppState.prognoseFuerWert(symbol: String): List<Prognose.Ereignis> {
    val jetzt = System.currentTimeMillis()
    prognoseWertSpeicher[symbol]?.takeIf { jetzt - it.first < 5 * 60_000L }?.let { return it.second }
    val name = Symbols.find(symbol)?.name ?: symbol
    var antwort = false
    val alle = ArrayList<Prognose.Ereignis>()
    for (b in PrognoseWert.suchbegriffe(symbol, name)) {
        val l = runCatching { prognose.suche(Prognose.Quelle.POLYMARKET, b) }.getOrNull() ?: continue
        antwort = true
        alle += l
    }
    val liste = PrognoseWert.waehlen(alle, symbol, name, jetzt)
    if (antwort) prognoseWertSpeicher[symbol] = jetzt to liste
    return liste
}
