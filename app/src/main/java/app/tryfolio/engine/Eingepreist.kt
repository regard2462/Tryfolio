package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ln

// „Im Preis?“ (5.92): whether an early signal or a dated event is already reflected in the price.
//
// Early signals: from history it is estimated how strongly the market reacted to the signal before (x the
// signal, e.g. the deviation of oil stocks from the five-year average, y the market's response, e.g. the spread of the
// futures curve). Linear regression, optionally with a separate intercept per calendar month, so that
// seasonal patterns (heating season, summer gasoline) do not count as a signal. Outliers in x and y are clipped before the
// estimate (e.g. the negative oil price in April 2020 or the initial claims in the first lockdown). Today: what response would be usual for
// this signal, which one does the market show? The residual is ranked against all earlier residuals.
// If the relationship is too weak or has the wrong direction, there is no assessment.
//
// Dated signals (insider purchase, upgrade, purchase by a member of Congress): how far has the price run since the signal against
// the home index, compared with what such signals brought on average for this security before.
object Eingepreist {

    // ------------------------------------------------------------ Estimation

    data class Punkt(val tag: Long, val x: Double, val y: Double)

    enum class Staerke { KEINE, SCHWACH, MITTEL, DEUTLICH }

    // Coefficient of determination from which a relationship counts as weak, medium or clear; below it no assessment.
    const val R2_SCHWACH = 0.10
    const val R2_MITTEL = 0.25
    const val R2_DEUTLICH = 0.45

    // Minimum number of common weeks for an estimate (about two years).
    const val MIN_PUNKTE = 100

    // steigung: change of y per unit of x. achse: intercept per month (1 to 12, without season only 0).
    // r2: share of the variation of y (after removing the monthly patterns) that x explains. reste: residuals ascending.
    data class Schaetzung(
        val steigung: Double,
        val achse: Map<Int, Double>,
        val r2: Double,
        val n: Int,
        val von: Long,
        val bis: Long,
        val reste: DoubleArray,
        val staerke: Staerke,
        val saison: Boolean,
        // Range of x to which values were clipped
        val xMin: Double = Double.NEGATIVE_INFINITY,
        val xMax: Double = Double.POSITIVE_INFINITY,
    ) {
        fun expectedOnes(x: Double, monat: Int): Double =
            (achse[if (saison) monat else 0] ?: achse.values.average()) + steigung * x.coerceIn(xMin, xMax)
    }

    fun strengthOf(r2: Double, steigung: Double, vorzeichen: Int): Staerke = when {
        vorzeichen != 0 && steigung * vorzeichen <= 0 -> Staerke.KEINE
        r2 < R2_SCHWACH -> Staerke.KEINE
        r2 < R2_MITTEL -> Staerke.SCHWACH
        r2 < R2_DEUTLICH -> Staerke.MITTEL
        else -> Staerke.DEUTLICH
    }

    private fun monthOf(tag: Long): Int = LocalDate.ofEpochDay(tag).monthValue

    // Value at position p (0 to 1) of an ascending sorted list.
    internal fun quantileOfSorted(sortiert: DoubleArray, p: Double): Double {
        if (sortiert.isEmpty()) return Double.NaN
        val i = (p * (sortiert.size - 1)).coerceIn(0.0, (sortiert.size - 1).toDouble())
        val lo = i.toInt()
        val hi = minOf(lo + 1, sortiert.size - 1)
        return sortiert[lo] + (sortiert[hi] - sortiert[lo]) * (i - lo)
    }

    // Limits for clipping: the narrower of 1st to 99th percentile and quartiles plus three times the interquartile range.
    // The percentiles alone are not enough if an exceptional year accounts for more than one percent of the weeks.
    internal fun boundsOf(sortiert: DoubleArray): Pair<Double, Double> {
        val q1 = quantileOfSorted(sortiert, 0.25)
        val q3 = quantileOfSorted(sortiert, 0.75)
        val iqr = q3 - q1
        return maxOf(quantileOfSorted(sortiert, 0.01), q1 - 3 * iqr) to minOf(quantileOfSorted(sortiert, 0.99), q3 + 3 * iqr)
    }

    // Linear regression of y on x, with saison a separate intercept per month (common slope). vorzeichen:
    // expected direction of the relationship (+1, -1 or 0 for either); the wrong direction counts as no relationship.
    fun estimateFromPoints(punkte: List<Punkt>, saison: Boolean, vorzeichen: Int, minPunkte: Int = MIN_PUNKTE): Schaetzung? {
        val p = punkte.filter { it.x.isFinite() && it.y.isFinite() }.sortedBy { it.tag }
        if (p.size < minPunkte) return null
        val ys = p.map { it.y }.sorted().toDoubleArray()
        val (lo, hi) = boundsOf(ys)
        val y = DoubleArray(p.size) { p[it].y.coerceIn(lo, hi) }
        val xs = p.map { it.x }.sorted().toDoubleArray()
        val (xLo, xHi) = boundsOf(xs)
        val x = DoubleArray(p.size) { p[it].x.coerceIn(xLo, xHi) }
        val gruppe = IntArray(p.size) { if (saison) monthOf(p[it].tag) else 0 }
        val mx = HashMap<Int, Double>()
        val my = HashMap<Int, Double>()
        val zahl = HashMap<Int, Int>()
        for (i in p.indices) {
            val g = gruppe[i]
            mx[g] = (mx[g] ?: 0.0) + x[i]
            my[g] = (my[g] ?: 0.0) + y[i]
            zahl[g] = (zahl[g] ?: 0) + 1
        }
        for (g in zahl.keys) { mx[g] = mx[g]!! / zahl[g]!!; my[g] = my[g]!! / zahl[g]!! }
        var sxy = 0.0
        var sxx = 0.0
        var syy = 0.0
        for (i in p.indices) {
            val dx = x[i] - mx[gruppe[i]]!!
            val dy = y[i] - my[gruppe[i]]!!
            sxy += dx * dy; sxx += dx * dx; syy += dy * dy
        }
        if (sxx <= 0 || syy <= 0) return null
        val b = sxy / sxx
        val achse = zahl.keys.associateWith { my[it]!! - b * mx[it]!! }
        val reste = DoubleArray(p.size) { y[it] - (achse[gruppe[it]]!! + b * x[it]) }
        val r2 = (1 - reste.sumOf { it * it } / syy).coerceIn(0.0, 1.0)
        reste.sort()
        return Schaetzung(b, achse, r2, p.size, p.first().tag, p.last().tag, reste, strengthOf(r2, b, vorzeichen), saison, xLo, xHi)
    }

    // ------------------------------------------------------------ Assessment today

    // How the market stands compared with the signal: matching, higher or lower than usual; UNKLAR without a relationship.
    enum class Urteil { PASST, HOEHER, TIEFER, UNKLAR }

    // perzentil: share of earlier residuals below today's (0 to 100).
    data class Einordnung(
        val x: Double,
        val y: Double,
        val erwartet: Double,
        val rest: Double,
        val perzentil: Double,
        val urteil: Urteil,
        // null without a reliable assessment
        val ampel: Fruehwarnung.Ampel?,
        val schaetzung: Schaetzung,
        val tag: Long,
    )

    // Limits for the verdict: between the 20th and 80th percentile it matches, outside 5 to 95 it is unusual (red).
    fun classify(s: Schaetzung, x: Double, y: Double, tag: Long): Einordnung {
        val erwartet = s.expectedOnes(x, monthOf(tag))
        val rest = y - erwartet
        val unter = s.reste.count { it < rest }
        val gleich = s.reste.count { it == rest }
        val perzentil = 100.0 * (unter + gleich / 2.0) / s.reste.size
        val urteil = when {
            s.staerke == Staerke.KEINE -> Urteil.UNKLAR
            perzentil < 20 -> Urteil.TIEFER
            perzentil > 80 -> Urteil.HOEHER
            else -> Urteil.PASST
        }
        val ampel = when {
            urteil == Urteil.UNKLAR -> null
            perzentil < 5 || perzentil > 95 -> Fruehwarnung.Ampel.ROT
            urteil == Urteil.PASST -> Fruehwarnung.Ampel.GRUEN
            else -> Fruehwarnung.Ampel.GELB
        }
        return Einordnung(x, y, erwartet, rest, perzentil, urteil, ampel, s, tag)
    }

    // Tendency: in which direction the market would have to move so that it matches the signal again. +1 rather long,
    // -1 rather short, 0 no clear direction. If the market is higher than usual, it is rather too expensive (short).
    // umgekehrt: for rates a yield that is too high means rising bond prices, so long for bonds.
    fun tendencyOf(e: Einordnung, umgekehrt: Boolean = false): Int {
        val r = when (e.urteil) {
            Urteil.HOEHER -> -1
            Urteil.TIEFER -> 1
            else -> 0
        }
        return if (umgekehrt) -r else r
    }

    // ------------------------------------------------------------ Series for the estimation

    // Index of the last point on day t or before, at most toleranz days earlier; -1 if none.
    private fun untilFor(reihe: List<Pair<Long, Double>>, t: Long, toleranz: Int): Int {
        var lo = 0
        var hi = reihe.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (reihe[m].first <= t) lo = m + 1 else hi = m
        }
        val i = lo - 1
        return if (i >= 0 && t - reihe[i].first <= toleranz) i else -1
    }

    // Value on day t or up to toleranz days before.
    fun am(reihe: List<Pair<Long, Double>>, t: Long, toleranz: Int = 6): Double? = untilFor(reihe, t, toleranz).takeIf { it >= 0 }?.let { reihe[it].second }

    // Points from two series: for each x day the y value on the same day or up to toleranz days before.
    fun pairSeries(x: List<Pair<Long, Double>>, y: List<Pair<Long, Double>>, toleranz: Int = 6): List<Punkt> {
        val ys = y.sortedBy { it.first }
        return x.mapNotNull { (t, a) -> am(ys, t, toleranz)?.let { Punkt(t, a, it) } }
    }

    // Deviation of each state from the average of the same season of the five previous years, exactly like Fruehindikatoren.lager
    // (per previous year the nearest point at most toleranz days away, at least three years). punkte: in points,
    // otherwise in percent.
    // nachWoche: per previous year the state of the same calendar week (Fruehindikatoren.weeklyBand), like the signal of the EIA stocks.
    fun deviationsFromAverage(reihe: List<Pair<Long, Double>>, punkte: Boolean = false, jahre: Int = 5, toleranz: Int = 4, nachWoche: Boolean = false): List<Pair<Long, Double>> {
        val r = reihe.filter { it.second.isFinite() }.sortedBy { it.first }
        if (nachWoche) {
            val je = Fruehindikatoren.valuesPerWeek(r)
            return r.mapNotNull { (t, v) ->
                val w = Fruehindikatoren.weekOf(t)
                val werte = (1..jahre).mapNotNull { j -> je[Fruehindikatoren.previousYearWeek(w, j)] }
                if (werte.size < 3) return@mapNotNull null
                val s = werte.average()
                if (punkte) t to v - s else if (s > 0) t to (v / s - 1) * 100 else null
            }
        }
        val tage = LongArray(r.size) { r[it].first }
        fun nextOne(ziel: Long): Double? {
            var i = java.util.Arrays.binarySearch(tage, ziel)
            if (i < 0) i = -i - 1
            var best = -1
            // At equal distance the earlier point, like minByOrNull in Fruehindikatoren.band
            for (k in intArrayOf(i - 1, i)) {
                if (k < 0 || k >= tage.size || abs(tage[k] - ziel) > toleranz) continue
                if (best < 0 || abs(tage[k] - ziel) < abs(tage[best] - ziel)) best = k
            }
            return if (best >= 0) r[best].second else null
        }
        return r.mapNotNull { (t, v) ->
            val d = LocalDate.ofEpochDay(t)
            val werte = (1..jahre).mapNotNull { j -> nextOne(d.minusYears(j.toLong()).toEpochDay()) }
            if (werte.size < 3) return@mapNotNull null
            val s = werte.average()
            if (punkte) t to v - s else if (s > 0) t to (v / s - 1) * 100 else null
        }
    }

    // State against the average of the last tage days in percent (e.g. the price against its annual average).
    fun versusAverage(reihe: List<Pair<Long, Double>>, tage: Int = 364, mindestens: Int = 30): List<Pair<Long, Double>> {
        val r = reihe.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        var anfang = 0
        var summe = 0.0
        val aus = ArrayList<Pair<Long, Double>>()
        for (i in r.indices) {
            summe += r[i].second
            while (r[anfang].first < r[i].first - tage) { summe -= r[anfang].second; anfang++ }
            val n = i - anfang + 1
            if (n >= mindestens && r[0].first <= r[i].first - tage + 14) aus += r[i].first to (r[i].second / (summe / n) - 1) * 100
        }
        return aus
    }

    // State minus the maximum of the last tage days (for yields in percentage points).
    fun belowHigh(reihe: List<Pair<Long, Double>>, tage: Int = 364): List<Pair<Long, Double>> {
        val r = reihe.filter { it.second.isFinite() }.sortedBy { it.first }
        val fenster = java.util.ArrayDeque<Int>()
        val aus = ArrayList<Pair<Long, Double>>()
        for (i in r.indices) {
            while (fenster.isNotEmpty() && r[fenster.peekLast()].second <= r[i].second) fenster.pollLast()
            fenster.addLast(i)
            while (r[fenster.peekFirst()].first < r[i].first - tage) fenster.pollFirst()
            if (r[0].first <= r[i].first - tage + 14) aus += r[i].first to r[i].second - r[fenster.peekFirst()].second
        }
        return aus
    }

    // Performance of a against b over tage days in percent, per point of a.
    fun relativeToMean(a: List<Pair<Long, Double>>, b: List<Pair<Long, Double>>, tage: Int, toleranz: Int = 7): List<Pair<Long, Double>> {
        val ra = a.filter { it.second > 0 }.sortedBy { it.first }
        val rb = b.filter { it.second > 0 }.sortedBy { it.first }
        return ra.mapNotNull { (t, v) ->
            val a0 = am(ra, t - tage, toleranz) ?: return@mapNotNull null
            val b1 = am(rb, t, toleranz) ?: return@mapNotNull null
            val b0 = am(rb, t - tage, toleranz) ?: return@mapNotNull null
            t to ((v / a0) / (b1 / b0) - 1) * 100
        }
    }

    // Monthly series against the same month of the previous year in percent, per month with a previous-year value (like
    // Ersatzquellen.jahresvergleich).
    fun monthlyYearOnYear(reihe: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        val r = reihe.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        val je = r.associate { java.time.YearMonth.from(LocalDate.ofEpochDay(it.first)) to it.second }
        return r.mapNotNull { (t, v) ->
            je[java.time.YearMonth.from(LocalDate.ofEpochDay(t)).minusYears(1)]?.let { t to (v / it - 1) * 100 }
        }
    }

    // Initial claims like Fruehindikatoren.erstantraege for every week: four-week average against its low of the last
    // 52 weeks in percent.
    fun increases(reihe: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        val r = reihe.filter { it.second > 0 }.sortedBy { it.first }
        if (r.size < 56) return emptyList()
        val schnitte = (3 until r.size).map { i -> r[i].first to (i - 3..i).sumOf { r[it].second } / 4 }
        return (51 until schnitte.size).map { i ->
            val tief = (i - 51..i).minOf { schnitte[it].second }
            schnitte[i].first to (schnitte[i].second / tief - 1) * 100
        }
    }

    // Air passengers like Fruehindikatoren.fluggaeste for every seventh day backwards from the last: sum of 28 days
    // against the same weekdays a year earlier in percent.
    fun yearOverYearChanges(tage: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        val k = tage.filter { it.second > 0 }.associate { it.first to it.second }
        val letzter = k.keys.maxOrNull() ?: return emptyList()
        val erster = k.keys.min()
        val aus = ArrayList<Pair<Long, Double>>()
        var t = letzter
        while (t - 364 - 27 >= erster) {
            val paare = (0 until 28).mapNotNull { i -> k[t - i]?.let { a -> k[t - i - 364]?.let { b -> a to b } } }
            if (paare.size >= 25) aus += t to (paare.sumOf { it.first } / paare.sumOf { it.second } - 1) * 100
            t -= 7
        }
        return aus.reversed()
    }

    // ------------------------------------------------------------ Futures curve

    // Spread between the nearest and a later contract annualized in percent (log): positive means the
    // near contract is more expensive (backwardation, typical with low stocks), negative means contango.
    fun spreadOf(nah: Double, fern: Double, monate: Int): Double? =
        if (nah > 0 && fern > 0 && monate > 0) ln(nah / fern) * 1200.0 / monate else null

    // Month code letters of the futures exchanges, January to December.
    private const val MONATE = "FGHJKMNQUVXZ"

    // A contract with delivery month and ticker at Yahoo, e.g. CLZ26.NYM.
    data class Kontrakt(val jahr: Int, val monat: Int, val symbol: String) {
        val nummer: Int get() = jahr * 12 + monat - 1
    }

    // Candidates from the current month on; the expired ones drop out later because Yahoo has no fresh prices.
    fun futuresContracts(wurzel: String, boerse: String, jahr: Int, monat: Int, anzahl: Int = 7): List<Kontrakt> = (0 until anzahl).map { i ->
        val m0 = monat - 1 + i
        val j = jahr + m0 / 12
        val m = m0 % 12 + 1
        Kontrakt(j, m, wurzel + MONATE[m - 1] + (j % 100).toString().padStart(2, '0') + "." + boerse)
    }

    // The four nearest tradable contracts with their last closing price. A contract only counts if its
    // last price is at most four days behind the most recent of all candidates (otherwise it has expired).
    fun curveFor(kandidaten: List<Kontrakt>, kerzen: Map<String, List<Candle>>, anzahl: Int = 4): List<Pair<Kontrakt, Double>> {
        val letzte = kandidaten.mapNotNull { k -> kerzen[k.symbol]?.lastOrNull { it.close.isFinite() && it.close > 0 }?.let { k to it } }
        val neueste = letzte.maxOfOrNull { it.second.t } ?: return emptyList()
        return letzte.filter { neueste - it.second.t <= 4 * 86_400_000L }.sortedBy { it.first.nummer }.take(anzahl).map { it.first to it.second.close }
    }

    // Spread of today's curve from the first to the last contract; null with fewer than four contracts.
    fun curveSpread(k: List<Pair<Kontrakt, Double>>): Double? {
        if (k.size < 4) return null
        return spreadOf(k.first().second, k.last().second, k.last().first.nummer - k.first().first.nummer)
    }

    // Spreads from an EIA table (day, contracts 1 to 4): contract 1 against 4, three months apart.
    fun spreadSeries(tabelle: List<Pair<Long, DoubleArray>>): List<Pair<Long, Double>> =
        tabelle.mapNotNull { (t, k) -> if (k.size < 4) null else spreadOf(k[0], k[3], 3)?.let { t to it } }

    // ------------------------------------------------------------ Dated signals

    enum class Lauf { GROSSTEIL, TEIL, WENIG, GEGEN, OHNE_VORSPRUNG }

    // mehr: return against the index since the signal (fraction, 0,18 = 18 % better). schnitt: what such signals brought on
    // average for this security before in the signal's direction (fraction), n number of cases; null without enough cases.
    data class Gelaufen(val mehr: Double, val tage: Int, val schnitt: Double?, val n: Int, val lauf: Lauf, val ampel: Fruehwarnung.Ampel?, val richtung: Int)

    // Minimum number of earlier cases for an own comparison value.
    const val MIN_FAELLE = 5

    // Benchmark without own comparison cases: this much lead counts as „Grossteil eingepreist“ (fraction).
    const val RICHTWERT = 0.10

    private fun dayFrom(ms: Long) = Math.floorDiv(ms, 86_400_000L)

    // Index of the first candle on the day of ms or after; -1 if none.
    private fun fromDay(k: List<Candle>, ms: Long): Int {
        val d = dayFrom(ms)
        var lo = 0
        var hi = k.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (dayFrom(k[m].t) < d) lo = m + 1 else hi = m
        }
        return if (lo < k.size) lo else -1
    }

    // Index of the last candle on the day of ms or before; -1 if none.
    private fun untilDayOf(k: List<Candle>, ms: Long): Int {
        val d = dayFrom(ms)
        var lo = 0
        var hi = k.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (dayFrom(k[m].t) <= d) lo = m + 1 else hi = m
        }
        return lo - 1
    }

    // Return against the index from the close on the signal day (or the next trading day) to the last price; without an index
    // the simple return. Plus the number of trading days.
    fun seit(kurse: List<Candle>, index: List<Candle>?, zeit: Long): Pair<Double, Int>? {
        val i = fromDay(kurse, zeit)
        if (i < 0) return null
        val j = kurse.size - 1
        val a = kurse[i].close
        val b = kurse[j].close
        if (!(a > 0) || !(b > 0)) return null
        if (index.isNullOrEmpty()) return (b / a - 1) to (j - i)
        val ia = untilDayOf(index, kurse[i].t)
        val ib = untilDayOf(index, kurse[j].t)
        if (ia < 0 || ib < 0 || ib < ia) return null
        val x = index[ia].close
        val y = index[ib].close
        if (!(x > 0) || !(y > 0)) return null
        return ((b / a) / (y / x) - 1) to (j - i)
    }

    // What earlier signals for this security brought after tage trading days against the index (one value per signal, only
    // elapsed ones). Signals on the same day count once.
    fun previousMoves(kurse: List<Candle>, index: List<Candle>?, zeiten: List<Long>, tage: Int = 126): List<Double> =
        zeiten.distinctBy { dayFrom(it) }.mapNotNull { Analystenbilanz.excessReturnOver(kurse, index, it, tage) }

    // Assessment of a dated signal. richtung +1 for purchase and upgrade, -1 for downgrade and sale.
    // frueher: returns against the index after earlier signals of the same kind (without direction). richtwert applies if there
    // are fewer than MIN_FAELLE earlier cases.
    fun priorRun(kurse: List<Candle>, index: List<Candle>?, zeit: Long, richtung: Int, frueher: List<Double> = emptyList(), richtwert: Double = RICHTWERT): Gelaufen? {
        val (mehr, tage) = seit(kurse, index, zeit) ?: return null
        val r = if (richtung < 0) -1 else 1
        val m = mehr * r
        val schnitt = frueher.takeIf { it.size >= MIN_FAELLE }?.map { it * r }?.average()
        val lauf = when {
            m <= -0.03 -> Lauf.GEGEN
            schnitt != null && schnitt <= 0.005 -> Lauf.OHNE_VORSPRUNG
            else -> {
                val ziel = schnitt ?: richtwert
                when {
                    m >= 0.8 * ziel -> Lauf.GROSSTEIL
                    m >= 0.3 * ziel -> Lauf.TEIL
                    else -> Lauf.WENIG
                }
            }
        }
        val ampel = when (lauf) {
            Lauf.GROSSTEIL -> Fruehwarnung.Ampel.GRUEN
            Lauf.TEIL, Lauf.WENIG -> Fruehwarnung.Ampel.GELB
            Lauf.GEGEN -> Fruehwarnung.Ampel.ROT
            Lauf.OHNE_VORSPRUNG -> null
        }
        return Gelaufen(mehr, tage, schnitt, frueher.size, lauf, ampel, r)
    }

    // Tendency for dated signals: direction of the signal as long as only a part has run.
    fun tendencyOf(g: Gelaufen): Int = when (g.lauf) {
        Lauf.TEIL, Lauf.WENIG -> g.richtung
        else -> 0
    }
}
