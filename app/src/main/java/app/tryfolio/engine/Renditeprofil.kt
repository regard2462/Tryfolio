package app.tryfolio.engine

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.pow

// Additional metrics on the portfolio history: the largest drawdowns with start, low and recovery, monthly returns against a
// benchmark index (up and down capture), Omega and gain to pain. Series are time (ms) and level
// (index or price, greater than zero), ascending.
object Renditeprofil {

    private const val TAG = 86_400_000L

    // A drawdown: last peak (beginn), lowest point (tief) and the first point that reaches the old peak
    // again (erholung, null while it is below). tiefe as a positive fraction.
    data class Phase(val beginn: Long, val tief: Long, val erholung: Long?, val tiefe: Double) {
        val tageBisTief: Long get() = (tief - beginn) / TAG
        val tageBisErholung: Long? get() = erholung?.let { (it - tief) / TAG }
        // Duration from the peak to recovery, otherwise to the end of the series (ende)
        fun totalDays(ende: Long): Long = ((erholung ?: ende) - beginn) / TAG
    }

    // All drawdowns from the threshold mindest (fraction), deepest first, at most anzahl.
    fun drawdowns(index: List<Pair<Long, Double>>, anzahl: Int = 5, mindest: Double = 0.01): List<Phase> {
        val p = index.filter { it.second.isFinite() && it.second > 0 }
        if (p.size < 2) return emptyList()
        val aus = ArrayList<Phase>()
        var hochZeit = p.first().first
        var hoch = p.first().second
        var tiefZeit = hochZeit
        var tief = hoch
        fun closeIt(erholung: Long?) {
            val tiefe = 1 - tief / hoch
            if (tiefe >= mindest) aus += Phase(hochZeit, tiefZeit, erholung, tiefe)
        }
        for (i in 1 until p.size) {
            val (t, v) = p[i]
            if (v >= hoch) {
                if (tief < hoch) closeIt(t)
                hochZeit = t; hoch = v; tiefZeit = t; tief = v
            } else if (v < tief) {
                tiefZeit = t; tief = v
            }
        }
        if (tief < hoch) closeIt(null)
        return aus.sortedByDescending { it.tiefe }.take(anzahl)
    }

    // Returns per calendar month from the series and, in the same interval, from the benchmark (last level up to the same
    // time). The first and last month are as long as the series reaches. Intervals without a benchmark price are missing.
    fun monthPairs(index: List<Pair<Long, Double>>, vergleich: List<Pair<Long, Double>>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<Double, Double>> {
        val p = index.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        val v = vergleich.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        if (p.size < 2 || v.isEmpty()) return emptyList()
        fun monthOf(t: Long): Int = Instant.ofEpochMilli(t).atZone(zone).let { it.year * 12 + it.monthValue }
        // Boundaries: first point, last point of each month
        val grenzen = ArrayList<Pair<Long, Double>>()
        grenzen += p.first()
        for (i in 1 until p.size) {
            if (monthOf(p[i].first) != monthOf(p[i - 1].first) && p[i - 1].first > grenzen.last().first) grenzen += p[i - 1]
        }
        if (p.last().first > grenzen.last().first) grenzen += p.last()
        val zeiten = LongArray(v.size) { v[it].first }
        fun stateOf(t: Long): Double? {
            var lo = 0
            var hi = zeiten.size - 1
            var pos = -1
            while (lo <= hi) {
                val m = (lo + hi) ushr 1
                if (zeiten[m] <= t) { pos = m; lo = m + 1 } else hi = m - 1
            }
            return if (pos >= 0) v[pos].second else null
        }
        val aus = ArrayList<Pair<Double, Double>>()
        for (i in 1 until grenzen.size) {
            val a = stateOf(grenzen[i - 1].first) ?: continue
            val b = stateOf(grenzen[i].first) ?: continue
            aus += (grenzen[i].second / grenzen[i - 1].second - 1) to (b / a - 1)
        }
        return aus
    }

    // Capture of the benchmark's moves: mean monthly return (geometric) in its rising months divided
    // by its own, likewise for falling months. 1 means equally strong; null with fewer than mindest months.
    data class Anteile(val aufwaerts: Double?, val abwaerts: Double?, val monateAuf: Int, val monateAb: Int)

    fun sharesOf(paare: List<Pair<Double, Double>>, mindest: Int = 3): Anteile {
        fun geometricGrowth(r: List<Double>): Double = r.fold(1.0) { a, x -> a * (1 + x) }.pow(1.0 / r.size) - 1
        fun partOf(l: List<Pair<Double, Double>>): Double? {
            if (l.size < mindest) return null
            val nenner = geometricGrowth(l.map { it.second })
            return if (abs(nenner) < 1e-9) null else geometricGrowth(l.map { it.first }) / nenner
        }
        val auf = paare.filter { it.second > 0 }
        val ab = paare.filter { it.second < 0 }
        return Anteile(partOf(auf), partOf(ab), auf.size, ab.size)
    }

    // Omega: sum of returns above the threshold divided by the sum of shortfalls below it. null without a shortfall
    // or with fewer than mindest returns.
    fun omega(renditen: List<Double>, schwelle: Double = 0.0, mindest: Int = 6): Double? {
        if (renditen.size < mindest) return null
        val gewinn = renditen.sumOf { maxOf(it - schwelle, 0.0) }
        val verlust = renditen.sumOf { maxOf(schwelle - it, 0.0) }
        return if (verlust < 1e-12) null else gewinn / verlust
    }

    // Gain to pain: sum of all monthly returns divided by the absolute value of the sum of the losing months.
    fun gainToPain(renditen: List<Double>, mindest: Int = 6): Double? {
        if (renditen.size < mindest) return null
        val schmerz = -renditen.filter { it < 0 }.sum()
        return if (schmerz < 1e-12) null else renditen.sum() / schmerz
    }
}
