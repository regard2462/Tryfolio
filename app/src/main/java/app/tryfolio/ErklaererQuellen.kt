package app.tryfolio

import app.tryfolio.engine.ErklaererAusschnitte
import app.tryfolio.market.Transkripte
import app.tryfolio.market.TranskripteHf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Passages from the annual report and earnings call that are already loaded for the company (only the remembered state and the
// transcript package on the device, no fetch). Empty if nothing is there.
suspend fun AppState.explainerPassages(symbol: String): List<ErklaererAusschnitte.Stelle> = withContext(Dispatchers.IO) {
    val firma = runCatching { firmenberichte.companyText(symbol, false) }.getOrNull()
    TranskripteHf.signIn()
    val vorrang = Transkripte.weitereQuellen.map { q -> runCatching { q.readFrom(symbol) }.getOrNull() }
    val sec = runCatching { firmenberichte.earningsTranscript(symbol, false) }.getOrNull()
    ErklaererAusschnitte.placesOf(firma, Transkripte.pickFrom(vorrang, sec))
}
