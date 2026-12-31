package app.tryfolio.engine

import app.tryfolio.market.Personenbilder
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate

// Members of Congress for copy trading: representatives and senators from unitedstates/congress-legislators (CC0) with
// party, state, district, term and committees. The app does not fetch the source: tools/aktualisieren.py gets the lists
// at build time and stores them as bundled files. The calculation functions below (evaluating the lists, reconciliation) apply to
// the format of the files and to the check in the test. When reconciling two states: departed members move with their period to "Ehemalig" and disappear after
// a grace period. Pure calculation functions without fetch and without UI.
object KongressBestand {

    @Serializable
    data class Mitglied(
        val id: String,        // Bioguide ID, e.g. "P000197"
        val n: String,         // Last name
        val v: String = "",    // First name
        val r: String = "",    // Nickname, empty if none
        val k: String,         // "rep" or "sen"
        val st: String,        // State
        val d: Int? = null,    // Congressional district (rep only, 0 = whole state)
        val pa: String = "",   // R, D, I, L
        val seit: String = "", // Start of the current run of terms in this chamber
        val bis: String = "",  // End of the current term, for former members end of the membership
    )

    @Serializable
    data class Bestand(
        val format: Int = 1,
        val stand: String = "",  // Date of the data
        val geprueft: Long = 0L, // last successful check (ms), 0 = never
        val aktuell: List<Mitglied> = emptyList(),
        val ehemalig: List<Mitglied> = emptyList(),
        // Committees per ID: [name, role]; empty = the bundled personen.json applies
        val a: Map<String, List<List<String>>> = emptyMap(),
    )

    // Match in the directory; ehemalig with a finished run in this chamber
    data class Treffer(val mitglied: Mitglied, val ehemalig: Boolean)

    // Filings still arrive after leaving: transaction reports up to 45 days after the trade, the
    // termination report 30 days after leaving (with extension up to 90 days more), for departures in January
    // the annual report by May 15. 180 days after leaving and after the last filing cover this.
    const val FRIST_TAGE = 180

    // Plausibility of a loaded list: minimum number of members per chamber
    const val MIN_HAUS = 400
    const val MIN_SENAT = 90

    private val json = Json { ignoreUnknownKeys = true }

    // Bioguide ID in the format of the image address
    private val KENNUNG = Regex("^[A-Z][0-9]{6}$")

    // Stored data set; null for broken text or a different format
    fun readFrom(text: String): Bestand? =
        runCatching { json.decodeFromString<Bestand>(text) }.getOrNull()?.takeIf { it.format == 1 }

    fun writeOut(b: Bestand): String = json.encodeToString(b)

    // Current members from legislators-current.json, order as in the file; null if not a JSON array.
    // Election winners before taking office (only future terms) are still missing, individual broken persons are dropped.
    fun membersFromLegislators(text: String, heute: String): List<Mitglied>? {
        val personen = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonArray ?: return null
        val ergebnis = mutableListOf<Mitglied>()
        for (element in personen) {
            val person = element as? JsonObject ?: continue
            val id = (person["id"] as? JsonObject)?.get("bioguide").text
            if (id == null || !KENNUNG.matches(id)) continue
            val name = person["name"] as? JsonObject ?: continue
            val amtszeiten = person["terms"] as? JsonArray ?: continue
            var stelle = -1
            for (i in amtszeiten.indices) {
                val a = amtszeiten[i] as? JsonObject ?: continue
                val start = a["start"].text ?: continue
                if (start <= heute) stelle = i
            }
            if (stelle < 0) continue
            val laufend = amtszeiten[stelle] as? JsonObject ?: continue
            val k = laufend["type"].text
            if (k != "rep" && k != "sen") continue
            var seit = laufend["start"].text ?: continue
            for (i in stelle - 1 downTo 0) {
                val vorige = amtszeiten[i] as? JsonObject ?: break
                if (vorige["type"].text != k) break
                val seitTag = dayOf(seit) ?: break
                val endTag = dayOf(vorige["end"].text) ?: break
                // A different chamber or a gap of more than 31 days ends the run
                if (seitTag - endTag > 31) break
                seit = vorige["start"].text ?: break
            }
            val n = name["last"].text ?: continue
            val st = laufend["state"].text ?: continue
            ergebnis += Mitglied(
                id = id, n = n,
                v = name["first"].text ?: "",
                r = name["nickname"].text ?: "",
                k = k, st = st,
                d = if (k == "rep") (laufend["district"] as? JsonPrimitive)?.intOrNull else null,
                pa = when (laufend["party"].text) {
                    "Republican" -> "R"
                    "Democrat" -> "D"
                    "Libertarian" -> "L"
                    else -> "I"
                },
                seit = seit,
                bis = laufend["end"].text ?: "",
            )
        }
        return ergebnis
    }

    // Protection against broken or half files: enough members per chamber and, with an existing data set, at least
    // half of the known IDs present again
    fun isPlausible(neu: List<Mitglied>, alt: Bestand?): Boolean {
        if (neu.count { it.k == "rep" } < MIN_HAUS || neu.count { it.k == "sen" } < MIN_SENAT) return false
        val bekannt = alt?.aktuell?.mapTo(HashSet()) { it.id } ?: return true
        if (bekannt.isEmpty()) return true
        val ids = neu.mapTo(HashSet()) { it.id }
        return bekannt.count { it in ids } * 2 >= bekannt.size
    }

    // Committees per ID from the two committee files; only full committees with a four-character ID, no
    // subcommittees. null for broken JSON or an empty result.
    fun committeeMemberships(mitgliedschaften: String, ausschuesse: String): Map<String, List<List<String>>>? {
        val jeAusschuss = runCatching { json.parseToJsonElement(mitgliedschaften) }.getOrNull() as? JsonObject ?: return null
        val liste = runCatching { json.parseToJsonElement(ausschuesse) }.getOrNull() as? JsonArray ?: return null
        val namen = HashMap<String, String>()
        for (element in liste) {
            val a = element as? JsonObject ?: continue
            val kennung = a["thomas_id"].text ?: continue
            namen[kennung] = a["name"].text ?: continue
        }
        val jePerson = HashMap<String, MutableList<List<String>>>()
        for ((kennung, mitglieder) in jeAusschuss) {
            if (kennung.length != 4) continue
            val name = namen[kennung] ?: continue
            val reihe = mitglieder as? JsonArray ?: continue
            for (element in reihe) {
                val m = element as? JsonObject ?: continue
                val id = m["bioguide"].text ?: continue
                jePerson.getOrPut(id) { mutableListOf() }.add(listOf(shortForm(name), m["title"].text ?: ""))
            }
        }
        if (jePerson.isEmpty()) return null
        // With role first, then by name
        return jePerson.mapValues { it.value.sortedWith(compareBy({ it[1].isEmpty() }, { it[0] })) }
    }

    // Reconciles a data set with a freshly loaded list: runs missing from the new list become former with an end
    // date, returning members leave the former ones. Committees only for newly loaded ones.
    // End of a run: the end of the term, at most today, but at least the day of the last check. Appointed
    // senators have an end on the day of the special election in the source and stay in office until the successor is sworn in.
    // With a long pause between two checks the end is only an approximation.
    fun matchUp(alt: Bestand, neu: List<Mitglied>, heute: String, ausschuesse: Map<String, List<List<String>>>?): Bestand {
        val aktiv = activeSet(neu)
        val neueEhemalige = alt.aktuell.filter { (it.id to it.k) !in aktiv }.map { it.copy(bis = earlierDate(laterDate(earlierDate(it.bis, heute), alt.stand), heute)) }
        return Bestand(
            stand = heute,
            geprueft = alt.geprueft,
            aktuell = neu,
            ehemalig = mergedMembers(alt.ehemalig + neueEhemalige, aktiv),
            a = ausschuesse ?: alt.a,
        )
    }

    // Merges the state stored on the device with the one shipped with the app; the newer state wins,
    // with equal date the stored one. The former members from both are kept.
    fun joinTogether(gespeichert: Bestand?, mitgebracht: Bestand?): Bestand? {
        val g = gespeichert ?: return mitgebracht
        val m = mitgebracht ?: return g
        val aelterer = if (g.stand >= m.stand) m else g
        val neuerer = if (g.stand >= m.stand) g else m
        val erste = matchUp(aelterer, neuerer.aktuell, neuerer.stand, neuerer.a)
        return erste.copy(
            geprueft = g.geprueft,
            ehemalig = mergedMembers(erste.ehemalig + neuerer.ehemalig, activeSet(erste.aktuell)),
        )
    }

    // Former members stay visible until the grace period after the end of membership or the last filing expires
    fun isShown(e: Mitglied, letzteMeldung: Long, jetzt: Long): Boolean =
        jetzt <= maxOf((dayOf(e.bis) ?: 0L) * 86_400_000L, letzteMeldung) + FRIST_TAGE * 86_400_000L

    // Splits a display list into members (unknown ones stay there) and visible former members; the order
    // stays. Former members beyond the grace period are dropped, except with alle (search across everything).
    fun <T> splitByActivity(
        liste: List<T>,
        treffer: (T) -> Treffer?,
        letzte: (T) -> Long,
        jetzt: Long,
        alle: Boolean,
    ): Pair<List<T>, List<T>> {
        val mitglieder = mutableListOf<T>()
        val ehemalige = mutableListOf<T>()
        for (x in liste) {
            val t = treffer(x)
            when {
                t == null || !t.ehemalig -> mitglieder += x
                alle || isShown(t.mitglied, letzte(x), jetzt) -> ehemalige += x
            }
        }
        return mitglieder to ehemalige
    }

    // First and last year of the run, null if one is missing
    fun yearsOf(e: Mitglied): Pair<Int, Int>? {
        val von = e.seit.take(4).toIntOrNull() ?: return null
        val bis = e.bis.take(4).toIntOrNull() ?: return null
        return von to bis
    }

    // Mapping of the names from the securities filings to members of a data set, separated by chamber as well as
    // current and former. The keys are those from bilder.json ("CA11|pelosi", "sanders|bernie").
    class Verzeichnis(b: Bestand) {
        private val hausAktuell = houseKeys(b.aktuell.filter { it.k == "rep" })
        private val hausEhemalig = houseKeys(b.ehemalig.filter { it.k == "rep" })
        private val senatAktuell = senateKeys(b.aktuell.filter { it.k == "sen" })
        private val senatEhemalig = senateKeys(b.ehemalig.filter { it.k == "sen" })
        private val aktuellJeId = HashMap<String, Mitglied>()
        private val ehemaligJeId = HashMap<String, Mitglied>()

        init {
            for (m in b.aktuell) if (m.id !in aktuellJeId) aktuellJeId[m.id] = m
            for (m in b.ehemalig) {
                val bisher = ehemaligJeId[m.id]
                if (bisher == null || bisher.bis < m.bis) ehemaligJeId[m.id] = m
            }
        }

        // Representatives by last name and district ("CA11"; without a number only the state), name variants as with person images
        fun houseOf(nachname: String, wahlkreis: String, vorname: String = ""): Treffer? {
            val st = wahlkreis.take(2).uppercase()
            if (st.length < 2 || Personenbilder.norm(Personenbilder.withoutNameSuffix(nachname)).isEmpty()) return null
            val namen = houseNameVariants(nachname, vorname)
            val d = wahlkreis.drop(2).toIntOrNull()
            if (d != null) {
                val kreis = st + d.toString().padStart(2, '0')
                for (n in namen) {
                    hausAktuell["$kreis|$n"]?.let { return Treffer(it, false) }
                    hausEhemalig["$kreis|$n"]?.let { return Treffer(it, true) }
                }
            }
            for (n in namen) {
                hausAktuell["$st|$n"]?.let { return Treffer(it, false) }
                hausEhemalig["$st|$n"]?.let { return Treffer(it, true) }
            }
            return null
        }

        // Senators by last name and first name (nickname or first given name), otherwise by unambiguous last name
        fun senatorHit(nachname: String, vorname: String): Treffer? {
            val n = Personenbilder.norm(Personenbilder.withoutNameSuffix(nachname))
            if (n.isEmpty()) return null
            val v = Personenbilder.norm(vorname.trim().substringBefore(' '))
            senatAktuell["$n|$v"]?.let { return Treffer(it, false) }
            senatEhemalig["$n|$v"]?.let { return Treffer(it, true) }
            senatAktuell[n]?.let { return Treffer(it, false) }
            senatEhemalig[n]?.let { return Treffer(it, true) }
            return null
        }

        // By Bioguide ID, current first, otherwise the former one with the latest end
        fun identifierOf(id: String): Treffer? =
            aktuellJeId[id]?.let { Treffer(it, false) } ?: ehemaligJeId[id]?.let { Treffer(it, true) }
    }

    // Currently listed runs as pairs of ID and chamber
    private fun activeSet(liste: List<Mitglied>): HashSet<Pair<String, String>> =
        liste.mapTo(HashSet()) { it.id to it.k }

    // Former members without currently listed ones and without duplicates (key of ID, chamber and seit), most recent end first
    private fun mergedMembers(liste: List<Mitglied>, aktiv: Set<Pair<String, String>>): List<Mitglied> {
        val gesehen = HashSet<String>()
        return liste
            .filter { (it.id to it.k) !in aktiv }
            .filter { gesehen.add(it.id + it.k + it.seit) }
            .sortedByDescending { it.bis }
    }

    // Text of a JSON value, null for a missing value or an object
    private val JsonElement?.text: String? get() = (this as? JsonPrimitive)?.contentOrNull

    // Day in days since 1970, null for empty and invalid data
    private fun dayOf(s: String?): Long? = s?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() }

    // The greater of the two dates; an invalid b does not count
    private fun laterDate(a: String, b: String): String {
        val x = runCatching { LocalDate.parse(a) }.getOrNull() ?: return a
        val y = runCatching { LocalDate.parse(b) }.getOrNull() ?: return a
        return if (y > x) b else a
    }

    // The smaller of the two dates; empty and invalid values count as today
    private fun earlierDate(bis: String, heute: String): String {
        val ende = runCatching { LocalDate.parse(bis) }.getOrNull() ?: return heute
        val tag = runCatching { LocalDate.parse(heute) }.getOrNull() ?: return heute
        return if (ende < tag) bis else heute
    }

    // Possible prefixes of the committee names, in the order of the check
    private val VORSAETZE = listOf(
        "House Committee on ", "Senate Committee on ", "Senate Special Committee on ", "Senate Select Committee on ",
        "House Permanent Select Committee on ", "Joint Committee on ", "Committee on ", "Senate ", "House ",
    )

    // "House Committee on Financial Services" becomes "Financial Services"
    private fun shortForm(name: String): String {
        var n = name
        for (vorn in VORSAETZE) if (n.startsWith(vorn)) {
            n = n.removePrefix(vorn)
            break
        }
        return if (n.startsWith("the ")) n.removePrefix("the ") else n
    }

    // Keys of the representatives of a group: district, plus the state alone if the last name is unambiguous in the state
    private fun houseKeys(liste: List<Mitglied>): Map<String, Mitglied> {
        val map = HashMap<String, Mitglied>()
        val jeStaat = HashMap<String, MutableSet<String>>()
        val spaeteste = HashMap<String, Mitglied>()
        for (m in liste) {
            val n = Personenbilder.norm(Personenbilder.withoutNameSuffix(m.n))
            if (n.isEmpty()) continue
            val st = m.st.uppercase()
            m.d?.let { d -> putNewerMember(map, "$st${d.toString().padStart(2, '0')}|$n", m) }
            val schluessel = "$st|$n"
            jeStaat.getOrPut(schluessel) { HashSet() }.add(m.id)
            val bisher = spaeteste[schluessel]
            if (bisher == null || bisher.bis < m.bis) spaeteste[schluessel] = m
        }
        for ((schluessel, ids) in jeStaat) if (ids.size == 1) map[schluessel] = spaeteste.getValue(schluessel)
        return map
    }

    // Keys of the senators of a group: first name and nickname, plus the last name alone if unambiguous
    private fun senateKeys(liste: List<Mitglied>): Map<String, Mitglied> {
        val map = HashMap<String, Mitglied>()
        val jeName = HashMap<String, MutableSet<String>>()
        val spaeteste = HashMap<String, Mitglied>()
        for (m in liste) {
            val n = Personenbilder.norm(Personenbilder.withoutNameSuffix(m.n))
            if (n.isEmpty()) continue
            putNewerMember(map, "$n|${Personenbilder.norm(m.v.substringBefore(' '))}", m)
            if (m.r.isNotEmpty()) putNewerMember(map, "$n|${Personenbilder.norm(m.r.substringBefore(' '))}", m)
            jeName.getOrPut(n) { HashSet() }.add(m.id)
            val bisher = spaeteste[n]
            if (bisher == null || bisher.bis < m.bis) spaeteste[n] = m
        }
        for ((n, ids) in jeName) if (ids.size == 1) map[n] = spaeteste.getValue(n)
        return map
    }

    // With several runs under one key, the one with the latest end wins
    private fun putNewerMember(map: MutableMap<String, Mitglied>, schluessel: String, m: Mitglied) {
        val bisher = map[schluessel]
        if (bisher == null || bisher.bis < m.bis) map[schluessel] = m
    }

    // Name variants as in Personenbilder.houseMemberId: last name, double name of first and last name, last name part
    private fun houseNameVariants(nachname: String, vorname: String): List<String> {
        val ohne = Personenbilder.withoutNameSuffix(nachname)
        return listOf(
            Personenbilder.norm(ohne),
            Personenbilder.norm(vorname.trim().substringAfterLast(' ') + nachname),
            Personenbilder.norm(ohne.substringAfterLast(' ')),
        ).filter { it.isNotEmpty() }.distinct()
    }
}
