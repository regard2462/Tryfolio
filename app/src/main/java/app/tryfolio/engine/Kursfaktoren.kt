package app.tryfolio.engine

import app.tryfolio.data.Candle

// [0.83] What moves the price: beta of an asset against the benchmark index, interest rates (10-year yield), dollar and oil price from the
// daily returns of the last two years. Per factor its own simple regression (least squares with
// intercept), R² with it as explanatory power. Same trading days: both series are laid on the common
// days, the return runs from common day to common day. Without at least MIN_TAGE common returns or with
// a constant series there is no result. Calculated result from the past, not a forecast.
// Limitation: if exchange and factor close at different times (Europe against US rates), the beta tends to come out too
// small (see Aktienkennzahlen, which therefore uses weekly prices).
object Kursfaktoren {
    enum class Faktor(val differenz: Boolean) {
        // differenz: change in percentage points instead of return (interest rates)
        INDEX(false), ZINS(true), DOLLAR(false), OEL(false);

        // Series at Yahoo; INDEX has its own symbol per exchange
        val symbol: String? get() = when (this) { INDEX -> null; ZINS -> "^TNX"; DOLLAR -> "DX-Y.NYB"; OEL -> "CL=F" }
    }

    // beta: slope of the asset's return per return of the factor (interest rates: per percentage point, as a fraction)
    class Beta(val faktor: Faktor, val beta: Double, val r2: Double, val renditen: Int, val von: Long, val bis: Long)

    class Ergebnis(val betas: List<Beta>, val index: String) {
        fun von(f: Faktor): Beta? = betas.firstOrNull { it.faktor == f }
    }

    const val MIN_TAGE = 250
    const val FENSTER_TAGE = 730

    // Which factors make sense for a type: stocks all four, ETFs and crypto only index and dollar
    fun factorsFor(aktie: Boolean): List<Faktor> = if (aktie) Faktor.entries else listOf(Faktor.INDEX, Faktor.DOLLAR)

    private fun daysOf(k: List<Candle>, nurPositiv: Boolean): Map<Long, Double> {
        val m = HashMap<Long, Double>()
        for (c in k.sortedBy { it.t }) {
            if (!c.close.isFinite() || (nurPositiv && c.close <= 0.0)) continue
            m[Tagesrueckblick.candleDay(c.t)] = c.close
        }
        return m
    }

    // Single regression; null with too few common days or a constant series
    fun beta(wert: List<Candle>, reihe: List<Candle>, faktor: Faktor): Beta? {
        val w = daysOf(wert, true)
        val f = daysOf(reihe, !faktor.differenz)
        val gemeinsam = w.keys.intersect(f.keys).sorted()
        if (gemeinsam.isEmpty()) return null
        val ab = gemeinsam.last() - FENSTER_TAGE
        val tg = gemeinsam.filter { it >= ab }
        val n = tg.size - 1
        if (n < MIN_TAGE) return null
        val y = DoubleArray(n) { w.getValue(tg[it + 1]) / w.getValue(tg[it]) - 1.0 }
        val x = DoubleArray(n) { if (faktor.differenz) f.getValue(tg[it + 1]) - f.getValue(tg[it]) else f.getValue(tg[it + 1]) / f.getValue(tg[it]) - 1.0 }
        val mx = x.average(); val my = y.average()
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (i in 0 until n) {
            sxx += (x[i] - mx) * (x[i] - mx); syy += (y[i] - my) * (y[i] - my); sxy += (x[i] - mx) * (y[i] - my)
        }
        if (sxx <= 1e-18 || syy <= 1e-18) return null
        val b = sxy / sxx
        val r2 = (sxy * sxy / (sxx * syy)).coerceIn(0.0, 1.0)
        if (!b.isFinite()) return null
        return Beta(faktor, b, r2, n, tg.first(), tg.last())
    }

    // All factors with a series; null if none has a result
    fun calculateIt(wert: List<Candle>, reihen: Map<Faktor, List<Candle>>, indexName: String): Ergebnis? {
        val liste = Faktor.entries.mapNotNull { f -> reihen[f]?.let { beta(wert, it, f) } }
        return if (liste.isEmpty()) null else Ergebnis(liste, indexName)
    }

    // Explanatory power in words: below 0.10 weak, from 0.30 clear
    enum class Kraft { SCHWACH, MITTEL, DEUTLICH }

    fun explanatoryStrength(r2: Double): Kraft = when {
        r2 >= 0.30 -> Kraft.DEUTLICH
        r2 >= 0.10 -> Kraft.MITTEL
        else -> Kraft.SCHWACH
    }

    // Effect as percent per 1 percent movement of the factor (interest rates: per percentage point)
    fun effectPercent(b: Beta): Double = if (b.faktor.differenz) b.beta * 100.0 else b.beta
}
