package app.tryfolio.market

import app.tryfolio.engine.BranchenPeer
import app.tryfolio.engine.BranchenPeer.Eingabe
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// Fetch of the sector comparison (0.87): the company's SIC industry (data.sec.gov/submissions), companies of the industry (SEC list by SIC),
// metrics of all US companies for the year (data.sec.gov/api/xbrl/frames) and prices of the peer companies (Yahoo, one fetch per 100
// tickers). The computation is in engine/BranchenPeer.kt. Only companies with a ticker and reports in US dollars at the SEC.
// Cache: identifier for the ticker 90 days, the company's industry 60 days, list per four-digit SIC code 14 days, table of the
// peer companies 7 days (on the device, via MarketRepository.storeData), plus the result in memory. Without an answer or with 403 and 429
// the fetch aborts (null) and tries again only after a pause.
object BranchenPeerAbruf {

    // Access to the device's storage: lesen delivers text and fetch time, schreiben stores it.
    class Ablage(val lesen: (String) -> Pair<Long, String>?, val schreiben: (String, String) -> Unit) {
        companion object {
            val KEINE = Ablage({ null }, { _, _ -> })
        }
    }

    private const val STUNDE = 3_600_000L
    private const val TAG = 24 * STUNDE
    private const val PAUSE_MS = 250L

    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, BranchenPeer.Ergebnis?>>()
    @Volatile private var kuerzelText: String? = null
    @Volatile private var pauseBis = 0L

    private fun nowValue() = System.currentTimeMillis()

    // Mapping of identifier to SIC from the data package; null if the file is missing or incomplete. Read once.
    @Volatile private var zuordnungGelesen = false
    @Volatile private var zuordnung: BranchenPeer.SicZuordnung? = null
    internal fun sicMapping(): BranchenPeer.SicZuordnung? {
        if (!zuordnungGelesen) synchronized(this) {
            if (!zuordnungGelesen) {
                zuordnung = runCatching { BranchenPeer.parseSicMapping(Daten.text(BranchenPeer.SIC_DATEI)) }.getOrNull()
                zuordnungGelesen = true
            }
        }
        return zuordnung
    }

    private fun Ablage.freshOne(schluessel: String, haltbarMs: Long): String? =
        lesen(schluessel)?.takeIf { nowValue() - it.first < haltbarMs }?.second

    // Result for the company; null for companies without SEC data, without an industry or on errors (then the view stays as before).
    suspend fun loadFrom(symbol: String, kennung: String, heute: LocalDate, ablage: Ablage = Ablage.KEINE): BranchenPeer.Ergebnis? {
        val schluessel = symbol.trim().uppercase() + "|" + heute.year
        speicher[schluessel]?.takeIf { nowValue() - it.first < (if (it.second == null) 2 * STUNDE else 6 * STUNDE) }?.let { return it.second }
        if (nowValue() < pauseBis) return null
        return sperre.withLock {
            speicher[schluessel]?.takeIf { nowValue() - it.first < (if (it.second == null) 2 * STUNDE else 6 * STUNDE) }?.let { return@withLock it.second }
            // A cancellation (leaving the page) does not count as "no data"
            val e = rethrowCancellation { buildIndex(symbol.trim().uppercase(), kennung, heute, ablage) }.getOrNull()
            // The memory remembers an error (null) briefly, so that not every opening fetches everything again
            speicher[schluessel] = nowValue() to e
            e
        }
    }

    // leerBei404: an address without data returns an empty text instead of null
    private suspend fun text(url: String, kennung: String, leerBei404: Boolean = false): String? {
        delay(PAUSE_MS)
        val a = runCatching { api.buildRequest(url, mapOf("User-Agent" to kennung, "Accept" to "*/*"), max = 8_000_000) }.getOrNull() ?: return null
        if (a.code == 403 || a.code == 429) pauseBis = nowValue() + 30 * 60_000L
        if (leerBei404 && a.code == 404) return ""
        return a.takeIf { it.ok }?.text
    }

    private suspend fun tickerListText(kennung: String): String? =
        kuerzelText ?: text(SecFormen.KUERZEL, kennung)?.also { kuerzelText = it }

    private suspend fun buildIndex(symbol: String, kennung: String, heute: LocalDate, ablage: Ablage): BranchenPeer.Ergebnis? {
        // Identifier of the company
        var cik = ablage.freshOne("peercik|$symbol", 90 * TAG)?.toLongOrNull()
        if (cik == null) {
            val liste = BranchenPeer.parseTickerList(tickerListText(kennung) ?: return null, nurStamm = false)
            cik = BranchenPeer.cikForTicker(liste, symbol) ?: return null
            ablage.schreiben("peercik|$symbol", cik.toString())
        }
        // Industry of the company
        val bKey = "peerfirma|$cik"
        val gespeichert = ablage.freshOne(bKey, 60 * TAG)?.split('|', limit = 2)?.takeIf { it.size == 2 && it[0].isNotEmpty() }
        val branche = if (gespeichert != null) BranchenPeer.Branche(gespeichert[0], gespeichert[1]) else {
            val b = text(SecFormen.submissionsUrl(cik.toString()), kennung)?.let { BranchenPeer.parseIndustry(it) } ?: return null
            ablage.schreiben(bKey, b.sic + "|" + b.beschreibung.replace('\n', ' '))
            b
        }
        val jahr = BranchenPeer.frameYear(heute)
        // Level of the industry: the whole SIC code, with too few companies with tickers the group, then the major group
        val kuerzel = BranchenPeer.parseTickerList(tickerListText(kennung) ?: return null)
        var anfang = branche.sic
        var ciksDerBranche = emptyList<Long>()
        for (a in BranchenPeer.sicLevels(branche.sic)) {
            ciksDerBranche = sectorCiks(a, kuerzel, kennung, ablage) ?: return null
            anfang = a
            if (ciksDerBranche.count { it != cik } >= BranchenPeer.PEER_ZIEL) break
        }
        // Table of the peer companies (the key names the desired year, the table the one actually taken)
        val tKey = "peertab|$anfang|$jahr"
        val tabelle = ablage.freshOne(tKey, 7 * TAG)?.let { BranchenPeer.parsePeerTable(it) }
            ?: buildPeerTable(BranchenPeer.Branche(anfang, branche.beschreibung), heute, cik, kennung, kuerzel, ciksDerBranche)
                ?.also { ablage.schreiben(tKey, BranchenPeer.serializePeerTable(it)) }
            ?: return null
        return BranchenPeer.evaluate(tabelle, cik)
    }

    // Companies with a current ticker in the SIC codes with this prefix. The list is stored separately per four-digit code in the device's storage
    // (so the code 3571 also counts for the group 357 and the major group 35), otherwise page by page from the SEC's list. null on
    // cancellation, codes already fetched stay stored.
    private suspend fun sectorCiks(anfang: String, kuerzel: List<Pair<Long, String>>, kennung: String, ablage: Ablage): List<Long>? {
        val mitKuerzel = kuerzel.map { it.first }.toHashSet()
        // Bundled mapping first: no fetch of the industry list, first display after few fetches; the SEC's list remains the fallback
        sicMapping()?.let { z -> return BranchenPeer.ciksFromMapping(z, anfang).filter { it in mitKuerzel } }
        val alle = LinkedHashSet<Long>()
        for (code in BranchenPeer.sicCodes(anfang)) {
            val lKey = "peercode|$code"
            val gespeichert = ablage.freshOne(lKey, 14 * TAG)?.split(',')?.mapNotNull { it.toLongOrNull() }
            if (gespeichert != null) { alle += gespeichert; continue }
            val vomCode = LinkedHashSet<Long>()
            for (s in 0 until BranchenPeer.MAX_SEITEN) {
                val seite = BranchenPeer.parseIndustryPage(text(BranchenPeer.industryListUrl(code, s * BranchenPeer.SEITE), kennung) ?: return null)
                vomCode += seite
                if (seite.size < BranchenPeer.SEITE) break
            }
            val l = vomCode.filter { it in mitKuerzel }
            ablage.schreiben(lKey, l.joinToString(","))
            alle += l
        }
        return alle.toList()
    }

    private suspend fun buildPeerTable(
        b: BranchenPeer.Branche, heute: LocalDate, cik: Long, kennung: String, kuerzel: List<Pair<Long, String>>, branchenCiks: List<Long>,
    ): BranchenPeer.Tabelle? {
        val peers = BranchenPeer.peerList(branchenCiks, kuerzel, cik)
        if (peers.size < BranchenPeer.MINDEST_PEERS + 1) return null
        val ciks = peers.map { it.first }.toHashSet()
        // If a query fails (block, network), no table is created: otherwise it would stay stored for seven days without this column
        suspend fun frame(taxonomie: String, begriff: String, einheit: String, periode: String): Map<Long, Double>? =
            text(BranchenPeer.framesUrl(taxonomie, begriff, einheit, periode), kennung, leerBei404 = true)
                ?.let { t -> if (t.isEmpty()) emptyMap() else BranchenPeer.cardOf(BranchenPeer.parseFrames(t)).filterKeys { it in ciks } }
        // Year by coverage: the last completed calendar year, with too few companies with net income the one before
        var jahr = BranchenPeer.frameYear(heute)
        var gewinn = frame("us-gaap", "NetIncomeLoss", "USD", BranchenPeer.annualPeriod(jahr)) ?: return null
        if (!BranchenPeer.isCoverageSufficient(gewinn.size, ciks.size)) {
            val alt = frame("us-gaap", "NetIncomeLoss", "USD", BranchenPeer.annualPeriod(jahr - 1)) ?: return null
            if (alt.size > gewinn.size) { gewinn = alt; jahr -= 1 }
        }
        if (gewinn.isEmpty()) return null
        val jp = BranchenPeer.annualPeriod(jahr)
        val vp = BranchenPeer.annualPeriod(jahr - 1)
        val cashflow = frame("us-gaap", "NetCashProvidedByUsedInOperatingActivities", "USD", jp) ?: return null
        val ek = frame("us-gaap", "StockholdersEquity", "USD", BranchenPeer.instantPeriod(jahr)) ?: return null
        // Revenue: the concept with priority, per company the first one with a value in both years (otherwise only in the reporting year)
        val umsatz = HashMap<Long, Double>()
        val vorjahr = HashMap<Long, Double>()
        for (begriff in listOf("RevenueFromContractWithCustomerExcludingAssessedTax", "Revenues")) {
            val u = frame("us-gaap", begriff, "USD", jp) ?: return null
            val v = frame("us-gaap", begriff, "USD", vp) ?: return null
            for ((c, w) in u) {
                if (c in vorjahr) continue
                if (c !in umsatz || c in v) { umsatz[c] = w; v[c]?.let { vorjahr[c] = it } }
            }
        }
        // Market values of the first PREIS_PEERS companies (dollars, one fetch per 100 tickers)
        val marktwert = HashMap<Long, Double>()
        val nachKuerzel = peers.take(BranchenPeer.PREIS_PEERS).associate { it.second to it.first }
        for (teil in nachKuerzel.keys.toList().chunked(100)) {
            val q = rethrowCancellation { api.quotesBatchOnly(teil) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
            for ((sym, k) in q) {
                val c = nachKuerzel[sym] ?: continue
                if (k.nativeCurrency == "USD" && k.marketCap > 0) marktwert[c] = k.marketCap
            }
        }
        if (marktwert.isEmpty()) return null
        val zeilen = BranchenPeer.linesFor(Eingabe(gewinn, cashflow, ek, umsatz, vorjahr, marktwert), peers.map { it.first })
        return BranchenPeer.Tabelle(b.sic, b.beschreibung, jahr, zeilen)
    }
}
