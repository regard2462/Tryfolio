package app.tryfolio.market

import java.util.concurrent.ConcurrentHashMap

// [0.81] Mapping between the symbol under which prices are queried (Frankfurt alias .F) and the canonical symbol of the
// listing (.DE). Yahoo is asked for the listing's symbol, all other sources and the own price file get the canonical
// symbol, plus the ISIN from the catalogue, so that no fallback fails on the alias.
object Symbolabbild {
    private val kanon = ConcurrentHashMap<String, String>()

    class Abbild(val daten: String, val kanonisch: String, val isin: String)

    // daten is the listing under which the security is carried canonically; equal symbols delete an earlier mapping
    fun rememberIt(daten: String, kanonisch: String) {
        if (daten == kanonisch) kanon.remove(daten) else kanon[daten] = kanonisch
    }

    fun forgetAll(daten: String) { kanon.remove(daten) }

    fun canonicalCycleKey(symbol: String): String = kanon[symbol] ?: symbol

    fun isin(symbol: String): String = Symbols.find(canonicalCycleKey(symbol))?.isin.orEmpty()

    fun von(symbol: String): Abbild = Abbild(symbol, canonicalCycleKey(symbol), isin(symbol))

    internal fun clearAll() = kanon.clear()
}
