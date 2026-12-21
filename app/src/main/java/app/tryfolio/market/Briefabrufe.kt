package app.tryfolio.market

import app.tryfolio.engine.Investorenbriefe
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
import java.time.ZoneOffset

// What investors write (5.92), fetches (computation part in engine/Investorenbriefe.kt): letters of the senders from their
// own pages and, only with a contact address under Zugaenge, fund reports from the SEC's full-text search. Everything stays
// on the device. The senders' pages are queried with the usual browser identifier, without anything about the
// person; the contact address goes only to sec.gov.
// Frugal: overview per sender at most every three days, a letter that has been read is not fetched again (fixed addresses
// that always show the latest letter, every seven days). SEC per stock at most every seven days, three reports.
class Briefabrufe(private val api: MarketApi, ordner: File) {

    companion object {
        val KENNUNG = Ersatzabrufe.KENNUNG
        private const val TAG = 86_400_000L
        private const val MAX_TEXT = 400_000

        // Only addresses at the SEC receive the contact address.
        fun isSecUrl(url: String): Boolean {
            val host = Regex("^https://([^/:?#]+)").find(url)?.groupValues?.get(1)?.lowercase() ?: return false
            return host == "sec.gov" || host.endsWith(".sec.gov")
        }
    }

    @Serializable
    data class Stand(val briefe: List<Investorenbriefe.Brief> = emptyList(), val geprueft: Map<String, Long> = emptyMap())

    @Serializable
    data class SecEintrag(val abgerufen: Long = 0L, val fundstellen: List<Investorenbriefe.Fundstelle> = emptyList())

    @Serializable
    data class SecStand(val je: Map<String, SecEintrag> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val datei = SichereDatei(File(ordner, "investorenbriefe.json"))
    private val secDatei = SichereDatei(File(ordner, "investorenbriefe-sec.json"))
    private val sperre = Mutex()
    private val secSperre = Mutex()
    @Volatile private var stand: Stand? = null
    @Volatile private var secStand: SecStand? = null
    private val kopf = mapOf("User-Agent" to KENNUNG, "Accept" to "text/html,application/pdf;q=0.9,*/*;q=0.8")

    private fun isStageLoaded(): Stand = stand ?: (runCatching { json.decodeFromString(Stand.serializer(), datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() ?: Stand()).also { stand = it }

    // Letters on the device, without a fetch.
    suspend fun storedValue(): List<Investorenbriefe.Brief> = withContext(Dispatchers.IO) { sperre.withLock { isStageLoaded().briefe } }

    // Text of a document: PDF via the PDF reader, otherwise the page as text; with the sender's pdf pattern the PDF
    // that the page points to.
    private suspend fun documentOf(link: String, a: Investorenbriefe.Absender): String? {
        val roh = api.fileOf(link, 15_000_000, kopf) ?: return null
        if (isPdfBytes(roh)) return Investorenbriefe.textFromPdfLines(PdfText.linesFor(roh))
        val html = roh.toString(Charsets.UTF_8)
        val pdf = Investorenbriefe.pdfLink(html, a)
        if (pdf != null) {
            delay(300)
            val b = api.fileOf(pdf, 15_000_000, kopf) ?: return null
            return if (isPdfBytes(b)) Investorenbriefe.textFromPdfLines(PdfText.linesFor(b)) else null
        }
        return Investorenbriefe.textFromHtml(html)
    }

    private fun isPdfBytes(b: ByteArray) = b.size > 4 && b[0] == '%'.code.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'D'.code.toByte() && b[3] == 'F'.code.toByte()

    // Letters of all senders, due ones caught up. If an overview fails, the old state remains; new attempt after
    // six hours.
    suspend fun fetchLetters(jetzt: Long = System.currentTimeMillis()): List<Investorenbriefe.Brief> = withContext(Dispatchers.IO) {
        sperre.withLock {
            val alt = isStageLoaded()
            val faellig = Investorenbriefe.ABSENDER.filter { jetzt - (alt.geprueft[it.id] ?: 0L) >= 3 * TAG }
            if (faellig.isEmpty()) return@withLock alt.briefe
            val briefe = alt.briefe.toMutableList()
            val geprueft = alt.geprueft.toMutableMap()
            for (a in faellig) {
                val links = if (a.seite != null) {
                    val html = api.buildRequest(a.seite, kopf, max = 6_000_000).takeIf { it.ok }?.text
                    if (html == null) { geprueft[a.id] = jetzt - 3 * TAG + 6 * 3_600_000L; continue }
                    Investorenbriefe.links(html, a)
                } else a.fest
                if (links.isEmpty()) { geprueft[a.id] = jetzt - 3 * TAG + 6 * 3_600_000L; continue }
                val neu = ArrayList<Investorenbriefe.Brief>()
                for (link in links) {
                    val vorher = briefe.firstOrNull { it.absender == a.id && it.link == link }
                    if (vorher != null && (a.fest.isEmpty() || jetzt - vorher.abgerufen < 7 * TAG)) { neu += vorher; continue }
                    // Weitz requires five seconds between requests in its robots.txt
                    delay(if (a.id == "weitz") 5_000L else 300L)
                    val text = runCatching { documentOf(link, a) }.getOrNull()?.takeIf { it.length >= 200 }
                    if (text == null) { vorher?.let { neu += it }; continue }
                    val q = Investorenbriefe.letterQuarter(link, text)
                    neu += Investorenbriefe.Brief(a.id, link, q?.text.orEmpty(), jetzt, text.take(MAX_TEXT))
                }
                briefe.removeAll { it.absender == a.id }
                briefe += neu
                geprueft[a.id] = jetzt
            }
            // Senders that no longer exist are dropped
            val ids = Investorenbriefe.ABSENDER.map { it.id }.toSet()
            val n = Stand(briefe.filter { it.absender in ids }, geprueft.filterKeys { it in ids })
            stand = n
            runCatching { datei.writeOut(json.encodeToString(Stand.serializer(), n).toByteArray(Charsets.UTF_8)) }
            n.briefe
        }
    }

    private fun loadedSecState(): SecStand = secStand ?: (runCatching { json.decodeFromString(SecStand.serializer(), secDatei.readFrom().toString(Charsets.UTF_8)) }.getOrNull() ?: SecStand()).also { secStand = it }

    // Stored SEC passages for a stock, without a fetch.
    suspend fun savedSecMentions(symbol: String): List<Investorenbriefe.Fundstelle> =
        withContext(Dispatchers.IO) { secSperre.withLock { loadedSecState().je[symbol]?.fundstellen.orEmpty() } }

    // Fund reports of the last 200 days that mention the stock close to „performance“ or „position“; the first three
    // read. kennung: User-Agent with the contact address from Zugaenge (SecInsider.kennung).
    suspend fun sec(symbol: String, name: String, kennung: String, jetzt: Long = System.currentTimeMillis()): List<Investorenbriefe.Fundstelle> =
        withContext(Dispatchers.IO) {
            secSperre.withLock {
                val alt = loadedSecState()
                alt.je[symbol]?.takeIf { jetzt - it.abgerufen < 7 * TAG }?.let { return@withLock it.fundstellen }
                val suche = Investorenbriefe.Suche(name, symbol)
                if (suche.grund.length < 3) return@withLock emptyList()
                val secKopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
                suspend fun text(url: String, max: Int): String? {
                    if (!isSecUrl(url)) return null
                    delay(150)
                    return runCatching { api.buildRequest(url, secKopf, max = max).takeIf { it.ok }?.text }.getOrNull()
                }
                val heute = LocalDate.now(ZoneOffset.UTC)
                val von = heute.minusDays(200).toString()
                val treffer = LinkedHashMap<String, Investorenbriefe.SecTreffer>()
                var antwort = false
                for (wort in listOf("performance", "position")) {
                    val t = text(Investorenbriefe.secUrl(suche.grund, wort, von, heute.toString()), 2_000_000) ?: continue
                    antwort = true
                    Investorenbriefe.secSearchHits(t).forEach { treffer.putIfAbsent(it.adsh, it) }
                }
                if (!antwort) return@withLock alt.je[symbol]?.fundstellen.orEmpty()
                val aus = ArrayList<Investorenbriefe.Fundstelle>()
                for (t in treffer.values.take(3)) {
                    val html = text(t.adresse, 12_000_000) ?: continue
                    val inhalt = withContext(Investorenbriefe.rechnen) { Investorenbriefe.textFromHtml(Investorenbriefe.htmlExcerpt(html, suche)) }
                    val q = runCatching { LocalDate.parse(t.stichtag.take(10)) }.getOrNull()?.let { Investorenbriefe.Quartal(it.year, (it.monthValue - 1) / 3 + 1) }
                    val brief = Investorenbriefe.Brief("sec", t.adresse, q?.text.orEmpty(), jetzt, inhalt, name = t.name, form = t.form)
                    withContext(Investorenbriefe.rechnen) { Investorenbriefe.letterFinding(brief, suche, t.name) }?.let { aus += it }
                }
                val n = SecStand(alt.je + (symbol to SecEintrag(jetzt, aus)))
                // Remember at most 200 stocks, the oldest are dropped
                val gekuerzt = if (n.je.size > 200) SecStand(n.je.entries.sortedByDescending { it.value.abgerufen }.take(200).associate { it.key to it.value }) else n
                secStand = gekuerzt
                runCatching { secDatei.writeOut(json.encodeToString(SecStand.serializer(), gekuerzt).toByteArray(Charsets.UTF_8)) }
                aus
            }
        }
}
