package app.tryfolio.market

import app.tryfolio.engine.Laenderrisiken
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparingly

// Sites of a company: where it has subsidiaries and which countries its annual reports name. Pure functions for reading
// the sources (SEC Exhibit 21 and Item 2, GLEIF Level 2, Wikidata) and for merging per country. The fetch is in
// FirmaHintergrundLader.kt.
object FirmaStandorte {

    // ------------------------------------------------------------ Country names

    class Land(val a2: String, val en: String, val de: String)

    // Maps jurisdictions and country names (English, German, common spellings, US states, Canadian
    // provinces, Australian states) to a country code (alpha-2).
    class Aufloeser(laender: List<Land>) {
        private val karte = HashMap<String, String>()
        private val nennungen = ArrayList<Pair<String, String>>()

        init {
            for (l in laender) {
                if (l.a2.isBlank()) continue
                for (n in listOf(l.en, l.de)) {
                    karte.putIfAbsent(Laenderrisiken.norm(n), l.a2)
                    if (n.length >= 4 && n !in MEHRDEUTIG) nennungen += n to l.a2
                }
            }
            for ((a2, namen) in ALIAS) for (n in namen) {
                karte[Laenderrisiken.norm(n)] = a2
                if (n.length >= 4 && n !in MEHRDEUTIG) nennungen += n to a2
            }
            for (s in US_STAATEN) karte.putIfAbsent(Laenderrisiken.norm(s), "US")
            for (s in CA_PROVINZEN) karte.putIfAbsent(Laenderrisiken.norm(s), "CA")
            for (s in AU_STAATEN) karte.putIfAbsent(Laenderrisiken.norm(s), "AU")
        }

        private val nennungsMuster: Regex by lazy {
            val alt = nennungen.map { it.first }.distinct().sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
            Regex("\\b(?:$alt)\\b")
        }
        private val nennungsKarte: Map<String, String> by lazy { nennungen.toMap() }

        private fun singleOf(t: String): String? {
            val k = Laenderrisiken.norm(t)
            if (k.isEmpty()) return null
            karte[k]?.let { return it }
            val ohne = t.replace(VORSATZ, "").trim()
            if (ohne != t) karte[Laenderrisiken.norm(ohne)]?.let { return it }
            return null
        }

        // Code for a jurisdiction such as "Delaware", "Cayman Islands", "England & Wales" or "Zug, Switzerland"
        fun a2(text: String): String? {
            val t = text.replace("&", " and ").replace(Regex("\\s+"), " ").trim().trimEnd('.', ',', ';', ':')
            if (t.isEmpty() || t.length > 60) return null
            singleOf(t)?.let { return it }
            val teile = t.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
            if (teile.size > 1) {
                singleOf(teile.last())?.let { return it }
                singleOf(teile.first())?.let { return it }
            }
            // "Hong Kong (SAR)": the part before the parenthesis counts, not the one in the parenthesis ("Alpha Ltd (Japan)" is a name)
            val vor = t.substringBefore('(').trim()
            if (vor.isNotEmpty() && vor != t) singleOf(vor)?.let { return it }
            return null
        }

        // All countries that a text names with their full name (upper and lower case as in the name)
        fun mentionedCompanies(text: String): Set<String> =
            nennungsMuster.findAllSparingly(text).mapNotNull { nennungsKarte[it.value] }.toSet()
    }

    private val VORSATZ = Regex("(?i)^(?:the\\s+)?(?:state|commonwealth|province|republic|kingdom|federal republic|territory|special administrative region|principality|grand duchy) of\\s+")

    // Names that without further context are also places, persons or US states
    private val MEHRDEUTIG = setOf("Georgia", "Jersey", "Guinea", "Niger", "Chad", "Jordan", "Jordanien", "Georgien", "Tschad")

    private val ALIAS: Map<String, List<String>> = mapOf(
        "GB" to listOf("UK", "U.K.", "United Kingdom", "Great Britain", "England", "Scotland", "Wales", "Northern Ireland", "England and Wales", "Vereinigtes Königreich"),
        "US" to listOf("USA", "U.S.", "U.S.A.", "United States", "United States of America"),
        "CN" to listOf("PRC", "People's Republic of China", "China"), "KR" to listOf("Korea", "South Korea", "Republic of Korea", "Korea, Republic of"),
        "RU" to listOf("Russia", "Russian Federation"), "VN" to listOf("Vietnam", "Viet Nam"), "CZ" to listOf("Czech Republic", "Czechia"),
        "HK" to listOf("Hong Kong SAR", "Hong Kong", "Hong Kong, China"), "MO" to listOf("Macao", "Macau", "Macao SAR"),
        "TW" to listOf("Taiwan", "Republic of China", "Taiwan, Province of China", "Taiwan, R.O.C."),
        "AE" to listOf("UAE", "United Arab Emirates", "Dubai", "Abu Dhabi", "DIFC", "ADGM", "Ras Al Khaimah", "Sharjah"),
        "CW" to listOf("Netherlands Antilles", "Curacao", "Curaçao"), "TR" to listOf("Turkey", "Türkiye", "Turkiye"),
        "CI" to listOf("Ivory Coast", "Cote d'Ivoire", "Côte d'Ivoire"), "SK" to listOf("Slovak Republic", "Slovakia"),
        "BN" to listOf("Brunei", "Brunei Darussalam"), "LA" to listOf("Laos", "Lao PDR"), "SY" to listOf("Syria"),
        "IR" to listOf("Iran"), "MD" to listOf("Moldova"), "BO" to listOf("Bolivia"), "VE" to listOf("Venezuela"), "TZ" to listOf("Tanzania"),
        "PS" to listOf("Palestine", "West Bank"), "MK" to listOf("Macedonia", "North Macedonia"), "CV" to listOf("Cape Verde", "Cabo Verde"),
        "SZ" to listOf("Swaziland", "Eswatini"), "VG" to listOf("BVI", "British Virgin Islands", "Tortola"), "KY" to listOf("Cayman", "Cayman Islands"),
        "MY" to listOf("Labuan", "Malaysia"), "PT" to listOf("Madeira", "Azores"), "NL" to listOf("The Netherlands", "Holland"),
        "CD" to listOf("DR Congo", "Democratic Republic of the Congo", "Congo, Democratic Republic of the"), "MM" to listOf("Burma", "Myanmar"),
        "FM" to listOf("Micronesia"), "BS" to listOf("Bahamas", "The Bahamas"), "GM" to listOf("Gambia", "The Gambia"),
    )

    private val US_STAATEN = listOf(
        "Alabama", "Alaska", "Arizona", "Arkansas", "California", "Colorado", "Connecticut", "Delaware", "Florida", "Hawaii", "Idaho",
        "Illinois", "Indiana", "Iowa", "Kansas", "Kentucky", "Louisiana", "Maine", "Maryland", "Massachusetts", "Michigan", "Minnesota",
        "Mississippi", "Missouri", "Montana", "Nebraska", "Nevada", "New Hampshire", "New Jersey", "New Mexico", "New York", "North Carolina",
        "North Dakota", "Ohio", "Oklahoma", "Oregon", "Pennsylvania", "Rhode Island", "South Carolina", "South Dakota", "Tennessee", "Texas",
        "Utah", "Vermont", "Virginia", "Washington", "West Virginia", "Wisconsin", "Wyoming", "District of Columbia", "Washington D.C.",
    )
    private val CA_PROVINZEN = listOf(
        "Ontario", "Quebec", "Québec", "British Columbia", "Alberta", "Manitoba", "Saskatchewan", "Nova Scotia", "New Brunswick",
        "Newfoundland and Labrador", "Prince Edward Island", "Yukon", "Northwest Territories", "Nunavut",
    )
    private val AU_STAATEN = listOf(
        "New South Wales", "Victoria", "Queensland", "Western Australia", "South Australia", "Tasmania", "Australian Capital Territory", "Northern Territory",
    )

    // ------------------------------------------------------------ Exhibit 21 (list of subsidiaries)

    @Serializable
    class Tochter(val name: String, val a2: String)

    private val SKRIPT = Regex("(?is)<(script|style)[^>]*>.*?</\\1>")
    private val ZEILE = Regex("(?is)<tr[^>]*>(.*?)</tr>")
    private val ZELLE = Regex("(?is)<t[dh][^>]*>(.*?)</t[dh]>")
    private val TAG = Regex("(?s)<[^>]*>")
    private val KOPF = Regex("(?i)^(?:name|names|subsidiar|jurisdiction|state or|country|place of|exhibit|list of|legal entity|entity|incorporat|organized|\\d+\\s*$|page\\s|\\*|percent|ownership|%)")

    private fun entitiesOf(s: String): String =
        s.replace("&nbsp;", " ").replace("&#160;", " ").replace("&#xa0;", " ").replace(" ", " ").replace("&amp;", "&")
            .replace("&#38;", "&").replace("&#8217;", "'").replace("&#8211;", "-").replace("&#8212;", "-").replace("&quot;", "\"")
            .replace("&lt;", "<").replace("&gt;", ">")

    private fun cellOf(html: String): String = entitiesOf(TAG.replace(html, " ")).replace(Regex("\\s+"), " ").trim()

    private fun isPlausibleName(s: String): Boolean = s.length in 3..160 && s.any { it.isLetter() } && !KOPF.containsMatchIn(s)

    // Reads the list of subsidiaries: per line name and jurisdiction, also as sections (country as
    // subheading) or as "Name (country)". Names occurring several times count once.
    fun subsidiaryList(dokument: String, a: Aufloeser): List<Tochter> {
        val roh = SKRIPT.replace(dokument, " ")
        val zeilen: List<List<String>> =
            if (Regex("(?i)<tr[\\s>]").containsMatchIn(roh)) {
                ZEILE.findAllSparingly(roh).map { r -> ZELLE.findAllSparingly(r.groupValues[1]).map { cellOf(it.groupValues[1]) }.filter { it.isNotEmpty() && it != "$" }.toList() }.toList()
            } else {
                val text = roh.replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), "\n")
                entitiesOf(TAG.replace(text, " ")).lines().map { l -> l.trim().split(Regex("\\s{2,}|\\t|\\.{3,}")).map { it.trim() }.filter { it.isNotEmpty() } }
            }
        val aus = ArrayList<Tochter>()
        var abschnitt: String? = null
        for (z in zeilen) {
            if (z.isEmpty()) continue
            val ordnung = (z.size - 1 downTo 1).firstOrNull { a.a2(z[it]) != null }
            if (ordnung != null) {
                val name = z.first()
                if (isPlausibleName(name) && a.a2(name) == null) aus += Tochter(name, a.a2(z[ordnung])!!)
                continue
            }
            if (z.size == 1) {
                val t = z[0]
                val land = a.a2(t)
                if (land != null && t.length < 45) { abschnitt = land; continue }
                // "Name (country)" or "Name - country"
                val m = Regex("^(.+?)\\s*(?:\\(([^()]+)\\)|\\s[-–—]\\s+([^-–—]+))\\s*$").find(t)
                val l2 = m?.let { a.a2(it.groupValues[2].ifEmpty { it.groupValues[3] }) }
                if (m != null && l2 != null && isPlausibleName(m.groupValues[1])) { aus += Tochter(m.groupValues[1].trim(), l2); continue }
                if (abschnitt != null && isPlausibleName(t)) aus += Tochter(t, abschnitt)
            } else if (abschnitt != null && isPlausibleName(z[0]) && z.drop(1).all { it.length < 12 }) {
                aus += Tochter(z[0], abschnitt)
            }
        }
        return aus.distinctBy { it.name.lowercase().replace(Regex("[^a-z0-9]"), "") + "|" + it.a2 }
    }

    // File of the list in the filing folder (index.json): form 10-K Exhibit 21, 20-F Exhibit 8
    fun exhibitListFile(indexJson: String, form: String): String? = runCatching {
        val namen = Json.parseToJsonElement(indexJson).jsonObject["directory"]?.jsonObject?.get("item")?.jsonArray.orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
            .filter { it.endsWith(".htm", true) || it.endsWith(".html", true) || it.endsWith(".txt", true) }
        val muster = if (form.startsWith("20-F")) Regex("(?i)ex(?:hibit)?[-_ ]?8(?:[-_.]?0?1)?(?!\\d)|exhibit[-_ ]?8") else Regex("(?i)ex(?:hibit)?[-_ ]?21(?!\\d{2})|exhibit[-_ ]?21")
        namen.firstOrNull { muster.containsMatchIn(it) && !Regex("(?i)ex[-_]?(?:23|31|32|101)").containsMatchIn(it) }
    }.getOrNull()

    // ------------------------------------------------------------ Item 2 (Properties)

    private const val ABSTAND = "(?:&#160;|&nbsp;|&#xa0;|\\s|<[^>]*>|[.:\\u2013\\u2014-])*"
    private val KOPF_ITEM2 = Regex("(?i)(?:>|^)\\s*item$ABSTAND" + "2$ABSTAND" + "properties")
    private val KOPF_ITEM3 = Regex("(?i)(?:>|^)\\s*item$ABSTAND" + "3$ABSTAND" + "legal$ABSTAND" + "proceedings")

    // Is the section Item 2 complete in the HTML read so far? True if after a real heading
    // "Item 2. Properties" (not in the table of contents) the heading "Item 3. Legal Proceedings" follows.
    fun itemTwoText(html: String): String? {
        val zwei = KOPF_ITEM2.findAllSparingly(html).map { it.range.first }.toList()
        val drei = KOPF_ITEM3.findAllSparingly(html).map { it.range.first }.toList()
        for (z in zwei.reversed()) {
            val d = drei.firstOrNull { it > z } ?: continue
            val text = cellOf(html.substring(z, d)).replace(Regex("(?i)^>?\\s*item\\s*2\\.?\\s*properties\\.?"), "").trim()
            if (text.length >= 120) return text.take(30_000)
        }
        return null
    }

    // ------------------------------------------------------------ GLEIF Level 2

    fun childrenUrl(lei: String, seite: Int) = "${Gleif.BASIS}/lei-records/$lei/ultimate-children?page%5Bsize%5D=200&page%5Bnumber%5D=$seite"

    class Kinder(val laender: Map<String, Int>, val gesamt: Int, val letzteSeite: Int)

    fun parseChildren(text: String): Kinder? = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val daten = o["data"] as? JsonArray ?: return null
        val je = HashMap<String, Int>()
        for (d in daten) {
            val e = d.jsonObject["attributes"]?.jsonObject?.get("entity")?.jsonObject ?: continue
            val land = e["legalAddress"]?.jsonObject?.get("country")?.jsonPrimitive?.contentOrNull?.uppercase()?.takeIf { it.length == 2 } ?: continue
            je[land] = (je[land] ?: 0) + 1
        }
        val p = o["meta"]?.jsonObject?.get("pagination")?.jsonObject
        Kinder(je, p?.get("total")?.jsonPrimitive?.intOrNull ?: daten.size, p?.get("lastPage")?.jsonPrimitive?.intOrNull ?: 1)
    }.getOrNull()

    // ------------------------------------------------------------ Merging

    @Serializable
    class Daten(
        val abgerufen: Long = 0L,
        // Country of domicile (alpha-2), empty if not stated
        val sitz: String = "",
        // Subsidiaries per country by source
        val ex21: Map<String, Int> = emptyMap(),
        val gleif: Map<String, Int> = emptyMap(),
        val wikidata: Map<String, Int> = emptyMap(),
        // Countries that Item 2 of the annual report names
        val item2: List<String> = emptyList(),
        // Report type and filing of the exhibit list, empty without a report
        val bericht: String = "",
        val berichtTag: String = "",
        // Actual number of subsidiaries according to GLEIF (may be higher than the pages read)
        val gleifGesamt: Int = 0,
    )

    // Subsidiaries per country: the highest value of the sources, so that the same companies do not count twice
    fun subsidiaryCounts(d: Daten): Map<String, Int> {
        val alle = HashSet<String>().apply { addAll(d.ex21.keys); addAll(d.gleif.keys); addAll(d.wikidata.keys) }
        return alle.associateWith { maxOf(d.ex21[it] ?: 0, d.gleif[it] ?: 0, d.wikidata[it] ?: 0) }.filterValues { it > 0 }
    }

    // Countries with a site: subsidiaries, headquarters and countries from Item 2
    // Item 2 counts only from two named countries on; a single one says nothing about the sites
    fun itemTwoEntries(d: Daten): List<String> = d.item2.takeIf { it.size >= 2 }.orEmpty()

    fun locationCountries(d: Daten): Set<String> = (subsidiaryCounts(d).keys + itemTwoEntries(d) + listOfNotNull(d.sitz.ifBlank { null })).toSet()

    fun emptyOne(d: Daten): Boolean = locationCountries(d).isEmpty()

    // Countries that the EU Council lists on 9 October 2026 as non-cooperative tax jurisdictions (Annex I of the list)
    const val STEUER_STAND = "2026-10-09"
    val STEUERLISTE: Set<String> = setOf("AS", "AI", "GU", "PW", "RU", "TC", "VI", "VU")

    // High risk here follows LandRisiko.hoch (governance in the bottom quarter, war with below-average
    // governance, travel advisory level 4 or at least three sanctions regimes). A pure score threshold also hit large
    // emerging economies (India, Brazil, Mexico, China, Israel) that only have medium governance.

    class Risiko(val tochterGesamt: Int, val tochterHoch: Int, val laenderHoch: List<String>, val tochterOhneWert: Int)

    // Share of subsidiaries in countries with high country risk. Countries without a value (null) do not count.
    fun riskOf(t: Map<String, Int>, hoch: (String) -> Boolean?): Risiko {
        var gesamt = 0; var hochN = 0; var ohne = 0
        val laender = ArrayList<String>()
        for ((a2, n) in t) {
            val h = hoch(a2)
            if (h == null) { ohne += n; continue }
            gesamt += n
            if (h) { hochN += n; laender += a2 }
        }
        return Risiko(gesamt, hochN, laender.sortedByDescending { t[it] ?: 0 }, ohne)
    }


    // One row per country for list and globe: subsidiaries, headquarters, site (Item 2), high risk, tax jurisdiction
    class Zeile(val a2: String, val name: String, val toechter: Int, val standort: Boolean, val sitz: Boolean, val hoch: Boolean, val steuer: Boolean)

    // Countries from Item 2 and the headquarters together
    fun ownLocationCountries(d: Daten): Set<String> = (itemTwoEntries(d) + listOfNotNull(d.sitz.ifBlank { null })).toSet()

    // First countries with subsidiaries (most first), then pure sites by name
    fun linesFor(d: Daten, name: (String) -> String, hoch: (String) -> Boolean?): List<Zeile> {
        val t = subsidiaryCounts(d)
        return locationCountries(d).map { a2 ->
            Zeile(a2, name(a2), t[a2] ?: 0, a2 in itemTwoEntries(d), a2 == d.sitz, hoch(a2) == true, a2 in STEUERLISTE)
        }.sortedWith(compareByDescending<Zeile> { it.toechter }.thenBy { it.name.lowercase() })
    }

    fun taxHavenSubsidiaries(t: Map<String, Int>): Int = t.filterKeys { it in STEUERLISTE }.values.sum()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun writeOut(d: Daten): String = json.encodeToString(Daten.serializer(), d)

    fun readFrom(text: String): Daten? = runCatching { json.decodeFromString(Daten.serializer(), text) }.getOrNull()
}
