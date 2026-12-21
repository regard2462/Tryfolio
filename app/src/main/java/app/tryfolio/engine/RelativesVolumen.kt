package app.tryfolio.engine

// Relative volume: today's volume divided by the average of the last ten trading days. One calculation for movements,
// Radar, Finder and the security bell "Doppeltes Volumen" (double volume); the thresholds stay where they are applied.
object RelativesVolumen {
    const val TAGE = 10

    // null without today's volume or without an average
    fun valueFor(heute: Double, schnitt: Double): Double? =
        if (schnitt > 0 && heute > 0 && heute.isFinite() && schnitt.isFinite()) heute / schnitt else null

    // Average of the last ten completed days with volume; null if there are fewer.
    fun averageFor(volumina: List<Double>): Double? {
        val v = volumina.filter { it > 0 && it.isFinite() }.takeLast(TAGE)
        return if (v.size < TAGE) null else v.average()
    }
}
