package app.tryfolio.market

import app.tryfolio.engine.Alter
import app.tryfolio.engine.GdpNowAtlanta
import app.tryfolio.engine.Ranglisten
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.time.LocalDate
import app.tryfolio.engine.findAllSparingly

// Corruption Perceptions Index (Transparency International, CC BY-ND 4.0), loaded at runtime from the source's page and
// stored in the app's folder. The index page links the Excel file of the edition (CPI<Jahr>_Results.xlsx). Scores and
// rank are taken over unchanged row by row, only the file format changes (JSON instead of Excel) into the structure that
// Ranglisten.lesen reads. Nothing is converted, rounded or re-counted.
object TiKorruptionAbruf {

    const val SEITE = "https://www.transparency.org/en/cpi/"
    private const val DATEI_URL = "https://images.transparencycdn.org/images/CPI%d_Results.xlsx"
    private const val MAX_SEITE = 5_000_000
    private const val MAX_XLSX = 10_000_000
    private const val MAX_BLATT = 40_000_000

    // First edition that the app knows; fewer countries count as a faulty file
    const val ERSTE_AUSGABE = 2025
    const val MIN_LAENDER = 100

    // New editions appear once a year (February); new fetch after this many days, after a failure after this many hours
    const val FRISCH_TAGE = 30
    const val RETRY_STUNDEN = 12

    private val VERWEIS = Regex("""https?://[^\s"'<>]*CPI(\d{4})_Results\.xlsx""", RegexOption.IGNORE_CASE)

    // Address of the Excel file on the edition's page; null without a link
    fun addressFrom(html: String, jahr: Int): String? =
        VERWEIS.findAllSparingly(html).firstOrNull { it.groupValues[1].toIntOrNull() == jahr }?.value

    private fun a3(s: String?) = s?.takeIf { it.length == 3 && it.all { c -> c in 'A'..'Z' } }

    // Text of the file in the structure of ranglisten-ti.json from the bytes of the Excel file; null if it cannot be read or does not fit
    fun convertXlsx(xlsx: ByteArray, jahr: Int, stand: String, minLaender: Int = MIN_LAENDER): String? = runCatching {
        val e = ZipLeser.readFrom(xlsx, MAX_BLATT) { n -> n == "xl/workbook.xml" || n == "xl/_rels/workbook.xml.rels" || n == "xl/sharedStrings.xml" || n.startsWith("xl/worksheets/") }
            ?: return null
        fun text(n: String) = e[n]?.toString(Charsets.UTF_8)
        val pfade = GdpNowAtlanta.sheetPaths(text("xl/workbook.xml") ?: "", text("xl/_rels/workbook.xml.rels") ?: "")
        val pfad = pfade["CPI$jahr"] ?: return null
        val texte = GdpNowAtlanta.textsOf(text("xl/sharedStrings.xml") ?: return null)
        val zeilen = GdpNowAtlanta.linesFor(text(pfad) ?: return null, texte)
        // Header row: column B ISO3, column D score, column E rank
        val kopf = zeilen.indexOfFirst { it[1].equals("ISO3", true) }.takeIf { it >= 0 } ?: return null
        val aus = LinkedHashMap<String, Triple<Int, Int, Int>>()
        for (z in zeilen.drop(kopf + 1)) {
            val land = a3(z[1]) ?: continue
            val punkte = z[3]?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 && it == Math.rint(it) }?.toInt() ?: continue
            val rang = z[4]?.toDoubleOrNull()?.takeIf { it >= 1.0 && it == Math.rint(it) }?.toInt() ?: continue
            aus[land] = Triple(jahr, punkte, rang)
        }
        if (aus.size < minLaender) return null
        val quelle = "Transparency International, Corruption Perceptions Index $jahr (${SEITE}$jahr), CC BY-ND 4.0 " +
            "(https://creativecommons.org/licenses/by-nd/4.0/); Punkte und Rang unveraendert wie veroeffentlicht"
        val einheit = "i: je Index und Land [Jahr der Ausgabe, Punkte 0 bis 100 (hoeher ist sauberer), Rang wie von TI veroeffentlicht]"
        val land = aus.entries.joinToString(",") { (k, v) -> "\"$k\":[${v.first},${v.second},${v.third}]" }
        "{\"stand\":" + JsonPrimitive(stand) + ",\"schema\":1,\"quelle\":" + JsonPrimitive(quelle) +
            ",\"einheit\":" + JsonPrimitive(einheit) + ",\"i\":{\"korr\":{" + land + "}}}"
    }.getOrNull()?.takeIf { Ranglisten.readFrom(it) != null }

    // Page and Excel file one after the other (two seconds pause, browser identifier, no account), the newest edition first. A
    // page without a response (not present, rejection, too many requests, check page) aborts the search for this edition,
    // nothing is circumvented; null if nothing fits.
    suspend fun fetchOrGet(api: MarketApi, heute: LocalDate): String? {
        val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA)
        for (jahr in heute.year downTo ERSTE_AUSGABE) {
            val html = api.fileOf(SEITE + jahr, MAX_SEITE, kopf)?.decodeToString()
            if (html == null) {
                delay(2_000)
                continue
            }
            val url = addressFrom(html, jahr) ?: String.format(DATEI_URL, jahr)
            delay(2_000)
            val xlsx = api.fileOf(url, MAX_XLSX, kopf) ?: continue
            val text = withContext(Dispatchers.Default) { convertXlsx(xlsx, jahr, heute.toString()) }
            if (text != null) return text
        }
        return null
    }

    // The loader of the running app
    @Volatile var lader: Lader? = null

    // State stored in the app's folder; fetched anew if it is missing or older than FRISCH_TAGE
    class Lader(private val ordner: File, private val api: () -> MarketApi) {
        private val sperre = Mutex()
        private val datei get() = SichereDatei(File(ordner, "ti.json"))
        @Volatile private var gemerkt: String? = null
        @Volatile private var naechsterVersuch = 0L

        private fun stateOf(text: String): String? =
            runCatching { Regex("\"stand\":\"([0-9-]+)\"").find(text)?.groupValues?.get(1) }.getOrNull()

        private fun storedValue(): String? =
            gemerkt ?: runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull()
                ?.takeIf { Ranglisten.readFrom(it) != null }?.also { gemerkt = it }

        // netz = false: only the stored state. Without data the result stays null (the display omits the row).
        suspend fun loadFrom(netz: Boolean = true): String? {
            if (!netz) return withContext(Dispatchers.IO) { storedValue() }
            return fetchedDataset()
        }

        private suspend fun fetchedDataset(): String? = sperre.withLock {
            val alt = withContext(Dispatchers.IO) { storedValue() }
            val jetzt = System.currentTimeMillis()
            val heute = LocalDate.now(java.time.ZoneOffset.UTC)
            val tag = alt?.let { stateOf(it) }?.let { Alter.dayOf(it) }
            val frisch = tag != null && heute.toEpochDay() - tag < FRISCH_TAGE
            if (frisch || jetzt < naechsterVersuch) return@withLock alt
            val text = rethrowCancellation { fetchOrGet(api(), heute) }.getOrNull()
            if (text == null) {
                naechsterVersuch = jetzt + RETRY_STUNDEN * 3_600_000L
                return@withLock alt
            }
            gemerkt = text
            withContext(Dispatchers.IO) {
                runCatching {
                    ordner.mkdirs()
                    datei.writeOut(text.toByteArray(Charsets.UTF_8))
                }
            }
            text
        }
    }
}
