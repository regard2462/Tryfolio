package app.tryfolio.engine

import kotlin.math.floor

// Small pure calculations of the corrections from round 7, second pass.
object Runde7eLogik {

    // Whole percentages that add up to 100 (largest remainder first), so that a list of weights does not come to 99 or 101.
    // anteile: sum about 1; returned in the same order.
    fun wholePercents(anteile: List<Double>): List<Int> {
        if (anteile.isEmpty()) return emptyList()
        val summe = anteile.sum()
        if (summe <= 0.0) return anteile.map { 0 }
        val roh = anteile.map { it / summe * 100.0 }
        val unten = roh.map { floor(it).toInt() }.toMutableList()
        var fehlt = 100 - unten.sum()
        for (i in roh.indices.sortedByDescending { roh[it] - unten[it] }) {
            if (fehlt <= 0) break
            unten[i]++
            fehlt--
        }
        return unten
    }
}
