package app.tryfolio.market

import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.time.LocalDate
import app.tryfolio.engine.findAllSparingly

// The SEC's quarterly "Insider Transactions Data Sets": per quarter one ZIP file with TSV files on all filings under
// Form 3, 4 and 5. From it the app reads SUBMISSION (issuer, filing day, plan), REPORTINGOWNER (filer, relationship, title) and
// NONDERIV_TRANS (transactions) and forms the same transactions as from a single Form 4 filing (SecInsider.gruppieren):
// purchases (P) and sales (S) on the exchange, combined per filing and direction.
object SecQuartal {
    const val SEITE = "https://www.sec.gov/data-research/sec-markets-data/insider-transactions-data-sets"
    private const val HOST = "https://www.sec.gov"

    // This many quarters the first load fetches: the last and the one before last.
    const val ANZAHL_START = 2

    // Upper limits for reading: the ZIP file of a quarter is about 9 MB, the TSV files read are each under 10 MB.
    const val MAX_ZIP = 24_000_000
    const val MAX_TSV = 40_000_000

    // The list of files is read at most every twelve hours as long as a quarter could be missing.
    const val PRUEF_ABSTAND_MS = 12 * 3_600_000L

    data class Quartal(val jahr: Int, val nr: Int) : Comparable<Quartal> {
        val name: String get() = "${jahr}q$nr"
        val beginn: LocalDate get() = LocalDate.of(jahr, (nr - 1) * 3 + 1, 1)
        val ende: LocalDate get() = beginn.plusMonths(3).minusDays(1)
        fun previousQuarter(): Quartal = if (nr == 1) Quartal(jahr - 1, 4) else Quartal(jahr, nr - 1)
        override fun compareTo(other: Quartal): Int = compareValuesBy(this, other, { it.jahr }, { it.nr })

        companion object {
            fun readFrom(name: String): Quartal? = Regex("^(\\d{4})q([1-4])$").find(name.trim())?.let { Quartal(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            fun von(tag: LocalDate): Quartal = Quartal(tag.year, (tag.monthValue - 1) / 3 + 1)
        }
    }

    // The latest quarter that has ended on the reference date.
    fun lastCompletedQuarter(heute: LocalDate): Quartal = Quartal.von(heute).previousQuarter()

    // Start of the period that the first load covers (start of the last-but-one completed quarter).
    fun earliestQuarterStart(heute: LocalDate): LocalDate = lastCompletedQuarter(heute).previousQuarter().beginn

    // Files of the page: quarter and full address. The path changes between quarters, so the address is established
    // only from the page; the first mention per quarter counts.
    fun listedFiles(html: String): Map<Quartal, String> {
        val aus = LinkedHashMap<Quartal, String>()
        Regex("href=\"([^\"]*?(\\d{4})q([1-4])_form345\\.zip)\"", RegexOption.IGNORE_CASE).findAllSparingly(html).forEach { m ->
            val q = Quartal(m.groupValues[2].toInt(), m.groupValues[3].toInt())
            if (q !in aus) aus[q] = addressFrom(m.groupValues[1])
        }
        return aus
    }

    private fun addressFrom(href: String): String = when {
        href.startsWith("http://") || href.startsWith("https://") -> href
        href.startsWith("/") -> HOST + href
        else -> "$HOST/$href"
    }

    // Whether the list of files is to be read: always without a loaded quarter; otherwise only if the last completed quarter is missing
    // and the last check is long enough ago.
    fun isCheckDue(vorhanden: List<String>, pruefung: Long, jetzt: Long, heute: LocalDate): Boolean {
        val neueste = vorhanden.mapNotNull { Quartal.readFrom(it) }.maxOrNull() ?: return true
        if (neueste >= lastCompletedQuarter(heute)) return false
        return jetzt - pruefung >= PRUEF_ABSTAND_MS
    }

    // Quarters still to load, newest first: without a loaded quarter the newest ANZAHL_START of the page, otherwise the
    // ones newer than the newest loaded (at most ANZAHL_START).
    fun dueOnes(vorhanden: List<String>, liste: Map<Quartal, String>): List<Pair<Quartal, String>> {
        val da = vorhanden.mapNotNull { Quartal.readFrom(it) }.toSet()
        val neueste = da.maxOrNull()
        return liste.entries.map { it.key to it.value }.filter { (q, _) -> q !in da && (neueste == null || q > neueste) }
            .sortedByDescending { it.first }.take(ANZAHL_START)
    }

    // ------------------------------------------------------------ Reading TSV

    // A row with columns by the names of the header line.
    class Spalten(private val kopf: Map<String, Int>, private val felder: List<String>) {
        operator fun get(name: String): String = kopf[name]?.let { felder.getOrNull(it) }.orEmpty()
    }

    // Fields of a line; a field in quotation marks may contain tabs and double quotation marks ("").
    internal fun safeDivide(zeile: String): List<String> {
        if ('"' !in zeile) return zeile.split('\t')
        val aus = ArrayList<String>()
        val b = StringBuilder()
        var inAnf = false
        var anfang = true
        var i = 0
        while (i < zeile.length) {
            val c = zeile[i]
            if (inAnf) {
                if (c == '"') {
                    if (i + 1 < zeile.length && zeile[i + 1] == '"') { b.append('"'); i++ } else inAnf = false
                } else b.append(c)
            } else if (c == '\t') {
                aus += b.toString(); b.setLength(0); anfang = true; i++; continue
            } else if (c == '"' && anfang) {
                inAnf = true; anfang = false
            } else {
                b.append(c); anfang = false
            }
            i++
        }
        aus += b.toString()
        return aus
    }

    // Rows of a TSV file; rows with a different number of fields than the header line are dropped.
    internal fun readTsv(bytes: ByteArray, aktion: (Spalten) -> Unit) {
        BufferedReader(InputStreamReader(ByteArrayInputStream(bytes), Charsets.UTF_8)).use { r ->
            val kopfZeile = r.readLine()?.removePrefix("\uFEFF") ?: return
            val kopf = safeDivide(kopfZeile).mapIndexed { i, n -> n.trim() to i }.toMap()
            val n = kopf.size
            while (true) {
                val z = r.readLine() ?: break
                if (z.isEmpty()) continue
                val f = safeDivide(z)
                if (f.size == n) aktion(Spalten(kopf, f))
            }
        }
    }

    private val MONATE = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

    // "30-SEP-2026" as YYYY-MM-DD, empty for another spelling (a date in ISO form stays).
    internal fun dateOf(s: String): String {
        val t = s.trim()
        if (Regex("\\d{4}-\\d{2}-\\d{2}.*").matches(t)) return t.take(10)
        val m = Regex("^(\\d{1,2})-([A-Za-z]{3})-(\\d{4})$").find(t) ?: return ""
        val mon = MONATE.indexOf(m.groupValues[2].uppercase()) + 1
        if (mon == 0) return ""
        return "%s-%02d-%02d".format(m.groupValues[3], mon, m.groupValues[1].toInt())
    }

    private class Sub(val eingang: String, val cik: String, val name: String, val symbol: String, val plan: Boolean)

    private fun ja(s: String) = s == "1" || s.equals("true", true)

    // Transactions from the three TSV files of a quarter. Only Form 4 (without amendments) with ticker symbol, only purchases and
    // sales on the exchange (code P and S). Same combining as for a single filing.
    fun readFrom(nonderivTrans: ByteArray, submission: () -> ByteArray?, reportingOwner: () -> ByteArray?): List<SecInsider.Geschaeft>? {
        val zeilen = HashMap<String, MutableList<Pair<Long, SecInsider.Zeile>>>()
        readTsv(nonderivTrans) { z ->
            val code = z["TRANS_CODE"]
            if (code != "P" && code != "S") return@readTsv
            val stueck = z["TRANS_SHARES"].trim().toDoubleOrNull() ?: return@readTsv
            val tag = dateOf(z["TRANS_DATE"]).ifEmpty { return@readTsv }
            val sk = z["NONDERIV_TRANS_SK"].trim().toLongOrNull() ?: Long.MAX_VALUE
            zeilen.getOrPut(z["ACCESSION_NUMBER"].trim()) { ArrayList() } +=
                sk to SecInsider.Zeile(
                    code == "P", tag, stueck, z["TRANS_PRICEPERSHARE"].trim().toDoubleOrNull() ?: 0.0,
                    z["SHRS_OWND_FOLWNG_TRANS"].trim().toDoubleOrNull(), z["DIRECT_INDIRECT_OWNERSHIP"].trim() != "I",
                )
        }
        if (zeilen.isEmpty()) return emptyList()
        val subs = HashMap<String, Sub>()
        readTsv(submission() ?: return null) { z ->
            val a = z["ACCESSION_NUMBER"].trim()
            if (a !in zeilen || z["DOCUMENT_TYPE"].trim() != "4") return@readTsv
            val symbol = z["ISSUERTRADINGSYMBOL"].trim().uppercase()
            if (symbol.isBlank() || symbol == "NONE") return@readTsv
            subs[a] = Sub(dateOf(z["FILING_DATE"]), z["ISSUERCIK"].trim().trimStart('0'), z["ISSUERNAME"].trim(), symbol, ja(z["AFF10B5ONE"].trim()))
        }
        if (subs.isEmpty()) return emptyList()
        val melder = HashMap<String, MutableList<SecInsider.Melder>>()
        readTsv(reportingOwner() ?: return null) { z ->
            val a = z["ACCESSION_NUMBER"].trim()
            if (a !in subs) return@readTsv
            val rel = z["RPTOWNER_RELATIONSHIP"].split(',').map { it.trim() }
            melder.getOrPut(a) { ArrayList() } += SecInsider.Melder(
                "Director" in rel, "Officer" in rel, "TenPercentOwner" in rel, "Other" in rel,
                z["RPTOWNER_TITLE"].trim(), z["RPTOWNER_TXT"].trim(), SecInsider.displayNameOf(z["RPTOWNERNAME"].trim()),
            )
        }
        val aus = ArrayList<SecInsider.Geschaeft>()
        for ((a, s) in subs) {
            val m = melder[a] ?: continue
            aus += SecInsider.groupByTopic(a, s.eingang, s.symbol, s.name, s.cik, m, s.plan, zeilen.getValue(a).sortedBy { it.first }.map { it.second })
        }
        return aus
    }

    // Transactions from the ZIP file of a quarter (SUBMISSION.tsv, REPORTINGOWNER.tsv, NONDERIV_TRANS.tsv); null if it is not
    // readable or one of the three files is missing. Each file is read individually so that never more than one is in memory.
    fun readFrom(zip: ByteArray): List<SecInsider.Geschaeft>? {
        fun fileOf(name: String): ByteArray? =
            ZipLeser.readFrom(zip, MAX_TSV) { it.substringAfterLast('/').equals(name, ignoreCase = true) }?.values?.firstOrNull()
        val trans = fileOf("NONDERIV_TRANS.tsv") ?: return null
        return readFrom(trans, { fileOf("SUBMISSION.tsv") }, { fileOf("REPORTINGOWNER.tsv") })
    }
}
