package app.tryfolio.engine

import kotlin.math.ln
import kotlin.math.sqrt

// Market power (0.77): how well a company holds its position against competitors, approximated from metrics. Three building blocks,
// each 0 to 100 points, from the annual statements in the stock finder's storage (FinderBilanz) and the catalog:
//  - Market position: revenue share of the catalog's industry (rank and concentration of the three largest);
//  - Pricing power: gross margin, otherwise operating margin, against the industry median;
//  - Durability: lowest return on capital across the years and fluctuation of the operating margin.
// The level of return on equity and profit margin in the last year measures quality; market power measures position in
// the industry and duration. If the basis of a building block is missing, it does not count (nothing is guessed). Pure calculation.
object Marktmacht {

    enum class Teil { STELLUNG, PREISMACHT, BESTAENDIGKEIT }

    enum class Stufe { HOCH, MITTEL, GERING }

    // Levels by the average of the available building blocks; from two building blocks.
    const val HOCH_AB = 62.0
    const val MITTEL_AB = 42.0

    // A comparison (median, revenue share) needs at least this many securities of an industry.
    const val MIN_VERGLEICH = 5

    // The revenue share applies if revenue is available for at least this fraction of the industry's catalog securities:
    // otherwise the share of the rest would be larger than that of the whole industry.
    const val ABDECKUNG = 0.6

    // Durability needs at least three years.
    const val MIN_JAHRE = 3

    // Tax rate of the return on capital if the statement names no plausible one.
    private const val STEUER = 0.21

    // A security with the series from its annual statements: revenue of the latest year in euros, per year gross margin,
    // operating margin and return on capital after tax (all in percent, oldest first).
    class Eingabe(
        val symbol: String,
        val branche: String,
        val umsatz: Double?,
        val brutto: List<Double>,
        val betrieb: List<Double>,
        val rendite: List<Double>,
    )

    data class Stellung(val anteil: Double, val rang: Int, val von: Int)

    // Numbers behind the points, for the justification.
    data class Angaben(
        val stellung: Stellung? = null,
        // Pricing power: margin (average of the years) and industry median; brutto says which margin
        val brutto: Boolean = true,
        val marge: Double? = null,
        val branchenMarge: Double? = null,
        val jahreUeber: Int = 0,
        val jahre: Int = 0,
        // Durability: lowest return on capital, number of years, whether the margin stayed calm
        val renditeMin: Double? = null,
        val renditeJahre: Int = 0,
        val margeRuhig: Boolean? = null,
    )

    data class Ergebnis(val punkte: Double?, val stufe: Stufe?, val teile: Map<Teil, Double>, val angaben: Angaben)

    private fun clampValue(v: Double) = v.coerceIn(0.0, 100.0)

    // Market position: 10 % revenue share gives 50 points, each doubling 22 more; as oligopoly (among the three largest,
    // the three together with at least 60 %) eight points extra.
    fun positionPoints(anteil: Double, rang: Int, spitze3: Double): Double {
        if (!(anteil > 0)) return 0.0
        val oligopol = if (rang <= 3 && spitze3 >= 60.0) 8.0 else 0.0
        return clampValue(50.0 + 22.0 * ln(anteil / 10.0) / ln(2.0) + oligopol)
    }

    // Pricing power: equal to the median 50 points, two more per percentage point above.
    fun pricingPowerPoints(marge: Double, median: Double): Double = clampValue(50.0 + (marge - median) * 2.0)

    // Return on capital: lowest annual return of 20 % and more gives 100 points, 0 or less gives zero.
    fun yieldPoints(niedrigste: Double): Double = clampValue(niedrigste * 5.0)

    // Fluctuation of the operating margin: coefficient of variation 0 gives 100 points, 0.5 and more zero; without profit zero.
    fun stabilityPoints(marge: List<Double>): Double {
        val m = marge.average()
        if (!(m > 0)) return 0.0
        val streu = sqrt(marge.sumOf { (it - m) * (it - m) } / marge.size)
        return clampValue(100.0 - streu / m * 200.0)
    }

    // Series from the annual statements. euroJe: units of the reporting currency per euro (null: revenue unknown).
    fun inputFor(symbol: String, branche: String, jahre: List<Qualitaet.Jahr>, euroJe: Double?): Eingabe {
        val mitUmsatz = jahre.filter { (it.umsatz ?: 0.0) > 0 }
        val brutto = mitUmsatz.mapNotNull { j -> j.bruttogewinn?.let { it / j.umsatz!! * 100.0 } }.filter { it.isFinite() && it <= 100.0 }
        val betrieb = mitUmsatz.mapNotNull { j -> j.ebit?.let { it / j.umsatz!! * 100.0 } }.filter { it.isFinite() }
        val rendite = jahre.mapNotNull { j ->
            val eingesetzt = (j.bilanzsumme ?: return@mapNotNull null) - (j.kurzfristSchulden ?: return@mapNotNull null)
            val ebit = j.ebit ?: return@mapNotNull null
            val steuer = j.steuersatz?.takeIf { it in 0.0..0.5 } ?: STEUER
            if (eingesetzt > 0) ebit * (1.0 - steuer) / eingesetzt * 100.0 else null
        }.filter { it.isFinite() }
        val umsatz = jahre.lastOrNull { (it.umsatz ?: 0.0) > 0 }?.umsatz?.let { u -> euroJe?.takeIf { it > 0 }?.let { u / it } }
        return Eingabe(symbol, branche, umsatz?.takeIf { it.isFinite() }, brutto, betrieb, rendite)
    }

    private fun median(werte: List<Double>): Double? {
        if (werte.size < MIN_VERGLEICH) return null
        val s = werte.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    private class Branche(val stellung: Map<String, Stellung>, val spitze3: Double, val medianBrutto: Double?, val medianBetrieb: Double?)

    // Rates all securities. mitglieder: number of catalog securities per industry (for the coverage of the revenue share); if an
    // industry is missing, the securities with revenue count themselves. The comparison is per industry across all passed securities,
    // so pass the whole known universe, not just the selected market.
    fun evaluate(eingaben: Collection<Eingabe>, mitglieder: Map<String, Int> = emptyMap()): Map<String, Ergebnis> {
        val branchen = eingaben.filter { it.branche.isNotBlank() }.groupBy { it.branche }.mapValues { (b, l) ->
            val umsaetze = l.filter { (it.umsatz ?: 0.0) > 0 }.sortedByDescending { it.umsatz }
            val alle = mitglieder[b] ?: umsaetze.size
            val summe = umsaetze.sumOf { it.umsatz!! }
            val traegt = umsaetze.size >= MIN_VERGLEICH && umsaetze.size >= ABDECKUNG * alle && summe > 0
            val stellung = if (traegt) umsaetze.mapIndexed { i, e -> e.symbol to Stellung(e.umsatz!! / summe * 100.0, i + 1, umsaetze.size) }.toMap() else emptyMap()
            val spitze = if (traegt) umsaetze.take(3).sumOf { it.umsatz!! } / summe * 100.0 else 0.0
            Branche(
                stellung, spitze,
                median(l.filter { it.brutto.size >= 2 }.map { it.brutto.average() }),
                median(l.filter { it.betrieb.size >= 2 }.map { it.betrieb.average() }),
            )
        }
        return eingaben.mapNotNull { e ->
            val b = branchen[e.branche] ?: return@mapNotNull null
            val teile = LinkedHashMap<Teil, Double>()
            var angaben = Angaben()
            b.stellung[e.symbol]?.let { s ->
                teile[Teil.STELLUNG] = positionPoints(s.anteil, s.rang, b.spitze3)
                angaben = angaben.copy(stellung = s)
            }
            // Gross margin where security and industry report it, otherwise the operating margin
            val vergleich: Triple<List<Double>, Double?, Boolean> = when {
                e.brutto.size >= 2 && b.medianBrutto != null -> Triple(e.brutto, b.medianBrutto, true)
                e.betrieb.size >= 2 && b.medianBetrieb != null -> Triple(e.betrieb, b.medianBetrieb, false)
                else -> Triple(emptyList(), null, true)
            }
            val (reihe, median, brutto) = vergleich
            if (median != null && reihe.isNotEmpty()) {
                val mittel = reihe.average()
                teile[Teil.PREISMACHT] = pricingPowerPoints(mittel, median)
                angaben = angaben.copy(brutto = brutto, marge = mittel, branchenMarge = median, jahreUeber = reihe.count { it > median }, jahre = reihe.size)
            }
            // [RM-21] For banks and insurers the return on capital from EBIT and total assets says nothing (deposits are not debt in the
            // sense of the formula): there only the calmness of the margin counts
            val ohneKapitalrendite = !Aktienfinder.withFinancials(e.branche)
            if (e.betrieb.size >= MIN_JAHRE && (ohneKapitalrendite || e.rendite.size >= MIN_JAHRE)) {
                val ruhe = stabilityPoints(e.betrieb)
                if (ohneKapitalrendite) {
                    teile[Teil.BESTAENDIGKEIT] = ruhe
                    angaben = angaben.copy(margeRuhig = ruhe >= 50.0)
                } else {
                    val tief = e.rendite.min()
                    teile[Teil.BESTAENDIGKEIT] = (yieldPoints(tief) + ruhe) / 2
                    angaben = angaben.copy(renditeMin = tief, renditeJahre = e.rendite.size, margeRuhig = ruhe >= 50.0)
                }
            }
            if (teile.isEmpty()) return@mapNotNull null
            val punkte = teile.values.average()
            e.symbol to Ergebnis(punkte, levelOf(punkte, teile.size), teile, angaben)
        }.toMap()
    }

    // Level from the average; none with only one building block.
    fun levelOf(punkte: Double, bausteine: Int): Stufe? = when {
        bausteine < 2 -> null
        punkte >= HOCH_AB -> Stufe.HOCH
        punkte >= MITTEL_AB -> Stufe.MITTEL
        else -> Stufe.GERING
    }
}
