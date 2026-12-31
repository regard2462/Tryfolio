package app.tryfolio.engine

import kotlin.math.abs

// Calculations for the globe layers without UI: ranking and country shares of the portfolio.
object GlobusEbenen {
    class Rang(val code: String, val wert: Double)

    // Point on the globe (chokepoints layer): identifier, location in degrees, colour as ARGB
    class Punkt(val id: String, val lon: Double, val lat: Double, val farbe: Int)

    // The n highest and the n lowest values; with fewer than 2n values both lists split the values without duplicates.
    fun rankingOf(werte: List<Rang>, n: Int = 5): Pair<List<Rang>, List<Rang>> {
        val sortiert = werte.filter { it.wert.isFinite() }.sortedByDescending { it.wert }
        val oben = sortiert.take(n)
        val unten = sortiert.drop(oben.size).takeLast(n).reversed()
        return oben to unten
    }

    // Shares of the portfolio value per country (alpha-2, sum of all positions = 1). unzuordenbar: share without a country (ETFs, crypto).
    class Anteile(val nachLand: Map<String, Double>, val unzuordenbar: Double, val summe: Double) {
        val leer: Boolean get() = summe <= 0.0
        // Country with the largest share
        val groesstes: Map.Entry<String, Double>? get() = nachLand.entries.maxByOrNull { it.value }
    }

    // A country from this share on counts as a cluster risk.
    const val KLUMPEN = 0.5

    fun sharesOf(posten: List<Pair<String, Double>>, land: (String) -> String?): Anteile {
        val summe = posten.sumOf { abs(it.second) }
        if (summe <= 0.0) return Anteile(emptyMap(), 0.0, 0.0)
        val je = HashMap<String, Double>()
        var ohne = 0.0
        for ((symbol, wert) in posten) {
            val w = abs(wert)
            val l = land(symbol)?.takeIf { it.isNotBlank() }
            if (l == null) ohne += w else je[l] = (je[l] ?: 0.0) + w
        }
        return Anteile(je.mapValues { it.value / summe }, ohne / summe, summe)
    }
}
