package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

// Risk metrics of a value series, computed with the returns between the points (daily or weekly).
// The number of points per year follows from the series. Sharpe and Sortino measure the return above the
// risk-free rate (zins per year, 0,02 = 2 percent), as is customary in the field.
object Risiko {

    data class Kennzahlen(
        // About 252 for trading days, 52 for weeks.
        val proJahr: Double,
        val sharpe: Double?,
        val sortino: Double?,
        val calmar: Double?,
        // In percentage points: root of the mean squared distance to the last high.
        val ulcer: Double,
        // Loss that was not exceeded in 95 percent of the intervals. Positive, 0,02 = 2 percent.
        val var95: Double?,
        // Mean loss in the worst 5 percent of the intervals, positive.
        val es95: Double?,
        // In days. Keeps running while the old high has not been reached again.
        val rueckgangTage: Long,
        val laufend: Boolean,
    )

    data class Vergleich(val beta: Double, val alphaProJahr: Double, val korrelation: Double)

    private const val TAG = 86_400_000.0

    // One value per calendar day (UTC), the last of the day. Otherwise a portfolio with securities on several exchanges has several
    // points per day, and each return would cover only part of the day.
    fun dailyOnly(reihe: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        if (reihe.size < 2) return reihe
        val aus = ArrayList<Pair<Long, Double>>(reihe.size)
        for (p in reihe.sortedBy { it.first }) {
            if (aus.isNotEmpty() && Math.floorDiv(aus.last().first, TAG.toLong()) == Math.floorDiv(p.first, TAG.toLong())) aus[aus.lastIndex] = p
            else aus += p
        }
        return aus
    }

    private fun returnsOf(reihe: List<Pair<Long, Double>>): List<Double> =
        (1 until reihe.size).mapNotNull { i -> if (reihe[i - 1].second > 0 && reihe[i].second > 0) reihe[i].second / reihe[i - 1].second - 1 else null }

    // The returns from which kennzahlen computes (one value per calendar day), e.g. for a distribution including VaR and ES.
    fun dailyReturns(reihe: List<Pair<Long, Double>>): List<Double> = returnsOf(dailyOnly(reihe))

    internal fun quantileOfSorted(sortiert: List<Double>, q: Double): Double {
        if (sortiert.size == 1) return sortiert[0]
        val pos = q * (sortiert.size - 1)
        val i = floor(pos).toInt()
        val f = pos - i
        return if (i + 1 < sortiert.size) sortiert[i] * (1 - f) + sortiert[i + 1] * f else sortiert[i]
    }

    // reihe: time and value. Null with fewer than 20 returns or under one month.
    fun metricsFor(eingabe: List<Pair<Long, Double>>, zins: Double = 0.0): Kennzahlen? {
        val reihe = dailyOnly(eingabe)
        if (reihe.size < 21) return null
        val jahre = (reihe.last().first - reihe.first().first) / (365.25 * TAG)
        if (jahre < 30 / 365.25) return null
        val r = returnsOf(reihe)
        if (r.size < 20) return null
        val proJahr = r.size / jahre
        val m = r.average()
        val sd = sqrt(r.sumOf { (it - m) * (it - m) } / (r.size - 1))
        val schwankung = sd * sqrt(proJahr)
        val rf = zins / proJahr
        val sharpe = if (schwankung > 1e-12) (m - rf) * proJahr / schwankung else null
        val unten = sqrt(r.sumOf { minOf(it - rf, 0.0).pow(2) } / r.size) * sqrt(proJahr)
        val sortino = if (unten > 1e-12) (m - rf) * proJahr / unten else null
        var hoch = reihe.first().second
        var hochZeit = reihe.first().first
        var maxVerlust = 0.0
        var quadrate = 0.0
        var laengste = 0L
        for ((t, v) in reihe) {
            if (v >= hoch) {
                laengste = maxOf(laengste, ((t - hochZeit) / TAG).toLong())
                hoch = v
                hochZeit = t
            }
            val dd = v / hoch - 1
            maxVerlust = minOf(maxVerlust, dd)
            quadrate += (dd * 100).pow(2)
        }
        val offen = ((reihe.last().first - hochZeit) / TAG).toLong()
        val laufend = reihe.last().second < hoch && offen >= laengste
        laengste = maxOf(laengste, offen)
        val cagr = (reihe.last().second / reihe.first().second).pow(1 / jahre) - 1
        val calmar = if (jahre >= 0.9 && maxVerlust < -1e-9) cagr / abs(maxVerlust) else null
        val sortiert = r.sorted()
        val v95 = quantileOfSorted(sortiert, 0.05)
        val schlecht = sortiert.filter { it <= v95 }
        return Kennzahlen(
            proJahr = proJahr,
            sharpe = sharpe,
            sortino = sortino,
            calmar = calmar,
            ulcer = sqrt(quadrate / reihe.size),
            // Only from 100 returns on is the 5 % value based on more than a handful of observations.
            var95 = if (r.size >= 100) maxOf(0.0, -v95) else null,
            es95 = if (r.size >= 100 && schlecht.isNotEmpty()) maxOf(0.0, -schlecht.average()) else null,
            rueckgangTage = laengste,
            laufend = laufend,
        )
    }

    // Alpha per year (Jensen, with the interest rate on cash). For each interval of the series the market's change
    // in the same interval counts, in each case the last market value up to the same calendar day. So a Xetra point
    // in the morning hits the US close of the same day and not one a day earlier.
    fun comparisonOf(eingabe: List<Pair<Long, Double>>, marktEingabe: List<Pair<Long, Double>>, zins: Double = 0.0): Vergleich? {
        val reihe = dailyOnly(eingabe)
        val ms = dailyOnly(marktEingabe)
        if (reihe.size < 21 || ms.size < 2) return null
        fun dayOf(t: Long) = Math.floorDiv(t, TAG.toLong())
        val tage = ms.map { dayOf(it.first) }
        fun marketValueAt(t: Long): Double? {
            val i = tage.binarySearch(dayOf(t)).let { if (it >= 0) it else -it - 2 }
            return if (i >= 0) ms[i].second else null
        }
        val paare = ArrayList<Pair<Double, Double>>()
        for (i in 1 until reihe.size) {
            val (t0, v0) = reihe[i - 1]
            val (t1, v1) = reihe[i]
            if (dayOf(t0) < tage.first()) continue
            val m0 = marketValueAt(t0) ?: continue
            val m1 = marketValueAt(t1) ?: continue
            if (v0 <= 0 || m0 <= 0) continue
            paare += (v1 / v0 - 1) to (m1 / m0 - 1)
        }
        if (paare.size < 20) return null
        val jahre = (reihe.last().first - reihe.first().first) / (365.25 * TAG)
        val proJahr = if (jahre > 0) (reihe.size - 1) / jahre else return null
        val ra = paare.map { it.first }
        val rb = paare.map { it.second }
        val ma = ra.average()
        val mb = rb.average()
        val kov = paare.sumOf { (a, b) -> (a - ma) * (b - mb) } / (paare.size - 1)
        val vb = rb.sumOf { (it - mb).pow(2) } / (paare.size - 1)
        val va = ra.sumOf { (it - ma).pow(2) } / (paare.size - 1)
        if (vb <= 1e-14 || va <= 1e-14) return null
        val beta = kov / vb
        val rf = zins / proJahr
        return Vergleich(beta, ((ma - rf) - beta * (mb - rf)) * proJahr, kov / sqrt(va * vb))
    }

    data class Verkaeufe(val anzahl: Int, val gewinne: Int, val trefferquote: Double, val gewinnfaktor: Double?, val mittelGewinn: Double?, val mittelVerlust: Double?, val erwartung: Double)

    // Closed sales by realized result; threshold and minimum count from Verkaufsbilanz.
    fun salesOf(ergebnisse: List<Double>): Verkaeufe? = balanceOf(ergebnisse, Verkaufsbilanz.SCHWELLE, Verkaufsbilanz.MIN_VERKAEUFE)

    // The same calculation for arbitrary results (euros or fraction of the stake), also for the trades in the
    // strategy test: amounts up to schwelle are neither gain nor loss, null below mindestens results.
    fun balanceOf(ergebnisse: List<Double>, schwelle: Double, mindestens: Int): Verkaeufe? {
        val e = ergebnisse.filter { abs(it) > schwelle }
        if (e.size < mindestens) return null
        val plus = e.filter { it > 0 }
        val minus = e.filter { it < 0 }
        val verlust = -minus.sum()
        return Verkaeufe(
            anzahl = e.size,
            gewinne = plus.size,
            trefferquote = plus.size.toDouble() / e.size,
            gewinnfaktor = if (verlust > schwelle) plus.sum() / verlust else null,
            mittelGewinn = plus.takeIf { it.isNotEmpty() }?.average(),
            mittelVerlust = minus.takeIf { it.isNotEmpty() }?.average(),
            erwartung = e.average(),
        )
    }
}
