package app.tryfolio

import app.tryfolio.engine.Kapitalverwendung
import app.tryfolio.market.KapitalAbruf
import app.tryfolio.market.SecInsider
import app.tryfolio.market.SecRueckfall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.83] Capital allocation and debt maturities of a US stock from the SEC annual reports. Null for other securities, without a contact address
// at the SEC, without data or on errors: then nothing appears.
suspend fun AppState.capitalAllocation(symbol: String): Kapitalverwendung.Ergebnis? = withContext(Dispatchers.IO) {
    if (!SecRueckfall.US_KUERZEL.matches(symbol)) return@withContext null
    val kennung = SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return@withContext null
    val cik = runCatching { ipoCik(symbol) }.getOrNull() ?: return@withContext null
    runCatching { KapitalAbruf.loadFrom(cik, kennung) }.getOrNull()
}
