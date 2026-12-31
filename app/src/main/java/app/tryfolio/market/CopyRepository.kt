package app.tryfolio.market

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// Loads the data for copy trading: the annual index of the US House of Representatives, the individual
// transaction reports (immutable, therefore read once and kept on disk as transactions) and for
// the investors the list of SEC filings. The PDFs themselves are not stored and never shown.
class CopyRepository(private val api: MarketApi, private val ordner: File) {

    data class Stand(
        val meldungen: List<Kongress.Meldung> = emptyList(),
        val geladenAm: Long = 0L,
        val laedt: Boolean = false,
        val fehler: Boolean = false,
        // true if at least one annual index comes from the bundled file because it could not be loaded: newer reports may be missing
        val bundled: Boolean = false,
    )

    private val _stand = MutableStateFlow(Stand())
    val stand: StateFlow<Stand> = _stand.asStateFlow()

    private val lock = Mutex()
    private val gleichzeitig = Semaphore(3)
    private val geschaefte = ConcurrentHashMap<String, List<Kongress.Geschaeft>>()
    private val json = Json { ignoreUnknownKeys = true }

    // A transaction on disk (the reports no longer change).
    @Serializable
    private data class G(val i: String, val w: String, val k: String? = null, val t: String, val a: String, val d: Long, val g: Long, val v: Long, val b: Long? = null, val bs: String = "")

    private fun Kongress.Geschaeft.g() = G(inhaber, wert, kuerzel, typ, art.name, datum, gemeldet, von, bis, beschreibung)
    private fun G.businessOf() = Kongress.Geschaeft(i, w, k, t, Kongress.Art.valueOf(a), d, g, v, b, bs)

    private val meldungsOrdner get() = File(ordner, "kongress").apply { mkdirs() }

    // Remembered transactions carry the reader's version in the file name. Files of older versions are deleted
    // once and the reports read again.
    private val meldungsDateien: File by lazy {
        meldungsOrdner.also { o -> o.listFiles()?.filter { it.name.endsWith(".json") && !it.name.endsWith(LESER) }?.forEach { it.delete() } }
    }

    // Load the index of this and the previous year (for a twelve-month look back). neu fetches again even if
    // the last fetch was less than six hours ago.
    // Fetches from the House of Representatives, the OGE and the White House only after confirmation under 5 U.S.C. 13107
    // (AppState sets the check); before that, only what is already on the device is used.
    @Volatile var freigabe13107: () -> Boolean = { true }

    suspend fun investorDirectory(neu: Boolean = false, jetzt: Long = System.currentTimeMillis()) = lock.withLock {
        val alt = _stand.value
        if (!neu && alt.geladenAm > 0 && jetzt - alt.geladenAm < VERZEICHNIS_MS) return@withLock
        _stand.value = alt.copy(laedt = true)
        val jahr = java.time.Instant.ofEpochMilli(jetzt).atZone(java.time.ZoneOffset.UTC).year
        val listen = coroutineScope { listOf(jahr, jahr - 1).map { j -> async { loadFilingYear(j, jetzt, neu) } }.awaitAll() }
        val nothingLoaded = listen.all { it == null }
        // What is already in memory is at least as new as the bundled file
        if (nothingLoaded && alt.meldungen.isNotEmpty()) { _stand.value = alt.copy(laedt = false, fehler = true); return@withLock }
        val missing = listOf(jahr, jahr - 1).filterIndexed { i, _ -> listen[i] == null }
        val fromBundle = if (missing.isEmpty()) emptyList() else withContext(Dispatchers.Default) { runCatching { bundledFilings?.invoke() }.getOrNull().orEmpty().filter { it.jahr in missing } }
        val alle = (listen.filterNotNull().flatten() + fromBundle).distinctBy { it.docId }.sortedByDescending { it.datum }
        _stand.value = if (alle.isEmpty()) alt.copy(laedt = false, fehler = true)
        // Without an answer the time of loading stays empty, so that the next call asks again
        else Stand(alle, if (nothingLoaded) alt.geladenAm else jetzt, laedt = false, fehler = listen.first() == null, bundled = fromBundle.isNotEmpty())
    }

    // An annual index: from the network, otherwise the last loaded version on disk.
    private suspend fun loadFilingYear(jahr: Int, jetzt: Long, neu: Boolean = false): List<Kongress.Meldung>? = withContext(Dispatchers.IO) {
        val datei = File(ordner, "verzeichnis-$jahr.xml")
        // Past years hardly change anymore: once a day is enough
        val frisch = !neu && datei.exists() && jetzt - datei.lastModified() < (if (jahr < java.time.Year.now().value) 86_400_000L else VERZEICHNIS_MS)
        val xml = (if (frisch || !freigabe13107()) null else api.fileOf(Kongress.congressIndexUrl(jahr))?.let { Kongress.xmlFromZip(it) })
            ?.also { runCatching { datei.writeText(it) } }
            ?: runCatching { datei.readText() }.getOrNull()
        xml?.let { Kongress.investorDirectory(it) }
    }

    // Read-out paper reports, bundled; empty if the file is missing.
    val papier: Papiermeldungen.Stand by lazy {
        runCatching { Papiermeldungen.readFrom(app.tryfolio.plattform.Plattform.asset("copytrading/papier.json").decodeToString()) }.getOrNull()
            ?: Papiermeldungen.Stand("", emptyMap())
    }

    // Counts the freshly read reports: rows that count the House's transactions (Congress row of the signals) recompute with it
    private val _gelesen = MutableStateFlow(0)
    val gelesen: StateFlow<Int> = _gelesen.asStateFlow()

    // Bundled transactions of all reports since 2024 (copytrading/haus.json), set by AppState.
    var mitgeliefert: ((String) -> List<Kongress.Geschaeft>?)? = null

    // Bundled list of these reports, for years whose index cannot be loaded. Set by AppState.
    var bundledFilings: (() -> List<Kongress.Meldung>)? = null

    private suspend fun bundledTrades(docId: String): List<Kongress.Geschaeft>? =
        mitgeliefert?.let { f -> withContext(Dispatchers.Default) { runCatching { f(docId) }.getOrNull() } }?.also { geschaefte[docId] = it }

    // true if the transactions of the report exist as text (electronic or a read-out paper report).
    fun isReadable(m: Kongress.Meldung): Boolean = m.elektronisch || papier.containsAny(m.docId)

    // Transactions of a report; paper reports from the bundled analysis (empty if they are missing there), null
    // if an electronic report could not be loaded.
    suspend fun tradesOf(m: Kongress.Meldung): List<Kongress.Geschaeft>? {
        geschaefte[m.docId]?.let { return it }
        bundledTrades(m.docId)?.let { return it }
        if (!m.elektronisch) return papier.tradesOf(m.docId).orEmpty()
        val datei = File(meldungsDateien, "${m.docId}$LESER")
        withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString(ListSerializer(G.serializer()), datei.readText()).map { it.businessOf() } }.getOrNull()
        }?.let { geschaefte[m.docId] = it; return it }
        if (!freigabe13107()) return null
        val pdf = gleichzeitig.withPermit { api.fileOf(Kongress.congressFilingUrl(m.jahr, m.docId)) } ?: return null
        val liste = withContext(Dispatchers.Default) { Kongress.tradesOf(PdfText.linesFor(pdf)) }
        geschaefte[m.docId] = liste
        _gelesen.value += 1
        withContext(Dispatchers.IO) {
            runCatching { datei.writeText(json.encodeToString(ListSerializer(G.serializer()), liste.map { it.g() })) }
        }
        return liste
    }

    // Transactions of a report only from memory or from disk, without network; null if never read.
    suspend fun remembered(m: Kongress.Meldung): List<Kongress.Geschaeft>? {
        geschaefte[m.docId]?.let { return it }
        bundledTrades(m.docId)?.let { return it }
        if (!m.elektronisch) return papier.tradesOf(m.docId).orEmpty()
        val datei = File(meldungsDateien, "${m.docId}$LESER")
        return withContext(Dispatchers.IO) {
            if (!datei.exists()) null
            else runCatching { json.decodeFromString(ListSerializer(G.serializer()), datei.readText()).map { it.businessOf() } }.getOrNull()
        }?.also { geschaefte[m.docId] = it }
    }

    // Transactions of several reports, each with the report itself; paper reports without transactions.
    suspend fun tradesOf(meldungen: List<Kongress.Meldung>): List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>> = coroutineScope {
        meldungen.map { m -> async { m to tradesOf(m) } }.awaitAll()
    }

    // Reports of a person from the last tage days.
    fun filingsOfPerson(schluessel: String, jetzt: Long = System.currentTimeMillis(), tage: Int = 365): List<Kongress.Meldung> =
        _stand.value.meldungen.filter { it.person == schluessel && it.datum >= jetzt - tage * 86_400_000L }

    // The President's Truth Social posts from the archive „Trump's Truth“: the latest 100, with bis
    // (YYYY-MM-DD) older ones. Null without an answer; five minutes in memory.
    suspend fun truth(bis: String? = null): List<TruthArchiv.Beitrag>? {
        val adresse = TruthArchiv.addressFrom(100, bis)
        truthCache[adresse]?.takeIf { System.currentTimeMillis() - it.first < 5 * 60_000L }?.let { return it.second }
        val liste = api.feedBytes(adresse)?.let { TruthArchiv.readFrom(Rss.text(it)) } ?: return null
        truthCache[adresse] = System.currentTimeMillis() to liste
        return liste
    }

    private val truthCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<TruthArchiv.Beitrag>>>()

    // Number of a person's (surname) announcements on whitehouse.gov; null without an answer.
    suspend fun whiteHouseFilingCount(name: String): Int? =
        if (!freigabe13107()) null else api.fileOf(Politik.WEISSES_HAUS, 4_000_000)?.toString(Charsets.UTF_8)?.let { Politik.whiteHouseFilingCount(it, name) }

    // A person's reports at the OGE; null if the OGE does not answer.
    suspend fun ogeFilings(nachname: String, vorname: String): List<Politik.OgeMeldung>? =
        if (!freigabe13107()) null else api.fileOf(Politik.ogeUrl(nachname), 2_000_000)?.toString(Charsets.UTF_8)?.let { Politik.ogeFilings(it, nachname, vorname) }

    // Investors

    // Reference date and filing date of the latest 13F-HR at the SEC; null if the SEC does not answer. The SEC requires an
    // identifier with a contact address (kennung from SecInsider.kennung); without it the app does not ask.
    suspend fun latestSecFiling(cik: String, kennung: String): Pair<String, String>? =
        api.fileOf(Investoren.secUrl(cik), 4_000_000, mapOf("User-Agent" to kennung))?.let { Investoren.latestNportFiling(it.toString(Charsets.UTF_8)) }

    companion object {
        // Index at most every six hours anew (the Clerk updates it once a day).
        const val VERZEICHNIS_MS = 6 * 3_600_000L

        // Suffix of the remembered transactions per reader version.
        private const val LESER = ".l3.json"
    }
}
