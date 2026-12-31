package app.tryfolio.engine

import kotlin.math.pow

// The app's own model: "growth that fades". It values a growing company without a special multiple and without a guessed terminal growth rate.
//
//  1. Start: the earnings per share analysts expect for next year, without them today's earnings with the starting growth.
//  2. Starting growth: average of the expected growth and the company's usual growth so far. Every year it loses GROWTH_FADE_RATE of its distance to
//     LONG_GROWTH: after three years half of the lead is gone. High growth rarely lasts (Chan, Karceski and Lakonishok 2003, Journal of Finance 58(2)); the
//     20 % themselves are the app's own choice.
//  3. Growth costs money: of the earnings, the share growth divided by return on new capital is retained, the rest belongs to the owners. The return on new
//     capital fades from today's return on equity towards the cost of equity (competition), with the same persistence as in the residual income model
//     (Eingabe.residualBleibt, 0.9 unless set otherwise).
//  4. Once new capital earns only its cost, growth creates no more value. The rest after YEARS years is therefore earnings divided by the cost of equity, and
//     the result barely depends on the long-run growth rate, the most sensitive assumption of an ordinary DCF.
//
// Calibration by plausibility, not by prices: at 9 % cost of equity the multiple of next year's earnings runs from about 12 (no growth) to about 31 (return 40 %,
// growth 40 %). The model has not been tested on past prices. It counts as one of the cash flow family.
object GrowthFade {

    const val YEARS = 60
    const val GROWTH_FADE_RATE = 0.2
    const val LONG_GROWTH = 2.5
    const val GROWTH_MIN = -10.0
    const val GROWTH_MAX = 40.0
    const val RETURN_MAX = 40.0

    // value per share, cost of equity r, start: earnings of year one, all rates in percent.
    // Hand calculation: start 10, growth equal to LONG_GROWTH does not fade; with return = r = 10: retained 25 %, 7.5 paid out of 10 in year one. A company
    // that earns exactly its cost is worth earnings divided by cost whatever it retains: 10 / 0.10 = 100.
    fun value(start: Double, growth: Double, returnNow: Double, r: Double, persistence: Double = Bewertungsmodelle.RESIDUAL_BLEIBT): Double {
        var earnings = start
        var g = growth
        var ret = returnNow
        var sum = 0.0
        for (t in 1..YEARS) {
            // growth into the next year is paid from this year's earnings
            val next = LONG_GROWTH + (g - LONG_GROWTH) * (1.0 - GROWTH_FADE_RATE)
            val retained = if (next <= 0.0) 0.0 else (next / ret).coerceAtMost(1.0)
            sum += earnings * (1.0 - retained) / (1.0 + r / 100.0).pow(t)
            earnings *= 1.0 + (if (next <= 0.0) next else retained * ret) / 100.0
            g = next
            ret = r + (ret - r) * persistence
        }
        return sum + earnings / (r / 100.0) / (1.0 + r / 100.0).pow(YEARS)
    }

    // Earnings after the given number of years as a multiple of today's, on the same path as in value()
    fun earningsFactor(growth: Double, returnNow: Double, r: Double, persistence: Double, years: Int): Double {
        var f = 1.0
        var g = growth
        var ret = returnNow
        repeat(years) {
            g = LONG_GROWTH + (g - LONG_GROWTH) * (1.0 - GROWTH_FADE_RATE)
            f *= 1.0 + (if (g <= 0.0) g else (g / ret).coerceAtMost(1.0) * ret) / 100.0
            ret = r + (ret - r) * persistence
        }
        return f
    }

    // Starting values of a company: earnings of year one, growth, return on new capital, cost of equity; expectedGrowth and usualGrowth as they enter the mean
    class Inputs(
        val start: Double, val growth: Double, val returnNow: Double, val rate: Kapitalkosten.Satz, val expectedGrowth: Double?, val usualGrowth: Double?,
        val persistence: Double,
    )

    // Growth the price assumes: starting growth at which value() equals the price, everything else unchanged. bound: -1 below GROWTH_MIN, 1 above GROWTH_MAX, otherwise 0
    class Implied(val growth: Double, val bound: Int)

    // The inputs or the reason why there are none
    fun inputs(e: Bewertungsmodelle.Eingabe): Pair<Inputs?, Bewertungsmodelle085.Grund?> {
        val today = Bewertungsmodelle.earningsPerShare(e)?.takeIf { it > 0.0 && it.isFinite() }
        val price = e.kurs?.takeIf { it > 0.0 && it.isFinite() }
        val expected = e.kgvErwartet?.takeIf { it > 0.0 && it.isFinite() }?.let { k -> price?.div(k) }
        if (today == null && expected == null) return null to Bewertungsmodelle085.Grund.KEIN_ERWARTETER_GEWINN
        val ahead = if (today != null && expected != null) (expected / today - 1.0) * 100.0 else e.wachstumErwartet?.takeIf { it.isFinite() }
        val before = Bewertungsmodelle.medianGrowth(e.jahre) ?: Bewertungsmodelle.growthOf(e)
        val parts = listOfNotNull(ahead, before).map { it.coerceIn(GROWTH_MIN, GROWTH_MAX) }
        if (parts.isEmpty()) return null to Bewertungsmodelle085.Grund.KEIN_WACHSTUM
        val growth = parts.average()
        val returnNow = Bewertungsmodelle.averageRoe(e.jahre, e.ekRendite)?.takeIf { it > 0.0 }?.coerceAtMost(RETURN_MAX)
            ?: return null to Bewertungsmodelle085.Grund.KEINE_DATEN
        val persistence = e.residualBleibt.takeIf { it.isFinite() && it > 0.0 && it <= 1.0 } ?: Bewertungsmodelle.RESIDUAL_BLEIBT
        return Inputs(expected ?: (today!! * (1.0 + growth / 100.0)), growth, returnNow, Kapitalkosten.sentenceOrRate(e), ahead, before, persistence) to null
    }

    // null without a price or inputs, and for a company whose return does not clearly exceed its cost: there growth creates no value and explains no price
    fun implied(e: Bewertungsmodelle.Eingabe): Implied? {
        if (e.jeAktieGesperrt || !Bewertungsrouter.fitsTo(e, Bewertungsmodelle085.Modell.GROWTH_FADE)) return null
        val price = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val i = inputs(e).first ?: return null
        val r = i.rate.eigenkapital
        if (i.returnNow < r + 2.0) return null
        fun at(g: Double) = value(i.start, g, i.returnNow, r, i.persistence)
        var low = GROWTH_MIN
        var high = GROWTH_MAX
        if (at(low) >= price) return Implied(low, -1)
        if (at(high) <= price) return Implied(high, 1)
        repeat(60) { val mid = (low + high) / 2.0; if (at(mid) < price) low = mid else high = mid }
        return Implied((low + high) / 2.0, 0)
    }

    fun evaluate(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.GROWTH_FADE
        fun none(g: Bewertungsmodelle085.Grund) = Bewertungsmodelle085.Ergebnis(m, null, emptyList(), false, g)
        if (!Bewertungsrouter.fitsTo(e, m)) return none(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val (i, reason) = inputs(e)
        if (i == null) return none(reason ?: Bewertungsmodelle085.Grund.KEINE_DATEN)
        val r = i.rate.eigenkapital
        val v = value(i.start, i.growth, i.returnNow, r, i.persistence)
        if (!v.isFinite() || !(v > 0.0)) return none(Bewertungsmodelle085.Grund.WERT_NEGATIV)
        return Bewertungsmodelle085.Ergebnis(
            m, v,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_ERWARTET, i.start, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_KURZ, i.growth, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_LANG, LONG_GROWTH),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EK_RENDITE, i.returnNow, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DISKONTSATZ, r),
            ) + Bewertungsmodelle085.rateAssumptions(i.rate),
            true, null,
        )
    }
}
