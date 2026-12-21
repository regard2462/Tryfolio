package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Share list for orders in euros: from amount and price per security, buyable unit counts. Sales are
// rounded down to whole units, buys too; the money left over goes unit by unit to the security with the
// largest distance to the target amount, as long as one more unit gets closer to the target than none. The rest remains
// as a leftover amount. With fractional shares every amount is hit exactly. Order fees are not included.
object Stueckliste {

    // betrag: order in euros, positive buy, negative sell. bestand: units in the portfolio (limit when selling),
    // null without a limit.
    data class Posten(val key: String, val preis: Double, val betrag: Double, val bestand: Double? = null)

    // stuecke and betrag signed like the order; betrag is stuecke times price.
    data class Zeile(val key: String, val preis: Double, val stuecke: Double, val betrag: Double)

    // budget: money for the buys (buy total minus what the rounded-down sales bring in less).
    // rest: uninvested part of the budget.
    data class Ergebnis(val zeilen: List<Zeile>, val budget: Double, val rest: Double)

    private const val EPS = 1e-9

    fun calculateIt(posten: List<Posten>, bruchstuecke: Boolean): Ergebnis {
        val gueltig = posten.filter { it.preis.isFinite() && it.preis > 0 && it.betrag.isFinite() }
        val stuecke = HashMap<String, Double>()
        // Sales
        var sollErloes = 0.0
        var erloes = 0.0
        for (p in gueltig) {
            if (p.betrag >= 0) continue
            sollErloes += -p.betrag
            var n = -p.betrag / p.preis
            if (!bruchstuecke) n = floor(n + EPS)
            if (p.bestand != null) n = min(n, if (bruchstuecke) p.bestand else floor(p.bestand + EPS))
            n = max(0.0, n)
            stuecke[p.key] = -n
            erloes += n * p.preis
        }
        // Buys
        val kaeufe = gueltig.filter { it.betrag > 0 }
        val budget = max(0.0, kaeufe.sumOf { it.betrag } - (sollErloes - erloes))
        var rest = budget
        if (bruchstuecke) {
            val summe = kaeufe.sumOf { it.betrag }
            val faktor = if (summe > budget && summe > 0) budget / summe else 1.0
            for (p in kaeufe) { stuecke[p.key] = p.betrag * faktor / p.preis; rest -= p.betrag * faktor }
        } else {
            for (p in kaeufe) { val n = floor(p.betrag / p.preis + EPS); stuecke[p.key] = n; rest -= n * p.preis }
            fun gapIn(p: Posten) = p.betrag - (stuecke[p.key] ?: 0.0) * p.preis
            // If the budget is not enough after rounded-down sales: one unit less where the least is missing
            while (rest < -EPS) {
                val p = kaeufe.filter { (stuecke[it.key] ?: 0.0) >= 1.0 }.minWithOrNull(compareBy<Posten> { gapIn(it) }.thenBy { it.key }) ?: break
                stuecke[p.key] = stuecke.getValue(p.key) - 1.0
                rest += p.preis
            }
            // Leftover money: one more unit where the most is missing, if it is affordable and gets closer to the target
            while (true) {
                val p = kaeufe.filter { it.preis <= rest + EPS && gapIn(it) > it.preis / 2 }
                    .maxWithOrNull(compareBy<Posten> { gapIn(it) }.thenByDescending { it.key }) ?: break
                stuecke[p.key] = stuecke.getValue(p.key) + 1.0
                rest -= p.preis
            }
        }
        val zeilen = gueltig.mapNotNull { p ->
            val n = stuecke[p.key] ?: 0.0
            if (abs(n) < EPS) null else Zeile(p.key, p.preis, n, n * p.preis)
        }
        return Ergebnis(zeilen, budget, max(0.0, rest))
    }

    // From weights (any non-negative numbers) and an amount: target amount per security, then as above.
    fun basketFromWeights(werte: List<Triple<String, Double, Double>>, betrag: Double, bruchstuecke: Boolean): Ergebnis {
        val summe = werte.sumOf { max(0.0, it.third) }
        if (summe <= 0 || betrag <= 0) return Ergebnis(emptyList(), 0.0, 0.0)
        return calculateIt(werte.map { (k, preis, g) -> Posten(k, preis, betrag * max(0.0, g) / summe) }, bruchstuecke)
    }
}
