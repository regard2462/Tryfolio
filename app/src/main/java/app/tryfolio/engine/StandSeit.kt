package app.tryfolio.engine

// „Hoechster Stand seit …“ (highest level since) and „tiefster Stand seit …“ (lowest level since) for every long series (index, interest
// rate, VIX, commodity price, metric, positioning, sentiment): when was the series last at least as high (as low) as today? A statement
// is only made if that was at least a year ago. If there was no such value in the whole series, today's is a record; that
// only counts for complete series (entire archive), not for an excerpt of the last years.
object StandSeit {

    const val JAHR_MS = 365L * 86_400_000L

    enum class Art { HOCH, TIEF }

    // seit: time (ms) of the last earlier value that was at least as high (low); for rekord the start of the series
    data class Ergebnis(val art: Art, val seit: Long, val rekord: Boolean = false)

    // punkte: (time in ms, value), oldest first; the last point is today's value.
    fun verify(punkte: List<Pair<Long, Double>>, vollstaendig: Boolean = false, minAbstand: Long = JAHR_MS): Ergebnis? {
        if (punkte.size < 2) return null
        val (t, v) = punkte.last()
        if (!v.isFinite()) return null
        if (t - punkte.first().first < minAbstand) return null
        // The direction follows from the last differing previous value (equal values directly before belong to today's level):
        // above it it can only be a high, below it only a low
        var j = punkte.size - 2
        while (j >= 0 && punkte[j].second == v) j--
        if (j < 0) return null
        return if (punkte[j].second < v) suchen(punkte, j, t, Art.HOCH, vollstaendig, minAbstand) { it >= v }
        else suchen(punkte, j, t, Art.TIEF, vollstaendig, minAbstand) { it <= v }
    }

    private inline fun suchen(
        punkte: List<Pair<Long, Double>>, ab: Int, t: Long, art: Art, vollstaendig: Boolean, minAbstand: Long, erreicht: (Double) -> Boolean,
    ): Ergebnis? {
        for (i in ab downTo 0) {
            if (erreicht(punkte[i].second)) return if (t - punkte[i].first >= minAbstand) Ergebnis(art, punkte[i].first) else null
        }
        return if (vollstaendig) Ergebnis(art, punkte.first().first, rekord = true) else null
    }

    // Like pruefen, for an own current value beyond the series (such as the current price against a daily series up to yesterday)
    fun asOfWithValue(reihe: List<Pair<Long, Double>>, jetzt: Long, wert: Double, vollstaendig: Boolean = false): Ergebnis? =
        verify(reihe.filter { it.first < jetzt } + (jetzt to wert), vollstaendig)

    // Rank of today's value in the whole series: share of points (in percent, rounded) that were at most as high
    fun rankOf(punkte: List<Pair<Long, Double>>): Int? {
        if (punkte.size < 2) return null
        val v = punkte.last().second
        return Math.round(punkte.count { it.second <= v } * 100.0 / punkte.size).toInt()
    }
}
