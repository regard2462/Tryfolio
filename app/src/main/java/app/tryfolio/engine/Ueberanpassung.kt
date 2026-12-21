package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

// Checks against overfitting in the strategy test (0.78), after the published formulas:
// - Probability of backtest overfitting (PBO) with combinatorially symmetric cross-validation (Bailey, Borwein,
//   Lopez de Prado, Zhu 2017)
// - Minimum track record length for the Probabilistic Sharpe Ratio (Bailey and Lopez de Prado 2012)
// - Test for superior predictive ability (SPA, Hansen 2005) with stationary block bootstrap (Politis and Romano 1994)
// Everything repeatable with a fixed seed.
object Ueberanpassung {

    // ------------------------------------------------------------ PBO

    // Number of sections; C(12, 6) = 924 combinations stay fast on a phone.
    const val BLOECKE = 12
    private const val MIN_BLOCKTAGE = 21

    // Count, sum and sum of squares of the daily returns per section; from these follows the Sharpe ratio of every
    // union of sections without keeping the returns.
    class Blockwerte(val anzahl: IntArray, val summe: DoubleArray, val quadrate: DoubleArray)

    // Section j covers days j * T / S to (j + 1) * T / S (exclusive).
    fun blockValues(r: DoubleArray, bloecke: Int): Blockwerte {
        val t = r.size
        val a = IntArray(bloecke)
        val s = DoubleArray(bloecke)
        val q = DoubleArray(bloecke)
        for (j in 0 until bloecke) {
            val von = (j.toLong() * t / bloecke).toInt()
            val bis = ((j + 1).toLong() * t / bloecke).toInt()
            for (i in von until bis) {
                s[j] += r[i]
                q[j] += r[i] * r[i]
            }
            a[j] = bis - von
        }
        return Blockwerte(a, s, q)
    }

    // Largest even number of sections up to BLOECKE with at least MIN_BLOCKTAGE days per section, at least 4; otherwise null.
    fun blockCount(tage: Int): Int? {
        var s = BLOECKE
        while (s >= 4 && tage / s < MIN_BLOCKTAGE) s -= 2
        return if (s >= 4) s else null
    }

    // wahrscheinlichkeit: share of combinations with logit at most zero. logits: per combination
    // ln(w / (1 - w)), w = rank of the variant best in the training part within the test part divided by (variants + 1).
    class Pbo(val wahrscheinlichkeit: Double, val kombinationen: Int, val varianten: Int, val bloecke: Int, val logits: DoubleArray)

    // Each half of the sections is once the training part, the other the test part. In the training part the variant with the
    // highest Sharpe ratio wins (on a tie the first), in the test part its rank counts (1 = worst, a tie
    // counts half). Null with fewer than two variants or an odd number of sections.
    fun pbo(werte: List<Blockwerte>): Pbo? {
        val nv = werte.size
        if (nv < 2) return null
        val s = werte[0].anzahl.size
        if (s < 2 || s % 2 != 0 || s > 30 || werte.any { it.anzahl.size != s }) return null
        val lern = DoubleArray(nv)
        val pruef = DoubleArray(nv)
        val logits = ArrayList<Double>()
        var ueber = 0
        for (maske in 0 until (1 shl s)) {
            if (maske.countOneBits() != s / 2) continue
            for (k in 0 until nv) {
                lern[k] = sharpe(werte[k], maske, true)
                pruef[k] = sharpe(werte[k], maske, false)
            }
            var beste = 0
            for (k in 1 until nv) if (lern[k] > lern[beste]) beste = k
            var tiefer = 0
            var gleich = 0
            for (k in 0 until nv) {
                if (k == beste) continue
                if (pruef[k] < pruef[beste]) tiefer++ else if (pruef[k] == pruef[beste]) gleich++
            }
            val w = (1.0 + tiefer + gleich / 2.0) / (nv + 1)
            val l = ln(w / (1.0 - w))
            logits += l
            if (l <= 0.0) ueber++
        }
        return Pbo(ueber.toDouble() / logits.size, logits.size, nv, s, logits.toDoubleArray())
    }

    // Sharpe ratio per day of the sections in maske (drin = true) or of the others.
    private fun sharpe(w: Blockwerte, maske: Int, drin: Boolean): Double {
        var n = 0
        var su = 0.0
        var q = 0.0
        for (j in w.anzahl.indices) {
            if (((maske shr j) and 1 == 1) != drin) continue
            n += w.anzahl[j]
            su += w.summe[j]
            q += w.quadrate[j]
        }
        if (n < 2) return 0.0
        val v = (q - su * su / n) / (n - 1)
        return if (v < 1e-24) 0.0 else su / n / sqrt(v)
    }

    enum class Stufe { GERING, ERHEBLICH, HOCH }

    fun levelOf(pbo: Double): Stufe = when {
        pbo < 0.2 -> Stufe.GERING
        pbo <= 0.5 -> Stufe.ERHEBLICH
        else -> Stufe.HOCH
    }

    // ------------------------------------------------------------ Minimum track record length

    // Number of observations from which a Sharpe ratio sr (per observation) is above sr0 with the confidence:
    // 1 + (1 - skewness x sr + (kurtosis - 1) / 4 x sr^2) x (z / (sr - sr0))^2, z the quantile of the normal distribution.
    // Woelbung is the kurtosis (normal distribution 3). Null if sr is not above sr0.
    fun minimumTrackLength(sr: Double, schiefe: Double, woelbung: Double, sr0: Double = 0.0, sicherheit: Double = 0.95): Double? {
        if (!(sr > sr0)) return null
        val z = StrategieLabor.normInv(sicherheit)
        val v = max(1.0 - schiefe * sr + (woelbung - 1.0) / 4.0 * sr * sr, 0.0)
        return 1.0 + v * (z / (sr - sr0)).pow(2)
    }

    // noetigJahre: null if the Sharpe ratio is not above zero. sharpeJahr: scaled up to one year.
    class Laufzeit(val noetigJahre: Double?, val vorhandenJahre: Double, val sharpeJahr: Double)

    // Minimum track record length of a result of the strategy test; observations per year from its daily returns.
    fun durationOf(e: StrategieLabor.Ergebnis): Laufzeit? {
        val r = e.renditen
        if (r.size < 30 || e.jahre <= 0) return null
        val proJahr = r.size / e.jahre
        val n = minimumTrackLength(e.sharpe, StrategieLabor.skewness(r), StrategieLabor.kurtosis(r))
        return Laufzeit(n?.let { it / proJahr }, e.jahre, e.sharpe * sqrt(proJahr))
    }

    // ------------------------------------------------------------ SPA

    const val ZIEHUNGEN = 400
    const val SPA_BLOCK = 20
    const val SPA_GRENZE = 0.05

    // Stationary block bootstrap: blocks with uniformly distributed start and geometrically distributed length (mean block),
    // wrapping around past the end, per draw exactly n days together. Only starts and lengths are stored.
    class Ziehungen(val n: Int, val anzahl: Int, val anfang: Array<IntArray>, val laenge: Array<IntArray>)

    fun bootstrapDraws(n: Int, anzahl: Int, block: Int, seed: Long): Ziehungen {
        val rng = PortfolioTools.Rng(seed)
        val p = 1.0 / max(block, 1)
        val ta = IntArray(max(n, 1))
        val tl = IntArray(max(n, 1))
        val anfang = Array(anzahl) { IntArray(0) }
        val laenge = Array(anzahl) { IntArray(0) }
        for (b in 0 until anzahl) {
            var t = 0
            var k = 0
            while (t < n) {
                val start = (rng.nextDouble() * n).toInt().coerceIn(0, n - 1)
                var len = 1
                if (p < 1.0) {
                    val u = 1.0 - rng.nextDouble()
                    len = 1 + (ln(u) / ln(1.0 - p)).toInt()
                }
                len = len.coerceIn(1, n - t)
                ta[k] = start
                tl[k] = len
                k++
                t += len
            }
            anfang[b] = ta.copyOf(k)
            laenge[b] = tl.copyOf(k)
        }
        return Ziehungen(n, anzahl, anfang, laenge)
    }

    // Days of draw b in their order (for checks).
    fun drawIndices(z: Ziehungen, b: Int): IntArray {
        val aus = IntArray(z.n)
        var t = 0
        for (k in z.anfang[b].indices) for (j in 0 until z.laenge[b][k]) aus[t++] = (z.anfang[b][k] + j) % z.n
        return aus
    }

    // Mean of the differences of a variant to buy and hold, and its mean in each draw.
    class SpaZeile(val mittel: Double, val ziehung: DoubleArray)

    fun spaRow(d: DoubleArray, z: Ziehungen): SpaZeile {
        val n = d.size
        require(n == z.n)
        val summe = DoubleArray(n + 1)
        for (i in 0 until n) summe[i + 1] = summe[i] + d[i]
        val boot = DoubleArray(z.anzahl) { b ->
            val an = z.anfang[b]
            val la = z.laenge[b]
            var s = 0.0
            for (k in an.indices) {
                val e = an[k] + la[k]
                s += if (e <= n) summe[e] - summe[an[k]] else summe[n] - summe[an[k]] + summe[e - n]
            }
            s / n
        }
        return SpaZeile(summe[n] / n, boot)
    }

    // p: share of draws with a test statistic at least as large as the real one. statistik: max(0, max_k
    // sqrt(n) x mean_k / omega_k), omega_k from the dispersion of the draws.
    class Spa(val p: Double, val statistik: Double, val varianten: Int, val ziehungen: Int)

    // Hansen's consistent version: variants with a clearly negative mean (below -sqrt(omega^2 / n x 2 ln ln n))
    // enter the draws with mean zero, so that clearly inferior variants do not dilute the test.
    // Variants without dispersion do not count. Null without a usable variant.
    fun spaTest(zeilen: List<SpaZeile>, n: Int): Spa? {
        if (zeilen.isEmpty() || n < 3) return null
        val wn = sqrt(n.toDouble())
        val b = zeilen[0].ziehung.size
        if (b == 0) return null
        val omega = DoubleArray(zeilen.size)
        val mitte = DoubleArray(zeilen.size)
        val schwelle = max(2.0 * ln(ln(n.toDouble())), 0.0)
        var t = 0.0
        var gueltig = 0
        for ((k, z) in zeilen.withIndex()) {
            var q = 0.0
            for (x in z.ziehung) {
                val a = wn * (x - z.mittel)
                q += a * a
            }
            omega[k] = sqrt(q / b)
            mitte[k] = if (z.mittel >= -sqrt(omega[k] * omega[k] / n * schwelle)) z.mittel else 0.0
            if (omega[k] > 1e-15) {
                gueltig++
                t = max(t, wn * z.mittel / omega[k])
            }
        }
        if (gueltig == 0) return null
        var mindestens = 0
        for (j in 0 until b) {
            var tb = 0.0
            for (k in zeilen.indices) if (omega[k] > 1e-15) tb = max(tb, wn * (zeilen[k].ziehung[j] - mitte[k]) / omega[k])
            if (tb >= t) mindestens++
        }
        return Spa(mindestens.toDouble() / b, t, gueltig, b)
    }

    // ------------------------------------------------------------ Strategy test

    class Pruefung(val pbo: Pbo?, val spa: Spa?)

    // PBO and SPA for all variants of a family in the period ab to the end, with costs. PBO on the daily returns
    // of the variants, SPA on their differences to buy and hold. One variant after the other, so that memory
    // stays small. abbruch is called per variant.
    fun verify(
        kerzen: List<Candle>, ab: Int, kosten: StrategieLabor.Kosten, familie: StrategieLabor.Familie,
        seed: Long = 13L, abbruch: () -> Unit = {},
    ): Pruefung? {
        val n = kerzen.size
        if (ab < 0 || n - ab < 4 * MIN_BLOCKTAGE) return null
        val d = StrategieLabor.Daten(kerzen)
        val halten = StrategieLabor.simulate(d, BooleanArray(n) { true }, ab, n, kosten) ?: return null
        val h = halten.renditen.toDoubleArray()
        val t = h.size
        val s = blockCount(t)
        val z = bootstrapDraws(t, ZIEHUNGEN, SPA_BLOCK, seed)
        val werte = ArrayList<Blockwerte>()
        val zeilen = ArrayList<SpaZeile>()
        val abstand = DoubleArray(t)
        for (r in StrategieLabor.ruleVariants(familie)) {
            abbruch()
            val e = StrategieLabor.simulate(d, StrategieLabor.targetOf(d, r), ab, n, kosten) ?: continue
            val x = e.renditen.toDoubleArray()
            if (x.size != t) continue
            if (s != null) werte += blockValues(x, s)
            for (i in 0 until t) abstand[i] = x[i] - h[i]
            zeilen += spaRow(abstand, z)
        }
        return Pruefung(pbo(werte), spaTest(zeilen, t))
    }
}
