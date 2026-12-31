package app.tryfolio.market

import app.tryfolio.engine.Fehlerprotokoll
import app.tryfolio.engine.Lautschrift
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.replaceSparingly

// Whole Wikipedia article as readable text (security page, expanded section Informationen). The source is the
// Wikipedia API (action=query, prop=extracts, explaintext): text with subheadings as "== Titel ==",
// without images, tables and references. The fetch goes through the app client (identifier, blocks, error log).
// Text under CC BY-SA 4.0: title, licence, link to the article and the note on editing are in the source appendix.
object WikiArtikel {
    // ebene 0: introduction without title, otherwise 1 (== Titel ==) to 5
    class Abschnitt(val ebene: Int, val titel: String, val absaetze: List<String>)

    class Artikel(val sprache: String, val titel: String, val abschnitte: List<Abschnitt>)

    enum class Fehler { KEINER, GESPERRT, NETZ, LEER }

    class Ergebnis(val artikel: Artikel?, val fehler: Fehler)

    private val json = Json { ignoreUnknownKeys = true }
    private val SPRACHE = Regex("^[a-z]{2,3}$")
    private val KOPF = Regex("^(={2,6})\\s*(.+?)\\s*\\1$")
    private val LEER_KLAMMER = Regex("\\s*\\(\\s*[,;]?\\s*\\)")
    private val MEHRFACH = Regex("\\s+")
    private val ADRESSE = Regex("^https://([a-z]{2,3})\\.(?:m\\.)?wikipedia\\.org/")

    // Sections at the end of an article that contain only references or citations (German and English, lower case)
    private val BELEGE = setOf(
        "weblinks", "einzelnachweise", "literatur", "anmerkungen", "siehe auch", "fußnoten", "quellen", "belege", "nachweise",
        "references", "external links", "further reading", "notes", "see also", "sources", "citations", "bibliography", "footnotes",
        "dokumentation und rundfunkberichte", "dokumentationen", "rundfunkberichte", "videos", "documentaries",
    )
    private val BELEGE_ANFANG = listOf("weblinks", "einzelnachweise", "literatur", "anmerkungen", "external links", "further reading", "references")

    // Titles that announce film, documentary or broadcast lists somewhere (lists of references instead of article text)
    private val BELEGE_TEIL = listOf("dokumentar", "documentar", "dokumentation", "rundfunk", "künstlerische rezeption", "populärkultur", "popular culture")

    private fun evidenceOf(titel: String): Boolean =
        titel.lowercase().let { t -> t in BELEGE || BELEGE_ANFANG.any { t.startsWith(it) } || BELEGE_TEIL.any { it in t } }

    // Parentheses with pronunciation or language statement in the article lead: "(deutsche Aussprache, englisch)", "(anhoeren)"; after
    // removing the phonetic transcription, often only these notes remain
    private val KLAMMER = Regex("""\s*\(([^()]*)\)""")
    private val AUSSPRACHE = Regex("""(?i)aussprache|anh[öo]ren|h[öo]rprobe|\bpronunciation\b|\bpronounced\b|\blisten\b|\baudio\b""")
    private val NUR_SPRACHE = Regex(
        """(?i)^[\s,;:/]*((auch|englisch|deutsch|franz[öo]sisch|spanisch|italienisch|lateinisch|britisch|amerikanisch|english|german|french|spanish|italian|latin|british|american|also)[\s,;:/]*)+$""",
    )
    private val LEER_VOR_ZEICHEN = Regex("""\s+([,.;:])""")

    private fun stripPronunciation(text: String): String {
        var t = KLAMMER.replaceSparingly(text) { m -> if (AUSSPRACHE.containsMatchIn(m.groupValues[1]) || NUR_SPRACHE.matches(m.groupValues[1])) "" else m.value }
        t = LEER_VOR_ZEICHEN.replace(t, "$1")
        return t
    }

    // Language from the address of an article ("https://de.wikipedia.org/wiki/..."); null for any other address
    fun detectLanguage(url: String?): String? = ADRESSE.find(url.orEmpty())?.groupValues?.get(1)

    fun addressFrom(sprache: String, titel: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&exsectionformat=wiki&redirects=1" +
            "&format=json&formatversion=2&titles=" + enc(titel.replace('_', ' '))

    // Address of the version history (authors) of an article
    fun historyOf(sprache: String, titel: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/index.php?title=" + enc(titel.replace(' ', '_')) + "&action=history"

    // [0.88] English title for an article via the language link (prop=langlinks); empty without a language link
    fun englishTitleUrl(sprache: String, titel: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/api.php?action=query&prop=langlinks&lllang=en&lllimit=1&redirects=1&format=json&formatversion=2&titles=" +
            enc(titel.replace('_', ' '))

    fun parseEnglishTitle(antwort: String): String? = runCatching {
        val seiten = json.parseToJsonElement(antwort).jsonObject["query"]?.jsonObject?.get("pages") as? JsonArray ?: return null
        val seite = seiten.firstOrNull() as? JsonObject ?: return null
        (seite["langlinks"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { t -> t.isNotBlank() } }
    }.getOrNull()

    private class Roh(val ebene: Int, val titel: String) { val absaetze = ArrayList<String>() }

    private fun cleaned(zeile: String): String =
        MEHRFACH.replace(stripPronunciation(LEER_KLAMMER.replace(Lautschrift.withoutFilter(zeile), "")), " ").trim()

    // Text of the API into sections: introduction, subheadings with paragraphs. Sections with citations and
    // references (including subsections) are dropped, as are headings without text under them.
    fun prepareSparkline(text: String): List<Abschnitt> {
        val roh = ArrayList<Roh>()
        var aktuell = Roh(0, "").also { roh += it }
        for (zeile in text.replace("\r", "").lines()) {
            val z = zeile.trim()
            if (z.isEmpty()) continue
            val kopf = KOPF.matchEntire(z)
            if (kopf != null) {
                aktuell = Roh((kopf.groupValues[1].length - 1).coerceIn(1, 5), cleaned(kopf.groupValues[2])).also { roh += it }
                continue
            }
            val p = cleaned(z)
            if (p.length >= 2) aktuell.absaetze += p
        }
        // Leave out citations including subsections
        val behalten = ArrayList<Roh>()
        var sperreEbene = 0
        for (r in roh) {
            if (sperreEbene > 0) { if (r.ebene > sperreEbene) continue else sperreEbene = 0 }
            if (r.ebene > 0 && evidenceOf(r.titel)) { sperreEbene = r.ebene; continue }
            behalten += r
        }
        // Heading without text only if a deeper section follows right below
        val aus = ArrayList<Abschnitt>()
        behalten.forEachIndexed { i, r ->
            val folgt = behalten.getOrNull(i + 1)
            if (r.absaetze.isEmpty() && !(r.ebene > 0 && folgt != null && folgt.ebene > r.ebene)) return@forEachIndexed
            aus += Abschnitt(r.ebene, r.titel, r.absaetze.toList())
        }
        return aus
    }

    // Response of the API (formatversion 2). null: unreadable, page missing or too little text (disambiguation).
    fun readFrom(antwort: String, sprache: String): Artikel? = runCatching {
        val seiten = json.parseToJsonElement(antwort).jsonObject["query"]?.jsonObject?.get("pages") as? JsonArray ?: return null
        val seite = seiten.firstOrNull() as? JsonObject ?: return null
        if (seite.containsKey("missing") || seite.containsKey("invalid")) return null
        val text = seite["extract"]?.jsonPrimitive?.contentOrNull ?: return null
        val titel = seite["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val abschnitte = prepareSparkline(text)
        if (abschnitte.sumOf { a -> a.absaetze.sumOf { it.length } } < 300) return null
        Artikel(sprache, titel, abschnitte)
    }.getOrNull()

    private val gemerkt = LinkedHashMap<String, Artikel>()
    private const val GEMERKT_MAX = 6

    // Already loaded article from memory (without a fetch); null if none has been loaded yet
    fun cachedArticle(sprache: String, titel: String): Artikel? = synchronized(gemerkt) { gemerkt["$sprache:$titel"] }

    // The whole path: remembered article, otherwise fetch and processing. Errors go into the error log (without title and address).
    suspend fun loadFrom(
        sprache: String, titel: String, enc: (String) -> String, gesperrt: () -> Boolean, holen: suspend (String) -> MarketApi.Antwort,
    ): Ergebnis {
        if (!SPRACHE.matches(sprache) || titel.isBlank()) return Ergebnis(null, Fehler.LEER)
        val schluessel = "$sprache:$titel"
        synchronized(gemerkt) { gemerkt[schluessel] }?.let { return Ergebnis(it, Fehler.KEINER) }
        if (gesperrt()) return Ergebnis(null, Fehler.GESPERRT)
        val a = holen(addressFrom(sprache, titel, enc))
        if (!a.ok) {
            Fehlerprotokoll.reportIt("wiki", "artikel " + a.code)
            return Ergebnis(null, if (a.code == 429) Fehler.GESPERRT else Fehler.NETZ)
        }
        val artikel = readFrom(a.text.orEmpty(), sprache)
        if (artikel == null) {
            Fehlerprotokoll.reportIt("wiki", "artikel unlesbar")
            return Ergebnis(null, Fehler.LEER)
        }
        synchronized(gemerkt) {
            gemerkt[schluessel] = artikel
            while (gemerkt.size > GEMERKT_MAX) gemerkt.remove(gemerkt.keys.first())
        }
        return Ergebnis(artikel, Fehler.KEINER)
    }
}
