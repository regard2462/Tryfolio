package app.tryfolio.market

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Presidential documents from the Federal Register [0.77]: Executive Orders, proclamations and memoranda of the last twelve
// months (open interface without key, one fetch with all entries). For presidential documents the interface delivers
// only the title (summary and topics are empty), therefore a link to securities results
// only from the title: a company from the catalog with at least two name parts or a product that a fixed
// list assigns to an industry. Without a reliable link the document is only in the general list.
object Praesidialdokumente {
    enum class Art(val code: String) { ERLASS("executive_order"), PROKLAMATION("proclamation"), MEMORANDUM("memorandum") }

    // tag: day of signing (YYYY-MM-DD), otherwise of publication.
    data class Dokument(val nummer: String, val tag: String, val art: Art, val titel: String, val adresse: String, val kurzfassung: String = "")

    // variante 0: the whole query with square brackets; 1: the same with encoded brackets (some intermediaries break raw
    // brackets); 2: lean, only the type "Presidential Document" without filtering on the subtype and with a smaller page, reading filters the types
    fun addressFrom(ab: String, variante: Int = 0): String {
        val basis = "https://www.federalregister.gov/api/v1/documents.json?"
        val felder = listOf("title", "document_number", "publication_date", "signing_date", "subtype", "html_url", "abstract")
        val roh = when (variante) {
            2 -> basis + "conditions[type][]=PRESDOCU&conditions[publication_date][gte]=$ab&per_page=500&order=newest" + felder.joinToString("") { "&fields[]=$it" }
            else -> basis + "conditions[type][]=PRESDOCU" +
                Art.entries.joinToString("") { "&conditions[presidential_document_type][]=" + it.code } +
                "&conditions[publication_date][gte]=$ab&per_page=1000&order=newest" + felder.joinToString("") { "&fields[]=$it" }
        }
        return if (variante == 1) roh.replace("[", "%5B").replace("]", "%5D") else roh
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun kindFor(subtype: String): Art? = when (subtype) {
        "Executive Order" -> Art.ERLASS
        "Proclamation" -> Art.PROKLAMATION
        "Memorandum" -> Art.MEMORANDUM
        else -> null
    }

    // Newest first; entries without title, type or address are dropped. Only addresses of the Federal Register count.
    fun readFrom(text: String): List<Dokument> = runCatching {
        json.parseToJsonElement(text).jsonObject["results"]!!.jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
            val a = kindFor(s("subtype")) ?: return@mapNotNull null
            val adr = s("html_url").takeIf { it.startsWith("https://www.federalregister.gov/") } ?: return@mapNotNull null
            val titel = s("title").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Dokument(s("document_number"), s("signing_date").ifBlank { s("publication_date") }, a, titel, adr, s("abstract").trim())
        }.sortedWith(compareByDescending<Dokument> { it.tag }.thenByDescending { it.nummer })
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------ Mapping

    // Product in the title, the affected industry by Yahoo industry (industrie) and, where the app's category means exactly
    // the same, by catalog category (codes). Mining and machinery are too coarse in the app and are deliberately missing.
    class Thema(val id: String, val titel: Regex, val industrie: Regex, val codes: Set<String> = emptySet())

    private fun re(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    val THEMEN: List<Thema> = listOf(
        Thema("STAHL", re("\\bsteel\\b"), re("^steel$")),
        Thema("ALUMINIUM", re("\\baluminum\\b|\\baluminium\\b"), re("^aluminum$")),
        Thema("KUPFER", re("\\bcopper\\b"), re("^copper$")),
        Thema("HALBLEITER", re("\\bsemiconductors?\\b"), re("semiconductor"), setOf("HALBLEITER")),
        Thema("PHARMA", re("\\bpharmaceuticals?\\b"), re("^drug manufacturers"), setOf("PHARMA")),
        Thema("FLUGZEUGE", re("\\bcommercial aircraft\\b|\\bjet engines?\\b"), re("^aerospace & defense$"), setOf("LUFTFAHRT")),
        Thema("DROHNEN", re("\\bunmanned aircraft\\b"), re("^aerospace & defense$"), setOf("LUFTFAHRT")),
        Thema("SOLAR", re("\\bpolysilicon\\b"), re("^solar$")),
        Thema("HOLZ", re("\\btimber\\b|\\blumber\\b"), re("^lumber & wood production$"), setOf("FORST")),
        Thema("DUENGER", re("\\bfertilizers?\\b|\\bphosphate\\b|\\bglyphosate\\b"), re("^agricultural inputs$")),
        Thema("KOHLE", re("\\bcoal\\b"), re("^(thermal|coking) coal$")),
        Thema("OEL_GAS", re("\\boil\\b"), re("^oil & gas"), setOf("OEL_GAS")),
    )

    // What is named in the title (and in the summary, if present).
    fun topicsOf(d: Dokument): List<Thema> {
        val text = d.titel + " " + d.kurzfassung
        return THEMEN.filter { it.titel.containsMatchIn(text) }
    }

    // Lowercase, only letters and digits, words separated, with spaces at both ends.
    // Without regex, by hand: the pattern was recompiled on every call and failed on tight memory (3800).
    // The input is limited to 4000 characters, names and titles are far shorter.
    private const val NORM_MAX = 4000

    internal fun norm(s: String): String {
        val b = StringBuilder(minOf(s.length, NORM_MAX) + 2)
        b.append(' ')
        var luecke = true
        for (c in s.lowercase().take(NORM_MAX)) {
            if (c.isLetterOrDigit()) { b.append(c); luecke = false }
            else if (!luecke) { b.append(' '); luecke = true }
        }
        if (!luecke) b.append(' ')
        return b.toString()
    }

    // Companies from namen whose name with at least two words occurs in the title. Single-word names („Visa“, „Next“)
    // also hit ordinary words and do not count.
    fun companiesOf(d: Dokument, namen: Collection<String>): List<String> = matchPreparedCompanies(d, prepareFor(namen))

    // Normalize names once (only with at least two words and eight characters), not anew per document.
    fun prepareFor(namen: Collection<String>): List<Pair<String, String>> = namen.mapNotNull { n ->
        val k = norm(n)
        if (k.trim().split(' ').size >= 2 && k.trim().length >= 8) n to k else null
    }

    fun matchPreparedCompanies(d: Dokument, vorbereitet: List<Pair<String, String>>): List<String> {
        val text = norm(d.titel + " " + d.kurzfassung)
        return vorbereitet.filter { text.contains(it.second) }.map { it.first }.distinct()
    }

    // Link of a document to a security: company in the title or industry of the stock according to the topics.
    class Bezug(val firma: Boolean, val themen: List<Thema>)

    fun relationOf(d: Dokument, name: String, industrie: String, katalogCode: String): Bezug? {
        val firma = companiesOf(d, listOf(name)).isNotEmpty()
        val t = topicsOf(d).filter { th ->
            if (industrie.isNotBlank()) th.industrie.containsMatchIn(industrie.trim()) else katalogCode in th.codes
        }
        return if (firma || t.isNotEmpty()) Bezug(firma, t) else null
    }

    // Documents of the last twelve months (ab is the first valid day) with a link to the security, newest first.
    fun referencesFor(liste: List<Dokument>, ab: String, name: String, industrie: String, katalogCode: String): List<Pair<Dokument, Bezug>> =
        liste.filter { it.tag >= ab }.mapNotNull { d -> relationOf(d, name, industrie, katalogCode)?.let { d to it } }

    // ------------------------------------------------------------ Fetch

    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    @Volatile private var stand: Pair<Long, List<Dokument>>? = null
    private const val GUELTIG_MS = 6 * 3_600_000L

    // Documents from a day (YYYY-MM-DD), six hours in memory; null on network errors.
    suspend fun loadFrom(ab: String, jetzt: Long = System.currentTimeMillis()): List<Dokument>? = sperre.withLock {
        stand?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
        // Second attempt after a short pause: when the government page is opened for the first time, the fetches of the filings run at the same time, the
        // first fetch often did not get through and the row stayed on "nicht geladen" (not loaded) until one retried (2510)
        var liste: List<Dokument> = emptyList()
        for (versuch in 0 until 3) {
            if (versuch > 0) kotlinx.coroutines.delay(1_500L * versuch)
            // Each attempt uses a different form of the request: a permanently failing fetch of the same form never gets better
            val a = runCatching { api.buildRequest(addressFrom(ab, versuch), max = 3_000_000) }.getOrNull()
            if (a == null || !a.ok) continue
            liste = readFrom(a.text.orEmpty())
            if (liste.isNotEmpty()) break
        }
        if (liste.isEmpty()) return@withLock null
        stand = jetzt to liste
        liste
    }
}
