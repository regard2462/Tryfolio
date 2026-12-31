package app.tryfolio.engine

import kotlin.math.abs

// [0812, item 16 of the additional list] Sort orders of a sector's securities in the heatmap: by market cap (tile size),
// winners, losers and contribution (move times weight, i.e. who moves the sector the most). Pure calculation on the tiles.
object HeatmapSortierung {

    enum class Art { BOERSENWERT, GEWINNER, VERLIERER, BEITRAG }

    // gewicht: area of the tile (market cap), aenderung in percent with sign, null without a reference price
    data class Wert(val symbol: String, val name: String, val gewicht: Double, val aenderung: Double?)

    // Contribution in percentage points of the sector: share of the total weight times change
    fun contributionOf(w: Wert, summe: Double): Double = if (summe > 0 && w.aenderung != null) w.gewicht / summe * w.aenderung else 0.0

    fun sortHeatmapValues(werte: List<Wert>, art: Art, n: Int = 5): List<Wert> {
        val summe = werte.sumOf { it.gewicht }
        val mitKurs = werte.filter { it.aenderung != null }
        return when (art) {
            Art.BOERSENWERT -> werte.sortedByDescending { it.gewicht }
            Art.GEWINNER -> mitKurs.filter { it.aenderung!! > 0 }.sortedByDescending { it.aenderung }
            Art.VERLIERER -> mitKurs.filter { it.aenderung!! < 0 }.sortedBy { it.aenderung }
            Art.BEITRAG -> mitKurs.sortedByDescending { abs(contributionOf(it, summe)) }
        }.take(n)
    }
}
