package app.tryfolio.market

import app.tryfolio.engine.IpoProspekt
import app.tryfolio.engine.Struktur
import app.tryfolio.engine.StrukturAktion
import app.tryfolio.engine.StrukturRegeln
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparingly

// Owners and rights, fetching: cover page (share classes, share count), table of major shareholders (DEF 14A, 20-F), Schedule 13G
// and 13D (holders, activists), 8-K Item 5.07 (annual meeting) and Wikidata (owners without SEC). Everything comes from the SEC
// without a key, only with the app's identifier; large documents are read only up to the place sought. Result per security
// on the device: one week, without a result one day. Network, storage, clock and pause can be injected.
interface StrukturNetz {
    // Response text of the SEC (the identifier with contact belongs in the implementation); null on error
    suspend fun sec(url: String): String?

    // SEC document as text, read until genug(Text) holds or max bytes (decompressed) are reached; null on error
    suspend fun fetchSecUntil(url: String, max: Long, genug: (String) -> Boolean): String?

    // Response text from Wikidata without identifier; null on error
    suspend fun fetchWikiPage(url: String): String?
}

class StrukturAbruf(
    private val netz: StrukturNetz,
    private val speicher: FirmenSpeicher,
    private val jetzt: () -> Long,
    private val warte: suspend (Long) -> Unit = { delay(it) },
) {
    companion object {
        // [0.84] new name: older stored states listed persons twice ("Musk Elon" and "Elon Musk")
        const val DATEI = "struktur2.json"
        const val WOCHE_MS = 7 * 86_400_000L
        const val STUNDE_MS = 3_600_000L
        const val TAG_MS = 86_400_000L
        const val PAUSE_MS = 500L
        private const val MAX_WERTE = 200
        private const val MAX_COVER = 900_000L
        private const val MAX_TABELLE = 7_000_000L
        private val JAHRESFORMEN = setOf("10-K", "10-Q", "20-F", "40-F")
        private val AUSLAND = setOf("20-F", "40-F")

        private val GRUPPE = Regex("(?i)as(?:\\s|&nbsp;|&#160;|&#xa0;)+a(?:\\s|&nbsp;|&#160;|&#xa0;)+group")
        private val UEBERSCHRIFT = Regex("(?i)security(?:\\s|&nbsp;|&#160;)+ownership(?:\\s|&nbsp;|&#160;)+of(?:\\s|&nbsp;|&#160;)+certain(?:\\s|&nbsp;|&#160;)+beneficial|major(?:\\s|&nbsp;|&#160;)+shareholders")

        // Has the table of major shareholders been read including its end? Heading, then "as a group", then the end of the table.
        fun isTableComplete(t: String): Boolean {
            val h = UEBERSCHRIFT.findAllSparingly(t).map { it.range.first }.lastOrNull() ?: return false
            val m = GRUPPE.find(t, h) ?: return false
            return t.indexOf("</table", m.range.last, ignoreCase = true) >= 0
        }

        fun isCoverComplete(t: String): Boolean {
            val i = t.lastIndexOf("EntityCommonStockSharesOutstanding")
            return i >= 0 && t.length - i > 6_000
        }

        fun search13Url(cik: String, formen: String, ab: String, bis: String): String =
            "https://efts.sec.gov/LATEST/search-index?q=&ciks=" + cik.trimStart('0').padStart(10, '0') +
                "&forms=" + java.net.URLEncoder.encode(formen, "UTF-8") + "&dateRange=custom&startdt=$ab&enddt=$bis"

        fun wikidataEntryUrl(id: String) = "https://www.wikidata.org/wiki/Special:EntityData/$id.json"
    }

    class Einreichung(val form: String, val acc: String, val doc: String, val tag: String, val items: String)

    private val json = Json { ignoreUnknownKeys = true }

    // Filings from the list of recent filings
    fun filingsOf(subs: String): List<Einreichung> = runCatching {
        val r = json.parseToJsonElement(subs).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return emptyList()
        fun columnOf(k: String) = (r[k] as? JsonArray)?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = columnOf("form"); val nummern = columnOf("accessionNumber"); val dok = columnOf("primaryDocument")
        val tage = columnOf("filingDate"); val items = columnOf("items")
        formen.indices.map { Einreichung(formen[it], nummern.getOrElse(it) { "" }, dok.getOrElse(it) { "" }, tage.getOrElse(it) { "" }, items.getOrElse(it) { "" }) }
    }.getOrDefault(emptyList())

    private fun companyNameFromSubmissions(subs: String): String = runCatching { json.parseToJsonElement(subs).jsonObject["name"]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")

    private val sperre = Mutex()
    private var stand: MutableMap<String, Struktur.Eintrag>? = null
    private var kuerzel: String? = null
    private var abrufe = 0

    private fun structureStateMap(): MutableMap<String, Struktur.Eintrag> =
        stand ?: (speicher.readFrom(DATEI)?.let { Struktur.parseDataFile(it) }?.werte?.toMutableMap() ?: HashMap()).also { stand = it }

    private fun putAway(m: MutableMap<String, Struktur.Eintrag>, symbol: String, e: Struktur.Eintrag) {
        m[symbol] = e
        if (m.size > MAX_WERTE) m.entries.sortedBy { it.value.abgerufen }.take(m.size - MAX_WERTE).forEach { m.remove(it.key) }
        runCatching { speicher.writeOut(DATEI, Struktur.serializeStructureFile(Struktur.Datei(m))) }
    }

    // A response was missing during the current fetch (only under sperre): the result then applies for only one hour
    private var luecke = false

    private suspend fun fetchSecText(url: String): String? {
        if (abrufe++ > 0) warte(PAUSE_MS)
        return netz.sec(url).also { if (it == null) luecke = true }
    }

    // SEC search (efts): if it answers once with an error, ask once more after the pause
    private suspend fun secSearchUrl(url: String): String? {
        val vorher = luecke
        fetchSecText(url)?.let { return it }
        warte(PAUSE_MS)
        abrufe++
        return netz.sec(url)?.also { luecke = vorher }
    }

    private suspend fun fetchSecDocument(url: String, max: Long, genug: (String) -> Boolean): String? {
        if (abrufe++ > 0) warte(PAUSE_MS)
        return netz.fetchSecUntil(url, max, genug).also { if (it == null) luecke = true }
    }

    // What is known without a fetch
    suspend fun storedValue(symbol: String): Struktur.Ergebnis? = sperre.withLock { structureStateMap()[symbol]?.ergebnis }

    // Result from SEC and Wikidata; mitSec false: no contact address, then only Wikidata and the stored state
    suspend fun loadFrom(symbol: String, name: String, isin: String, mitSec: Boolean, sprache: String): Struktur.Ergebnis? = sperre.withLock {
        val m = structureStateMap()
        val alt = m[symbol]
        val t = jetzt()
        val frist = if (alt?.ergebnis != null) WOCHE_MS else TAG_MS
        if (alt != null && t - alt.abgerufen < frist && !(mitSec && alt.cik.isEmpty())) return@withLock alt.ergebnis
        abrufe = 0
        luecke = false
        var cik = alt?.cik.orEmpty()
        var sec: Struktur.Ergebnis? = null
        if (mitSec) {
            if (cik.isEmpty() || cik == "-") cik = findCik(symbol, name, isin) ?: "-"
            if (cik != "-") sec = rethrowCancellation { structureFromSec(cik, name) }.getOrElse { luecke = true; null }
            // No network or error: the old state stays
            if (sec == null && cik != "-" && alt?.ergebnis != null) return@withLock alt.ergebnis
        }
        var e = sec
        if (e == null || e.halter.isEmpty()) {
            val w = rethrowCancellation { wikidataHolders(name, sprache) }.getOrNull()
            if (w == null) luecke = true
            if (w != null) {
                val basis = e ?: Struktur.Ergebnis(firma = name)
                val b = Struktur.Beleg("Wikidata (CC0)", "https://www.wikidata.org", "")
                e = if (w.isEmpty()) basis.copy(geprueft = basis.geprueft + "WIKIDATA")
                else basis.copy(halter = w.map { it.copy(beleg = basis.belege.size) }, belege = basis.belege + b, geprueft = basis.geprueft + "WIKIDATA")
            }
        }
        // Even without a find, what was checked remains: missing parts should not look like "does not exist"
        val fertig = e?.takeIf { !it.leer || it.geprueft.isNotEmpty() }
        // If a response was missing: ask again after one hour, and a more complete old state takes precedence
        fun retrySoonTimestamp(ergebnis: Struktur.Ergebnis?) = t - (if (ergebnis != null) WOCHE_MS else TAG_MS) + STUNDE_MS
        val vorher = alt?.ergebnis
        if (luecke && vorher != null && (fertig == null || fertig.halter.size < vorher.halter.size || !fertig.geprueft.containsAll(vorher.geprueft))) {
            putAway(m, symbol, alt.copy(abgerufen = retrySoonTimestamp(vorher)))
            return@withLock vorher
        }
        putAway(m, symbol, Struktur.Eintrag(if (luecke) retrySoonTimestamp(fertig) else t, if (mitSec) cik else "", fertig))
        fertig
    }

    private suspend fun findCik(symbol: String, name: String, isin: String): String? {
        // Known CIK from the annual report storage, otherwise the SEC ticker list (once per run)
        speicher.readFrom(Firmenberichte.SEC_DATEI)?.let { SecBericht.readFrom(it) }?.werte?.get(symbol)?.cik?.takeIf { it.isNotBlank() }?.let { return it }
        val liste = kuerzel ?: fetchSecText(SecFormen.KUERZEL)?.also { kuerzel = it } ?: return null
        return SecBericht.cikFromList(liste, symbol, name)
    }

    private fun dayText(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()

    private fun dateMonthsAgo(n: Long): String = java.time.Instant.ofEpochMilli(jetzt()).atZone(java.time.ZoneOffset.UTC).toLocalDate().minusMonths(n).toString()

    private fun namesMatch(a: String, b: String): Boolean {
        val x = SecBericht.companyNameCore(a); val y = SecBericht.companyNameCore(b)
        if (x.isNotEmpty() && y.isNotEmpty() && (x == y || x.contains(y) || y.contains(x))) return true
        // Persons in a different order: the SEC search says "Musk Elon", the proxy table "Elon Musk", 13G "Elon R. Musk"
        val p = personNameParts(a); val q = personNameParts(b)
        return p.size >= 2 && p == q
    }

    private fun personNameParts(n: String): Set<String> =
        if (app.tryfolio.engine.Runde9a.isCorporateEntity(n)) emptySet()
        else n.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length >= 2 && it !in setOf("jr", "sr", "ii", "iii", "iv") }.toSet()

    // Persons from the SEC search ("Musk Elon") in display form; companies stay
    private fun normalizedFilerName(n: String): String = if (app.tryfolio.engine.Runde9a.isCorporateEntity(n)) n else SecInsider.displayNameOf(n)

    private suspend fun structureFromSec(cik: String, name: String): Struktur.Ergebnis? {
        val subs = fetchSecText(SecBericht.submissionsUrl(cik)) ?: return null
        val einr = filingsOf(subs)
        val belege = ArrayList<Struktur.Beleg>()
        val geprueft = LinkedHashSet<String>()
        fun evidenceOf(n: String, url: String?, stand: String): Int { belege += Struktur.Beleg(n, url, stand); return belege.size - 1 }
        val flags = LinkedHashSet<String>()
        var stand = ""

        // Cover page: latest 10-K, 10-Q, 20-F or 40-F
        val deck = einr.filter { it.form in JAHRESFORMEN && it.doc.isNotBlank() }.maxByOrNull { it.tag }
        var d: StrukturRegeln.Deckblatt? = null
        var bDeck = -1
        var coverHinweise: Set<String> = emptySet()
        if (deck != null) {
            val html = fetchSecDocument(SecBericht.filingArchiveUrl(cik, deck.acc, deck.doc), MAX_COVER, ::isCoverComplete)
            if (html != null) {
                d = StrukturRegeln.coverPage(html)
                coverHinweise = StrukturRegeln.structureClues(html).filter { it == Struktur.Flag.ADR }.toSet()
                stand = deck.tag
                bDeck = evidenceOf("SEC Form ${deck.form}, cover page", SecBericht.filingArchiveUrl(cik, deck.acc, deck.doc), deck.tag)
                geprueft += "DECKBLATT"
            }
        }
        // Table of major shareholders and voting rights: 20-F and 40-F carry it themselves, otherwise the latest DEF 14A
        val tabDok = if (deck != null && deck.form in AUSLAND) deck
        else einr.filter { it.form == "DEF 14A" && it.doc.isNotBlank() && it.tag >= dateMonthsAgo(16) }.maxByOrNull { it.tag }
        var tabHtml: String? = null
        var bTab = -1
        var hinweise: Set<String> = coverHinweise
        if (tabDok != null) {
            val url = SecBericht.filingArchiveUrl(cik, tabDok.acc, tabDok.doc)
            val html = fetchSecDocument(url, MAX_TABELLE, ::isTableComplete)
            if (html != null) {
                tabHtml = html
                hinweise = hinweise + StrukturRegeln.structureClues(html).filter { it != Struktur.Flag.ADR || deck?.form in AUSLAND }
                bTab = evidenceOf(if (tabDok.form == "DEF 14A") "SEC DEF 14A" else "SEC Form ${tabDok.form}", url, tabDok.tag)
                geprueft += if (tabDok.form == "DEF 14A") "DEF14A" else "F20"
                if (stand.isBlank()) stand = tabDok.tag
            }
        }
        hinweise.forEach { flags += it }
        // Share classes: one vote per share only if the standard sentence has been read in the document
        var gattungen: List<Struktur.Gattung> = d?.let { StrukturRegeln.shareClasses(it, hinweise) }.orEmpty()
        gattungen = gattungen.map { g ->
            when {
                g.stimmen == 1.0 && bTab >= 0 -> g.copy(beleg = bTab)
                else -> if (bDeck >= 0) g.copy(beleg = bDeck) else g
            }
        }
        if (gattungen.any { it.art == Struktur.GArt.ADS }) flags += Struktur.Flag.ADR

        val halter = ArrayList<Struktur.Halter>()
        val html0 = tabHtml
        if (html0 != null) {
            // Several classes: percent per class and of the votes from the columns, otherwise the single percent column
            val spalten = IpoProspekt.ownerColumns(html0)?.let { StrukturRegeln.holdersFromColumns(it, gattungen, bTab) }
            if (spalten != null) halter += spalten
            else IpoProspekt.ownersTable(html0)?.let { e -> halter += StrukturRegeln.holdersFromTable(e, bTab) }
        }
        val einzelne = gattungen.filter { it.art != Struktur.GArt.ADS }
        fun shareClassId(titel: String): String? {
            Regex("(?i)\\bclass\\s*([A-Z])\\b").find(titel)?.groupValues?.get(1)?.uppercase()?.let { id -> einzelne.firstOrNull { it.id == id }?.let { return it.id } }
            return einzelne.singleOrNull()?.id
        }
        // 13G and 13D state the share of the class, not of the capital: with several classes as klasse, otherwise equal to the capital
        fun holderWithPercent(name: String, p: Double, titel: String, b: Int, aktivist: Boolean): Struktur.Halter {
            val g = shareClassId(titel)
            val art = StrukturRegeln.holderType(name, app.tryfolio.engine.Runde9a.isCorporateEntity(name))
            return if (einzelne.size <= 1) Struktur.Halter(name, art, kapital = p, gattung = g, aktivist = aktivist, beleg = b)
            else Struktur.Halter(name, art, klasse = p, gattung = g, aktivist = aktivist, beleg = b)
        }

        val firmaName = companyNameFromSubmissions(subs).ifBlank { name }
        val ab = dateMonthsAgo(24)
        val bis = dayText(jetzt())
        // Schedule 13G: the newest filing per filer
        secSearchUrl(search13Url(cik, "SCHEDULE 13G,SCHEDULE 13G/A", ab, bis))?.let { such ->
            geprueft += "13G"
            for (tr in StrukturRegeln.schedule13Hits(such, cik).take(6)) {
                if (halter.any { namesMatch(it.name, tr.melder) }) continue
                val xml = fetchSecText(SecBericht.filingArchiveUrl(cik, tr.adsh, "primary_doc.xml")) ?: continue
                val mel = StrukturRegeln.parseSchedule13(xml) ?: continue
                if (!StrukturRegeln.isSchedule13Match(mel, cik)) continue
                if (namesMatch(mel.name, firmaName) || namesMatch(tr.melder, firmaName)) continue
                val b = evidenceOf("SEC Schedule 13G, ${tr.melder}", "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${tr.adsh.replace("-", "")}/", tr.tag)
                halter += holderWithPercent(normalizedFilerName(tr.melder), mel.prozent, mel.titel, b, false)
            }
        }
        // Schedule 13D: up to three filings per filer, the latest on top, the others as history
        val aktivisten = ArrayList<Struktur.Aktivist>()
        secSearchUrl(search13Url(cik, "SCHEDULE 13D,SCHEDULE 13D/A", ab, bis))?.let { such ->
            geprueft += "13D"
            val alle = StrukturRegeln.schedule13Hits(such, cik, alle = true)
            val je = alle.groupBy { it.cik }.values.sortedByDescending { l -> l.maxOf { it.tag } }.take(4)
            for (meldungen in je) {
                val verlauf = ArrayList<Struktur.Verlauf>()
                var melder = meldungen.first().melder
                var titel = ""
                for (tr in meldungen.sortedByDescending { it.tag }.take(3)) {
                    val xml = fetchSecText(SecBericht.filingArchiveUrl(cik, tr.adsh, "primary_doc.xml")) ?: continue
                    val mel = StrukturRegeln.parseSchedule13(xml) ?: continue
                    if (!StrukturRegeln.isSchedule13Match(mel, cik)) continue
                    if (namesMatch(mel.name, firmaName) || namesMatch(tr.melder, firmaName)) continue
                    if (titel.isEmpty()) titel = mel.titel
                    melder = tr.melder
                    val b = evidenceOf("SEC Schedule 13D, ${tr.melder} (${tr.tag})", "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${tr.adsh.replace("-", "")}/", tr.tag)
                    verlauf += Struktur.Verlauf(mel.ereignis.ifBlank { tr.tag }, mel.prozent, StrukturAktion.intentions(mel.zweck), b)
                }
                val p = verlauf.firstOrNull()?.prozent ?: continue
                val a = StrukturAktion.activistCase(melder, verlauf)
                val vorhanden = halter.indexOfFirst { namesMatch(it.name, melder) }
                if (a != null) aktivisten += a
                // Even a 13D filer without a read intention is a holder, just not an activist
                if (vorhanden >= 0) {
                    if (a != null) halter[vorhanden] = halter[vorhanden].copy(aktivist = true)
                } else halter += holderWithPercent(normalizedFilerName(melder), p, titel, verlauf.first().beleg, a != null)
            }
        }
        // Annual meeting: the two latest 8-Ks with Item 5.07
        val versammlungen = ArrayList<Struktur.Versammlung>()
        if (einr.isNotEmpty()) geprueft += "8K"
        for (e in einr.filter { it.form == "8-K" && it.items.split(',').any { i -> i.trim() == "5.07" } && it.doc.isNotBlank() }.sortedByDescending { it.tag }.take(2)) {
            val url = SecBericht.filingArchiveUrl(cik, e.acc, e.doc)
            val html = fetchSecDocument(url, 1_500_000L) { it.contains("</html", true) } ?: continue
            val bs = StrukturAktion.resolutions(html)
            if (bs.isEmpty()) continue
            versammlungen += Struktur.Versammlung(e.tag, bs, evidenceOf("SEC Form 8-K Item 5.07", url, e.tag))
        }
        return Struktur.Ergebnis(
            firma = companyNameFromSubmissions(subs).ifBlank { name }, gattungen = gattungen, halter = halter, belege = belege, flags = flags.toList(),
            stand = stand, versammlungen = versammlungen, aktivisten = aktivisten, geprueft = geprueft.toList(),
        )
    }

    // ------------------------------------------------------------ Level of a holder (expandable org chart)

    private val ebeneSperre = Mutex()
    private val ebenen = HashMap<String, HalterEbene?>()

    // One level below a holder from Wikidata (CC0): who owns it (owner P127 and parent P749), what else it holds (P1830)
    // and its subsidiaries (P355). Loaded only on expanding. qid: identifier of the entry, if known (always for entries of a
    // level), otherwise a search by name with a check that the hit looks like a company. A name appears once
    // per list, the holder itself never; stakes only from P1107 between 0 and 100 percent. null on network error (not remembered).
    suspend fun holderLevel(name: String, qid: String, sprache: String): HalterEbene? = ebeneSperre.withLock {
        val schluessel = qid.ifBlank { sprache + "|" + name.lowercase() }
        if (ebenen.containsKey(schluessel)) return@withLock ebenen[schluessel]
        val enc = { x: String -> java.net.URLEncoder.encode(x, "UTF-8") }
        var id = qid
        var eintrag: String? = null
        if (id.isBlank()) {
            val ids = FirmaWikidata.matchFor(netz.fetchWikiPage(FirmaWikidata.searchUrl(name, sprache, enc)) ?: return@withLock null).take(3)
            for (kandidat in ids) {
                val t = netz.fetchWikiPage(wikidataEntryUrl(kandidat)) ?: return@withLock null
                if (FirmaWikidata.firstCompanyMatch(t, listOf(kandidat)) != null) { id = kandidat; eintrag = t; break }
            }
        } else eintrag = netz.fetchWikiPage(wikidataEntryUrl(id)) ?: return@withLock null
        val angaben = eintrag?.let { NetzAuto.parseWikidata(it, id) }
        if (angaben == null) { ebenen[schluessel] = null; return@withLock null }
        val eigner = (angaben.eigentuemer + angaben.mutter).distinctBy { it.ziel }.take(6)
        val haelt = angaben.besitzt.distinctBy { it.ziel }.take(10)
        val toechter = angaben.toechter.distinctBy { it.ziel }.take(12)
        val alle = (eigner + haelt + toechter).map { it.ziel }.distinct()
        val namen: Map<String, String> = if (alle.isEmpty()) emptyMap() else FirmaWikidata.placeLabels(netz.fetchWikiPage(FirmaWikidata.entitiesUrl(alle, "labels", "$sprache|en")) ?: return@withLock null, sprache)
        val eigen = StrukturRegeln.holderKey(name)
        fun listOfItems(l: List<NetzAuto.WdVerweis>): List<EbeneEintrag> {
            val gesehen = HashSet<String>()
            return l.mapNotNull { v ->
                val n = namen[v.ziel]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val k = StrukturRegeln.holderKey(n)
                if (k.isEmpty() || k == eigen || !gesehen.add(k)) return@mapNotNull null
                EbeneEintrag(n, v.ziel, v.anteil?.takeIf { it > 0.0 && it <= 1.0 }?.times(100.0))
            }
        }
        val e = HalterEbene(id, listOfItems(eigner), listOfItems(haelt), listOfItems(toechter))
        ebenen[schluessel] = e
        e
    }

    // Owners from Wikidata (P127, share P1107), only with a label; capital only if Wikidata states a share
    private suspend fun wikidataHolders(name: String, sprache: String): List<Struktur.Halter>? {
        val enc = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
        val ids = FirmaWikidata.matchFor(netz.fetchWikiPage(FirmaWikidata.searchUrl(name, sprache, enc)) ?: return null).take(3)
        for (id in ids) {
            val eintrag = netz.fetchWikiPage(wikidataEntryUrl(id)) ?: continue
            if (FirmaWikidata.firstCompanyMatch(eintrag, listOf(id)) == null) continue
            val eigner = StrukturRegeln.wikidataOwners(eintrag, id).take(6)
            if (eigner.isEmpty()) return emptyList()
            val namen = netz.fetchWikiPage(FirmaWikidata.entitiesUrl(eigner.map { it.id }.distinct(), "labels", "$sprache|en"))?.let { FirmaWikidata.placeLabels(it, sprache) }.orEmpty()
            return eigner.mapNotNull { x ->
                val n = namen[x.id] ?: return@mapNotNull null
                Struktur.Halter(n, StrukturRegeln.holderType(n, app.tryfolio.engine.Runde9a.isCorporateEntity(n)), kapital = x.prozent)
            }
        }
        return emptyList()
    }
}

// Entry of a level below a holder: name, Wikidata identifier (for the next level) and share in percent if Wikidata states one
class EbeneEintrag(val name: String, val qid: String, val anteil: Double?)

// Level below a holder: owners and parent, further holdings, subsidiaries
class HalterEbene(val qid: String, val eigner: List<EbeneEintrag>, val haelt: List<EbeneEintrag>, val toechter: List<EbeneEintrag>) {
    val leer: Boolean get() = eigner.isEmpty() && haelt.isEmpty() && toechter.isEmpty()
}
