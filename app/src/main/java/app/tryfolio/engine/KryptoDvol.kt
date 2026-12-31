package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.ln
import kotlin.math.sqrt

// DVOL (0.88): volatility index of the Deribit exchange for Bitcoin and Ether, the expected fluctuation of the next 30 days
// derived from option prices, annualised (in %). Plus the realised fluctuation of the last 30 days from the
// daily closing prices of the perpetual contract. Deribit's terms allow market data only for personal
// use: the app fetches on the device, displays and stores nothing (market/KryptoAbrufe.kt, memory only).
object KryptoDvol {

    private const val API = "https://www.deribit.com/api/v2/public"
    const val TAGE = 30
    private const val JAHRESTAGE = 365.0

    // DVOL exists only for these two assets
    fun currencyOf(basis: String?): String? = basis?.takeIf { it == "BTC" || it == "ETH" }

    // Expected (DVOL) and realised fluctuation in % p. a.; realised is missing with too short a price series
    data class Stand(val dvol: Double, val realisiert: Double?)

    fun dvolUrl(basis: String, von: Long, bis: Long) =
        "$API/get_volatility_index_data?currency=$basis&resolution=86400&start_timestamp=$von&end_timestamp=$bis"

    fun indexPriceUrl(basis: String, von: Long, bis: Long) =
        "$API/get_tradingview_chart_data?instrument_name=$basis-PERPETUAL&resolution=1D&start_timestamp=$von&end_timestamp=$bis"

    private fun asObject(json: String): JsonObject? = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull()

    private fun numberFrom(e: kotlinx.serialization.json.JsonElement?): Double? = (e as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() }

    // Daily candles [time, open, high, low, close] of the index: close per day (time in ms), oldest first
    fun parseDvol(json: String): List<Pair<Long, Double>> {
        val daten = ((asObject(json)?.get("result") as? JsonObject)?.get("data") as? JsonArray).orEmpty()
        return daten.mapNotNull { e ->
            val k = e as? JsonArray ?: return@mapNotNull null
            val zeit = numberFrom(k.getOrNull(0))?.toLong() ?: return@mapNotNull null
            val schluss = numberFrom(k.getOrNull(4))?.takeIf { it > 0 } ?: return@mapNotNull null
            zeit to schluss
        }.sortedBy { it.first }
    }

    // Closing prices per day (time in ms), oldest first
    fun parseCryptoPrices(json: String): List<Pair<Long, Double>> {
        val r = asObject(json)?.get("result") as? JsonObject ?: return emptyList()
        val zeiten = (r["ticks"] as? JsonArray).orEmpty()
        val schluss = (r["close"] as? JsonArray).orEmpty()
        if (zeiten.size != schluss.size) return emptyList()
        return zeiten.indices.mapNotNull { i ->
            val z = numberFrom(zeiten[i])?.toLong() ?: return@mapNotNull null
            val k = numberFrom(schluss[i])?.takeIf { it > 0 } ?: return@mapNotNull null
            z to k
        }.sortedBy { it.first }
    }

    // Realised fluctuation: standard deviation of the daily logarithmic returns of the last tage days, annualised
    // (square root of 365) in %. At least 20 returns, else null.
    fun realizedVolatility(kurse: List<Pair<Long, Double>>, tage: Int = TAGE): Double? {
        val k = kurse.takeLast(tage + 1)
        if (k.size < 21) return null
        val r = (1 until k.size).map { ln(k[it].second / k[it - 1].second) }
        val mittel = r.average()
        val varianz = r.sumOf { (it - mittel) * (it - mittel) } / (r.size - 1)
        return sqrt(varianz) * sqrt(JAHRESTAGE) * 100.0
    }

    fun stateOf(dvol: List<Pair<Long, Double>>, kurse: List<Pair<Long, Double>>): Stand? {
        val d = dvol.lastOrNull()?.second ?: return null
        return Stand(d, realizedVolatility(kurse))
    }
}
