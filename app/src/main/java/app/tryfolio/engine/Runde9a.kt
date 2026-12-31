package app.tryfolio.engine

import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

// Pure calculation of the corrections from round 9, part a (security page: derivatives and background, copy trading).
// Without UI, so that it is testable without network and device.
object Runde9a {

    // ------------------------------------------------------------ Numbers

    // Number with a real minus sign (U+2212); what rounds to zero is shown without a sign (not „-0,00“).
    fun numberWithMinus(v: Double, stellen: Int, loc: Locale): String {
        val f = 10.0.pow(stellen)
        val r = round(abs(v) * f) / f
        val text = String.format(loc, "%.${stellen}f", r)
        return if (v < 0 && r != 0.0) "−$text" else text
    }

    // Rankings by edge and hit rate only from this number of purchases (three to five purchases say nothing)
    const val MIN_KAEUFE_RANG = 10

    // ------------------------------------------------------------ Warrants, knock-outs, factor certificates

    // „Delta ab“ (delta from): the list shows delta rounded to two places, the threshold applies to exactly this display
    // (a warrant with 0,996 shows as „1,00“ and belongs to „Delta ab 1,00“). Practically worthless warrants stay out.
    fun isDeltaRelevant(delta: Double, ab: Double): Boolean {
        val a = abs(delta)
        return a >= 0.005 && round(a * 100.0) / 100.0 >= ab - 1e-9
    }

    // Columns by which the header of the derivatives list sorts.
    enum class Spalte { HAUPT, ZWEIT, SCHWELLE, PREIS }

    // Sorting by one of the extra columns (distance or expiry, strike or knock-out, price); equal items keep the
    // previous order.
    fun <T> sortRows(
        liste: List<Pair<T, Double>>, spalte: Spalte, aufsteigend: Boolean,
        zweit: (T) -> Double, schwelle: (T) -> Double, preis: (T) -> Double,
    ): List<Pair<T, Double>> {
        val s = when (spalte) {
            Spalte.HAUPT -> liste.sortedBy { it.second }
            Spalte.ZWEIT -> liste.sortedBy { zweit(it.first) }
            Spalte.SCHWELLE -> liste.sortedBy { schwelle(it.first) }
            Spalte.PREIS -> liste.sortedBy { preis(it.first) }
        }
        return if (aufsteigend) s else s.reversed()
    }

    // Maturity window: the end is never before the start. Whoever sets the start after the end or the end before the
    // start moves the other limit along (0 = no limit).
    fun dateRangeLimits(lo: Long, hi: Long, startGesetzt: Boolean, neu: Long): Pair<Long, Long> =
        if (startGesetzt) (if (hi > 0 && neu > hi) neu to neu else neu to hi)
        else (if (lo > 0 && neu < lo) neu to neu else lo to neu)

    // Plus of the factor bar: from „alle“ (all) it goes to the smallest factor of the list (a step to 1 would have no effect).
    fun nextFactor(aktuell: Int, kleinster: Int, groesster: Int): Int =
        if (aktuell < kleinster) kleinster else (aktuell + 1).coerceAtMost(groesster)

    // The calculation's gamma applies per euro of the underlying; the page shows price and strike in the trading currency.
    // fx = euros per unit of the trading currency.
    fun gammaPerUnderlying(gamma: Double, fx: Double): Double = if (fx > 0.0) gamma * fx else gamma

    // An open parenthesis at the end of a truncated name („Levoxyl (levothyroxine sodium“) is closed.
    fun closeParenthesis(s: String): String {
        val offen = s.count { it == '(' } - s.count { it == ')' }
        return if (offen > 0) s + ")".repeat(offen) else s
    }

    // ------------------------------------------------------------ Names

    private val RECHTSFORM_GROSS = setOf("AG", "SA", "NV", "SE", "LP", "LLC", "LLP", "PLC", "ADR", "ETF", "AB", "ASA", "BV", "KG", "GMBH", "OYJ")
    private val RECHTSFORM_ENDE = setOf("INC", "CORP", "CO", "LTD", "LLC", "PLC", "LP", "AG", "SA", "NV", "SE", "ADR")
    private val ROEMISCH = Regex("^[IVXivx]{2,5}$")

    // Legal forms and Roman numerals in names from the filings („Novartis Ag ADR“, „Reof Xxv, LLC“) in capitals.
    fun capitalizeLegalForm(name: String): String {
        val worte = name.split(' ')
        return worte.mapIndexed { i, w ->
            val kern = w.trimEnd(',', '.')
            val rest = w.substring(kern.length)
            val u = kern.uppercase()
            val roemisch = ROEMISCH.matches(kern) &&
                (i == worte.lastIndex || rest.isNotEmpty() || worte.getOrNull(i + 1)?.trimEnd(',', '.')?.uppercase() in RECHTSFORM_ENDE)
            if (u in RECHTSFORM_GROSS || (roemisch && i > 0)) u + rest else w
        }.joinToString(" ")
    }

    private val FIRMA_ZUSATZ = setOf(
        "corp", "corporation", "inc", "incorporated", "co", "company", "ltd", "limited", "plc", "llc", "lp", "holdings", "holding",
        "sa", "se", "ag", "nv", "the", "de", "new",
    )

    private fun companyCore(n: String): String =
        n.lowercase().replace(Regex("[^a-z0-9 ]"), " ").split(' ').filter { it.isNotBlank() && it !in FIRMA_ZUSATZ }.joinToString("")

    // The company itself is not listed among its major shareholders: the SEC list also contains filings that the company submitted as
    // filer about stakes in other companies („INTEL CORP“ on Intel's page).
    fun isOwnCompany(halter: String, firma: String): Boolean {
        val h = companyCore(halter)
        val f = companyCore(firma)
        if (h.isEmpty() || f.isEmpty()) return false
        return h == f || (minOf(h.length, f.length) >= 4 && (h.startsWith(f) || f.startsWith(h)))
    }

    private val SPITZNAMEN = mapOf(
        "william" to listOf("bill", "will", "billy"), "robert" to listOf("bob", "rob", "bobby"), "richard" to listOf("dick", "rick", "rich"),
        "james" to listOf("jim", "jimmy"), "michael" to listOf("mike"), "joseph" to listOf("joe"), "christopher" to listOf("chris"),
        "patrick" to listOf("pat"), "edward" to listOf("ed", "ted"), "charles" to listOf("chuck", "charlie"), "margaret" to listOf("maggie", "peggy"),
        "elizabeth" to listOf("liz", "beth", "betty"), "katherine" to listOf("kate", "kathy"), "kathleen" to listOf("kathy"),
        "steven" to listOf("steve"), "stephen" to listOf("steve"), "matthew" to listOf("matt"), "anthony" to listOf("tony"), "andrew" to listOf("andy"),
        "benjamin" to listOf("ben"), "nicholas" to listOf("nick"), "jonathan" to listOf("jon"), "timothy" to listOf("tim"), "gregory" to listOf("greg"),
        "kenneth" to listOf("ken"), "donald" to listOf("don"), "ronald" to listOf("ron"), "lawrence" to listOf("larry"), "raymond" to listOf("ray"),
        "theodore" to listOf("ted"), "frederick" to listOf("fred"), "alexander" to listOf("alex"), "samuel" to listOf("sam"),
        "jacqueline" to listOf("jackie"), "deborah" to listOf("debbie"), "susan" to listOf("sue"), "cynthia" to listOf("cindy"),
        "thomas" to listOf("tom", "tommy"), "daniel" to listOf("dan", "danny"), "rafael" to listOf("ted"), "john" to listOf("jack", "johnny"),
    )

    // Known nicknames of individual persons whose official first name differs (last name, first name).
    private val RUFNAMEN = mapOf(
        ("cruz" to "rafael") to "ted", ("tuberville" to "thomas") to "tommy", ("sullivan" to "daniel") to "dan", ("ricketts" to "john") to "pete",
    )

    // Search by name: part of the official name or of the common nickname („Ted Cruz“ finds „Rafael Cruz“).
    fun isSeriesNameMatch(name: String, suche: String): Boolean {
        val q = suche.trim().lowercase()
        if (q.isEmpty()) return true
        val n = name.lowercase().replace(Regex("\\s+"), " ").trim()
        if (n.contains(q)) return true
        val worte = n.split(' ')
        if (worte.size < 2) return false
        val vor = worte.first()
        val nach = worte.last()
        val alias = listOfNotNull(RUFNAMEN[nach to vor]) + SPITZNAMEN[vor].orEmpty()
        return alias.any { a -> q == a || (a + " " + worte.drop(1).joinToString(" ")).contains(q) }
    }

    // Hit list of the name search: hits in the state or district first („CA“ shows the Californians before McCaul), otherwise
    // the previous order.
    fun <T> placeMatchesFirst(treffer: List<T>, suche: String, ort: (T) -> String): List<T> {
        val q = suche.trim()
        if (q.isEmpty()) return treffer
        return treffer.sortedByDescending { ort(it).startsWith(q, ignoreCase = true) }
    }

    // A person with two spellings in the key (upper and lower case) is one person.
    fun keyOfPerson(k: String): String = k.lowercase().replace(Regex("\\s+"), " ").trim()

    // Name in the usual spelling: entirely in capitals becomes initial capitals.
    fun nameCasing(name: String): String =
        if (name.any { it.isLowerCase() } || name.none { it.isLetter() }) name
        else name.split(' ').joinToString(" ") { w -> w.lowercase().split('-').joinToString("-") { it.replaceFirstChar { c -> c.titlecase() } } }

    // Choice between two spellings of the same person: the one with lowercase letters.
    fun betterName(a: String, b: String): String = if (a.any { it.isLowerCase() } || b.none { it.isLowerCase() }) a else b

    // Committee names of Congress in German (only the main committees; everything else stays in the original).
    private val AUSSCHUESSE = mapOf(
        "agriculture" to "Landwirtschaft", "agriculture, nutrition, and forestry" to "Landwirtschaft, Ernährung und Forsten",
        "appropriations" to "Mittelbewilligung", "armed services" to "Streitkräfte", "banking, housing, and urban affairs" to "Banken, Wohnungswesen und Stadtentwicklung",
        "budget" to "Haushalt", "commerce, science, and transportation" to "Handel, Wissenschaft und Verkehr",
        "education and workforce" to "Bildung und Arbeitswelt", "energy and commerce" to "Energie und Handel",
        "energy and natural resources" to "Energie und natürliche Ressourcen", "environment and public works" to "Umwelt und öffentliche Arbeiten",
        "ethics" to "Ethik", "finance" to "Finanzen", "financial services" to "Finanzdienstleistungen", "foreign affairs" to "Auswärtige Angelegenheiten",
        "foreign relations" to "Auswärtige Beziehungen", "health, education, labor, and pensions" to "Gesundheit, Bildung, Arbeit und Renten",
        "homeland security" to "Heimatschutz", "homeland security and governmental affairs" to "Heimatschutz und Regierungsangelegenheiten",
        "house administration" to "Verwaltung des Repräsentantenhauses", "indian affairs" to "Angelegenheiten der Indigenen", "intelligence" to "Geheimdienste",
        "judiciary" to "Justiz", "natural resources" to "Natürliche Ressourcen", "oversight and accountability" to "Aufsicht und Rechenschaft",
        "oversight and government reform" to "Aufsicht und Regierungsreform", "rules" to "Geschäftsordnung", "rules and administration" to "Geschäftsordnung und Verwaltung",
        "science, space, and technology" to "Wissenschaft, Raumfahrt und Technologie", "small business" to "Kleinunternehmen",
        "small business and entrepreneurship" to "Kleinunternehmen und Unternehmertum", "transportation and infrastructure" to "Verkehr und Infrastruktur",
        "veterans' affairs" to "Veteranenangelegenheiten", "ways and means" to "Steuern und Finanzen (Ways and Means)", "aging" to "Alterung",
        "special committee on aging" to "Alterung", "joint economic committee" to "Gemeinsamer Wirtschaftsausschuss",
    )

    private val AUSSCHUSS_VORSATZ = Regex("^(united states )?(senate |house )?(select |special |joint )?committee on (the )?", RegexOption.IGNORE_CASE)

    fun committeeName(name: String, deutsch: Boolean): String {
        if (!deutsch) return name
        val kern = name.trim().replace(AUSSCHUSS_VORSATZ, "").lowercase()
        return AUSSCHUESSE[kern] ?: AUSSCHUESSE[name.trim().lowercase()] ?: name
    }

    // Bodies that are not committees (caucus, commission, group): the heading then says „Ausschüsse und Gremien“ (committees and bodies).
    fun hasOnlyCommittees(namen: List<String>): Boolean =
        namen.none { n -> Regex("caucus|commission|conference|group|task force", RegexOption.IGNORE_CASE).containsMatchIn(n) }

    // Abbreviations of the news services in the filings of British companies, as far as reliably known; otherwise the abbreviation stays.
    fun reportingService(kuerzel: String): String = when (kuerzel.trim().uppercase()) {
        "RNS" -> "Regulatory News Service"
        "PRN" -> "PR Newswire"
        else -> kuerzel
    }

    private val GESELLSCHAFT = Regex(
        "\\b(AG|GmbH|B\\.?V\\.?|N\\.?V\\.?|S\\.?A\\.?|SE|Inc\\.?|Corp\\.?|Corporation|LLC|L\\.?P\\.?|Ltd\\.?|plc|Holdings?|Trust|Fund|Partners|Company|Co\\.?|Group)(\\b|$)",
        RegexOption.IGNORE_CASE,
    )

    fun isCorporateEntity(name: String): Boolean = GESELLSCHAFT.containsMatchIn(name)

    // Filings of companies that hold the same shares through a chain of holdings are not added up per share:
    // all persons count, of the companies only those with the largest value.
    fun <T> cleanedChain(liste: List<T>, symbol: (T) -> String, name: (T) -> String, wert: (T) -> Double): List<T> =
        liste.groupBy(symbol).flatMap { (_, l) ->
            val (ges, pers) = l.partition { isCorporateEntity(name(it)) }
            pers + listOfNotNull(ges.maxByOrNull(wert))
        }

    // ------------------------------------------------------------ Footnotes and links

    // Footnote from hint and note: if the hint has bullet points, the sentences of the note become points of their own.
    fun footerText(hinweis: String, notiz: String): String {
        if (notiz.isBlank()) return hinweis
        if (!hinweis.contains('•')) return "$hinweis $notiz"
        val punkte = notiz.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n") { "• $it" }
        return hinweis + "\n" + punkte
    }

    // Join addresses with a space after „www.“ („https://www. youtube.com/...“).
    fun repairedLinks(text: String): String = text.replace(Regex("(https?://www\\.)\\s+"), "$1")

    // ------------------------------------------------------------ Studies

    // Ongoing studies by highest phase (1 to 4, 0 = no phase); phases without a study are missing. The sum is the total number.
    fun phaseDistribution(phasen: List<Int>): List<Pair<Int, Int>> =
        listOf(1, 2, 3, 4, 0).map { p -> p to phasen.count { it == p } }.filter { it.second > 0 }

    // ------------------------------------------------------------ Corporate group

    // The current CEO from the SEC filings applies: other persons lose the role CEO (Wikidata also names former ones).
    // Is the title that of the group chief himself and not that of a subsidiary, a division or an interim role
    // ("CEO, Intel Products", "Interim Co-CEO")? (Round 13, 2019)
    private val TEIL_CEO = Regex("interim|\\bco-|co chief|division|products|\\bgroup\\b|business|\\bunit\\b|foundry|segment|region|america|international", RegexOption.IGNORE_CASE)
    fun isPureCeo(titel: String): Boolean = Regex("chief executive|\\bceo\\b", RegexOption.IGNORE_CASE).containsMatchIn(titel) && !TEIL_CEO.containsMatchIn(titel)

    // The chief from the filings: among the persons with the role CEO first one with a pure CEO title, the latest first.
    fun secChief(sec: List<Konzern.Person>): Konzern.Person? {
        val ceos = sec.filter { Konzern.Rolle.CEO in it.rollen }
        return ceos.firstOrNull { isPureCeo(it.titel) } ?: ceos.firstOrNull()
    }

    // If the SEC has a chief with a pure title, the other persons of the filings lose the role CEO (division heads,
    // interim chiefs, former CEOs with an old filing).
    fun cleanedSecCeo(sec: List<Konzern.Person>): List<Konzern.Person> {
        val chef = secChief(sec) ?: return sec
        if (!isPureCeo(chef.titel)) return sec
        return sec.map { p ->
            if (p !== chef && Konzern.Rolle.CEO in p.rollen) {
                val rest = (p.rollen - Konzern.Rolle.CEO).ifEmpty { listOf(Konzern.Rolle.OFFICER) }
                Konzern.Person(p.name, p.qid, rest, p.titel, p.seit)
            } else p
        }
    }

    // Only a chief with a pure title decides about the CEO role of the Wikidata persons; a division or interim chief
    // of the filings (Intel: "CEO, Intel Products") does not take the role away from the group chief.
    fun reconcileCeo(wikidata: List<Konzern.Person>, sec: List<Konzern.Person>): List<Konzern.Person> {
        val chef = secChief(sec)?.takeIf { it.titel.isBlank() || isPureCeo(it.titel) } ?: return wikidata
        return wikidata.mapNotNull { p ->
            if (Konzern.Rolle.CEO in p.rollen && !Konzern.isSamePerson(p.name, chef.name)) {
                val rest = p.rollen - Konzern.Rolle.CEO
                if (rest.isEmpty()) null else Konzern.Person(p.name, p.qid, rest, p.titel, p.seit)
            } else p
        }
    }

    // If the SEC has reported at least six current directors, Wikidata persons only keep the role member of the board
    // if they also appear there (Wikidata also lists former ones without an end date). Other roles stay.
    fun reconcileBoard(wikidata: List<Konzern.Person>, sec: List<Konzern.Person>): List<Konzern.Person> {
        val direktoren = sec.filter { Konzern.Rolle.MITGLIED in it.rollen }
        if (direktoren.size < 6) return wikidata
        return wikidata.mapNotNull { p ->
            if (Konzern.Rolle.MITGLIED in p.rollen && direktoren.none { Konzern.isSamePerson(it.name, p.name) }) {
                val rest = p.rollen - Konzern.Rolle.MITGLIED
                if (rest.isEmpty()) null else Konzern.Person(p.name, p.qid, rest, p.titel, p.seit)
            } else p
        }
    }

    // ausgeschieden: persons who have left the management (KonzernQuellen.ausgeschiedene); they drop out of the Wikidata list.
    fun reconcileLeadership(wikidata: List<Konzern.Person>, sec: List<Konzern.Person>, ausgeschieden: List<String> = emptyList()): List<Konzern.Person> =
        reconcileBoard(reconcileCeo(wikidata.filter { p -> ausgeschieden.none { Konzern.isSamePerson(it, p.name) } }, sec), sec)

    // Exactly one CEO: if several persons have the role, the one with a pure title from the filings (otherwise the
    // one without a title from Wikidata with the latest start of office) keeps the role, the others lose it. If all have only partial titles
    // (co-CEOs, interim), everything stays as it is.
    fun exactlyOneCeo(leitung: List<Konzern.Person>): List<Konzern.Person> {
        val ceos = leitung.filter { Konzern.Rolle.CEO in it.rollen }
        if (ceos.size < 2) return leitung
        val echte = ceos.filter { it.titel.isBlank() || isPureCeo(it.titel) }
        if (echte.isEmpty()) return leitung
        val bester = echte.sortedWith(compareByDescending<Konzern.Person> { it.titel.isNotBlank() }.thenByDescending { it.seit }).first()
        return leitung.mapNotNull { p ->
            if (p === bester || Konzern.Rolle.CEO !in p.rollen) p
            else {
                val rest = p.rollen - Konzern.Rolle.CEO
                when {
                    rest.isNotEmpty() -> Konzern.Person(p.name, p.qid, rest, p.titel, p.seit)
                    p.titel.isNotBlank() -> Konzern.Person(p.name, p.qid, listOf(Konzern.Rolle.OFFICER), p.titel, p.seit)
                    else -> null
                }
            }
        }
    }

    // Office at the central bank: no party affiliation applies there.
    fun isNonPartisanOffice(amt: String): Boolean = Regex("federal reserve|federal open market", RegexOption.IGNORE_CASE).containsMatchIn(amt)

    // Name of an SEC filer („Siebel Thomas M“) as „Thomas M Siebel“; companies stay as they are.
    fun displayPerson(p: String): String =
        if (app.tryfolio.market.Nahestehend.isWarHeadline(p)) app.tryfolio.market.Nahestehend.displayOf(p)
        else if (p.isBlank() || isCorporateEntity(p) || p.trim().split(Regex("\\s+")).size > 4) p else Konzern.normalizeSecName(p)

    // ------------------------------------------------------------ Filing counts

    // Filings of a person in the last twelve months (days of the filings in ms).
    fun filingsLast12Months(tage: List<Long>, jetzt: Long): Int = tage.count { it >= jetzt - 365L * 86_400_000L }
}
