package app.tryfolio.market

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

// Eurostat Dissemination REST API (CC BY 4.0, no API key).
// Delivers HICP inflation (prc_hicp_minr, annual rate RCH_A; prc_hicp_manr ends in December 2025) and the monthly unemployment rate (une_rt_m) in JSON-stat 2.0 format.
object EurostatApi {

    const val QUELLE_NAME = "Eurostat (CC BY 4.0)"
    const val QUELLE_URL = "https://ec.europa.eu/eurostat/"
    private const val BASIS = "https://ec.europa.eu/eurostat/api/dissemination/statistics/1.0/data"
    private const val CACHE_MS = 24L * 3_600_000L

    private val api by lazy { MarketApi() }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    // Eurostat country codes for EU27, euro area and EFTA. Greece uses the code EL at Eurostat.
    private val EUROPA_GEO = setOf(
        "EA20", "EU27_2020",
        "AT", "BE", "BG", "CY", "CZ", "DE", "DK", "EE", "EL", "ES", "FI", "FR",
        "HR", "HU", "IE", "IT", "LT", "LU", "LV", "MT", "NL", "PL", "PT", "RO",
        "SE", "SI", "SK", "NO", "CH", "IS",
    )

    data class Datenpunkt(
        val periode: String,
        val wert: Double,
    )

    data class Reihe(
        val geo: String,
        val punkte: List<Datenpunkt>,
    ) {
        val aktuell: Datenpunkt? get() = punkte.lastOrNull()
        val vormonat: Datenpunkt? get() = if (punkte.size >= 2) punkte[punkte.size - 2] else null
    }

    data class LandStand(
        val geo: String,
        val istEuroraumFallback: Boolean,
        val hvpi: Reihe?,
        val arbeitslosigkeit: Reihe?,
        val abgerufenMs: Long = 0L,
    ) {
        val vorhanden: Boolean get() = hvpi?.aktuell != null || arbeitslosigkeit?.aktuell != null
    }

    private class CacheEintrag(val wert: LandStand?, val zeit: Long)

    private val cache = ConcurrentHashMap<String, CacheEintrag>()

    // Maps an ISO-2 country code to a Eurostat geo code (e.g. GR -> EL, DE -> DE).
    fun eurostatGeo(iso2: String): String? {
        val code = iso2.trim().uppercase()
        if (code.isEmpty()) return null
        val mapped = when (code) {
            "GR" -> "EL"
            "EU" -> "EU27_2020"
            "EA" -> "EA20"
            else -> code
        }
        return mapped.takeIf { it in EUROPA_GEO }
    }

    fun hicpUrl(geo: String = "EA20", lastTimePeriod: Int = 12): String =
        "$BASIS/prc_hicp_minr?geo=${geo.trim().uppercase()}&coicop18=TOTAL&unit=RCH_A&lastTimePeriod=$lastTimePeriod"

    fun unemploymentUrl(geo: String = "EA20", lastTimePeriod: Int = 12): String =
        "$BASIS/une_rt_m?geo=${geo.trim().uppercase()}&s_adj=SA&age=TOTAL&sex=T&unit=PC_ACT&lastTimePeriod=$lastTimePeriod"

    // Clean JSON-stat 2.0 parser for Eurostat answers.
    // Supports value as an object (flat index as string) as well as an array, and category.index as an object or array.
    fun parseJsonStat(
        text: String,
        zielGeo: String? = null,
        bevorzugeDimensionen: Map<String, String> = emptyMap(),
    ): List<Datenpunkt> = runCatching {
        val root = json.parseToJsonElement(text).jsonObject
        val ids = root["id"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: return emptyList()
        val sizes = root["size"]?.jsonArray?.mapNotNull { it.jsonPrimitive.intOrNull } ?: return emptyList()
        if (ids.isEmpty() || ids.size != sizes.size) return emptyList()
        val dims = root["dimension"]?.jsonObject ?: return emptyList()
        val valueEl = root["value"] ?: return emptyList()

        val timeDimIndex = ids.indexOf("time")
        if (timeDimIndex < 0) return emptyList()

        // Compute row-major strides for the flat index
        val strides = IntArray(sizes.size)
        var acc = 1
        for (i in sizes.lastIndex downTo 0) {
            strides[i] = acc
            acc *= sizes[i].coerceAtLeast(1)
        }

        // Determine fixed indices for all non-time dimensions
        val fixedOffsets = IntArray(ids.size)
        for (i in ids.indices) {
            if (i == timeDimIndex) continue
            val dimId = ids[i]
            val catIndex = categoryIndexMap(dims[dimId]?.jsonObject)
            val gewuenscht = when (dimId) {
                "geo" -> zielGeo?.trim()?.uppercase() ?: bevorzugeDimensionen["geo"]
                else -> bevorzugeDimensionen[dimId]
            }
            val pos = when {
                gewuenscht != null && catIndex.containsKey(gewuenscht) -> catIndex[gewuenscht]!!
                gewuenscht != null && sizes[i] > 1 -> return emptyList()
                else -> 0
            }
            fixedOffsets[i] = pos
        }

        val timeMap = categoryIndexMap(dims["time"]?.jsonObject)
        if (timeMap.isEmpty()) return emptyList()

        var basisOffset = 0
        for (i in ids.indices) {
            if (i != timeDimIndex) basisOffset += fixedOffsets[i] * strides[i]
        }

        val punkte = ArrayList<Datenpunkt>(timeMap.size)
        for ((periode, tIdx) in timeMap) {
            val flatIdx = basisOffset + tIdx * strides[timeDimIndex]
            val wert = readValue(valueEl, flatIdx) ?: continue
            if (wert.isFinite()) {
                punkte += Datenpunkt(periode = periode, wert = wert)
            }
        }
        punkte.sortedBy { it.periode }
    }.getOrDefault(emptyList())

    fun parseHvpi(text: String, geo: String = "EA20"): Reihe? {
        val punkte = parseJsonStat(
            text = text,
            zielGeo = geo,
            bevorzugeDimensionen = mapOf("coicop" to "CP00", "coicop18" to "TOTAL", "unit" to "RCH_A"),
        )
        return if (punkte.isEmpty()) null else Reihe(geo = geo.trim().uppercase(), punkte = punkte)
    }

    fun parseUnemployment(text: String, geo: String = "EA20"): Reihe? {
        val punkte = parseJsonStat(
            text = text,
            zielGeo = geo,
            bevorzugeDimensionen = mapOf("s_adj" to "SA", "age" to "TOTAL", "sex" to "T", "unit" to "PC_ACT"),
        )
        return if (punkte.isEmpty()) null else Reihe(geo = geo.trim().uppercase(), punkte = punkte)
    }

    // Loads HICP and unemployment for a European country (or EA20 as a euro area overview).
    suspend fun loadCountryStats(iso2: String, fallbackEuroraum: Boolean = true): LandStand? {
        val direkt = eurostatGeo(iso2)
        val geo = direkt ?: if (fallbackEuroraum) "EA20" else return null
        val istFallback = direkt == null
        val jetzt = System.currentTimeMillis()
        cache[geo]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { cached ->
            return cached.wert?.copy(istEuroraumFallback = istFallback)
        }

        val ergebnis = runCatching {
            coroutineScope {
                val hvpiJob = async { fetchTextOrNull(hicpUrl(geo))?.let { parseHvpi(it, geo) } }
                val uneJob = async { fetchTextOrNull(unemploymentUrl(geo))?.let { parseUnemployment(it, geo) } }
                LandStand(
                    geo = geo,
                    istEuroraumFallback = istFallback,
                    hvpi = hvpiJob.await(),
                    arbeitslosigkeit = uneJob.await(),
                    abgerufenMs = jetzt,
                )
            }
        }.getOrNull()

        return if (ergebnis != null && ergebnis.vorhanden) {
            cache[geo] = CacheEintrag(ergebnis, jetzt)
            ergebnis
        } else {
            cache[geo]?.wert?.copy(istEuroraumFallback = istFallback)
        }
    }

    private suspend fun fetchTextOrNull(url: String): String? = runCatching {
        api.buildRequest(url, kopf, max = 512_000).takeIf { it.ok }?.text
    }.getOrNull()

    private fun categoryIndexMap(dimObj: JsonObject?): Map<String, Int> {
        val indexEl = dimObj?.get("category")?.jsonObject?.get("index") ?: return emptyMap()
        return when (indexEl) {
            is JsonObject -> buildMap {
                for ((k, v) in indexEl) {
                    val idx = runCatching { v.jsonPrimitive.intOrNull }.getOrNull() ?: continue
                    put(k, idx)
                }
            }
            is JsonArray -> buildMap {
                indexEl.forEachIndexed { idx, el ->
                    val k = runCatching { el.jsonPrimitive.contentOrNull }.getOrNull() ?: return@forEachIndexed
                    put(k, idx)
                }
            }
            else -> emptyMap()
        }
    }

    private fun readValue(valueEl: JsonElement, flatIdx: Int): Double? = when (valueEl) {
        is JsonObject -> valueEl[flatIdx.toString()]?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
        is JsonArray -> valueEl.getOrNull(flatIdx)?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
        else -> null
    }
}
