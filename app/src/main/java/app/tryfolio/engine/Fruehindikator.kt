package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.YearMonth

// Leading indicator per country: OECD Composite Leading Indicator (CLI, amplitude adjusted, monthly, long-term mean 100).
// Source 1: DBnomics mirror of the OECD (one query for all countries, whole history). The OECD itself
// is not queried. Source 2 as fallback: FRED (OECD series <ISO3>LOLITOAASTSAM),
// also one query for all countries. DBnomics at times lags months behind, then the newer month wins per country.
// Business cycle phase per the OECD classification: above 100 and rising expansion, above 100 and falling slowdown, below 100
// and falling downturn, below 100 and rising recovery. Direction: comparison with the previous month.
// Plus the Economic Sentiment Indicator (ESI) of the EU Commission via Eurostat (long-term mean 100).
object Fruehindikator {
    enum class Phase { AUFSCHWUNG, ABSCHWAECHUNG, ABSCHWUNG, ERHOLUNG }

    // month as "JJJJ-MM" (YYYY-MM)
    @Serializable
    data class Punkt(val monat: String, val wert: Double)

    // country (alpha-3 for the CLI, alpha-2 for the ESI) -> last months, oldest first
    @Serializable
    data class Datensatz(val abgerufen: Long = 0L, val laender: Map<String, List<Punkt>> = emptyMap())

    const val GUELTIG_MS = 24 * 3_600_000L
    const val BEHALTEN = 6

    // values older than this many months no longer count as current.
    const val MAX_ALTER_MONATE = 6

    const val FRED_ENDUNG = "LOLITOAASTSAM"

    // countries for which FRED carries current OECD CLI series (checked on 06.11.2026 with data as of 09/2026).
    val FRED_LAENDER = listOf("AUS", "BRA", "CAN", "CHN", "DEU", "ESP", "FRA", "GBR", "IDN", "IND", "ITA", "JPN", "KOR", "MEX", "TUR", "USA", "ZAF")

    const val DBNOMICS_ADRESSE = "https://api.db.nomics.world/v22/series/OECD/DSD_STES@DF_CLI?" +
        "dimensions=%7B%22MEASURE%22%3A%5B%22LI%22%5D%2C%22ADJUSTMENT%22%3A%5B%22AA%22%5D%2C%22FREQ%22%3A%5B%22M%22%5D%2C%22TRANSFORMATION%22%3A%5B%22IX%22%5D%7D" +
        "&observations=1&limit=1000&metadata=0&format=json"

    fun fredUrl(): String = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=" + FRED_LAENDER.joinToString(",") { it + FRED_ENDUNG }

    fun esiUrl(von: YearMonth): String =
        "https://ec.europa.eu/eurostat/api/dissemination/statistics/1.0/data/ei_bssi_m_r2?format=JSON&lang=EN&indic=BS-ESI-I&s_adj=SA&sinceTimePeriod=$von"

    // ---- Phase

    fun phase(wert: Double, vorher: Double): Phase =
        if (wert > 100.0) (if (wert >= vorher) Phase.AUFSCHWUNG else Phase.ABSCHWAECHUNG)
        else (if (wert >= vorher) Phase.ERHOLUNG else Phase.ABSCHWUNG)

    fun phase(reihe: List<Punkt>?): Phase? {
        if (reihe == null || reihe.size < 2) return null
        return phase(reihe[reihe.size - 1].wert, reihe[reihe.size - 2].wert)
    }

    fun monthOf(p: Punkt): YearMonth? = runCatching { YearMonth.parse(p.monat) }.getOrNull()

    // the series if its last month is not too old.
    fun currentOne(reihe: List<Punkt>?, jetzt: YearMonth): List<Punkt>? {
        val m = reihe?.lastOrNull()?.let(::monthOf) ?: return null
        return reihe.takeIf { m >= jetzt.minusMonths(MAX_ALTER_MONATE.toLong()) }
    }

    // phase of a country, only with current values.
    fun phase(d: Datensatz?, land: String, jetzt: YearMonth): Phase? = phase(currentOne(d?.laender?.get(land), jetzt))

    // how many of the countries with a current value are in a downturn (below 100 and falling).
    data class Anteil(val abschwung: Int, val mitDaten: Int)

    fun downturnShare(d: Datensatz?, jetzt: YearMonth): Anteil {
        var n = 0; var ab = 0
        for (code in d?.laender?.keys.orEmpty()) {
            val p = phase(d, code, jetzt) ?: continue
            n++
            if (p == Phase.ABSCHWUNG) ab++
        }
        return Anteil(ab, n)
    }

    // ---- Merging and age

    // per country the series with the newer last month; on a tie the first.
    fun joinTogether(a: Map<String, List<Punkt>>, b: Map<String, List<Punkt>>): Map<String, List<Punkt>> {
        val aus = LinkedHashMap<String, List<Punkt>>()
        for (code in a.keys + b.keys) {
            val x = a[code]; val y = b[code]
            aus[code] = when {
                x == null -> y!!
                y == null -> x
                (y.lastOrNull()?.monat ?: "") > (x.lastOrNull()?.monat ?: "") -> y
                else -> x
            }
        }
        return aus
    }

    // newest month across all countries
    fun mostRecentMonth(laender: Map<String, List<Punkt>>): YearMonth? = laender.values.mapNotNull { it.lastOrNull()?.let(::monthOf) }.maxOrNull()

    fun freshOne(laender: Map<String, List<Punkt>>, jetzt: YearMonth): Boolean =
        mostRecentMonth(laender)?.let { it >= jetzt.minusMonths(2) } == true

    fun isOutdated(d: Datensatz?, jetzt: Long): Boolean = d == null || jetzt - d.abgerufen >= GUELTIG_MS || jetzt < d.abgerufen

    private val json = Json { ignoreUnknownKeys = true }

    fun writeOut(d: Datensatz): String = json.encodeToString(Datensatz.serializer(), d)
    fun parseStoredState(text: String): Datensatz? = runCatching { json.decodeFromString(Datensatz.serializer(), text) }.getOrNull()
        ?.takeIf { it.laender.isNotEmpty() }

    // ---- Reading

    // DBnomics: {"series":{"docs":[{"dimensions":{"REF_AREA":"DEU"},"period":["2026-04",...],"value":[100.8,...]},...]}}.
    // gueltig: the country codes (alpha-3) of the map; groups such as G7 or A5M are dropped. Missing values ("NA") are dropped.
    fun parseDbnomics(text: String, gueltig: Set<String>): Map<String, List<Punkt>>? {
        val docs = runCatching { json.parseToJsonElement(text).jsonObject["series"]?.jsonObject?.get("docs")?.jsonArray }.getOrNull() ?: return null
        val aus = LinkedHashMap<String, List<Punkt>>()
        for (e in docs) {
            val o = e as? JsonObject ?: continue
            val code = (o["dimensions"] as? JsonObject)?.get("REF_AREA")?.jsonPrimitive?.content ?: continue
            if (code !in gueltig) continue
            val perioden = o["period"] as? JsonArray ?: continue
            val werte = o["value"] as? JsonArray ?: continue
            val reihe = perioden.indices.mapNotNull { i ->
                val m = (perioden[i] as? JsonPrimitive)?.content?.take(7) ?: return@mapNotNull null
                val w = (werte.getOrNull(i) as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: return@mapNotNull null
                Punkt(m, w)
            }.sortedBy { it.monat }.takeLast(BEHALTEN)
            if (reihe.isNotEmpty()) aus[code] = reihe
        }
        return aus.takeIf { it.isNotEmpty() }
    }

    // FRED CSV with several series: header "observation_date,DEULOLITOAASTSAM,...", then first of the month and values (empty = missing).
    fun parseFredByCountry(csv: String): Map<String, List<Punkt>>? {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (zeilen.size < 2) return null
        val kopf = zeilen[0].split(',').map { it.trim() }
        val codes = kopf.map { c -> if (c.endsWith(FRED_ENDUNG) && c.length == 3 + FRED_ENDUNG.length) c.take(3) else null }
        val spalten = HashMap<String, MutableList<Punkt>>()
        for (z in zeilen.drop(1)) {
            val f = z.split(',')
            val monat = f.getOrNull(0)?.trim()?.take(7)?.takeIf { it.length == 7 && it[4] == '-' } ?: continue
            for (i in 1 until minOf(f.size, codes.size)) {
                val c = codes[i] ?: continue
                val w = f[i].trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                spalten.getOrPut(c) { ArrayList() } += Punkt(monat, w)
            }
        }
        val aus = spalten.mapValues { (_, l) -> l.distinctBy { it.monat }.sortedBy { it.monat }.takeLast(BEHALTEN) }.filterValues { it.isNotEmpty() }
        return aus.takeIf { it.isNotEmpty() }
    }

    // Eurostat ESI (JSON-stat 2.0): dimensions id/size, countries under dimension.geo.category.index, values flat by index.
    // Result per country (alpha-2, Greece EL -> GR); groups such as EU27_2020 or EA20 are dropped.
    fun parseEsi(text: String): Map<String, List<Punkt>>? {
        val w = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val ids = (w["id"] as? JsonArray)?.map { it.jsonPrimitive.content } ?: return null
        val groessen = (w["size"] as? JsonArray)?.map { it.jsonPrimitive.intOrNull ?: return null } ?: return null
        val dim = w["dimension"] as? JsonObject ?: return null
        val werte = w["value"] as? JsonObject ?: return null
        fun index(name: String): Map<String, Int>? =
            ((dim[name] as? JsonObject)?.get("category") as? JsonObject)?.get("index")?.let { it as? JsonObject }
                ?.mapValues { it.value.jsonPrimitive.intOrNull ?: return null }
        val geo = index("geo") ?: return null
        val zeit = index("time") ?: return null
        val gi = ids.indexOf("geo"); val ti = ids.indexOf("time")
        if (gi < 0 || ti < 0 || ids.size != groessen.size) return null
        val schritt = IntArray(ids.size)
        var s = 1
        for (i in ids.indices.reversed()) { schritt[i] = s; s *= groessen[i] }
        val monate = zeit.entries.sortedBy { it.value }
        val aus = LinkedHashMap<String, List<Punkt>>()
        for ((code, g) in geo) {
            val land = if (code == "EL") "GR" else code
            if (land.length != 2 || land.startsWith("EA") || land == "EU") continue
            val reihe = monate.mapNotNull { (m, t) ->
                val v = (werte[(g * schritt[gi] + t * schritt[ti]).toString()] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                Punkt(m, v)
            }
            if (reihe.isNotEmpty()) aus[land] = reihe.takeLast(BEHALTEN)
        }
        return aus.takeIf { it.isNotEmpty() }
    }
}
