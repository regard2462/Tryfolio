package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt
import kotlin.math.abs

// Option writing per security (0.76): the call and the put that best fit the chosen distance from the price and the chosen
// term. Calculated with the bid price, as in the writer table of the options card.
object StillhalterListe {

    val ABSTAENDE = listOf(3, 5, 10, 15)
    val LAUFZEITEN = listOf(30, 45, 60)

    data class Vorschlag(
        val call: Boolean,
        val strike: Double,
        val verfall: Long,
        val tage: Int,
        val praemie: Double,
        val renditeJahr: Double,
        val ausserhalb: Double?,
        val spread: Double?,
        // null: earnings date unknown
        val zahlenVorVerfall: Boolean?,
    )

    data class Ergebnis(val call: Vorschlag?, val put: Vorschlag?)

    private const val TAG_S = 86_400L

    // Maximum deviation of the expiry from the desired term in days
    const val TOLERANZ = 15

    // The expiry date that best fits the term if it is missing from the loaded chain; null if it is already there
    // or none fits. For securities with weekly and daily options the chain carries only the nearest dates.
    fun missingExpiry(termine: List<Long>, vorhanden: Set<Long>, laufzeit: Int, jetztS: Long): Long? {
        fun daysOf(v: Long) = ((v - jetztS) / TAG_S).toInt()
        val bester = termine.filter { daysOf(it) >= 5 }.minByOrNull { abs(daysOf(it) - laufzeit) }?.takeIf { abs(daysOf(it) - laufzeit) <= TOLERANZ } ?: return null
        return bester.takeIf { it !in vorhanden }
    }

    // abstandPct: desired distance of the strike from the price in percent, laufzeit: desired remaining term in
    // days. zahlenS: next earnings date in seconds. The expiry may deviate from the term by at most 15
    // days, the distance must lie between half and one and a half times the desired one.
    fun pickFrom(kurs: Double, kontrakte: List<Kontrakt>, abstandPct: Int, laufzeit: Int, jetztS: Long, zahlenS: Long?, zins: Double = Pricing.RATE): Ergebnis {
        if (kurs <= 0) return Ergebnis(null, null)
        fun daysOf(v: Long) = ((v - jetztS) / TAG_S).toInt()
        val verfall = kontrakte.map { it.verfall }.distinct().filter { daysOf(it) >= 5 }
            .minByOrNull { abs(daysOf(it) - laufzeit) }?.takeIf { abs(daysOf(it) - laufzeit) <= TOLERANZ } ?: return Ergebnis(null, null)
        val t = daysOf(verfall)
        val a = abstandPct / 100.0
        // Without a bid price (market closed) the last trade price counts, otherwise whole securities and terms would be missing
        fun priceFor(k: Kontrakt) = if (k.geld > 0) k.geld else k.letzter
        val am = kontrakte.filter { it.verfall == verfall && priceFor(it) > 0 }
        fun suggestionFor(call: Boolean): Vorschlag? {
            val ziel = if (call) kurs * (1 + a) else kurs * (1 - a)
            val k = am.filter { it.call == call && (if (call) it.strike > kurs else it.strike < kurs) }
                .filter { abs(it.strike / kurs - 1) in a * 0.5..a * 1.5 }
                .minByOrNull { abs(it.strike - ziel) } ?: return null
            val r = priceFor(k) / (if (call) kurs else k.strike)
            val chance = Optionsanalyse.exerciseProbability(kurs, k.strike, k.iv, call, t / 365.0, zins)?.let { 1 - it }
            val spread = if (k.brief >= k.geld && k.brief > 0) (k.brief - k.geld) / ((k.brief + k.geld) / 2) else null
            val zahlen = zahlenS?.let { it > jetztS && it <= verfall + TAG_S }
            return Vorschlag(call, k.strike, verfall, t, priceFor(k), r * 365 / t, chance, spread, zahlen)
        }
        return Ergebnis(suggestionFor(true), suggestionFor(false))
    }
}
