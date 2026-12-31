package app.tryfolio.market

import app.tryfolio.engine.LaenderAdjektive
import app.tryfolio.engine.OrgGrafik.InfoArt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [0.81] Wikipedia summary for a box of an organization chart (subsidiary, person without an entry, body, party, parliament,
// court, agency). Fetched only on tap. Matching:
//  1. With Wikidata ID (subsidiary from GLEIF/Wikidata): sitelink of the entry, the summary must name the same entry.
//  2. Otherwise Wikipedia full-text search (REST search/page) by name; for institutions with the country. A hit counts only
//     if it is unambiguous (company: same name without legal form, person: same name, institution: title equals name plus country
//     or only the country as addition, otherwise same title with a reference to the country in the short description) and the summary is
//     an article (no disambiguation). Persons and institutions with a country must name the country in the description or the start of the text.
//  Better "no article found" with a search link than a wrong article.
// Text under CC BY-SA 4.0 (author notice in the sheet), images only with a checked free license (NetzWiki.checkImage).
object OrgInfo {
    // landA2: ISO alpha-2 of the country (country adjectives from LaenderAdjektive); firma: company of a person without ID (group)
    class Anfrage(
        val name: String, val art: InfoArt, val landDe: String = "", val landEn: String = "", val qid: String = "",
        val landA2: String = "", val firma: String = "",
        // Holders from SEC filings (funds, managers, subsidiary of a group): if no article is found for the exact name, the
        // article of the brand behind it counts ("Vanguard Capital Management" equals "The Vanguard Group")
        val halter: Boolean = false,
    ) {
        fun countryOf(sprache: String): String = if (sprache == "de") landDe.ifBlank { landEn } else landEn.ifBlank { landDe }

        // Entry in the device's storage
        fun keyOf(sprache: String): String = listOf(sprache, art.name, name, landDe, qid, landA2, firma).joinToString("|") + (if (halter) "|halter3" else "")
    }

    class Treffer(val titel: String, val schluessel: String, val beschreibung: String)

    // Fetch failed (no network, Wikipedia throttles): not stored
    class Fehlschlag : Exception("Wikipedia nicht erreichbar")

    private val json = Json { ignoreUnknownKeys = true }

    // ------------------------------------------------------------ Addresses

    fun searchUrl(sprache: String, suche: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/rest.php/v1/search/page?q=${enc(suche)}&limit=5"

    // Search in Wikipedia for the case without an unambiguous article
    fun searchLink(sprache: String, suche: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/index.php?search=${enc(suche)}"

    // [0.90] Party names come with an abbreviation in parentheses ("Christlich Demokratische Union (CDU)"): the article carries the name without it
    internal fun withoutLegalSuffix(name: String): String {
        val k = name.replace(Regex("\\s*\\([^()]{1,12}\\)\\s*$"), "").trim()
        return if (k.length >= 4 && ' ' in k) k else name
    }

    // Search text for the link: for institutions with country
    fun nameSearchText(a: Anfrage, sprache: String): String {
        val land = a.countryOf(sprache)
        return if (a.art == InfoArt.INSTITUTION && land.isNotBlank() && !containsCountry(a.name, land)) "${a.name} $land" else a.name
    }

    // Search queries in the order of attempts: institutions first with country ("Supreme Court Japan"), then only the name
    fun searchTerms(a: Anfrage, sprache: String): List<String> {
        val land = a.countryOf(sprache)
        // Person of a group without ID: first name and company, then the name
        if (a.art == InfoArt.PERSON && a.firma.isNotBlank()) return listOf(a.name, "${a.name} ${a.firma}").distinct()
        // Person: also without a single letter in the middle ("Donald J. Trump" equals "Donald Trump")
        if (a.art == InfoArt.PERSON) return listOf(a.name, a.name.split(' ').filter { !(it.length <= 2 && it.endsWith('.')) }.joinToString(" ")).filter { it.isNotBlank() }.distinct()
        if (a.art == InfoArt.FIRMA && a.halter) return companyNameVariants(a.name)
        val kurz = if (a.art == InfoArt.INSTITUTION) withoutLegalSuffix(a.name) else a.name
        if (a.art != InfoArt.INSTITUTION || land.isBlank() || containsCountry(a.name, land)) return listOf(kurz, a.name).distinct()
        return listOf("$kurz $land", kurz, a.name).distinct()
    }

    // Additions that for funds and managers only name the company within the brand ("Capital Management", "Fund Advisors", "Trust Co")
    private val BESCHREIBER = setOf(
        "capital", "management", "managers", "manager", "advisors", "advisers", "advisor", "adviser", "fund", "funds", "trust", "trustees", "global",
        "investors", "investor", "investment", "investments", "asset", "assets", "partners", "holdings", "holding", "group", "services",
        "financial", "securities", "associates", "institutional", "international", "company", "fiduciary", "wealth", "research", "counsel", "na",
    )

    // Search terms for a holder: the name, then step by step without legal form and without these additions at the end (at most four).
    // Pure additions ("Global", "Capital") are not a term.
    internal fun companyNameVariants(name: String): List<String> {
        val voll = name.trim()
        val t = voll.split(Regex("\\s+")).filter { it.isNotBlank() }.toMutableList()
        val aus = linkedSetOf(voll)
        while (t.size > 1) {
            val k = wordList(t.last()).joinToString("")
            if (k.isNotEmpty() && k !in RECHTSFORM && k !in BESCHREIBER) break
            t.removeAt(t.size - 1)
            val v = t.joinToString(" ").trimEnd(',', ' ')
            if (v.isNotBlank() && !wordList(v).all { it in BESCHREIBER || it in RECHTSFORM }) aus += v
        }
        return aus.filter { it.isNotBlank() }.take(4)
    }

    // Does the short text of a hit describe an asset manager, a bank or a financial company? (Wikipedia, Wikidata)
    internal fun isFinanceDescription(beschreibung: String): Boolean {
        val t = wordList(beschreibung).joinToString(" ")
        return listOf(
            "invest", "asset", "fund", "financ", "bank", "manag", "hedge", "wealth", "pension", "insur", "broker", "vermogen", "anlage", "finanz",
            "kapital", "versicher", "holding", "trust",
        ).any { it in t }
    }

    // Brand behind the name: first hit of the search whose title starts with the same word and which is a financial company
    // (never disambiguations or bracketed titles). So the article on "BlackRock" counts for "BlackRock Fund Advisors", but never "Geode" (mineral).
    fun brandMatch(treffer: List<Treffer>, a: Anfrage): Treffer? {
        val erst = wordList(a.name).firstOrNull { it != "the" } ?: return null
        return treffer.firstOrNull { x -> '(' !in x.titel && wordList(x.titel).firstOrNull { it != "the" } == erst && isFinanceDescription(x.beschreibung) }
    }

    // Does the article describe a different company than the name (the brand or group behind it)? Then a note is shown in the sheet.
    fun isDifferentName(name: String, titel: String): Boolean = titel.isNotBlank() && companyCore(name) != companyCore(titel)

    private fun containsCountry(name: String, land: String): Boolean {
        val lw = wordList(land).filter { it !in STOPP }
        val nw = wordList(name)
        return lw.isNotEmpty() && lw.all { it in nw }
    }

    // ------------------------------------------------------------ Words

    private val STOPP = setOf("of", "the", "de", "der", "die", "das", "des", "du", "la", "le", "les", "el", "von", "van", "y", "and", "und", "for", "fur", "a", "an", "in", "im")

    // Parts of country names that prove nothing on their own
    private val GENERISCH = setOf(
        "republic", "republik", "federal", "bundes", "kingdom", "konigreich", "konigreichs", "united", "states", "state", "staaten", "vereinigte",
        "vereinigten", "vereinigtes", "islands", "island", "inseln", "democratic", "demokratische", "people", "peoples", "volks", "north", "south",
        "nord", "sud", "new", "neu", "great", "grosse", "arab", "emirates", "federation", "foderation",
    )

    // Short forms when the name consists only of general parts
    private val ALIAS = mapOf(
        "united states" to listOf("us", "u s", "usa", "american", "america"),
        "vereinigte staaten" to listOf("us", "u s", "usa", "american", "america", "amerikanisch", "amerikanische"),
        "united kingdom" to listOf("uk", "u k", "british", "britain", "english", "scottish", "welsh"),
        "vereinigtes konigreich" to listOf("uk", "u k", "british", "britain", "britisch", "britische", "englisch", "englische"),
    )

    private val NICHT_WORT = Regex("[^\\p{L}\\p{N}]+")
    private val MARKEN = Regex("\\p{M}+")

    // Lowercase without accents, only letters and digits
    internal fun wordList(s: String): List<String> =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(MARKEN, "").lowercase().replace("&", " and ")
            .split(NICHT_WORT).filter { it.isNotEmpty() }

    private val RECHTSFORM = setOf(
        "inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "nv", "se", "ag", "sa", "llc", "lp", "gmbh", "kg", "kgaa",
        "ab", "as", "a", "s", "p", "oyj", "oy", "asa", "spa", "srl", "bv", "pty", "ltda", "sas", "sarl", "aps", "and",
    )

    // Name of the company without legal form at the end and without "The" in front ("Novo Nordisk A/S" equals "Novo Nordisk"); at least one word remains
    internal fun companyCore(name: String): String {
        val w = wordList(name).toMutableList()
        while (w.size > 1 && w.last() in RECHTSFORM) w.removeAt(w.size - 1)
        if (w.size > 1 && w.first() == "the") w.removeAt(0)
        return w.joinToString(" ")
    }

    // Does the text name the country? Name in one of the two languages, country adjectives and demonyms (LaenderAdjektive, "French",
    // "deutsch", "Dutch") and the short form "US"/"UK".
    internal fun mentionedSymbols(text: String, land: String, a2: String = "", landAnders: String = ""): Boolean {
        if (a2.isNotBlank()) {
            val tw = wordList(text)
            if (tw.any { LaenderAdjektive.fitsTo(it, a2) }) return true
        }
        return listOf(land, landAnders).filter { it.isNotBlank() }.any { mentionsName(text, it) }
    }

    // Name of the company in the text (core without legal form as a contiguous word sequence)
    internal fun isCompanyMentioned(text: String, firma: String): Boolean {
        val kern = companyCore(firma)
        if (kern.isBlank()) return false
        return " $kern " in " " + wordList(text).joinToString(" ") + " "
    }

    // Name of the country in the text (also as start of a word with the first four letters, short names in full)
    private fun mentionsName(text: String, land: String): Boolean {
        val lw = wordList(land).filter { it !in STOPP }
        if (lw.isEmpty()) return false
        val tw = wordList(text)
        val kern = lw.filter { it !in GENERISCH && it.length >= 3 }
        if (kern.isNotEmpty()) return kern.any { k -> val st = if (k.length >= 5) k.take(4) else k; tw.any { it.startsWith(st) } }
        val flach = " " + tw.joinToString(" ") + " "
        val phrase = lw.joinToString(" ")
        return " $phrase " in flach || ALIAS[phrase]?.any { " $it " in flach } == true
    }

    // ------------------------------------------------------------ Reading and selection

    // Hits of the search; null for an unreadable response
    fun matchFor(antwort: String): List<Treffer>? = runCatching {
        json.parseToJsonElement(antwort).jsonObject["pages"]!!.jsonArray.mapNotNull { p ->
            val o = p as? JsonObject ?: return@mapNotNull null
            val titel = o["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Treffer(titel, o["key"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: titel.replace(' ', '_'), o["description"]?.jsonPrimitive?.contentOrNull.orEmpty())
        }
    }.getOrNull()

    // Unambiguous hit or null
    fun chooseValue(treffer: List<Treffer>, a: Anfrage, sprache: String): Treffer? {
        val name = if (a.art == InfoArt.INSTITUTION) withoutLegalSuffix(a.name) else a.name
        val art = a.art
        val land = a.countryOf(sprache)
        val n = wordList(name)
        if (n.isEmpty()) return null
        return when (art) {
            InfoArt.FIRMA -> {
                val v = companyCore(name)
                if (v.isEmpty()) return null
                val gleich = treffer.filter { companyCore(it.titel) == v }
                // Several titles with the same core ("Apple", "Apple Inc."): only if the name itself states the legal form does the exact title count
                gleich.singleOrNull() ?: if (n.size > v.split(' ').size) gleich.firstOrNull { wordList(it.titel) == n } else null
            }
            InfoArt.PERSON -> treffer.filter { '(' !in it.titel && NetzWiki.personMatches(name, it.titel) }.singleOrNull()
            InfoArt.INSTITUTION -> {
                val lw = wordList(land).filter { it !in STOPP }
                // Country word: name of the country or its adjective ("Deutscher Bundestag", "French Senate")
                // Second case: "Deutschlands" for the country "Deutschland"
                fun isCountryWord(w: String) = w in lw || (w.endsWith("s") && w.dropLast(1) in lw) || LaenderAdjektive.fitsTo(w, a.landA2)
                val kern = n.filter { it !in STOPP && !isCountryWord(it) }
                // Title = name with the country as addition ("Supreme Court of Japan")
                if (lw.isNotEmpty() || a.landA2.isNotBlank()) {
                    val gleich = treffer.filter { x ->
                        val w = wordList(x.titel)
                        w.any { isCountryWord(it) } && w.filter { it !in STOPP && !isCountryWord(it) } == kern
                    }
                    gleich.singleOrNull()?.let { return it }
                }
                treffer.filter { wordList(it.titel) == n }.singleOrNull()?.let { return it }
                if (lw.isEmpty() && a.landA2.isBlank()) return null
                // Title contains all words of the name (different addition), the short description names the country
                val rest = n.filter { it !in STOPP }
                treffer.filter { x -> val w = wordList(x.titel); rest.all { it in w } && mentionedSymbols(x.beschreibung, land, a.landA2, a.landDe.ifBlank { a.landEn }) }.singleOrNull()
            }
        }
    }

    // Summary of an article; null for a disambiguation, too short text or unreadable response
    class Lesung(val qid: String, val beschreibung: String, val z: NetzWiki.Zusammenfassung)

    fun readFrom(antwort: String, sprache: String): Lesung? = runCatching {
        val o = json.parseToJsonElement(antwort).jsonObject
        val q = o["wikibase_item"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val z = NetzWiki.summaryOf(antwort, sprache, q) ?: return null
        Lesung(q, o["description"]?.jsonPrimitive?.contentOrNull.orEmpty(), z)
    }.getOrNull()

    // Does the article match the box? Companies and box without country: yes. Otherwise the title names the country, or the description
    // or the start of the text does.
    fun isConfirmedMatch(a: Anfrage, sprache: String, titel: String, beschreibung: String, auszug: String): Boolean {
        val text = beschreibung + " " + auszug.take(1000)
        // Person of a group without ID: the summary must name the company
        if (a.art == InfoArt.PERSON && a.firma.isNotBlank()) return isCompanyMentioned(text, a.firma)
        val land = a.countryOf(sprache)
        if (a.art == InfoArt.FIRMA || (land.isBlank() && a.landA2.isBlank())) return true
        val lw = wordList(land).filter { it !in STOPP }
        if (wordList(titel).any { it in lw || LaenderAdjektive.fitsTo(it, a.landA2) }) return true
        return mentionedSymbols(text.take(700), land, a.landA2, if (sprache == "de") a.landEn else a.landDe)
    }

    // ------------------------------------------------------------ Profile

    fun profileOf(l: Lesung, bild: NetzWiki.BildErgebnis): NetzWiki.Profil = NetzWiki.Profil(
        qid = l.qid, label = l.z.titel, beschreibung = l.beschreibung, sprache = l.z.sprache, titel = l.z.titel, artikel = l.z.seite,
        auszug = l.z.auszug, bild = bild.bild, bildSeite = bild.bildSeite, bildUrheber = bild.lizenz?.urheber.orEmpty(),
        bildLizenz = bild.lizenz?.lizenz.orEmpty(), bildLizenzUrl = bild.lizenz?.lizenzUrl.orEmpty(),
    )

    // Whole path. null: no unambiguous article. A failure (no network, Wikipedia blocked) throws Fehlschlag.
    // sperre: Wikipedia throttles (no further fetch).
    suspend fun loadFrom(
        a: Anfrage, sprache: String, enc: (String) -> String, sperre: () -> Boolean, holen: suspend (String) -> String?,
    ): NetzWiki.Profil? {
        val reihe = WikiRueckfall.seriesOf(sprache == "de", gegenrichtung = true)
        suspend fun getOrFetch(url: String): String? {
            if (sperre()) throw Fehlschlag()
            val t = holen(url)
            if (t == null && sperre()) throw Fehlschlag()
            return t
        }
        suspend fun finishedState(l: Lesung): NetzWiki.Profil =
            profileOf(l, NetzWiki.checkImage(l.z.bild, l.z.bildSeite, sperre, holen))

        // [0.84] Hit only in the second language (the German search for "Vanguard" does not find "The Vanguard Group"): via the
        // Wikidata ID of the hit the article in the app's language, if there is one
        suspend fun inAppLanguage(l: Lesung, gefunden: String): Lesung {
            if (gefunden == reihe.first() || l.qid.isBlank()) return l
            val text = runCatching { getOrFetch(NetzWiki.entityUrl(listOf(l.qid), "sitelinks")) }.getOrNull() ?: return l
            val titel = NetzWiki.entryFor(text, l.qid)?.seiten?.get(reihe.first() + "wiki") ?: return l
            val erst = runCatching { getOrFetch(NetzWiki.urlOfSummary(reihe.first(), titel, enc))?.let { readFrom(it, reihe.first()) } }.getOrNull()
            return erst?.takeIf { it.qid == l.qid } ?: l
        }

        // 1. Wikidata ID known: sitelinks of the entry
        if (a.qid.isNotBlank()) {
            val text = getOrFetch(NetzWiki.entityUrl(listOf(a.qid), "sitelinks")) ?: throw Fehlschlag()
            val seiten = NetzWiki.entryFor(text, a.qid)?.seiten.orEmpty()
            for (l in reihe) {
                val titel = seiten[l + "wiki"] ?: continue
                val lesung = getOrFetch(NetzWiki.urlOfSummary(l, titel, enc))?.let { readFrom(it, l) } ?: continue
                if (lesung.qid == a.qid) return finishedState(lesung)
            }
            return null
        }

        // 2. Search by name
        for (l in reihe) {
            val gesehen = LinkedHashMap<String, List<Treffer>>()
            // No response is a failure (not stored), not a "no unambiguous article" for seven days
            suspend fun lies(t: Treffer): Lesung? {
                val lesung = readFrom(getOrFetch(NetzWiki.urlOfSummary(l, t.schluessel, enc)) ?: throw Fehlschlag(), l) ?: return null
                return lesung.takeIf { isConfirmedMatch(a, l, it.z.titel, it.beschreibung, it.z.auszug) }
            }
            for (begriff in searchTerms(a, l)) {
                val antwort = getOrFetch(searchUrl(l, begriff, enc)) ?: throw Fehlschlag()
                val liste = matchFor(antwort) ?: throw Fehlschlag()
                gesehen[begriff] = liste
                val t = chooseValue(liste, a, l) ?: continue
                lies(t)?.let { return finishedState(inAppLanguage(it, l)) }
            }
            // Holder without an article of its own (fund, manager): the brand's article, if it is a financial company
            if (a.art == InfoArt.FIRMA && a.halter) {
                for (liste in gesehen.values) {
                    val t = brandMatch(liste, a) ?: continue
                    lies(t)?.let { return finishedState(inAppLanguage(it, l)) }
                }
            }
        }
        return null
    }
}
