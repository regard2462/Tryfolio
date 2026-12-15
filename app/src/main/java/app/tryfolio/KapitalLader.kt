package app.tryfolio

import app.tryfolio.engine.Kapitalverwendung
import app.tryfolio.market.KapitalAbruf
import app.tryfolio.market.SecInsider
import app.tryfolio.market.SecRueckfall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.83] Kapitalverwendung und Schuldenfaelligkeiten einer US-Aktie aus den SEC-Jahresberichten. Null fuer andere Werte, ohne Kontaktadresse
// bei der SEC, ohne Daten oder bei Fehlern: dann erscheint nichts.
suspend fun AppState.kapitalverwendung(symbol: String): Kapitalverwendung.Ergebnis? = withContext(Dispatchers.IO) {
    if (!SecRueckfall.US_KUERZEL.matches(symbol)) return@withContext null
    val kennung = SecInsider.kennung(settingsFlow.value.secKontakt) ?: return@withContext null
    val cik = runCatching { ipoCik(symbol) }.getOrNull() ?: return@withContext null
    runCatching { KapitalAbruf.laden(cik, kennung) }.getOrNull()
}
