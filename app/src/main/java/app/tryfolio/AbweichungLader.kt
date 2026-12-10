package app.tryfolio

import app.tryfolio.engine.ImportFundamental
import app.tryfolio.engine.QuellenAbweichung
import app.tryfolio.market.SecAbweichungAbruf
import app.tryfolio.market.SecInsider
import app.tryfolio.market.SecRueckfall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.88] Abweichungen zwischen dem Import mit eigenem Schluessel (FMP, EODHD) und den Zahlen der SEC zu einer US-Aktie. cik: Kennung der Firma
// fuer den Link auf die Einreichung. Null fuer andere Werte, ohne Import dieser Anbieter, ohne Waehrung, ohne Kontaktadresse bei der SEC,
// ohne Daten oder bei Fehlern: dann erscheint keine Marke und die SEC wird nicht abgerufen.
class AbweichungsMarken(val cik: String, val liste: List<QuellenAbweichung.Abweichung>)

suspend fun AppState.quellenAbweichung(symbol: String): AbweichungsMarken? = withContext(Dispatchers.IO) {
    if (!SecRueckfall.US_KUERZEL.matches(symbol)) return@withContext null
    val fund = ImportFundamental.laden(symbol) ?: return@withContext null
    if (fund.waehrung.isBlank() || !QuellenAbweichung.anbieterMitSchluessel(fund.quelle)) return@withContext null
    val kennung = SecInsider.kennung(settingsFlow.value.secKontakt) ?: return@withContext null
    if (!app.tryfolio.engine.Quellenwahl.erlaubt(app.tryfolio.engine.Quellenrang.Q.SEC)) return@withContext null
    val cik = runCatching { ipoCik(symbol) }.getOrNull() ?: return@withContext null
    val sec = runCatching { SecAbweichungAbruf.laden(cik, kennung) }.getOrNull() ?: return@withContext null
    AbweichungsMarken(cik, QuellenAbweichung.vergleichen(fund, sec))
}
