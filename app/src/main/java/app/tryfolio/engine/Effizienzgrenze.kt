package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

// Efficient frontier of one's own portfolio (0.78): mean-variance calculation without short sales (weights 0 to 100 %,
// sum 100 %). Weekly returns and covariance come from Risikobeitrag; the return per security is the annual return
// over the common weeks, the return of a portfolio the weighted mean of it.
// Method: for a risk price lambda >= 0, 1/2 w'Sw - lambda * mu'w is minimized over all admissible weights
// (projected gradient with acceleration, projection onto the simplex). lambda = 0 gives the lowest volatility,
// growing lambda walks the frontier up to the security with the highest return. Fixed start, no randomness.
// Everything comes from past prices: the frontier is fitted to the period and is not a recommendation.
object Effizienzgrenze {
    // As in Risikobeitrag: weeks per year
    private const val PERIODEN_JE_JAHR = 52.0

    const val MIN_WERTE = 2
    // At most this many securities are included (the largest)
    const val MAX_WERTE = 15

    // Support points of the risk price for the frontier
    private const val STUFEN = 60
    private const val SCHRITTE = 4000
    private const val GENAU = 1e-11

    // Volatility and return per year (fractions) with the corresponding weights
    class Punkt(val schwankung: Double, val rendite: Double, val gewichte: DoubleArray)

    class Ergebnis(
        // From the lowest volatility to the highest return, volatility and return rise
        val grenze: List<Punkt>,
        val depot: Punkt,
        val minimal: Punkt,
        // Highest return per volatility (Sharpe ratio without interest deduction); null if no mix had a positive return
        val sharpe: Punkt?,
        val gleich: Punkt,
        // Point of the frontier with the portfolio's return; null if the portfolio is below the return of minimal
        val gleicheRendite: Punkt?,
        // The individual securities
        val einzeln: List<Punkt>,
        val wochen: Int,
    )

    // Annual return per series from the weekly returns (logarithmic), like an annual return from start and end.
    fun expectationOf(r: List<DoubleArray>): DoubleArray =
        DoubleArray(r.size) { i -> if (r[i].isEmpty()) 0.0 else exp(r[i].average() * PERIODEN_JE_JAHR) - 1.0 }

    // Nearest point with weights from 0 to 1 and sum 1.
    fun projectToSimplex(v: DoubleArray): DoubleArray {
        val u = v.sortedArrayDescending()
        var summe = 0.0
        var theta = 0.0
        for (i in u.indices) {
            summe += u[i]
            val t = (summe - 1.0) / (i + 1)
            if (u[i] - t > 0.0) theta = t
        }
        return DoubleArray(v.size) { maxOf(v[it] - theta, 0.0) }
    }

    private fun multiplyBy(cov: Array<DoubleArray>, w: DoubleArray): DoubleArray = DoubleArray(w.size) { i -> var s = 0.0; for (j in w.indices) s += cov[i][j] * w[j]; s }

    private fun scalarMultiply(a: DoubleArray, b: DoubleArray): Double { var s = 0.0; for (i in a.indices) s += a[i] * b[i]; return s }

    // Minimizes 1/2 w'Sw - lambda * mu'w on the simplex, starting at start.
    internal fun solveWeights(mu: DoubleArray, cov: Array<DoubleArray>, lambda: Double, start: DoubleArray): DoubleArray {
        val n = mu.size
        // Upper bound for the largest eigenvalue: largest row sum of absolute values
        val schranke = (0 until n).maxOf { i -> (0 until n).sumOf { j -> abs(cov[i][j]) } }
        if (!(schranke > 0.0)) return start.copyOf()
        var x = start.copyOf()
        var y = x.copyOf()
        var t = 1.0
        repeat(SCHRITTE) {
            val g = multiplyBy(cov, y)
            val neu = projectToSimplex(DoubleArray(n) { y[it] - (g[it] - lambda * mu[it]) / schranke })
            var aenderung = 0.0
            var rueck = 0.0
            for (i in 0 until n) {
                aenderung = maxOf(aenderung, abs(neu[i] - x[i]))
                rueck += (y[i] - neu[i]) * (neu[i] - x[i])
            }
            // If the momentum runs against the descent, it restarts
            val tNeu = if (rueck > 0.0) 1.0 else (1.0 + sqrt(1.0 + 4.0 * t * t)) / 2.0
            val schwung = if (rueck > 0.0) 0.0 else (t - 1.0) / tNeu
            y = DoubleArray(n) { neu[it] + schwung * (neu[it] - x[it]) }
            x = neu
            t = tNeu
            if (aenderung < GENAU && rueck <= 0.0) return x
        }
        return x
    }

    private fun pointOf(w: DoubleArray, mu: DoubleArray, cov: Array<DoubleArray>): Punkt =
        Punkt(sqrt(maxOf(Risikobeitrag.portfolioVariance(w, cov), 0.0)), scalarMultiply(w, mu), w)

    // gewichte: current weights (sum 1), mu: annual return per security, cov: annual covariance. Null with fewer
    // than two securities, mismatched sizes or without volatility.
    fun calculateIt(gewichte: DoubleArray, mu: DoubleArray, cov: Array<DoubleArray>): Ergebnis? {
        val n = mu.size
        if (n < MIN_WERTE || gewichte.size != n || cov.size != n || cov.any { it.size != n }) return null
        if (mu.any { !it.isFinite() } || cov.any { z -> z.any { !it.isFinite() } }) return null
        val spur = (0 until n).sumOf { cov[it][it] }
        if (!(spur > 1e-14)) return null
        // Tiny addition on the diagonal: unique solution even for nearly identical securities
        val s = Array(n) { i -> DoubleArray(n) { j -> cov[i][j] + if (i == j) spur / n * 1e-9 else 0.0 } }
        val gleichGewichte = DoubleArray(n) { 1.0 / n }
        val best = (0 until n).maxByOrNull { mu[it] }!!
        val spanne = mu.max() - mu.min()

        val minimalW = solveWeights(mu, s, 0.0, gleichGewichte)
        val pfad = ArrayList<Pair<Double, DoubleArray>>()
        pfad += 0.0 to minimalW
        if (spanne > 1e-9) {
            // Risk prices geometrically around the order of magnitude variance divided by return span
            val mitte = spur / n / spanne
            var w = minimalW
            for (k in 0 until STUFEN) {
                val lambda = mitte * exp(ln(1e-3) + (ln(1e3) - ln(1e-3)) * k / (STUFEN - 1))
                w = solveWeights(mu, s, lambda, w)
                pfad += lambda to w
                if (w[best] > 1.0 - 1e-7) break
            }
        }
        // Frontier: volatility and return rise, duplicate points are dropped, at the end the security with the highest return
        val grenze = ArrayList<Punkt>()
        for ((_, w) in pfad) {
            val p = pointOf(w, mu, cov)
            val l = grenze.lastOrNull()
            if (l == null || (p.rendite > l.rendite + 1e-9 && p.schwankung > l.schwankung - 1e-12)) grenze += p
        }
        val spitze = pointOf(DoubleArray(n) { if (it == best) 1.0 else 0.0 }, mu, cov)
        if (spitze.rendite > grenze.last().rendite + 1e-9 && spitze.schwankung >= grenze.last().schwankung) grenze += spitze
        val minimal = grenze.first()

        fun pointForLambda(lambda: Double, start: DoubleArray) = pointOf(solveWeights(mu, s, lambda, start), mu, cov)
        fun quote(p: Punkt) = if (p.schwankung > 1e-12) p.rendite / p.schwankung else Double.NEGATIVE_INFINITY

        // Highest return per volatility: best point of the path, refined between its neighbors
        var sharpe = pfad.map { pointOf(it.second, mu, cov) }.plus(spitze).maxByOrNull { quote(it) }!!
        val iBest = pfad.indexOfFirst { quote(pointOf(it.second, mu, cov)) >= quote(sharpe) - 1e-15 }
        if (iBest >= 0 && pfad.size > 1) {
            var lo = pfad[maxOf(iBest - 1, 0)].first
            var hi = pfad[minOf(iBest + 1, pfad.lastIndex)].first
            val start = pfad[iBest].second
            repeat(30) {
                val a = lo + (hi - lo) / 3.0
                val b = hi - (hi - lo) / 3.0
                val pa = pointForLambda(a, start)
                val pb = pointForLambda(b, start)
                if (quote(pa) < quote(pb)) lo = a else hi = b
                val besser = if (quote(pa) >= quote(pb)) pa else pb
                if (quote(besser) > quote(sharpe)) sharpe = besser
            }
        }

        val summe = gewichte.sum()
        if (!(summe > 0.0) || gewichte.any { !it.isFinite() || it < 0.0 }) return null
        val depot = pointOf(DoubleArray(n) { gewichte[it] / summe }, mu, cov)

        // Point of the frontier with the portfolio's return: the return rises with the risk price, so bisection
        var gleiche: Punkt? = null
        if (depot.rendite > minimal.rendite + 1e-9 && pfad.size > 1) {
            val renditen = pfad.map { scalarMultiply(it.second, mu) }
            val i = renditen.indexOfFirst { it >= depot.rendite }
            if (i < 0) {
                // Above the last path point: mix with the security of highest return
                val letzter = pfad.last().second
                val rl = renditen.last()
                val anteil = if (spitze.rendite - rl > 1e-12) ((depot.rendite - rl) / (spitze.rendite - rl)).coerceIn(0.0, 1.0) else 1.0
                gleiche = pointOf(DoubleArray(n) { letzter[it] * (1 - anteil) + (if (it == best) anteil else 0.0) }, mu, cov)
            } else if (i > 0) {
                var lo = pfad[i - 1].first
                var hi = pfad[i].first
                var w = pfad[i - 1].second
                var treffer = pointOf(pfad[i].second, mu, cov)
                repeat(40) {
                    val m = (lo + hi) / 2.0
                    w = solveWeights(mu, s, m, w)
                    val p = pointOf(w, mu, cov)
                    if (p.rendite >= depot.rendite) { hi = m; treffer = p } else lo = m
                }
                // At a kink the return jumps: the rest via the mix of both sides
                val unten = pointForLambda(lo, w)
                gleiche = if (treffer.rendite - depot.rendite > 1e-7 && treffer.rendite - unten.rendite > 1e-12) {
                    val anteil = ((depot.rendite - unten.rendite) / (treffer.rendite - unten.rendite)).coerceIn(0.0, 1.0)
                    pointOf(DoubleArray(n) { unten.gewichte[it] * (1 - anteil) + treffer.gewichte[it] * anteil }, mu, cov)
                } else treffer
            }
            // The portfolio itself is admissible; the frontier cannot be worse than the portfolio
            if (gleiche != null && gleiche.schwankung > depot.schwankung) gleiche = depot
        }

        return Ergebnis(
            grenze = grenze, depot = depot, minimal = minimal, sharpe = sharpe.takeIf { quote(it) > 0.0 },
            gleich = pointOf(gleichGewichte, mu, cov), gleicheRendite = gleiche,
            einzeln = (0 until n).map { i -> pointOf(DoubleArray(n) { if (it == i) 1.0 else 0.0 }, mu, cov) }, wochen = 0,
        )
    }

    // Securities with price series reihen and amounts werte (same order), prices since since.
    fun calculate(werte: List<Double>, reihen: List<List<Candle>>, since: Long): Ergebnis? {
        if (werte.size != reihen.size || werte.size < MIN_WERTE || werte.size > MAX_WERTE) return null
        val r = Risikobeitrag.returnsOf(reihen, since) ?: return null
        val e = calculateIt(werte.toDoubleArray(), expectationOf(r), Risikobeitrag.covarianceMatrix(r)) ?: return null
        return Ergebnis(e.grenze, e.depot, e.minimal, e.sharpe, e.gleich, e.gleicheRendite, e.einzeln, r.first().size)
    }
}
