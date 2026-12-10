package app.tryfolio.market

import java.util.concurrent.ConcurrentHashMap

// [0.81] Zuordnung zwischen dem Symbol, unter dem Kurse abgefragt werden (Frankfurter Alias .F), und dem kanonischen Symbol der
// Notierung (.DE). Yahoo fragt das Symbol der Notierung, alle anderen Quellen und die eigene Kursdatei bekommen das kanonische
// Symbol, dazu die ISIN aus dem Katalog, damit kein Rueckfall am Alias scheitert.
object Symbolabbild {
    private val kanon = ConcurrentHashMap<String, String>()

    class Abbild(val daten: String, val kanonisch: String, val isin: String)

    // daten ist die Notierung, unter der der Wert kanonisch gefuehrt wird; gleiche Symbole loeschen eine fruehere Zuordnung
    fun merken(daten: String, kanonisch: String) {
        if (daten == kanonisch) kanon.remove(daten) else kanon[daten] = kanonisch
    }

    fun vergessen(daten: String) { kanon.remove(daten) }

    fun kanonisch(symbol: String): String = kanon[symbol] ?: symbol

    fun isin(symbol: String): String = Symbols.find(kanonisch(symbol))?.isin.orEmpty()

    fun von(symbol: String): Abbild = Abbild(symbol, kanonisch(symbol), isin(symbol))

    internal fun leeren() = kanon.clear()
}
