package app.tryfolio.market

import app.tryfolio.AppState
import app.tryfolio.engine.EtfProdukte

// Zusaetzliche Quelle fuer die Liste der ETF-Produkte. Diese Fassung hat keine; die Fassung mit weiteren Quellen ersetzt diese Datei.
internal object EtfListeZusatz {

    // Name und Adresse der Quelle fuer den Quellenanhang; null ohne Zusatzquelle
    val quelle: Pair<String, String>? = null

    // Produkte der Zusatzquelle; leer ohne Zusatzquelle oder ohne Antwort
    suspend fun laden(state: AppState): List<EtfProdukte.Produkt> = emptyList()
}
