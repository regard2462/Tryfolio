package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

// Risk contribution per position: the weekly returns give the covariance matrix, from it the share of each position in
// the portfolio's volatility (weight times marginal contribution divided by portfolio variance). The shares add up to
// 100 %. Plus a proposal with equal risk share per position (risk parity). Weights as fractions (0,05 = 5 %).
object Risikobeitrag {

    private const val DAY = 86_400_000L
    // Weeks per year. With weeks the same number applies to stocks and crypto, and exchanges with different
    // closing times fit together.
    private const val PERIODEN_JE_JAHR = 52.0

    // Fewer common weeks are not enough for an estimate.
    const val MIN_TAGE = 26

    // Log returns per series between calendar weeks (last price of the week, weeks from Monday) in which all
    // series have a price, since since. null with fewer than MIN_TAGE common returns.
    fun returnsOf(reihen: List<List<Candle>>, since: Long): List<DoubleArray>? {
        if (reihen.isEmpty()) return null
        val karten = reihen.map { r ->
            val m = HashMap<Long, Double>()
            for (c in r.sortedBy { it.t }) if (c.t >= since && c.close > 0 && c.close.isFinite()) m[Math.floorDiv(Tagesrueckblick.candleDay(c.t) + 3, 7L)] = c.close
            m
        }
        val tage = karten.map { it.keys as Set<Long> }.reduce { a, b -> a.intersect(b) }.sorted()
        if (tage.size < MIN_TAGE + 1) return null
        return karten.map { m -> DoubleArray(tage.size - 1) { i -> ln(m.getValue(tage[i + 1]) / m.getValue(tage[i])) } }
    }

    // Covariance matrix of the returns, annualized (times 52 weeks).
    fun covarianceMatrix(r: List<DoubleArray>): Array<DoubleArray> {
        val n = r.size
        val t = r.minOfOrNull { it.size } ?: 0
        val mittel = DoubleArray(n) { i -> if (t == 0) 0.0 else (0 until t).sumOf { r[i][it] } / t }
        return Array(n) { i ->
            DoubleArray(n) { j ->
                if (t < 2) 0.0 else (0 until t).sumOf { k -> (r[i][k] - mittel[i]) * (r[j][k] - mittel[j]) } / (t - 1) * PERIODEN_JE_JAHR
            }
        }
    }

    // Variance of the portfolio with weights w.
    fun portfolioVariance(w: DoubleArray, cov: Array<DoubleArray>): Double {
        var v = 0.0
        for (i in w.indices) for (j in w.indices) v += w[i] * w[j] * cov[i][j]
        return v
    }

    // Share of each position in the portfolio variance (sum 1); null without volatility.
    fun sharesOf(w: DoubleArray, cov: Array<DoubleArray>): DoubleArray? {
        val v = portfolioVariance(w, cov)
        if (!(v > 1e-18) || !v.isFinite()) return null
        return DoubleArray(w.size) { i -> w[i] * w.indices.sumOf { j -> cov[i][j] * w[j] } / v }
    }

    // Weights with equal risk share per position, iterative (cyclical coordinate descent): per position
    // the equation x_i * (Sigma x)_i = 1/n is solved until nothing changes any more. Result scaled to 100 %.
    // null if a position has no volatility or the calculation does not converge.
    fun riskParity(cov: Array<DoubleArray>, schritte: Int = 500): DoubleArray? {
        val n = cov.size
        if (n == 0 || (0 until n).any { !(cov[it][it] > 1e-18) }) return null
        val b = 1.0 / n
        val x = DoubleArray(n) { 1.0 / sqrt(cov[it][it]) }
        repeat(schritte) {
            var aenderung = 0.0
            for (i in 0 until n) {
                var c = 0.0
                for (j in 0 until n) if (j != i) c += cov[i][j] * x[j]
                val neu = (-c + sqrt(c * c + 4.0 * cov[i][i] * b)) / (2.0 * cov[i][i])
                aenderung = maxOf(aenderung, abs(neu - x[i]) / maxOf(abs(x[i]), 1e-12))
                x[i] = neu
            }
            if (aenderung < 1e-10) {
                val s = x.sum()
                return if (s > 0 && x.all { it.isFinite() && it > 0 }) DoubleArray(n) { x[it] / s } else null
            }
        }
        return null
    }

    // Result for display: weights, risk shares, portfolio volatility per year (fraction) and, if
    // computable, the proposal with equal risk share.
    class Ergebnis(val gewichte: DoubleArray, val risiko: DoubleArray, val schwankung: Double, val paritaet: DoubleArray?)

    // Securities with price series reihen and amounts werte (same order).
    fun calculate(werte: List<Double>, reihen: List<List<Candle>>, since: Long): Ergebnis? {
        if (werte.size != reihen.size || werte.size < 2) return null
        val summe = werte.sum()
        if (!(summe > 0)) return null
        val r = returnsOf(reihen, since) ?: return null
        val cov = covarianceMatrix(r)
        val w = DoubleArray(werte.size) { werte[it] / summe }
        val a = sharesOf(w, cov) ?: return null
        return Ergebnis(w, a, sqrt(portfolioVariance(w, cov)), riskParity(cov))
    }

    // The position whose risk share exceeds its weight most clearly (at least 1.5 times and
    // 5 points more); null if none stands out.
    fun isNotable(e: Ergebnis): Int? =
        e.gewichte.indices.filter { e.risiko[it] >= e.gewichte[it] * 1.5 && e.risiko[it] - e.gewichte[it] >= 0.05 }
            .maxByOrNull { e.risiko[it] - e.gewichte[it] }
}
