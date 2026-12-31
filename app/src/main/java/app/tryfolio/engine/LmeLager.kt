package app.tryfolio.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream

// Stocks of the London Metal Exchange warehouses. The LME provides per month an Excel file with the daily closing stocks
// (one sheet "Closing Stock", texts as inlineStr). Here it is only read and computed, storage is in
// market/LmeLagerAbruf.kt.
object LmeLager {

    const val BERICHT = "https://www.lme.com/en/market-data/reports-and-data/warehouse-and-stocks-reports"

    // Monthly file about 57 KB, the sheet unpacked about 750 KB
    const val XLSX_MAX = 2_000_000
    const val XML_MAX = 20_000_000

    // Twelve monthly files, starting with the previous month
    const val MONATE = 12

    // Days between 1899-12-30 (Excel's zero point) and 1970-01-01
    private const val EXCEL_ZU_EPOCHE = 25_569L

    // Order of display, the rest follows by symbol
    val REIHENFOLGE = listOf("CA", "AH", "ZS", "NI", "PB", "SN")

    // Month of the file: year and month (1 to 12)
    data class Monat(val jahr: Int, val monat: Int) {
        val schluessel: String get() = "%04d-%02d".format(jahr, monat)
    }

    // The last n months before today's month, newest first; the first is the previous month.
    fun monthsOf(heute: LocalDate, n: Int = MONATE): List<Monat> {
        var m = heute.withDayOfMonth(1).minusMonths(1)
        val l = ArrayList<Monat>()
        repeat(n) { l += Monat(m.year, m.monthValue); m = m.minusMonths(1) }
        return l
    }

    // One trading day: day since 1970-01-01 and stock in tonnes per symbol
    data class Tag(val tag: Long, val bestand: Map<String, Double>)

    // ------------------------------------------------------------ Reading the file

    private fun sheetFromZip(xlsx: ByteArray): String? = runCatching {
        ZipInputStream(ByteArrayInputStream(xlsx)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name != "xl/worksheets/sheet1.xml") continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(65_536)
                while (true) {
                    val n = z.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > XML_MAX) return@use null
                }
                return@use out.toByteArray().toString(Charsets.UTF_8)
            }
            null
        }
    }.getOrNull()

    private val ZEILE = Regex("<row\\b[^>]*?(?:/>|>(.*?)</row>)", RegexOption.DOT_MATCHES_ALL)
    private val ZELLE = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
    private val BEZUG = Regex("\\br=\"([A-Z]+)\\d*\"")
    private val ART = Regex("\\bt=\"([A-Za-z]+)\"")
    private val TEXT = Regex("<t\\b[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL)
    private val WERT = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)

    private fun columnOf(buchstaben: String): Int = buchstaben.fold(0) { a, c -> a * 26 + (c - 'A' + 1) } - 1

    private fun decrypt(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")

    // Cells of a row: column number to text (inlineStr) or number as text
    private fun rowCells(zeile: String): Map<Int, String> {
        val m = HashMap<Int, String>()
        for (z in ZELLE.findAll(zeile)) {
            val kopf = z.groupValues[1]
            val sp = BEZUG.find(kopf)?.groupValues?.get(1)?.let { columnOf(it) } ?: continue
            val inhalt = z.groupValues[2]
            val text = if (ART.find(kopf)?.groupValues?.get(1) == "inlineStr") TEXT.find(inhalt)?.groupValues?.get(1)?.let { decrypt(it) }
            else WERT.find(inhalt)?.groupValues?.get(1)
            if (!text.isNullOrBlank()) m[sp] = text.trim()
        }
        return m
    }

    // Day rows from the text of the sheet. The header row is searched for (cell BusinessDate), the metal columns are
    // below it under their two-capital-letter symbol (Total does not count). Rows without a date, blank rows and
    // missing columns are skipped.
    fun readLeafChunk(xml: String): List<Tag> {
        var datum = -1
        var spalten: Map<Int, String> = emptyMap()
        val tage = ArrayList<Tag>()
        for (r in ZEILE.findAllSparingly(xml)) {
            val z = rowCells(r.groupValues[1])
            if (z.isEmpty()) continue
            if (datum < 0) {
                val d = z.entries.firstOrNull { it.value == "BusinessDate" }?.key ?: continue
                datum = d
                spalten = z.filter { (k, v) -> k != d && v.length == 2 && v.all { it in 'A'..'Z' } }
                continue
            }
            val tag = z[datum]?.toDoubleOrNull()?.takeIf { it > EXCEL_ZU_EPOCHE }?.toLong()?.minus(EXCEL_ZU_EPOCHE) ?: continue
            val b = HashMap<String, Double>()
            for ((k, kuerzel) in spalten) z[k]?.toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }?.let { b[kuerzel] = it }
            if (b.isNotEmpty()) tage += Tag(tag, b)
        }
        return tage.sortedBy { it.tag }.distinctBy { it.tag }
    }

    // Day rows of a monthly file; empty if it is not an LME file.
    fun readFrom(xlsx: ByteArray): List<Tag> = sheetFromZip(xlsx)?.let { readLeafChunk(it) }.orEmpty()

    // Days of two sources into one series sorted by day; for the same day the new entry applies.
    fun mergeEntries(alt: List<Tag>, neu: List<Tag>): List<Tag> =
        (alt + neu).associateBy { it.tag }.values.sortedBy { it.tag }

    // ------------------------------------------------------------ Stored form

    // One line per day: day, then symbol=tonnes separated by semicolons.
    fun persist(tage: List<Tag>): String = tage.joinToString("\n") { t ->
        t.tag.toString() + t.bestand.entries.sortedBy { it.key }.joinToString("") { ";" + it.key + "=" + it.value.toLong() }
    }

    fun loadFrom(text: String): List<Tag> = text.lineSequence().mapNotNull { l ->
        val f = l.split(';')
        val tag = f.firstOrNull()?.trim()?.toLongOrNull() ?: return@mapNotNull null
        val b = HashMap<String, Double>()
        for (p in f.drop(1)) {
            val kv = p.split('=')
            if (kv.size == 2) kv[1].toDoubleOrNull()?.let { b[kv[0]] = it }
        }
        if (b.isEmpty()) null else Tag(tag, b)
    }.toList()

    // ------------------------------------------------------------ Evaluation

    // One metal: stock on the last day, change against the previous month's close in percent (null without comparison
    // or with a previous month's stock of zero) and the history of all loaded days.
    class Metall(val kuerzel: String, val tonnen: Double, val aenderung: Double?, val verlauf: List<Pair<Long, Double>>)

    class Stand(val tag: Long, val metalle: List<Metall>)

    fun rankOf(kuerzel: String): Int = REIHENFOLGE.indexOf(kuerzel).let { if (it < 0) REIHENFOLGE.size else it }

    private fun monthOfMonthIndex(tag: Long): Long = LocalDate.ofEpochDay(tag).let { it.year * 12L + it.monthValue }

    fun evaluate(tage: List<Tag>): Stand? {
        val t = mergeEntries(emptyList(), tage)
        val letzter = t.lastOrNull() ?: return null
        val mon = monthOfMonthIndex(letzter.tag)
        val liste = ArrayList<Metall>()
        for (k in t.flatMap { it.bestand.keys }.distinct()) {
            val jetzt = letzter.bestand[k] ?: continue
            val verlauf = t.mapNotNull { x -> x.bestand[k]?.let { x.tag to it } }
            // Previous month's close: last value in the calendar month before that of the state
            val vor = verlauf.lastOrNull { monthOfMonthIndex(it.first) < mon }?.takeIf { monthOfMonthIndex(it.first) == mon - 1 }?.second
            val aenderung = vor?.takeIf { it > 0 }?.let { (jetzt / it - 1.0) * 100.0 }
            liste += Metall(k, jetzt, aenderung, verlauf)
        }
        if (liste.isEmpty()) return null
        return Stand(letzter.tag, liste.sortedWith(compareBy({ rankOf(it.kuerzel) }, { it.kuerzel })))
    }
}
