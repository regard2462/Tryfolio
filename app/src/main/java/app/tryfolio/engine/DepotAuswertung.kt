package app.tryfolio.engine

import java.time.YearMonth
import kotlin.math.abs

// Small evaluations for analytics (0.81): largest drawdown with start, low and recovery, best and worst
// month, best and worst trade. Pure computation on existing series.

// Largest drawdown of a series: from the high (beginn) through the low (tief) to the recovery (erholt, null as long as the old high
// has not been reached again). tiefe is the distance to the high as a fraction (negative).
object RueckgangPhase {

    data class Phase(val beginn: Long, val tief: Long, val erholt: Long?, val tiefe: Double, val ende: Long) {
        val tageBisTief: Long get() = (tief - beginn) / TAG
        // From the high to the recovery, without recovery to the end of the series
        val tageGesamt: Long get() = ((erholt ?: ende) - beginn) / TAG
    }

    private const val TAG = 86_400_000L

    // Rounding residues (under 0.01 percent) do not count as a drawdown. null with fewer than two points.
    fun groesster(reihe: List<Pair<Long, Double>>): Phase? {
        val p = reihe.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        if (p.size < 2) return null
        var hochT = p[0].first
        var hoch = p[0].second
        var besteTiefe = 0.0
        var bHoch = hochT
        var bTief = hochT
        var bHochWert = hoch
        for (i in 1 until p.size) {
            val (t, v) = p[i]
            if (v >= hoch) { hoch = v; hochT = t; continue }
            val d = v / hoch - 1.0
            if (d < besteTiefe) { besteTiefe = d; bHoch = hochT; bTief = t; bHochWert = hoch }
        }
        if (besteTiefe > -1e-4) return null
        val erholt = p.firstOrNull { it.first > bTief && it.second >= bHochWert }?.first
        return Phase(bHoch, bTief, erholt, besteTiefe, p.last().first)
    }
}

object Monatsextreme {

    data class Extreme(val bester: Pair<YearMonth, Double>, val schlechtester: Pair<YearMonth, Double>)

    // Monthly returns as a fraction; null below two months (otherwise best and worst would be the same).
    fun auswerten(monate: Map<YearMonth, Double>): Extreme? {
        val m = monate.filterValues { it.isFinite() }
        if (m.size < 2) return null
        val b = m.maxByOrNull { it.value } ?: return null
        val s = m.minByOrNull { it.value } ?: return null
        return Extreme(b.key to b.value, s.key to s.value)
    }
}

object Geschaeftsextreme {

    data class Extreme(val bestes: Geschaeftsauswertung.Geschaeft, val schlechtestes: Geschaeftsauswertung.Geschaeft)

    // Best and worst closed trade by result in euros; null without a gain or without a loss.
    fun auswerten(geschaefte: List<Geschaeftsauswertung.Geschaeft>): Extreme? {
        val b = geschaefte.maxByOrNull { it.euro }?.takeIf { it.euro > 0 } ?: return null
        val s = geschaefte.minByOrNull { it.euro }?.takeIf { it.euro < 0 } ?: return null
        return Extreme(b, s)
    }

    // Average gain divided by the average loss (absolute). Unlike the profit factor (sum of gains divided by
    // sum of losses) it highlights how large a gain is against a loss on average. null without both.
    fun gewinnVerlustVerhaeltnis(v: Risiko.Verkaeufe): Double? {
        val g = v.mittelGewinn ?: return null
        val l = v.mittelVerlust?.let { abs(it) }?.takeIf { it > 0 } ?: return null
        return g / l
    }
}
