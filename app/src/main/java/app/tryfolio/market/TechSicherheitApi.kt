package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

// Cybersecurity and developer usage:
// 1. CISA Known Exploited Vulnerabilities (US government, public domain, without a key): actively exploited vulnerabilities per vendor.
// 2. NIST NVD CVE API 2.0 (public domain, possible without a key, with few fetches per minute): number of CVEs per keyword.
// 3. npm downloads (api.npmjs.org) and PyPI Stats (pypistats.org): downloads of the last 30 days per package, a measure of the
//    adoption of a developer product (MongoDB, Snowflake, Elastic and others).
// 4. PeeringDB: number of reported data centres (facilities) per country.
object TechSicherheitApi {

    const val KEV_QUELLE = "CISA Known Exploited Vulnerabilities Catalog"
    const val NVD_QUELLE = "NIST National Vulnerability Database"
    const val NPM_QUELLE = "npm"
    const val PYPI_QUELLE = "PyPI Stats"
    const val PEERINGDB_QUELLE = "PeeringDB"

    const val KEV_ADRESSE = "https://www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json"

    private const val KEV_CACHE_MS = 6L * 3_600_000L
    private const val ZAHL_CACHE_MS = 12L * 3_600_000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val api by lazy { MarketApi() }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    data class Luecke(val cve: String, val hersteller: String, val produkt: String, val name: String, val aufgenommen: String)

    data class Downloads(val oekosystem: String, val paket: String, val letzte30Tage: Long)

    // Vendor and product in CISA are written freely („Hewlett Packard Enterprise (HPE)“); the search is case-insensitive
    // as a substring, the search text must have at least three characters (otherwise „co“ matches everything).
    fun filterKev(text: String, suche: String): List<Luecke> = runCatching {
        val s = suche.trim().lowercase()
        if (s.length < 3) return emptyList()
        val liste = json.parseToJsonElement(text).jsonObject["vulnerabilities"] as? JsonArray ?: return emptyList()
        liste.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun f(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
            val hersteller = f("vendorProject")
            val produkt = f("product")
            if (!hersteller.lowercase().contains(s) && !produkt.lowercase().contains(s)) return@mapNotNull null
            val cve = f("cveID").ifBlank { return@mapNotNull null }
            Luecke(cve, hersteller, produkt, f("vulnerabilityName"), f("dateAdded"))
        }.sortedWith(compareByDescending<Luecke> { it.aufgenommen }.thenBy { it.cve })
    }.getOrDefault(emptyList())

    // Total number of entries in the catalogue (field count, otherwise the length of the list).
    fun kevCount(text: String): Int? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        o["count"]?.jsonPrimitive?.intOrNull ?: (o["vulnerabilities"] as? JsonArray)?.size
    }.getOrNull()

    fun parseNvdCount(text: String): Int? = runCatching {
        json.parseToJsonElement(text).jsonObject["totalResults"]?.jsonPrimitive?.intOrNull
    }.getOrNull()

    // npm: {"downloads":1124330522,"start":"...","end":"...","package":"react"}
    fun parseNpm(text: String): Downloads? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val d = o["downloads"]?.jsonPrimitive?.longOrNull ?: return null
        Downloads("npm", o["package"]?.jsonPrimitive?.contentOrNull.orEmpty(), d)
    }.getOrNull()

    // PyPI Stats: {"data":{"last_day":...,"last_month":...,"last_week":...},"package":"torch","type":"recent_downloads"}
    fun parsePypi(text: String): Downloads? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val d = (o["data"] as? JsonObject)?.get("last_month")?.jsonPrimitive?.longOrNull ?: return null
        Downloads("PyPI", o["package"]?.jsonPrimitive?.contentOrNull.orEmpty(), d)
    }.getOrNull()

    // PeeringDB: {"data":[{"id":58,...}, ...],"meta":{}}; the number of entries is the number of data centres. Without
    // limit PeeringDB returns all of them; the app asks only for the field id.
    fun parsePeeringCount(text: String): Int? = runCatching {
        (json.parseToJsonElement(text).jsonObject["data"] as? JsonArray)?.size
    }.getOrNull()

    // Package names: npm allows scopes („@aws-sdk/client-s3“); anything other than letters, digits and . _ - @ / is rejected,
    // so that no path from the input gets into the address.
    private val PAKET = Regex("^(@[a-z0-9][a-z0-9._-]*/)?[a-z0-9][a-z0-9._-]*$")
    fun isValidPackageName(name: String): Boolean = name.length in 1..214 && PAKET.matches(name.trim().lowercase())

    fun npmStatsUrl(paket: String): String? =
        paket.trim().lowercase().takeIf { isValidPackageName(it) }?.let { "https://api.npmjs.org/downloads/point/last-month/" + it.replace("/", "%2F") }

    fun pypiStatsUrl(paket: String): String? =
        paket.trim().lowercase().takeIf { isValidPackageName(it) && !it.startsWith("@") && '/' !in it }?.let { "https://pypistats.org/api/packages/$it/recent" }

    fun nvdSearchUrl(stichwort: String): String? =
        stichwort.trim().takeIf { it.length >= 3 }?.let { "https://services.nvd.nist.gov/rest/json/cves/2.0?keywordSearch=" + java.net.URLEncoder.encode(it, "UTF-8") + "&resultsPerPage=1" }

    fun peeringDbUrl(iso2: String): String? =
        iso2.trim().uppercase().takeIf { it.matches(Regex("[A-Z]{2}")) }?.let { "https://www.peeringdb.com/api/fac?country=$it&fields=id" }

    private class Eintrag<T>(val zeit: Long, val wert: T)
    @Volatile private var kevCache: Eintrag<String>? = null
    private val zahlCache = java.util.concurrent.ConcurrentHashMap<String, Eintrag<Long>>()

    private suspend fun fetchOrGet(url: String, max: Int): String? = runCatching { api.buildRequest(url, kopf, max = max).takeIf { it.ok }?.text }.getOrNull()

    // The catalogue has around 1,800 entries (around 1.3 MB); it is kept in memory for six hours.
    suspend fun kevFor(suche: String): List<Luecke> {
        val jetzt = System.currentTimeMillis()
        val text = kevCache?.takeIf { jetzt - it.zeit < KEV_CACHE_MS }?.wert
            ?: fetchOrGet(KEV_ADRESSE, 4_000_000)?.also { kevCache = Eintrag(jetzt, it) }
            ?: kevCache?.wert
            ?: return emptyList()
        return filterKev(text, suche)
    }

    private suspend fun numberFrom(schluessel: String, url: String?, lesen: (String) -> Long?): Long? {
        if (url == null) return null
        val jetzt = System.currentTimeMillis()
        zahlCache[schluessel]?.takeIf { jetzt - it.zeit < ZAHL_CACHE_MS }?.let { return it.wert }
        val w = fetchOrGet(url, 400_000)?.let(lesen)
        if (w != null) zahlCache[schluessel] = Eintrag(jetzt, w)
        return w ?: zahlCache[schluessel]?.wert
    }

    suspend fun loadNpmDownloads(paket: String): Downloads? =
        numberFrom("npm:" + paket.lowercase(), npmStatsUrl(paket)) { parseNpm(it)?.letzte30Tage }?.let { Downloads("npm", paket, it) }

    suspend fun loadPypiDownloads(paket: String): Downloads? =
        numberFrom("pypi:" + paket.lowercase(), pypiStatsUrl(paket)) { parsePypi(it)?.letzte30Tage }?.let { Downloads("PyPI", paket, it) }

    suspend fun nvdCount(stichwort: String): Int? =
        numberFrom("nvd:" + stichwort.lowercase(), nvdSearchUrl(stichwort)) { parseNvdCount(it)?.toLong() }?.toInt()

    suspend fun dataCenterCount(iso2: String): Int? =
        numberFrom("peering:" + iso2.uppercase(), peeringDbUrl(iso2)) { parsePeeringCount(it)?.toLong() }?.toInt()
}
