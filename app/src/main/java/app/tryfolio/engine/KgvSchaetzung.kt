package app.tryfolio.engine

// Estimated forward P/E where Yahoo delivers none. Only from numbers the app already has: EPS of the last twelve
// months, analyst expectations (EPS, earnings growth, revenue growth) and the annual earnings. The first way that
// yields a number applies:
//  1. Expected EPS according to analysts: price divided by this EPS
//  2. Earnings of the last twelve months times (1 plus the analysts' expected earnings growth)
//  3. Earnings of the last twelve months times (1 plus mean growth of the annual earnings), median over the years
//  4. Revenue times (1 plus expected revenue growth) times net margin, divided by the share count
// Growth is limited to plus 40 and minus 40 percent per year (cap), the result to a P/E of up to 150. 0 means "no figure" in all
// inputs. A loss (earnings not positive) yields no estimate.
object KgvSchaetzung {
    enum class Weg { ANALYSTENGEWINN, ANALYSTENWACHSTUM, EIGENER_TREND, UMSATZ_MARGE }

    const val DECKEL = 40.0
    const val MAX_KGV = 150.0

    // All amounts in the same currency as the price, growth and margin in percent. jahresGewinne: net earnings of the last
    // fiscal years, oldest first. wachstumJahr and wachstumFolgejahr: the analysts' expected earnings growth for the current
    // and the next fiscal year.
    class Eingabe(
        val kurs: Double,
        val gewinnJeAktie: Double = 0.0,
        val gewinnErwartet: Double = 0.0,
        val wachstumJahr: Double = 0.0,
        val wachstumFolgejahr: Double = 0.0,
        val jahresGewinne: List<Double> = emptyList(),
        val umsatz: Double = 0.0,
        val umsatzWachstum: Double = 0.0,
        val nettomarge: Double = 0.0,
        val aktien: Double = 0.0,
    )

    // wachstum: the applied growth in percent (after the cap), gedeckelt: the cap took effect, jahre: number of
    // growth rates the median comes from (only for way EIGENER_TREND)
    class Ergebnis(
        val weg: Weg, val kgv: Double, val kurs: Double, val gewinnJetzt: Double?, val gewinnErwartet: Double,
        val wachstum: Double? = null, val gedeckelt: Boolean = false, val jahre: Int = 0,
        val umsatz: Double? = null, val marge: Double? = null, val aktien: Double? = null,
    )

    private fun capGrowth(g: Double): Pair<Double, Boolean> = g.coerceIn(-DECKEL, DECKEL).let { it to (it != g) }

    private fun finishedState(weg: Weg, kurs: Double, eps: Double, bau: (Double) -> Ergebnis): Ergebnis? {
        if (!(eps > 0.0) || !eps.isFinite()) return null
        val kgv = kurs / eps
        if (!kgv.isFinite() || kgv <= 0.0 || kgv > MAX_KGV) return null
        return bau(kgv)
    }

    // Median of a list
    internal fun median(l: List<Double>): Double {
        val s = l.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }

    // Growth rates in percent between consecutive years; only pairs with a positive previous year
    internal fun growthRates(gewinne: List<Double>): List<Double> =
        gewinne.zipWithNext().filter { it.first > 0.0 && it.second.isFinite() }.map { (a, b) -> (b / a - 1.0) * 100.0 }

    fun estimateFromPoints(e: Eingabe): Ergebnis? {
        if (!(e.kurs > 0.0) || !e.kurs.isFinite()) return null
        val eps = e.gewinnJeAktie.takeIf { it > 0.0 }

        // 1. EPS according to analysts
        if (e.gewinnErwartet > 0.0) {
            finishedState(Weg.ANALYSTENGEWINN, e.kurs, e.gewinnErwartet) { Ergebnis(Weg.ANALYSTENGEWINN, it, e.kurs, eps, e.gewinnErwartet) }?.let { return it }
        }
        // 2. Analysts' earnings growth: mean of the current and the next fiscal year, as far as stated
        val erwartungen = listOf(e.wachstumJahr, e.wachstumFolgejahr).filter { it != 0.0 && it.isFinite() }
        if (eps != null && erwartungen.isNotEmpty()) {
            val (g, d) = capGrowth(erwartungen.average())
            val neu = eps * (1.0 + g / 100.0)
            finishedState(Weg.ANALYSTENWACHSTUM, e.kurs, neu) { Ergebnis(Weg.ANALYSTENWACHSTUM, it, e.kurs, eps, neu, g, d) }?.let { return it }
        }
        // 3. Own trend: median of the growth rates of the annual earnings, at least two rates from three years
        if (eps != null) {
            val raten = growthRates(e.jahresGewinne)
            if (raten.size >= 2) {
                val (g, d) = capGrowth(median(raten))
                val neu = eps * (1.0 + g / 100.0)
                finishedState(Weg.EIGENER_TREND, e.kurs, neu) { Ergebnis(Weg.EIGENER_TREND, it, e.kurs, eps, neu, g, d, raten.size) }?.let { return it }
            }
        }
        // 4. Revenue times margin: only with expected revenue growth, otherwise it would be today's earnings
        if (e.umsatz > 0.0 && e.nettomarge > 0.0 && e.aktien > 0.0 && e.umsatzWachstum != 0.0) {
            val (g, d) = capGrowth(e.umsatzWachstum)
            val neu = e.umsatz * (1.0 + g / 100.0) * e.nettomarge / 100.0 / e.aktien
            finishedState(Weg.UMSATZ_MARGE, e.kurs, neu) { Ergebnis(Weg.UMSATZ_MARGE, it, e.kurs, eps, neu, g, d, 0, e.umsatz, e.nettomarge, e.aktien) }?.let { return it }
        }
        return null
    }
}
