package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

// Fallback for stocks without US options [0.76]: volume of the stock options on Euronext (Amsterdam, Brussels, Lisbon,
// Milan, Oslo, Paris), freely accessible at live.euronext.com. The class of the stock options comes via the ISIN,
// the daily volume per call and put from the price tables of the expiries. Here it is only read and computed.
// The volume is in each case only for the current trading day; the column of open contracts is faulty for puts
// (it shows the settlement price) and is not used.
object EuronextOptionen {

    data class Klasse(val symbol: String, val boerse: String)

    // Minimum volume (calls plus puts) from which the distribution is shown; below it it is chance.
    const val MINDESTUMSATZ = 10L

    // Expiries that are queried: the current month and the five following
    const val FAELLIGKEITEN = 6

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val LINK = Regex("/product/stock-options/([A-Z0-9]+)-([A-Z]+)")
    private val SONDER = Regex("weekly|mini|european|cash|daily", RegexOption.IGNORE_CASE)

    // Search query for the ISIN
    fun urlForSearch(isin: String): String = "https://live.euronext.com/en/instrumentSearch/searchJSON?q=" + isin.filter { it.isLetterOrDigit() }

    // Class of the standard stock options from the search response; null if Euronext has none or the
    // response is unreadable. Weekly, mini, European and cash series do not count as long as there is a normal one.
    fun classFor(antwort: String): Klasse? {
        val liste = runCatching { json.parseToJsonElement(antwort).jsonArray }.getOrNull() ?: return null
        val treffer = liste.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val link = o["link"]?.runCatching { jsonPrimitive.contentOrNull }?.getOrNull().orEmpty()
            val name = o["name"]?.runCatching { jsonPrimitive.contentOrNull }?.getOrNull().orEmpty()
            val m = LINK.find(link) ?: return@mapNotNull null
            Klasse(m.groupValues[1], m.groupValues[2]) to name
        }
        val normal = treffer.firstOrNull { !SONDER.containsMatchIn(it.second) && it.first.symbol.firstOrNull()?.isLetter() == true }
        return (normal ?: treffer.firstOrNull())?.first
    }

    // Address of the price tables and form fields: per expiry one field md[] in the format 01-MM-JJJJ.
    fun tableUrl(k: Klasse): String = "https://live.euronext.com/en/ajax/submitOptionsForm/stock-options/${k.symbol}/${k.boerse}"

    fun formOf(jahr: Int, monat: Int, anzahl: Int = FAELLIGKEITEN): List<Pair<String, String>> {
        val felder = ArrayList<Pair<String, String>>()
        var j = jahr
        var m = monat
        repeat(anzahl) {
            felder += "md[]" to (if (m < 10) "01-0$m-$j" else "01-$m-$j")
            m++
            if (m > 12) { m = 1; j++ }
        }
        felder += "ps" to "extended"
        return felder
    }

    private val TABELLE = Regex("<table[^>]*class=\"(calls|puts)_table[^>]*>([\\s\\S]*?)</table>")
    private val ZEILE = Regex("<tr[^>]*>([\\s\\S]*?)</tr>")
    private val KOPF = Regex("<th[^>]*>([\\s\\S]*?)</th>")
    private val ZELLE = Regex("<td[^>]*>([\\s\\S]*?)</td>")
    private val TAG = Regex("<[^>]*>")

    private fun text(s: String): String = s.replace(TAG, "").replace("&nbsp;", " ").trim()

    // Volume of the day (column Day Vol) of all calls and all puts across all delivered expiries as a
    // pair (calls, puts); null if the response contains no table of this kind.
    fun callPutTotals(html: String): Pair<Long, Long>? {
        var calls = 0L
        var puts = 0L
        var gefunden = false
        for (t in TABELLE.findAllSparingly(html)) {
            val art = t.groupValues[1]
            val koerper = t.groupValues[2]
            val spalte = KOPF.findAllSparingly(koerper).map { text(it.groupValues[1]) }.toList().indexOf("Day Vol")
            if (spalte < 0) continue
            gefunden = true
            var summe = 0L
            for (z in ZEILE.findAllSparingly(koerper)) {
                val zellen = ZELLE.findAll(z.groupValues[1]).map { text(it.groupValues[1]) }.toList()
                if (spalte >= zellen.size) continue
                summe += (zellen[spalte].replace(",", "").toDoubleOrNull() ?: 0.0).toLong()
            }
            if (art == "calls") calls += summe else puts += summe
        }
        return if (gefunden) calls to puts else null
    }
}
