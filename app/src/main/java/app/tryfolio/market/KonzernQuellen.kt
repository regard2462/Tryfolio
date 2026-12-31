package app.tryfolio.market

import app.tryfolio.engine.Konzern
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Group and management: pure readers of the sources. GLEIF (direct subsidiaries, CC0), Wikidata (management P169, P488, P3320, P1037 and
// subsidiaries P355, CC0) and the SEC filings (Form 4) for the management of US stocks. The fetches are in KonzernLader.kt.
object KonzernQuellen {

    // ------------------------------------------------------------ GLEIF: direct subsidiaries

    const val GLEIF_SEITE = 200

    // At most this many pages per fetch (200 records per page)
    const val GLEIF_SEITEN = 8

    fun childrenUrl(lei: String, seite: Int) = "${Gleif.BASIS}/lei-records/$lei/direct-children?page%5Bsize%5D=$GLEIF_SEITE&page%5Bnumber%5D=$seite"

    class Kind(val lei: String, val name: String, val a2: String)

    class Kinder(val liste: List<Kind>, val gesamt: Int, val letzteSeite: Int)

    private val json = Json { ignoreUnknownKeys = true }

    // A page of the list direct-children: identifier, readable name, country of jurisdiction. Only active legal entities. firma: name
    // of the company whose spelling the name adopts ("RWE Investco" instead of "Rwe Investco").
    fun parseChildren(text: String, firma: String): Kinder? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val daten = o["data"] as? JsonArray ?: return null
        val liste = daten.mapNotNull { d ->
            val a = (d as? JsonObject)?.get("attributes")?.jsonObject ?: return@mapNotNull null
            val lei = a["lei"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val e = a["entity"]?.jsonObject ?: return@mapNotNull null
            val status = e["status"]?.jsonPrimitive?.contentOrNull
            if (status != null && status != "ACTIVE") return@mapNotNull null
            val roh = Gleif.displayNameOf(e) ?: return@mapNotNull null
            val land = e["legalAddress"]?.jsonObject?.get("country")?.jsonPrimitive?.contentOrNull?.uppercase()?.takeIf { it.length == 2 }.orEmpty()
            Kind(lei, NetzAuto.cleanGleifName(roh, firma), land)
        }
        val p = o["meta"]?.jsonObject?.get("pagination")?.jsonObject
        Kinder(liste, p?.get("total")?.jsonPrimitive?.intOrNull ?: daten.size, p?.get("lastPage")?.jsonPrimitive?.intOrNull ?: 1)
    }.getOrNull()

    fun childCompanies(k: Kinder): List<Konzern.Tochter> = k.liste.map { Konzern.Tochter(it.name, it.a2, lei = it.lei) }

    // ------------------------------------------------------------ Wikidata

    class WdPerson(val id: String, val rolle: String, val seit: String)

    class WdTochter(val id: String, val anteil: Double?, val ticker: String?)

    private const val MAX_MITGLIEDER = 15
    private const val MAX_TOECHTER_WD = 80

    // Current office holders from the statements of a company: CEO (P169), chair (P488), board members (P3320), director (P1037).
    // Statements with an end time no longer apply. seit is the start year, empty if not stated.
    fun parseLeaders(claims: JsonObject?): List<WdPerson> {
        fun lies(prop: String, rolle: String): List<WdPerson> =
            app.tryfolio.market.FirmaGeschichte.statementsOf(claims, prop).filter { it.ende == null && it.id != null }
                .distinctBy { it.id }.map { WdPerson(it.id!!, rolle, it.start?.take(4).orEmpty()) }
        return lies("P169", Konzern.Rolle.CEO) + lies("P488", Konzern.Rolle.VORSITZ) +
            lies("P3320", Konzern.Rolle.MITGLIED).take(MAX_MITGLIEDER) + lies("P1037", Konzern.Rolle.LEITUNG)
    }

    // Persons with names: same identifier with several roles becomes one person. namen: labels (identifier to name).
    fun personsOf(liste: List<WdPerson>, namen: Map<String, String>): List<Konzern.Person> =
        liste.groupBy { it.id }.mapNotNull { (id, l) ->
            val name = namen[id]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            // The year belongs to the role shown in the box: chair before CEO before management before member. Otherwise the
            // chair would carry the year of a CEO office that the check against the SEC later removes.
            val reihe = listOf(Konzern.Rolle.VORSITZ, Konzern.Rolle.CEO, Konzern.Rolle.LEITUNG, Konzern.Rolle.MITGLIED)
            val seit = l.minByOrNull { reihe.indexOf(it.rolle).let { i -> if (i < 0) reihe.size else i } }?.seit.orEmpty()
            Konzern.Person(name, id, l.map { it.rolle }.distinct(), seit = seit)
        }

    // Current subsidiaries (P355) with share (P1107, fraction, here in percent) and ticker (P249 on the statement)
    fun parseSubsidiaries(claims: JsonObject?): List<WdTochter> =
        app.tryfolio.market.FirmaGeschichte.statementsOf(claims, "P355").filter { it.ende == null && it.id != null }.distinctBy { it.id }
            .take(MAX_TOECHTER_WD).map { a -> WdTochter(a.id!!, a.anteil?.takeIf { it > 0.0 && it <= 1.0 }?.let { it * 100.0 }, a.ticker?.takeIf { it.isNotBlank() }) }

    fun subsidiaryCounts(liste: List<WdTochter>, namen: Map<String, String>, land: Map<String, String>): List<Konzern.Tochter> =
        liste.mapNotNull { t ->
            val name = namen[t.id]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Konzern.Tochter(name, land[t.id].orEmpty(), t.anteil, t.ticker.orEmpty(), qid = t.id)
        }

    // ------------------------------------------------------------ SEC: management from the filings (Form 4)

    // Management and board of a US stock from its insider filings: name and title of the latest filing per person.
    // Nasdaq rows carry no title and do not count. Role S (top) and F (management) are officers, A directors.
    private val EINZELAMT = Regex("chief [a-z]+ officer")

    // Management of German issuers from the managers' transactions at BaFin: persons of the last 18 months before the latest filing
    // of the security (same ISIN), executive board as management, supervisory board as member, other managers as officer; closely
    // associated persons do not count. BaFin names (last name, first name) are put first name first.
    fun managementFromBafin(geschaefte: List<Bafin.Geschaeft>, isin: String): List<Konzern.Person> {
        if (isin.isBlank()) return emptyList()
        fun dayOf(x: String) = runCatching { java.time.LocalDate.parse(x.take(10)) }.getOrNull()
        val eigene = geschaefte.filter { it.isin.equals(isin, true) && it.p.isNotBlank() }.sortedByDescending { it.d }
        val neuest = eigene.firstOrNull()?.d?.let { dayOf(it) } ?: return emptyList()
        val je = LinkedHashMap<String, Konzern.Person>()
        for (g in eigene) {
            val d = dayOf(g.d) ?: continue
            if (d.isBefore(neuest.minusMonths(18))) continue
            val rolle = when (app.tryfolio.engine.InsiderTrend.bafinRole(g.r)) {
                app.tryfolio.engine.InsiderTrend.Rolle.SPITZE -> Konzern.Rolle.LEITUNG
                app.tryfolio.engine.InsiderTrend.Rolle.AUFSICHT -> Konzern.Rolle.MITGLIED
                app.tryfolio.engine.InsiderTrend.Rolle.FUEHRUNG -> Konzern.Rolle.OFFICER
                else -> continue
            }
            val roh = g.p.trim()
            val name = if (roh.count { it == ',' } == 1) roh.substringAfter(',').trim() + " " + roh.substringBefore(',').trim() else roh
            if (je.keys.any { Konzern.isSamePerson(it, name) }) continue
            je[name] = Konzern.Person(name, rollen = listOf(rolle), titel = g.r.take(80))
        }
        return je.values.toList()
    }

    fun managementFromFilings(geschaefte: List<SecInsider.Geschaeft>, symbol: String): List<Konzern.Person> {
        val je = LinkedHashMap<String, Konzern.Person>()
        val aemter = HashSet<String>()
        val sortiert = geschaefte.sortedByDescending { it.d }
        // Whoever has reported nothing for more than 18 months before the latest filing of the security has usually left (round 13, 2019:
        // the former CEO was still on the board). Directors report at least once a year when they receive shares.
        val neuest = sortiert.firstOrNull { it.k.equals(symbol, true) && !it.a.startsWith(NasdaqInsider.KENNUNG) }?.d?.let { runCatching { java.time.LocalDate.parse(it.take(10)) }.getOrNull() }
        for (g in sortiert) {
            if (!g.k.equals(symbol, true) || g.a.startsWith(NasdaqInsider.KENNUNG) || g.p.isBlank()) continue
            if (neuest != null && runCatching { java.time.LocalDate.parse(g.d.take(10)).isBefore(neuest.minusMonths(18)) }.getOrDefault(false)) continue
            if (g.r != "S" && g.r != "F" && g.r != "A") continue
            val name = app.tryfolio.engine.InsiderAnzeige.personOf(g.p)
            val rollen = Konzern.rolesFromTitle(g.t, g.r == "A")
            if (rollen.isEmpty()) continue
            // A person's latest filing applies, older offices are left out
            if (je.keys.any { Konzern.isSamePerson(it, name) }) continue
            // An office with one seat ("Chief Accounting Officer") has one holder: the latest filing applies, the predecessor is dropped
            val einzelamt = EINZELAMT.find(g.t.lowercase())?.value?.takeIf { !g.t.lowercase().contains("co-") }
            if (einzelamt != null && !aemter.add(einzelamt)) continue
            je[name] = Konzern.Person(name, rollen = rollen, titel = g.t.take(80))
        }
        return je.values.toList()
    }

    // Who no longer belongs to management: persons with filings whose latest is more than 18 months before the latest filing of the
    // security (and who have no newer role), as well as persons whose departure a filing 8-K Item 5.02 names and after whose day
    // they have reported nothing more. abgaenge: name (first name first) and day (YYYY-MM-DD) from the departure filings. Names as in
    // managementFromFilings (first name first); Wikidata often carries such persons on without an end date (Intel: Gelsinger was still on the board).
    fun departedPersons(geschaefte: List<SecInsider.Geschaeft>, symbol: String, abgaenge: List<Pair<String, String>> = emptyList()): List<String> {
        fun dayOf(x: String) = runCatching { java.time.LocalDate.parse(x.take(10)) }.getOrNull()
        val eigene = geschaefte.filter { it.k.equals(symbol, true) && !it.a.startsWith(NasdaqInsider.KENNUNG) && it.p.isNotBlank() }
        val neuest = eigene.maxOfOrNull { it.d }?.let { dayOf(it) }
        val aktiv = managementFromFilings(geschaefte, symbol).map { it.name }
        // Last filing per person (first name first)
        val letzte = LinkedHashMap<String, java.time.LocalDate>()
        for (g in eigene) {
            if (g.r != "S" && g.r != "F" && g.r != "A") continue
            val d = dayOf(g.d) ?: continue
            val n = app.tryfolio.engine.InsiderAnzeige.personOf(g.p)
            val vorhanden = letzte.keys.firstOrNull { Konzern.isSamePerson(it, n) } ?: n
            if (letzte[vorhanden]?.isBefore(d) != false) letzte[vorhanden] = d
        }
        val aus = LinkedHashSet<String>()
        if (neuest != null) for ((n, d) in letzte) {
            if (d.isBefore(neuest.minusMonths(18)) && aktiv.none { Konzern.isSamePerson(it, n) }) aus += n
        }
        for ((n, t) in abgaenge) {
            val d = dayOf(t) ?: continue
            if (n.isBlank()) continue
            val zuletzt = letzte.entries.firstOrNull { Konzern.isSamePerson(it.key, n) }?.value
            if (zuletzt == null || !zuletzt.isAfter(d)) aus += n
        }
        return aus.toList()
    }
}
