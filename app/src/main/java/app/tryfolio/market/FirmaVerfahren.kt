package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import app.tryfolio.engine.findAllSparingly

// Litigation and penalties on a company. Sources: proceedings from the annual report (Jahresbericht.kt), provision and
// possible losses from the SEC's XBRL data, Litigation Releases and Administrative Proceedings of the SEC (list on
// sec.gov, search via the name) and facilities with fines from EPA ECHO (environment). Assignment is only via the
// company name and only if it is unambiguous; anything uncertain is left out.
object Verfahren {
    enum class Art { BERICHT, SEC_URTEIL, SEC_VERFAHREN, UMWELT, ARBEITSSCHUTZ, SEC_AUSSETZUNG, SEC_AAER }

    // betrag: fine in dollars, only where the source names it; stelle: court or agency; datum (ISO) and zusatz
    // (type of violation) only where the source names them
    data class Eintrag(
        val art: Art, val titel: String, val stelle: String, val jahr: Int, val betrag: Double?, val link: String,
        val datum: String = "", val zusatz: String = "",
        // Subject in short form (SEC: sentence from the summary or title of the order, English original)
        val gegenstand: String = "",
    )

    // rueckstellung and moeglich: latest figures from the XBRL data (dollars); umwelt: sum of the penalties of the
    // assigned facilities in the last five years; arbeitsschutz: OSHA penalties of the last five years (only with
    // a key of the Department of Labor, FirmaArbeitsschutz.kt)
    data class Ergebnis(
        val eintraege: List<Eintrag>, val rueckstellung: Double?, val moeglich: Double?, val umwelt: Double?,
        val arbeitsschutz: Arbeitsschutz.Ergebnis? = null,
    ) {
        val leer: Boolean get() = eintraege.isEmpty() && rueckstellung == null && moeglich == null && umwelt == null && arbeitsschutz == null

        // Entries with an amount first (largest on top), then by year, newest first
        val sortiert: List<Eintrag>
            get() = eintraege.sortedWith(compareByDescending<Eintrag> { it.betrag ?: -1.0 }.thenByDescending { it.jahr })
    }

    private val ZUSATZ = setOf(
        "inc", "corp", "corporation", "co", "company", "llc", "lp", "l", "p", "group", "holdings", "holding", "usa", "us", "america", "americas",
        "north", "international", "intl", "services", "capital", "ltd", "limited", "plc", "&", "the",
    )

    // Generic words that on their own as a company name are not unambiguous
    private val GENERISCH = setOf(
        "united", "american", "general", "national", "global", "first", "central", "pacific", "atlantic", "standard", "universal",
        "international", "advanced", "applied", "digital", "energy", "power", "western", "eastern", "southern", "northern", "target",
        "premier", "summit", "pioneer", "liberty", "freedom", "heritage", "genesis", "alliance", "enterprise", "continental", "frontier",
    )

    // Legal forms and collective words at the end of the company name that are dropped for comparison („Goldman Sachs Group“)
    private val ENDWORT = setOf("group", "holdings", "holding", "company", "co", "corp", "corporation", "inc", "plc", "ltd", "limited", "llc", "lp", "ag", "se", "sa", "nv")

    // Name in the original spelling without legal form and collective word at the end
    fun shortSecurityName(firma: String): String {
        val w = Firmenname.cleaned(firma).split(' ').filter { it.isNotBlank() }.toMutableList()
        while (w.size > 1 && w.last().lowercase().trim('.', ',') in ENDWORT) w.removeAt(w.lastIndex)
        return w.joinToString(" ")
    }

    private fun wordList(name: String): List<String> {
        val w = Firmenname.wordTokens(name).toMutableList()
        while (w.size > 1 && w.first() == "the") w.removeAt(0)
        return w
    }

    private fun coreOf(name: String): List<String> {
        val w = wordList(name).toMutableList()
        while (w.size > 1 && w.last() in ENDWORT) w.removeAt(w.lastIndex)
        return w
    }

    // Does the name of a party (SEC proceedings) match the company unambiguously? The words of the company (without legal form) are at
    // the start of the party name. If the company name consists of one word, only legal form and area additions may
    // follow; with several words (from eight letters) the start is enough (subsidiaries such as „Goldman Sachs Asset
    // Management“).
    fun fitsTo(firma: String, partei: String): Boolean {
        val f = coreOf(firma)
        val k = wordList(partei)
        if (f.isEmpty() || k.size < f.size || k.take(f.size) != f) return false
        val rest = k.drop(f.size)
        if (rest.isEmpty()) return f.size >= 2 || f[0] !in GENERISCH
        if (f.size >= 2 && f.joinToString("").length >= 8) return true
        return f[0] !in GENERISCH && f[0].length >= 4 && rest.all { it in ZUSATZ || it in ENDWORT }
    }

    // Like passt, but for facility names of the environmental agency („EXXONMOBIL BAYTOWN REFINERY“): the company name without spaces
    // must yield exactly the first words of the facility (spellings „Exxon Mobil“ and „ExxonMobil“ count as equal).
    fun facilityMatches(firma: String, anlage: String): Boolean {
        val f = coreOf(firma)
        val fs = f.joinToString("")
        if (fs.length < 6 || (f.size == 1 && f[0] in GENERISCH)) return false
        var acc = ""
        for (w in wordList(anlage)) {
            acc += w
            if (acc.length >= fs.length) return acc == fs
        }
        return false
    }

    // Does the establishment name of an inspection (OSHA, „WAL-MART STORES INC“) match the company unambiguously? The company name without
    // legal form must yield the whole establishment name (from four letters) or form its first words (from six,
    // facilityMatches). A generic word alone is never enough.
    fun businessMatches(firma: String, betrieb: String): Boolean {
        val f = coreOf(firma)
        val fs = f.joinToString("")
        if (fs.length < 4 || (f.size == 1 && f[0] in GENERISCH)) return false
        if (coreOf(betrieb).joinToString("") == fs) return true
        return facilityMatches(firma, betrieb)
    }

    // ------------------------------------------------------------ SEC lists

    class SecTreffer(val tag: String, val name: String, val adresse: String, val release: String = "")

    const val SEC_URTEILE = "https://www.sec.gov/enforcement-litigation/litigation-releases"
    const val SEC_VERFAHREN = "https://www.sec.gov/enforcement-litigation/administrative-proceedings"

    // [0.88] Trading suspensions and accounting proceedings (AAER) of the SEC. Addresses according to a search engine, structure of the pages read with the
    // parser of the Litigation Releases, but not checked live (www.sec.gov answered the check with 403): if the structure does not fit, the list stays empty.
    const val SEC_AUSSETZUNGEN = "https://www.sec.gov/enforcement-litigation/trading-suspensions"
    const val SEC_AAER = "https://www.sec.gov/enforcement-litigation/accounting-auditing-enforcement-releases"

    fun secSearchUrl(basis: String, name: String): String = basis + "?populate=" + URLEncoder.encode(shortSecurityName(name), "UTF-8")

    private val ZEILE = Regex("(?s)<tr[^>]*>(.*?)</tr>")
    private val DATUM = Regex("<time datetime=\"(\\d{4}-\\d{2}-\\d{2})")
    private val PARTEI = Regex("release-view__respondents'><a href='([^']*)'>([^<]*)</a>")

    private fun entitiesOf(s: String) = s.replace("&amp;", "&").replace("&#039;", "'").replace("&quot;", "\"").replace("&#x27;", "'").replace("&nbsp;", " ").trim()

    // Rows of the list (date, parties, address); addresses relative to sec.gov are completed
    fun parseSecRows(html: String): List<SecTreffer> = ZEILE.findAllSparingly(html).mapNotNull { m ->
        val z = m.groupValues[1]
        val tag = DATUM.find(z)?.groupValues?.get(1) ?: return@mapNotNull null
        val p = PARTEI.find(z) ?: return@mapNotNull null
        val link = p.groupValues[1].let { if (it.startsWith("http")) it else "https://www.sec.gov$it" }
        val roh = z.replace(Regex("<[^>]*>"), " ")
        SecTreffer(tag, entitiesOf(p.groupValues[2]), link, RELEASE.find(roh)?.groupValues?.get(1).orEmpty())
    }.toList()

    // „Release No. 34-101165“, „Release Nos. 33-11335; 34-101165“ (the first number), „LR-26055“
    private val RELEASE = Regex("Release\\s+Nos?\\.?\\s*:?\\s*((?:LR-)?\\d{1,3}-\\d+|LR-\\d+|IA-\\d+|IC-\\d+)")

    private val TRENNER = Regex("\\s+and\\s+|;")

    // Hits whose party (also one of several) matches the company unambiguously, since the year ab
    fun secEntries(art: Art, firma: String, zeilen: List<SecTreffer>, ab: Int): List<Eintrag> =
        zeilen.filter { z ->
            (z.tag.take(4).toIntOrNull() ?: 0) >= ab && (fitsTo(firma, z.name) || z.name.split(TRENNER).any { fitsTo(firma, it.trim()) })
        }.map {
            Eintrag(art, it.name, "SEC", it.tag.take(4).toIntOrNull() ?: 0, null, it.adresse, "", if (it.release.isNotBlank()) "Release " + it.release else "")
        }.take(8)

    // ------------------------------------------------------------ EPA ECHO

    class Anlage(val name: String, val ort: String, val staat: String, val betrag: Double, val letzte: String, val adresse: String)

    private val json = Json { ignoreUnknownKeys = true }

    fun echoSearchUrl(term: String): String =
        "https://echodata.epa.gov/echo/echo_rest_services.get_facilities?output=JSON&p_fn=" + URLEncoder.encode(term, "UTF-8") + "&p_fea=Y"

    fun echoPageUrl(qid: String): String =
        "https://echodata.epa.gov/echo/echo_rest_services.get_qid?output=JSON&qid=$qid&pageno=1&qcolumns=1,3,4,62,63,64,144"

    // QueryID and number of hits of the search; null on errors (also „Queryset Limit“)
    fun parseEchoQueryId(text: String): Pair<String, Int>? = runCatching {
        val r = json.parseToJsonElement(text).jsonObject["Results"]!!.jsonObject
        val id = r["QueryID"]?.jsonPrimitive?.contentOrNull ?: return null
        id to (r["QueryRows"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0)
    }.getOrNull()

    private fun dollar(s: String?): Double = s?.replace(Regex("[^0-9.]"), "")?.toDoubleOrNull() ?: 0.0

    fun parseEchoFacilities(text: String): List<Anlage> = runCatching {
        json.parseToJsonElement(text).jsonObject["Results"]!!.jsonObject["Facilities"]!!.jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            val name = o["FacName"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            Anlage(
                name, o["FacCity"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["FacState"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                dollar(o["FacTotalPenalties"]?.jsonPrimitive?.contentOrNull), o["FacDateLastPenalty"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                o["DfrUrl"]?.jsonPrimitive?.contentOrNull.orEmpty().replace(" ", ""),
            )
        }
    }.getOrDefault(emptyList())

    // Facilities with penalties that belong unambiguously to the company; duplicates (second spelling of the search) are dropped via name and place
    fun echoEntries(firma: String, anlagen: List<Anlage>): List<Eintrag> =
        anlagen.filter { it.betrag > 0 && facilityMatches(firma, it.name) }.distinctBy { it.name + "|" + it.ort + "|" + it.staat }
            .sortedByDescending { it.betrag }
            .map { a -> Eintrag(Art.UMWELT, a.name, "EPA" + (if (a.staat.isNotBlank()) ", " + a.staat else ""), a.letzte.takeLast(4).toIntOrNull() ?: 0, a.betrag, a.adresse) }

    // Search terms for ECHO: cleaned name and the spelling without spaces („Exxon Mobil“, „ExxonMobil“)
    fun echoSearchTerms(firma: String): List<String> {
        val n = shortSecurityName(firma)
        val ohne = n.replace(" ", "")
        return listOf(n, ohne).filter { it.length >= 4 }.distinct()
    }
}

// Fetch: provision and possible losses (XBRL), SEC lists, ECHO. Results stay in memory for twelve hours.
object VerfahrenAbruf {
    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Verfahren.Ergebnis>>()
    private const val GUELTIG_MS = 12 * 3_600_000L
    // A source did not answer in the current fetch (set only under sperre): the result is not remembered
    @Volatile private var luecke = false

    // An amount of the XBRL data: latest state, at most 550 days old; null without a value
    private suspend fun amountFor(cik: String, begriff: String, kennung: String, heute: LocalDate): Double? {
        val a = runCatching { FirmaSec.buildRequest(Auftragsbestand.addressFrom(cik, begriff), kennung, max = 1_000_000) }.getOrNull() ?: run { luecke = true; return null }
        // 404: the company does not name the concept
        if (!a.ok) { if (a.code != 404) luecke = true; return null }
        val s = Auftragsbestand.cumulativeLevels(Auftragsbestand.seriesOf(a.text.orEmpty())).lastOrNull() ?: return null
        val ende = runCatching { LocalDate.parse(s.ende) }.getOrNull() ?: return null
        return s.wert.takeIf { it > 0 && java.time.temporal.ChronoUnit.DAYS.between(ende, heute) <= 550 }
    }

    private suspend fun secProceedingsList(basis: String, firma: String, kennung: String): List<Verfahren.SecTreffer> {
        val a = runCatching { FirmaSec.buildRequest(Verfahren.secSearchUrl(basis, firma), kennung, max = 1_500_000, accept = "text/html") }.getOrNull()
        if (a == null || !a.ok) { luecke = true; return emptyList() }
        return Verfahren.parseSecRows(a.text.orEmpty())
    }

    private suspend fun environmentalFacilities(firma: String): List<Verfahren.Anlage> {
        val aus = ArrayList<Verfahren.Anlage>()
        for (t in Verfahren.echoSearchTerms(firma)) {
            delay(300)
            val s = runCatching { api.buildRequest(Verfahren.echoSearchUrl(t), mapOf("Accept" to "application/json"), max = 200_000) }.getOrNull()
            if (s == null || !s.ok) { luecke = true; continue }
            val (id, zeilen) = Verfahren.parseEchoQueryId(s.text.orEmpty()) ?: continue
            if (zeilen == 0 || zeilen > 6_000) continue
            delay(300)
            val p = runCatching { api.buildRequest(Verfahren.echoPageUrl(id), mapOf("Accept" to "application/json"), max = 8_000_000) }.getOrNull()
            if (p == null || !p.ok) luecke = true else aus += Verfahren.parseEchoFacilities(p.text.orEmpty())
        }
        return aus
    }

    private val gegenstandSpeicher = ConcurrentHashMap<String, Pair<Long, String>>()
    private const val GEGENSTAND_GUELTIG_MS = 30 * 24 * 3_600_000L
    private const val GEGENSTAND_FEHLER_MS = 3_600_000L
    private const val GEGENSTAND_MAX = 8
    private const val PDF_MAX = 3_000_000
    private const val HTML_MAX = 600_000

    // Subject of an SEC entry: for a PDF (order) the first two pages, otherwise the page of the Litigation Release.
    // Empty on errors; the result stays in memory for 30 days (a failure for one hour).
    private suspend fun proceedingSubject(link: String, kennung: String, jetzt: Long): String {
        val bekannt = gegenstandSpeicher[link]
        if (bekannt != null && jetzt - bekannt.first < (if (bekannt.second.isEmpty()) GEGENSTAND_FEHLER_MS else GEGENSTAND_GUELTIG_MS)) return bekannt.second
        val g = runCatching {
            if (link.substringBefore('?').lowercase().endsWith(".pdf")) {
                val roh = FirmaSec.streamOf(link, kennung) { Antwortgrenze.readUntil(it, PDF_MAX) }
                if (roh == null) "" else SecGegenstand.subjectFromOrder(PdfText.linesOfFirstPages(roh, 2))
            } else {
                val roh = FirmaSec.streamOf(link, kennung) { Antwortgrenze.readUntil(it, HTML_MAX) }
                if (roh == null) "" else SecGegenstand.subjectFromPage(String(roh, Charsets.UTF_8))
            }
        }.getOrDefault("")
        gegenstandSpeicher[link] = jetzt to g
        return g
    }

    // Provide the SEC entries (at most eight, newest first) with a subject. Without an identifier or on errors everything stays
    // as before (party and release number). If the SEC blocks once, no further requests are made.
    private suspend fun proceedingSubjects(eintraege: List<Verfahren.Eintrag>, kennung: String, jetzt: Long): List<Verfahren.Eintrag> {
        if (kennung.isBlank()) return eintraege
        val sec = eintraege.filter { (it.art == Verfahren.Art.SEC_URTEIL || it.art == Verfahren.Art.SEC_VERFAHREN) && it.link.isNotBlank() }
            .sortedByDescending { it.jahr }.take(GEGENSTAND_MAX)
        val texte = HashMap<String, String>()
        for (e in sec) {
            val t = try { proceedingSubject(e.link, kennung, jetzt) } catch (_: FirmaSec.Gesperrt) { break }
            if (t.isNotEmpty()) texte[e.link] = t
        }
        return eintraege.map { e -> texte[e.link]?.takeIf { e.art == Verfahren.Art.SEC_URTEIL || e.art == Verfahren.Art.SEC_VERFAHREN }?.let { e.copy(gegenstand = it) } ?: e }
    }

    // Everything on the company. bericht: proceedings from the annual report (may be empty), link: address of the report.
    suspend fun loadFrom(
        cik: String, firma: String, kennung: String, bericht: List<Jahresbericht.Verfahren>, berichtLink: String,
        jetzt: Long = System.currentTimeMillis(), heute: LocalDate = LocalDate.now(java.time.ZoneOffset.UTC),
    ): Verfahren.Ergebnis = sperre.withLock {
        val bekannt = speicher[cik]
        if (bekannt != null && jetzt - bekannt.first < GUELTIG_MS) return@withLock bekannt.second
        luecke = false
        val ab = heute.year - 10
        val aus = ArrayList<Verfahren.Eintrag>()
        bericht.forEach { aus += Verfahren.Eintrag(Verfahren.Art.BERICHT, it.titel, it.stelle, it.jahr, null, berichtLink) }
        val rueck = runCatching { amountFor(cik, "LossContingencyAccrualAtCarryingValue", kennung, heute) }.getOrNull()
        val moeglich = runCatching { amountFor(cik, "LossContingencyEstimateOfPossibleLoss", kennung, heute) }.getOrNull()
        runCatching { aus += Verfahren.secEntries(Verfahren.Art.SEC_URTEIL, firma, secProceedingsList(Verfahren.SEC_URTEILE, firma, kennung), ab) }
        runCatching { aus += Verfahren.secEntries(Verfahren.Art.SEC_VERFAHREN, firma, secProceedingsList(Verfahren.SEC_VERFAHREN, firma, kennung), ab) }
        runCatching { aus += Verfahren.secEntries(Verfahren.Art.SEC_AUSSETZUNG, firma, secProceedingsList(Verfahren.SEC_AUSSETZUNGEN, firma, kennung), ab) }
        runCatching { aus += Verfahren.secEntries(Verfahren.Art.SEC_AAER, firma, secProceedingsList(Verfahren.SEC_AAER, firma, kennung), ab) }
        // Subject of the SEC entries (only with the user's identifier)
        val mitGegenstand = runCatching { proceedingSubjects(aus, kennung, jetzt) }.getOrDefault(aus)
        aus.clear()
        aus += mitGegenstand
        val echo = runCatching { Verfahren.echoEntries(firma, environmentalFacilities(firma)) }.getOrDefault(emptyList())
        aus += echo.take(10)
        val e = Verfahren.Ergebnis(aus, rueck, moeglich, echo.sumOf { it.betrag ?: 0.0 }.takeIf { it > 0 })
        // Without a contact address there is never anything from the SEC, then the result counts anyway
        if (!luecke || kennung.isBlank()) speicher[cik] = jetzt to e
        e
    }
}
