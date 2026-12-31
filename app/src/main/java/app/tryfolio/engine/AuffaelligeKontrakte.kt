package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt

// Unusual options per security (0.78): the basic rule from Optionsanalyse.auffaellig (volume against open contracts,
// expiry, premium), here with a selectable minimum volume. Shows only volume, not the trade direction.
object AuffaelligeKontrakte {

    val MIN_VOLUMEN = listOf(100L, 500L, 1000L, 5000L)
    const val JE_WERT = 3

    enum class Art { ALLE, CALLS, PUTS }

    // abstand: strike relative to the price as a share (0.05 = five percent above the price); praemie: volume x mid x 100
    // verhaeltnis: volume divided by open contracts; with 0 open contracts there is no factor (new, verhaeltnis 0)
    data class Zeile(val kontrakt: Kontrakt, val verhaeltnis: Double, val abstand: Double, val praemie: Double) {
        val neu: Boolean get() = kontrakt.offen <= 0L
    }

    // callUmsatz and putUmsatz: daily volume of the chain, independent of the filter, calculated like put/call (Optionsanalyse.umsatz)
    data class Wert(val zeilen: List<Zeile>, val callUmsatz: Long, val putUmsatz: Long)

    private const val TAG_S = 86_400L

    const val MAX_ABSTAND = 0.5

    fun ratioOf(k: Kontrakt): Double = if (k.offen <= 0L) 0.0 else k.umsatz.toDouble() / k.offen

    // Null if the price is missing or no contract passes the filter
    fun evaluate(kurs: Double, kontrakte: List<Kontrakt>, minVolumen: Long, art: Art, jetztS: Long, max: Int = JE_WERT): Wert? {
        if (kurs <= 0) return null
        val gueltig = kontrakte.filter { it.verfall > jetztS - TAG_S }
        if (Optionsanalyse.hasNoOpenInterest(gueltig)) return null
        val zeilen = gueltig
            .filter { it.umsatz >= minVolumen && it.umsatz > 0 }
            .filter { art == Art.ALLE || (art == Art.CALLS) == it.call }
            .filter { Optionsanalyse.isNotable(it, jetztS) }
            // Deep in or far out of the money (strike more than half away from the price) is no signal, only a hedge or a lottery ticket
            .filter { kotlin.math.abs(it.strike / kurs - 1) <= MAX_ABSTAND }
            .map { Zeile(it, ratioOf(it), it.strike / kurs - 1, Optionsanalyse.premiumOf(it)) }
            // New contracts without a factor follow those with a factor, sorted by volume
            .sortedWith(compareByDescending<Zeile> { it.verhaeltnis }.thenByDescending { it.kontrakt.umsatz })
            .take(max)
        if (zeilen.isEmpty()) return null
        val umsatz = Optionsanalyse.revenueOf(gueltig, jetztS)
        return Wert(zeilen, umsatz.calls, umsatz.puts)
    }
}
