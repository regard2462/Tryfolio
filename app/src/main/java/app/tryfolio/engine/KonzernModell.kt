package app.tryfolio.engine

import app.tryfolio.i18n.KonzernTexte
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Group and management (0.80): corporate bodies by legal form and seat, management persons, subsidiaries without duplicates, segments.
// Pure calculation layer without network and UI. The sources are read in market/KonzernQuellen.kt, the fetch is in
// KonzernLader.kt, the display in ui/KonzernKarte.kt.
object Konzern {

    // ------------------------------------------------------------ Legal form

    enum class Modell { ZWEISTUFIG, EINSTUFIG }

    // ueblich false: both forms occur in this country, the one shown is the more frequent one
    class Organe(val modell: Modell, val ueblich: Boolean)

    // Two-tier (supervisory board and management board): mandatory for stock corporations in DE, AT and PL
    private val ZWEISTUFIG_FEST = setOf("DE", "AT", "PL")

    // Both possible, two-tier more frequent
    private val ZWEISTUFIG_TEILS = setOf("NL", "CZ", "SK", "HU")

    // Both possible, one-tier more frequent (FR chooses per company, without a seat the legal form is not known)
    private val EINSTUFIG_TEILS = setOf("FR")

    // Country of the seat as alpha-2; without a value one-tier with "meist" applies
    fun companyBodies(land: String?): Organe {
        val l = land?.trim()?.uppercase().orEmpty()
        return when {
            l in ZWEISTUFIG_FEST -> Organe(Modell.ZWEISTUFIG, true)
            l in ZWEISTUFIG_TEILS -> Organe(Modell.ZWEISTUFIG, false)
            l.isEmpty() || l in EINSTUFIG_TEILS -> Organe(Modell.EINSTUFIG, false)
            else -> Organe(Modell.EINSTUFIG, true)
        }
    }

    // ------------------------------------------------------------ Persons

    object Rolle {
        const val CEO = "CEO"
        const val CFO = "CFO"
        const val VORSITZ = "VORSITZ"
        const val MITGLIED = "MITGLIED"
        // Director or managing director (Wikidata P1037)
        const val LEITUNG = "LEITUNG"
        // Further member of the leadership with a title (SEC Form 4)
        const val OFFICER = "OFFICER"
    }

    // seit: year of taking office, empty if unknown. titel: SEC job title for role OFFICER.
    @Serializable
    class Person(val name: String, val qid: String = "", val rollen: List<String> = emptyList(), val titel: String = "", val seit: String = "")

    private val NAMENSZUSATZ = setOf("jr", "sr", "ii", "iii", "iv", "md", "phd")

    private fun wordList(name: String): List<String> =
        name.lowercase().replace(".", " ").split(' ', ',', '-').map { w -> w.filter { it.isLetter() } }.filter { it.isNotEmpty() }

    // Same person: same last name and one first name that begins with the other ("Tim" and "Timothy"). Single
    // letters (middle names) and name suffixes do not count.
    fun isSamePerson(a: String, b: String): Boolean {
        // "Last name, first name" into the usual order
        fun coreOf(n: String) = wordList(n.split(",", limit = 2).let { if (it.size == 2) it[1] + " " + it[0] else n })
            .filter { it.length > 1 && it !in NAMENSZUSATZ }
        val x = coreOf(a)
        val y = coreOf(b)
        if (x.size < 2 || y.size < 2) return x.isNotEmpty() && x == y
        if (x.last() != y.last()) return false
        val v = x.first()
        val w = y.first()
        return v == w || (minOf(v.length, w.length) >= 3 && (v.startsWith(w) || w.startsWith(v)))
    }

    // SEC filings write "last name first name middle name"; the display needs "first name middle name last name"
    fun normalizeSecName(roh: String): String {
        val t = roh.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (t.size < 2) return roh.trim()
        val zusatz = t.last().lowercase().trimEnd('.') in NAMENSZUSATZ
        val basis = if (zusatz) t.dropLast(1) else t
        if (basis.size < 2) return t.joinToString(" ")
        return (basis.drop(1) + basis.first() + (if (zusatz) listOf(t.last()) else emptyList())).joinToString(" ")
    }

    // Persons from several sources: identical persons become one, the roles are combined, the ID stays.
    fun mergePeople(vararg quellen: List<Person>): List<Person> {
        val aus = ArrayList<Person>()
        for (liste in quellen) for (p in liste) {
            val i = aus.indexOfFirst { isSamePerson(it.name, p.name) }
            if (i < 0) { aus += p; continue }
            val alt = aus[i]
            aus[i] = Person(
                alt.name, alt.qid.ifBlank { p.qid }, (alt.rollen + p.rollen).distinct(),
                // The year belongs to the role of the first source: if the second newly brings the role CEO (board member since
                // 2022, CEO since 2025), the year stays empty rather than wrong
                alt.titel.ifBlank { p.titel }, if (Rolle.CEO in p.rollen && Rolle.CEO !in alt.rollen) "" else alt.seit.ifBlank { p.seit },
            )
        }
        return aus
    }

    // Roles from the job title of a filing (Form 4); multiple roles possible ("Chairman and CEO"). direktor: the
    // filing lists the person as Director (role A in SecInsider).
    fun rolesFromTitle(titel: String, direktor: Boolean): List<String> {
        val t = titel.lowercase()
        val r = ArrayList<String>()
        if (Regex("chief executive|\\bceo\\b|principal executive").containsMatchIn(t)) r += Rolle.CEO
        if (Regex("chief financial|\\bcfo\\b|principal financial").containsMatchIn(t)) r += Rolle.CFO
        if (Regex("\\bchair(man|woman|person)?\\b").containsMatchIn(t) && !Regex("vice[ -]chair").containsMatchIn(t)) r += Rolle.VORSITZ
        if (direktor) r += Rolle.MITGLIED
        if (r.isEmpty() && titel.isNotBlank()) r += Rolle.OFFICER
        return r.distinct()
    }

    enum class OrgArt { HAUPTVERSAMMLUNG, AUFSICHTSRAT, VORSTAND, BOARD, OFFICERS }

    class Organ(val art: OrgArt, val personen: List<Person>)

    private val FUEHRUNG = setOf(Rolle.CEO, Rolle.CFO, Rolle.OFFICER, Rolle.LEITUNG)

    private fun rankOf(p: Person, reihenfolge: List<String>): Int = reihenfolge.indexOfFirst { it in p.rollen }.let { if (it < 0) reihenfolge.size else it }

    // Corporate bodies from top to bottom with their persons. Two-tier: supervisory board (chair first, without leadership persons) and
    // management board (CEO, CFO, others). One-tier: board (chair first) and executive officers (CEO, CFO, others). The
    // general meeting has no persons.
    fun companyBodies(leitung: List<Person>, modell: Modell): List<Organ> {
        val fuehrung = leitung.filter { p -> p.rollen.any { it in FUEHRUNG } }
            .sortedBy { rankOf(it, listOf(Rolle.CEO, Rolle.CFO, Rolle.OFFICER, Rolle.LEITUNG)) }
        return if (modell == Modell.ZWEISTUFIG) {
            val aufsicht = leitung.filter { p -> p.rollen.any { it == Rolle.VORSITZ || it == Rolle.MITGLIED } && p.rollen.none { it in FUEHRUNG } }
                .sortedBy { rankOf(it, listOf(Rolle.VORSITZ, Rolle.MITGLIED)) }
            listOf(Organ(OrgArt.HAUPTVERSAMMLUNG, emptyList()), Organ(OrgArt.AUFSICHTSRAT, aufsicht), Organ(OrgArt.VORSTAND, fuehrung))
        } else {
            val board = leitung.filter { p -> p.rollen.any { it == Rolle.VORSITZ || it == Rolle.MITGLIED } }
                .sortedBy { rankOf(it, listOf(Rolle.VORSITZ, Rolle.MITGLIED)) }
            listOf(Organ(OrgArt.HAUPTVERSAMMLUNG, emptyList()), Organ(OrgArt.BOARD, board), Organ(OrgArt.OFFICERS, fuehrung))
        }
    }

    // Who runs the business: CEO, else the first person of the leadership; null without information
    fun ceo(leitung: List<Person>): Person? = leitung.firstOrNull { Rolle.CEO in it.rollen }

    // ------------------------------------------------------------ Subsidiaries

    // a2: country of the jurisdiction (alpha-2), empty if unknown. anteil in percent, null if unknown. kuerzel: security symbol of the
    // listed subsidiary, empty without one.
    @Serializable
    class Tochter(
        val name: String, val a2: String = "", val anteil: Double? = null, val kuerzel: String = "", val lei: String = "", val qid: String = "",
    )

    private val RECHTSFORMEN = setOf(
        "inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "llc", "llp", "lp", "plc", "gmbh", "ag", "se", "sa", "sas",
        "sarl", "srl", "spa", "bv", "nv", "oy", "ab", "as", "asa", "kk", "pte", "pty", "uab", "sl", "sro", "kft", "ooo", "ulc", "holding", "holdings",
    )

    // Comparison key of a name: lowercase, dots removed ("S.R.L." becomes "srl"), punctuation as separator, legal form at
    // the end removed. Empty if nothing distinguishing remains.
    fun keyOf(name: String): String {
        val w = name.lowercase().replace("&", " and ").replace(".", "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().split(' ').filter { it.isNotEmpty() }.toMutableList()
        if (w.size > 1 && w.first() == "the") w.removeAt(0)
        while (w.size > 1 && w.last() in RECHTSFORMEN) w.removeAt(w.size - 1)
        return w.joinToString(" ")
    }

    private fun isSameFirm(a: String, b: String): Boolean {
        val x = keyOf(a)
        return x.isNotEmpty() && x == keyOf(b)
    }

    // Subsidiaries from several sources (in the order of their reliability): same name (by key or by
    // Netz.fullCompanyName) and same or unknown country is the same company. Name and first value stay, gaps are filled by the
    // next source. The company itself and its parent do not count. hoechstens: upper limit of the list.
    fun mergeSubsidiaries(quellen: List<List<Tochter>>, firma: String, mutter: String, hoechstens: Int = 2000): List<Tochter> {
        val aus = ArrayList<Tochter>()
        val nachSchluessel = HashMap<String, MutableList<Int>>()
        val nachVoll = HashMap<String, MutableList<Int>>()
        for (liste in quellen) for (t in liste) {
            if (t.name.isBlank() || isSameFirm(t.name, firma) || (mutter.isNotBlank() && isSameFirm(t.name, mutter))) continue
            val k = keyOf(t.name).ifEmpty { t.name.lowercase() }
            val v = Netz.fullCompanyName(t.name)
            val kandidaten = (nachSchluessel[k].orEmpty() + (if (v.isNotEmpty()) nachVoll[v].orEmpty() else emptyList())).distinct()
            val i = kandidaten.firstOrNull { c -> aus[c].a2.isBlank() || t.a2.isBlank() || aus[c].a2 == t.a2 }
            if (i == null) {
                if (aus.size >= hoechstens) continue
                aus += t
                nachSchluessel.getOrPut(k) { ArrayList() } += aus.size - 1
                if (v.isNotEmpty()) nachVoll.getOrPut(v) { ArrayList() } += aus.size - 1
                continue
            }
            val alt = aus[i]
            aus[i] = Tochter(
                alt.name, alt.a2.ifBlank { t.a2 }, alt.anteil ?: t.anteil, alt.kuerzel.ifBlank { t.kuerzel }, alt.lei.ifBlank { t.lei }, alt.qid.ifBlank { t.qid },
            )
        }
        return aus
    }

    // Subsidiaries per country, the largest first (then by code); subsidiaries without a country are the last group with an empty code
    class Gruppe(val a2: String, val toechter: List<Tochter>)

    fun subsidiariesByCountry(toechter: List<Tochter>): List<Gruppe> {
        val je = toechter.groupBy { it.a2.uppercase() }
        return je.entries.map { (a2, l) -> Gruppe(a2, l.sortedBy { it.name.lowercase() }) }
            .sortedWith(compareBy<Gruppe> { it.a2.isEmpty() }.thenByDescending { it.toechter.size }.thenBy { it.a2 })
    }

    fun countriesOf(toechter: List<Tochter>): Int = toechter.map { it.a2.uppercase() }.filter { it.isNotEmpty() }.distinct().size

    // ------------------------------------------------------------ Segments

    // anteil: fraction of revenue (0 to 1)
    class Segment(val name: String, val anteil: Double)

    // Segments from the annual report (name and share of the segment total): only items with a share, the largest first
    fun topSegments(posten: List<Pair<String, Double>>, hoechstens: Int = 8): List<Segment> =
        posten.filter { it.first.isNotBlank() && it.second > 0.0 }.sortedByDescending { it.second }.take(hoechstens)
            .map { Segment(it.first.trim(), it.second.coerceAtMost(1.0)) }

    // ------------------------------------------------------------ Result

    // quellen: sources whose information is in the data (GLEIF, WIKIDATA, SEC); geprueft: all queried sources
    @Serializable
    class Daten(
        val abgerufen: Long = 0L,
        // Country of the seat (alpha-2), empty if unknown
        val land: String = "",
        val mutter: String = "",
        val leitung: List<Person> = emptyList(),
        val toechter: List<Tochter> = emptyList(),
        val quellen: List<String> = emptyList(),
        val geprueft: List<String> = emptyList(),
    ) {
        val leer: Boolean get() = leitung.isEmpty() && toechter.isEmpty() && mutter.isBlank()
    }

    // Core line collapsed, parts in the language: legal form, subsidiaries with countries, CEO
    fun coreOf(d: Daten, deutsch: Boolean): List<String> {
        val o = companyBodies(d.land)
        val teile = ArrayList<String>()
        val form = (if (o.modell == Modell.ZWEISTUFIG) "zwei" else "ein") + (if (o.ueblich) "" else "Meist")
        teile += KonzernTexte.text(deutsch, "kern.$form")
        if (d.toechter.isNotEmpty()) {
            val n = d.toechter.size.toString()
            val l = countriesOf(d.toechter)
            teile += when {
                d.toechter.size == 1 -> KonzernTexte.text(deutsch, "kern.toechter1")
                l == 0 -> KonzernTexte.text(deutsch, "kern.toechterOhneLand", listOf(n))
                l == 1 -> KonzernTexte.text(deutsch, "kern.toechterLand1", listOf(n))
                else -> KonzernTexte.text(deutsch, "kern.toechterLaender", listOf(n, l.toString()))
            }
        }
        val chef = ceo(d.leitung)
        val vorsitz = d.leitung.firstOrNull { Rolle.VORSITZ in it.rollen }
        if (chef != null) teile += KonzernTexte.text(deutsch, "kern.ceo", listOf(chef.name))
        else if (vorsitz != null) teile += KonzernTexte.text(deutsch, "kern.vorsitz", listOf(vorsitz.name))
        return teile
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    fun writeOut(d: Daten): String = json.encodeToString(Daten.serializer(), d)

    fun readFrom(text: String): Daten? = runCatching { json.decodeFromString(Daten.serializer(), text) }.getOrNull()
}
