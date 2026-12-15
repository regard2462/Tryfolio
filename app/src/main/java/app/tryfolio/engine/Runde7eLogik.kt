package app.tryfolio.engine

import kotlin.math.floor

// Kleine reine Rechnungen der Korrekturen aus Runde 7, zweiter Durchgang.
object Runde7eLogik {

    // Ganze Prozent, die sich zu 100 summieren (groesster Rest zuerst), damit eine Liste von Gewichten nicht auf 99 oder 101 kommt.
    // anteile: Summe etwa 1; Rueckgabe in derselben Reihenfolge.
    fun ganzProzent(anteile: List<Double>): List<Int> {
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
