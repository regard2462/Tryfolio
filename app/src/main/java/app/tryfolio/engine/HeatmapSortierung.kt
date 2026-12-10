package app.tryfolio.engine

import kotlin.math.abs

// [0812, Punkt 16 der Zusatzliste] Sortierungen der Werte eines Sektors in der Heatmap: nach Boersenwert (Kachelgroesse),
// Gewinner, Verlierer und Beitrag (Bewegung mal Gewicht, also wer den Sektor am staerksten bewegt). Reine Rechnung auf den Kacheln.
object HeatmapSortierung {

    enum class Art { BOERSENWERT, GEWINNER, VERLIERER, BEITRAG }

    // gewicht: Flaeche der Kachel (Boersenwert), aenderung in Prozent mit Vorzeichen, null ohne Bezugskurs
    data class Wert(val symbol: String, val name: String, val gewicht: Double, val aenderung: Double?)

    // Beitrag in Prozentpunkten des Sektors: Anteil am Gesamtgewicht mal Aenderung
    fun beitrag(w: Wert, summe: Double): Double = if (summe > 0 && w.aenderung != null) w.gewicht / summe * w.aenderung else 0.0

    fun sortieren(werte: List<Wert>, art: Art, n: Int = 5): List<Wert> {
        val summe = werte.sumOf { it.gewicht }
        val mitKurs = werte.filter { it.aenderung != null }
        return when (art) {
            Art.BOERSENWERT -> werte.sortedByDescending { it.gewicht }
            Art.GEWINNER -> mitKurs.filter { it.aenderung!! > 0 }.sortedByDescending { it.aenderung }
            Art.VERLIERER -> mitKurs.filter { it.aenderung!! < 0 }.sortedBy { it.aenderung }
            Art.BEITRAG -> mitKurs.sortedByDescending { abs(beitrag(it, summe)) }
        }.take(n)
    }
}
