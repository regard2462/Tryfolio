package app.tryfolio.engine

// Earnings power value without growth (0.78): what the company is worth if it keeps its current earnings permanently and no
// longer grows. Computation in the reporting currency:
//   sustainable earnings = mean EBIT margin of the last up to five fiscal years × revenue of the last year
//                         × (1 − mean tax rate of these years)
//   earnings power value = sustainable earnings ÷ cost of capital + cash − financial debt, divided by the shares outstanding
// Cost of capital: [RM-4] the WACC of the valuation models (rate, beta, country premium, capital structure), only as a fallback 8 %
// like the return expectation of the valuation (Bewertungsblick.RENDITE). The mean margin smooths
// good and bad years. If the earnings power value is above the book value, the company carries a competitive advantage;
// if the price is above the earnings power value, the buyer pays for growth. Banks and insurers are excluded (their
// EBIT says little). If an input is missing, there is no result. Pure computation.
object Ertragswert {

    const val KAPITALKOSTEN = Bewertungsblick.RENDITE
    const val MAX_JAHRE = 5
    const val MIN_JAHRE = 3

    // jeAktie and gewinn in the reporting currency; marge in percent, steuersatz as a fraction.
    // kapitalkosten in percent: that of the computation
    data class Ergebnis(val jeAktie: Double, val gewinn: Double, val marge: Double, val steuersatz: Double, val jahre: Int, val kapitalkosten: Double = KAPITALKOSTEN)

    // kasse: null if not stated (then no result); schulden: null means no financial debt reported.
    fun computeFrom(jahre: List<Qualitaet.Jahr>, kasse: Double?, schulden: Double?, aktien: Double?, kapitalkosten: Double = KAPITALKOSTEN): Ergebnis? {
        val kk = kapitalkosten.takeIf { it.isFinite() && it > 0.0 } ?: KAPITALKOSTEN
        val a = aktien?.takeIf { it > 0 && it.isFinite() } ?: return null
        val k = kasse?.takeIf { it.isFinite() && it >= 0 } ?: return null
        val letzte = jahre.sortedBy { it.ende }.takeLast(MAX_JAHRE)
        val margen = letzte.mapNotNull { j ->
            val u = j.umsatz?.takeIf { it > 0 } ?: return@mapNotNull null
            j.ebit?.let { it / u }?.takeIf { it.isFinite() }
        }
        if (margen.size < MIN_JAHRE) return null
        val umsatz = letzte.lastOrNull()?.umsatz?.takeIf { it > 0 } ?: return null
        val saetze = letzte.mapNotNull { j -> j.steuersatz?.takeIf { it in 0.0..0.5 } }
        if (saetze.isEmpty()) return null
        val marge = margen.average()
        val satz = saetze.average()
        val gewinn = marge * umsatz * (1.0 - satz)
        val wert = gewinn / (kk / 100.0) + k - (schulden?.takeIf { it.isFinite() && it > 0 } ?: 0.0)
        val je = wert / a
        if (!je.isFinite()) return null
        return Ergebnis(je, gewinn, marge * 100.0, satz, margen.size, kk)
    }

    // Price against the earnings power value in percent (positive: price is above); null for a non-positive earnings power value.
    fun gapOf(kurs: Double, wert: Double): Double? = if (kurs > 0 && wert > 0) (kurs / wert - 1.0) * 100.0 else null

    // Book value per share from the last financial statements: total assets minus liabilities, divided by the shares outstanding.
    fun bookValuePerShare(jahre: List<Qualitaet.Jahr>, aktien: Double?): Double? {
        val j = jahre.maxByOrNull { it.ende } ?: return null
        val a = aktien?.takeIf { it > 0 && it.isFinite() } ?: return null
        val summe = j.bilanzsumme ?: return null
        val schulden = j.verbindlichkeiten ?: return null
        return ((summe - schulden) / a).takeIf { it.isFinite() }
    }

    // Traffic light of the row (the app's display): green if the price is at most at the earnings power value, otherwise yellow; red without
    // a positive earnings power value.
    fun trafficLightOf(kurs: Double, wert: Double): Bewertungsblick.Ampel = when {
        wert <= 0 -> Bewertungsblick.Ampel.ROT
        kurs <= wert -> Bewertungsblick.Ampel.GRUEN
        else -> Bewertungsblick.Ampel.GELB
    }
}
