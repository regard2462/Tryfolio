package app.tryfolio.engine

import kotlin.math.abs

// Core statements of collapsed lists on the security page (0.77): from when expanding is worthwhile, direction and
// net of a list of filings, largest share and the strongest change of the trends.
object ListenKern {
    // More than three rows: from here expanding is worthwhile, below that the list is shown right away.
    const val LOHNT_AB = 3

    fun isWorthNetting(zeilen: Int): Boolean = zeilen > LOHNT_AB

    // Purchases minus sales; without one of the two sums there is no net.
    fun netPositions(kauf: Double?, verkauf: Double?): Double? = if (kauf == null || verkauf == null) null else kauf - verkauf

    // 1 rising, -1 falling, 0 equal or unknown; rounding residues count as equal.
    fun directionOf(wert: Double?): Int = when {
        wert == null || !wert.isFinite() || abs(wert) < 0.005 -> 0
        wert > 0 -> 1
        else -> -1
    }

    fun largestPhase(anteile: List<Double>): Double? = anteile.filter { it.isFinite() }.maxOrNull()

    // Sum of the shares (top n together); non-finite values do not count.
    fun totalOf(anteile: List<Double>): Double = anteile.filter { it.isFinite() }.sum()

    // Change in percent; without a comparison value (null or not positive) no value.
    fun percentOf(aktuell: Double, vorher: Double?): Double? =
        if (vorher == null || vorher <= 0.0) null else (aktuell / vorher - 1) * 100

    // One source of the trends: unit (0 mentions, 1 views), change to the previous week in percent and weight
    // (number behind it), so that the core statement comes from the source with the most numbers.
    class TrendQuelle(val einheit: Int, val prozent: Double?, val gewicht: Double, val name: String = "")

    class Trend(val prozent: Double?, val einheit: Int, val quellen: Int, val name: String = "")

    // Core statement of the trends: change of the most important source with a comparison value, otherwise only the number of sources.
    fun trend(quellen: List<TrendQuelle>): Trend? {
        if (quellen.isEmpty()) return null
        val q = quellen.filter { it.prozent != null && it.prozent.isFinite() }.maxByOrNull { it.gewicht }
        return Trend(q?.prozent, q?.einheit ?: 0, quellen.size, q?.name.orEmpty())
    }
}
