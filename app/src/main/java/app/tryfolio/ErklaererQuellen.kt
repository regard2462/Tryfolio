package app.tryfolio

import app.tryfolio.engine.ErklaererAusschnitte
import app.tryfolio.market.Transkripte
import app.tryfolio.market.TranskripteHf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Stellen aus Jahresbericht und Telefonkonferenz, die zur Firma schon geladen vorliegen (nur der gemerkte Stand und das
// Transkriptpaket auf dem Geraet, kein Abruf). Leer, wenn nichts vorliegt.
suspend fun AppState.erklaererStellen(symbol: String): List<ErklaererAusschnitte.Stelle> = withContext(Dispatchers.IO) {
    val firma = runCatching { firmenberichte.firmentext(symbol, false) }.getOrNull()
    TranskripteHf.anmelden()
    val vorrang = Transkripte.weitereQuellen.map { q -> runCatching { q.lesen(symbol) }.getOrNull() }
    val sec = runCatching { firmenberichte.transkript(symbol, false) }.getOrNull()
    ErklaererAusschnitte.stellen(firma, Transkripte.waehlen(vorrang, sec))
}
