package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

// Cybersicherheit und Entwickler-Nutzung:
// 1. CISA Known Exploited Vulnerabilities (US-Regierung, gemeinfrei, ohne Schluessel): aktiv ausgenutzte Luecken je Hersteller.
// 2. NIST NVD CVE API 2.0 (gemeinfrei, ohne Schluessel moeglich, mit wenigen Abrufen je Minute): Zahl der CVE je Stichwort.
// 3. npm-Downloads (api.npmjs.org) und PyPI Stats (pypistats.org): Downloads der letzten 30 Tage je Paket, ein Mass fuer die
//    Verbreitung eines Entwicklerprodukts (MongoDB, Snowflake, Elastic und andere).
// 4. PeeringDB: Zahl der gemeldeten Rechenzentren (Facilities) je Land.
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

    // Hersteller und Produkt der CISA stehen frei geschrieben („Hewlett Packard Enterprise (HPE)“); gesucht wird ohne
    // Gross- und Kleinschreibung als Teilwort, der Suchtext muss mindestens drei Zeichen haben (sonst trifft „co“ alles).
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

    // Gesamtzahl der Eintraege des Katalogs (Feld count, sonst die Laenge der Liste).
    fun anzahlKev(text: String): Int? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        o["count"]?.jsonPrimitive?.intOrNull ?: (o["vulnerabilities"] as? JsonArray)?.size
    }.getOrNull()

    fun parseNvdAnzahl(text: String): Int? = runCatching {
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

    // PeeringDB: {"data":[{"id":58,...}, ...],"meta":{}}; die Zahl der Eintraege ist die Zahl der Rechenzentren. Ohne
    // limit liefert PeeringDB alle; die App fragt nur das Feld id.
    fun parsePeeringAnzahl(text: String): Int? = runCatching {
        (json.parseToJsonElement(text).jsonObject["data"] as? JsonArray)?.size
    }.getOrNull()

    // Paketnamen: npm erlaubt Bereiche („@aws-sdk/client-s3“); alles andere als Buchstaben, Ziffern und . _ - @ / wird abgelehnt,
    // damit kein Pfad aus der Eingabe in die Adresse gelangt.
    private val PAKET = Regex("^(@[a-z0-9][a-z0-9._-]*/)?[a-z0-9][a-z0-9._-]*$")
    fun paketGueltig(name: String): Boolean = name.length in 1..214 && PAKET.matches(name.trim().lowercase())

    fun npmAdresse(paket: String): String? =
        paket.trim().lowercase().takeIf { paketGueltig(it) }?.let { "https://api.npmjs.org/downloads/point/last-month/" + it.replace("/", "%2F") }

    fun pypiAdresse(paket: String): String? =
        paket.trim().lowercase().takeIf { paketGueltig(it) && !it.startsWith("@") && '/' !in it }?.let { "https://pypistats.org/api/packages/$it/recent" }

    fun nvdAdresse(stichwort: String): String? =
        stichwort.trim().takeIf { it.length >= 3 }?.let { "https://services.nvd.nist.gov/rest/json/cves/2.0?keywordSearch=" + java.net.URLEncoder.encode(it, "UTF-8") + "&resultsPerPage=1" }

    fun peeringAdresse(iso2: String): String? =
        iso2.trim().uppercase().takeIf { it.matches(Regex("[A-Z]{2}")) }?.let { "https://www.peeringdb.com/api/fac?country=$it&fields=id" }

    private class Eintrag<T>(val zeit: Long, val wert: T)
    @Volatile private var kevCache: Eintrag<String>? = null
    private val zahlCache = java.util.concurrent.ConcurrentHashMap<String, Eintrag<Long>>()

    private suspend fun holen(url: String, max: Int): String? = runCatching { api.anfrage(url, kopf, max = max).takeIf { it.ok }?.text }.getOrNull()

    // Der Katalog hat rund 1.800 Eintraege (rund 1,3 MB); er wird sechs Stunden lang im Speicher gehalten.
    suspend fun kevFuer(suche: String): List<Luecke> {
        val jetzt = System.currentTimeMillis()
        val text = kevCache?.takeIf { jetzt - it.zeit < KEV_CACHE_MS }?.wert
            ?: holen(KEV_ADRESSE, 4_000_000)?.also { kevCache = Eintrag(jetzt, it) }
            ?: kevCache?.wert
            ?: return emptyList()
        return filterKev(text, suche)
    }

    private suspend fun zahl(schluessel: String, url: String?, lesen: (String) -> Long?): Long? {
        if (url == null) return null
        val jetzt = System.currentTimeMillis()
        zahlCache[schluessel]?.takeIf { jetzt - it.zeit < ZAHL_CACHE_MS }?.let { return it.wert }
        val w = holen(url, 400_000)?.let(lesen)
        if (w != null) zahlCache[schluessel] = Eintrag(jetzt, w)
        return w ?: zahlCache[schluessel]?.wert
    }

    suspend fun npmLaden(paket: String): Downloads? =
        zahl("npm:" + paket.lowercase(), npmAdresse(paket)) { parseNpm(it)?.letzte30Tage }?.let { Downloads("npm", paket, it) }

    suspend fun pypiLaden(paket: String): Downloads? =
        zahl("pypi:" + paket.lowercase(), pypiAdresse(paket)) { parsePypi(it)?.letzte30Tage }?.let { Downloads("PyPI", paket, it) }

    suspend fun nvdAnzahl(stichwort: String): Int? =
        zahl("nvd:" + stichwort.lowercase(), nvdAdresse(stichwort)) { parseNvdAnzahl(it)?.toLong() }?.toInt()

    suspend fun rechenzentren(iso2: String): Int? =
        zahl("peering:" + iso2.uppercase(), peeringAdresse(iso2)) { parsePeeringAnzahl(it)?.toLong() }?.toInt()
}
