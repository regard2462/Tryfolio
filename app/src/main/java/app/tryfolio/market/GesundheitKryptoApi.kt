package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Drug shortages and crypto governance:
// 1. openFDA Drug Shortages (CC0, without a key, 1.000 fetches per day per IP): shortages per manufacturer. The query uses the
//    field company_name (openFDA has no search without field names).
// 2. DefiLlama Hacks (without a key): security incidents in crypto protocols, amount in dollars, time in Unix seconds.
// 3. Snapshot Hub (GraphQL, without a key): votes of a DAO. The space name (for example „aavedao.eth“) comes from the
//    caller, there is no default space.
object GesundheitKryptoApi {

    const val FDA_QUELLE = "U.S. Food and Drug Administration, openFDA Drug Shortages"
    const val HACKS_QUELLE = "DefiLlama, Hacks"
    const val SNAPSHOT_QUELLE = "Snapshot"

    const val HACKS_ADRESSE = "https://api.llama.fi/hacks"
    const val SNAPSHOT_ADRESSE = "https://hub.snapshot.org/graphql"

    private const val CACHE_MS = 6L * 3_600_000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val api by lazy { MarketApi() }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    // status: Current (ongoing shortage), To Be Discontinued, Resolved. datum in the format YYYY-MM-DD (the FDA delivers MM/DD/YYYY).
    data class Engpass(val wirkstoff: String, val status: String, val firma: String, val datum: String?, val grund: String?) {
        val laufend: Boolean get() = status.equals("Current", ignoreCase = true)
    }

    data class Vorfall(val name: String, val datum: String, val schadenUsd: Double?, val art: String, val ketten: List<String>, val bruecke: Boolean)

    data class Abstimmung(val id: String, val raum: String, val titel: String, val status: String, val stimmen: Int)

    // MM/DD/YYYY to YYYY-MM-DD; everything else stays null.
    internal fun parseFdaDate(roh: String?): String? {
        val t = roh?.trim().orEmpty().split('/')
        if (t.size != 3) return null
        val m = t[0].toIntOrNull() ?: return null
        val d = t[1].toIntOrNull() ?: return null
        val j = t[2].toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31 || j !in 1900..2200) return null
        return "%04d-%02d-%02d".format(j, m, d)
    }

    fun parseShortages(text: String): List<Engpass> = runCatching {
        val arr = json.parseToJsonElement(text).jsonObject["results"] as? JsonArray ?: return emptyList()
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun f(k: String) = o[k]?.jsonPrimitive?.contentOrNull
            val wirkstoff = f("generic_name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Engpass(wirkstoff, f("status").orEmpty(), f("company_name").orEmpty(), parseFdaDate(f("update_date")), f("shortage_reason")?.takeIf { it.isNotBlank() })
        }
    }.getOrDefault(emptyList())

    // Company name in quotation marks as search value; quotation marks and backslashes in the name are dropped.
    fun shortageUrl(firma: String, limit: Int = 100): String? {
        val n = firma.replace("\"", " ").replace("\\", " ").trim()
        if (n.length < 3) return null
        return "https://api.fda.gov/drug/shortages.json?search=" + java.net.URLEncoder.encode("company_name:\"$n\"", "UTF-8") + "&limit=" + limit.coerceIn(1, 1000)
    }

    // Only the entries whose manufacturer name matches the company (Fda.passt knows subsidiaries such as Hospira at Pfizer).
    fun onlyCompany(liste: List<Engpass>, firma: String): List<Engpass> {
        val namen = Fda.namesOf(firma)
        return liste.filter { Fda.fitsTo(it.firma, namen) }
    }

    fun parseHacks(text: String): List<Vorfall> = runCatching {
        val arr = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val sek = o["date"]?.jsonPrimitive?.let { it.contentOrNull?.toDoubleOrNull() }?.toLong() ?: return@mapNotNull null
            val ketten = when (val c = o["chain"]) {
                is JsonArray -> c.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                is JsonPrimitive -> listOfNotNull(c.contentOrNull)
                else -> emptyList()
            }
            Vorfall(
                name = name,
                datum = java.time.Instant.ofEpochSecond(sek).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString(),
                schadenUsd = o["amount"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 },
                art = o["classification"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                ketten = ketten,
                bruecke = (o["bridgeHack"] as? JsonPrimitive)?.contentOrNull == "true",
            )
        }.sortedByDescending { it.datum }
    }.getOrDefault(emptyList())

    // The latest incidents, on the same date the larger loss first.
    fun latestIncidents(liste: List<Vorfall>, n: Int = 10): List<Vorfall> =
        liste.sortedWith(compareByDescending<Vorfall> { it.datum }.thenByDescending { it.schadenUsd ?: 0.0 }).take(n)

    // Sum of the known losses since a date (YYYY-MM-DD, text comparison suffices in ISO format).
    fun lossSince(liste: List<Vorfall>, seit: String): Double = liste.filter { it.datum >= seit }.sumOf { it.schadenUsd ?: 0.0 }

    private val RAUM = Regex("^[A-Za-z0-9._-]{3,64}$")
    fun isValidSpace(raum: String): Boolean = RAUM.matches(raum.trim())

    // GraphQL request with variables in the body; the space never goes into the query text itself.
    fun snapshotQuery(raum: String, limit: Int = 10): String? {
        val r = raum.trim()
        if (!isValidSpace(r)) return null
        val query = "query(\$raum: String!, \$n: Int!) { proposals(first: \$n, where: { space_in: [\$raum] }, orderBy: \"created\", orderDirection: desc) { id title state votes space { id } } }"
        val o = JsonObject(mapOf(
            "query" to JsonPrimitive(query),
            "variables" to JsonObject(mapOf("raum" to JsonPrimitive(r), "n" to JsonPrimitive(limit.coerceIn(1, 50)))),
        ))
        return o.toString()
    }

    fun parseProposals(text: String): List<Abstimmung> = runCatching {
        val props = ((json.parseToJsonElement(text).jsonObject["data"] as? JsonObject)?.get("proposals")) as? JsonArray ?: return emptyList()
        props.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            Abstimmung(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                raum = (o["space"] as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty(),
                titel = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                status = o["state"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                stimmen = o["votes"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
    }.getOrDefault(emptyList())

    private class Eintrag<T>(val zeit: Long, val wert: T)
    private val engpassCache = java.util.concurrent.ConcurrentHashMap<String, Eintrag<List<Engpass>>>()
    @Volatile private var hacksCache: Eintrag<List<Vorfall>>? = null
    private val abstimmungCache = java.util.concurrent.ConcurrentHashMap<String, Eintrag<List<Abstimmung>>>()

    suspend fun loadShortages(firma: String): List<Engpass> {
        val url = shortageUrl(firma) ?: return emptyList()
        val jetzt = System.currentTimeMillis()
        engpassCache[url]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val text = runCatching { api.buildRequest(url, kopf, max = 1_500_000) }.getOrNull()
        // openFDA reports no hits with 404; that is an empty result, not an error
        if (text != null && text.code == 404) { engpassCache[url] = Eintrag(jetzt, emptyList()); return emptyList() }
        val liste = text?.takeIf { it.ok }?.text?.let(::parseShortages)?.let { onlyCompany(it, firma) }
        if (liste != null) engpassCache[url] = Eintrag(jetzt, liste)
        return liste ?: engpassCache[url]?.wert.orEmpty()
    }

    suspend fun loadHacks(): List<Vorfall> {
        val jetzt = System.currentTimeMillis()
        hacksCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val liste = runCatching { api.buildRequest(HACKS_ADRESSE, kopf, max = 3_000_000).takeIf { it.ok }?.text }.getOrNull()?.let(::parseHacks).orEmpty()
        if (liste.isNotEmpty()) hacksCache = Eintrag(jetzt, liste)
        return liste.ifEmpty { hacksCache?.wert.orEmpty() }
    }

    suspend fun loadProposals(raum: String, limit: Int = 10): List<Abstimmung> {
        val body = snapshotQuery(raum, limit) ?: return emptyList()
        val jetzt = System.currentTimeMillis()
        abstimmungCache[body]?.takeIf { jetzt - it.zeit < 30L * 60_000L }?.let { return it.wert }
        val liste = runCatching { api.buildRequest(SNAPSHOT_ADRESSE, kopf, json = body, max = 400_000).takeIf { it.ok }?.text }.getOrNull()?.let(::parseProposals)
        if (liste != null) abstimmungCache[body] = Eintrag(jetzt, liste)
        return liste ?: abstimmungCache[body]?.wert.orEmpty()
    }
}
