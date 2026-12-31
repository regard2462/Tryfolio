package app.tryfolio

import app.tryfolio.engine.Marktmacht
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.FinderBilanz
import app.tryfolio.market.Catalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Market power of all catalog securities from the annual statements in the stock finder's storage (FinderBilanzSpeicher). The
// comparison runs per industry over all securities whose statement is on the device, not only over the chosen
// market: this way the level of a security does not depend on which market is currently open. Without a fetch; what is not in
// storage is missing. The result stays until a new statement or new exchange rates arrive.
internal object MarktmachtQuelle {

    private class Stand(val version: Int, val kurse: Int, val katalog: Int, val ergebnis: Map<String, Marktmacht.Ergebnis>)

    @Volatile private var stand: Stand? = null

    fun resultsOf(fx: Map<String, Double>): Map<String, Marktmacht.Ergebnis> {
        val sp = FinderBilanzSpeicher
        val version = sp.version.get()
        val kurse = fx.hashCode()
        val katalog = Catalog.loaded()?.aktien.orEmpty()
        stand?.takeIf { it.version == version && it.kurse == kurse && it.katalog == katalog.size }?.let { return it.ergebnis }
        val aktien = katalog.distinctBy { it.s }
        val jetzt = System.currentTimeMillis()
        val eingaben = aktien.mapNotNull { a ->
            if (a.i.isBlank()) return@mapNotNull null
            val e = sp.eintraege[a.s]?.takeIf { FinderBilanz.validated(it, jetzt) && it.j.isNotEmpty() } ?: return@mapNotNull null
            val waehrung = e.j.lastOrNull()?.waehrung?.ifBlank { null } ?: a.w
            Marktmacht.inputFor(a.s, a.i, e.j, waehrung.takeIf { it.isNotBlank() }?.let { ExchangeRates.majorRate(it, fx) })
        }
        val ergebnis = Marktmacht.evaluate(eingaben, aktien.filter { it.i.isNotBlank() }.groupingBy { it.i }.eachCount())
        stand = Stand(version, kurse, katalog.size, ergebnis)
        return ergebnis
    }

    fun forItem(symbol: String, fx: Map<String, Double>): Marktmacht.Ergebnis? = resultsOf(fx)[symbol]
}

// Market power of a security for the security page, from the stock finder's storage; null without a basis.
suspend fun AppState.marketPowerFor(symbol: String): Marktmacht.Ergebnis? {
    prepareFinderFinancials()
    return withContext(Dispatchers.Default) { MarktmachtQuelle.forItem(symbol, market.fxKurse.value) }
}
