package app.tryfolio.engine

import app.tryfolio.engine.HistorieJst.Art
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// Historical assumptions for the calculators [0.78]: real annual returns from HistorieJst (one country or the world as the
// equally weighted average of all countries with a value in the year) as the default for return and volatility, the range
// over all periods of equal length and the mode „historische Folgen“ (historical sequences): instead of random numbers, every gapless
// sequence of real years runs through once (one path per start year). All real, i.e. in today's purchasing power.
object HistorieRechner {

    const val WELT = "WELT"

    // World: a year counts from this many countries with a value
    const val MIN_LAENDER = 8

    // A basis is usable from this many years with a value, the mode „historische Folgen“ from this many start years
    const val MIN_JAHRE = 60
    const val MIN_FAELLE = 20

    // Countries of the settings (ISO 2) with stock returns in the source
    val A3: Map<String, String> = mapOf(
        "AU" to "AUS", "BE" to "BEL", "CH" to "CHE", "DE" to "DEU", "DK" to "DNK", "ES" to "ESP", "FI" to "FIN", "FR" to "FRA",
        "GB" to "GBR", "IT" to "ITA", "JP" to "JPN", "NL" to "NLD", "NO" to "NOR", "PT" to "PRT", "SE" to "SWE", "US" to "USA",
    )

    // Real annual returns (fraction) per year with a value, years ascending. laender: largest number of countries in one year.
    class Basis(val kennung: String, val jahre: IntArray, val renditen: DoubleArray, val laender: Int) {
        init { require(jahre.size == renditen.size) }
        val erstes: Int get() = jahre.first()
        val letztes: Int get() = jahre.last()
    }

    // World: per year the mean of the returns of all countries with a value, from MIN_LAENDER countries on. null below MIN_JAHRE years.
    fun worldBasis(d: HistorieJst.Datei, art: Art = Art.AKTIEN): Basis? {
        val jahre = ArrayList<Int>()
        val werte = ArrayList<Double>()
        var meiste = 0
        val erstes = d.laender.values.minOfOrNull { it.von } ?: return null
        for (j in erstes..d.ende) {
            var summe = 0.0
            var n = 0
            for (l in d.laender.values) {
                val x = l.reihen[art]?.getOrNull(j - l.von) ?: continue
                summe += x
                n++
            }
            if (n < MIN_LAENDER) continue
            jahre += j
            werte += summe / n
            meiste = max(meiste, n)
        }
        return if (jahre.size < MIN_JAHRE) null else Basis(WELT, jahre.toIntArray(), werte.toDoubleArray(), meiste)
    }

    // One country (A3 of the source). null without a series or below MIN_JAHRE years with a value.
    fun countryOf(d: HistorieJst.Datei, a3: String, art: Art = Art.AKTIEN): Basis? {
        val l = d.laender[a3] ?: return null
        val r = l.reihen[art] ?: return null
        val jahre = ArrayList<Int>()
        val werte = ArrayList<Double>()
        for (i in r.indices) {
            val x = r[i] ?: continue
            if (x <= -1.0) continue
            jahre += l.von + i
            werte += x
        }
        return if (jahre.size < MIN_JAHRE) null else Basis(a3, jahre.toIntArray(), werte.toDoubleArray(), 1)
    }

    // rendite: geometric mean per year in percent; schwankung: dispersion of the logarithmic annual returns in percent
    // (matches the lognormal monthly steps of the calculators).
    class Kennzahlen(val rendite: Double, val schwankung: Double, val erstes: Int, val letztes: Int, val jahre: Int)

    fun metricsFor(b: Basis): Kennzahlen {
        val l = DoubleArray(b.renditen.size) { ln(1.0 + b.renditen[it]) }
        val mittel = l.average()
        val varianz = if (l.size > 1) l.sumOf { (it - mittel) * (it - mittel) } / (l.size - 1) else 0.0
        return Kennzahlen((exp(mittel) - 1.0) * 100.0, sqrt(varianz) * 100.0, b.erstes, b.letztes, b.jahre.size)
    }

    // Positions in the basis from which n years follow without a gap
    fun starts(b: Basis, n: Int): IntArray {
        if (n < 1) return IntArray(0)
        val aus = ArrayList<Int>()
        for (i in 0..b.jahre.size - n) if (b.jahre[i + n - 1] - b.jahre[i] == n - 1) aus += i
        return aus.toIntArray()
    }

    // A period with return per year in percent; von and bis inclusive
    class Zeitraum(val von: Int, val bis: Int, val rendite: Double)

    // Worst and best period of n years without a gap and the number of such periods (overlapping)
    class Bandbreite(val jahre: Int, val schlecht: Zeitraum, val best: Zeitraum, val faelle: Int)

    fun outcomeRange(b: Basis, n: Int): Bandbreite? {
        val s = starts(b, n)
        if (s.isEmpty()) return null
        fun periodFor(i: Int): Zeitraum {
            var w = 1.0
            for (k in i until i + n) w *= 1.0 + b.renditen[k]
            return Zeitraum(b.jahre[i], b.jahre[i + n - 1], (w.pow(1.0 / n) - 1.0) * 100.0)
        }
        val alle = s.map { periodFor(it) }
        return Bandbreite(n, alle.minByOrNull { it.rendite }!!, alle.maxByOrNull { it.rendite }!!, alle.size)
    }

    // Nominal return in percent which, with inflation, gives the same real return
    fun nominalPercent(realPct: Double, inflationPct: Double): Double = ((1.0 + realPct / 100.0) * (1.0 + inflationPct / 100.0) - 1.0) * 100.0

    private fun percentileOf(sortiert: DoubleArray, q: Double): Double {
        if (sortiert.isEmpty()) return 0.0
        val pos = q * (sortiert.size - 1)
        val i = floor(pos).toInt().coerceIn(0, sortiert.size - 1)
        val j = min(i + 1, sortiert.size - 1)
        return sortiert[i] + (sortiert[j] - sortiert[i]) * (pos - i)
    }

    // Monthly growth in the year with the real return r
    private fun monthOf(r: Double): Double = (1.0 + r).pow(1.0 / 12.0)

    // Wealth accumulation over all historical sequences: one path per start year. The instalment flows in at the end of the month and
    // rises yearly by raisePct; with inflationPct it loses purchasing power as in PortfolioTools.project. All values real.
    // erreicht: paths that have at least the target at the end. schlecht and best: start year and final value.
    class Aufbau(
        val projektion: PortfolioTools.Projection, val faelle: Int, val erreicht: Int,
        val ersterStart: Int, val letzterStart: Int,
        val schlechtStart: Int, val schlechtEnde: Double, val bestStart: Int, val bestEnde: Double,
    )

    fun buildUpPhase(
        b: Basis, start: Double, monthly: Double, years: Int, raisePct: Double = 0.0, inflationPct: Double = 0.0, target: Double = 0.0,
    ): Aufbau? {
        val y = years.coerceIn(1, 60)
        val s = starts(b, y)
        if (s.size < MIN_FAELLE) return null
        val inflation = ln(1.0 + inflationPct / 100.0) / 12.0
        val n = s.size
        val jeJahr = Array(y + 1) { DoubleArray(n) }
        val zeitZumZiel = ArrayList<Double>(n)
        for (p in 0 until n) {
            var v = max(0.0, start)
            var rate = max(0.0, monthly)
            jeJahr[0][p] = v
            var treffer = if (target > 0 && v >= target) 0.0 else Double.NaN
            for (k in 0 until y) {
                val g = monthOf(b.renditen[s[p] + k])
                for (i in 1..12) {
                    val m = k * 12 + i
                    v = v * g + rate * exp(-inflation * m)
                    if (treffer.isNaN() && target > 0 && v >= target) treffer = m / 12.0
                }
                jeJahr[k + 1][p] = v
                rate *= 1.0 + raisePct / 100.0
            }
            if (!treffer.isNaN()) zeitZumZiel += treffer
        }
        val eingezahlt = DoubleArray(y + 1)
        run {
            var summe = max(0.0, start)
            var rate = max(0.0, monthly)
            eingezahlt[0] = summe
            for (m in 1..y * 12) {
                summe += rate * exp(-inflation * m)
                if (m % 12 == 0) { eingezahlt[m / 12] = summe; rate *= 1.0 + raisePct / 100.0 }
            }
        }
        val p10 = DoubleArray(y + 1); val p25 = DoubleArray(y + 1); val p50 = DoubleArray(y + 1)
        val p75 = DoubleArray(y + 1); val p90 = DoubleArray(y + 1)
        for (k in 0..y) {
            val sortiert = jeJahr[k].sortedArray()
            p10[k] = percentileOf(sortiert, 0.10); p25[k] = percentileOf(sortiert, 0.25); p50[k] = percentileOf(sortiert, 0.50)
            p75[k] = percentileOf(sortiert, 0.75); p90[k] = percentileOf(sortiert, 0.90)
        }
        val ende = jeJahr[y]
        val erreicht = if (target > 0) ende.count { it >= target } else 0
        val noetig = (n + 1) / 2
        val haelfte = if (target > 0 && zeitZumZiel.size >= noetig) zeitZumZiel.sorted()[noetig - 1] else null
        val schlecht = ende.indices.minByOrNull { ende[it] }!!
        val best = ende.indices.maxByOrNull { ende[it] }!!
        return Aufbau(
            PortfolioTools.Projection(y, p10, p25, p50, p75, p90, eingezahlt, if (target > 0) erreicht.toDouble() / n else 0.0, haelfte),
            n, erreicht, b.jahre[s.first()], b.jahre[s.last()],
            b.jahre[s[schlecht]], ende[schlecht], b.jahre[s[best]], ende[best],
        )
    }

    // Withdrawal plan over all historical sequences: monthly is withdrawn at the start of each month (with indexed the withdrawal keeps
    // its purchasing power, otherwise it loses it with inflationPct as in PortfolioTools.withdrawal), the rest grows with the real
    // return of the year. reicht: paths in which the money lasts to the end. schlecht: start year with the earliest
    // end (if several have no end, the one with the smallest remainder) and after how many years nothing was left there.
    class Entnahme(
        val plan: PortfolioTools.Withdrawal, val faelle: Int, val reicht: Int,
        val ersterStart: Int, val letzterStart: Int,
        val schlechtStart: Int, val schlechtLeerNach: Double?, val schlechtEnde: Double,
    )

    fun withdrawalPhase(b: Basis, start: Double, monthly: Double, years: Int, inflationPct: Double, indexed: Boolean): Entnahme? {
        val y = years.coerceIn(1, 60)
        val s = starts(b, y)
        if (s.size < MIN_FAELLE) return null
        val monate = y * 12
        val n = s.size
        val inflation = ln(1.0 + inflationPct / 100.0) / 12.0
        // Purchasing power of the withdrawal in month m (0 = first): with adjustment it jumps back to the initial value every year
        val raten = DoubleArray(monate) { m -> exp(-inflation * m) * (if (indexed) exp(inflation * 12.0 * (m / 12)) else 1.0) }
        val wachstum = Array(n) { p -> DoubleArray(y) { k -> monthOf(b.renditen[s[p] + k]) } }

        fun shareOf(w: Double): Double {
            var ok = 0
            for (p in 0 until n) {
                var v = start
                var lebt = true
                for (m in 0 until monate) {
                    v -= w * raten[m]
                    if (v <= 0.0) { lebt = false; break }
                    v *= wachstum[p][m / 12]
                }
                if (lebt) ok++
            }
            return ok.toDouble() / n
        }

        val jeJahr = Array(y + 1) { DoubleArray(n) }
        val leerNach = DoubleArray(n) { Double.NaN }
        for (p in 0 until n) {
            var v = start
            jeJahr[0][p] = v
            for (m in 0 until monate) {
                if (leerNach[p].isNaN()) {
                    v -= monthly * raten[m]
                    if (v <= 0.0) { v = 0.0; leerNach[p] = m / 12.0 } else v *= wachstum[p][m / 12]
                }
                if ((m + 1) % 12 == 0) jeJahr[(m + 1) / 12][p] = v
            }
        }
        val p10 = DoubleArray(y + 1); val p50 = DoubleArray(y + 1); val p90 = DoubleArray(y + 1)
        for (k in 0..y) {
            val sortiert = jeJahr[k].sortedArray()
            p10[k] = percentileOf(sortiert, 0.10); p50[k] = percentileOf(sortiert, 0.50); p90[k] = percentileOf(sortiert, 0.90)
        }
        val leer = leerNach.filter { !it.isNaN() }
        val reicht = n - leer.size
        val noetig = (n + 1) / 2
        val mitte = if (leer.size >= noetig) leer.sorted()[noetig - 1] else null
        var lo = 0.0
        var hi = max(1.0, start)
        var schritte = 0
        while (start > 0 && hi - lo > 0.5 && schritte++ < 40) {
            val mid = (lo + hi) / 2
            if (shareOf(mid) >= 0.9) lo = mid else hi = mid
        }
        val ende = jeJahr[y]
        val schlecht = (0 until n).minWithOrNull(compareBy<Int> { if (leerNach[it].isNaN()) Double.MAX_VALUE else leerNach[it] }.thenBy { ende[it] })!!
        return Entnahme(
            PortfolioTools.Withdrawal(y, p10, p50, p90, reicht.toDouble() / n, mitte, if (start > 0) lo else 0.0),
            n, reicht, b.jahre[s.first()], b.jahre[s.last()],
            b.jahre[s[schlecht]], leerNach[schlecht].takeIf { !it.isNaN() }, ende[schlecht],
        )
    }
}
