package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.pow

// Review top 20 per month (phase 1, without UI): format of the frozen file
// assets/indikatoren/finder_top20.json, merging old and new reference dates, performance up to the end of data (precomputed),
// carrying a portfolio forward with prices and summary. The file is produced by the tool :desktop:finderTop20. Per
// reference date list, scores, phase and coverage are frozen (append only); return and series up to the end of data are
// recomputed by the tool on every run. The file contains no prices (ohneKurse): final values and index values on the purchase day are computed
// by the app when needed from its own price fetches (FinderTop20Ansicht.laufzeit).
object FinderTop20 {

    const val SCHEMA = 1
    const val TOP = 20

    // phase by coverage of the members with analyst ratings (share with a rating in the last 365 days)
    const val PHASE_B_AB = 0.70
    const val PHASE_C_AB = 0.85

    fun phase(analysten: Double): String = if (analysten >= PHASE_C_AB) "C" else if (analysten >= PHASE_B_AB) "B" else "A"

    // final value of a security at the end of data: total return index (price with reinvested dividends), closing price, day
    @Serializable
    data class Ende(val ix: Double, val kurs: Double, val tag: String)

    // a reference date. Frozen: t to dat, k, p, b. Recomputed: everything from ik.
    @Serializable
    data class Stichtag(
        val t: String,
        // purchase day (first trading day after the reference date)
        val kauf: String,
        // phase A, B or C (see phase)
        val ph: String,
        // members per list, of these with price series (measured), of these assessed on the reference date
        val soll: Int,
        val gem: Int,
        val bew: Int,
        // share of the assessed securities with an analyst rating in the last year, percent
        val ana: Int,
        // share of the assessed securities with data per area (valuation, quality, analysts, price trend), percent
        val dat: List<Int>,
        // IDs of the 20 securities, score times 10 (integer), area points (four per security, -1 without data) flat
        val k: List<String>,
        val p: List<Int>,
        val b: List<Int>,
        // weight per security at purchase (equal)
        val g: Double = 1.0 / TOP,
        // total return index per security on the purchase day, in the order of k (null: no price on the purchase day, security does not count)
        val ik: List<Double?> = emptyList(),
        // index S&P 500 TR and MSCI World (URTH) on the purchase day
        val ks: Double? = null,
        val km: Double? = null,
        // return up to the end of data (fraction): portfolio after costs, S&P 500 TR, MSCI World, average of the measured securities
        val r: List<Double?> = emptyList(),
        // securities with price on the purchase day, of these no longer traded before the end of data, number in the average, number above the S&P 500
        val nr: Int = 0,
        val ne: Int = 0,
        val nd: Int = 0,
        val ue: Int = 0,
        // best and worst security: ID and return up to the end of data
        val best: List<String> = emptyList(),
        val schlecht: List<String> = emptyList(),
        // series, value 100 on the purchase day times 10 (integer): portfolio after costs, S&P 500 TR, MSCI World, average. Points
        // every three months after the purchase, the last point is at the end of data.
        val qp: List<Int> = emptyList(),
        val qs: List<Int> = emptyList(),
        val qm: List<Int> = emptyList(),
        val qd: List<Int> = emptyList(),
    ) {
        val tag: Long get() = LocalDate.parse(t).toEpochDay()
        val kaufTag: Long get() = LocalDate.parse(kauf).toEpochDay()
    }

    @Serializable
    data class Kopf(
        val schema: Int = SCHEMA,
        // day of generation, end of data (last price day), date of the member list
        val stand: String,
        val bis: String,
        val mitgliederStand: String,
        val universum: String = "sp500",
        // weights of the four areas in the test
        val gewichte: Map<String, Double>,
        val bereiche: List<String>,
        // comparison series: ID of the price source per line (spx, msci) and its final value (only in memory, not in the file)
        val vergleich: Map<String, String>,
        val vergleichEnde: Map<String, Ende> = emptyMap(),
        // half spread at purchase in basis points (spread 20 basis points)
        val kostenKauf: Double,
        val phasen: Map<String, Double>,
        // final values of all securities that were ever in a list (only in memory, not in the file)
        val werte: Map<String, Ende> = emptyMap(),
    )

    @Serializable
    data class Datei(val kopf: Kopf, val stichtage: List<Stichtag>)

    // header and reference dates flat in one object (header fields at the top, then "stichtage")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    // empty price fields (without prices) are not in the file
    private val OHNE_LEER = setOf("ik", "werte", "vergleichEnde", "qs", "qm")

    private fun compactJson(o: kotlinx.serialization.json.JsonElement): String {
        val obj = o as kotlinx.serialization.json.JsonObject
        return kotlinx.serialization.json.JsonObject(obj.filterNot { (k, v) ->
            k in OHNE_LEER && ((v as? kotlinx.serialization.json.JsonArray)?.isEmpty() == true || (v as? kotlinx.serialization.json.JsonObject)?.isEmpty() == true)
        }).toString()
    }

    private fun headerText(k: Kopf): String = compactJson(json.encodeToJsonElement(Kopf.serializer(), k))

    // without individual prices: no final values, no values of the comparison indices (on purchase day, return, series). Portfolio, average,
    // differences and lists stay. The app adds the index values with addIndexSeries from its price fetches.
    fun withoutPrices(d: Datei): Datei = Datei(
        d.kopf.copy(vergleichEnde = emptyMap(), werte = emptyMap()),
        d.stichtage.map { s ->
            s.copy(ik = emptyList(), ks = null, km = null, qs = emptyList(), qm = emptyList(),
                r = s.r.mapIndexed { i, v -> if (i == 1 || i == 2) null else v })
        },
    )

    // return and series of S&P 500 TR (spx) and MSCI World (msci) per reference date from total return series (time in ms, value),
    // computed as in leistung. Fields already filled stay; without a series the line stays empty.
    fun addIndexSeries(d: Datei, spx: List<Pair<Long, Double>>?, msci: List<Pair<Long, Double>>?): Datei {
        fun candlesFor(r: List<Pair<Long, Double>>?) = r?.takeIf { it.size >= 2 }?.map { (t, v) -> Candle(t, v, v, v, v) }
        val sk = candlesFor(spx)
        val mk = candlesFor(msci)
        if (sk == null && mk == null) return d
        val bis = LocalDate.parse(d.kopf.bis).toEpochDay()
        return d.copy(stichtage = d.stichtage.map { s ->
            val gi = weeklyGrid(s.kaufTag, bis)
            fun index(r: List<Candle>?): List<Double>? {
                val a = r?.let { purchasePrice(it, s.kaufTag) } ?: return null
                return gi.map { (priceAtDay(r, it) ?: a) / a }
            }
            val sx = if (s.r.getOrNull(1) == null || s.qs.isEmpty()) index(sk) else null
            val mx = if (s.r.getOrNull(2) == null || s.qm.isEmpty()) index(mk) else null
            if (sx == null && mx == null) return@map s
            val r = (0 until maxOf(4, s.r.size)).map { s.r.getOrNull(it) }.toMutableList()
            fun rounded(v: Double) = Math.round(v * 10_000.0) / 10_000.0
            if (sx != null && r[1] == null) r[1] = rounded(sx.last() - 1.0)
            if (mx != null && r[2] == null) r[2] = rounded(mx.last() - 1.0)
            s.copy(
                r = r,
                qs = s.qs.ifEmpty { sx?.map { permilleValue(it) } ?: emptyList() },
                qm = s.qm.ifEmpty { mx?.map { permilleValue(it) } ?: emptyList() },
            )
        })
    }

    // one line per reference date so that changes stay readable in the history.
    fun writeOut(d: Datei): String {
        val kopf = headerText(d.kopf).removeSuffix("}")
        return kopf + ",\"stichtage\":[\n" + d.stichtage.joinToString(",\n") { compactJson(json.encodeToJsonElement(Stichtag.serializer(), it)) } + "\n]}\n"
    }

    fun readFrom(text: String): Datei? = runCatching {
        val o = json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject
        val st = o["stichtage"] ?: return null
        val k = json.decodeFromJsonElement(Kopf.serializer(), kotlinx.serialization.json.JsonObject(o.filterKeys { it != "stichtage" }))
        Datei(k, json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(Stichtag.serializer()), st))
    }.getOrNull()

    // Old (frozen) and new: reference dates already in alt stay unchanged except for the recomputed fields (from ik),
    // even if neu has a different list. New reference dates are added. Sorted by day.
    fun mergeEntries(alt: List<Stichtag>, neu: List<Stichtag>): List<Stichtag> {
        val neuJe = neu.associateBy { it.t }
        val altJe = alt.associateBy { it.t }
        return (altJe.keys + neuJe.keys).sorted().map { t ->
            val a = altJe[t]
            val n = neuJe[t]
            when {
                a == null -> n!!
                n == null -> a
                else -> a.withPerformance(n)
            }
        }
    }

    // frozen part of this reference date, performance (from ik) of l
    fun Stichtag.withPerformance(l: Stichtag): Stichtag = copy(
        ik = l.ik, ks = l.ks, km = l.km, r = l.r, nr = l.nr, ne = l.ne, nd = l.nd, ue = l.ue, best = l.best, schlecht = l.schlecht,
        qp = l.qp, qs = l.qs, qm = l.qm, qd = l.qd,
    )

    // ------------------------------------------------------------ Calculation until today

    // value of the series on the day (last candle on the day or before, without age limit), null before the first candle.
    fun priceAtDay(reihe: List<Candle>, tag: Long): Double? {
        val i = FinderRueckblick.untilDayOf(reihe, tag)
        return if (i < 0) null else reihe[i].close.takeIf { it > 0 && it.isFinite() }
    }

    // purchase price: like priceAtDay, but the candle may be at most KURS_ALTER_TAGE old (otherwise the security is no longer traded)
    fun purchasePrice(reihe: List<Candle>, kauf: Long): Double? = FinderRueckblick.priceOn(reihe, kauf)

    // date every three months after the purchase up to the end of data, plus the end of data itself
    fun weeklyGrid(kauf: Long, bis: Long): List<Long> {
        val aus = ArrayList<Long>()
        var m = 3L
        while (true) {
            val d = LocalDate.ofEpochDay(kauf).plusMonths(m).toEpochDay()
            if (d >= bis) break
            aus += d
            m += 3
        }
        aus += bis
        return aus
    }

    private fun permilleValue(x: Double): Int = Math.round(x * 1000.0).toInt()

    // rounded to n significant digits (deliberately coarse: index values and the price at the end of data thus carry no exact
    // raw prices. The error in the ratio stays below 0.05 percent with four digits.)
    fun significantDigits(x: Double, n: Int = 4): Double {
        if (x == 0.0 || !x.isFinite()) return x
        val d = n - Math.ceil(Math.log10(Math.abs(x))).toInt()
        val f = 10.0.pow(d)
        return Math.round(x * f) / f
    }

    // performance of a reference date: series are total return series (price with reinvested dividends), korb those of the
    // top 20 in the order of s.k (null: no data), schnitt that of all assessed securities. Equally weighted, buy
    // and hold from the purchase day, costs (fraction) only for the portfolio.
    fun performanceScore(s: Stichtag, bis: Long, korb: List<List<Candle>?>, spx: List<Candle>, msci: List<Candle>, schnitt: List<List<Candle>>, kosten: Double): Stichtag {
        val kauf = s.kaufTag
        val gi = weeklyGrid(kauf, bis)
        fun runOnce(reihen: List<List<Candle>>): Pair<List<Double>, List<Boolean>>? {
            val start = reihen.map { purchasePrice(it, kauf) }
            val nutz = reihen.indices.filter { start[it] != null }
            if (nutz.isEmpty()) return null
            val werte = gi.map { g -> nutz.sumOf { i -> (priceAtDay(reihen[i], g) ?: start[i]!!) / start[i]!! } / nutz.size }
            val ende = nutz.map { i -> FinderRueckblick.dayOf(reihen[i].last().t) < bis - FinderRueckblick.KURS_ALTER_TAGE }
            return werte to ende
        }
        val ik = korb.map { r -> r?.let { purchasePrice(it, kauf) } }
        val depot = runOnce(korb.filterNotNull())
        val dur = runOnce(schnitt)
        fun index(r: List<Candle>): Pair<Double, List<Double>>? {
            val a = purchasePrice(r, kauf) ?: return null
            return a to gi.map { (priceAtDay(r, it) ?: a) / a }
        }
        val sx = index(spx)
        val mx = index(msci)
        val netto = 1.0 - kosten
        val rp = depot?.first?.map { it * netto }
        val rendite = listOf(rp?.last()?.minus(1.0), sx?.second?.last()?.minus(1.0), mx?.second?.last()?.minus(1.0), dur?.first?.last()?.minus(1.0))
        // individual returns for best/worst/above S&P
        val einzel = s.k.indices.mapNotNull { i ->
            val r = korb.getOrNull(i) ?: return@mapNotNull null
            val a = ik[i] ?: return@mapNotNull null
            s.k[i] to ((priceAtDay(r, bis) ?: a) / a - 1.0)
        }
        val bester = einzel.maxByOrNull { it.second }
        val schlechtester = einzel.minByOrNull { it.second }
        val spxR = rendite[1]
        return s.copy(
            ik = ik.map { it?.let { v -> significantDigits(v) } },
            ks = sx?.first?.let { significantDigits(it) }, km = mx?.first?.let { significantDigits(it) },
            r = rendite.map { it?.let { v -> Math.round(v * 10_000.0) / 10_000.0 } },
            nr = einzel.size, ne = depot?.second?.count { it } ?: 0, nd = dur?.first?.let { schnitt.count { r -> purchasePrice(r, kauf) != null } } ?: 0,
            ue = if (spxR == null) 0 else einzel.count { it.second > spxR },
            best = bester?.let { listOf(it.first, (Math.round(it.second * 10_000.0) / 10_000.0).toString()) } ?: emptyList(),
            schlecht = schlechtester?.let { listOf(it.first, (Math.round(it.second * 10_000.0) / 10_000.0).toString()) } ?: emptyList(),
            qp = rp?.map { permilleValue(it) } ?: emptyList(), qs = sx?.second?.map { permilleValue(it) } ?: emptyList(),
            qm = mx?.second?.map { permilleValue(it) } ?: emptyList(), qd = dur?.first?.map { permilleValue(it) } ?: emptyList(),
        )
    }

    // ------------------------------------------------------------ Carrying forward with current prices

    // Value of a portfolio (1.0 on the purchase day, after costs) with current prices: sum of weight times index at the end of data times
    // (price today divided by closing price at the end of data), per security divided by the index on the purchase day. Securities without a
    // price on the purchase day are dropped (the weights of the others are raised). If today's price is missing or the security left before the
    // end of data (day of the final value before bis minus tolerance), the final value stays. Dividends since the end of data are missing.
    fun portfolioToday(s: Stichtag, werte: Map<String, Ende>, bis: String, kursHeute: Map<String, Double>, kosten: Double): Double? {
        val ber = s.k.indices.mapNotNull { i ->
            val a = s.ik.getOrNull(i) ?: return@mapNotNull null
            val e = werte[s.k[i]] ?: return@mapNotNull null
            if (a <= 0 || e.kurs <= 0) return@mapNotNull null
            val handelbar = LocalDate.parse(e.tag).toEpochDay() >= LocalDate.parse(bis).toEpochDay() - FinderRueckblick.KURS_ALTER_TAGE
            val faktor = kursHeute[s.k[i]]?.takeIf { handelbar && it > 0 && it.isFinite() }?.let { it / e.kurs } ?: 1.0
            e.ix * faktor / a
        }
        if (ber.isEmpty()) return null
        return ber.sum() / ber.size * (1.0 - kosten)
    }

    // a comparison line (S&P 500 TR, MSCI World) carried forward: index at the end of data times price today divided by closing price
    // at the end of data, divided by the index on the purchase day.
    fun benchmarkReturnToday(kaufIndex: Double?, ende: Ende?, kursHeute: Double?): Double? {
        if (kaufIndex == null || kaufIndex <= 0 || ende == null) return null
        val f = kursHeute?.takeIf { it > 0 && it.isFinite() && ende.kurs > 0 }?.let { it / ende.kurs } ?: 1.0
        return ende.ix * f / kaufIndex
    }

    // ------------------------------------------------------------ Metrics

    // years between purchase day and end of data
    fun yearsOf(s: Stichtag, bis: String): Double = (LocalDate.parse(bis).toEpochDay() - s.kaufTag) / 365.25

    // return per year, only from one year of holding period (otherwise null)
    fun perYear(rendite: Double?, jahre: Double): Double? =
        if (rendite == null || jahre < 1.0 || rendite <= -1.0) null else (1.0 + rendite).pow(1.0 / jahre) - 1.0

    // difference portfolio against S&P 500 TR as fractions (null without both)
    fun benchmarkDifference(s: Stichtag): Double? {
        val a = s.r.getOrNull(0) ?: return null
        val b = s.r.getOrNull(1) ?: return null
        return a - b
    }

    data class Zusammen(
        val anzahl: Int, val schlagen: Int, val mittel: Double?, val median: Double?, val mittelProJahr: Double?, val anzahlProJahr: Int,
        val schlagenProJahr: Int,
    )

    // summary over the reference dates (all, or only one phase)
    fun summarize(st: List<Stichtag>, bis: String, phase: String? = null): Zusammen {
        val l = st.filter { phase == null || it.ph == phase }
        val d = l.mapNotNull { benchmarkDifference(it) }
        val pa = l.mapNotNull { s ->
            val j = yearsOf(s, bis)
            val a = perYear(s.r.getOrNull(0), j) ?: return@mapNotNull null
            val b = perYear(s.r.getOrNull(1), j) ?: return@mapNotNull null
            a - b
        }
        val sortiert = d.sorted()
        val median = if (sortiert.isEmpty()) null else if (sortiert.size % 2 == 1) sortiert[sortiert.size / 2] else (sortiert[sortiert.size / 2 - 1] + sortiert[sortiert.size / 2]) / 2.0
        return Zusammen(d.size, d.count { it > 0 }, d.takeIf { it.isNotEmpty() }?.average(), median, pa.takeIf { it.isNotEmpty() }?.average(), pa.size, pa.count { it > 0 })
    }
}
