package app.tryfolio.market

import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// Event stream of foreign issuers [0.88]: companies that report to the SEC with 6-K (current reports) and 20-F or 40-F (annual report)
// instead of 8-K and 10-K. A 6-K has no items, the list data.sec.gov/submissions only says "6-K" (Apple's counterpart TSMC:
// 605 filings in the list). So the app asks the SEC's full-text search (efts.sec.gov) with the phrases of the warning signs
// (going concern doubt, listing risk, reverse stock split, capital measure, restatement), one request per security. Only the
// hits are read (at most five documents per call) and classified by the phrases; what has been read stays in a
// file. Ordinary filings (results, dividends) do not appear.
object AuslandStrom {
    const val TAGE = 180
    const val DOKUMENTE_JE_ABRUF = 5

    // Forms of the search
    // Without "/A": the search lists amendments under the main form, with "6-K/A" in the list nothing comes back (checked 07.12.2026)
    const val FORMEN = "6-K,20-F,40-F"

    enum class Art(val warnung: Boolean) { ZWEIFEL(true), NOTIERUNG(true), KORREKTUR(true), ZUSAMMENLEGUNG(false), KAPITAL(false) }

    // Phrases of the search (OR-combined) and of the classification per type. The classification reads the plain text of the document.
    private val MUSTER: Map<Art, Regex> = mapOf(
        Art.ZWEIFEL to Regex("(?i)substantial doubt|going concern"),
        Art.NOTIERUNG to Regex("(?i)minimum bid price|delisting|listing rule \\d|continued listing|deficiency notice|notice of non-?compliance"),
        Art.KORREKTUR to Regex("(?i)non-?reliance|restatement|restate (?:its|our|the)|previously issued financial statements"),
        Art.ZUSAMMENLEGUNG to Regex("(?i)reverse (?:share|stock) split|share consolidation|consolidation of (?:its |the |our )?(?:issued )?(?:ordinary |class [ab] )?shares|ADS ratio"),
        Art.KAPITAL to Regex("(?i)registered direct offering|private placement|at-the-market|at the market offering|public offering of"),
    )

    private val SUCHWENDUNGEN = listOf(
        "going concern", "substantial doubt", "minimum bid price", "delisting", "non-reliance", "restatement",
        "reverse share split", "reverse stock split", "share consolidation", "ADS ratio",
        "registered direct offering", "private placement", "at-the-market",
    )

    private fun urlEncoded(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    fun addressFrom(cik: String, ab: String, bis: String): String =
        "https://efts.sec.gov/LATEST/search-index?q=" + urlEncoded(SUCHWENDUNGEN.joinToString(" OR ") { "\"$it\"" }) +
            "&forms=" + urlEncoded(FORMEN) + "&ciks=" + cik.trimStart('0').padStart(10, '0') + "&dateRange=custom&startdt=$ab&enddt=$bis"

    // Types that the plain text names (order of Art).
    fun kindsOf(klartext: String): Set<Art> = Art.entries.filter { MUSTER.getValue(it).containsMatchIn(klartext) }.toSet()

    // A filing that was read: form, date, main file of the hit, types (names); empty = read without a phrase
    @Serializable
    data class Eintrag(val accession: String, val form: String, val tag: String, val datei: String, val arten: List<String> = emptyList())

    fun kindsOfEntry(e: Eintrag): List<Art> = e.arten.mapNotNull { n -> Art.entries.firstOrNull { it.name == n } }.sortedBy { it.ordinal }

    // Rows for display: read filings of the last 180 days with at least one type, newest first.
    fun linesFor(liste: Collection<Eintrag>, heute: LocalDate): List<Eintrag> {
        val ab = heute.minusDays(TAGE.toLong()).toString()
        return liste.filter { it.tag >= ab && it.arten.isNotEmpty() }.sortedByDescending { it.tag + it.accession }
    }

    // A severe row: going concern doubt, listing risk or restatement.
    fun isSevere(e: Eintrag): Boolean = kindsOfEntry(e).any { it.warnung }

    // Which hits are to be read: not read yet, from the period, newest first.
    fun hitsToRead(treffer: List<Volltextwecker.Treffer>, schon: Set<String>, heute: LocalDate, hoechstens: Int): List<Volltextwecker.Treffer> {
        val ab = heute.minusDays(TAGE.toLong()).toString()
        return treffer.filter { it.tag >= ab && it.adsh !in schon }.sortedByDescending { it.schluessel }.take(hoechstens)
    }

    // ------------------------------------------------------------ Fetch

    class Ergebnis(val cik: String, val zeilen: List<Eintrag>)

    @Serializable
    private class Datei(val eintraege: Map<String, Eintrag> = emptyMap(), val leerBis: Map<String, Long> = emptyMap(), val stand: Int = 0)

    private const val LESE_STAND = 1
    private const val STUNDE = 3_600_000L
    private const val TAG_MS = 24 * STUNDE

    // A company without hits in this period is only asked again after this long (companies with 8-K never have any).
    private const val LEER_PAUSE_MS = 3 * TAG_MS

    private val api by lazy { MarketApi() }
    private val json = Json { ignoreUnknownKeys = true }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Ergebnis>>()
    private val gelesen = ConcurrentHashMap<String, Eintrag>()
    private val leerBis = ConcurrentHashMap<String, Long>()
    private var dateiGelesen = false

    fun remembered(symbol: String): Ergebnis? = speicher[symbol]?.second

    private fun readFromStore(datei: SichereDatei?) {
        if (dateiGelesen || datei == null) return
        dateiGelesen = true
        val d = runCatching { json.decodeFromString(Datei.serializer(), datei.readFrom().decodeToString()) }.getOrNull() ?: return
        if (d.stand != LESE_STAND) return
        d.eintraege.forEach { (k, v) -> gelesen.putIfAbsent(k, v) }
        d.leerBis.forEach { (k, v) -> leerBis.putIfAbsent(k, v) }
    }

    private fun writeToStore(datei: SichereDatei?, heute: LocalDate) {
        if (datei == null) return
        // Old entries are dropped
        val ab = heute.minusDays(TAGE.toLong() + 30).toString()
        val d = Datei(gelesen.filterValues { it.tag >= ab }, leerBis.toMap(), LESE_STAND)
        runCatching { datei.writeOut(json.encodeToString(Datei.serializer(), d).encodeToByteArray()) }
    }

    // Result for a company (CIK); null if the search was not possible (blocked or no answer). At most one run at a time,
    // answer in memory for twelve hours, a company without hits not again for three days.
    suspend fun loadFrom(symbol: String, cik: String, kennung: String, heute: LocalDate, datei: SichereDatei? = null): Ergebnis? {
        freshOne(symbol)?.let { return it }
        return sperre.withLock {
            freshOne(symbol)?.let { return@withLock it }
            readFromStore(datei)
            val jetzt = System.currentTimeMillis()
            val k = cik.trimStart('0')
            if ((leerBis[k] ?: 0L) > jetzt) return@withLock Ergebnis(k, emptyList()).also { speicher[symbol] = jetzt to it }
            val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
            var gesperrt = false
            suspend fun fetchOrGet(url: String, max: Int): String? {
                if (AbrufAblage.isBlocked("q:sec")) { gesperrt = true; return null }
                delay(150)
                val a = runCatching { api.buildRequest(url, kopf, max = max) }.getOrNull() ?: return null
                if (a.code == 403 || a.code == 429) gesperrt = true
                return if (a.ok) a.text else null
            }
            val antwort = fetchOrGet(addressFrom(k, heute.minusDays(TAGE.toLong()).toString(), heute.toString()), 600_000) ?: return@withLock null
            val treffer = Volltextwecker.matchFor(antwort)
            if (treffer.isEmpty()) {
                leerBis[k] = jetzt + LEER_PAUSE_MS
                writeToStore(datei, heute)
                return@withLock Ergebnis(k, emptyList()).also { speicher[symbol] = jetzt to it }
            }
            var geaendert = false
            for (t in hitsToRead(treffer, gelesen.keys, heute, DOKUMENTE_JE_ABRUF)) {
                if (gesperrt) break
                val html = fetchOrGet(SecInsider.filingArchiveUrl(k, t.adsh, t.datei), 600_000) ?: continue
                gelesen[t.adsh] = Eintrag(t.adsh, t.form, t.tag, t.datei, kindsOf(AchtK.toPlainText(html)).map { it.name })
                geaendert = true
            }
            if (geaendert) writeToStore(datei, heute)
            val eigene = treffer.map { it.adsh }.toSet()
            val erg = Ergebnis(k, linesFor(gelesen.values.filter { it.accession in eigene }, heute))
            if (erg.zeilen.isNotEmpty()) leerBis.remove(k)
            speicher[symbol] = jetzt to erg
            erg
        }
    }

    private fun freshOne(symbol: String): Ergebnis? =
        speicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * STUNDE }?.second
}
