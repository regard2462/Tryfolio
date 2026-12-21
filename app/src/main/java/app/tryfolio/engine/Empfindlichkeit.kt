package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

// [Grosses Ganzes 0.73] Price sensitivity: how the weekly returns of a security run with major influencing factors
// (market, semiconductor index, oil, dollar, rates, copper, gold, China), computed on the device from daily candles.
// Description of the past, not a forecast and no evidence of cause and effect.
// Rules:
// - Weeks from daily candles (last price of the calendar week, like Risikobeitrag.renditen): Yahoo's weekly candles are dated
//   differently per exchange and do not fit together.
// - The market always goes into the model, plus at most three further factors that individually reach |t| >= 2,71
//   (forward selection; six related factors at once give no clean estimate).
// - A factor counts as supported if |t| >= 2,71 over the whole period, the sign is the same in both halves and
//   |t| is at least 2 in each half. If the sign changes, it says "wechselt"; otherwise "kein belegter Zusammenhang".
object Empfindlichkeit {
    // symbol: proxy series at Yahoo; differenz: change in points instead of log return (rates)
    enum class Faktor(val symbol: String, val differenz: Boolean) {
        MARKT("^GSPC", false), HALBLEITER("^SOX", false), OEL("CL=F", false), DOLLAR("DX-Y.NYB", false),
        ZINS10J("^TNX", true), KUPFER("HG=F", false), GOLD("GC=F", false), CHINA("000001.SS", false),
    }

    enum class Urteil { BELEGT, NICHT_BELEGT, WECHSELT }

    enum class Aussage { LAEUFT_MIT, LAEUFT_GEGEN, KEIN_BELEG, WECHSELT }

    // wert: slope (return per return of the factor, for rates per percentage point); haelften: slope in the first and
    // second half of the period; tHaelften: t values for them
    class Koeffizient(
        val faktor: Faktor, val wert: Double, val t: Double, val haelften: Pair<Double, Double>, val tHaelften: Pair<Double, Double>, val urteil: Urteil,
    )

    // von and bis: first and last day of the weeks (days since 1970); ohneBeleg: tested factors without a supported relationship
    class Ergebnis(
        val wochen: Int, val von: Long, val bis: Long, val r2: Double, val r2Markt: Double, val r2Haelften: Pair<Double, Double>,
        val koeffizienten: List<Koeffizient>, val ohneBeleg: List<Faktor>,
    ) {
        val markt: Koeffizient? get() = koeffizienten.firstOrNull { it.faktor == Faktor.MARKT }
        val jahre: Double get() = wochen / 52.0
    }

    const val SCHWELLE_T = 2.71
    const val SCHWELLE_HAELFTE = 2.0
    const val MAX_WEITERE = 3
    const val MIN_WOCHEN = 104

    // Calendar week (Monday to Sunday) of a candle time
    private fun weekOf(t: Long): Long = Math.floorDiv(Tagesrueckblick.candleDay(t) + 3, 7L)

    // last price per week since `seit`
    private fun weeklyPrices(k: List<Candle>, seit: Long): Map<Long, Double> {
        val m = HashMap<Long, Double>()
        for (c in k.sortedBy { it.t }) if (c.t >= seit && c.close > 0 && c.close.isFinite()) m[weekOf(c.t)] = c.close
        return m
    }

    private class Fit(val beta: DoubleArray, val t: DoubleArray, val r2: Double)

    // Least squares with intercept on the rows from bis to bis (exclusive); null with too few rows or a
    // singular matrix
    private fun ols(y: DoubleArray, xs: List<DoubleArray>, von: Int, bis: Int): Fit? {
        val n = bis - von
        val p = xs.size + 1
        if (n <= p + 10) return null
        fun x(j: Int, i: Int) = if (j == 0) 1.0 else xs[j - 1][i]
        val a = Array(p) { DoubleArray(p) }
        val b = DoubleArray(p)
        for (i in von until bis) {
            for (j in 0 until p) {
                val xj = x(j, i)
                b[j] += xj * y[i]
                for (k in 0 until p) a[j][k] += xj * x(k, i)
            }
        }
        val inv = invertMatrix(a) ?: return null
        val beta = DoubleArray(p) { j -> (0 until p).sumOf { k -> inv[j][k] * b[k] } }
        var sse = 0.0
        val mittel = (von until bis).sumOf { y[it] } / n
        var sst = 0.0
        for (i in von until bis) {
            var fit = 0.0
            for (j in 0 until p) fit += beta[j] * x(j, i)
            sse += (y[i] - fit) * (y[i] - fit)
            sst += (y[i] - mittel) * (y[i] - mittel)
        }
        val s2 = sse / (n - p)
        val t = DoubleArray(p) { j ->
            val se = sqrt((s2 * inv[j][j]).coerceAtLeast(0.0))
            if (se > 0.0) beta[j] / se else 0.0
        }
        return Fit(beta, t, if (sst > 0.0) 1.0 - sse / sst else 0.0)
    }

    // Gauss-Jordan with column pivoting; null if the matrix is singular
    private fun invertMatrix(m: Array<DoubleArray>): Array<DoubleArray>? {
        val n = m.size
        val a = Array(n) { i -> DoubleArray(2 * n) { j -> if (j < n) m[i][j] else if (j - n == i) 1.0 else 0.0 } }
        for (c in 0 until n) {
            var p = c
            for (r in c + 1 until n) if (abs(a[r][c]) > abs(a[p][c])) p = r
            if (abs(a[p][c]) < 1e-14) return null
            val tmp = a[c]; a[c] = a[p]; a[p] = tmp
            val d = a[c][c]
            for (j in 0 until 2 * n) a[c][j] /= d
            for (r in 0 until n) if (r != c) {
                val f = a[r][c]
                if (f != 0.0) for (j in 0 until 2 * n) a[r][j] -= f * a[c][j]
            }
        }
        return Array(n) { i -> DoubleArray(n) { j -> a[i][n + j] } }
    }

    private fun signOf(v: Double) = if (v > 0) 1 else if (v < 0) -1 else 0

    // Weekly returns from daily candles; market plus at most three further factors from `weitere` (forward selection).
    // null with fewer than MIN_WOCHEN common weeks or without a market series.
    fun calculateIt(wert: List<Candle>, markt: List<Candle>, weitere: Map<Faktor, List<Candle>>, seit: Long): Ergebnis? {
        val reihen = LinkedHashMap<Faktor, Map<Long, Double>>()
        reihen[Faktor.MARKT] = weeklyPrices(markt, seit)
        for ((f, k) in weitere) if (f != Faktor.MARKT) reihen[f] = weeklyPrices(k, seit)
        val w = weeklyPrices(wert, seit)
        var gemeinsam: Set<Long> = w.keys
        for (r in reihen.values) gemeinsam = gemeinsam.intersect(r.keys)
        val wochen = gemeinsam.sorted()
        if (wochen.size < MIN_WOCHEN + 1) return null
        val n = wochen.size - 1
        fun yieldOf(m: Map<Long, Double>, diff: Boolean) = DoubleArray(n) { i ->
            val a = m.getValue(wochen[i]); val b = m.getValue(wochen[i + 1])
            if (diff) b - a else ln(b / a)
        }
        val y = yieldOf(w, false)
        val x = reihen.mapValues { (f, m) -> yieldOf(m, f.differenz) }
        val mitte = n / 2

        // Forward selection: market always, then the factor with the largest |t| as long as it reaches the threshold
        val modell = arrayListOf(Faktor.MARKT)
        val kandidaten = reihen.keys.filter { it != Faktor.MARKT }
        repeat(MAX_WEITERE) {
            var bester: Faktor? = null
            var bestT = 0.0
            for (k in kandidaten) {
                if (k in modell) continue
                val f = ols(y, (modell + k).map { x.getValue(it) }, 0, n) ?: continue
                val t = abs(f.t[modell.size + 1])
                if (t > bestT) { bestT = t; bester = k }
            }
            if (bester != null && bestT >= SCHWELLE_T) modell += bester
        }

        val xs = modell.map { x.getValue(it) }
        val voll = ols(y, xs, 0, n) ?: return null
        val h1 = ols(y, xs, 0, mitte) ?: return null
        val h2 = ols(y, xs, mitte, n) ?: return null
        val nurMarkt = ols(y, listOf(x.getValue(Faktor.MARKT)), 0, n) ?: return null
        val koeff = modell.mapIndexed { i, f ->
            val b = voll.beta[i + 1]; val t = voll.t[i + 1]
            val b1 = h1.beta[i + 1]; val b2 = h2.beta[i + 1]
            val t1 = h1.t[i + 1]; val t2 = h2.t[i + 1]
            val urteil = when {
                signOf(b1) != signOf(b2) -> Urteil.WECHSELT
                abs(t) >= SCHWELLE_T && abs(t1) >= SCHWELLE_HAELFTE && abs(t2) >= SCHWELLE_HAELFTE -> Urteil.BELEGT
                else -> Urteil.NICHT_BELEGT
            }
            Koeffizient(f, b, t, b1 to b2, t1 to t2, urteil)
        }
        val von = wochen.first() * 7 - 3
        val bis = wochen.last() * 7 + 3
        return Ergebnis(n, von, bis, voll.r2, nurMarkt.r2, h1.r2 to h2.r2, koeff, kandidaten.filter { it !in modell })
    }

    fun statementOf(k: Koeffizient): Aussage = when (k.urteil) {
        Urteil.BELEGT -> if (k.wert > 0) Aussage.LAEUFT_MIT else Aussage.LAEUFT_GEGEN
        Urteil.WECHSELT -> Aussage.WECHSELT
        Urteil.NICHT_BELEGT -> Aussage.KEIN_BELEG
    }

    // Supported relationships other than the market
    fun significantCoefficients(e: Ergebnis): List<Koeffizient> = e.koeffizienten.filter { it.faktor != Faktor.MARKT && it.urteil == Urteil.BELEGT }
}
