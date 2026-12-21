package app.tryfolio.market

import app.tryfolio.engine.Alter
import app.tryfolio.engine.GdpNowAtlanta
import app.tryfolio.engine.HistorieJst
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import app.tryfolio.engine.findAllSparingly

// Country returns and crises since 1870 from the Jorda-Schularick-Taylor Macrohistory Database (macrohistory.net), loaded at
// runtime and stored in the app's folder. The database's page links the Excel file of the latest edition
// (JSTdatasetR<Nummer>.xlsx, one sheet with one row per country and year). On the device it is converted into the structure
// that HistorieJst.lesen reads: real returns in hundredths of a percent, credit to GDP in percent, crisis years per country.
object HistorieJstAbruf {

    const val SEITE = "https://www.macrohistory.net/database/"
    private const val HOST = "https://www.macrohistory.net"
    private const val MAX_SEITE = 3_000_000
    private const val MAX_XLSX = 8_000_000
    private const val MAX_BLATT = 40_000_000

    // The first year of the series; the year before provides the price index for inflation
    const val BEGINN = 1871

    // Fewer countries or years count as a faulty file
    const val MIN_LAENDER = 12
    const val MIN_JAHRE = 100

    // New fetch after this many days (new editions appear every few years); after a failure after this many hours
    const val FRISCH_TAGE = 365
    const val RETRY_STUNDEN = 12

    // Hyperinflation: Germany 1922 to 1924 stays empty, the price index jumps by a factor of 10^12 in the annual average
    private val AUSGELASSEN = mapOf("DEU" to (1922 to 1924))

    private val ZITAT = listOf(
        "Òscar Jordà, Moritz Schularick, and Alan M. Taylor. 2017. “Macrofinancial History and the New Business Cycle Facts.” " +
            "NBER Macroeconomics Annual 2016, volume 31, edited by Martin Eichenbaum and Jonathan A. Parker. Chicago: University of Chicago Press.",
        "Òscar Jordà, Katharina Knoll, Dmitry Kuvshinov, Moritz Schularick, and Alan M. Taylor. 2019. " +
            "“The Rate of Return on Everything, 1870–2015.” Quarterly Journal of Economics, 134(3), 1225-1298.",
    )

    private fun licenseText(ausgabe: String) =
        "CC BY-NC-SA 4.0 (https://creativecommons.org/licenses/by-nc-sa/4.0/): nicht kommerzielle Nutzung, Namensnennung, " +
            "Weitergabe nur unter gleichen Bedingungen. Abgeleitet aus der Jordà-Schularick-Taylor Macrohistory Database, " +
            "$ausgabe ($SEITE); die Zahlen sind umgerechnet, nicht die Originalwerte."

    private val DATEI = Regex("""(?:https?://www\.macrohistory\.net)?(/app/download/\d+/JSTdataset(R\d+)\.xlsx(?:\?t=\d+)?)""")

    // Address of the Excel file of the newest edition on the database's page with the edition number; null without a link
    fun addressFrom(html: String): Pair<String, String>? {
        val m = DATEI.findAllSparingly(html).maxByOrNull { it.groupValues[2].drop(1).toInt() } ?: return null
        return (HOST + m.groupValues[1]) to m.groupValues[2]
    }

    private fun numberFrom(z: Map<Int, String>?, spalte: Int): Double? = z?.get(spalte)?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun toHundredths(x: Double?): Int? = x?.let { Math.rint(it * 10000.0).toInt() }

    private fun creditText(x: Double): String = BigDecimal(x).setScale(1, RoundingMode.HALF_EVEN).toPlainString()

    private fun listOfItems(r: List<String?>): String = r.joinToString(",", "[", "]") { it ?: "null" }

    private val SPALTEN = listOf("iso", "year", "cpi", "eq_tr", "bond_tr", "housing_tr", "stir", "crisisJST", "tloans", "gdp")

    // The text of the file in the structure of HistorieJst.lesen from the rows of the sheet (column to text); the first row carries the
    // column names. Real return = (1 + nominal return) / (1 + inflation) - 1, inflation from the consumer price index
    // against the previous year; the short-term interest rate is in percent. Credit to GDP = tloans / gdp. Crisis years: crisisJST equals 1.
    // null if columns are missing or the table is too small.
    fun convertAmount(
        zeilen: List<Map<Int, String>>, stand: String, ausgabe: String = "R6", minLaender: Int = MIN_LAENDER, minJahre: Int = MIN_JAHRE,
    ): String? {
        val kopf = (zeilen.firstOrNull() ?: return null).entries.associate { it.value to it.key }
        val s = SPALTEN.associateWith { kopf[it] ?: return null }
        val je = java.util.TreeMap<String, HashMap<Int, Map<Int, String>>>()
        var ende = 0
        for (z in zeilen.drop(1)) {
            val iso = z[s.getValue("iso")] ?: continue
            val jahr = z[s.getValue("year")]?.toDoubleOrNull()?.toInt() ?: continue
            je.getOrPut(iso) { HashMap() }[jahr] = z
            if (jahr > ende) ende = jahr
        }
        if (je.size < minLaender || ende - BEGINN + 1 < minJahre) return null
        val aus = StringBuilder()
        for ((iso, jahre) in je) {
            val luecke = AUSGELASSEN[iso]
            val akt = ArrayList<String?>(); val anl = ArrayList<String?>(); val imm = ArrayList<String?>()
            val zins = ArrayList<String?>(); val infl = ArrayList<String?>(); val kre = ArrayList<String?>()
            val krisen = jahre.entries.filter { numberFrom(it.value, s.getValue("crisisJST")) == 1.0 }.map { it.key }.sorted()
            for (j in BEGINN..ende) {
                val z = jahre[j]
                val v = jahre[j - 1]
                val leer = luecke != null && j in luecke.first..luecke.second
                val cpi = numberFrom(z, s.getValue("cpi"))
                val cpi0 = numberFrom(v, s.getValue("cpi"))
                val inflation = if (cpi != null && cpi0 != null && cpi0 > 0.0 && !leer) cpi / cpi0 - 1.0 else null
                fun realValue(nominal: Double?): String? =
                    if (nominal == null || inflation == null) null else toHundredths((1.0 + nominal) / (1.0 + inflation) - 1.0).toString()
                akt += realValue(numberFrom(z, s.getValue("eq_tr")))
                anl += realValue(numberFrom(z, s.getValue("bond_tr")))
                imm += realValue(numberFrom(z, s.getValue("housing_tr")))
                zins += realValue(numberFrom(z, s.getValue("stir"))?.div(100.0))
                infl += inflation?.let { toHundredths(it).toString() }
                val kr = numberFrom(z, s.getValue("tloans"))
                val bip = numberFrom(z, s.getValue("gdp"))
                kre += if (leer || kr == null || bip == null || bip <= 0.0) null else creditText(kr / bip * 100.0)
            }
            if (aus.isNotEmpty()) aus.append(',')
            aus.append(JsonPrimitive(iso)).append(":{\"a\":").append(BEGINN)
            for ((name, r) in listOf("akt" to akt, "anl" to anl, "imm" to imm, "zins" to zins, "infl" to infl, "kredit" to kre)) {
                if (r.any { it != null }) aus.append(",\"").append(name).append("\":").append(listOfItems(r))
            }
            aus.append(",\"krise\":").append(krisen.joinToString(",", "[", "]"))
            if (luecke != null) aus.append(",\"leer\":[").append(luecke.first).append(',').append(luecke.second).append(']')
            aus.append('}')
        }
        val quelle = "Jordà-Schularick-Taylor Macrohistory Database, $ausgabe ($SEITE), abgerufen am $stand"
        return "{\"stand\":" + JsonPrimitive(stand) + ",\"schema\":1,\"quelle\":" + JsonPrimitive(quelle) +
            ",\"lizenz\":" + JsonPrimitive(licenseText(ausgabe)) + ",\"zitat\":" + ZITAT.joinToString(",", "[", "]") { JsonPrimitive(it).toString() } +
            ",\"ende\":" + ende + ",\"l\":{" + aus + "}}"
    }

    // Text of the file from the bytes of the Excel file; null if it is not readable or does not fit
    fun convertXlsx(xlsx: ByteArray, stand: String, ausgabe: String = "R6", minLaender: Int = MIN_LAENDER, minJahre: Int = MIN_JAHRE): String? = runCatching {
        val e = ZipLeser.readFrom(xlsx, MAX_BLATT) { n -> n == "xl/workbook.xml" || n == "xl/_rels/workbook.xml.rels" || n == "xl/sharedStrings.xml" || n.startsWith("xl/worksheets/") }
            ?: return null
        fun text(n: String) = e[n]?.toString(Charsets.UTF_8)
        val pfad = GdpNowAtlanta.sheetPaths(text("xl/workbook.xml") ?: "", text("xl/_rels/workbook.xml.rels") ?: "").values.firstOrNull()
            ?: "xl/worksheets/sheet1.xml"
        val texte = GdpNowAtlanta.textsOf(text("xl/sharedStrings.xml") ?: return null)
        convertAmount(GdpNowAtlanta.linesFor(text(pfad) ?: return null, texte), stand, ausgabe, minLaender, minJahre)
            ?.takeIf { HistorieJst.readFrom(it) != null }
    }.getOrNull()

    // Page and Excel file one after the other (two-second pause, browser identifier, no account). A refusal by the page
    // (rejection, too many requests, check page) aborts without a further attempt; null if something is missing.
    suspend fun fetchOrGet(api: MarketApi, heute: LocalDate): String? {
        val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA)
        val html = api.fileOf(SEITE, MAX_SEITE, kopf)?.decodeToString() ?: return null
        val (url, ausgabe) = addressFrom(html) ?: return null
        delay(2_000)
        val xlsx = api.fileOf(url, MAX_XLSX, kopf) ?: return null
        return withContext(Dispatchers.Default) { convertXlsx(xlsx, heute.toString(), ausgabe) }
    }

    // The loader of the running app; the displays get the state here
    @Volatile var lader: Lader? = null

    // State stored in the app's folder; fetched anew if it is missing or older than FRISCH_TAGE
    class Lader(private val ordner: File, private val api: () -> MarketApi) {
        private val sperre = Mutex()
        private val datei get() = SichereDatei(File(ordner, "jst.json"))
        @Volatile private var gemerkt: HistorieJst.Datei? = null
        @Volatile private var naechsterVersuch = 0L

        private fun storedValue(): HistorieJst.Datei? =
            gemerkt ?: runCatching { HistorieJst.readFrom(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()?.also { gemerkt = it }

        // netz = false: only the stored state. Without data the result stays null (the display shows a loading line).
        suspend fun loadFrom(netz: Boolean = true): HistorieJst.Datei? {
            if (!netz) return withContext(Dispatchers.IO) { storedValue() }
            return fetchedDataset()
        }

        private suspend fun fetchedDataset(): HistorieJst.Datei? = sperre.withLock {
            val alt = withContext(Dispatchers.IO) { storedValue() }
            val jetzt = System.currentTimeMillis()
            val heute = LocalDate.now(java.time.ZoneOffset.UTC)
            val tag = alt?.let { Alter.dayOf(it.stand) }
            val frisch = tag != null && heute.toEpochDay() - tag < FRISCH_TAGE
            if (frisch || jetzt < naechsterVersuch) return@withLock alt
            val text = rethrowCancellation { fetchOrGet(api(), heute) }.getOrNull()
            val neu = text?.let { HistorieJst.readFrom(it) }
            if (text == null || neu == null) {
                naechsterVersuch = jetzt + RETRY_STUNDEN * 3_600_000L
                return@withLock alt
            }
            gemerkt = neu
            withContext(Dispatchers.IO) {
                runCatching {
                    ordner.mkdirs()
                    datei.writeOut(text.toByteArray(Charsets.UTF_8))
                }
            }
            neu
        }
    }
}
