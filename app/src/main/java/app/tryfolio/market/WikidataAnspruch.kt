package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.InputStream

// Memory protection for fetches from Wikidata and other large responses. The whole entry of a large company (Special:EntityData,
// wbgetentities with props=claims) is many megabytes; as text and as a JSON tree it takes up a multiple of that. Several
// such fetches at once filled the memory (OutOfMemoryError when opening "Konzern und Leitung"). So the app fetches
// only the needed statements individually (wbgetclaims, a few kilobytes per property) and one after the other.
object WikidataAnspruch {
    // Largest response of a single property
    const val MAX_BYTES = 1_500_000

    fun addressFrom(id: String, prop: String) = "https://www.wikidata.org/w/api.php?action=wbgetclaims&entity=$id&property=$prop&format=json"

    private val json = Json { ignoreUnknownKeys = true }

    // The "claims" of a wbgetclaims response; null if the text is not JSON of this form
    internal fun claimsFrom(text: String?): JsonObject? = runCatching {
        text?.let { json.parseToJsonElement(it) as? JsonObject }?.get("claims") as? JsonObject
    }.getOrNull()

    // Responses of several properties into one claims object; null if no response was readable
    fun mergeClaimResponses(antworten: List<String?>): JsonObject? {
        val aus = LinkedHashMap<String, JsonElement>()
        var lesbar = false
        for (a in antworten) {
            val c = claimsFrom(a) ?: continue
            lesbar = true
            for ((k, v) in c) if (v is JsonArray && v.isNotEmpty()) aus[k] = v
        }
        return if (lesbar) JsonObject(aus) else null
    }

    // The named properties of an entry, fetched one after the other. hole returns the response text or null.
    suspend fun loadFrom(id: String, props: List<String>, pauseMs: Long = 0L, hole: suspend (String) -> String?): JsonObject? {
        val texte = ArrayList<String?>()
        for (p in props) {
            texte += runCatching { hole(addressFrom(id, p)) }.getOrNull()
            if (pauseMs > 0) delay(pauseMs)
        }
        return mergeClaimResponses(texte)
    }

    // Does the entry have a statement on prop (e.g. P570, date of death)? null if the response was not readable
    fun hasClaim(text: String?, prop: String): Boolean? = claimsFrom(text)?.let { (it[prop] as? JsonArray)?.isNotEmpty() == true }

    // Only one heavy fetch at a time (entries with all statements of countries, cities, companies)
    val sperre = Mutex()
}

// Responses with a hard limit: read the stream without keeping more than max bytes in memory
object Antwortgrenze {
    // At most max bytes; no more is read. Returns the bytes read.
    fun readUntil(s: InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(max, 32_768).coerceAtLeast(16))
        val buf = ByteArray(16_384)
        while (out.size() < max) {
            val n = s.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    // Like readUntil, but null if the stream contains more than max bytes: a truncated response is not valid JSON and
    // is never processed further. At most max + 1 bytes are read.
    fun readOrNull(s: InputStream, max: Int): ByteArray? = readUntil(s, max + 1).takeIf { it.size <= max }
}
