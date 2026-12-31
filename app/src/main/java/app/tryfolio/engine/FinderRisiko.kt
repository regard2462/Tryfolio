package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.data.Candle
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.sqrt

// Crises, volatility and diversification in the review of the stock finder (0.80): the same reference dates and the same selection
// as the monthly rebalancing (FinderRueckblickMessung.monate), top 20 after costs against MSCI World and S&P 500.
// All series are prices without dividends. The summary (metrics only) is in the "risiko" block of
// assets/indikatoren/finder_rueckblick.json; older files without the block remain readable.
object FinderRisiko {

    // a slump counts from this decline of the S&P 500 from the high.
    const val KRISE = 0.15

    // minimum number of months for volatility and direction.
    const val MIN_MONATE = 12

    // minimum number of securities with a known industry for a reference date to count for diversification.
    const val MIN_BRANCHE = 5

    // ------------------------------------------------------------ Data classes

    // result of a series in a slump: loss from its own high to its own low in the time window (share, positive),
    // months from the low to the old level (null: not reached by the end of the data).
    @Serializable
    data class Phase(val verlust: Double = 0.0, val erholung: Int? = null)

    // a slump of the S&P 500: day of the high and the low (daily prices), plus per series the result in this window.
    // msci and spx are not in the file: the app computes them from the price series of the indices (withIndexSeries); null as long as
    // the series are missing.
    @Serializable
    data class Krise(
        val hoch: String = "", val tief: String = "",
        val top20: Phase = Phase(), @Transient val msci: Phase? = null, @Transient val spx: Phase? = null,
    )

    // mean monthly return in months in which the S&P 500 fell (ab) and in which it rose (auf).
    @Serializable
    data class Mittel(val ab: Double = 0.0, val auf: Double = 0.0)

    @Serializable
    data class Richtung(
        val monateAb: Int = 0, val monateAuf: Int = 0,
        val top20: Mittel = Mittel(), val msci: Mittel = Mittel(), val spx: Mittel = Mittel(),
    ) {
        // how much of the mean minus of the S&P 500 in falling months a series took along (1.0 = the same amount)
        fun downCaptureRatio(g: Mittel): Double? = if (spx.ab < 0) g.ab / spx.ab else null

        // how much of the mean plus in rising months (1.0 = the same amount)
        fun upCaptureRatio(g: Mittel): Double? = if (spx.auf > 0) g.auf / spx.auf else null
    }

    // volatility per year (standard deviation of monthly returns times square root of 12), largest drawdown over the whole
    // period (share, positive), worst twelve months (return, mostly negative) and return per year.
    @Serializable
    data class Kennzahl(val schwankung: Double = 0.0, val rueckgang: Double = 0.0, val schlecht12: Double = 0.0, val rendite: Double = 0.0) {
        // return per year per unit of volatility (without interest)
        val jeSchwankung: Double get() = if (schwankung > 1e-12) rendite / schwankung else 0.0
    }

    @Serializable
    data class Schwankung(val monate: Int = 0, val top20: Kennzahl = Kennzahl(), val msci: Kennzahl = Kennzahl(), val spx: Kennzahl = Kennzahl())

    // industries among the top 20 (average of the reference dates) and in the S&P 500 per member list (all assessed securities,
    // equally weighted because market values are missing). anteil: share of the largest industry on average, anteilMax in the extreme case.
    // vorn: industry that had the largest share on most reference dates, vornAnteil: share of these dates.
    // austausch: mean share of new securities per month. bekannt: share of the top-20 securities with a known industry.
    @Serializable
    data class Streuung(
        val stichtage: Int = 0,
        val branchen: Double = 0.0, val anteil: Double = 0.0, val anteilMax: Double = 0.0, val vorn: String = "", val vornAnteil: Double = 0.0,
        val spxBranchen: Double = 0.0, val spxAnteil: Double = 0.0, val spxAnteilMax: Double = 0.0, val spxVorn: String = "",
        val austausch: Double = 0.0, val bekannt: Double = 0.0,
    )

    @Serializable
    data class Block(
        val krisen: List<Krise> = emptyList(),
        val richtung: Richtung? = null,
        val schwankung: Schwankung? = null,
        val streuung: Streuung? = null,
    ) {
        val leer: Boolean get() = krisen.isEmpty() && richtung == null && schwankung == null && streuung == null
    }

    // ------------------------------------------------------------ Series

    // level at the end of each month from the return per month: index 0 is the first reference date (1.0), n the number of months.
    fun cumulativeLevels(r: List<Double>): DoubleArray {
        val l = DoubleArray(r.size + 1)
        l[0] = 1.0
        for (i in r.indices) l[i + 1] = l[i] * (1.0 + r[i])
        return l
    }

    // days for the levels: the reference dates, at the end the month end after the last one.
    fun daysOf(m: List<FinderRueckblickMessung.Monat>): LongArray {
        val t = LongArray(m.size + 1)
        for (i in m.indices) t[i] = m[i].tag
        val letzter = LocalDate.ofEpochDay(m.last().tag).plusMonths(1)
        t[m.size] = letzter.withDayOfMonth(letzter.lengthOfMonth()).toEpochDay()
        return t
    }

    // ------------------------------------------------------------ Crises

    // a slump in a series of (day, level): day of the high, of the low and of the return to the old level (null: never).
    data class Fenster(val hoch: Long, val tief: Long, val erholt: Long?)

    // slumps from the high by at least schwelle. A slump lasts until the old level is reached again; an
    // intermediate high below it does not end it. The low is the lowest level in this time.
    fun marketDrawdowns(reihe: List<Pair<Long, Double>>, schwelle: Double = KRISE): List<Fenster> {
        if (reihe.size < 2) return emptyList()
        val aus = ArrayList<Fenster>()
        var hoch = 0
        var tief = 0
        var offen = false
        for (i in 1 until reihe.size) {
            val v = reihe[i].second
            if (!offen) {
                if (v >= reihe[hoch].second) hoch = i
                else if (1.0 - v / reihe[hoch].second >= schwelle) { offen = true; tief = i }
            } else {
                if (v < reihe[tief].second) tief = i
                if (v >= reihe[hoch].second) {
                    aus += Fenster(reihe[hoch].first, reihe[tief].first, reihe[i].first)
                    offen = false
                    hoch = i
                }
            }
        }
        if (offen) aus += Fenster(reihe[hoch].first, reihe[tief].first, null)
        return aus
    }

    // largest drawdown of a series within the levels a to b: loss from high to low, then months until the
    // level of the high is reached again (null: not within the period).
    fun phase(l: DoubleArray, a: Int, b: Int): Phase {
        var hoch = a
        var verlust = 0.0
        var vonHoch = a
        var tief = a
        for (j in a..minOf(b, l.size - 1)) {
            if (l[j] > l[hoch]) hoch = j
            val dd = 1.0 - l[j] / l[hoch]
            if (dd > verlust) { verlust = dd; vonHoch = hoch; tief = j }
        }
        if (verlust <= 0.0) return Phase(0.0, 0)
        val zurueck = (tief + 1 until l.size).firstOrNull { l[it] >= l[vonHoch] }
        return Phase(verlust, zurueck?.let { it - tief })
    }

    // the slumps of the S&P 500 with the result of the three series in the same time window (month ends). taeglich: daily prices
    // of the S&P 500 to determine the slumps; without them the month ends serve. Slumps after the last month
    // of the measurement do not count.
    fun crisisPeriods(m: List<FinderRueckblickMessung.Monat>, taeglich: List<Pair<Long, Double>> = emptyList(), schwelle: Double = KRISE): List<Krise> {
        if (m.size < 2) return emptyList()
        val t = daysOf(m)
        val spx = cumulativeLevels(m.map { it.spx })
        val top = cumulativeLevels(m.map { it.netto })
        val msci = cumulativeLevels(m.map { it.msci })
        val reihe = taeglich.filter { it.first in t.first()..t.last() }.sortedBy { it.first }
            .takeIf { it.size >= 2 } ?: t.indices.map { t[it] to spx[it] }
        return marketDrawdowns(reihe, schwelle).map { f ->
            val a = t.indices.lastOrNull { t[it] <= f.hoch } ?: 0
            val b = (t.indices.firstOrNull { t[it] >= f.tief } ?: (t.size - 1)).coerceAtLeast(minOf(a + 1, t.size - 1))
            Krise(
                FinderRueckblick.dateOf(f.hoch), FinderRueckblick.dateOf(f.tief),
                phase(top, a, b), phase(msci, a, b), phase(spx, a, b),
            )
        }
    }

    // ------------------------------------------------------------ Direction

    private fun meanOrZero(x: List<Double>): Double = if (x.isEmpty()) 0.0 else x.sum() / x.size

    // mean monthly return in months with a falling and with a rising S&P 500 (months without change do not count).
    fun directionOf(m: List<FinderRueckblickMessung.Monat>): Richtung? {
        val ab = m.filter { it.spx < 0 }
        val auf = m.filter { it.spx > 0 }
        if (m.size < MIN_MONATE || ab.isEmpty() || auf.isEmpty()) return null
        fun meanOf(f: (FinderRueckblickMessung.Monat) -> Double) = Mittel(meanOrZero(ab.map(f)), meanOrZero(auf.map(f)))
        return Richtung(ab.size, auf.size, meanOf { it.netto }, meanOf { it.msci }, meanOf { it.spx })
    }

    // ------------------------------------------------------------ Volatility

    // sample standard deviation.
    fun dispersionValue(x: List<Double>): Double {
        if (x.size < 2) return 0.0
        val mw = x.average()
        return sqrt(x.sumOf { (it - mw).pow(2) } / (x.size - 1))
    }

    fun metricOf(r: List<Double>): Kennzahl {
        val l = cumulativeLevels(r)
        var hoch = 1.0
        var rueck = 0.0
        for (v in l) { hoch = maxOf(hoch, v); rueck = maxOf(rueck, 1.0 - v / hoch) }
        // worst twelve consecutive months
        val schlecht = if (r.size >= 12) (0..r.size - 12).minOf { l[it + 12] / l[it] - 1.0 } else 0.0
        val rendite = if (r.isEmpty()) 0.0 else l.last().pow(12.0 / r.size) - 1.0
        return Kennzahl(dispersionValue(r) * sqrt(12.0), rueck, schlecht, rendite)
    }

    fun fluctuationOf(m: List<FinderRueckblickMessung.Monat>): Schwankung? {
        if (m.size < MIN_MONATE) return null
        return Schwankung(m.size, metricOf(m.map { it.netto }), metricOf(m.map { it.msci }), metricOf(m.map { it.spx }))
    }

    // ------------------------------------------------------------ Diversification

    // industry known? Securities without a catalog entry carry empty or a question mark with the ticker.
    fun knownFor(branche: String): Boolean = branche.isNotBlank() && !branche.startsWith("?")

    private data class Zaehlung(val anzahl: Int, val anteil: Double, val vorn: String)

    // industries of a selection: number of industries, share of the largest and its name (on a tie the first alphabetically).
    private fun countThem(werte: List<FinderRueckblickMessung.Wert>): Zaehlung? {
        val b = werte.map { it.branche }.filter { knownFor(it) }
        if (b.size < MIN_BRANCHE) return null
        val je = b.groupingBy { it }.eachCount()
        val vorn = je.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first()
        return Zaehlung(je.size, vorn.value.toDouble() / b.size, vorn.key)
    }

    private fun mostFrequent(namen: List<String>): Pair<String, Double> {
        if (namen.isEmpty()) return "" to 0.0
        val e = namen.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first()
        return e.key to e.value.toDouble() / namen.size
    }

    // diversification of the top 20 against all assessed securities (S&P 500 per member list) on the reference dates of the monthly series,
    // plus the turnover per month.
    fun dispersionOf(st: List<FinderRueckblickMessung.Stichtag>, gewichte: Map<Bereich, Double>, m: List<FinderRueckblickMessung.Monat>): Streuung? {
        val jeTag = st.associateBy { it.tag }
        val top = ArrayList<Zaehlung>()
        val alle = ArrayList<Zaehlung>()
        var bekanntSumme = 0
        var werteSumme = 0
        for (x in m) {
            val s = jeTag[x.tag] ?: continue
            val auswahl = FinderRueckblickMessung.sortiert(s, gewichte).take(FinderRueckblickMessung.TOP)
            bekanntSumme += auswahl.count { knownFor(it.branche) }
            werteSumme += auswahl.size
            val z = countThem(auswahl) ?: continue
            top += z
            countThem(s.werte)?.let { alle += it }
        }
        if (top.isEmpty() || alle.isEmpty()) return null
        val vorn = mostFrequent(top.map { it.vorn })
        val spxVorn = mostFrequent(alle.map { it.vorn })
        return Streuung(
            stichtage = top.size,
            branchen = top.map { it.anzahl }.average(), anteil = top.map { it.anteil }.average(), anteilMax = top.maxOf { it.anteil },
            vorn = vorn.first, vornAnteil = vorn.second,
            spxBranchen = alle.map { it.anzahl }.average(), spxAnteil = alle.map { it.anteil }.average(), spxAnteilMax = alle.maxOf { it.anteil },
            spxVorn = spxVorn.first,
            austausch = m.drop(1).map { it.umschlag }.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
            bekannt = if (werteSumme > 0) bekanntSumme.toDouble() / werteSumme else 0.0,
        )
    }

    // ------------------------------------------------------------ All together

    fun calculate(
        st: List<FinderRueckblickMessung.Stichtag>, gewichte: Map<Bereich, Double>, m: List<FinderRueckblickMessung.Monat>,
        taeglich: List<Pair<Long, Double>> = emptyList(),
    ): Block? {
        if (m.size < MIN_MONATE) return null
        val b = Block(crisisPeriods(m, taeglich), directionOf(m), fluctuationOf(m), dispersionOf(st, gewichte, m))
        return b.takeUnless { it.leer }
    }

    // ------------------------------------------------------------ Comparison values of the indices at runtime

    // level of an index at the end of each month, chained as in the monthly rebalancing: per reference date the return up to the
    // reference date of the following month (FinderRueckblick.rendite), start 1.0. Null if the series does not cover a month.
    internal fun levelsFromSeries(stichtage: List<Long>, kurse: List<Candle>): DoubleArray? {
        if (kurse.isEmpty() || stichtage.isEmpty()) return null
        val heute = FinderRueckblick.dayOf(kurse.last().t)
        val r = stichtage.map { FinderRueckblick.yieldOf(kurse, it, 1, heute) ?: return null }
        return cumulativeLevels(r)
    }

    // days for the levels: the reference dates, at the end the month end after the last one (like tage()).
    internal fun daysFromReferenceDates(stichtage: List<Long>): LongArray {
        val t = LongArray(stichtage.size + 1)
        for (i in stichtage.indices) t[i] = stichtage[i]
        val letzter = LocalDate.ofEpochDay(stichtage.last()).plusMonths(1)
        t[stichtage.size] = letzter.withDayOfMonth(letzter.lengthOfMonth()).toEpochDay()
        return t
    }

    // the crises of the file with the result of the two indices in the same time window (like crisisPeriods()); without reference dates or with a
    // gap in a series the values stay empty.
    fun withIndexSeries(b: Block, stichtage: List<Long>, spx: List<Candle>, msci: List<Candle>): Block {
        if (b.krisen.isEmpty() || stichtage.size < 2) return b
        val t = daysFromReferenceDates(stichtage)
        val ls = levelsFromSeries(stichtage, spx)
        val lm = levelsFromSeries(stichtage, msci)
        if (ls == null && lm == null) return b
        return b.copy(
            krisen = b.krisen.map { k ->
                val hoch = FinderRueckblick.dayOf(k.hoch) ?: return@map k
                val tief = FinderRueckblick.dayOf(k.tief) ?: return@map k
                val a = t.indices.lastOrNull { t[it] <= hoch } ?: 0
                val e = (t.indices.firstOrNull { t[it] >= tief } ?: (t.size - 1)).coerceAtLeast(minOf(a + 1, t.size - 1))
                k.copy(spx = ls?.let { phase(it, a, e) }, msci = lm?.let { phase(it, a, e) })
            },
        )
    }
}
