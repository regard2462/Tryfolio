package app.tryfolio

import app.tryfolio.engine.ErklaererAusschnitte
import app.tryfolio.market.Transkripte
import app.tryfolio.market.TranskripteHf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Passages from the annual report and earnings call that are already loaded for the company (only the remembered state and the
// transcript package on the device, no fetch). Empty if nothing is there.
suspend fun AppState.erklaererStellen(symbol: String): List<ErklaererAusschnitte.Stelle> = withContext(Dispatchers.IO) {
    val firma = runCatching { firmenberichte.firmentext(symbol, false) }.getOrNull()
    TranskripteHf.anmelden()
    val vorrang = Transkripte.weitereQuellen.map { q -> runCatching { q.lesen(symbol) }.getOrNull() }
    val sec = runCatching { firmenberichte.transkript(symbol, false) }.getOrNull()
    ErklaererAusschnitte.stellen(firma, Transkripte.waehlen(vorrang, sec))
}
