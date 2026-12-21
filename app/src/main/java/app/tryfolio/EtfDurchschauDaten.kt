package app.tryfolio

import app.tryfolio.engine.Durchschau
import app.tryfolio.engine.EtfLaender
import app.tryfolio.engine.EtfStreuung
import app.tryfolio.market.Catalog
import app.tryfolio.market.Daten
import app.tryfolio.market.Symbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Countries of a fund for the look-through on its page, without a fetch: distribution of the tracked index from the bundle
// (as in the globe and in the portfolio check), otherwise the domicile of the named positions from the catalog. null without both.
suspend fun AppState.etfLaenderDurchschau(symbol: String, positionen: List<Durchschau.Position>): EtfStreuung.Laender? {
    val daten = withContext(Dispatchers.Default) { EtfLaender.lesen(Daten.text("globus/etf-laender.json")) }
    val katalog = withContext(Dispatchers.IO) { Catalog.get() }
    val c = katalog.etfs.firstOrNull { it.s == symbol }
    val name = c?.n ?: Symbols.find(symbol)?.name.orEmpty()
    EtfStreuung.laenderAusIndex(daten.verteilung(EtfLaender.schluessel(name, c?.x, c?.r, c?.i, daten)))?.let { return it }
    val sitz = katalog.aktien.associate { it.s to it.c }
    return EtfStreuung.laenderAusPositionen(positionen) { s -> EtfStreuung.sitz(s, sitz[s]) }
}

// Country risk points of the named countries. The facts come from the batch fetch that stock finder and dependencies
// already use (valid for half a day, for all countries together); empty as long as it delivers nothing.
suspend fun AppState.etfLandPunkte(laender: List<String>): Map<String, Double> {
    finderLandRisiko()
    return laender.mapNotNull { a2 -> finderLandPunkte(a2)?.let { a2 to it } }.toMap()
}
