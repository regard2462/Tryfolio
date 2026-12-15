package app.tryfolio

import app.tryfolio.engine.Rechnungslegung
import app.tryfolio.market.RechnungslegungAbruf
import app.tryfolio.market.SecInsider
import app.tryfolio.market.SecRueckfall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.86] Rechnungslegung (US-GAAP, IFRS) eines an der US-Boerse gehandelten Werts nach den SEC-Daten. Null fuer andere Werte, ohne
// Kontaktadresse bei der SEC oder bei Fehlern; "unbekannt" heisst, die SEC kennt die Firma, aber ohne Zahlen in beiden Namensraeumen.
suspend fun AppState.rechnungslegung(symbol: String): Rechnungslegung.Standard? = withContext(Dispatchers.IO) {
    if (!SecRueckfall.US_KUERZEL.matches(symbol)) return@withContext null
    val kennung = SecInsider.kennung(settingsFlow.value.secKontakt) ?: return@withContext null
    val cik = runCatching { ipoCik(symbol) }.getOrNull() ?: return@withContext null
    runCatching { RechnungslegungAbruf.standard(cik, kennung) }.getOrNull()
}
