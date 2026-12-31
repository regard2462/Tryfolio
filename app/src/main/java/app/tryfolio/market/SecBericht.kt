package app.tryfolio.market

import app.tryfolio.engine.Rohstoffprofil
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Annual reports at the SEC (10-K, 20-F, 40-F) as source for revenue by segment, region and major customer (since 0.74):
// symbol to CIK, list of submissions, submission folder with the XBRL instance. The instance is read in Xbrl.kt.
object SecBericht {
    const val QUELLE = "U.S. Securities and Exchange Commission (EDGAR, XBRL)"

    // Largest instance in unpacked bytes
    const val MAX_BYTES = 25_000_000L

    private val JAHRESFORMEN = setOf("10-K", "20-F", "40-F")

    // k: 0 name, 1 customer (nr: A, 1 ...), 2 customer group (nr: count), 3 country (l: abbreviation), 4 country of domicile, 5 outside the USA.
    // w: share of the sum of the group, for major customers of revenue.
    @Serializable
    class Posten(val n: String, val w: Double, val l: String = "", val k: Int = 0, val nr: String = "")

    // [0.83] Segment profit: n like Posten.n (from the member of the segment axis), u segment revenue, g operating profit of the segment
    // (absolute, in the unit of the report, a loss is negative)
    @Serializable
    class SegGewinn(val n: String, val u: Double, val g: Double)

    // Version of the evaluation format. A stored report with a smaller value (format) is read again, even if the
    // submission is the same (new fields would otherwise only come with the next annual report).
    const val FORMAT = 1

    // Status of the groups: 0 present, 1 not reported unambiguously, 2 not reported
    @Serializable
    class Auswertung(
        val form: String = "",
        val stichtag: String = "",
        val jahr: Int = 0,
        val gesamt: Double = 0.0,
        val segmente: List<Posten> = emptyList(),
        val regionen: List<Posten> = emptyList(),
        val kunden: List<Posten> = emptyList(),
        val segmenteStatus: Int = 2,
        val regionenStatus: Int = 2,
        // [0.83] Operating profit per segment (only if every segment reports one), operating profit of the group, currency of the figures
        val segGewinne: List<SegGewinn> = emptyList(),
        val gewinnGesamt: Double? = null,
        val gewinnWaehrung: String = "",
        val format: Int = 0,
    )

    // State per security on the device. abgerufen: last query to the SEC (ms); acc: submission of the evaluation.
    @Serializable
    class Eintrag(
        val abgerufen: Long = 0L,
        val cik: String = "",
        val acc: String = "",
        val status: Int = Status.OK.ordinal,
        val bericht: Auswertung? = null,
        val eingang: String = "",
        // [0.76] sd: date of the latest Form SD (conflict minerals) of the last two years, "" without; roh: raw materials named in the
        // raw materials section of the annual report, read for the submission rohAcc
        val sd: String = "",
        val roh: List<String> = emptyList(),
        val rohAcc: String = "",
    )

    enum class Status { OK, KEIN_SEC, KEIN_BERICHT, ZU_GROSS, NICHT_LESBAR, FEHLER, OHNE_KONTAKT }

    @Serializable
    class Datei(val werte: Map<String, Eintrag> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // ------------------------------------------------------------ Mapping symbol to CIK

    private val FIRMENWORTE = setOf(
        "inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "nv", "se", "ag", "sa", "adr", "ads",
        "holding", "holdings", "group", "the", "de", "cl", "class", "spa", "oyj", "ab", "asa", "llc", "lp",
        "as", "bv", "kk", "oy", "publ", "pcl", "sab", "cv", "koninklijke", "telefonaktiebolaget", "aktiengesellschaft", "sponsored",
    )

    internal fun companyNameCore(s: String): String =
        s.lowercase().replace(Regex("\\ba/s\\b"), "as").substringBefore('/').replace(".", "").replace(Regex("[^a-z0-9 ]"), " ").split(' ').filter { it.length > 1 && it !in FIRMENWORTE }.joinToString(" ")

    internal fun doNamesMatch(a: String, b: String): Boolean {
        val x = a.split(' ').filter { it.isNotEmpty() }.toSet(); val y = b.split(' ').filter { it.isNotEmpty() }.toSet()
        return x.isNotEmpty() && y.isNotEmpty() && (x.containsAll(y) || y.containsAll(x))
    }

    // CIK from the SEC's symbol list. A symbol without exchange suffix applies directly (also with class suffix like BRK-B). With
    // exchange suffix (SAP.DE) the base symbol counts only if the company name matches; otherwise the name alone decides, if it
    // belongs to exactly one company.
    fun cikFromList(text: String, symbol: String, name: String = ""): String? {
        class E(val cik: String, val kuerzel: String, val titel: String)
        val liste = runCatching {
            json.parseToJsonElement(text).jsonObject.values.mapNotNull { e ->
                val o = e.jsonObject
                val c = o["cik_str"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val t = o["ticker"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                E(c, t.uppercase(), o["title"]?.jsonPrimitive?.contentOrNull.orEmpty())
            }
        }.getOrNull().orEmpty()
        if (liste.isEmpty()) return null
        val s = symbol.uppercase()
        listOf(s, s.replace('.', '-'), s.replace('-', '.')).forEach { k -> liste.firstOrNull { it.kuerzel == k }?.let { return it.cik } }
        val n = companyNameCore(name)
        if (n.isEmpty()) return null
        if (s.contains('.')) {
            // Base symbol (with and without class suffix like ERIC-B) counts if the name words of one side are contained in the other
            val basis = s.substringBefore('.')
            listOf(basis, basis.substringBefore('-')).distinct().forEach { b ->
                liste.firstOrNull { it.kuerzel == b && doNamesMatch(companyNameCore(it.titel), n) }?.let { return it.cik }
            }
        }
        val gleich = liste.filter { companyNameCore(it.titel) == n }.map { it.cik }.distinct()
        return gleich.singleOrNull()
    }

    // ------------------------------------------------------------ Submissions

    fun submissionsUrl(cik: String) = "https://data.sec.gov/submissions/CIK" + cik.trimStart('0').padStart(10, '0') + ".json"

    fun filingDirectoryUrl(cik: String, acc: String) = SecInsider.filingDirectoryUrl(cik, acc)

    fun filingArchiveUrl(cik: String, acc: String, datei: String) = SecInsider.filingArchiveUrl(cik, acc, datei)

    class Jahresbericht(val acc: String, val form: String, val eingang: String, val stichtag: String)

    // Latest annual report (10-K, 20-F, 40-F, without amendments) with XBRL from the list of recent submissions
    fun latestAnnualReport(text: String): Jahresbericht? = runCatching {
        val r = json.parseToJsonElement(text).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return null
        fun columnOf(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = columnOf("form"); val nummern = columnOf("accessionNumber"); val tage = columnOf("filingDate")
        val berichtstage = columnOf("reportDate"); val xbrl = columnOf("isXBRL")
        formen.indices.filter { formen[it] in JAHRESFORMEN && (xbrl.getOrNull(it).let { x -> x == null || x == "1" }) }
            .maxByOrNull { tage.getOrNull(it).orEmpty() }
            ?.let { i -> Jahresbericht(nummern.getOrNull(i) ?: return null, formen[i], tage.getOrNull(i).orEmpty(), berichtstage.getOrNull(i).orEmpty()) }
    }.getOrNull()

    // [0.76] Latest Form SD (conflict minerals) from the list of recent submissions, at most two years old;
    // jahr: current year. "" without.
    fun parseFormSdDate(text: String, jahr: Int): String = runCatching {
        val r = json.parseToJsonElement(text).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return ""
        fun columnOf(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = columnOf("form"); val tage = columnOf("filingDate")
        formen.indices.filter { formen[it] == "SD" || formen[it] == "SD/A" }.map { tage.getOrNull(it).orEmpty() }
            .filter { it >= (jahr - 2).toString() }.maxOrNull().orEmpty()
    }.getOrDefault("")

    class Hauptdokument(val datei: String, val groesse: Long)

    // Main document (HTML) of a submission from the list of recent submissions
    fun mainDocument(text: String, acc: String): Hauptdokument? = runCatching {
        val r = json.parseToJsonElement(text).jsonObject["filings"]?.jsonObject?.get("recent")?.jsonObject ?: return null
        fun columnOf(k: String) = r[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val nummern = columnOf("accessionNumber"); val dateien = columnOf("primaryDocument"); val groessen = columnOf("size")
        val i = nummern.indexOf(acc).takeIf { it >= 0 } ?: return null
        val datei = dateien.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return null
        Hauptdokument(datei, groessen.getOrNull(i)?.toLongOrNull() ?: 0L)
    }.getOrNull()

    // Hard upper limit for what is read of the annual report as text (unpacked, raw materials section). It is read only up to
    // "Item 1A. Risk Factors"; the response comes compressed (gzip), the fetch ends as soon as the section has been read.
    const val MAX_TEXT_BYTES = 1_500_000L

    // Step at which reading checks whether "Item 1A" has been reached (unpacked bytes)
    private const val PRUEFSCHRITT = 192 * 1024

    // Reads the annual report (HTML) from the stream until "Item 1A. Risk Factors" is reached or max bytes have been read, and
    // returns what was read as text. The rest of the stream is not consumed.
    fun readTextSection(ein: java.io.InputStream, max: Long = MAX_TEXT_BYTES): String {
        val aus = java.io.ByteArrayOutputStream()
        val puffer = ByteArray(16_384)
        var naechste = PRUEFSCHRITT
        while (aus.size() < max) {
            val n = ein.read(puffer, 0, minOf(puffer.size.toLong(), max - aus.size()).toInt())
            if (n < 0) break
            aus.write(puffer, 0, n)
            if (aus.size() >= naechste) {
                naechste = aus.size() + PRUEFSCHRITT
                if (Rohstoffprofil.riskSectionStart(Rohstoffprofil.toPlainText(aus.toByteArray().decodeToString())) >= 0) break
            }
        }
        return aus.toByteArray().decodeToString()
    }

    class Instanz(val datei: String, val groesse: Long)

    // Instance file in the submission folder (index.json): for inline XBRL the file „…_htm.xml“, otherwise the largest XML file
    // apart from outlines, labels and report overview
    fun instanceFile(indexJson: String): Instanz? = runCatching {
        val items = json.parseToJsonElement(indexJson).jsonObject["directory"]?.jsonObject?.get("item")?.jsonArray.orEmpty().mapNotNull {
            val o = it.jsonObject
            val n = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            Instanz(n, o["size"]?.jsonPrimitive?.contentOrNull?.trim()?.toLongOrNull() ?: 0L)
        }
        items.firstOrNull { it.datei.endsWith("_htm.xml", true) } ?: items.filter {
            val n = it.datei.lowercase()
            n.endsWith(".xml") && n != "filingsummary.xml" && !Regex("_(cal|def|lab|pre|ref)\\.xml$").containsMatchIn(n) &&
                !Regex("^r\\d+\\.xml$").matches(n) && !n.contains("index") && !n.startsWith("financial_report")
        }.maxByOrNull { it.groesse }
    }.getOrNull()
}
