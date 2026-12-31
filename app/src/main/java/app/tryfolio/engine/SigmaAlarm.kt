package app.tryfolio.engine

import kotlin.math.abs

// Alert for an unusual daily movement: the price is at least prozent percent and at least sigma times above the
// security's usual daily volatility. The usual volatility is computed by ChartEreignisse.streuung (daily changes of
// up to 60 closing prices before, at least 20), the same calculation as the jump explainer in the chart. Pure calculation without fetch.
object SigmaAlarm {

    // Presets of the thresholds (percent, multiple of the usual volatility); for the single-security bell and the radar.
    enum class Stufe(val prozent: Double, val sigma: Double) {
        RUHIG(5.0, 2.5), AUSGEWOGEN(3.0, 2.0), AKTIV(2.0, 1.5);

        companion object {
            fun von(prozent: Double, sigma: Double): Stufe? =
                values().firstOrNull { abs(it.prozent - prozent) < 1e-9 && abs(it.sigma - sigma) < 1e-9 }
        }
    }

    const val FENSTER = ChartEreignisse.FENSTER
    const val MIN_HISTORIE = ChartEreignisse.MIN_HISTORIE
    const val TREFFER_TAGE = 250

    // Choice of cooldown time in minutes; 0 = once per trading day
    val ABKUEHL_STUFEN = listOf(0, 60, 120, 240)

    // Daily changes as a fraction (0,02 = 2 %) from closing prices, oldest first; invalid days as NaN.
    fun percentChanges(schluesse: List<Double>): DoubleArray = DoubleArray(schluesse.size) { i ->
        if (i == 0 || schluesse[i - 1] <= 0.0 || schluesse[i] <= 0.0) Double.NaN else schluesse[i] / schluesse[i - 1] - 1.0
    }

    // Usual daily volatility according to the completed closing prices (without today's); null without enough history or
    // for a security without movement.
    fun dispersionOf(schluesse: List<Double>): Double? {
        val r = percentChanges(schluesse)
        return dispersionBefore(r, r.size)
    }

    // Volatility of the changes before index bis (at most FENSTER, without the invalid ones)
    private fun dispersionBefore(r: DoubleArray, bis: Int): Double? {
        val davor = (maxOf(1, bis - FENSTER) until bis).map { r[it] }.filter { !it.isNaN() }
        if (davor.size < MIN_HISTORIE) return null
        return ChartEreignisse.dispersionOf(davor).takeIf { it > 0.0 }
    }

    // Whether the movement (percent, signed) reaches both thresholds.
    fun isSigmaTriggered(aenderungPct: Double, streuung: Double?, prozent: Double, sigma: Double): Boolean =
        streuung != null && streuung > 0.0 && abs(aenderungPct) >= prozent && abs(aenderungPct) / 100.0 >= sigma * streuung

    // How many usual daily volatilities the movement (percent) measures.
    fun sigmaMultiple(aenderungPct: Double, streuung: Double): Double = abs(aenderungPct) / 100.0 / streuung

    class Treffer(val anzahl: Int, val tage: Int)

    // How often the thresholds were reached in the last tage trading days (by closing prices). sigma null = only the
    // percent threshold (daily movement); with sigma a day only counts if there was enough history before it for the volatility.
    fun matchFor(schluesse: List<Double>, prozent: Double, sigma: Double?, tage: Int = TREFFER_TAGE): Treffer {
        val r = percentChanges(schluesse)
        var anzahl = 0
        var geprueft = 0
        for (j in maxOf(1, r.size - tage) until r.size) {
            if (r[j].isNaN()) continue
            val s = if (sigma == null) null else (dispersionBefore(r, j) ?: continue)
            geprueft++
            val pct = r[j] * 100.0
            if (sigma == null) { if (abs(pct) >= prozent) anzahl++ } else if (isSigmaTriggered(pct, s, prozent, sigma)) anzahl++
        }
        return Treffer(anzahl, geprueft)
    }

    // Whether a daily alert may now report again. New trading day: always. On the same day only with a cooldown time: it must be over
    // and the movement must have grown or fallen by at least half the threshold since the last notification.
    fun isRepeatDue(
        abkuehlMin: Int, letzteMeldung: Long, gemeldetAm: Long, heute: Long, jetzt: Long,
        letzterWert: Double?, neuerWert: Double, schwelle: Double,
    ): Boolean {
        if (gemeldetAm != heute) return true
        if (abkuehlMin <= 0 || jetzt - letzteMeldung < abkuehlMin * 60_000L) return false
        val letzter = letzterWert ?: return true
        return abs(neuerWert - letzter) >= schwelle / 2.0
    }
}
