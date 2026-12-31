package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.data.Candle
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.sqrt

// Measurement of the review test (5.92): return of the best-rated stocks against MSCI World, S&P 500 and the average
// of the universe, rank correlation (Spearman IC) between score and later return, spread of the quintiles,
// monthly rebalancing with costs, year by year, and the continuous learning of the weights (walk-forward).
// The summary (metrics only) ships as assets/indikatoren/finder_rueckblick.json.
object FinderRueckblickMessung {

    // horizons in months; 1 month for monthly rebalancing.
    val HORIZONTE = listOf(3, 6, 12)

    // buy and hold without rebalancing, months.
    val HALTEN = listOf(36, 60)
    const val MONAT = 1
    const val TOP = 20
    const val TOP_KLEIN = 10

    // minimum number of securities for a rank correlation; an area needs more because data are often missing.
    const val MIN_IC = 10
    const val MIN_BEREICH = 30

    // learning uses six months, checked from 2019 (earlier years only for learning).
    const val LERN_MONATE = 6
    const val PRUEF_AB = 2019

    // an area needs this many reference dates with a rank correlation, otherwise it keeps its standard weight.
    const val MIN_LERN = 12

    // how strongly the rank correlation shifts the weight: IC 0.05 raises it by half, -0.1 sets it to zero.
    const val LERN_STAERKE = 10.0

    // cost of rebalancing: spread for stocks as in the app (Trading.Spread), once in full per replaced share.
    val SPREAD_BPS = Trading.Spread().stockBps

    // a security on the reference date: points per area from the engine and the later return per horizon (null = open).
    data class Wert(
        val symbol: String, val bereiche: Map<Bereich, Double?>, val rendite: Map<Int, Double?>,
        // points per metric (engine), for the individual measurement
        val kennzahlen: Map<Aktienfinder.Kennzahl, Double> = emptyMap(),
        // industry per catalog (empty or with question mark: unknown), for diversification
        val branche: String = "",
    )

    // a reference date: assessed securities, returns of the comparisons per horizon and the number of members per list
    // (soll), of which werte.size had prices.
    data class Stichtag(val tag: Long, val werte: List<Wert>, val msci: Map<Int, Double?>, val spx: Map<Int, Double?>, val soll: Int) {
        val jahr: Int get() = LocalDate.ofEpochDay(tag).year
    }

    // ------------------------------------------------------------ Statistics

    fun meanOf(x: List<Double>): Double? = if (x.isEmpty()) null else x.sum() / x.size

    // average ranks (equal values share the rank), from 1.
    fun percentileRanks(x: List<Double>): DoubleArray {
        val idx = x.indices.sortedBy { x[it] }
        val r = DoubleArray(x.size)
        var i = 0
        while (i < idx.size) {
            var j = i
            while (j + 1 < idx.size && x[idx[j + 1]] == x[idx[i]]) j++
            val rang = (i + j) / 2.0 + 1.0
            for (k in i..j) r[idx[k]] = rang
            i = j + 1
        }
        return r
    }

    // rank correlation per Spearman (Pearson of the ranks); null below MIN_IC pairs or without spread.
    fun spearman(a: List<Double>, b: List<Double>, min: Int = MIN_IC): Double? {
        if (a.size != b.size || a.size < min) return null
        val ra = percentileRanks(a)
        val rb = percentileRanks(b)
        val ma = ra.average()
        val mb = rb.average()
        var sab = 0.0
        var saa = 0.0
        var sbb = 0.0
        for (i in ra.indices) {
            sab += (ra[i] - ma) * (rb[i] - mb)
            saa += (ra[i] - ma).pow(2)
            sbb += (rb[i] - mb).pow(2)
        }
        if (saa <= 0 || sbb <= 0) return null
        return sab / sqrt(saa * sbb)
    }

    // mean and standard error per Newey-West: overlapping periods (twelve months of return, measured anew every
    // month) depend on each other, lag months are taken into account with decreasing weight.
    fun meanAndStandardError(x: List<Double>, lag: Int): Pair<Double, Double>? {
        val n = x.size
        if (n < 2) return null
        val m = x.average()
        fun autocovariance(k: Int): Double = (k until n).sumOf { (x[it] - m) * (x[it - k] - m) } / n
        var v = autocovariance(0)
        for (k in 1..minOf(lag, n - 1)) v += 2.0 * (1.0 - k / (lag + 1.0)) * autocovariance(k)
        return m to sqrt(maxOf(v, 0.0) / n)
    }

    // ------------------------------------------------------------ Metrics per reference date

    // securities by total score (engine, Aktienfinder.gesamt) descending, on a tie by symbol.
    fun sortiert(s: Stichtag, gewichte: Map<Bereich, Double>): List<Wert> =
        s.werte.map { it to Aktienfinder.overallOf(it.bereiche, gewichte) }
            .sortedWith(compareByDescending<Pair<Wert, Double>> { it.second }.thenBy { it.first.symbol }).map { it.first }

    // equally weighted return of the best n; null as long as the horizon is open.
    fun topPicksReturn(s: Stichtag, gewichte: Map<Bereich, Double>, n: Int, h: Int): Double? =
        meanOf(sortiert(s, gewichte).take(n).mapNotNull { it.rendite[h] })

    // equally weighted average of all assessed securities.
    fun universeReturn(s: Stichtag, h: Int): Double? = meanOf(s.werte.mapNotNull { it.rendite[h] })

    // rank correlation between total score and return.
    fun ic(s: Stichtag, gewichte: Map<Bereich, Double>, h: Int): Double? {
        val l = s.werte.mapNotNull { w -> w.rendite[h]?.let { Aktienfinder.overallOf(w.bereiche, gewichte) to it } }
        return spearman(l.map { it.first }, l.map { it.second })
    }

    // rank correlation of an area, only securities with data in this area (at least MIN_BEREICH).
    fun categoryIc(s: Stichtag, b: Bereich, h: Int): Double? {
        val l = s.werte.mapNotNull { w -> val p = w.bereiche[b] ?: return@mapNotNull null; w.rendite[h]?.let { p to it } }
        return spearman(l.map { it.first }, l.map { it.second }, MIN_BEREICH)
    }

    // rank correlation of a single metric, only securities with data (at least MIN_BEREICH).
    fun metricIc(s: Stichtag, k: Aktienfinder.Kennzahl, h: Int): Double? {
        val l = s.werte.mapNotNull { w -> val p = w.kennzahlen[k] ?: return@mapNotNull null; w.rendite[h]?.let { p to it } }
        return spearman(l.map { it.first }, l.map { it.second }, MIN_BEREICH)
    }

    // best quintile minus worst quintile.
    fun spreadOf(s: Stichtag, gewichte: Map<Bereich, Double>, h: Int): Double? {
        val l = sortiert(s, gewichte).filter { it.rendite[h] != null }
        val f = l.size / 5
        if (f < 2) return null
        val oben = meanOf(l.take(f).map { it.rendite[h]!! }) ?: return null
        val unten = meanOf(l.takeLast(f).map { it.rendite[h]!! }) ?: return null
        return oben - unten
    }

    // ------------------------------------------------------------ Summary

    @Serializable
    data class Horizont(
        val monate: Int, val stichtage: Int,
        // mean return per period (fraction, 0.05 = 5 %)
        val top10: Double, val top20: Double, val msci: Double, val spx: Double, val universum: Double,
        // excess return of the top 20 against the MSCI World with standard error
        val mehr: Double, val mehrSe: Double,
        // share of the reference dates on which the top 20 beat the MSCI World
        val treffer: Double,
        val ic: Double, val icSe: Double,
        val spanne: Double, val spanneSe: Double,
    )

    // buy and hold from the first reference date until today (5.93): returns are total returns as a fraction, anzahl is the
    // number of securities bought that have a return. msci and spx are not in the file: the app computes them from the price series of the
    // indices (withIndexSeries); null as long as the series are missing.
    @Serializable
    data class HaltenHeute(
        val von: String, val bis: String, val jahre: Double,
        val top20: Double, @Transient val msci: Double? = null, @Transient val spx: Double? = null, val universum: Double,
        val anzahl: Int,
    )

    @Serializable
    data class BereichWert(val bereich: String, val monate: Int, val ic: Double, val se: Double, val stichtage: Int, val ab: String)

    // msci and spx (chained monthly returns of the indices) are not in the file, only in the memory of the build tool.
    @Serializable
    data class JahrWert(
        val jahr: Int, val monate: Int, val top20: Double, val top20Netto: Double,
        @Transient val msci: Double = 0.0, @Transient val spx: Double = 0.0, val universum: Double,
    )

    @Serializable
    data class Strategie(
        val monate: Int,
        // return per year (fraction) with monthly rebalancing
        val top20: Double, val top20Netto: Double, val msci: Double, val spx: Double, val universum: Double,
        // mean replaced share per month and costs per year
        val umschlag: Double, val kostenJahr: Double,
        // largest shortfall against the MSCI World (fraction) with start and low point
        val rueckstand: Double, val rueckstandVon: String, val rueckstandBis: String,
        // largest loss of the top 20 itself
        val tiefstand: Double,
    )

    @Serializable
    data class Lernen(
        val monate: Int, val ab: Int, val stichtage: Int, val jahre: Int,
        val icStandard: Double, val icGelernt: Double, val icDiff: Double, val icDiffSe: Double,
        val mehrStandard: Double, val mehrGelernt: Double, val mehrDiff: Double, val mehrDiffSe: Double,
        // years in which the learned weights were ahead in IC and excess return
        val jahreBesser: Int,
        // learned weights from all reference dates up to the end and per test year
        val gewichte: Map<String, Double>,
        val jeJahr: Map<Int, Map<String, Double>>,
        val klarBesser: Boolean,
    )

    // coverage of a reference date: members per list and of these the assessed securities (with price on the reference date).
    @Serializable
    data class Abdeckung(val tag: String, val mitglieder: Int, val gemessen: Int) {
        val anteil: Double get() = if (mitglieder > 0) (gemessen.toDouble() / mitglieder).coerceAtMost(1.0) else 0.0
    }

    @Serializable
    data class Datei(
        val stand: String = "",
        val von: String = "",
        val bis: String = "",
        val stichtage: Int = 0,
        // mean number of assessed securities per reference date and mean share of members without prices at Yahoo
        val werte: Int = 0,
        val fehlend: Double = 0.0,
        // checked areas and their weights in the test
        val bereiche: List<String> = emptyList(),
        val gewichte: Map<String, Double> = emptyMap(),
        // share of the reference dates on which an area had data for at least half of the securities
        val datenlage: Map<String, Double> = emptyMap(),
        // with SEC statements from companyfacts.zip
        val mitFakten: Boolean = false,
        val horizonte: List<Horizont> = emptyList(),
        val pruefzeit: List<Horizont> = emptyList(),
        val ics: List<BereichWert> = emptyList(),
        // individual measurement of the price trend metrics (JAHR, LINIE200, LINIE50, RSI)
        val kennzahlen: List<BereichWert> = emptyList(),
        val jahre: List<JahrWert> = emptyList(),
        val strategie: Strategie? = null,
        val lernen: Lernen? = null,
        // buy and hold (5.93): same metrics as the horizons
        val halten: List<Horizont> = emptyList(),
        val haltenHeute: HaltenHeute? = null,
        // coverage per reference date and date of the member list (empty for files from before the list)
        val abdeckung: List<Abdeckung> = emptyList(),
        val mitgliederStand: String = "",
        // random portfolios from the same securities and months as the monthly rebalancing (0.78), null for older files
        val zufall: Zufallsdepots.Verteilung? = null,
        // universe of the measurement: empty for the S&P 500, otherwise e.g. ndx100
        val universum: String = "",
        // crises, volatility and diversification (0.80), null for older files
        val risiko: FinderRisiko.Block? = null,
    ) {
        fun bestHorizon(monate: Int): Horizont? = horizonte.firstOrNull { it.monate == monate }

        // mean share of the then members that were measured; null without coverage per reference date.
        fun averageCoverage(): Double? = abdeckung.filter { it.mitglieder > 0 }.takeIf { it.isNotEmpty() }?.map { it.anteil }?.average()

        // the same per year, ascending by year.
        fun coveragePerYear(): List<Pair<Int, Double>> =
            abdeckung.filter { it.mitglieder > 0 }.groupBy { it.tag.take(4).toInt() }.toSortedMap().map { (j, l) -> j to l.map { it.anteil }.average() }

        // was the measurement made with these weights? The engine computes weights proportionally, so the ratio counts.
        // A file without weights (older version) counts as measured with an earlier weighting.
        fun matchesWeights(aktuell: Map<String, Double>): Boolean = areWeightsEqual(gewichte, aktuell)
    }

    fun areWeightsEqual(a: Map<String, Double>, b: Map<String, Double>): Boolean {
        val x = a.filterValues { it > 0 }
        val y = b.filterValues { it > 0 }
        if (x.isEmpty() || x.keys != y.keys) return false
        val sx = x.values.sum()
        val sy = y.values.sum()
        return x.all { (k, v) -> kotlin.math.abs(v / sx - y.getValue(k) / sy) < 1e-9 }
    }

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // metrics per horizon over the given reference dates.
    fun bestHorizon(st: List<Stichtag>, gewichte: Map<Bereich, Double>, h: Int): Horizont? {
        data class Z(val t10: Double, val t20: Double, val msci: Double, val spx: Double, val uni: Double, val ic: Double?, val sp: Double?)
        val z = st.mapNotNull { s ->
            val msci = s.msci[h] ?: return@mapNotNull null
            val spx = s.spx[h] ?: return@mapNotNull null
            Z(topPicksReturn(s, gewichte, TOP_KLEIN, h) ?: return@mapNotNull null, topPicksReturn(s, gewichte, TOP, h) ?: return@mapNotNull null,
                msci, spx, universeReturn(s, h) ?: return@mapNotNull null, ic(s, gewichte, h), spreadOf(s, gewichte, h))
        }
        if (z.size < 2) return null
        val lag = h
        val mehr = meanAndStandardError(z.map { it.t20 - it.msci }, lag)!!
        val ic = meanAndStandardError(z.mapNotNull { it.ic }, lag) ?: (0.0 to 0.0)
        val sp = meanAndStandardError(z.mapNotNull { it.sp }, lag) ?: (0.0 to 0.0)
        return Horizont(
            h, z.size, z.map { it.t10 }.average(), z.map { it.t20 }.average(), z.map { it.msci }.average(), z.map { it.spx }.average(),
            z.map { it.uni }.average(), mehr.first, mehr.second, z.count { it.t20 > it.msci }.toDouble() / z.size,
            ic.first, ic.second, sp.first, sp.second,
        )
    }

    // rank correlation of an area over the reference dates; ab: first reference date with values.
    fun categoryStats(st: List<Stichtag>, b: Bereich, h: Int): BereichWert? {
        val l = st.mapNotNull { s -> categoryIc(s, b, h)?.let { s.tag to it } }
        val (m, se) = meanAndStandardError(l.map { it.second }, h) ?: return null
        return BereichWert(b.name, h, m, se, l.size, FinderRueckblick.dateOf(l.first().first))
    }

    // like categoryStats, for a single metric (bereich carries its name).
    fun metricStats(st: List<Stichtag>, k: Aktienfinder.Kennzahl, h: Int): BereichWert? {
        val l = st.mapNotNull { s -> metricIc(s, k, h)?.let { s.tag to it } }
        val (m, se) = meanAndStandardError(l.map { it.second }, h) ?: return null
        return BereichWert(k.name, h, m, se, l.size, FinderRueckblick.dateOf(l.first().first))
    }

    // monthly rebalancing into the top 20: returns per month gross, net (spread on the replaced share) and
    // the comparisons. Result per reference date with the return of the following month.
    data class Monat(val tag: Long, val top: Double, val netto: Double, val msci: Double, val spx: Double, val uni: Double, val umschlag: Double)

    fun monthsOf(st: List<Stichtag>, gewichte: Map<Bereich, Double>): List<Monat> {
        val aus = ArrayList<Monat>()
        var vorher: Set<String>? = null
        for (s in st.sortedBy { it.tag }) {
            val msci = s.msci[MONAT] ?: continue
            val spx = s.spx[MONAT] ?: continue
            val top = sortiert(s, gewichte).take(TOP)
            val r = meanOf(top.mapNotNull { it.rendite[MONAT] }) ?: continue
            val uni = universeReturn(s, MONAT) ?: continue
            val neu = top.map { it.symbol }.toSet()
            // first month: buy everything (half spread), after that only what is replaced (full spread: sell and buy)
            val umschlag = vorher?.let { v -> neu.count { it !in v }.toDouble() / neu.size } ?: 1.0
            val kosten = if (vorher == null) SPREAD_BPS / 20_000.0 else umschlag * SPREAD_BPS / 10_000.0
            aus += Monat(s.tag, r, (1 + r) * (1 - kosten) - 1, msci, spx, uni, umschlag)
            vorher = neu
        }
        return aus
    }

    // random portfolios: on the same reference dates as monthsOf(), TOP random securities of the date each, before costs.
    fun randomValue(st: List<Stichtag>, gewichte: Map<Bereich, Double>, anzahl: Int = Zufallsdepots.ANZAHL): Zufallsdepots.Verteilung? {
        val m = monthsOf(st, gewichte)
        val jeTag = st.associateBy { it.tag }
        val renditen = m.map { x -> jeTag.getValue(x.tag).werte.mapNotNull { it.rendite[MONAT] } }
        return Zufallsdepots.distributionOf(renditen, m.map { it.top }, TOP, anzahl, nettoMonate = m.map { it.netto })
    }

    private fun annualizedReturn(r: List<Double>): Double =
        if (r.isEmpty()) 0.0 else r.fold(1.0) { a, x -> a * (1 + x) }.pow(12.0 / r.size) - 1.0

    fun strategyOf(m: List<Monat>): Strategie? {
        if (m.size < 12) return null
        // shortfall: lowest level of the ratio top 20 (net) to MSCI World below its previous high
        var rel = 1.0
        var hoch = 1.0
        var hochTag = m.first().tag
        var tiefst = 0.0
        var von = m.first().tag
        var bis = m.first().tag
        var wert = 1.0
        var wertHoch = 1.0
        var verlust = 0.0
        for (x in m) {
            rel *= (1 + x.netto) / (1 + x.msci)
            val ende = LocalDate.ofEpochDay(x.tag).plusMonths(1).toEpochDay()
            if (rel > hoch) { hoch = rel; hochTag = ende }
            val dd = 1 - rel / hoch
            if (dd > tiefst) { tiefst = dd; von = hochTag; bis = ende }
            wert *= 1 + x.netto
            wertHoch = maxOf(wertHoch, wert)
            verlust = maxOf(verlust, 1 - wert / wertHoch)
        }
        val umschlag = m.drop(1).map { it.umschlag }.average()
        return Strategie(
            MONAT, annualizedReturn(m.map { it.top }), annualizedReturn(m.map { it.netto }), annualizedReturn(m.map { it.msci }),
            annualizedReturn(m.map { it.spx }), annualizedReturn(m.map { it.uni }), umschlag, umschlag * 12 * SPREAD_BPS / 10_000.0,
            tiefst, FinderRueckblick.dateOf(von), FinderRueckblick.dateOf(bis), verlust,
        )
    }

    // year by year: monthly returns chained, a month counts toward the year in which it ends.
    fun yearsOf(m: List<Monat>): List<JahrWert> =
        m.groupBy { LocalDate.ofEpochDay(it.tag).plusMonths(1).year }.toSortedMap().map { (j, l) ->
            fun chainOf(f: (Monat) -> Double) = l.fold(1.0) { a, x -> a * (1 + f(x)) } - 1
            JahrWert(j, l.size, chainOf { it.top }, chainOf { it.netto }, chainOf { it.msci }, chainOf { it.spx }, chainOf { it.uni })
        }

    // ------------------------------------------------------------ Walk-forward

    // learn weights from the past: per checked area the standard weight times (1 + LERN_STAERKE * mean
    // rank correlation), limited to 0 to double. Areas with too few reference dates keep their weight. The
    // sum of the checked weights stays the same, the other areas are left out.
    fun learnedWeights(training: List<Stichtag>, standard: Map<Bereich, Double>, h: Int = LERN_MONATE): Map<Bereich, Double> {
        val roh = FinderRueckblick.IM_TEST.associateWith { b ->
            val ics = training.mapNotNull { categoryIc(it, b, h) }
            val g = standard[b] ?: 0.0
            if (ics.size < MIN_LERN) g else g * (1.0 + LERN_STAERKE * ics.average()).coerceIn(0.0, 2.0)
        }
        val soll = FinderRueckblick.IM_TEST.sumOf { standard[it] ?: 0.0 }
        val ist = roh.values.sum()
        if (!(ist > 0)) return standard
        return Bereich.entries.associateWith { b -> roh[b]?.let { it * soll / ist } ?: 0.0 }
    }

    // learn up to before year t (only reference dates whose horizon ended before the start of the year), test in year t, for all
    // years from PRUEF_AB. Clearly better means: more than two standard errors ahead in IC and excess return of the top 20 and
    // ahead in at least two thirds of the years.
    fun walkForward(st: List<Stichtag>, standard: Map<Bereich, Double>, h: Int = LERN_MONATE, ab: Int = PRUEF_AB): Lernen? {
        val sortiert = st.sortedBy { it.tag }
        val jahre = sortiert.map { it.jahr }.filter { it >= ab }.distinct()
        data class P(val jahr: Int, val icS: Double, val icG: Double, val mS: Double, val mG: Double)
        val punkte = ArrayList<P>()
        val jeJahr = LinkedHashMap<Int, Map<String, Double>>()
        for (j in jahre) {
            val beginn = LocalDate.of(j, 1, 1).toEpochDay()
            val training = sortiert.filter { LocalDate.ofEpochDay(it.tag).plusMonths(h.toLong()).toEpochDay() < beginn }
            val g = learnedWeights(training, standard, h)
            jeJahr[j] = g.filterValues { it > 0 }.mapKeys { it.key.name }
            for (s in sortiert.filter { it.jahr == j }) {
                val msci = s.msci[h] ?: continue
                val icS = ic(s, standard, h) ?: continue
                val icG = ic(s, g, h) ?: continue
                val mS = (topPicksReturn(s, standard, TOP, h) ?: continue) - msci
                val mG = (topPicksReturn(s, g, TOP, h) ?: continue) - msci
                punkte += P(j, icS, icG, mS, mG)
            }
        }
        if (punkte.size < 2) return null
        val icD = meanAndStandardError(punkte.map { it.icG - it.icS }, h)!!
        val mD = meanAndStandardError(punkte.map { it.mG - it.mS }, h)!!
        val besser = punkte.groupBy { it.jahr }.count { (_, l) -> l.sumOf { it.icG - it.icS } > 0 && l.sumOf { it.mG - it.mS } > 0 }
        val anzahlJahre = punkte.map { it.jahr }.distinct().size
        val klar = icD.first > 2 * icD.second && mD.first > 2 * mD.second && besser * 3 >= anzahlJahre * 2
        val alle = learnedWeights(sortiert.filter { it.msci[h] != null }, standard, h)
        return Lernen(
            h, ab, punkte.size, anzahlJahre,
            punkte.map { it.icS }.average(), punkte.map { it.icG }.average(), icD.first, icD.second,
            punkte.map { it.mS }.average(), punkte.map { it.mG }.average(), mD.first, mD.second,
            besser, alle.filterValues { it > 0 }.mapKeys { it.key.name }, jeJahr, klar,
        )
    }

    // share of the reference dates on which an area had data for at least half of the securities.
    fun dataAvailability(st: List<Stichtag>, b: Bereich): Double =
        if (st.isEmpty()) 0.0 else st.count { s -> s.werte.isNotEmpty() && s.werte.count { it.bereiche[b] != null } * 2 >= s.werte.size }.toDouble() / st.size

    // buy and hold (5.93): top 20 bought equally weighted on the first reference date and held until today, next to it
    // MSCI World, S&P 500 and the average of the universe in the same period. null if one of the values is missing.
    fun heldToday(st: List<Stichtag>, gewichte: Map<Bereich, Double>, heute: Long): HaltenHeute? {
        val s = st.minByOrNull { it.tag } ?: return null
        val msci = s.msci[FinderRueckblick.BIS_HEUTE] ?: return null
        val spx = s.spx[FinderRueckblick.BIS_HEUTE] ?: return null
        val top = sortiert(s, gewichte).take(TOP).mapNotNull { it.rendite[FinderRueckblick.BIS_HEUTE] }
        if (top.isEmpty()) return null
        val uni = universeReturn(s, FinderRueckblick.BIS_HEUTE) ?: return null
        return HaltenHeute(
            FinderRueckblick.dateOf(s.tag), FinderRueckblick.dateOf(heute), (heute - s.tag) / 365.25,
            meanOf(top)!!, msci, spx, uni, top.size,
        )
    }

    // coverage per reference date: soll is the number of members per list, gemessen that of the assessed securities.
    fun coverageByDate(st: List<Stichtag>): List<Abdeckung> =
        st.sortedBy { it.tag }.map { Abdeckung(FinderRueckblick.dateOf(it.tag), it.soll, minOf(it.werte.size, it.soll)) }

    // all together. stand: date of the run. heute: last day with prices, for buy and hold until today.
    // mitgliederStand: date of the member list from which soll per reference date comes.
    fun summarize(
        st: List<Stichtag>, gewichte: Map<Bereich, Double>, stand: String, mitFakten: Boolean, heute: Long? = null, mitgliederStand: String = "",
        universum: String = "", spxTaeglich: List<Pair<Long, Double>> = emptyList(),
    ): Datei {
        val s = st.sortedBy { it.tag }
        if (s.isEmpty()) return Datei(stand = stand)
        val m = monthsOf(s, gewichte)
        val pruef = s.filter { it.jahr >= PRUEF_AB }
        val abdeckung = coverageByDate(s)
        return Datei(
            stand = stand,
            von = FinderRueckblick.dateOf(s.first().tag),
            bis = FinderRueckblick.dateOf(s.last().tag),
            stichtage = s.size,
            werte = Math.round(s.map { it.werte.size }.average()).toInt(),
            fehlend = abdeckung.filter { it.mitglieder > 0 }.map { 1.0 - it.anteil }.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
            abdeckung = abdeckung,
            mitgliederStand = mitgliederStand,
            bereiche = FinderRueckblick.IM_TEST.map { it.name },
            gewichte = gewichte.filterValues { it > 0 }.mapKeys { it.key.name },
            datenlage = FinderRueckblick.IM_TEST.associate { it.name to dataAvailability(s, it) },
            mitFakten = mitFakten,
            horizonte = HORIZONTE.mapNotNull { bestHorizon(s, gewichte, it) },
            pruefzeit = HORIZONTE.mapNotNull { bestHorizon(pruef, gewichte, it) },
            ics = FinderRueckblick.IM_TEST.flatMap { b -> HORIZONTE.mapNotNull { categoryStats(s, b, it) } },
            kennzahlen = FinderRueckblick.MESS_KENNZAHLEN.flatMap { k -> HORIZONTE.mapNotNull { metricStats(s, k, it) } },
            jahre = yearsOf(m),
            strategie = strategyOf(m),
            lernen = walkForward(s, gewichte),
            halten = HALTEN.mapNotNull { bestHorizon(s, gewichte, it) },
            haltenHeute = heute?.let { heldToday(s, gewichte, it) },
            zufall = randomValue(s, gewichte),
            universum = universum,
            risiko = FinderRisiko.calculate(s, gewichte, m, spxTaeglich),
        )
    }

    // ------------------------------------------------------------ Comparison values of the indices at runtime

    // price series of the comparison indices (S&P 500, MSCI World); the file carries no values of these indices.
    const val SPX_SYMBOL = "^GSPC"
    const val MSCI_SYMBOL = "^990100-USD-STRD"

    // The file with the comparison values of the indices, computed from their price series: buy and hold from the first reference date
    // to the date of the file and the loss of the indices in the slumps. If a series is missing, the values stay empty (null).
    fun withIndexSeries(d: Datei, spx: List<Candle>, msci: List<Candle>): Datei {
        val halten = d.haltenHeute?.let { h ->
            val von = FinderRueckblick.dayOf(h.von)
            val bis = FinderRueckblick.dayOf(h.bis)
            if (von == null || bis == null) h
            else h.copy(msci = FinderRueckblick.returnUntil(msci, von, bis), spx = FinderRueckblick.returnUntil(spx, von, bis))
        }
        val stichtage = d.abdeckung.mapNotNull { FinderRueckblick.dayOf(it.tag) }
        val risiko = d.risiko?.let { FinderRisiko.withIndexSeries(it, stichtage, spx, msci) }
        return d.copy(haltenHeute = halten, risiko = risiko)
    }
}
