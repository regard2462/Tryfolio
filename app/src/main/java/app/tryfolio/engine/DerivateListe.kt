package app.tryfolio.engine

import kotlin.math.abs

// Sorting of the warrants (0.81): default is closeness to the price. An at-the-money warrant has a delta of about 0.5
// (calls) or -0.5 (puts); the further the delta is from that, the further the warrant is deep in the money (near 1)
// or far out of the money (near 0, practically worthless).
object DerivateListe {
    const val GELD_DELTA = 0.5

    fun distanceFromMoney(delta: Double): Double = abs(abs(delta) - GELD_DELTA)

    // Distance of the strike to the price in percent of the price (0 = at the money).
    fun strikeDistance(basis: Double, spot: Double): Double = if (spot > 0.0 && basis.isFinite()) abs(basis / spot - 1.0) * 100.0 else Double.MAX_VALUE

    // „Nahe am Kurs“: by the distance of the strike to the price, at equal distance the shorter term first. The
    // delta is no good for this: a long-running warrant far out of the money also has 0.5 at high volatility.
    fun <T> atSpot(liste: List<Pair<T, Double>>, spot: Double, basis: (T) -> Double, verfall: (T) -> Long): List<Pair<T, Double>> =
        liste.sortedWith(compareBy({ strikeDistance(basis(it.first), spot) }, { verfall(it.first) }))

    // „Nahe am Kurs“ means at most this far away: strike in percent of the price above or below the price. Further away
    // a warrant is not listed under this heading (it can be found via sorting by delta).
    const val NAHE_MAX_PROZENT = 20.0

    fun isNearStrike(basis: Double, spot: Double): Boolean = strikeDistance(basis, spot) <= NAHE_MAX_PROZENT

    // Only warrants within the minimum closeness, sorted by distance; without such a warrant the whole list by
    // distance (the heading then says so, see isDistanceOnly).
    fun <T> closeTo(liste: List<Pair<T, Double>>, spot: Double, basis: (T) -> Double, verfall: (T) -> Long): List<Pair<T, Double>> {
        val alle = atSpot(liste, spot, basis, verfall)
        return alle.filter { isNearStrike(basis(it.first), spot) }.ifEmpty { alle }
    }

    fun <T> isDistanceOnly(liste: List<Pair<T, Double>>, spot: Double, basis: (T) -> Double): Boolean =
        liste.isNotEmpty() && liste.none { isNearStrike(basis(it.first), spot) }

    // Pairs of product and delta, the warrant with the delta closest to 0.5 first.
    fun <T> sortedByMoneyness(liste: List<Pair<T, Double>>): List<Pair<T, Double>> = liste.sortedBy { distanceFromMoney(it.second) }
}
