package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Market values of the Moscow Exchange via the public ISS API (iss.moex.com, without login, delayed by
// 15 minutes): market data of the board TQBR with ISSUECAPITALIZATION in rubles. One fetch returns all stocks.
object Moex {
    const val ADRESSE = "https://iss.moex.com/iss/engines/stock/markets/shares/boards/TQBR/securities.json?iss.meta=off&iss.only=marketdata&marketdata.columns=SECID,ISSUECAPITALIZATION"
    const val WAEHRUNG = "RUB"
    const val GUELTIG_MS = 24 * 3_600_000L

    private val json = Json { ignoreUnknownKeys = true }

    // [0.73] Daily candles of a security (board TQBR): closing price per trading day in rubles, oldest first.
    // tag: day since 1970 (epoch day).
    class Kerze(val tag: Long, val schluss: Double)

    const val KERZEN_GUELTIG_MS = 3_600_000L

    // von in the format YYYY-MM-DD; interval=24 are daily candles
    fun candleUrl(kennung: String, von: String): String =
        "https://iss.moex.com/iss/engines/stock/markets/shares/boards/TQBR/securities/$kennung/candles.json?iss.meta=off&interval=24&from=$von"

    // Response: {"candles":{"columns":["open","close","high","low","value","volume","begin","end"],"data":[[..,"2025-11-10 00:00:00",..]]}}
    fun candlesFor(text: String): List<Kerze> = runCatching {
        val k = json.parseToJsonElement(text).jsonObject["candles"]!!.jsonObject
        val spalten = k["columns"]!!.jsonArray.map { it.jsonPrimitive.content }
        val iSchluss = spalten.indexOf("close")
        val iBeginn = spalten.indexOf("begin")
        if (iSchluss < 0 || iBeginn < 0) return@runCatching emptyList()
        k["data"]!!.jsonArray.mapNotNull { z ->
            val a = z as? JsonArray ?: return@mapNotNull null
            val c = a.getOrNull(iSchluss)?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val t = a.getOrNull(iBeginn)?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.take(10) ?: return@mapNotNull null
            val tag = runCatching { java.time.LocalDate.parse(t).toEpochDay() }.getOrNull() ?: return@mapNotNull null
            if (c > 0) Kerze(tag, c) else null
        }.sortedBy { it.tag }
    }.getOrDefault(emptyList())

    // Response: {"marketdata":{"columns":["SECID","ISSUECAPITALIZATION"],"data":[["GAZP",3.1E12], ...]}}; securities without a number are missing.
    fun readFrom(text: String): Map<String, Double> = runCatching {
        val daten = json.parseToJsonElement(text).jsonObject["marketdata"]!!.jsonObject["data"]!!.jsonArray
        val aus = HashMap<String, Double>()
        for (z in daten) {
            val a = z as? JsonArray ?: continue
            val id = a.getOrNull(0)?.jsonPrimitive?.content ?: continue
            val v = a.getOrNull(1)?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull ?: continue
            if (v > 0) aus[id] = v
        }
        aus
    }.getOrDefault(emptyMap())
}
