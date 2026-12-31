package app.tryfolio.market

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

// Public Bitcoin on-chain data from mempool.space (AGPL-3.0, no API key, direct fetch from the end device).
// Delivers recommended transaction fees, mempool load as well as hashrate and mining difficulty.
object MempoolSpaceApi {

    const val QUELLE_NAME = "mempool.space"
    const val QUELLE_URL = "https://mempool.space/"

    const val FEES_URL = "https://mempool.space/api/v1/fees/recommended"
    const val MEMPOOL_URL = "https://mempool.space/api/mempool"
    const val HASHRATE_1M_URL = "https://mempool.space/api/v1/mining/hashrate/1m"

    private const val CACHE_MS = 10L * 60_000L
    private const val EH_DIVISOR = 1e18
    private const val SAT_PRO_BTC = 100_000_000.0

    private val api by lazy { MarketApi() }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    data class Gebuehren(
        val fastestFee: Int,
        val halfHourFee: Int,
        val hourFee: Int,
        val minimumFee: Int,
        val economyFee: Int? = null,
    )

    data class MempoolStand(
        val count: Int,
        val vsize: Long,
        val totalFeeSat: Long,
    ) {
        val vsizeMb: Double get() = vsize / 1_000_000.0
        val totalFeeBtc: Double get() = totalFeeSat / SAT_PRO_BTC
    }

    data class MiningStand(
        val hashrateEhs: Double?,
        val difficulty: Double?,
        val zeitpunktMs: Long? = null,
    ) {
        val difficultyTrillion: Double? get() = difficulty?.let { it / 1e12 }
    }

    data class BitcoinOnChain(
        val gebuehren: Gebuehren?,
        val mempool: MempoolStand?,
        val mining: MiningStand?,
        val abgerufenMs: Long = 0L,
    ) {
        val vorhanden: Boolean get() = gebuehren != null || mempool != null || mining != null
    }

    private class CacheEintrag(val wert: BitcoinOnChain, val zeit: Long)

    @Volatile
    private var cache: CacheEintrag? = null

    // Checks whether a symbol belongs to Bitcoin (BTC, BTC-USD, BTC-EUR, XBT etc.).
    fun isBitcoin(symbol: String): Boolean {
        val s = symbol.trim().uppercase()
        if (s.isEmpty()) return false
        val basis = s.substringBefore('-').substringBefore('/').substringBefore('.')
        return basis == "BTC" || basis == "XBT" || basis == "BTCUSD" || basis == "BTCEUR"
    }

    fun parseFees(text: String): Gebuehren? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val fastest = o.intVal("fastestFee") ?: return null
        val halfHour = o.intVal("halfHourFee") ?: return null
        val hour = o.intVal("hourFee") ?: return null
        val minimum = o.intVal("minimumFee") ?: return null
        Gebuehren(
            fastestFee = fastest,
            halfHourFee = halfHour,
            hourFee = hour,
            minimumFee = minimum,
            economyFee = o.intVal("economyFee"),
        )
    }.getOrNull()

    fun parseMempool(text: String): MempoolStand? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val count = o.intVal("count") ?: return null
        val vsize = o.longVal("vsize") ?: return null
        val totalFee = o.longVal("total_fee") ?: return null
        MempoolStand(count = count, vsize = vsize, totalFeeSat = totalFee)
    }.getOrNull()

    fun parseMining(text: String): MiningStand? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val hashrates = o["hashrates"] as? JsonArray
        val diffs = o["difficulty"] as? JsonArray
        val lastHashObj = hashrates?.lastOrNull() as? JsonObject
        val lastDiffObj = diffs?.lastOrNull() as? JsonObject

        val rawHash = o.dblVal("currentHashrate") ?: lastHashObj?.dblVal("avgHashrate")
        val rawDiff = o.dblVal("currentDifficulty") ?: lastDiffObj?.dblVal("difficulty")
        val tsSec = lastHashObj?.longVal("timestamp") ?: lastDiffObj?.longVal("time")

        if (rawHash == null && rawDiff == null) return null
        MiningStand(
            hashrateEhs = rawHash?.takeIf { it > 0.0 }?.let { it / EH_DIVISOR },
            difficulty = rawDiff?.takeIf { it > 0.0 },
            zeitpunktMs = tsSec?.let { if (it < 10_000_000_000L) it * 1000L else it },
        )
    }.getOrNull()

    suspend fun loadFrom(): BitcoinOnChain? {
        val jetzt = System.currentTimeMillis()
        cache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }

        val ergebnis = runCatching {
            coroutineScope {
                val fJob = async { fetchTextOrNull(FEES_URL, 64_000)?.let(::parseFees) }
                val mJob = async { fetchTextOrNull(MEMPOOL_URL, 256_000)?.let(::parseMempool) }
                val hJob = async { fetchTextOrNull(HASHRATE_1M_URL, 512_000)?.let(::parseMining) }
                BitcoinOnChain(
                    gebuehren = fJob.await(),
                    mempool = mJob.await(),
                    mining = hJob.await(),
                    abgerufenMs = jetzt,
                )
            }
        }.getOrNull()

        return if (ergebnis != null && ergebnis.vorhanden) {
            cache = CacheEintrag(ergebnis, jetzt)
            ergebnis
        } else {
            cache?.wert
        }
    }

    private suspend fun fetchTextOrNull(url: String, max: Int): String? = runCatching {
        api.buildRequest(url, kopf, max = max).takeIf { it.ok }?.text
    }.getOrNull()

    private fun JsonObject.intVal(key: String): Int? =
        this[key]?.let { runCatching { it.jsonPrimitive.intOrNull ?: it.jsonPrimitive.doubleOrNull?.toInt() }.getOrNull() }

    private fun JsonObject.longVal(key: String): Long? =
        this[key]?.let { runCatching { it.jsonPrimitive.longOrNull ?: it.jsonPrimitive.doubleOrNull?.toLong() }.getOrNull() }

    private fun JsonObject.dblVal(key: String): Double? =
        this[key]?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }?.takeIf { it.isFinite() }
}
