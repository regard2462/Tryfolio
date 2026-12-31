package app.tryfolio

import app.tryfolio.data.AssetType
import app.tryfolio.engine.Lieferketten
import app.tryfolio.engine.Netz
import app.tryfolio.engine.NetzZulieferer
import app.tryfolio.engine.Rohstoffprofil
import app.tryfolio.market.Behoerden
import app.tryfolio.market.FirmaWikidata
import app.tryfolio.market.Gleif
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NetzAuto
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// [0.79] Automatic edges per company for the interconnections. Loaded only when the card is expanded and when a node is extended,
// never when the page is opened: SEC (major customers from the existing company report, Exhibit 21, Form 4, competitors in the
// annual report), holders from the service for owners and rights, GLEIF (parent, subsidiaries), Wikidata (parent, subsidiaries,
// holdings, board) and USAspending (grants, loans; request and reader in Behoerden). Results of other building blocks
// (company report, parent company, structure) are reused. Per node 14 days on the device; if a source has failed,
// the state is valid for only one day. The SEC gets at most two fetches per second.

@Serializable
private class NetzEintrag(val t: Long = 0L, val j: String = "", val v: Int = 0)

@Serializable
private class NetzDatei(val werte: Map<String, NetzEintrag> = emptyMap())

private val netzJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val netzDateiSperre = Mutex()
private val netzKnotenSperren = ConcurrentHashMap<String, Mutex>()
private const val NETZ_DATEI = "netz_auto.json"
private const val NETZ_TAGE_MS = 14L * 86_400_000L
private const val NETZ_TAG_MS = 86_400_000L
private const val NETZ_MAX = 150
private const val NETZ_SEC_PAUSE_MS = 500L
private const val NETZ_DIREKTOREN = 5

// State since 0.80: names in foreign script are already replaced. Older entries with such names are fetched anew.
// State 3 (0.88): the company's holdings from Schedule 13D and 13G are included; older entries are fetched anew immediately.
private const val NETZ_STAND = 3

private fun NetzEintrag.freshOne(jetzt: Long): Boolean =
    jetzt - t < NETZ_TAGE_MS && v >= NETZ_STAND

private fun AppState.networkFile(): SichereDatei = SichereDatei(File(store.ordner, NETZ_DATEI))

private fun AppState.readNetworkCache(): MutableMap<String, NetzEintrag> =
    runCatching { netzJson.decodeFromString(NetzDatei.serializer(), networkFile().readFrom().toString(Charsets.UTF_8)).werte.toMutableMap() }.getOrDefault(mutableMapOf())

private suspend fun AppState.saveNetworkEntry(k: String, e: NetzEintrag) = netzDateiSperre.withLock {
    val m = readNetworkCache()
    m[k] = e
    if (m.size > NETZ_MAX) m.entries.sortedBy { it.value.t }.take(m.size - NETZ_MAX).forEach { m.remove(it.key) }
    runCatching { networkFile().writeOut(netzJson.encodeToString(NetzDatei.serializer(), NetzDatei(m)).toByteArray(Charsets.UTF_8)) }
}

// Stored state of a node (without fetch, without lock); null without an entry
suspend fun AppState.storedNetwork(k: Netz.Knoten, graph: Netz.Graph): NetzAuto.Zusatz? = withContext(Dispatchers.IO) {
    readNetworkCache()[k.id]?.let { (NetzAuto.readFrom(it.j, graph) ?: NetzAuto.LEER) + networkSuppliers(k, graph) }
}

// Suppliers backwards and named customers from the shipped file (SEC annual reports); without a fetch, never in the cache
private fun networkSuppliers(k: Netz.Knoten, graph: Netz.Graph): NetzAuto.Zusatz {
    val katalog = Symbols.allOf().filter { it.type == AssetType.STOCK }.map { it.name to it.symbol }
    val xbrl = NetzZulieferer.eingebaut?.let { d -> runCatching { NetzAuto.supplierEdges(k, d, katalog, graph) }.getOrDefault(NetzAuto.LEER) } ?: NetzAuto.LEER
    return xbrl + networkSupplyChains(k, graph, katalog)
}

// Customers and suppliers according to 10-K (shipped file, SAMPOQ), own mentions and mentions by other companies
private fun networkSupplyChains(k: Netz.Knoten, graph: Netz.Graph, katalog: List<Pair<String, String>>): NetzAuto.Zusatz {
    val d = Lieferketten.eingebaut ?: return NetzAuto.LEER
    val namen = HashMap<String, String>()
    for ((name, symbol) in katalog) namen.putIfAbsent(Netz.symbolKey(symbol), name)
    return runCatching { Lieferketten.extrasOf(k, d, graph, namen) }.getOrDefault(NetzAuto.LEER)
}

// Without network: major customers from the already stored company report (the section Umsatzquellen loads it). This way the
// card appears for stocks with details on major customers without the page fetching anything.
suspend fun AppState.lightNetwork(k: Netz.Knoten, graph: Netz.Graph): NetzAuto.Zusatz = withContext(Dispatchers.IO) {
    val lokal = networkSuppliers(k, graph)
    val symbol = k.symbol ?: return@withContext lokal
    val e = runCatching { firmenberichte.storedValue(symbol) }.getOrNull() ?: return@withContext lokal
    val b = e.bericht?.takeIf { e.status == SecBericht.Status.OK } ?: return@withContext lokal
    val ein = runCatching { firmenberichte.filingSourceText(symbol) }.getOrNull() ?: return@withContext lokal
    NetzAuto.customerLinks(k, b, graph, NetzAuto.filingIndexUrl(ein.first, ein.second), LocalDate.now().toString()) + lokal
}

// Filings for a node; fresh stored state first, otherwise fetch (locked per node, other nodes do not wait).
// Failure without a stored state returns empty and stores nothing.
suspend fun AppState.autoNetwork(k: Netz.Knoten, graph: Netz.Graph): NetzAuto.Zusatz = withContext(Dispatchers.IO) {
    fetchedNetwork(k, graph) + networkSuppliers(k, graph)
}

private suspend fun AppState.fetchedNetwork(k: Netz.Knoten, graph: Netz.Graph): NetzAuto.Zusatz = withContext(Dispatchers.IO) {
    val jetzt = System.currentTimeMillis()
    val alt = readNetworkCache()[k.id]
    if (alt != null && alt.freshOne(jetzt)) return@withContext NetzAuto.readFrom(alt.j, graph) ?: NetzAuto.LEER
    netzKnotenSperren.getOrPut(k.id) { Mutex() }.withLock {
        val erneut = readNetworkCache()[k.id]
        if (erneut != null && erneut.freshOne(System.currentTimeMillis())) return@withLock NetzAuto.readFrom(erneut.j, graph) ?: NetzAuto.LEER
        val z = Zaehler()
        val neu = runCatching { fetchNetwork(k, graph, z) }.getOrNull()
        if (neu == null) return@withLock alt?.let { NetzAuto.readFrom(it.j, graph) } ?: NetzAuto.LEER
        val ids = neu.kanten.flatMap { listOf(it.von, it.nach) }.toSet()
        val noetig = graph.knoten.values.filter { it.id in ids } + k
        // A failed source counts as done for only one day
        val t = if (z.fehler > 0) jetzt - NETZ_TAGE_MS + NETZ_TAG_MS else jetzt
        saveNetworkEntry(k.id, NetzEintrag(t, if (neu.leer) "" else NetzAuto.writeOut(neu, noetig), NETZ_STAND))
        neu
    }
}

private class Zaehler { var abrufe = 0; var fehler = 0; var letzterSec = 0L }

private suspend fun MarketApi.fetchOrGet(z: Zaehler, url: String, kopf: Map<String, String>, sec: Boolean, max: Int = 8_000_000): String? {
    if (sec) {
        val warten = NETZ_SEC_PAUSE_MS - (System.currentTimeMillis() - z.letzterSec)
        if (warten > 0) delay(warten)
        z.letzterSec = System.currentTimeMillis()
    }
    z.abrufe++
    val t = runCatching { buildRequest(url, kopf, max = max).takeIf { it.ok }?.text }.getOrNull()
    if (t == null) z.fehler++
    return t
}

private suspend fun AppState.fetchNetwork(k: Netz.Knoten, graph: Netz.Graph, z: Zaehler): NetzAuto.Zusatz? {
    val heute = LocalDate.now()
    val stand = heute.toString()
    val api = MarketApi()
    val kontakt = SecInsider.identifierOf(settingsFlow.value.secKontakt)
    val secKopf = kontakt?.let { mapOf("User-Agent" to it, "Accept" to "application/json") }
    val symbol = k.symbol
    var halter = NetzAuto.LEER
    var kunden = NetzAuto.LEER
    var gleif = NetzAuto.LEER
    var wikidata = NetzAuto.LEER
    var ex21 = NetzAuto.LEER
    var wettbewerb = NetzAuto.LEER
    var mandate = NetzAuto.LEER
    var staat = NetzAuto.LEER

    // Holders: the same service as "Eigentuemer und Rechte", no own fetch of the filings above 5 %
    if (symbol != null && k.typ == Netz.Typ.FIRMA) {
        val e = runCatching { ownershipStructure(symbol, k.name) }.getOrNull()
        if (e != null) halter = NetzAuto.holdersOf(k, e, graph, stand)
    }

    // [0.88] Holdings of the company in other companies according to its own filings (Schedule 13D and 13G), from the same fetch
    // as the stock's page (card of Form 144 and Schedule 13)
    var beteiligt = NetzAuto.LEER
    if (symbol != null && k.typ == Netz.Typ.FIRMA && kontakt != null) {
        runCatching { loadSecForms(symbol) }
        beteiligt = NetzAuto.shareholdingLinks(k, secFormen.value[symbol], graph, stand)
    }

    // SEC: company report (existing, cache of one week), Exhibit 21, Form 4, competitors
    if (secKopf != null && symbol != null && k.typ == Netz.Typ.FIRMA) {
        val agent = secKopf.getValue("User-Agent")
        val xmlKopf = mapOf("User-Agent" to agent, "Accept" to "application/xml, text/xml, */*")
        val bericht = companyReport(symbol, k.name)
        val ein = firmenberichte.filingSourceText(symbol)
        val cik = k.cik ?: ein?.first
        val acc = ein?.second
        val b = bericht.bericht
        if (ein != null && bericht.status == SecBericht.Status.OK && b != null) {
            kunden = NetzAuto.customerLinks(k, b, graph, NetzAuto.filingIndexUrl(ein.first, ein.second), stand)
        }
        if (cik != null) {
            // Board members (Form 4, role Director), at most five reporting persons
            val f4 = api.fetchOrGet(z, NetzAuto.form4SearchUrl(cik, heute.minusYears(1).toString(), stand), secKopf, true)
            if (f4 != null) {
                val liste = ArrayList<Triple<NetzAuto.Form4Treffer, NetzAuto.Direktor, String>>()
                for (t in NetzAuto.form4Hits(f4, cik, NETZ_DIREKTOREN)) {
                    val url = NetzAuto.form4DocumentUrl(cik, t)
                    val xml = api.fetchOrGet(z, url, xmlKopf, true, 1_000_000) ?: continue
                    NetzAuto.parseDirector(xml)?.let { liste += Triple(t, it, url) }
                }
                mandate = NetzAuto.directorLinks(k, liste, graph, stand)
            }
        }
        if (cik != null && acc != null) {
            // Annual report: Exhibit 21 (subsidiary list) and section Competition
            val subs = api.fetchOrGet(z, SecBericht.submissionsUrl(cik), secKopf, true)
            if (subs != null) {
                val index = api.fetchOrGet(z, SecBericht.filingDirectoryUrl(cik, acc), secKopf, true)
                val datei = index?.let { NetzAuto.exhibit21File(it) }
                if (datei != null) {
                    val adresse = SecBericht.filingArchiveUrl(cik, acc, datei)
                    val html = api.fetchOrGet(z, adresse, mapOf("User-Agent" to agent, "Accept" to "text/html, */*"), true, 3_000_000)
                    if (html != null) ex21 = NetzAuto.exhibit21(k, NetzAuto.exhibit21Names(html), adresse, graph, stand)
                }
                val haupt = SecBericht.mainDocument(subs, acc)
                if (haupt != null) {
                    val adresse = SecBericht.filingArchiveUrl(cik, acc, haupt.datei)
                    delay(NETZ_SEC_PAUSE_MS)
                    z.abrufe++
                    val text = runCatching { api.streamOf(adresse, mapOf("User-Agent" to agent, "Accept" to "text/html, */*")) { SecBericht.readTextSection(it) } }.getOrNull()
                    if (text == null) z.fehler++
                    else {
                        val katalog = Symbols.allOf().filter { it.type == AssetType.STOCK }.map { it.name to it.symbol }
                        val abschnitt = NetzAuto.competitionSection(Rohstoffprofil.toPlainText(text))
                        wettbewerb = NetzAuto.competitorEdges(k, abschnitt, graph, katalog, adresse, stand)
                    }
                }
            }
        }
        // Federal grants and loans (USAspending, without a key): request and reader like the government contracts
        if (cik != null) {
            val antworten = ArrayList<String>()
            for (codes in Behoerden.ZUSCHUSS_GRUPPEN) {
                z.abrufe++
                val body = Behoerden.grantListBody(k.name, codes, "2015-10-01", stand)
                val t = runCatching { api.buildRequest("${Behoerden.USA}/search/spending_by_award/", mapOf("Accept" to "application/json"), methode = "POST", json = body).takeIf { it.ok }?.text }.getOrNull()
                if (t == null) z.fehler++ else antworten += t
            }
            staat = NetzAuto.grantLinks(k, antworten, graph, stand)
        }
    }

    // GLEIF: parent from the existing building block (cache of one month), subsidiaries new
    val isin = symbol?.let { isinFor(it) }.orEmpty()
    if (isin.length == 12 && k.typ == Netz.Typ.FIRMA) {
        val kopf = mapOf("Accept" to "application/vnd.api+json")
        val satz = api.fetchOrGet(z, Gleif.leiSearchUrl(isin), kopf, false)?.let { Gleif.parseLeiRecord(it) }
        if (satz != null) {
            val mutter = parentCompany(symbol!!)
            val kinder = api.fetchOrGet(z, NetzAuto.gleifChildrenUrl(satz.lei), kopf, false)?.let { NetzAuto.parseGleifList(it) }.orEmpty()
            gleif = NetzAuto.withLatinNames(NetzAuto.fetchGleif(k, satz.lei, mutter, kinder, graph, stand)) { n -> networkLatinName(n, api) }
        }
    }

    // Wikidata (CC0): parent, subsidiaries, holdings, board; owners are delivered by the service for owners and rights
    if (k.typ == Netz.Typ.FIRMA) {
        val kopfWd = mapOf("Accept" to "application/json")
        val kandidaten = k.wikidata?.let { listOf(it) }
            ?: api.fetchOrGet(z, FirmaWikidata.searchUrl(k.name, "en") { java.net.URLEncoder.encode(it, "UTF-8") }, kopfWd, false)?.let { FirmaWikidata.matchFor(it).take(2) }.orEmpty()
        for (q in kandidaten) {
            val text = api.fetchOrGet(z, NetzAuto.wikidataUrl(q), kopfWd, false) ?: continue
            if (FirmaWikidata.firstCompanyMatch(text, listOf(q)) == null) continue
            val angaben = NetzAuto.parseWikidata(text, q) ?: continue
            val ids = angaben.ids.take(50)
            if (ids.isEmpty()) break
            val deutsch = app.tryfolio.i18n.I18n.locale.language == "de"
            val namen = api.fetchOrGet(z, FirmaWikidata.entitiesUrl(ids, "labels", if (deutsch) "de|en" else "en"), kopfWd, false)
                ?.let { FirmaWikidata.placeLabels(it, if (deutsch) "de" else "en") }.orEmpty()
            wikidata = NetzAuto.wikidata(k, q, angaben, namen, graph, stand)
            break
        }
    }

    // The same subsidiary from several sources: GLEIF before Exhibit 21 before Wikidata, each name once
    val bekannt = HashSet<String>()
    fun withoutKnownNodes(zu: NetzAuto.Zusatz): NetzAuto.Zusatz {
        val ausNamen = zu.knoten.filter { Netz.fullCompanyName(it.name).let { n -> n.isNotEmpty() && n in bekannt } }.map { it.id }.toSet()
        val neu = NetzAuto.Zusatz(
            zu.knoten.filter { it.id !in ausNamen },
            zu.kanten.filter { e -> e.von !in ausNamen && e.nach !in ausNamen },
        )
        neu.knoten.forEach { n -> Netz.fullCompanyName(n.name).takeIf { it.isNotEmpty() }?.let { bekannt += it } }
        return neu
    }
    gleif.knoten.forEach { n -> Netz.fullCompanyName(n.name).takeIf { it.isNotEmpty() }?.let { bekannt += it } }
    val ex21Neu = withoutKnownNodes(ex21)
    val wikidataNeu = withoutKnownNodes(NetzAuto.withoutDuplicateMandates(k, mandate, wikidata, graph))
    val alle = halter + kunden + gleif + ex21Neu + wettbewerb + mandate + staat + wikidataNeu + beteiligt
    // Nothing reached and only errors: no stored state (the next call tries again)
    if (alle.leer && z.fehler > 0 && z.fehler >= z.abrufe) return null
    return alle
}
