package app.tryfolio.market

// [0.88] One place for the language fallback at Wikipedia: if the app is German and there is no German article, the
// English one applies. Pure logic without network (order, titles from Wikidata sitelinks, addresses, encoding) and a loop that tries the
// languages one after the other. Only a confirmed missing page (404, "missing", no sitelink, disambiguation, empty
// text) leads to the next language; without a response (no network, 403, 429, server error) there is no second fetch and nothing
// is remembered as "missing". English app: only English, where the caller does not ask for anything else.
object WikiRueckfall {
    // DA: article present, FEHLT: confirmed no article, UNBEKANNT: no usable response
    enum class Stand { DA, FEHLT, UNBEKANNT }

    // Response of one attempt: state and, for DA, the value (extract, page ...)
    class Versuch<out T : Any>(val stand: Stand, val wert: T? = null) {
        companion object {
            fun <T : Any> da(wert: T): Versuch<T> = Versuch(Stand.DA, wert)
            val fehlt: Versuch<Nothing> = Versuch(Stand.FEHLT)
            val unbekannt: Versuch<Nothing> = Versuch(Stand.UNBEKANNT)
        }
    }

    sealed class Wahl<out T : Any> {
        // Article found in this language; rueckfall: not the first language of the sequence
        class Gefunden<T : Any>(val sprache: String, val wert: T, val rueckfall: Boolean) : Wahl<T>()
        // Confirmed no article in any language of the sequence (may be remembered)
        object Nichts : Wahl<Nothing>()
        // A response was missing: no fallback, remember nothing
        object Unbekannt : Wahl<Nothing>()
    }

    // Languages in the order of the attempts. German: de, then en. English: en; with gegenrichtung de afterwards.
    fun seriesOf(deutsch: Boolean, gegenrichtung: Boolean = false): List<String> =
        if (deutsch) listOf("de", "en") else if (gegenrichtung) listOf("en", "de") else listOf("en")

    // Title of the language from the sitelinks of a Wikidata entry (keys "dewiki", "enwiki")
    fun sitelink(seiten: Map<String, String>, sprache: String): String? = seiten[sprache + "wiki"]?.takeIf { it.isNotBlank() }

    // First language of the sequence with a sitelink: (language, title); null without a sitelink in any language of the sequence
    fun pickFromSitelinks(seiten: Map<String, String>, reihe: List<String>): Pair<String, String>? =
        reihe.firstNotNullOfOrNull { l -> sitelink(seiten, l)?.let { l to it } }

    // Tries the languages of the sequence one after the other (at most one fetch per language, never a second one after UNBEKANNT)
    suspend fun <T : Any> chooseValue(reihe: List<String>, versuch: suspend (String) -> Versuch<T>): Wahl<T> {
        for ((i, l) in reihe.withIndex()) {
            val v = versuch(l)
            when (v.stand) {
                Stand.DA -> return v.wert?.let { Wahl.Gefunden(l, it, i > 0) } ?: Wahl.Nichts
                Stand.FEHLT -> continue
                Stand.UNBEKANNT -> return Wahl.Unbekannt
            }
        }
        return Wahl.Nichts
    }

    // Title for the address: spaces as underscore, UTF-8 percent-encoded (spaces never as plus)
    fun urlEncoded(titel: String): String =
        java.net.URLEncoder.encode(titel.trim().replace(' ', '_'), "UTF-8").replace("+", "%20")

    // Address of the article (the page that the user opens in the browser)
    fun countryArticleUrl(sprache: String, titel: String): String = "https://$sprache.wikipedia.org/wiki/" + urlEncoded(titel)

    // Summary via Wikipedia's REST API
    fun summaryUrl(sprache: String, titel: String): String =
        "https://$sprache.wikipedia.org/api/rest_v1/page/summary/" + urlEncoded(titel)

    // State of a summary response by HTTP status: 200 with text DA, 404 and 410 FEHLT, everything else UNBEKANNT
    fun stateFromStatus(code: Int, hatText: Boolean): Stand = when {
        code in 200..299 -> if (hatText) Stand.DA else Stand.UNBEKANNT
        code == 404 || code == 410 -> Stand.FEHLT
        else -> Stand.UNBEKANNT
    }

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }

    // Response of the summary: text (without phonetic transcription) and time of the last edit in milliseconds (0 without a statement);
    // null for disambiguation, empty text or unreadable response
    fun parseSummary(antwort: String): Pair<String, Long>? {
        val wurzel = runCatching { json.parseToJsonElement(antwort) as? kotlinx.serialization.json.JsonObject }.getOrNull() ?: return null
        fun fieldOf(k: String) = (wurzel[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        if (fieldOf("type") == "disambiguation") return null
        val text = fieldOf("extract")?.let { app.tryfolio.engine.Lautschrift.withoutFilter(it) }?.takeIf { it.isNotBlank() } ?: return null
        val stand = runCatching { java.time.Instant.parse(fieldOf("timestamp").orEmpty()).toEpochMilli() }.getOrDefault(0L)
        return text to stand
    }
}
