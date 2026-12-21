package app.tryfolio.engine

import kotlin.math.pow

// [0.78] Test of the 16-week rhythm for "Wirkt das?": invested in the index only in weeks 13 to 15 of a continuous cycle of
// 16 weeks, against buy and hold.
// Anchor: the week from Monday, 19.10.1987 (crash) counts as week 16 in the method's numbering; week 1 thus
// begins on Monday, 26.10.1987. A week runs from Monday to Sunday, its change is the last close of the week
// against the last close of the previous week. Costs and interest during the waiting time are not considered.
object Rhythmus16 {
    const val LAENGE = 16
    val ANKER: Long = java.time.LocalDate.of(1987, 10, 26).toEpochDay()
    val INVESTIERT = 13..15
    // At least this many full weeks for a statement (about ten years)
    const val MINDEST_WOCHEN = 520

    // Consecutive number of the week since the anchor (also negative) and its position in the cycle (1 to 16).
    fun wochenNummer(tag: Long): Long = Math.floorDiv(tag - ANKER, 7L)
    fun woche(tag: Long): Int = Math.floorMod(wochenNummer(tag), LAENGE.toLong()).toInt() + 1

    // strategie, halten: factor over the whole period; jahr: return per year as a fraction. anteilZeit: share of
    // weeks in the market. imPlus: share of invested weeks with a gain. jeWoche: factor per position of the cycle (16 values).
    data class Ergebnis(
        val von: Long, val bis: Long, val wochen: Int, val strategie: Double, val halten: Double,
        val strategieJahr: Double, val haltenJahr: Double, val anteilZeit: Double, val imPlus: Double, val jeWoche: List<Double>,
    ) {
        val beste: Int get() = jeWoche.indices.maxBy { jeWoche[it] } + 1
        val schwaechste: Int get() = jeWoche.indices.minBy { jeWoche[it] } + 1
    }

    // Monday on which weeks 13 to 15 begin: the current interval if today falls in it, otherwise the next.
    fun beginnGuteWochen(heute: Long): Long {
        val n = wochenNummer(heute)
        val stelle = woche(heute)
        val versatz = if (stelle in INVESTIERT) -(stelle - INVESTIERT.first) else Math.floorMod(INVESTIERT.first - stelle, LAENGE)
        return ANKER + (n + versatz) * 7
    }

    // Rank of weeks 13 to 15 among all 16 windows of three consecutive weeks of the cycle (1 = strongest
    // window). If the rhythm were chance, the rank would be anywhere between 1 and 16.
    fun rang(jeWoche: List<Double>): Int {
        if (jeWoche.size != LAENGE) return LAENGE
        fun fenster(start: Int) = (0 until INVESTIERT.count()).fold(1.0) { a, k -> a * jeWoche[(start - 1 + k) % LAENGE] }
        val eigen = fenster(INVESTIERT.first)
        return 1 + (1..LAENGE).count { fenster(it) > eigen }
    }

    // Up to this rank a window counts as one of the strongest (top quarter)
    const val VORN = 4

    enum class Urteil { BELEGT, NICHT_BELEGT }

    // rangFrueh, rangSpaet: rank in the first and second half of the price series, null if the half is too short. BELEGT only
    // if weeks 13 to 15 were among the strongest windows in the whole period and in both halves: a
    // pattern that only appears in one half is not a rhythm.
    class Pruefung(val gesamt: Ergebnis, val rang: Int, val rangFrueh: Int?, val rangSpaet: Int?, val urteil: Urteil)

    fun pruefen(kurse: List<Pair<Long, Double>>, heute: Long): Pruefung? {
        val g = auswerten(kurse, heute) ?: return null
        val gut = kurse.filter { it.second > 0 && it.second.isFinite() }
        val mitte = gut.size / 2
        val frueh = if (mitte > 0) auswerten(gut.subList(0, mitte), gut[mitte].first)?.let { rang(it.jeWoche) } else null
        val spaet = if (mitte > 0) auswerten(gut.subList(mitte, gut.size), heute)?.let { rang(it.jeWoche) } else null
        val r = rang(g.jeWoche)
        val belegt = r <= VORN && frueh != null && spaet != null && frueh <= VORN && spaet <= VORN
        return Pruefung(g, r, frueh, spaet, if (belegt) Urteil.BELEGT else Urteil.NICHT_BELEGT)
    }

    // kurse: (day since 1970, closing price), ascending. heute: the current week does not count.
    fun auswerten(kurse: List<Pair<Long, Double>>, heute: Long): Ergebnis? {
        val laufend = wochenNummer(heute)
        // Last close per week
        val schluss = LinkedHashMap<Long, Pair<Long, Double>>()
        for (k in kurse) if (k.second > 0 && k.second.isFinite() && wochenNummer(k.first) < laufend) schluss[wochenNummer(k.first)] = k
        val w = schluss.entries.sortedBy { it.key }
        if (w.size < MINDEST_WOCHEN + 1) return null
        val jeWoche = DoubleArray(LAENGE) { 1.0 }
        var strategie = 1.0
        var investiert = 0
        var plus = 0
        for (i in 1 until w.size) {
            // If a week is missing (no trading), the change belongs to the week in which trading resumed
            val f = w[i].value.second / w[i - 1].value.second
            val stelle = Math.floorMod(w[i].key, LAENGE.toLong()).toInt() + 1
            jeWoche[stelle - 1] *= f
            if (stelle in INVESTIERT) {
                strategie *= f
                investiert++
                if (f > 1) plus++
            }
        }
        val von = w.first().value.first
        val bis = w.last().value.first
        val jahre = (bis - von) / 365.25
        if (jahre <= 0 || investiert == 0) return null
        val halten = w.last().value.second / w.first().value.second
        return Ergebnis(
            von, bis, w.size - 1, strategie, halten, strategie.pow(1 / jahre) - 1, halten.pow(1 / jahre) - 1,
            investiert.toDouble() / (w.size - 1), plus.toDouble() / investiert, jeWoche.toList(),
        )
    }
}
