package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.YearMonth
import java.time.ZoneOffset

// Purchasing power: a portfolio curve adjusted for inflation. Euros with the Harmonised Index of Consumer Prices of the
// euro area (ECB Data Portal, data set HICP, successor of ICP since February 2026), dollars with the US consumer price index
// (CPI-U not seasonally adjusted, FRED of the Federal Reserve Bank of St. Louis, otherwise the BLS interface).
// Monthly values apply to the middle of the month and are spread linearly over the days in between; after the last month
// its value stays.
object Kaufkraft {

    private const val DAY = 86_400_000L

    const val EZB = "https://data-api.ecb.europa.eu/service/data/HICP/M.U2.N.000000.4D0.INX?format=csvdata&startPeriod=2000-01&detail=dataonly"
    const val FRED = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=CPIAUCNS&cosd=2000-01-01"
    // US consumer prices (CPI-U, seasonally adjusted) since 1947, for the real total return over long periods
    const val FRED_USA = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=CPIAUCSL&cosd=1947-01-01"
    // Without a key the BLS interface delivers the last three years.
    const val BLS = "https://api.bls.gov/publicAPI/v1/timeseries/data/CUUR0000SA0"

    // A monthly value, m in the format 2026-09.
    @Serializable
    data class Monat(val m: String, val w: Double)

    // Stored series with the time of the last successful fetch; bls: last fetch from the BLS (0: never),
    // for the mandatory notice with retrieval date.
    @Serializable
    data class Reihe(val stand: Long = 0L, val monate: List<Monat> = emptyList(), val bls: Long = 0L)

    @Serializable
    data class Datei(val eur: Reihe = Reihe(), val usd: Reihe = Reihe())

    // Reload at most once a day.
    fun isOutdated(r: Reihe, jetzt: Long): Boolean = r.monate.isEmpty() || jetzt - r.stand >= DAY || jetzt < r.stand

    // A CSV line with fields in quotation marks (comments of the ECB contain commas).
    private fun fieldsOf(zeile: String): List<String> {
        val aus = ArrayList<String>()
        val sb = StringBuilder()
        var inZitat = false
        var i = 0
        while (i < zeile.length) {
            val c = zeile[i]
            when {
                c == '"' && inZitat && i + 1 < zeile.length && zeile[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> inZitat = !inZitat
                c == ',' && !inZitat -> { aus += sb.toString(); sb.setLength(0) }
                else -> sb.append(c)
            }
            i++
        }
        aus += sb.toString()
        return aus
    }

    private fun validated(m: String): Boolean = Regex("""\d{4}-\d{2}""").matches(m)

    // CSV of the ECB Data Portal: columns TIME_PERIOD (2026-09) and OBS_VALUE.
    fun parseEcbIndex(csv: String): List<Monat> {
        val zeilen = csv.lines().filter { it.isNotBlank() }
        if (zeilen.size < 2) return emptyList()
        val kopf = fieldsOf(zeilen[0]).map { it.trim() }
        val iZeit = kopf.indexOf("TIME_PERIOD")
        val iWert = kopf.indexOf("OBS_VALUE")
        if (iZeit < 0 || iWert < 0) return emptyList()
        return zeilen.drop(1).mapNotNull { z ->
            val f = fieldsOf(z)
            val m = f.getOrNull(iZeit)?.trim()?.takeIf(::validated) ?: return@mapNotNull null
            val w = f.getOrNull(iWert)?.trim()?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            Monat(m, w)
        }.distinctBy { it.m }.sortedBy { it.m }
    }

    // CSV of FRED: observation_date (2026-09-01) and value; missing values are shown as a dot.
    fun parseFredSeries(csv: String): List<Monat> =
        csv.lines().drop(1).mapNotNull { z ->
            val f = z.split(',')
            val m = f.getOrNull(0)?.trim()?.take(7)?.takeIf(::validated) ?: return@mapNotNull null
            val w = f.getOrNull(1)?.trim()?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            Monat(m, w)
        }.distinctBy { it.m }.sortedBy { it.m }

    // JSON of the BLS: Results.series[0].data with year, period (M01 to M12, M13 = annual average) and value.
    fun parseBls(json: String): List<Monat> {
        val wurzel = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
        val reihe = ((wurzel["Results"] as? JsonObject)?.get("series") as? JsonArray)?.firstOrNull() as? JsonObject ?: return emptyList()
        return (reihe["data"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val jahr = (o["year"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val periode = (o["period"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            if (!Regex("M(0[1-9]|1[0-2])").matches(periode)) return@mapNotNull null
            val w = (o["value"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            Monat("$jahr-${periode.drop(1)}", w)
        }.distinctBy { it.m }.sortedBy { it.m }
    }

    // Lay new monthly values over the old ones (new ones win), e.g. if only the last years were loaded.
    fun joinTogether(alt: List<Monat>, neu: List<Monat>): List<Monat> =
        (alt.associateBy { it.m } + neu.associateBy { it.m }).values.sortedBy { it.m }

    // Middle of the month in ms (UTC).
    private fun middleOf(m: String): Long {
        val ym = YearMonth.parse(m)
        return ym.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() + ym.lengthOfMonth() * DAY / 2
    }

    // Support points (time, index value), oldest first.
    class Index(monate: List<Monat>) {
        private val t = monate.map { middleOf(it.m) }.toLongArray()
        private val w = monate.map { it.w }.toDoubleArray()

        // Start of the first month in ms.
        private val beginn: Long = monate.firstOrNull()?.let { YearMonth.parse(it.m).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() } ?: 0L

        val leer: Boolean get() = t.isEmpty()

        // Index value at the time ms: before the first mid-month (in the first month) its value, before the first month
        // null; linear between two mid-months; after the last one the last value.
        fun valueFor(ms: Long): Double? {
            if (t.isEmpty() || ms < beginn) return null
            if (ms <= t[0]) return w[0]
            if (ms >= t[t.size - 1]) return w[w.size - 1]
            var lo = 0
            var hi = t.size - 1
            while (hi - lo > 1) {
                val mid = (lo + hi) ushr 1
                if (t[mid] <= ms) lo = mid else hi = mid
            }
            val f = (ms - t[lo]).toDouble() / (t[hi] - t[lo]).toDouble()
            return w[lo] + (w[hi] - w[lo]) * f
        }
    }

    // Real curve: every value divided by the price increase since the first point. Points before the start of the
    // index are dropped; null if fewer than two remain.
    fun realValue(punkte: List<Pair<Long, Double>>, index: Index): List<Pair<Long, Double>>? {
        val mit = punkte.mapNotNull { (t, v) -> index.valueFor(t)?.let { Triple(t, v, it) } }
        if (mit.size < 2) return null
        val basis = mit.first().third
        return mit.map { (t, v, p) -> t to v * basis / p }
    }

    // Comparison over a period, all as a fraction (0.05 = 5 %).
    data class Vergleich(val nominal: Double, val real: Double, val inflation: Double)

    // From the first to the last point of the curve punkte (values like an index, e.g. 100 = start).
    fun comparisonOf(punkte: List<Pair<Long, Double>>, index: Index): Vergleich? {
        if (punkte.size < 2) return null
        val (t0, v0) = punkte.first()
        val (t1, v1) = punkte.last()
        val p0 = index.valueFor(t0) ?: return null
        val p1 = index.valueFor(t1) ?: return null
        if (!(v0 > 0) || !(p0 > 0)) return null
        val nominal = v1 / v0 - 1.0
        val inflation = p1 / p0 - 1.0
        return Vergleich(nominal, (1.0 + nominal) / (1.0 + inflation) - 1.0, inflation)
    }
}
