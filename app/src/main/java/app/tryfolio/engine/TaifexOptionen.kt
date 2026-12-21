package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

// Fallback for stocks from Taiwan without US options [0.76]: open data of TAIFEX (without registration). The list of
// stock options maps stock code and contract symbol, the daily options report gives volume and open
// interest per contract. The report is large (all options, 4 MB); the stock options are at the beginning.
object TaifexOptionen {

    const val LISTE_URL = "https://openapi.taifex.com.tw/v1/SSOLists"
    const val BERICHT_URL = "https://openapi.taifex.com.tw/v1/DailyMarketReportOpt"

    // The stock options occupy the first 1.5 MB of the report, the index options follow after that
    const val BERICHT_MAX = 1_700_000

    private val SYMBOL = Regex("^([0-9]{4,6}[A-Z]?)\\.TWO?$")

    // TAIFEX stock code for the Yahoo ticker (2317.TW becomes 2317); null for other tickers.
    fun code(yahooSymbol: String): String? = SYMBOL.matchEntire(yahooSymbol.uppercase())?.groupValues?.get(1)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Contract symbol per stock code from the list of stock options; empty for an unreadable response.
    fun contractMap(liste: String): Map<String, String> {
        val a = runCatching { json.parseToJsonElement(liste) as JsonArray }.getOrNull() ?: return emptyMap()
        val aus = HashMap<String, String>()
        for (e in a) {
            val o = e as? JsonObject ?: continue
            val v = o["Contract"]?.runCatching { jsonPrimitive.contentOrNull }?.getOrNull() ?: continue
            val c = o["StockCode"]?.runCatching { jsonPrimitive.contentOrNull }?.getOrNull() ?: continue
            aus[c] = v
        }
        return aus
    }

    // Column CallPut: a call option is called 買權 in Chinese; the night session is called 盤後
    private const val CALL = "買權"
    private const val NACHT = "盤後"
    private val ZEILE = Regex("\"Contract\":\"([A-Z0-9]+)\"[^}]*?\"CallPut\":\"([^\"]*)\"[^}]*?\"Volume\":\"([^\"]*)\"[^}]*?\"OpenInterest\":\"([^\"]*)\"[^}]*?\"TradingSession\":\"([^\"]*)\"")

    // Totals per contract from the report (also truncated); only the requested contracts. Open interest
    // counts only in regular trading, so that the night session does not bring it twice.
    fun readFrom(bericht: String, vertraege: Set<String>): Map<String, OptionsZahlen> {
        val summen = HashMap<String, LongArray>()
        for (m in ZEILE.findAllSparingly(bericht)) {
            val v = m.groupValues[1]
            if (v !in vertraege) continue
            val s = summen.getOrPut(v) { LongArray(4) }
            val c = if (m.groupValues[2] == CALL) 0 else 1
            s[c] += m.groupValues[3].toLongOrNull() ?: 0L
            if (m.groupValues[5] != NACHT) s[2 + c] += m.groupValues[4].toLongOrNull() ?: 0L
        }
        return summen.mapValues { (_, s) -> OptionsZahlen(s[0], s[1], s[2], s[3]) }
    }
}
