package app.tryfolio

import app.tryfolio.data.Lang
import app.tryfolio.engine.Konzern
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.FirmaGeschichte
import app.tryfolio.market.FirmaStandorte
import app.tryfolio.market.FirmaWikidata
import app.tryfolio.market.Gleif
import app.tryfolio.market.KonzernQuellen
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecInsider
import app.tryfolio.market.WikidataAnspruch
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// Connection of "Konzern und Leitung" (group and management) to network, settings and storage. Per security there is a small file on the device
// (valid for 14 days). Fetched only when the section is expanded: GLEIF (headquarters, direct subsidiaries, parent) and
// Wikidata (management, subsidiaries) without a key, SEC (Exhibit 21, Form 4) only with a contact address under Zugaenge, at most
// two fetches per second.

private val konzernApi by lazy { MarketApi() }
private val konzernSperre = Mutex()
private const val KONZERN_GUELTIG_MS = 14 * 86_400_000L
private const val KONZERN_SEC_PAUSE_MS = 500L

private fun AppState.groupStructureFile(symbol: String): SichereDatei {
    val ordner = File(store.ordner, "firma-konzern").apply { mkdirs() }
    val sprache = if (settingsFlow.value.sprache == Lang.DE) ".de" else ".en"
    // v3: deceased, departed and duplicate single offices (exactly one CEO) are removed from the management; older states no longer apply
    return SichereDatei(File(ordner, symbol.replace(Regex("[^A-Za-z0-9]"), "_") + sprache + ".v3.json"))
}

// What is known without a fetch (also expired); null without a stored state
fun AppState.storedGroupStructure(symbol: String): Konzern.Daten? =
    runCatching { Konzern.readFrom(groupStructureFile(symbol).readFrom().toString(Charsets.UTF_8)) }.getOrNull()

fun isGroupStructureFresh(d: Konzern.Daten?): Boolean = d != null && System.currentTimeMillis() - d.abgerufen < KONZERN_GUELTIG_MS

// Segments from the already stored annual report (the section Umsatzquellen loads it); without a fetch, empty without a state
suspend fun AppState.groupSegments(symbol: String): List<Konzern.Segment> = withContext(Dispatchers.IO) {
    val e = runCatching { firmenberichte.storedValue(symbol) }.getOrNull() ?: return@withContext emptyList()
    val b = e.bericht?.takeIf { e.status == SecBericht.Status.OK && it.segmenteStatus == 0 } ?: return@withContext emptyList()
    Konzern.topSegments(b.segmente.map { it.n to it.w })
}

// Load group and management: fresh state from disk, otherwise fetch. Without network the old state stays; null without both.
suspend fun AppState.loadGroupStructure(symbol: String, name: String): Konzern.Daten? = withContext(Dispatchers.IO) {
    val alt = storedGroupStructure(symbol)
    if (isGroupStructureFresh(alt)) return@withContext alt
    konzernSperre.withLock {
        storedGroupStructure(symbol)?.takeIf { isGroupStructureFresh(it) }?.let { return@withLock it }
        val neu = runCatching { fetchGroupStructure(symbol, name) }.getOrNull() ?: return@withLock alt
        runCatching { groupStructureFile(symbol).writeOut(Konzern.writeOut(neu).toByteArray(Charsets.UTF_8)) }
        neu
    }
}

// Statements that "Konzern und Leitung" reads from the company's Wikidata entry: CEO, chair, board, director, headquarters, country, subsidiaries
private val KONZERN_EIGENSCHAFTEN = listOf("P169", "P488", "P3320", "P1037", "P159", "P17", "P355")

// Whoever has died according to Wikidata no longer leads the company (former group heads often are in the board without an end date). Per person
// a small fetch (date of death P570), in succession. If a person cannot be checked, they only stay with a start of office.
// Up to four fetches at once instead of in succession (VW: more than 40 seconds with many persons in the board); the order stays.
private suspend fun livingPeople(personen: List<Konzern.Person>): List<Konzern.Person> = kotlinx.coroutines.coroutineScope {
    val gleichzeitig = kotlinx.coroutines.sync.Semaphore(4)
    personen.map { p ->
        async {
            if (p.qid.isBlank()) return@async p
            val antwort = gleichzeitig.withPermit {
                runCatching { konzernApi.buildRequest(WikidataAnspruch.addressFrom(p.qid, "P570"), max = WikidataAnspruch.MAX_BYTES).takeIf { it.ok }?.text }.getOrNull()
                    .also { delay(60) }
            }
            val tot = WikidataAnspruch.hasClaim(antwort, "P570")
            if (tot == true || (tot == null && p.seit.isBlank())) null else p
        }
    }.awaitAll().filterNotNull()
}

// Labels for Wikidata identifiers in the app's language, otherwise English
private suspend fun wikidataNames(ids: List<String>, sprache: String): Map<String, String> {
    val aus = HashMap<String, String>()
    for (teil in ids.chunked(50)) {
        val t = runCatching { konzernApi.buildRequest(FirmaWikidata.entitiesUrl(teil, "labels", "$sprache|en")).takeIf { it.ok }?.text }.getOrNull() ?: continue
        aus.putAll(FirmaWikidata.placeLabels(t, sprache))
        delay(100)
    }
    return aus
}

// null if no source was reachable (then nothing is stored); otherwise the data, even if nothing was found
private suspend fun AppState.fetchGroupStructure(symbol: String, name: String): Konzern.Daten? {
    val sprache = if (settingsFlow.value.sprache == Lang.DE) "de" else "en"
    val isin = isinFor(symbol)
    val kennung = SecInsider.identifierOf(settingsFlow.value.secKontakt)
    val geprueft = LinkedHashSet<String>()
    val quellen = LinkedHashSet<String>()
    var netz = false
    var land = ""
    var mutter = ""

    // GLEIF: headquarters of the company, direct subsidiaries and parent company
    var gleif = emptyList<Konzern.Tochter>()
    if (isin.length == 12) {
        geprueft += "GLEIF"
        val gk = mapOf("Accept" to "application/vnd.api+json")
        val satz = runCatching { konzernApi.buildRequest(Gleif.leiSearchUrl(isin), gk).takeIf { it.ok }?.text }.getOrNull()?.let { Gleif.parseLeiRecord(it) }
        if (satz != null) {
            netz = true
            land = satz.land.uppercase().takeIf { it.length == 2 }.orEmpty()
            Gleif.rememberCountry(isin, land)
            val liste = ArrayList<Konzern.Tochter>()
            var seite = 1
            var letzte = 1
            while (seite <= minOf(letzte, KonzernQuellen.GLEIF_SEITEN)) {
                val k = runCatching { konzernApi.buildRequest(KonzernQuellen.childrenUrl(satz.lei, seite), gk, max = 6_000_000).takeIf { it.ok }?.text }.getOrNull()
                    ?.let { KonzernQuellen.parseChildren(it, name) } ?: break
                liste += KonzernQuellen.childCompanies(k)
                letzte = k.letzteSeite
                seite++
                delay(150)
            }
            gleif = liste
            if (liste.isNotEmpty()) quellen += "GLEIF"
        }
        runCatching { parentCompany(symbol) }.getOrNull()?.let { m -> mutter = m.name; quellen += "GLEIF" }
    }

    // Wikidata: management (P169, P488, P3320, P1037) and subsidiaries (P355) with country
    var wdLeitung = emptyList<Konzern.Person>()
    var wdToechter = emptyList<Konzern.Tochter>()
    geprueft += "WIKIDATA"
    val qid = runCatching { companyWikidata(name) }.getOrNull()?.kennung?.takeIf { it.isNotBlank() }
    if (qid != null) {
        // Only the needed statements, individually and in succession (the whole entry of a large company has many megabytes and
        // filled the memory together with the other fetches)
        val claims = runCatching { WikidataAnspruch.loadFrom(qid, KONZERN_EIGENSCHAFTEN) { u -> konzernApi.buildRequest(u, max = WikidataAnspruch.MAX_BYTES).takeIf { it.ok }?.text } }.getOrNull()
        if (claims != null) {
            netz = true
            val leitung = KonzernQuellen.parseLeaders(claims)
            val toechter = KonzernQuellen.parseSubsidiaries(claims)
            val namen = wikidataNames((leitung.map { it.id } + toechter.map { it.id }).distinct(), sprache)
            wdLeitung = livingPeople(KonzernQuellen.personsOf(leitung, namen))
            val hq = FirmaGeschichte.statementsOf(claims, "P159").filter { it.ende == null }.firstNotNullOfOrNull { it.id }
            val eigenLand = FirmaGeschichte.statementsOf(claims, "P17").firstNotNullOfOrNull { it.id }
            val laender = wikidataCountries(listOfNotNull(hq, eigenLand) + toechter.map { it.id }, listOfNotNull(hq, eigenLand))
            wdToechter = KonzernQuellen.subsidiaryCounts(toechter, namen, laender)
            if (land.isBlank()) land = hq?.let { laender[it] } ?: eigenLand?.let { laender[it] }.orEmpty()
            if (wdLeitung.isNotEmpty() || wdToechter.isNotEmpty()) quellen += "WIKIDATA"
        }
    }
    if (land.isBlank() && isin.length >= 2 && isin.take(2).all { it in 'A'..'Z' }) land = isin.take(2).takeIf { it != "XS" && it != "EU" }.orEmpty()

    // SEC: Exhibit 21 of the annual report (subsidiaries with jurisdiction) and leadership from the insider filings
    var ex21 = emptyList<Konzern.Tochter>()
    var secPersonen = emptyList<Konzern.Person>()
    var ausgeschieden = emptyList<String>()
    if (kennung != null) {
        geprueft += "SEC"
        secPersonen = app.tryfolio.engine.Runde9a.cleanedSecCeo(KonzernQuellen.managementFromFilings(sec.value?.geschaefte.orEmpty(), symbol))
        // Departures from 8-K Item 5.02 filings (only what has already been read): person and day
        val abgaenge = app.tryfolio.market.AchtKAbruf.remembered(symbol)?.warnzeichen.orEmpty()
            .filter { it.art == app.tryfolio.market.AchtK.Art.FUEHRUNG && it.detail?.ereignis != null && !it.detail?.person.isNullOrBlank() }
            .map { it.detail!!.person to it.tag }
        ausgeschieden = KonzernQuellen.departedPersons(sec.value?.geschaefte.orEmpty(), symbol, abgaenge)
        if (secPersonen.isNotEmpty()) quellen += "SEC"
        val aufloeser = companyLocationResolver()
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        suspend fun fetchSecPage(url: String): String? {
            if (AbrufAblage.isBlocked("q:sec")) return null
            delay(KONZERN_SEC_PAUSE_MS)
            return runCatching { konzernApi.buildRequest(url, kopf, max = 3_000_000).takeIf { it.ok }?.text }.getOrNull()
        }
        val cik = companyCik(symbol, name) { fetchSecPage(it) }
        val subs = cik?.let { fetchSecPage(SecBericht.submissionsUrl(it)) }
        val jb = subs?.let { SecBericht.latestAnnualReport(it) }
        if (cik != null && jb != null) {
            val index = fetchSecPage(SecBericht.filingDirectoryUrl(cik, jb.acc))
            val datei = index?.let { FirmaStandorte.exhibitListFile(it, jb.form) }
            val dok = if (datei != null) fetchSecPage(SecBericht.filingArchiveUrl(cik, jb.acc, datei)) else null
            if (dok != null) {
                netz = true
                ex21 = FirmaStandorte.subsidiaryList(dok, aufloeser).map { Konzern.Tochter(it.name, it.a2) }
                if (ex21.isNotEmpty()) quellen += "SEC"
            }
        }
    }

    // German issuers do not file a Form 4: management board and supervisory board from the managers' transactions at BaFin (local state)
    if (isin.isNotBlank() && !isin.startsWith("US")) {
        val aus = KonzernQuellen.managementFromBafin(runCatching { loadBafin(netz = false) }.getOrNull()?.eigengeschaefte.orEmpty(), isin)
        if (aus.isNotEmpty()) {
            geprueft += "BAFIN"
            quellen += "BAFIN"
            secPersonen = secPersonen + aus.filter { p -> secPersonen.none { Konzern.isSamePerson(it.name, p.name) } }
        }
    }
    if (!netz && secPersonen.isEmpty()) return null
    val toechter = Konzern.mergeSubsidiaries(listOf(ex21, gleif, wdToechter), name, mutter)
    return Konzern.Daten(
        abgerufen = System.currentTimeMillis(), land = land, mutter = mutter,
        leitung = app.tryfolio.engine.Runde9a.exactlyOneCeo(
            Konzern.mergePeople(app.tryfolio.engine.Runde9a.reconcileLeadership(wdLeitung, secPersonen, ausgeschieden), secPersonen),
        ), toechter = toechter,
        quellen = quellen.toList(), geprueft = geprueft.toList(),
    )
}

// Ticker symbols of listed subsidiaries and the parent: catalog security with the same name (without legal form), otherwise the
// symbol of the Wikidata statement, as far as the catalog knows it. Only unambiguous hits.
fun subsidiaryTickers(toechter: List<Konzern.Tochter>, eigenes: String): Map<String, String> {
    val katalog = app.tryfolio.market.Symbols.allOf().filter { it.type == app.tryfolio.data.AssetType.STOCK }
    val nachName = katalog.groupBy { Konzern.keyOf(it.name) }.filterKeys { it.isNotEmpty() }
    val aus = HashMap<String, String>()
    for (t in toechter) {
        val treffer = nachName[Konzern.keyOf(t.name)]?.map { it.symbol }?.distinct().orEmpty()
        val k = treffer.singleOrNull() ?: t.kuerzel.takeIf { it.isNotBlank() && katalog.any { c -> c.symbol.equals(it, true) } }
        if (k != null && !k.equals(eigenes, true)) aus[t.name] = k
    }
    return aus
}
