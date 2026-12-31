package app.tryfolio.market

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// Lawsuits, judgments and agency decisions on a company. Sources:
//  - CourtListener (Free Law Project, REST API v4, only with one's own token): files of the US federal courts (RECAP) and
//    judgments in which the company is a party. Role (plaintiff, defendant) from the order in the case name.
//  - EU courts: judgments of the CJEU and the General Court via the SPARQL service of the Publications Office (CELLAR,
//    reuse under Decision 2011/833/EU). The parties are in the title of the judgment.
//  - UK: cases of the competition authority CMA via the search of GOV.UK (Open Government Licence).
//  - US: press releases of the Department of Justice (open interface) with the company name in the title and a settlement or
//    indictment word; sums are given only if the title names them.
// Assignment is only via the company name and only if it is unambiguous; anything uncertain is left out.
object Klagen {
    enum class Quelle { COURTLISTENER, EU, CMA, DOJ }
    enum class Art { VERFAHREN, URTEIL, BEHOERDE }
    enum class Rolle { KLAEGER, BEKLAGTER, UNBEKANNT }
    enum class Gebiet { WERTPAPIER, KARTELL, FUSION, SCHUTZRECHTE, PRODUKT, ARBEIT, UMWELT, VERBRAUCHER, BETRUG, SONSTIGE }
    enum class Stand { OFFEN, ABGESCHLOSSEN, UNBEKANNT }

    // datum (ISO) empty where the source names none; betrag in dollars only from the title of a press release
    data class Fall(
        val quelle: Quelle, val art: Art, val titel: String, val stelle: String, val gebiet: Gebiet, val rolle: Rolle,
        val datum: String, val stand: Stand, val betrag: Double?, val link: String,
    ) {
        val jahr: Int get() = datum.take(4).toIntOrNull() ?: 0
    }

    // mehr: the search had further pages that were not read (figures count as a minimum value)
    data class Ergebnis(val faelle: List<Fall>, val mehr: Boolean = false) {
        val leer: Boolean get() = faelle.isEmpty()

        // Open files of the federal courts
        val offeneBund: Int get() = faelle.count { it.quelle == Quelle.COURTLISTENER && it.art == Art.VERFAHREN && it.stand == Stand.OFFEN }

        // Open cases with the company's role: the most important first (open, amount, newest date)
        val sortiert: List<Fall>
            get() = faelle.sortedWith(
                compareBy<Fall> { if (it.stand == Stand.OFFEN) 0 else 1 }.thenByDescending { it.betrag ?: -1.0 }.thenByDescending { it.datum },
            )

        // Sum of the amounts from press releases of the last five years
        fun penaltyTotal(heute: LocalDate): Double {
            val ab = heute.minusYears(5).toString()
            return faelle.filter { it.quelle == Quelle.DOJ && it.datum > ab }.sumOf { it.betrag ?: 0.0 }
        }
    }

    fun joinTogether(a: Ergebnis?, b: Ergebnis?): Ergebnis? {
        if (a == null) return b
        if (b == null) return a
        return Ergebnis((a.faelle + b.faelle).distinctBy { it.link.ifBlank { it.titel } }, a.mehr || b.mehr)
    }

    // New proceedings per year: the last ten years up to the current one, also with zero. zusatz: years of further proceedings
    // (for instance from the SEC lists).
    fun newCasesPerYear(faelle: List<Fall>, zusatz: List<Int>, heute: LocalDate): List<Pair<Int, Int>> {
        val jahre = faelle.filter { it.art != Art.URTEIL }.map { it.jahr } + zusatz
        return (heute.year - 9..heute.year).map { j -> j to jahre.count { it == j } }
    }

    // Penalties per year: amounts with year, the last ten years
    fun penaltiesPerYear(betraege: List<Pair<Int, Double>>, heute: LocalDate): List<Pair<Int, Double>> =
        (heute.year - 9..heute.year).map { j -> j to betraege.filter { it.first == j }.sumOf { it.second } }

    // ------------------------------------------------------------ Names

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // The name must be unambiguously assignable to itself (not too short, not a generic word)
    fun makeUnique(firma: String): Boolean = Verfahren.businessMatches(firma, Verfahren.shortSecurityName(firma))

    // Search name: short name, only letters, digits, spaces, & . and -; null if it is not unambiguous
    fun searchName(firma: String): String? {
        if (!makeUnique(firma)) return null
        val n = Verfahren.shortSecurityName(firma).filter { it.isLetterOrDigit() || it == ' ' || it == '&' || it == '.' || it == '-' }.trim()
            .let { if (it.startsWith("the ", ignoreCase = true)) it.drop(4).trim() else it }
        return n.takeIf { it.length >= 3 }
    }

    // Words of a title in lower case without accents, without „'s“, „&“ and „and“
    internal fun wordList(s: String): List<String> {
        val ohne = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return ohne.lowercase().replace(Regex("[’']s\\b"), "").replace('&', ' ').split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() && it != "and" }
    }

    private val ZUSATZ = setOf("inc", "corp", "corporation", "co", "company", "llc", "ltd", "limited", "lp", "plc", "usa", "us", "group", "holdings", "na", "sa", "nv", "ag", "se")

    // Position of the company name as a contiguous word sequence in the title, -1 without a hit. With the end of the sequence.
    private fun letterFinding(firma: String, titel: List<String>): Pair<Int, Int>? {
        val f = wordList(Verfahren.shortSecurityName(firma))
        if (f.isEmpty() || f.size > titel.size) return null
        for (i in 0..titel.size - f.size) if (titel.subList(i, i + f.size) == f) return i to i + f.size
        return null
    }

    // Title of an agency (CMA): the name appears in it as a sequence of words
    fun titleNames(firma: String, titel: String): Boolean = makeUnique(firma) && letterFinding(firma, wordList(titel)) != null

    // Side of a file („Boeing Co.“, „Boeing Co. and Beispiel Person“): one of the parties matches the company unambiguously
    private val PARTEIEN = Regex("\\s+and\\s+|;|\\s+et\\s+al\\.?|,\\s*et\\s+al\\.?|,\\s*individually.*")

    private fun pageMatches(firma: String, seite: String): Boolean {
        val s = seite.trim().trim(',', '.', ' ')
        if (s.isEmpty()) return false
        return Verfahren.fitsTo(firma, s) || s.split(PARTEIEN).any { it.isNotBlank() && Verfahren.fitsTo(firma, it.trim().trim(',', '.', ' ')) }
    }

    private val VERSUS = Regex("\\s+vs?\\.?\\s+", RegexOption.IGNORE_CASE)

    private val SAMMEL = Regex(
        "\\b(securities|shareholder|stockholder|derivative|antitrust|litigation|privacy|data breach|products|product|patent|consumer|erisa|employment|wage|" +
            "marketing|sales practices|opioid|mdl|class action|merger)\\b.*", RegexOption.IGNORE_CASE,
    )

    // The company's role from the case name: left plaintiff, right defendant, „In re X Securities Litigation“ as defendant.
    // Null if the company does not appear unambiguously.
    fun roleOf(firma: String, name: String): Rolle? {
        val n = name.replace(' ', ' ').trim()
        val teile = n.split(VERSUS, limit = 2)
        if (teile.size == 2) return when {
            pageMatches(firma, teile[0]) -> Rolle.KLAEGER
            pageMatches(firma, teile[1]) -> Rolle.BEKLAGTER
            else -> null
        }
        val r = Regex("^in re:?\\s+", RegexOption.IGNORE_CASE).find(n) ?: return null
        val rest = n.substring(r.range.last + 1).replace(SAMMEL, "").trim().trim(',', '.', ' ')
        return if (pageMatches(firma, rest)) Rolle.BEKLAGTER else null
    }

    // Subject area from text (type of action, case name, subject matter, department)
    fun rateArea(text: String): Gebiet {
        val t = text.lowercase()
        fun hasEntry(vararg w: String) = w.any { t.contains(it) }
        return when {
            hasEntry("securit") -> Gebiet.WERTPAPIER
            hasEntry("antitrust", "sherman", "clayton", "price fixing", "price-fixing", "cartel", "competition", "state aid", "dominant position", "restrictive practices") -> Gebiet.KARTELL
            hasEntry("merger", "concentration") -> Gebiet.FUSION
            hasEntry("patent", "copyright", "trademark", "trade mark", "lanham") -> Gebiet.SCHUTZRECHTE
            hasEntry("product liab", "products liab", "prod. liab", "recall", "opioid", "talc", "misbrand", "adulterat", "medical device", "personal inj") -> Gebiet.PRODUKT
            hasEntry("employ", "labor", "wage", "flsa", "erisa", "discriminat", "title vii", "workers") -> Gebiet.ARBEIT
            hasEntry("environment", "clean air", "clean water", "cercla", "superfund", "pollution", "emission") -> Gebiet.UMWELT
            hasEntry("consumer", "privacy", "data breach", "tcpa", "truth in lending", "fair credit", "debt collection", "deceptive", "false advertising") -> Gebiet.VERBRAUCHER
            hasEntry("false claims", "fcpa", "foreign corrupt", "corrupt", "bribe", "bribery", "fraud") -> Gebiet.BETRUG
            else -> Gebiet.SONSTIGE
        }
    }

    private fun JsonObject.text(k: String): String? = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }?.trim()?.takeIf { it.isNotEmpty() }

    private fun u(s: String) = URLEncoder.encode(s, "UTF-8")

    // ------------------------------------------------------------ CourtListener

    const val CL_BASIS = "https://www.courtlistener.com"
    const val CL_SUCHE = "$CL_BASIS/api/rest/v4/search/"

    // Search address: case name with the company name as a word sequence, newest first. urteile: judgments instead of files. Null with
    // a name that is not unambiguous.
    fun courtListenerUrl(firma: String, urteile: Boolean): String? {
        val n = searchName(firma) ?: return null
        return CL_SUCHE + "?type=" + (if (urteile) "o" else "r") + "&q=" + u("caseName:\"$n\"") + "&order_by=" + u("dateFiled desc")
    }

    // Web page of the search in the court files (to open in the browser without a token)
    fun courtListenerWebUrl(firma: String): String = CL_BASIS + "/?type=r&q=" + u("caseName:\"" + Verfahren.shortSecurityName(firma) + "\"")

    class ClSeite(val faelle: List<Fall>, val weiter: String?)

    // One page of the search; the address of the next one only if it belongs to CourtListener
    fun parseCourtListener(text: String, firma: String, urteile: Boolean): ClSeite = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val weiter = w.text("next")?.takeIf { it.startsWith("$CL_BASIS/api/") }
        val faelle = w["results"]!!.jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            val name = o.text("caseName") ?: return@mapNotNull null
            val wer = roleOf(firma, name) ?: return@mapNotNull null
            val datum = o.text("dateFiled")?.take(10).orEmpty()
            val ende = o.text("dateTerminated")
            val pfad = o.text("docket_absolute_url") ?: o.text("absolute_url").orEmpty()
            val link = if (pfad.startsWith("/")) CL_BASIS + pfad else pfad
            val stelle = o.text("court_citation_string") ?: o.text("court").orEmpty()
            val sach = rateArea(listOfNotNull(o.text("suitNature"), o.text("cause"), name).joinToString(" "))
            Fall(
                Quelle.COURTLISTENER, if (urteile) Art.URTEIL else Art.VERFAHREN, name, stelle, sach, wer, datum,
                if (urteile) Stand.ABGESCHLOSSEN else if (ende == null) Stand.OFFEN else Stand.ABGESCHLOSSEN, null, link,
            )
        }.distinctBy { it.link.ifBlank { it.titel + it.datum } }
        ClSeite(faelle, weiter)
    }.getOrDefault(ClSeite(emptyList(), null))

    // ------------------------------------------------------------ EU courts (CELLAR)

    const val EU_SPARQL = "https://publications.europa.eu/webapi/rdf/sparql"

    // Judgments of the CJEU and the General Court (CELEX 6JJJJCJ and 6JJJJTJ) with the name in the title, newest first
    fun euCasesUrl(firma: String, ab: LocalDate): String? {
        val n = searchName(firma)?.lowercase()?.filter { it.isLetterOrDigit() || it == ' ' || it == '&' || it == '.' || it == '-' } ?: return null
        val q = "PREFIX cdm: <http://publications.europa.eu/ontology/cdm#>\n" +
            "SELECT ?celex ?t ?d WHERE {\n" +
            " ?w cdm:resource_legal_id_celex ?celex .\n ?w cdm:work_date_document ?d .\n" +
            " ?e cdm:expression_belongs_to_work ?w .\n" +
            " ?e cdm:expression_uses_language <http://publications.europa.eu/resource/authority/language/ENG> .\n" +
            " ?e cdm:expression_title ?t .\n" +
            " FILTER(CONTAINS(LCASE(STR(?t)), \"$n\"))\n" +
            " FILTER(REGEX(STR(?celex), \"^6[0-9]{4}(CJ|TJ)[0-9]+\$\"))\n" +
            " FILTER(?d >= \"$ab\"^^<http://www.w3.org/2001/XMLSchema#date>)\n" +
            "} ORDER BY DESC(?d) LIMIT 80"
        return EU_SPARQL + "?query=" + u(q)
    }

    private val CELEX = Regex("^6\\d{4}(CJ|TJ)\\d+$")

    // Judgments in which the company is a party and which concern a subject area of the company (competition, intellectual property, products,
    // environment, labor, consumers). Title: „Judgment ... .#Parteien.#Gegenstand – ...#Case ...“
    fun parseEuCases(text: String, firma: String): List<Fall> = runCatching {
        json.parseToJsonElement(text).jsonObject["results"]!!.jsonObject["bindings"]!!.jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            val celex = o["celex"]?.jsonObject?.text("value") ?: return@mapNotNull null
            if (!CELEX.matches(celex)) return@mapNotNull null
            val titel = (o["t"]?.jsonObject?.text("value") ?: return@mapNotNull null).replace(' ', ' ')
            val teile = titel.split('#')
            if (teile.size < 3) return@mapNotNull null
            val parteien = teile[1].trim().trimEnd('.').trim()
            val wer = roleOf(firma, parteien) ?: return@mapNotNull null
            val sach = rateArea(teile[2])
            if (sach == Gebiet.SONSTIGE || sach == Gebiet.BETRUG) return@mapNotNull null
            val datum = o["d"]?.jsonObject?.text("value")?.take(10).orEmpty()
            Fall(
                Quelle.EU, Art.URTEIL, parteien, if (celex.contains("CJ")) "EuGH" else "EuG", sach, wer, datum, Stand.ABGESCHLOSSEN, null,
                "https://eur-lex.europa.eu/legal-content/EN/TXT/?uri=CELEX:$celex",
            )
        }.distinctBy { it.link }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------ CMA (GOV.UK)

    const val CMA_BASIS = "https://www.gov.uk"

    fun cmaUrl(firma: String): String? {
        val n = searchName(firma) ?: return null
        return "$CMA_BASIS/api/search.json?filter_document_type=cma_case&count=50&q=" + u(n) +
            listOf("title", "link", "public_timestamp", "case_state", "case_type", "outcome_type", "opened_date").joinToString("") { "&fields=$it" }
    }

    // Field as a list (first entry) or as a single value
    private fun JsonObject.firstEtfMatch(k: String): String? = runCatching {
        when (val w = this[k]) {
            is JsonArray -> w.firstOrNull()?.jsonPrimitive?.contentOrNull
            is JsonPrimitive -> w.contentOrNull
            else -> null
        }
    }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    // CMA cases whose title names the company name. Mergers with clearance are dropped (no objection).
    fun parseCmaCases(text: String, firma: String): List<Fall> = runCatching {
        json.parseToJsonElement(text).jsonObject["results"]!!.jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            val titel = o.text("title") ?: return@mapNotNull null
            if (!titleNames(firma, titel)) return@mapNotNull null
            val typ = o.firstEtfMatch("case_type").orEmpty()
            val ausgang = o.firstEtfMatch("outcome_type").orEmpty()
            if (typ == "mergers" && ausgang.contains("clearance")) return@mapNotNull null
            val gebiet = when {
                typ == "mergers" -> Gebiet.FUSION
                typ == "consumer-enforcement" -> Gebiet.VERBRAUCHER
                typ in setOf("ca98-and-civil-cartels", "criminal-cartels", "digital-markets-unit", "markets", "competition-disqualification") -> Gebiet.KARTELL
                else -> Gebiet.SONSTIGE
            }
            val stand = when (o.firstEtfMatch("case_state")) {
                "open" -> Stand.OFFEN
                "closed" -> Stand.ABGESCHLOSSEN
                else -> Stand.UNBEKANNT
            }
            val datum = (o.text("opened_date") ?: o.text("public_timestamp"))?.take(10).orEmpty()
            val pfad = o.text("link") ?: return@mapNotNull null
            Fall(Quelle.CMA, Art.BEHOERDE, titel.trim(), "CMA", gebiet, Rolle.UNBEKANNT, datum, stand, null, if (pfad.startsWith("/")) CMA_BASIS + pfad else pfad)
        }.distinctBy { it.link }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------ Department of Justice

    const val DOJ_BASIS = "https://www.justice.gov/api/v1/press_releases.json"

    fun dojUrl(firma: String): String? {
        val n = searchName(firma) ?: return null
        return DOJ_BASIS + "?parameters%5Btitle%5D=" + u(n) + "&pagesize=50&sort=date&direction=DESC&fields=title,date,url,component"
    }

    // Word after the company name: only verbs and connecting words of a release about the company (never „Engineer“,
    // „Executive“, „Supplier“ and other roles of persons or unrelated companies)
    private val NACH = setOf(
        "agrees", "agree", "agreed", "pay", "pays", "paid", "plead", "pleads", "pleaded", "admits", "admit", "settle", "settles", "settled",
        "resolve", "resolves", "charged", "indicted", "convicted", "sentenced", "fined", "sued", "sues", "ordered", "enters", "entered",
        "forfeit", "forfeits", "subsidiary", "to", "will", "must", "for", "over", "in", "of", "with",
    )

    private val ANLASS = setOf(
        "agrees", "agree", "agreed", "pay", "pays", "paid", "plead", "pleads", "pleaded", "guilty", "settle", "settles", "settled", "settlement",
        "resolve", "resolves", "resolution", "charged", "charges", "indicted", "indictment", "convicted", "sentenced", "fine", "fined",
        "penalty", "penalties", "sues", "sued", "lawsuit", "complaint", "decree", "prosecution", "forfeit", "forfeiture", "admits",
    )

    private val VOR_FREMD = setOf("from", "at", "by", "to", "defrauding", "defrauded", "bribing", "bribed", "victimizing", "former")

    private val VERGLEICH = setOf("agrees", "agree", "agreed", "pay", "pays", "paid", "pleads", "pleaded", "guilty", "settle", "settles", "settled", "settlement", "resolve", "resolves", "sentenced", "fined")

    private fun entitiesOf(s: String) = s.replace("&amp;", "&").replace("&#039;", "'").replace("&quot;", "\"").replace("&#x27;", "'").replace("&nbsp;", " ").trim()

    // Release about the company as accused or settling party: name in the title, followed by a verb or connecting word
    // (additions such as „Inc.“ in between are allowed), in the title a word for settlement, penalty or indictment
    fun dojMatches(firma: String, titel: String): Boolean {
        if (!makeUnique(firma)) return false
        val t = wordList(titel)
        val (start, ende) = letterFinding(firma, t) ?: return false
        if (t.none { it in ANLASS }) return false
        // „Kickbacks from X“, „Employee at X“, „Defrauding X“: the company is the injured party or employer, not a party
        if (start > 0 && t[start - 1] in VOR_FREMD) return false
        var i = ende
        while (i < t.size && t[i] in ZUSATZ) i++
        return i >= t.size || t[i] in NACH
    }

    private val BETRAG = Regex("""\$\s?(\d[\d,]*(?:\.\d+)?)(?:\s*(billion|million|thousand)|(bn|mn|[bmk])(?![a-z]))?""", RegexOption.IGNORE_CASE)

    // Highest dollar amount in the title („$2.2 Billion“, „$18 Million“, „$29.5M“, „$50,000“); null without an amount
    fun amountFromTitle(titel: String): Double? = BETRAG.findAll(titel).mapNotNull { m ->
        val zahl = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return@mapNotNull null
        val einheit = m.groupValues[2].ifEmpty { m.groupValues[3] }.lowercase()
        zahl * when (einheit) { "billion", "bn", "b" -> 1e9; "million", "mn", "m" -> 1e6; "thousand", "k" -> 1e3; else -> 1.0 }
    }.maxOrNull()

    fun parseDojCases(text: String, firma: String, ab: LocalDate): List<Fall> = runCatching {
        val gesehen = HashSet<String>()
        json.parseToJsonElement(text).jsonObject["results"]!!.jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            val titel = entitiesOf(o.text("title") ?: return@mapNotNull null)
            if (!dojMatches(firma, titel)) return@mapNotNull null
            val sek = o.text("date")?.toLongOrNull() ?: return@mapNotNull null
            val datum = LocalDate.ofEpochDay(sek / 86_400L)
            if (datum < ab) return@mapNotNull null
            // The same release often appears at several prosecutors' offices
            if (!gesehen.add(wordList(titel).joinToString(" "))) return@mapNotNull null
            val abt = runCatching { o["component"]!!.jsonArray.joinToString(" ") { it.jsonObject.text("name").orEmpty() } }.getOrDefault("")
            val link = o.text("url") ?: return@mapNotNull null
            val vergleich = wordList(titel).any { it in VERGLEICH }
            Fall(
                Quelle.DOJ, Art.BEHOERDE, titel, "DOJ", rateArea("$titel $abt"), Rolle.BEKLAGTER, datum.toString(),
                if (vergleich) Stand.ABGESCHLOSSEN else Stand.UNBEKANNT, amountFromTitle(titel), link,
            )
        }
    }.getOrDefault(emptyList())
}

// Fetch: EU courts, CMA and Department of Justice without a key, CourtListener with a token. Results stay in memory for
// twelve hours.
object KlagenAbruf {
    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Klagen.Ergebnis>>()
    private const val GUELTIG_MS = 12 * 3_600_000L

    private suspend fun text(url: String, max: Int, lesezeitS: Int = 0): String? {
        val a = runCatching { api.buildRequest(url, mapOf("Accept" to "application/json"), max = max, lesezeitS = lesezeitS) }.getOrNull() ?: return null
        return a.takeIf { it.ok }?.text
    }

    // Without a key: EU, CMA, DOJ. Empty result if nothing was found or the name is not unambiguous.
    // The three bodies run at the same time; teil reports CMA and DOJ as soon as both are there, because the EU query often
    // takes more than a minute.
    suspend fun loadFrom(
        firma: String, jetzt: Long = System.currentTimeMillis(), heute: LocalDate = LocalDate.now(java.time.ZoneOffset.UTC),
        teil: (Klagen.Ergebnis) -> Unit = {},
    ): Klagen.Ergebnis {
        val n = Klagen.searchName(firma) ?: return Klagen.Ergebnis(emptyList())
        val schluessel = "frei|" + n.lowercase()
        speicher[schluessel]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return it.second }
        return sperre.withLock {
            speicher[schluessel]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
            val ab = heute.minusYears(10)
            // If a body does not answer, the result applies to this display but is not remembered
            val vollstaendig = java.util.concurrent.atomic.AtomicBoolean(true)
            fun isOutage(): List<Klagen.Fall> { vollstaendig.set(false); return emptyList() }
            coroutineScope {
                val eu = async { Klagen.euCasesUrl(firma, ab)?.let { u -> text(u, 3_000_000, lesezeitS = 70)?.let { Klagen.parseEuCases(it, firma) } ?: isOutage() }.orEmpty() }
                val cma = async { Klagen.cmaUrl(firma)?.let { u -> text(u, 3_000_000)?.let { Klagen.parseCmaCases(it, firma) } ?: isOutage() }.orEmpty() }
                val doj = async { Klagen.dojUrl(firma)?.let { u -> text(u, 3_000_000)?.let { Klagen.parseDojCases(it, firma, ab) } ?: isOutage() }.orEmpty() }
                val schnell = cma.await() + doj.await()
                if (schnell.isNotEmpty()) teil(Klagen.Ergebnis(schnell))
                val e = Klagen.Ergebnis(schnell + eu.await())
                if (vollstaendig.get()) speicher[schluessel] = jetzt to e
                e
            }
        }
    }

    // With a token: up to two pages of files and one page of judgments (three fetches, the quota allows four per minute).
    // holen delivers the text of a CourtListener address or null (access rejected, limit, network).
    suspend fun germanCourtName(
        firma: String, token: String, holen: suspend (String) -> String?,
        jetzt: Long = System.currentTimeMillis(),
    ): Klagen.Ergebnis? {
        val n = Klagen.searchName(firma) ?: return null
        if (token.isBlank()) return null
        val schluessel = "cl|" + n.lowercase() + "|" + token.hashCode()
        speicher[schluessel]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return it.second }
        return sperre.withLock {
            speicher[schluessel]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
            val aus = ArrayList<Klagen.Fall>()
            var url = Klagen.courtListenerUrl(firma, false)
            var mehr = false
            var seiten = 0
            while (url != null && seiten < 2) {
                val t = holen(url) ?: return@withLock null
                val s = Klagen.parseCourtListener(t, firma, false)
                aus += s.faelle
                url = s.weiter
                seiten++
            }
            if (url != null) mehr = true
            var urteileDa = true
            Klagen.courtListenerUrl(firma, true)?.let { u -> holen(u).let { t -> if (t == null) urteileDa = false else aus += Klagen.parseCourtListener(t, firma, true).faelle } }
            val e = Klagen.Ergebnis(aus.distinctBy { it.link.ifBlank { it.titel + it.datum } }, mehr)
            if (urteileDa) speicher[schluessel] = jetzt to e
            e
        }
    }
}
