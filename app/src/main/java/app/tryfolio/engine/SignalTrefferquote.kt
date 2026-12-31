package app.tryfolio.engine

// [0.88 wave 3] Review of the signals (idea 20): how often did a security's price move in the direction of the signal after an earlier signal (insider purchase, positive or
// warning sign from an 8-K)? Analyst verdicts are already measured by Analystenbilanz (against the index, per house). Measured from the day of the filing, three and six months
// later (91 and 182 calendar days, close of the first trading day from the reference date). For comparison: the share of all days of the series on which the
// price moved in the same direction over the same period. Only numbers, no judgment; from MIN_FAELLE cases on. Without network.
object SignalTrefferquote {

    const val MIN_FAELLE = 3

    // Signals closer together than these days count once (the first)
    const val ABSTAND_TAGE = 30

    // Calendar days until measurement, together with the number of months for the display
    val HORIZONTE: List<Pair<Int, Int>> = listOf(3 to 91, 6 to 182)

    enum class Art { INSIDER_KAUF, INSIDER_VERKAUF, ACHTK }

    // tag: day since 1970 of the filing, richtung: +1 rising prices expected, -1 falling
    class Ereignis(val tag: Long, val richtung: Int)

    // faelle: measurable signals, treffer: of those in the direction of the signal, vergleich: share of all days in the same direction (null without days)
    class Messung(val art: Art, val richtung: Int, val monate: Int, val faelle: Int, val treffer: Int, val vergleich: Double?) {
        val zeigen: Boolean get() = faelle >= MIN_FAELLE
    }

    // First filing per interval: ascending by day, later ones within ABSTAND_TAGE are dropped
    fun declutterBoxes(liste: List<Ereignis>): List<Ereignis> {
        val aus = ArrayList<Ereignis>()
        for (e in liste.sortedBy { it.tag }) if (aus.isEmpty() || e.tag - aus.last().tag >= ABSTAND_TAGE) aus += e
        return aus
    }

    // reihe: (day since 1970, closing price), ascending; prices above zero. null if the series is too short.
    fun measureUp(art: Art, richtung: Int, ereignisse: List<Ereignis>, reihe: List<Pair<Long, Double>>, monate: Int, tage: Int): Messung? {
        if (reihe.size < 2 || richtung == 0) return null
        val tageListe = LongArray(reihe.size) { reihe[it].first }
        val kurs = DoubleArray(reihe.size) { reihe[it].second }
        val letzter = tageListe.last()
        // First index with day >= t (binary search), reihe.size if none
        fun ab(t: Long): Int {
            var lo = 0; var hi = tageListe.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (tageListe[m] < t) lo = m + 1 else hi = m }
            return lo
        }
        fun didWork(i: Int): Boolean? {
            val j = ab(tageListe[i] + tage)
            if (j >= tageListe.size || tageListe[i] + tage > letzter || kurs[i] <= 0.0) return null
            val r = kurs[j] / kurs[i] - 1.0
            return if (richtung > 0) r > 0.0 else r < 0.0
        }
        var faelle = 0; var treffer = 0
        for (e in declutterBoxes(ereignisse.filter { it.richtung == richtung })) {
            val i = ab(e.tag)
            if (i >= tageListe.size) continue
            didWork(i)?.let { faelle++; if (it) treffer++ }
        }
        var alle = 0; var davon = 0
        for (i in tageListe.indices) didWork(i)?.let { alle++; if (it) davon++ }
        return Messung(art, richtung, monate, faelle, treffer, if (alle > 0) davon.toDouble() / alle else null)
    }

    // Both horizons per type, only measurements with enough cases
    fun allOf(art: Art, richtung: Int, ereignisse: List<Ereignis>, reihe: List<Pair<Long, Double>>): List<Messung> =
        HORIZONTE.mapNotNull { (m, t) -> measureUp(art, richtung, ereignisse, reihe, m, t)?.takeIf { it.zeigen } }
}
