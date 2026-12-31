package app.tryfolio.engine

import app.tryfolio.engine.Fruehwarnung.Ampel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// Review „Haette man es sehen koennen?“ (Could it have been seen?) [0.73]: how did the app's warning signs stand before the big slumps
// of an index? Each sign is computed for every past trading day with the rules and thresholds of the app
// (early warning, bubbles, early indicator), and only with values that had already been published on that day
// (Reihe.verzug). The file is built with :desktop:warnzeichenRueckblick, shipped as
// assets/indikatoren/warnzeichen_rueckblick.json; the display reads it via WarnRueckblick.datei().
// All days are days since 1970.
object WarnRueckblick {

    const val TAG_MS = 86_400_000L

    // A crash is a decline from the high of at least 20 %, a decline is 10 to under 20 %.
    const val EINBRUCH = 20.0
    const val RUECKGANG = 10.0

    // Window before a crash in which a sign must have stood at warning (days), and the pause without
    // warning from which a warning phase counts as ended.
    const val FENSTER = 365
    const val RUHE = 183

    // Reference dates before the high in months
    val STICHTAGE = listOf(12, 6, 3, 1)

    // Costs per switch between index and cash (share of wealth); taxes are missing.
    const val KOSTEN_WECHSEL = 0.001

    // ------------------------------------------------------------ Keys

    const val ZINSKURVE = "zinskurve"
    const val ZINSKURVE_2J = "zinskurve_2j"
    const val SAHM = "sahm"
    const val VIX = "vix"
    const val VIX_STRUKTUR = "vix_struktur"
    const val TREND = "trend"
    const val STRESS = "stress"
    const val CAPE = "cape"
    const val KGV = "kgv"
    const val PRAEMIE = "praemie"
    const val HITZE = "hitze"
    const val FRUEHINDIKATOR = "cli"
    const val OEL = "oel"
    const val STIMMUNG_VIX = "stimmung_vix"
    const val STIMMUNG_SICHER = "stimmung_sicher"
    const val HOCHZINS = "hochzins"
    const val MARGIN = "margin"
    const val BUFFETT = "buffett"
    const val ERSTANTRAEGE = "erstantraege"
    const val ZUSAMMEN = "zusammen"

    // Publication lag per series in days after the measurement day (monthly values carry the first day of the month): labour market
    // about one month after month end, CAPE one month of prices plus one month of earnings, OECD leading indicator about two months,
    // Shiller earnings one quarter plus reporting time, NFCI on the Wednesday after the week, oil on the next day.
    const val VERZUG_ARBEIT = 38
    const val VERZUG_CAPE = 62
    const val VERZUG_GEWINN = 120
    const val VERZUG_CLI = 70
    const val VERZUG_NFCI = 5
    const val VERZUG_OEL = 2

    // The signs that the app today loads via FRED come in the review from the publishers of the series (FRED does not answer
    // scripts). Credit spread after Gilchrist and Zakrajsek (Fed, monthly average with the first day of the month, known
    // after month end), Fed financial accounts Z.1 (quarter end, appear a good ten weeks later), BEA GDP
    // (quarter end, first estimate about four weeks later), initial claims of the US Department of Labor (week to Saturday,
    // published on the Thursday after).
    const val VERZUG_KREDIT = 35
    const val VERZUG_Z1 = 72
    const val VERZUG_BIP = 30
    const val VERZUG_ANTRAEGE = 5

    // The high-yield spread (ICE BofA) is only available at FRED for three years. The substitute is the credit spread after Gilchrist and
    // Zakrajsek from 1973. Since 1997 it has a median of 1.9 points (dispersion 1.0), the high-yield spread about 4.7
    // (dispersion about 2.5): with the factor 2.5 the app's thresholds apply unchanged.
    const val KREDIT_FAKTOR = 2.5

    // Buffett indicator: the app divides the Wilshire 5000 (points as billions of dollars) by GDP. The daily series of the
    // Wilshire starts in 1989; from then on the review calculates with it. Before that there is the market value from the Fed's
    // financial accounts (only non-financial companies, therefore lower), brought to the level of the Wilshire with the ratio of both series at the first
    // common quarter ends. So the app's thresholds apply to the whole series.
    const val ANSCHLUSS_QUARTALE = 8

    // Names of the input series
    const val R_KURVE = "kurve"
    const val R_KURVE_2J = "kurve2j"
    const val R_ARBEIT = "arbeit"
    const val R_VIX = "vix"
    const val R_VIX3M = "vix3m"
    const val R_INDEX = "index"
    const val R_SP = "sp500"
    const val R_NFCI = "nfci"
    const val R_CAPE = "cape"
    const val R_GEWINN = "gewinn"
    const val R_ZINS10 = "zins10"
    const val R_CLI = "cli"
    const val R_OEL = "oel"
    const val R_ANLEIHEN = "anleihen"
    const val R_KREDIT = "kredit"
    const val R_MARGIN = "margin"
    const val R_AKTIEN_WERT = "aktienwert"
    const val R_WILSHIRE = "wilshire"
    const val R_BIP = "bip"
    const val R_ANTRAEGE = "antraege"

    // Signs that count in the combined view (without duplications such as the second yield curve, the P/E and the Buffett indicator
    // next to the CAPE or the initial claims next to the Sahm rule).
    val ZAEHLT = listOf(ZINSKURVE, SAHM, VIX, TREND, STRESS, CAPE, FRUEHINDIKATOR, HITZE, PRAEMIE, OEL, STIMMUNG_VIX, HOCHZINS, MARGIN)

    // Combined view from this many simultaneous warnings; from MIN_VERFUEGBAR signs with data.
    val ZUSAMMEN_AB = listOf(2, 3, 4)
    const val MIN_VERFUEGBAR = 4

    // ------------------------------------------------------------ Series with publication lag

    // A measurement series: measurement day, value, and how many days after the measurement day the value was only known. maxAlter: how old the
    // last known value may be at most (days since publication), otherwise „keine Daten“ (no data) applies.
    class Reihe(val tage: LongArray, val werte: DoubleArray, val verzug: Int = 0, val maxAlter: Int = 10) {
        init { require(tage.size == werte.size) }

        // Number of values that were already known on day t
        fun countOf(t: Long): Int {
            var lo = 0
            var hi = tage.size
            while (lo < hi) {
                val m = (lo + hi) ushr 1
                if (tage[m] + verzug <= t) lo = m + 1 else hi = m
            }
            return lo
        }

        // Count of the known values, null if none or the last one is too old
        fun currentOne(t: Long): Int? {
            val n = countOf(t)
            return if (n == 0 || t - (tage[n - 1] + verzug) > maxAlter) null else n
        }

        // The last k known values as (time in ms, value) for the app's rules
        fun pairsOf(n: Int, k: Int): List<Pair<Long, Double>> = (max(0, n - k) until n).map { tage[it] * TAG_MS to werte[it] }
    }

    class Quellen(val reihen: Map<String, Reihe>)

    // Difference of two series on days on which both have a value.
    fun benchmarkDifference(a: Reihe, b: Reihe, verzug: Int = 0, maxAlter: Int = 10): Reihe {
        val bm = HashMap<Long, Double>()
        for (i in b.tage.indices) bm[b.tage[i]] = b.werte[i]
        val t = ArrayList<Long>()
        val w = ArrayList<Double>()
        for (i in a.tage.indices) bm[a.tage[i]]?.let { t += a.tage[i]; w += a.werte[i] - it }
        return Reihe(t.toLongArray(), w.toDoubleArray(), verzug, maxAlter)
    }

    // ------------------------------------------------------------ Signs: the app's rules per day

    // Traffic light as number: 0 no data, 1 green, 2 yellow, 3 red
    private fun code(a: Ampel?): Int = when (a) { null -> 0; Ampel.GRUEN -> 1; Ampel.GELB -> 2; Ampel.ROT -> 3 }

    class Zeichen(
        val id: String, val gruppe: String, val warnAb: Int, val verzug: Int, val ersatz: Boolean = false,
        val revidiert: Boolean = false, val eigeneRegel: Boolean = false, val regel: (Quellen, Long) -> Int,
    )

    internal fun simpleStatement(q: Quellen, name: String, t: Long): Pair<Reihe, Int>? {
        val r = q.reihen[name] ?: return null
        val n = r.currentOne(t) ?: return null
        return r to n
    }

    // Mean of the last 200 closing prices up to day t: distance of the price in percent, null with fewer than 200 prices
    internal fun distanceTo200Day(r: Reihe, n: Int): Double? {
        if (n < 200) return null
        var s = 0.0
        for (i in n - 200 until n) s += r.werte[i]
        return (r.werte[n - 1] / (s / 200) - 1) * 100
    }

    // Last value of r on day t or before, at most `alter` days old (after publication)
    internal fun latestValueAt(r: Reihe?, t: Long, alter: Int = r?.maxAlter ?: 0): Double? {
        val x = r ?: return null
        val n = x.countOf(t)
        if (n == 0 || t - (x.tage[n - 1] + x.verzug) > alter) return null
        return x.werte[n - 1]
    }

    // Price-earnings ratio: price of the S&P 500 on day t divided by the last known earnings (Shiller)
    internal fun validPe(q: Quellen, t: Long): Double? {
        val kurs = latestValueAt(q.reihen[R_SP], t) ?: return null
        val gewinn = latestValueAt(q.reihen[R_GEWINN], t) ?: return null
        return if (gewinn > 0) kurs / gewinn else null
    }

    // Margin loans: growth of the last known quarter against the quarter a year before, in percent
    internal fun marginDebtGrowth(q: Quellen, t: Long): Double? {
        val (r, n) = simpleStatement(q, R_MARGIN, t) ?: return null
        val vor = lowerBound(r.tage, r.tage[n - 1] - 370)
        if (vor >= n - 1 || r.tage[vor] > r.tage[n - 1] - 360 || r.werte[vor] <= 0) return null
        return (r.werte[n - 1] / r.werte[vor] - 1) * 100
    }

    // Ratio of Wilshire 5000 (points) to the market value of the financial accounts (millions of dollars, here in billions) at
    // the first ANSCHLUSS_QUARTALE quarter ends at which both series have a value: the median. Null with fewer
    // common quarters.
    fun spliceFactor(z1: Reihe, wilshire: Reihe): Double? {
        val v = ArrayList<Double>()
        for (i in z1.tage.indices) {
            if (v.size >= ANSCHLUSS_QUARTALE) break
            val n = lowerBound(wilshire.tage, z1.tage[i] + 1)
            if (n == 0 || z1.tage[i] - wilshire.tage[n - 1] > 10 || z1.werte[i] <= 0 || wilshire.werte[n - 1] <= 0) continue
            v += wilshire.werte[n - 1] / (z1.werte[i] / 1e3)
        }
        if (v.size < ANSCHLUSS_QUARTALE) return null
        v.sort()
        return (v[v.size / 2] + v[(v.size - 1) / 2]) / 2
    }

    // Market value of the financial accounts at the level of the Wilshire 5000; unchanged without common quarters
    fun splicedSeries(z1: Reihe, wilshire: Reihe?): Reihe {
        val f = wilshire?.let { spliceFactor(z1, it) } ?: return z1
        return Reihe(z1.tage, DoubleArray(z1.werte.size) { z1.werte[it] * f }, z1.verzug, z1.maxAlter)
    }

    // Buffett indicator on day t as in the app: Wilshire 5000 of the day divided by the last known GDP. Before the
    // start of the Wilshire series the market value of US companies at the last known quarter end (spliced, see
    // above), rolled forward with the S&P 500 up to day t. Returns: (value in billions of dollars, GDP in dollars).
    internal fun buffettValues(q: Quellen, t: Long): Pair<Double, Double>? {
        val bip = latestValueAt(q.reihen[R_BIP], t) ?: return null
        latestValueAt(q.reihen[R_WILSHIRE], t)?.let { return it to bip * 1e6 }
        val (a, na) = simpleStatement(q, R_AKTIEN_WERT, t) ?: return null
        val sp = q.reihen[R_SP] ?: return null
        val heute = latestValueAt(sp, t) ?: return null
        val nq = sp.countOf(a.tage[na - 1])
        if (nq == 0 || a.tage[na - 1] - sp.tage[nq - 1] > 10) return null
        val wert = a.werte[na - 1] * heute / sp.werte[nq - 1]
        // Z.1 and BEA in millions of dollars
        return wert / 1e3 to bip * 1e6
    }

    // Rank as Stimmungsbarometer.vixBarometer: share of the days of the last 260 on which the VIX was at least as high
    private fun vixRank(r: Reihe, n: Int): Double? {
        if (n < 100) return null
        val x = r.werte[n - 1]
        val von = max(0, n - 260)
        var c = 0
        for (i in von until n) if (r.werte[i] >= x) c++
        return 100.0 * c / (n - von)
    }

    // Rank as Stimmungsbarometer.safeHavenBarometer: stocks minus bonds over 20 days against the last 260 days
    private fun safeHavenRank(q: Quellen, t: Long): Double? {
        val a = q.reihen[R_SP] ?: return null
        val b = q.reihen[R_ANLEIHEN] ?: return null
        val bm = HashMap<Long, Double>()
        for (i in b.tage.indices) if (b.tage[i] + b.verzug <= t) bm[b.tage[i]] = b.werte[i]
        val na = a.countOf(t)
        // common days, the last 260 + 20 + 1 are enough
        val tg = ArrayList<Long>()
        val ka = ArrayList<Double>()
        val kb = ArrayList<Double>()
        var i = na - 1
        while (i >= 0 && tg.size < 281) {
            bm[a.tage[i]]?.let { tg += a.tage[i]; ka += a.werte[i]; kb += it }
            i--
        }
        if (tg.size < 141) return null
        tg.reverse(); ka.reverse(); kb.reverse()
        if (t - tg.last() > 10) return null
        val d = (20 until tg.size).map { j -> (ka[j] / ka[j - 20] - 1) * 100 - (kb[j] / kb[j - 20] - 1) * 100 }
        val von = max(0, d.size - 260)
        val x = d.last()
        return 100.0 * (von until d.size).count { d[it] <= x } / (d.size - von)
    }

    fun signalList(trendSchluessel: String = "trend_sp500"): List<Zeichen> = listOf(
        Zeichen(ZINSKURVE, "kurve", 2, 0) { q, t ->
            val (r, n) = simpleStatement(q, R_KURVE, t) ?: return@Zeichen 0
            val von = lowerBound(r.tage, r.tage[n - 1] - 549)
            code(Fruehwarnung.yieldCurveSignal(r.pairsOf(n, n - von))?.ampel)
        },
        Zeichen(ZINSKURVE_2J, "kurve", 2, 0) { q, t ->
            val (r, n) = simpleStatement(q, R_KURVE_2J, t) ?: return@Zeichen 0
            val von = lowerBound(r.tage, r.tage[n - 1] - 549)
            code(Fruehwarnung.yieldCurveSignal(r.pairsOf(n, n - von))?.ampel)
        },
        Zeichen(SAHM, "arbeit", 3, VERZUG_ARBEIT, revidiert = true) { q, t ->
            val (r, n) = simpleStatement(q, R_ARBEIT, t) ?: return@Zeichen 0
            code(Fruehwarnung.sahmSignal(r.pairsOf(n, 30))?.ampel)
        },
        Zeichen(VIX, "schwankung", 3, 0) { q, t ->
            val (r, n) = simpleStatement(q, R_VIX, t) ?: return@Zeichen 0
            code(Fruehwarnung.vixSignal(r.pairsOf(n, 1))?.ampel)
        },
        Zeichen(VIX_STRUKTUR, "schwankung", 3, 0) { q, t ->
            val (a, na) = simpleStatement(q, R_VIX, t) ?: return@Zeichen 0
            val (b, nb) = simpleStatement(q, R_VIX3M, t) ?: return@Zeichen 0
            val z = Fruehwarnung.vixStructureSignal(a.pairsOf(na, 8), b.pairsOf(nb, 8)) ?: return@Zeichen 0
            if (t - z.verlauf.last().first / TAG_MS > 7) 0 else code(z.ampel)
        },
        Zeichen(TREND, "trend", 3, 0) { q, t ->
            val (r, n) = simpleStatement(q, R_INDEX, t) ?: return@Zeichen 0
            if (n < 200) 0 else code(Fruehwarnung.trend(trendSchluessel, r.pairsOf(n, 200))?.ampel)
        },
        Zeichen(STRESS, "stress", 3, VERZUG_NFCI, ersatz = true, revidiert = true) { q, t ->
            val (r, n) = simpleStatement(q, R_NFCI, t) ?: return@Zeichen 0
            code(Fruehwarnung.financialStressSignal(r.pairsOf(n, 1))?.ampel)
        },
        Zeichen(CAPE, "bewertung", 3, VERZUG_CAPE, revidiert = true) { q, t ->
            val (r, n) = simpleStatement(q, R_CAPE, t) ?: return@Zeichen 0
            code(Blasen.cape(Ersatzquellen.Cape(r.werte[n - 1], 2000, 1, 0.0, 0.0))?.ampel)
        },
        Zeichen(KGV, "bewertung", 3, VERZUG_GEWINN, revidiert = true) { q, t -> code(Blasen.priceEarningsOrNull(validPe(q, t))?.ampel) },
        Zeichen(PRAEMIE, "bewertung", 3, VERZUG_GEWINN, revidiert = true) { q, t ->
            code(Blasen.premiumOf(validPe(q, t), latestValueAt(q.reihen[R_ZINS10], t))?.ampel)
        },
        Zeichen(HITZE, "trend", 3, 0) { q, t ->
            val (r, n) = simpleStatement(q, R_SP, t) ?: return@Zeichen 0
            code(Blasen.trend(distanceTo200Day(r, n))?.ampel)
        },
        Zeichen(FRUEHINDIKATOR, "konjunktur", 3, VERZUG_CLI, revidiert = true) { q, t ->
            val (r, n) = simpleStatement(q, R_CLI, t) ?: return@Zeichen 0
            if (n < 2) 0 else when (Fruehindikator.phase(r.werte[n - 1], r.werte[n - 2])) {
                Fruehindikator.Phase.ABSCHWUNG -> 3
                Fruehindikator.Phase.ABSCHWAECHUNG -> 2
                else -> 1
            }
        },
        // Own rule (the app has no sign for the oil price): crude oil price against the price a year ago, from +50 %
        // red, from +30 % yellow.
        Zeichen(OEL, "oel", 3, VERZUG_OEL, eigeneRegel = true) { q, t ->
            val (r, n) = simpleStatement(q, R_OEL, t) ?: return@Zeichen 0
            val vor = lowerBound(r.tage, r.tage[n - 1] - 365)
            if (vor >= n - 1 || r.tage[vor] < r.tage[n - 1] - 380 || r.werte[vor] <= 0) 0
            else (r.werte[n - 1] / r.werte[vor] - 1).let { if (it >= 0.5) 3 else if (it >= 0.3) 2 else 1 }
        },
        Zeichen(STIMMUNG_VIX, "stimmung", 3, 0) { q, t ->
            val (r, n) = simpleStatement(q, R_VIX, t) ?: return@Zeichen 0
            code(Blasen.moodOf(vixRank(r, n))?.ampel)
        },
        Zeichen(STIMMUNG_SICHER, "stimmung", 3, 0) { q, t -> code(Blasen.moodOf(safeHavenRank(q, t))?.ampel) },
        // Rule of the app (Fruehwarnung.hochzins) on the converted credit spread: value and low of the last 52 weeks
        Zeichen(HOCHZINS, "kredit", 3, VERZUG_KREDIT, ersatz = true, revidiert = true) { q, t ->
            val (r, n) = simpleStatement(q, R_KREDIT, t) ?: return@Zeichen 0
            val von = lowerBound(r.tage, r.tage[n - 1] - 364)
            code(Fruehwarnung.highYieldSignal(r.pairsOf(n, n - von).map { it.first to it.second * KREDIT_FAKTOR })?.ampel)
        },
        Zeichen(MARGIN, "hebel", 3, VERZUG_Z1, revidiert = true) { q, t ->
            val w = marginDebtGrowth(q, t) ?: return@Zeichen 0
            code(Blasen.margin(Ersatzquellen.Margin(t, 0.0, w))?.ampel)
        },
        Zeichen(BUFFETT, "bewertung", 3, VERZUG_Z1, ersatz = true, revidiert = true) { q, t ->
            val (wert, bip) = buffettValues(q, t) ?: return@Zeichen 0
            code(Blasen.buffett(wert, bip)?.ampel)
        },
        // Rule of the app (Fruehindikatoren.erstantraege): four-week average against its low of the last 52 weeks
        Zeichen(ERSTANTRAEGE, "arbeit", 3, VERZUG_ANTRAEGE, revidiert = true) { q, t ->
            val (r, n) = simpleStatement(q, R_ANTRAEGE, t) ?: return@Zeichen 0
            code(Fruehindikatoren.initialClaimsSignal(r.pairsOf(n, 60))?.ampel)
        },
    )

    // First index with tage[i] >= ziel
    fun lowerBound(tage: LongArray, ziel: Long): Int {
        var lo = 0
        var hi = tage.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (tage[m] < ziel) lo = m + 1 else hi = m
        }
        return lo
    }

    // State of a sign on every trading day of the index (0 no data, 1 to 3 like the traffic light)
    fun zustand(z: Zeichen, q: Quellen, tage: LongArray): IntArray = IntArray(tage.size) { z.regel(q, tage[it]) }

    // ------------------------------------------------------------ Events

    @Serializable
    data class Ereignis(
        val stufe: Int, val hoch: Int, val tief: Int, val tiefe: Double, val erholt: Int? = null,
        val stand: Map<String, String> = emptyMap(),
    ) {
        // Months from the high to the low
        val monate: Int get() = ((tief - hoch) / 30.4375).toInt()
    }

    // Declines from the high: per high one event if the lowest level until the next high was at least `min` percent
    // below it. An event with depth from EINBRUCH has stufe 20, with depth from RUECKGANG to below that stufe 10.
    fun eventList(tage: LongArray, kurs: DoubleArray): List<Ereignis> {
        if (tage.isEmpty()) return emptyList()
        val aus = ArrayList<Ereignis>()
        var hoch = 0
        var tief = 0
        fun finishUp(erholt: Int?) {
            val tiefe = (1 - kurs[tief] / kurs[hoch]) * 100
            if (tiefe >= RUECKGANG) aus += Ereignis(if (tiefe >= EINBRUCH) 20 else 10, tage[hoch].toInt(), tage[tief].toInt(), tiefe, erholt)
        }
        for (i in 1 until tage.size) {
            if (kurs[i] >= kurs[hoch]) {
                finishUp(tage[i].toInt())
                hoch = i; tief = i
            } else if (kurs[i] < kurs[tief]) tief = i
        }
        finishUp(null)
        return aus
    }

    // ------------------------------------------------------------ Evaluation per sign

    @Serializable
    data class Rechnung(val rendite: Double, val maxRueck: Double, val wechsel: Int, val ende: Double)

    @Serializable
    data class Bilanz(
        val id: String,
        val ab: Int,
        val auswertbar: Int = 0, val treffer: Int = 0, val spanneVon: Int = 0, val spanneBis: Int = 0,
        val auswertbar10: Int = 0, val treffer10: Int = 0,
        val phasen: Int = 0, val phasenTreffer: Int = 0, val fehlalarme: Int = 0, val offen: Int = 0,
        val vorlaufMittel: Double? = null, val vorlaufMin: Double? = null, val vorlaufMax: Double? = null,
        val zeitAnteil: Double = 0.0,
        val folgen: Rechnung? = null, val halten: Rechnung? = null,
        // Start of the curve as a position in kurvenTage; the curve itself is computed by the app from the price series (strategyCurve)
        val kurveAb: Int = 0,
        // Days on which the strategy switches between index and cash (first switch: out), from the warnings of the sign
        val lagen: List<Int> = emptyList(),
        // Warning phases as pairs start, end (days)
        val phasenListe: List<Int> = emptyList(),
    )

    // Wilson interval (95 %) in percent
    fun wilson(treffer: Int, n: Int): Pair<Int, Int> {
        if (n <= 0) return 0 to 0
        val z = 1.96
        val p = treffer.toDouble() / n
        val nenner = 1 + z * z / n
        val mitte = (p + z * z / (2 * n)) / nenner
        val br = z * sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / nenner
        return Math.round(max(0.0, mitte - br) * 100).toInt() to Math.round(min(1.0, mitte + br) * 100).toInt()
    }

    // State on the reference date: last trading day up to then; null before the first
    private fun indexUpToDay(tage: LongArray, tag: Long): Int {
        var lo = 0
        var hi = tage.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (tage[m] <= tag) lo = m + 1 else hi = m
        }
        return lo - 1
    }

    fun referenceDay(hoch: Int, monate: Int): Long = LocalDate.ofEpochDay(hoch.toLong()).minusMonths(monate.toLong()).toEpochDay()

    // w warning, r no warning, - no data, one character for every reference date
    fun stateOf(tage: LongArray, zustand: IntArray, warnAb: Int, hoch: Int): String = STICHTAGE.joinToString("") { m ->
        val i = indexUpToDay(tage, referenceDay(hoch, m))
        val s = if (i < 0) 0 else zustand[i]
        if (s == 0) "-" else if (s >= warnAb) "w" else "r"
    }

    // Phases from days with the flag set: pairs start, end; pauses up to `ruhe` days count. Days before 1970 are
    // negative, therefore a separate flag records whether a phase is running (no sign used as "set").
    fun phasesOf(tage: LongArray, an: BooleanArray, ruhe: Int = RUHE): List<LongArray> {
        val aus = ArrayList<LongArray>()
        var laeuft = false
        var start = 0L
        var ende = 0L
        for (i in tage.indices) if (an[i]) {
            if (laeuft && tage[i] - ende <= ruhe) ende = tage[i]
            else {
                if (laeuft) aus += longArrayOf(start, ende)
                laeuft = true; start = tage[i]; ende = tage[i]
            }
        }
        if (laeuft) aus += longArrayOf(start, ende)
        return aus
    }

    // First day with data
    private fun firstWithData(zustand: IntArray): Int = zustand.indexOfFirst { it != 0 }

    // Hit counts, warning phases, lead time and time share of a sign. ereignisse: all from 10 %.
    fun balanceOf(id: String, tage: LongArray, zustand: IntArray, warnAb: Int, ereignisse: List<Ereignis>): Bilanz {
        val i0 = firstWithData(zustand)
        if (i0 < 0) return Bilanz(id, 0)
        val ab = tage[i0]
        val letzter = tage.last()
        val warn = BooleanArray(tage.size) { zustand[it] >= warnAb }
        // Warning phases: interruptions up to RUHE days count
        val phasen = phasesOf(tage, warn)
        fun warnsInWindow(hoch: Int): Long? {
            val von = lowerBound(tage, hoch - FENSTER.toLong())
            val bis = indexUpToDay(tage, hoch.toLong())
            for (i in max(von, i0)..bis) if (i >= 0 && warn[i]) return tage[i]
            return null
        }
        val e20 = ereignisse.filter { it.stufe == 20 && it.hoch - FENSTER >= ab }
        val e10 = ereignisse.filter { it.hoch - FENSTER >= ab }
        val erste = e20.mapNotNull { e -> warnsInWindow(e.hoch)?.let { e.hoch - it } }
        val treffer10 = e10.count { warnsInWindow(it.hoch) != null }
        // For the phases all crashes count, also those without a full window of data
        val alle20 = ereignisse.filter { it.stufe == 20 }
        val phasenTr = phasen.count { p -> alle20.any { it.hoch >= p[0] && it.hoch <= p[1] + FENSTER } }
        val fehl = phasen.count { p -> alle20.none { it.hoch >= p[0] && it.hoch <= p[1] + FENSTER } && p[1] + FENSTER <= letzter }
        val offen = phasen.size - phasenTr - fehl
        val (sv, sb) = wilson(erste.size, e20.size)
        val ohneDaten = tage.size - i0
        val monate = erste.map { it / 30.4375 }
        return Bilanz(
            id, ab.toInt(), e20.size, erste.size, sv, sb, e10.size, treffer10, phasen.size, phasenTr, fehl, offen,
            monate.takeIf { it.isNotEmpty() }?.average(), monate.minOrNull(), monate.maxOrNull(),
            if (ohneDaten > 0) (i0 until tage.size).count { warn[it] }.toDouble() / ohneDaten else 0.0,
            phasenListe = phasen.flatMap { listOf(it[0].toInt(), it[1].toInt()) },
        )
    }

    // ------------------------------------------------------------ Counter-calculation following the warning versus holding

    class Lauf(val ende: Double, val maxRueck: Double, val wechsel: Int, val kurve: DoubleArray, val wechselTage: List<Int> = emptyList())

    // Daily return: index (with dividend yield in percent per year, if available); cash at the interest rate in percent per
    // year. The sign at the close of day i-1 determines the position for day i (one day of delay). Costs per switch.
    fun runOnce(
        tage: LongArray, kurs: DoubleArray, zins: DoubleArray, dividende: DoubleArray?, zustand: IntArray?, warnAb: Int, ab: Int,
        kosten: Double = KOSTEN_WECHSEL,
    ): Lauf {
        var wert = 100.0
        var spitze = 100.0
        var tiefster = 0.0
        var wechsel = 0
        var imIndex = true
        val wechselTage = ArrayList<Int>()
        val kurve = DoubleArray(tage.size - ab)
        kurve[0] = wert
        for (i in ab + 1 until tage.size) {
            val warnt = zustand != null && zustand[i - 1] >= warnAb
            if (warnt == imIndex) {
                imIndex = !warnt
                wert *= 1 - kosten
                wechsel++
                wechselTage += tage[i].toInt()
            }
            val dt = (tage[i] - tage[i - 1]) / 365.0
            val r = if (imIndex) kurs[i] / kurs[i - 1] - 1 + (dividende?.get(i - 1) ?: 0.0) / 100 * dt else zins[i - 1] / 100 * dt
            wert *= 1 + r
            kurve[i - ab] = wert
            if (wert > spitze) spitze = wert
            tiefster = max(tiefster, 1 - wert / spitze)
        }
        return Lauf(wert, tiefster, wechsel, kurve, wechselTage)
    }

    fun signalTally(l: Lauf, tage: LongArray, ab: Int): Rechnung {
        val jahre = (tage.last() - tage[ab]) / 365.25
        val rendite = if (jahre > 0 && l.ende > 0) (l.ende / 100).pow(1 / jahre) - 1 else 0.0
        return Rechnung(roundValue(rendite * 100, 2), roundValue(-l.maxRueck * 100, 1), l.wechsel, roundValue(l.ende, 1))
    }

    fun roundValue(x: Double, stellen: Int): Double {
        val f = 10.0.pow(stellen)
        return Math.round(x * f) / f
    }

    // ------------------------------------------------------------ Whole measurement

    // Input per index: days and closing prices, interest rate (percent per year, per trading day of the index), dividend yield
    // (percent per year, per trading day, or null), keys of the trend row and of the early indicator.
    class IndexEingabe(
        val id: String, val tage: LongArray, val kurs: DoubleArray, val zins: DoubleArray, val dividende: DoubleArray?,
        val reihen: Map<String, Reihe>, val trendSchluessel: String,
    )

    @Serializable
    data class IndexErgebnis(
        val id: String, val von: Int, val bis: Int, val ereignisse: List<Ereignis>, val zeichen: List<Bilanz>,
        val kurvenTage: List<Int>,
    )

    @Serializable
    data class ZeichenInfo(
        val id: String, val gruppe: String, val warnAb: Int, val verzug: Int,
        val ersatz: Boolean = false, val revidiert: Boolean = false, val eigeneRegel: Boolean = false,
    )

    @Serializable
    data class Fehlt(val id: String, val grund: String)

    // A substantiated line on the chain of effects of a crash, per language; hoch: month of the high (YYYY-MM)
    @Serializable
    data class Kette(val hoch: String, val de: String, val en: String, val quelle: String)

    @Serializable
    data class Datei(
        val stand: String, val datenBis: String, val kosten: Double, val zeichen: List<ZeichenInfo>, val fehlend: List<Fehlt>,
        val indizes: List<IndexErgebnis>, val ketten: List<Kette> = emptyList(), val version: Int = 1,
    )

    // All state series of an index: the app's signs and the combined view. Returns: sign -> (warnAb, state).
    fun signalStates(e: IndexEingabe, liste: List<Zeichen>): Map<String, Pair<Int, IntArray>> {
        val q = Quellen(e.reihen)
        val aus = LinkedHashMap<String, Pair<Int, IntArray>>()
        for (z in liste) aus[z.id] = z.warnAb to zustand(z, q, e.tage)
        for (k in ZUSAMMEN_AB) {
            val zahlen = IntArray(e.tage.size) { i ->
                val mit = ZAEHLT.mapNotNull { id -> aus[id]?.second?.get(i) }.filter { it != 0 }
                if (mit.size < MIN_VERFUEGBAR) 0 else if (ZAEHLT.count { id -> (aus[id]?.let { (w, s) -> s[i] >= w }) == true } >= k) 3 else 1
            }
            aus["${ZUSAMMEN}_$k"] = 3 to zahlen
        }
        return aus
    }

    fun indexResult(e: IndexEingabe, liste: List<Zeichen> = signalList(e.trendSchluessel)): IndexErgebnis {
        val z = signalStates(e, liste)
        val ev = eventList(e.tage, e.kurs)
        // Interest rate series starts later than the prices: calculation only from the first day with a rate
        val zinsAb = e.zins.indexOfFirst { it.isFinite() && !it.isNaN() && it > -100 }.let { if (it < 0) 0 else it }
        val schritt = 63
        val kurvenIdx = (0 until e.tage.size step schritt).toMutableList().also { if (it.last() != e.tage.size - 1) it += e.tage.size - 1 }
        val bilanzen = z.map { (id, p) ->
            val (warnAb, zu) = p
            val b = balanceOf(id, e.tage, zu, warnAb, ev)
            val i0 = firstWithData(zu)
            if (i0 < 0) b else {
                val ab = max(i0, zinsAb)
                val l = runOnce(e.tage, e.kurs, e.zins, e.dividende, zu, warnAb, ab)
                val h = runOnce(e.tage, e.kurs, e.zins, e.dividende, null, warnAb, ab)
                val platz = kurvenIdx.indexOfFirst { it >= ab }
                b.copy(
                    folgen = signalTally(l, e.tage, ab), halten = signalTally(h, e.tage, ab), kurveAb = platz.coerceAtLeast(0), lagen = l.wechselTage,
                )
            }
        }
        val mitStand = ev.map { v -> v.copy(stand = z.mapValues { (_, p) -> stateOf(e.tage, p.second, p.first, v.hoch) }) }
        return IndexErgebnis(e.id, e.tage.first().toInt(), e.tage.last().toInt(), mitStand, bilanzen, kurvenIdx.map { e.tage[it].toInt() })
    }

    // ------------------------------------------------------------ Holding curve at runtime

    // IDs of the indices of the file; the app fetches the price series itself, the file carries no index levels
    val INDEX_SYMBOLE: Map<String, String> = mapOf("sp500" to "^GSPC", "dax" to "^GDAXI", "msciworld" to "^990100-USD-STRD")

    // Three-month rate of US government bonds (percent per year) as the cash rate of the line „Warnung befolgen“ (follow the warning); the app fetches the series itself
    const val ZINS_SYMBOL = "^IRX"

    // Last index (position) with tage[i] <= tag, -1 before it
    private fun lastIndexUntil(tage: LongArray, tag: Long): Int = lowerBound(tage, tag + 1) - 1

    // Price of the index at each point of the curve (last trading day up to then); null if the series does not cover the period.
    private fun pricesOn(tage: List<Int>, serieTage: LongArray, serieKurs: DoubleArray): List<Double>? {
        if (tage.size < 3 || serieTage.isEmpty() || serieTage.size != serieKurs.size) return null
        if (serieTage.first() > tage.first() + 7L || serieTage.last() < tage.last() - 7L) return null
        val preise = tage.map { t -> lastIndexUntil(serieTage, t.toLong()).let { if (it < 0) return null else serieKurs[it] } }
        if (preise.any { !it.isFinite() || it <= 0.0 }) return null
        return preise
    }

    // Uniform surcharge per year (continuous) that lifts the price to the file's return per year (dividends reinvested).
    private fun dividendMarkup(tage: List<Int>, preise: List<Double>, renditeProzent: Double): Double? {
        val jahre = (tage.last() - tage.first()) / 365.25
        if (jahre <= 0.0) return null
        return ln(1 + renditeProzent / 100) - ln(preise.last() / preise.first()) / jahre
    }

    // Line „Halten“ (hold) of the capital curve from the price series of the index, start 100 at the first curve point. The price series is without
    // dividends; the file's return per year (with reinvested dividends, if the index pays them) determines how
    // much additionally grows: a uniform surcharge per year, so that the line matches the numbers of the table.
    // null if the series does not cover the period of the curve.
    fun holdCurve(tage: List<Int>, serieTage: LongArray, serieKurs: DoubleArray, renditeProzent: Double): List<Double>? {
        val preise = pricesOn(tage, serieTage, serieKurs) ?: return null
        val z = dividendMarkup(tage, preise, renditeProzent) ?: return null
        return tage.indices.map { i -> 100.0 * preise[i] / preise.first() * exp(z * (tage[i] - tage.first()) / 365.25) }
    }

    // Last interest rate (percent per year) on the day or before; before the start of the series the first value.
    private fun interestRateOn(zinsTage: LongArray, zins: DoubleArray, tag: Long): Double = zins[lastIndexUntil(zinsTage, tag).coerceAtLeast(0)]

    // Line „Warnung befolgen“ (follow the warning) of the capital curve, start 100 at the first curve point: in the index like the price series (with a surcharge
    // for dividends), in cash at the series' interest rate, at every switch (lagen: days of the switches, first switch out of the
    // index) the costs per switch. The same calculation as lauf() with the switches from the file; values only at the curve points.
    // The surcharge per year is that of the Halten line (renditeProzent); with folgenProzent (return per year of the strategy in the
    // file) it is chosen so that the line matches this number at the end: the dividends are missing in cash, and they were
    // higher in earlier decades than on average. null if price or interest rate series do not cover the period.
    fun strategyCurve(
        tage: List<Int>, serieTage: LongArray, serieKurs: DoubleArray, zinsTage: LongArray, zins: DoubleArray, lagen: List<Int>,
        renditeProzent: Double, kosten: Double = KOSTEN_WECHSEL, folgenProzent: Double? = null,
    ): List<Double>? {
        val preise = pricesOn(tage, serieTage, serieKurs) ?: return null
        if (zinsTage.isEmpty() || zinsTage.size != zins.size || zinsTage.first() > tage.first() + 10L) return null
        val z0 = dividendMarkup(tage, preise, renditeProzent) ?: return null
        fun runOnce(z: Double): List<Double>? = strategyRun(tage, serieTage, serieKurs, zinsTage, zins, lagen, z, kosten)
        val grund = runOnce(z0) ?: return null
        if (folgenProzent == null || folgenProzent <= -100.0) return grund
        val ziel = 100.0 * (1 + folgenProzent / 100).pow((tage.last() - tage.first()) / 365.25)
        // The end grows with the surcharge: find the surcharge at which it hits the target (bisection, at most 1.5 points per year apart)
        var lo = z0 - 0.015
        var hi = z0 + 0.015
        val ende = { z: Double -> runOnce(z)?.last() ?: Double.NaN }
        if (!(ende(lo) <= ziel && ende(hi) >= ziel)) return grund
        repeat(40) {
            val m = (lo + hi) / 2
            if (ende(m) < ziel) lo = m else hi = m
        }
        return runOnce((lo + hi) / 2) ?: grund
    }

    private fun strategyRun(
        tage: List<Int>, serieTage: LongArray, serieKurs: DoubleArray, zinsTage: LongArray, zins: DoubleArray, lagen: List<Int>,
        z: Double, kosten: Double,
    ): List<Double>? {
        val platz = IntArray(tage.size) { lastIndexUntil(serieTage, tage[it].toLong()) }
        val start = platz.first()
        var letzterKurs = serieKurs[start]
        if (!letzterKurs.isFinite() || letzterKurs <= 0.0) return null
        var letzterTag = serieTage[start]
        val aus = ArrayList<Double>(tage.size)
        var wert = 100.0
        var naechster = lagen.count { it <= tage.first() }
        var imIndex = naechster % 2 == 0
        var ziel = 0
        while (ziel < tage.size && platz[ziel] <= start) { aus += wert; ziel++ }
        for (j in start + 1..platz.last()) {
            val t = serieTage[j]
            while (naechster < lagen.size && lagen[naechster] <= t) { imIndex = !imIndex; wert *= 1 - kosten; naechster++ }
            val kursJ = serieKurs[j]
            val kursOk = kursJ.isFinite() && kursJ > 0.0
            val dt = (t - letzterTag) / 365.0
            if (imIndex) {
                if (kursOk) {
                    wert *= kursJ / letzterKurs * exp(z * dt)
                    letzterKurs = kursJ
                    letzterTag = t
                }
            } else {
                val zinsWert = interestRateOn(zinsTage, zins, letzterTag).takeIf { it.isFinite() } ?: 0.0
                wert *= 1 + zinsWert / 100 * dt
                if (kursOk) letzterKurs = kursJ
                letzterTag = t
            }
            while (ziel < tage.size && platz[ziel] <= j) { aus += wert; ziel++ }
        }
        return aus.takeIf { it.size == tage.size && it.all { v -> v.isFinite() && v > 0.0 } }
    }

    // ------------------------------------------------------------ Reading the file

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()?.takeIf { it.indizes.isNotEmpty() }
    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // Only access point to the shipped file; later renewable via the signed data bundle.
    val datei: Datei? by lazy {
        runCatching { readFrom(app.tryfolio.market.Daten.text("indikatoren/warnzeichen_rueckblick.json")) }.getOrNull()
    }

    // ------------------------------------------------------------ Display helpers

    // Index with the record for a sign (in a file without index null)
    fun balanceOf(d: Datei?, index: String, zeichen: String): Bilanz? =
        d?.indizes?.firstOrNull { it.id == index }?.zeichen?.firstOrNull { it.id == zeichen }?.takeIf { it.auswertbar > 0 }

    // How many of the crashes with data the sign showed beforehand, and how many warning phases remained without a crash
    data class Kurz(val treffer: Int, val von: Int, val fehlalarme: Int)

    fun shortForm(b: Bilanz): Kurz = Kurz(b.treffer, b.auswertbar, b.fehlalarme)

    // Does the state (traffic light as ordinal 0 green, 1 yellow, 2 red) warn according to the sign's threshold?
    fun isWarning(zeichen: ZeichenInfo, ampelOrdinal: Int): Boolean = ampelOrdinal + 1 >= zeichen.warnAb
}
