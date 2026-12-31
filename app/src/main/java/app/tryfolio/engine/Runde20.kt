package app.tryfolio.engine

import kotlin.math.abs

// Round 20: rules that apply at display time, also for remembered profiles. Pure calculation, testable without network.
object Runde20 {

    // ------------------------------------------------------------ Verdict (Michelin 1802, 3801)

    // A model median outside these factors against the price counts, with missing metrics, as a sign of wrong inputs
    const val MEDIAN_OBEN = 1.8
    const val MEDIAN_UNTEN = 0.45

    // If EPS, market cap or P/E is missing, the page lacks the metrics against which a model value can be measured
    fun areMetricsMissing(eps: Double, boersenwert: Double?, kgv: Double?, gesperrt: Boolean): Boolean =
        gesperrt || eps == 0.0 || !(boersenwert != null && boersenwert > 0.0) || !(kgv != null && kgv > 0.0)

    // The median supports no verdict: with missing metrics more than 1.8 times or less than 0.45 times the price
    fun isMedianImplausible(median: Double, kurs: Double?, kennzahlenFehlen: Boolean): Boolean {
        if (!kennzahlenFehlen || kurs == null || !(kurs > 0.0) || !kurs.isFinite()) return false
        val q = median / kurs
        return q > MEDIAN_OBEN || q < MEDIAN_UNTEN
    }

    // ------------------------------------------------------------ Per-share figures without EPS (Michelin)

    // If the page shows no EPS (value 0 = missing), there is for stocks no P/E, no model with EPS and no verdict
    fun isEpsMissing(eps: Double, aktie: Boolean): Boolean = aktie && eps == 0.0

    // ------------------------------------------------------------ EBITDA (NVIDIA 3953)

    // EBITDA above gross profit is implausible. Gross profit comes from the statement, otherwise from revenue times gross margin (percent).
    fun isEbitdaWrong(ebitda: Double, umsatz: Double?, bruttomargeProzent: Double?, bruttogewinnAbschluss: Double?): Boolean {
        if (!ebitda.isFinite() || ebitda == 0.0) return false
        val brutto = bruttogewinnAbschluss?.takeIf { it > 0.0 }
            ?: if (umsatz != null && umsatz > 0.0 && bruttomargeProzent != null && bruttomargeProzent > 0.0) umsatz * bruttomargeProzent / 100.0 else null
        return !Runde18.isEbitdaPlausible(ebitda, umsatz, brutto)
    }

    // ------------------------------------------------------------ EPS against share count (NVIDIA 3953)

    const val EPS_TOLERANZ = 0.35

    enum class EpsZeile { NORMAL, ZWOELF_MONATE, WEG }

    private fun fitsTo(eps: Double, aktien: Double, netto: Double): Boolean {
        val s = eps * aktien
        if (!s.isFinite() || !netto.isFinite() || netto == 0.0) return false
        if ((s > 0.0) != (netto > 0.0)) return false
        return abs(s / netto - 1.0) <= EPS_TOLERANZ
    }

    // EPS next to a net income: if eps times share count fits the displayed net income (deviation at most 35 %), it is shown
    // normally. Otherwise it gets the period (12 months) if it fits the earnings of the last twelve months, and is omitted otherwise.
    // Without share count or net income there is nothing to check.
    fun epsLine(eps: Double, aktien: Double?, nettoAngezeigt: Double?, nettoZwoelf: Double?, zeitraumSchonGenannt: Boolean): EpsZeile {
        if (eps == 0.0 || aktien == null || !(aktien > 0.0) || nettoAngezeigt == null || nettoAngezeigt == 0.0) return EpsZeile.NORMAL
        if (fitsTo(eps, aktien, nettoAngezeigt)) return EpsZeile.NORMAL
        if (!zeitraumSchonGenannt && nettoZwoelf != null && fitsTo(eps, aktien, nettoZwoelf)) return EpsZeile.ZWOELF_MONATE
        return EpsZeile.WEG
    }

    // ------------------------------------------------------------ P/E and net margin against the totals (NVIDIA 4002)

    const val KGV_ABWEICHUNG = 0.35
    const val MARGE_ABWEICHUNG = 3.0

    // kgv, eps, aktien: computed values, null = the source's value stays. marge in percent.
    class Abgleich(val kgv: Double?, val eps: Double?, val aktien: Double?, val marge: Double?)

    private fun positionOrValue(x: Double?): Boolean = x != null && x.isFinite() && x > 0.0

    // If the delivered P/E differs by more than 35 % from market cap divided by net income (last twelve months), the computed P/E counts and
    // EPS is net income divided by share count. If the delivered net margin differs by more than 3 percentage points from net income divided by
    // revenue, the computed one counts. Market cap and price in the same main currency as the statement (waehrungGleich), the market cap must
    // fit the source's share count (otherwise it counts as wrong itself and nothing is changed).
    fun matchUp(
        kgvGeliefert: Double?, boersenwert: Double?, kurs: Double?, aktienQuelle: Double?,
        netto: Double?, umsatz: Double?, margeGeliefert: Double?, waehrungGleich: Boolean,
    ): Abgleich {
        var kgv: Double? = null; var eps: Double? = null; var aktienNeu: Double? = null
        if (waehrungGleich && positionOrValue(kgvGeliefert) && positionOrValue(boersenwert) && positionOrValue(netto)) {
            val rechnet = boersenwert!! / netto!!
            val implizit = if (positionOrValue(kurs)) boersenwert / kurs!! else null
            val bwOk = !positionOrValue(aktienQuelle) || implizit == null || implizit / aktienQuelle!! in 0.5..2.0
            if (bwOk && abs(kgvGeliefert!! / rechnet - 1.0) > KGV_ABWEICHUNG) {
                val quelleOk = positionOrValue(aktienQuelle) && (implizit == null || Runde18.isShareCountPlausible(aktienQuelle!!, boersenwert, kurs))
                val aktien = if (quelleOk) aktienQuelle else implizit ?: aktienQuelle
                if (positionOrValue(aktien)) { kgv = rechnet; eps = netto / aktien!!; aktienNeu = aktien }
            }
        }
        var marge: Double? = null
        if (margeGeliefert != null && margeGeliefert != 0.0 && netto != null && netto.isFinite() && positionOrValue(umsatz)) {
            val rechnet = netto / umsatz!! * 100.0
            if (abs(margeGeliefert - rechnet) > MARGE_ABWEICHUNG) marge = rechnet
        }
        return Abgleich(kgv, eps, aktienNeu, marge)
    }
    // ------------------------------------------------------------ Unit of the balance sheet figures (SAP 4050, 4051)

    // Total assets more than 500 times below revenue or market cap are a unit mix-up (source delivers
    // millions or thousands of the reporting currency). Factor 1,000 or 1,000,000 that moves total assets close to revenue
    // (ratio 1/100 to 100, otherwise of market cap 1/50 to 50) and stays compatible with the other reference; 1.0 = fine.
    // null = mixed up, but no factor restores the match (omit the row).
    const val EINHEIT_UNPLAUSIBEL = 500.0

    fun balanceScaleFactor(bilanzsumme: Double?, umsatz: Double?, boersenwert: Double?): Double? {
        val ta = bilanzsumme?.takeIf { it.isFinite() && it > 0.0 } ?: return 1.0
        val u = umsatz?.takeIf { it.isFinite() && it > 0.0 }
        val mv = boersenwert?.takeIf { it.isFinite() && it > 0.0 }
        if (u == null && mv == null) return 1.0
        val zuKlein = (u != null && ta * EINHEIT_UNPLAUSIBEL < u) || (mv != null && ta * EINHEIT_UNPLAUSIBEL < mv)
        if (!zuKlein) return 1.0
        fun nearestValue(x: Double, ref: Double, band: Double) = x / ref in (1.0 / band)..band
        var best: Double? = null
        var bestAbstand = Double.MAX_VALUE
        for (f in doubleArrayOf(1_000.0, 1_000_000.0)) {
            val x = ta * f
            val ok = if (u != null) nearestValue(x, u, 100.0) && (mv == null || x * EINHEIT_UNPLAUSIBEL >= mv)
            else nearestValue(x, mv!!, 50.0)
            if (!ok) continue
            val ref = u ?: mv!!
            val abstand = abs(kotlin.math.ln(x / ref))
            if (abstand < bestAbstand) { best = f; bestAbstand = abstand }
        }
        return best
    }

    // ------------------------------------------------------------ Altman Z outside the possible (4051)

    const val ALTMAN_MIN = -20.0
    const val ALTMAN_MAX = 50.0

    fun isAltmanUsable(z: Double): Boolean = z.isFinite() && z >= ALTMAN_MIN && z <= ALTMAN_MAX
}
