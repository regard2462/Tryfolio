package app.tryfolio

import app.tryfolio.engine.Rechnungslegung
import app.tryfolio.market.RechnungslegungAbruf
import app.tryfolio.market.SecInsider
import app.tryfolio.market.SecRueckfall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.86] Accounting standards (US-GAAP, IFRS) of a security traded on the US exchange according to the SEC data. Null for other securities, without
// a contact address at the SEC or on errors; "unbekannt" means the SEC knows the company, but without figures in either namespace.
suspend fun AppState.accountingStandard(symbol: String): Rechnungslegung.Standard? = withContext(Dispatchers.IO) {
    if (!SecRueckfall.US_KUERZEL.matches(symbol)) return@withContext null
    val kennung = SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return@withContext null
    val cik = runCatching { ipoCik(symbol) }.getOrNull() ?: return@withContext null
    runCatching { RechnungslegungAbruf.standardSelection(cik, kennung) }.getOrNull()
}
