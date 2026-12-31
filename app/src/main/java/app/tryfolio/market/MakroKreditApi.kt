package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Government debt and credit cycle:
// 1. U.S. Treasury Fiscal Data, Debt to the Penny (public domain, without key).
// 2. BIS Stats API v2, dataflow WS_CREDIT_GAP: credit-to-GDP ratio, trend and gap of the private sector per country
//    (Basel III early warning indicator; BIS statistics with source credit, without key).
// All fetches go through MarketApi (time limits, one gate per host). The reading functions are pure and without network.
object MakroKreditApi {

    const val SCHULDEN_QUELLE = "U.S. Department of the Treasury, Fiscal Data"
    const val SCHULDEN_SEITE = "https://fiscaldata.treasury.gov/datasets/debt-to-the-penny/"
    const val BIS_QUELLE = "Bank for International Settlements, Credit-to-GDP gaps"
    const val BIS_SEITE = "https://data.bis.org/topics/CREDIT_GAPS"

    const val SCHULDEN_ADRESSE =
        "https://api.fiscaldata.treasury.gov/services/api/fiscal_service/v2/accounting/od/debt_to_penny?sort=-record_date&page[size]=30"
    private const val BIS_BASIS = "https://stats.bis.org/api/v2/data/dataflow/BIS/WS_CREDIT_GAP/1.0/"

    private const val CACHE_MS = 6L * 3_600_000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val api by lazy { MarketApi() }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    // Total and publicly held federal debt of the USA in billions of dollars.
    data class SchuldenPunkt(val datum: String, val gesamtMrd: Double, val oeffentlichMrd: Double?)

    // Credit-to-GDP of the private non-financial sector per country and quarter, in percent of GDP (ratio, trend) and in
    // percentage points (gap = ratio minus trend). From a gap of 10 points the Basel Committee warns (the buffer for the
    // countercyclical capital buffer starts at 2).
    data class KreditPunkt(val land: String, val periode: String, val quotePct: Double?, val trendPct: Double?, val lueckePct: Double?)

    const val LUECKE_WARNUNG = 10.0

    // Series identifier CG_DTYPE of the BIS: A = ratio, B = trend, C = gap.
    private const val ART_QUOTE = "A"
    private const val ART_TREND = "B"
    private const val ART_LUECKE = "C"

    // Debt to the Penny: amounts come as text in dollars, newest day first. Returns ascending by date.
    fun parseDebt(text: String): List<SchuldenPunkt> = runCatching {
        val daten = json.parseToJsonElement(text).jsonObject["data"] as? JsonArray ?: return emptyList()
        daten.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val datum = o["record_date"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val gesamt = o["tot_pub_debt_out_amt"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
            val oeff = o["debt_held_public_amt"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
            SchuldenPunkt(datum, gesamt / 1e9, oeff?.div(1e9))
        }.sortedBy { it.datum }
    }.getOrDefault(emptyList())

    // BIS response in SDMX-JSON (version 1): data.structure.dimensions.{series,observation}, data.dataSets[0].series.
    // The key of a series is "i:j:k:l:m" (positions in the series dimensions), that of an observation the position in
    // the time dimension. One series per country and type (ratio, trend, gap); the types are merged per country and quarter,
    // otherwise three values with the same identifier would stand side by side.
    fun parseCreditGap(text: String): List<KreditPunkt> = runCatching {
        val root = json.parseToJsonElement(text).jsonObject
        val data = root["data"] as? JsonObject ?: root
        val struktur = data["structure"] as? JsonObject
            ?: (data["structures"] as? JsonArray)?.firstOrNull() as? JsonObject
            ?: return emptyList()
        val dims = struktur["dimensions"] as? JsonObject ?: return emptyList()
        val reihenDim = dims["series"] as? JsonArray ?: return emptyList()
        val zeitDim = (dims["observation"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return emptyList()
        fun valuesOf(d: JsonObject): List<String> =
            (d["values"] as? JsonArray).orEmpty().map { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty() }
        val landIdx = reihenDim.indexOfFirst { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull == "BORROWERS_CTY" }
        val artIdx = reihenDim.indexOfFirst { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull == "CG_DTYPE" }
        if (landIdx < 0 || artIdx < 0) return emptyList()
        val laender = valuesOf(reihenDim[landIdx].jsonObject)
        val arten = valuesOf(reihenDim[artIdx].jsonObject)
        val zeiten = valuesOf(zeitDim)
        val reihen = (data["dataSets"] as? JsonArray)?.firstOrNull()?.jsonObject?.get("series") as? JsonObject ?: return emptyList()
        val sammlung = LinkedHashMap<Pair<String, String>, DoubleArray>()
        for ((schluessel, reihe) in reihen) {
            val teile = schluessel.split(':')
            val land = laender.getOrNull(teile.getOrNull(landIdx)?.toIntOrNull() ?: continue).orEmpty()
            val art = arten.getOrNull(teile.getOrNull(artIdx)?.toIntOrNull() ?: continue).orEmpty()
            val slot = when (art) { ART_QUOTE -> 0; ART_TREND -> 1; ART_LUECKE -> 2; else -> continue }
            val beob = (reihe as? JsonObject)?.get("observations") as? JsonObject ?: continue
            for ((pos, wert) in beob) {
                val periode = zeiten.getOrNull(pos.toIntOrNull() ?: continue).orEmpty()
                val zahl = (wert as? JsonArray)?.firstOrNull()?.jsonPrimitive?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() } ?: continue
                if (land.isBlank() || periode.isBlank() || !zahl.isFinite()) continue
                sammlung.getOrPut(land to periode) { DoubleArray(3) { Double.NaN } }[slot] = zahl
            }
        }
        sammlung.map { (k, v) ->
            KreditPunkt(k.first, k.second, v[0].takeUnless { it.isNaN() }, v[1].takeUnless { it.isNaN() }, v[2].takeUnless { it.isNaN() })
        }.sortedWith(compareBy({ it.land }, { it.periode }))
    }.getOrDefault(emptyList())

    // The latest point per country with a gap.
    fun latestPerCountry(punkte: List<KreditPunkt>): List<KreditPunkt> =
        punkte.filter { it.lueckePct != null }.groupBy { it.land }.mapNotNull { (_, l) -> l.maxByOrNull { it.periode } }
            .sortedByDescending { it.lueckePct }

    // Whether the gap is above the warning threshold of the Basel Committee.
    fun isCreditWarning(p: KreditPunkt): Boolean = (p.lueckePct ?: return false) >= LUECKE_WARNUNG

    // BIS key: Q.<countries>.P.A.<types> (quarterly, private sector, all lenders, ratio/trend/gap).
    fun creditUrl(laender: List<String>, letzte: Int = 4): String {
        val l = laender.map { it.trim().uppercase() }.filter { it.matches(Regex("[A-Z]{2}")) }.distinct().joinToString("+")
        return BIS_BASIS + "Q." + l + ".P.A.A+B+C?lastNObservations=" + letzte.coerceIn(1, 40) + "&format=sdmx-json"
    }

    private class Eintrag<T>(val zeit: Long, val wert: T)
    @Volatile private var schuldenCache: Eintrag<List<SchuldenPunkt>>? = null
    private val kreditCache = java.util.concurrent.ConcurrentHashMap<String, Eintrag<List<KreditPunkt>>>()

    suspend fun loadDebt(): List<SchuldenPunkt> {
        val jetzt = System.currentTimeMillis()
        schuldenCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val liste = runCatching { api.buildRequest(SCHULDEN_ADRESSE, kopf, max = 200_000).takeIf { it.ok }?.text }.getOrNull()
            ?.let(::parseDebt).orEmpty()
        if (liste.isNotEmpty()) schuldenCache = Eintrag(jetzt, liste)
        return liste.ifEmpty { schuldenCache?.wert.orEmpty() }
    }

    suspend fun loadCredit(laender: List<String>): List<KreditPunkt> {
        if (laender.isEmpty()) return emptyList()
        val url = creditUrl(laender)
        val jetzt = System.currentTimeMillis()
        kreditCache[url]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val liste = runCatching { api.buildRequest(url, kopf, max = 600_000).takeIf { it.ok }?.text }.getOrNull()
            ?.let(::parseCreditGap).orEmpty()
        if (liste.isNotEmpty()) kreditCache[url] = Eintrag(jetzt, liste)
        return liste.ifEmpty { kreditCache[url]?.wert.orEmpty() }
    }
}
