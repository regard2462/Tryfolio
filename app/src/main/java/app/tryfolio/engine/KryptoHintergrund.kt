package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant

// Background on crypto assets (0.78): funding rate and open interest of the perpetual contracts, circulating supply of the
// stablecoins and capital locked in DeFi. Addresses and parsers are here, the fetches in market/KryptoAbrufe.kt.
// The sources' terms permit the fetch for one's own, non-commercial use: the app loads on the
// device, bundles nothing and stores nothing permanently.
object KryptoHintergrund {

    private const val TAG_MS = 86_400_000L
    private const val STUNDEN_JE_JAHR = 24 * 365

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.numberFrom(k: String): Double? = text(k)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun asObject(json: String): JsonObject? = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull()

    // Currency symbol from the app's symbol: „BTC-EUR“ becomes BTC, „UNI7083-EUR“ becomes UNI. Null for a different structure.
    fun basisOf(symbol: String): String? =
        Regex("^([A-Z]{2,10})\\d*-[A-Z]{3,4}$").find(symbol.trim().uppercase())?.groupValues?.get(1)

    // ------------------------------------------------------------ Funding rate

    // Rate per eight hours and annualised (both in %), open interest in dollars, daily mean of the rate
    // annualised (time in ms, %), name of the exchange.
    data class Finanzierung(val quelle: String, val satz8h: Double, val jahr: Double, val offenDollar: Double?, val verlauf: List<Pair<Long, Double>>)

    // From the rate per hour (as a fraction) the rate per eight hours and per year in %.
    fun rate8h(jeStunde: Double): Double = jeStunde * 8 * 100
    fun yearFor(jeStunde: Double): Double = jeStunde * STUNDEN_JE_JAHR * 100

    // Daily mean of the hourly rates, annualised, for the last tage days up to the most recent value.
    fun dailyAverages(stunden: List<Pair<Long, Double>>, tage: Int = 42): List<Pair<Long, Double>> {
        if (stunden.isEmpty()) return emptyList()
        val ab = stunden.maxOf { it.first } / TAG_MS - tage + 1
        return stunden.filter { it.first / TAG_MS >= ab && it.second.isFinite() }.groupBy { it.first / TAG_MS }
            .map { (tag, werte) -> tag * TAG_MS to yearFor(werte.map { it.second }.average()) }.sortedBy { it.first }
    }

    // First exchange: perpetual contracts in dollars, Bitcoin is called XBT there.
    const val KRAKEN = "Kraken Futures"
    const val KRAKEN_SEITE = "https://www.kraken.com/features/futures"
    private const val KRAKEN_API = "https://futures.kraken.com/derivatives/api"

    fun krakenContract(basis: String): String = "PF_" + (if (basis == "BTC") "XBT" else basis) + "USD"
    fun krakenStateUrl(basis: String) = "$KRAKEN_API/v3/tickers/${krakenContract(basis)}"
    fun krakenHistoryUrl(basis: String) = "$KRAKEN_API/v4/historicalfundingrates?symbol=${krakenContract(basis)}"

    // Rate per hour (fraction) and open interest in dollars (units times mark price).
    data class Stand(val jeStunde: Double, val offenDollar: Double?)

    fun parseKrakenState(json: String): Stand? {
        val t = asObject(json)?.get("ticker") as? JsonObject ?: return null
        if (t.text("tag") != "perpetual") return null
        val satz = t.numberFrom("relativeFundingRate") ?: return null
        val kurs = t.numberFrom("markPrice")?.takeIf { it > 0 }
        val offen = t.numberFrom("openInterest")?.takeIf { it >= 0 }
        return Stand(satz, if (kurs != null && offen != null) offen * kurs else null)
    }

    // Hourly rates (time in ms, fraction per hour); the exchange delivers a year, the last weeks are needed.
    fun parseKrakenHistory(json: String): List<Pair<Long, Double>> =
        (asObject(json)?.get("rates") as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val zeit = o.text("timestamp")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return@mapNotNull null
            val satz = o.numberFrom("relativeFundingRate") ?: return@mapNotNull null
            zeit to satz
        }

    // Second exchange as fallback: Bitcoin and Ether as a contract in the coin itself, the others in USDC.
    const val DERIBIT = "Deribit"
    const val DERIBIT_SEITE = "https://www.deribit.com"
    private const val DERIBIT_API = "https://www.deribit.com/api/v2/public"

    fun deribitContract(basis: String): String = if (basis == "BTC" || basis == "ETH") "$basis-PERPETUAL" else "${basis}_USDC-PERPETUAL"
    fun deribitStateUrl(basis: String) = "$DERIBIT_API/ticker?instrument_name=${deribitContract(basis)}"
    fun deribitHistoryUrl(basis: String, von: Long, bis: Long) =
        "$DERIBIT_API/get_funding_rate_history?instrument_name=${deribitContract(basis)}&start_timestamp=$von&end_timestamp=$bis"

    // funding_8h is the rate of the last eight hours. Open interest: for the contracts in the coin itself
    // already in dollars, for USDC contracts in units.
    fun parseDeribitState(json: String, basis: String): Stand? {
        val r = asObject(json)?.get("result") as? JsonObject ?: return null
        val satz = r.numberFrom("funding_8h") ?: return null
        val offen = r.numberFrom("open_interest")?.takeIf { it >= 0 }
        val dollar = if (basis == "BTC" || basis == "ETH") offen else r.numberFrom("mark_price")?.takeIf { it > 0 }?.let { k -> offen?.times(k) }
        return Stand(satz / 8, dollar)
    }

    fun parseDeribitHistory(json: String): List<Pair<Long, Double>> =
        (asObject(json)?.get("result") as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val zeit = o.text("timestamp")?.toLongOrNull() ?: return@mapNotNull null
            val satz = o.numberFrom("interest_1h") ?: return@mapNotNull null
            zeit to satz
        }

    fun fundingData(quelle: String, stand: Stand, stunden: List<Pair<Long, Double>>): Finanzierung =
        Finanzierung(quelle, rate8h(stand.jeStunde), yearFor(stand.jeStunde), stand.offenDollar, dailyAverages(stunden))

    // ------------------------------------------------------------ DefiLlama: stablecoins and locked capital

    const val LLAMA = "DefiLlama"
    const val LLAMA_SEITE = "https://defillama.com"
    const val STABLE_ADRESSE = "https://stablecoins.llama.fi/stablecoincharts/all"
    const val TVL_ADRESSE = "https://api.llama.fi/v2/historicalChainTvl"

    fun tvlUrl(kette: String) = "$TVL_ADRESSE/$kette"

    // Chain of an asset under the name the source uses. Only assets that are themselves a chain; tokens on other
    // chains (such as Chainlink, Uniswap) have none.
    private val KETTEN = mapOf(
        "BTC" to "Bitcoin", "ETH" to "Ethereum", "SOL" to "Solana", "BNB" to "BSC", "TRX" to "Tron", "AVAX" to "Avalanche",
        "ADA" to "Cardano", "ATOM" to "CosmosHub", "ALGO" to "Algorand", "HBAR" to "Hedera", "ICP" to "ICP", "XTZ" to "Tezos",
        "VET" to "VeChain", "CRO" to "Cronos", "POL" to "Polygon", "XLM" to "Stellar", "LTC" to "Litecoin", "XRP" to "XRPL",
        "NEAR" to "Near", "SUI" to "Sui", "APT" to "Aptos", "ETC" to "EthereumClassic", "BCH" to "Bitcoincash", "FIL" to "Filecoin",
        "DOGE" to "Doge", "ARB" to "Arbitrum",
    )

    fun chainOf(basis: String?): String? = KETTEN[basis]

    private fun epochSeconds(e: JsonElement?): Long? = (e as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.takeIf { it > 0 }

    // Circulating supply of all stablecoins in dollars per day (time in ms): sum over all pegs (dollar, euro and others).
    fun parseStablecoins(json: String, tage: Int = 365): List<Pair<Long, Double>> = runCatching {
        val liste = (Json.parseToJsonElement(json) as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val zeit = epochSeconds(o["date"]) ?: return@mapNotNull null
            val summe = (o["totalCirculatingUSD"] as? JsonObject)?.values
                ?.sumOf { (it as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { v -> v.isFinite() && v > 0 } ?: 0.0 } ?: return@mapNotNull null
            if (summe > 0) zeit * 1000 to summe else null
        }
        liste.sortedBy { it.first }.takeLast(tage)
    }.getOrDefault(emptyList())

    // Capital locked in DeFi in dollars per day (time in ms), total or for one chain.
    fun parseTvl(json: String, tage: Int = 365): List<Pair<Long, Double>> = runCatching {
        val liste = (Json.parseToJsonElement(json) as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val zeit = epochSeconds(o["date"]) ?: return@mapNotNull null
            val wert = o.numberFrom("tvl")?.takeIf { it > 0 } ?: return@mapNotNull null
            zeit * 1000 to wert
        }
        liste.sortedBy { it.first }.takeLast(tage)
    }.getOrDefault(emptyList())

    // Change in % against the value tage days ago (the last value on or before that day). Null without a comparison value.
    fun changeBetween(reihe: List<Pair<Long, Double>>, tage: Int = 30): Double? {
        val letzter = reihe.lastOrNull() ?: return null
        val frueher = reihe.lastOrNull { it.first <= letzter.first - tage * TAG_MS }?.second?.takeIf { it > 0 } ?: return null
        return (letzter.second / frueher - 1) * 100
    }
}
