package app.tryfolio.engine

// Display of employee counts as bars (0.77): complete the series from Wikidata with the current value of the row
// "Mitarbeitende", so that chart and row show the same number, plus change and year axis.
object MitarbeiterAnsicht {
    // Series with the current value (Yahoo, from the last annual report) and its year. If the series is older, the
    // value is added as last bar; if there is already another value for the same year, the current one applies, so that the row
    // above does not differ from the chart. If the series is newer or the year is missing, it stays unchanged.
    fun withCurrent(reihe: List<MitarbeiterReihe.Punkt>, aktuell: Long, jahr: Int?): List<MitarbeiterReihe.Punkt> {
        if (aktuell <= 0 || jahr == null || reihe.isEmpty()) return reihe
        val letzte = reihe.last()
        return when {
            jahr > letzte.jahr -> reihe + MitarbeiterReihe.Punkt(jahr, aktuell)
            jahr == letzte.jahr && letzte.anzahl != aktuell -> reihe.dropLast(1) + MitarbeiterReihe.Punkt(jahr, aktuell)
            else -> reihe
        }
    }

    // Change from the first to the last value in percent; null without two values or with zero at the start
    fun changeBetween(reihe: List<MitarbeiterReihe.Punkt>): Double? {
        if (reihe.size < 2) return null
        val erste = reihe.first().anzahl
        if (erste <= 0) return null
        return (reihe.last().anzahl.toDouble() / erste - 1.0) * 100.0
    }

    // The chart shows at most this many years (the latest)
    const val MAX_JAHRE = 15

    // Shorten the series to the last MAX_JAHRE years, counted from the latest year
    fun lastOne(reihe: List<MitarbeiterReihe.Punkt>): List<MitarbeiterReihe.Punkt> {
        if (reihe.isEmpty()) return reihe
        val grenze = reihe.maxOf { it.jahr } - MAX_JAHRE
        return reihe.filter { it.jahr > grenze }
    }

    // Slots on the year axis: one slot per year from the first to the last year
    fun indexPlacements(reihe: List<MitarbeiterReihe.Punkt>): Int =
        if (reihe.isEmpty()) 0 else reihe.maxOf { it.jahr } - reihe.minOf { it.jahr } + 1

    // Slot (from 0) of a year on the axis
    fun placeFor(reihe: List<MitarbeiterReihe.Punkt>, jahr: Int): Int = jahr - reihe.minOf { it.jahr }

    // Slots under which a year number is shown: always the first and last, in between at even spacing as
    // many that numbers and neighbors do not touch (distance of centers at least markenBreite plus clearance).
    // Counted from the first slot; a slot too close to the last one is dropped.
    fun marksOf(plaetze: Int, spalte: Float, markenBreite: Float, luft: Float = 0.3f): List<Int> {
        if (plaetze <= 0) return emptyList()
        if (plaetze == 1) return listOf(0)
        val noetig = markenBreite * (1f + luft)
        val schritt = if (spalte <= 0f) plaetze else kotlin.math.ceil(noetig / spalte).toInt().coerceAtLeast(1)
        val letzter = plaetze - 1
        val aus = ArrayList<Int>()
        var i = 0
        while (i < letzter) {
            if (letzter - i >= schritt) aus.add(i)
            i += schritt
        }
        // The first slot stays even if it would come too close to the last one (only with very wide numbers)
        if (aus.isEmpty() || aus.first() != 0) aus.add(0, 0)
        aus.add(letzter)
        return aus
    }
}
