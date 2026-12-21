package app.tryfolio

import app.tryfolio.engine.ImportFundamental
import app.tryfolio.engine.QuellenAbweichung
import app.tryfolio.market.SecAbweichungAbruf
import app.tryfolio.market.SecInsider
import app.tryfolio.market.SecRueckfall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.88] Deviations between the import with an own key (FMP, EODHD) and the SEC figures for a US stock. cik: identifier of the company
// for the link to the filing. Null for other securities, without an import from these providers, without currency, without a contact address at the SEC,
// without data or on errors: then no marker appears and the SEC is not queried.
class AbweichungsMarken(val cik: String, val liste: List<QuellenAbweichung.Abweichung>)

suspend fun AppState.sourceDeviation(symbol: String): AbweichungsMarken? = withContext(Dispatchers.IO) {
    if (!SecRueckfall.US_KUERZEL.matches(symbol)) return@withContext null
    val fund = ImportFundamental.loadFrom(symbol) ?: return@withContext null
    if (fund.waehrung.isBlank() || !QuellenAbweichung.needsProviderKey(fund.quelle)) return@withContext null
    val kennung = SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return@withContext null
    if (!app.tryfolio.engine.Quellenwahl.allowed(app.tryfolio.engine.Quellenrang.Q.SEC)) return@withContext null
    val cik = runCatching { ipoCik(symbol) }.getOrNull() ?: return@withContext null
    val sec = runCatching { SecAbweichungAbruf.loadFrom(cik, kennung) }.getOrNull() ?: return@withContext null
    AbweichungsMarken(cik, QuellenAbweichung.compareWith(fund, sec))
}
