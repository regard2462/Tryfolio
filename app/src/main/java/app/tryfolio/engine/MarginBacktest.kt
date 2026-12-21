package app.tryfolio.engine

import kotlin.math.pow

// Margin backtest (0.88): a basket on credit, computed day by day. Model calculation, historical and hypothetical.
// Derivation. Equity E, assets A (value of the securities), loan D, so A = E + D. With leverage L and starting capital 1,
// A = L and D = L - 1. The coverage is q = E / A. If it falls below the minimum coverage m, the margin call comes.
//   Per day between two price days with g calendar days: A grows with the basket's return, D grows by the loan interest:
//   D = D x (1 + (rate + surcharge) x g / 360). Equity is the rest E = A - D.
//   Threshold without interest: q < m  <=>  (A - D) / A < m  <=>  A < D / (1 - m). With A = L x B (B = basket since entry, 1 at the start)
//   and D = L - 1 it follows B < (L - 1) / (L x (1 - m)). The drawdown from entry to the call is therefore
//   1 - (L - 1) / (L x (1 - m)). With interest D rises and the threshold moves up: B* = D / (L x (1 - m)).
//   Top-up: if one pays in x and repays the loan with it, (E + x) / A = m applies, so x = m x A - E.
//   Forced sale: if the broker sells s and repays the loan with it, E stays the same, A and D fall by s, and E / (A - s) = m
//   holds for s = A - E / m. It follows s = x / m: the sale is 1 / m times the top-up.
//   Total loss: if A <= D (E <= 0), the assets no longer suffice for the loan. The equity is lost and the
//   calculation ends; a shortfall beyond the equity is reported but not calculated further.
// Assumptions: the basket keeps its units (index of the portfolio backtest with the chosen rebalancing rule, without savings rate), the
// forced sale hits the basket proportionally at the closing price without costs and taxes and sets the coverage exactly to m. The rate
// comes from the interest series of the currency; day count as in the leverage simulator: calendar days divided by 360.
object MarginBacktest {

    private const val TAG = 86_400_000L
    private const val JAHR_TAGE = 365.25
    private const val EPS = 1e-12

    // Minimum coverage in percent (slider)
    const val DECKUNG_MIN = 5
    const val DECKUNG_MAX = 90
    const val DECKUNG_SCHRITT = 5
    const val DECKUNG_STANDARD = 25

    val HEBEL = listOf(1.0, 1.5, 2.0, 2.5, 3.0)
    const val HEBEL_STANDARD = 2.0

    // Fewer price days give no result
    const val MIN_PUNKTE = 21

    // Coverage at the start without interest: 1 / L. If the minimum coverage is above it, the account is undercovered from the first day.
    fun initialCoverage(hebel: Double): Double = 1.0 / hebel

    fun isUndercoveredAtStart(hebel: Double, deckung: Double): Boolean = hebel > 1.0 && deckung * hebel > 1.0 + EPS

    // Drawdown of the basket from entry to the margin call, before interest, as a fraction (0.3333 = 33.3 percent). Null without a loan (leverage 1
    // and below) and for an account that is below the minimum coverage already at the start.
    fun declineUntilCall(hebel: Double, deckung: Double): Double? {
        if (!(hebel > 1.0) || !(deckung > 0.0) || deckung >= 1.0) return null
        if (isUndercoveredAtStart(hebel, deckung)) return null
        return 1.0 - (hebel - 1.0) / (hebel * (1.0 - deckung))
    }

    // Basket level (1 at the start) below which the call comes with loan d (in units of the starting capital): D / (L x (1 - m))
    fun marginCallThreshold(hebel: Double, deckung: Double, kredit: Double): Double = kredit / (hebel * (1.0 - deckung))

    // Top-up with which the coverage reaches m again (deposit repays the loan)
    fun marginShortfall(vermoegen: Double, eigen: Double, deckung: Double): Double = maxOf(0.0, deckung * vermoegen - eigen)

    // Sale after which the coverage reaches m again (proceeds repay the loan)
    fun forcedSaleAmount(vermoegen: Double, eigen: Double, deckung: Double): Double = maxOf(0.0, vermoegen - eigen / deckung)

    // reihe: time (ms) and level of the basket (only the ratio counts, such as the time-weighted index), ascending.
    // zinsreihe: day since 1970 and rate in percent per year, ascending; empty = zinsFest applies throughout.
    // aufschlag: broker's surcharge in percent per year. start: starting capital (equity) in money, the amounts of the output
    // are in the same unit.
    class Eingabe(
        val reihe: List<Pair<Long, Double>>, val hebel: Double, val deckung: Double, val start: Double = 1.0,
        val zinsreihe: List<Pair<Long, Double>> = emptyList(), val zinsFest: Double = HebelSimulator.ZINS_ANNAHME,
        val aufschlag: Double = HebelSimulator.AUFSCHLAG_STANDARD,
    )

    // One margin call. verhaeltnis: coverage before the remedy. korbSeitStart: change of the basket since entry (-0.4 = minus 40 %).
    // ausgleich and verkauf: both remedies of the same situation. totalverlust: the assets no longer cover the loan, then there is
    // only the shortfall (loan minus assets).
    class Call(
        val zeit: Long, val verhaeltnis: Double, val korbSeitStart: Double, val vermoegen: Double, val kredit: Double, val eigen: Double,
        val ausgleich: Double, val verkauf: Double, val totalverlust: Boolean, val fehlbetrag: Double,
    )

    class Ergebnis(
        val hebel: Double, val deckung: Double,
        // Times and equity per day (start = starting capital); 0 after a total loss
        val zeiten: LongArray, val eigenkapital: DoubleArray,
        val calls: List<Call>,
        val totalverlustAm: Long?,
        // Sum of the amounts sold and of the interest paid
        val verkauftGesamt: Double, val zinsenGesamt: Double,
        // Lowest coverage before a remedy (1 without a loan)
        val tiefsteDeckung: Double,
        val rendite: Double, val jahre: Double,
        // Return per year, null below one year
        val cagr: Double?,
        val sharpe: Double?,
        // Largest drawdown of equity from the peak, negative (-0.35 = minus 35 percent)
        val rueckgang: Double,
        // Drawdown of the basket from entry to the call and minimum coverage, before interest
        val schwelle: Double?,
        // Mean loan rate (without surcharge) over the period, percent per year
        val zinsMittel: Double,
    ) {
        val ersterCall: Call? get() = calls.firstOrNull()
        val endwert: Double get() = eigenkapital.last()
    }

    private fun dayOf(t: Long): Long = Math.floorDiv(t, TAG)

    private fun interestRateOn(reihe: List<Pair<Long, Double>>, fest: Double, tag: Long): Double {
        if (reihe.isEmpty()) return fest
        val i = reihe.binarySearchBy(tag) { it.first }.let { if (it >= 0) it else -it - 2 }
        return reihe[i.coerceAtLeast(0)].second
    }

    // One price per calendar day, positive prices only
    private fun cleaned(reihe: List<Pair<Long, Double>>): List<Pair<Long, Double>> =
        Risiko.dailyOnly(reihe.filter { it.second.isFinite() && it.second > 0.0 })

    // Null for too short a series, invalid leverage (below 1) or invalid coverage (not between 0 and 1) or an account
    // that is below the minimum coverage already at the start.
    fun calculateIt(e: Eingabe): Ergebnis? {
        val p = cleaned(e.reihe)
        if (p.size < MIN_PUNKTE || !e.hebel.isFinite() || e.hebel < 1.0) return null
        if (!(e.deckung > 0.0) || e.deckung >= 1.0 || !(e.start > 0.0) || isUndercoveredAtStart(e.hebel, e.deckung)) return null
        val jahre = (p.last().first - p.first().first) / (JAHR_TAGE * TAG)
        if (!(jahre > 0.0)) return null
        val n = p.size
        val eigenReihe = DoubleArray(n)
        var vermoegen = e.hebel * e.start
        var kredit = (e.hebel - 1.0) * e.start
        var korb = 1.0
        eigenReihe[0] = e.start
        var tiefste = 1.0 / e.hebel
        var verkauft = 0.0
        var zinsen = 0.0
        var zinsSumme = 0.0
        var verloren: Long? = null
        val calls = ArrayList<Call>()
        for (i in 1 until n) {
            if (verloren != null) { eigenReihe[i] = 0.0; continue }
            val g = (dayOf(p[i].first) - dayOf(p[i - 1].first)).coerceAtLeast(1L).toDouble()
            val basis = interestRateOn(e.zinsreihe, e.zinsFest, dayOf(p[i - 1].first))
            zinsSumme += basis
            val faktor = p[i].second / p[i - 1].second
            korb *= faktor
            vermoegen *= faktor
            if (kredit > 0.0) {
                val z = kredit * (basis + e.aufschlag) / 100.0 * g / HebelSimulator.ZINS_TAGE
                kredit += z
                zinsen += z
            }
            val eigen = vermoegen - kredit
            if (kredit > 0.0 && eigen <= 0.0) {
                // The assets no longer cover the loan: total loss, the equity is gone
                calls += Call(p[i].first, 0.0, korb - 1.0, vermoegen, kredit, eigen, marginShortfall(vermoegen, eigen, e.deckung), vermoegen, true, kredit - vermoegen)
                verkauft += vermoegen
                verloren = p[i].first
                tiefste = 0.0
                eigenReihe[i] = 0.0
                vermoegen = 0.0
                kredit = 0.0
                continue
            }
            val q = if (vermoegen > 0.0) eigen / vermoegen else 1.0
            if (kredit > 0.0) tiefste = minOf(tiefste, q)
            if (kredit > 0.0 && q < e.deckung - EPS) {
                val x = marginShortfall(vermoegen, eigen, e.deckung)
                val s = forcedSaleAmount(vermoegen, eigen, e.deckung)
                calls += Call(p[i].first, q, korb - 1.0, vermoegen, kredit, eigen, x, s, false, 0.0)
                // The proceeds repay the loan, the equity stays
                vermoegen -= s
                kredit -= s
                verkauft += s
            }
            eigenReihe[i] = vermoegen - kredit
        }
        val zeiten = LongArray(n) { p[it].first }
        val endwert = eigenReihe.last()
        val gesamt = endwert / e.start - 1.0
        val cagr = if (jahre >= 0.95) (if (endwert <= 0.0) -1.0 else (endwert / e.start).pow(1.0 / jahre) - 1.0) else null
        val zinsMittel = zinsSumme / (n - 1)
        // Sharpe: return of equity above the interest on cash (interest series without surcharge)
        val reiheEigen = List(n) { zeiten[it] to eigenReihe[it] }
        val sharpe = Risiko.metricsFor(reiheEigen, zinsMittel / 100.0)?.sharpe
        return Ergebnis(
            hebel = e.hebel, deckung = e.deckung, zeiten = zeiten, eigenkapital = eigenReihe, calls = calls, totalverlustAm = verloren,
            verkauftGesamt = verkauft, zinsenGesamt = zinsen, tiefsteDeckung = tiefste, rendite = gesamt, jahre = jahre, cagr = cagr,
            sharpe = sharpe, rueckgang = PortfolioBacktest.declineOf(reiheEigen)?.tiefe ?: 0.0,
            schwelle = declineUntilCall(e.hebel, e.deckung), zinsMittel = zinsMittel,
        )
    }
}
