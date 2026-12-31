package app.tryfolio.market

import app.tryfolio.AppState
import app.tryfolio.engine.EtfProdukte

// Additional source for the list of ETF products. This version has none; the version with further sources replaces this file.
internal object EtfListeZusatz {

    // Name and address of the source for the source appendix; null without an additional source
    val quelle: Pair<String, String>? = null

    // Products of the additional source; empty without an additional source or without an answer
    suspend fun loadFrom(state: AppState): List<EtfProdukte.Produkt> = emptyList()
}
