package app.tryfolio.market

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

// Loads a company's government data and remembers it: live fetches for six hours in memory, bundled
// files once per session. Each fetch returns null without an answer; the page then omits the line.
class BehoerdenRepository(private val api: MarketApi, private val kontingent: Abrufkontingent) {

    private val gemerkt = ConcurrentHashMap<String, Pair<Long, Any?>>()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> rememberIt(schluessel: String, ms: Long = 6 * 3_600_000L, laden: suspend () -> T?): T? {
        gemerkt[schluessel]?.takeIf { System.currentTimeMillis() - it.first < ms }?.let { return it.second as T? }
        val v = runCatching { laden() }.getOrNull()
        if (v != null) gemerkt[schluessel] = System.currentTimeMillis() to v
        return v
    }

    val lobbying: Behoerden.LobbyingDatei? by lazy {
        runCatching { Behoerden.parseLobbying(Daten.text("behoerden/lobbying.json")) }.getOrNull()
    }

    val lobbyWelt: LobbyWelt.Datei? by lazy {
        runCatching { LobbyWelt.readFrom(app.tryfolio.plattform.Plattform.asset("behoerden/lobby_welt.json").decodeToString()) }.getOrNull()
    }

    val entlassungen: Behoerden.EntlassungDatei? by lazy {
        runCatching { Behoerden.parseLayoffs(Daten.text("behoerden/entlassungen.json")) }.getOrNull()
    }

    private fun heute() = LocalDate.now(ZoneOffset.UTC)

    // Obligations per fiscal year (1 October to 30 September) and the largest contracts of the last twelve
    // months, only from recipients whose name matches the company.
    data class Auftraege(val jahre: List<Pair<Int, Double>>, val groesste: List<Behoerden.Auftrag>)

    suspend fun governmentContracts(name: String): Auftraege? = rememberIt("usa|$name") {
        val h = heute()
        val stamm = Behoerden.stemOf(name)
        val laufend = if (h.monthValue >= 10) h.year + 1 else h.year
        val jahre = kotlinx.coroutines.coroutineScope {
            (laufend - 3..laufend).map { fj ->
                async {
                    val a = api.buildRequest("${Behoerden.USA}/search/spending_by_category/recipient/", json = Behoerden.contractRecipientsBody(name, "${fj - 1}-10-01", "$fj-09-30"))
                    if (!a.ok) null else fj to Behoerden.parseContractRecipients(a.text!!).filter { Behoerden.matchesRecipient(it.first, stamm) }.sumOf { it.second }
                }
            }.awaitAll()
        }
        if (jahre.any { it == null }) return@rememberIt null
        val liste = api.buildRequest("${Behoerden.USA}/search/spending_by_award/", json = Behoerden.contractListBody(name, h.minusYears(1).toString(), h.toString()))
            .takeIf { it.ok }?.text?.let { Behoerden.parseContractList(it) }.orEmpty().filter { Behoerden.matchesRecipient(it.empfaenger, stamm) }
        val j = jahre.filterNotNull()
        if (j.all { it.second == 0.0 } && liste.isEmpty()) null else Auftraege(j, liste)
    }

    // Public money (block „Unternehmen“): contracts, grants and loans from USAspending, TED and Contracts Finder including
    // the EU budget, remembered for six hours; null without an answer from the online sources.
    suspend fun stateMoneyStatements(symbol: String, namen: List<String>): StaatsgeldAbruf.Ergebnis? {
        val r = rememberIt("sg|$symbol") { StaatsgeldAbruf.loadFrom(api, symbol, namen, heute()) }
        // A result that was missing a source is not remembered
        if (r != null && r.unvollstaendig) gemerkt.remove("sg|$symbol")
        return r
    }

    data class Leerverkauf(val tage: List<Behoerden.LeerTag>, val bestand: List<Behoerden.LeerBestand>)

    // FINRA only with one's own access (5.94): token per client ID, remembered for at most 30 minutes, as FINRA recommends.
    private var finraToken: Triple<String, String, Long>? = null
    private val finraSperre = kotlinx.coroutines.sync.Mutex()

    // Latest message on the FINRA access for the page „Zugänge“ (rejected or limit), otherwise null.
    @Volatile var finraMeldung: String? = null
        private set

    private suspend fun finraHeaders(id: String, secret: String): Map<String, String>? {
        if (id.isBlank() || secret.isBlank()) return null
        val jetzt = System.currentTimeMillis()
        val t = finraSperre.withLock {
            finraToken?.takeIf { it.first == id && jetzt < it.third }?.second ?: run {
                if (!kontingent.allowed(Abrufkontingent.FINRA)) { finraMeldung = NewsRepository.LIMIT; return@withLock null }
                kontingent.bookEntry(Abrufkontingent.FINRA)
                val a = api.buildRequest(Finra.TOKEN, Finra.tokenHeaders(id, secret), methode = "POST")
                if (a.code == 400 || a.code == 401 || a.code == 403) { finraMeldung = NewsRepository.SCHLUESSEL; return@withLock null }
                val neu = a.takeIf { it.ok }?.text?.let { Finra.parseToken(it) } ?: return@withLock null
                finraMeldung = null
                finraToken = Triple(id, neu.first, jetzt + minOf(neu.second * 1000 - 60_000L, 30 * 60_000L).coerceAtLeast(60_000L))
                neu.first
            }
        } ?: return null
        return mapOf("Accept" to "application/json", "Authorization" to "Bearer $t")
    }

    private suspend fun fetchFinra(datensatz: String, koerper: String, kopf: Map<String, String>): String? {
        if (!kontingent.allowed(Abrufkontingent.FINRA)) { finraMeldung = NewsRepository.LIMIT; return null }
        kontingent.bookEntry(Abrufkontingent.FINRA)
        val a = api.buildRequest("${Behoerden.FINRA}/$datensatz", kopf, json = koerper)
        if (a.code == 401) finraToken = null
        if (a.code == 429) { kontingent.markExhausted(Abrufkontingent.FINRA); finraMeldung = NewsRepository.LIMIT }
        return a.takeIf { it.ok }?.text
    }

    suspend fun shortSaleData(symbol: String, id: String, secret: String): Leerverkauf? = rememberIt("finra|$symbol") {
        val kopf = finraHeaders(id, secret) ?: return@rememberIt null
        val h = heute()
        val tage = fetchFinra("regShoDaily", Behoerden.shortVolumeBody(Finra.tickerOf(symbol), h.minusDays(45).toString(), h.toString()), kopf)
            ?.let { Behoerden.parseShortVolume(it) }.orEmpty()
        val bestand = fetchFinra("consolidatedShortInterest", Behoerden.shortInterestBody(Finra.tickerOf(symbol), h.minusYears(3).toString(), h.toString()), kopf)
            ?.let { Behoerden.parseShortInterest(it) }.orEmpty()
        if (tage.isEmpty() && bestand.isEmpty()) null else Leerverkauf(tage, bestand)
    }

    // Trading via alternative trading systems (ATS, „Dark Pools“) per week, about half a year, plus the
    // platforms of the latest week. FINRA publishes with a delay of two (Tier 1) or four weeks (Tier 2).
    data class DarkPool(val wochen: List<Finra.AtsWoche>, val plaetze: List<Finra.AtsPlatz>, val stufe: String?)

    suspend fun darkPool(symbol: String, id: String, secret: String): DarkPool? = rememberIt("ats|$symbol", 12 * 3_600_000L) {
        val kopf = finraHeaders(id, secret) ?: return@rememberIt null
        val h = heute()
        val text = fetchFinra("weeklySummary", Finra.atsBody(symbol, Finra.ATS_WERT, h.minusWeeks(30).toString(), h.toString()), kopf) ?: return@rememberIt null
        val wochen = Finra.parseAtsWeeks(text)
        val letzte = wochen.lastOrNull()?.woche ?: return@rememberIt null
        val stufe = Regex("\"tierIdentifier\"\\s*:\\s*\"(T1|T2)\"", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.uppercase()
        val plaetze = fetchFinra("weeklySummary", Finra.atsBody(symbol, Finra.ATS_WERT_PLATZ, letzte, letzte), kopf)
            ?.let { Finra.parseAtsVenues(it, letzte) }.orEmpty()
        DarkPool(wochen, plaetze, stufe)
    }

    data class Spenden(val pac: Behoerden.Pac, val summen: Behoerden.PacSummen?, val empfaenger: List<Pair<String, Double>>, val zyklus: Int)

    // FEC cycle: two years up to the even election year.
    private fun electionCycleStats(): Int = heute().year.let { if (it % 2 == 0) it else it + 1 }

    // Without a result also with the DEMO_KEY, remember a result (null is not remembered), so that the limit of 30
    // queries per hour does not get stuck on a company without a PAC.
    private val ohnePac = ConcurrentHashMap<String, Long>()

    // A fetch within the quota; null if it is exhausted.
    private suspend fun countedIndicators(gruppe: String, url: String, kopf: Map<String, String> = emptyMap()): String? {
        if (!kontingent.allowed(gruppe)) return null
        kontingent.bookEntry(gruppe)
        val a = api.buildRequest(url, kopf)
        if (a.code == 429) {
            kontingent.markExhausted(gruppe)
            if (gruppe == Abrufkontingent.FEC_DEMO || gruppe == Abrufkontingent.FEC) fecGesperrt = true
        } else if (a.ok && (gruppe == Abrufkontingent.FEC_DEMO || gruppe == Abrufkontingent.FEC)) fecGesperrt = false
        return a.takeIf { it.ok }?.text
    }

    // The FEC's last answer was „too many requests“ (common with the shared test key).
    @Volatile var fecGesperrt: Boolean = false
        private set

    suspend fun donationsFor(name: String, schluessel: String): Spenden? {
        val k = schluessel.trim().ifBlank { Behoerden.DEMO }
        val gruppe = if (schluessel.isBlank()) Abrufkontingent.FEC_DEMO else Abrufkontingent.FEC
        val stamm = Behoerden.stemOf(name)
        ohnePac[stamm]?.takeIf { System.currentTimeMillis() - it < 24 * 3_600_000L }?.let { return null }
        if (!kontingent.allowed(gruppe)) { fecGesperrt = true; return null }
        // If a query failed after the search, the result applies only to this display
        var teil: Spenden? = null
        return rememberIt("fec|$stamm", 24 * 3_600_000L) {
            // "No PAC" is only certain after an answer, not after a network error
            val suche = countedIndicators(gruppe, Behoerden.pacSearchUrl(stamm, k)) ?: return@rememberIt null
            val pac = Behoerden.parsePac(suche) { Behoerden.stemOf(it).startsWith(stamm) }
            if (pac == null) { ohnePac[stamm] = System.currentTimeMillis(); return@rememberIt null }
            var luecke = false
            suspend fun <T> readFrom(url: String, f: (String) -> T?): T? = countedIndicators(gruppe, url).let { t -> if (t == null) { luecke = true; null } else f(t) }
            var z = electionCycleStats()
            var summen = readFrom(Behoerden.pacTotalsUrl(pac.id, z, k)) { Behoerden.parsePacTotals(it) }
            // At the start of a cycle the previous one is more informative
            if (!luecke && (summen == null || summen.einnahmen <= 0)) {
                z -= 2
                summen = readFrom(Behoerden.pacTotalsUrl(pac.id, z, k)) { Behoerden.parsePacTotals(it) }
            }
            val empfaenger = readFrom(Behoerden.pacRecipientsUrl(pac.id, z, k)) { Behoerden.parsePacRecipients(it) }.orEmpty()
            Spenden(pac, summen, empfaenger, z).let { if (luecke) { teil = it; null } else it }
        } ?: teil
    }

    // Fetch from the USPTO within the quota (one fetch at a time); null if it is exhausted
    private suspend fun uspto(url: String, schluessel: String): MarketApi.Antwort? {
        if (!kontingent.allowed(Abrufkontingent.USPTO)) return null
        kontingent.bookEntry(Abrufkontingent.USPTO)
        val a = api.buildRequest(url, mapOf("X-API-KEY" to schluessel.trim()))
        if (a.code == 429) kontingent.markExhausted(Abrufkontingent.USPTO)
        return a
    }

    // Patents, stage 1: applicant names of the company (only unambiguous ones), remembered for seven days. Empty without a hit, null without an answer.
    suspend fun patentAssigneeNames(firma: List<String>, schluessel: String): List<String>? {
        if (schluessel.isBlank() || firma.isEmpty()) return null
        val w = FirmaPatente.searchWords(firma.first())
        val h = heute()
        val url = FirmaPatente.assigneeNamesUrl(w, h.year - FirmaPatente.JAHRE, h.year) ?: return null
        return rememberIt("pn|${w.joinToString(" ")}", 7 * 24 * 3_600_000L) {
            val a = uspto(url, schluessel) ?: return@rememberIt null
            if (a.code == 404) return@rememberIt emptyList<String>()
            if (!a.ok) return@rememberIt null
            FirmaPatente.ownNames(FirmaPatente.parseFacets(a.text!!), FirmaName.keyOf(firma))
        }
    }

    // Patents, stage 2: granted patents of the names in a calendar year; 404 means no hits. Past years remembered
    // for a day, the previous year for six hours.
    suspend fun patentsInYear(namen: List<String>, jahr: Int, schluessel: String): Int? {
        if (schluessel.isBlank() || namen.isEmpty()) return null
        return rememberIt("pj|${namen.joinToString("|")}|$jahr", if (jahr < heute().year - 1) 24 * 3_600_000L else 6 * 3_600_000L) {
            val a = uspto(FirmaPatente.patentYearUrl(namen, jahr), schluessel) ?: return@rememberIt null
            if (a.code == 404) 0 else if (a.ok) FirmaPatente.parseNumberInput(a.text!!) else null
        }
    }

    // Patents, stage 3: CPC classes of the latest patents (sample), remembered for seven days
    suspend fun patentFields(namen: List<String>, schluessel: String): FirmaPatente.Felder? {
        if (schluessel.isBlank() || namen.isEmpty()) return null
        val h = heute()
        return rememberIt("pf|${namen.joinToString("|")}", 7 * 24 * 3_600_000L) {
            val a = uspto(FirmaPatente.patentFieldsUrl(namen, h.year - 3, h.year), schluessel) ?: return@rememberIt null
            if (!a.ok) null else FirmaPatente.parsePatentFields(a.text!!)
        }
    }
}
