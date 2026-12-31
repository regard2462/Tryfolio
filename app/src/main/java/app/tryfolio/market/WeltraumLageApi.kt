package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Space weather, natural events and rocket launches:
// 1. NOAA SWPC, solar flares of the last seven days (US government, public domain, without a key).
// 2. NASA EONET v3, open natural events (public domain, without a key). A point is [lon, lat], events with areas
//    (ice, large fires) carry nested coordinates.
// 3. The Space Devs, Launch Library 2: upcoming rocket launches (with source credit, according to the provider 15 fetches per hour without
//    a key, therefore at most one per hour).
// The read functions are pure; the fetches go through MarketApi.
object WeltraumLageApi {

    const val NOAA_QUELLE = "NOAA Space Weather Prediction Center"
    const val EONET_QUELLE = "NASA Earth Observatory Natural Event Tracker (EONET)"
    const val STARTS_QUELLE = "The Space Devs, Launch Library 2"

    const val FLARES_ADRESSE = "https://services.swpc.noaa.gov/json/goes/primary/xray-flares-7-day.json"
    const val EONET_ADRESSE = "https://eonet.gsfc.nasa.gov/api/v3/events?status=open&limit=50"
    const val STARTS_ADRESSE = "https://ll.thespacedevs.com/2.2.0/launch/upcoming/?limit=15"

    private const val CACHE_MS = 30L * 60_000L
    // Launch Library 2 allows 15 fetches per hour: at most one per hour.
    private const val STARTS_CACHE_MS = 60L * 60_000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val api by lazy { MarketApi() }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    // Solar flare: class by GOES X-ray flux (A, B, C, M, X with number, X is the strongest) and time of the maximum.
    data class Flare(val maxZeit: String, val klasse: String, val fluss: Double?)

    data class Ereignis(val id: String, val titel: String, val kategorie: String, val datum: String?, val breite: Double?, val laenge: Double?)

    data class Start(val id: String, val name: String, val anbieter: String, val zeit: String, val status: String, val ort: String)

    // Rank of the flare class: A < B < C < M < X, within the class by number (M5.2 is stronger than M1.0).
    fun strengthOf(klasse: String): Double {
        val k = klasse.trim().uppercase()
        val stufe = "ABCMX".indexOf(k.firstOrNull() ?: return -1.0)
        if (stufe < 0) return -1.0
        return stufe * 100.0 + (k.drop(1).toDoubleOrNull() ?: 0.0)
    }

    // M and X count as noticeable for radio and satellites (NOAA scale R1 begins at M1).
    fun isNoticeableFlare(f: Flare): Boolean = strengthOf(f.klasse) >= strengthOf("M1.0")

    fun parseFlares(text: String): List<Flare> = runCatching {
        val arr = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val zeit = o["max_time"]?.jsonPrimitive?.contentOrNull ?: o["begin_time"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val klasse = o["max_class"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Flare(zeit, klasse, o["max_xrlong"]?.jsonPrimitive?.doubleOrNull)
        }.sortedBy { it.maxZeit }
    }.getOrDefault(emptyList())

    // First point of a geometry: Point yields [lon, lat], Polygon [[[lon, lat], ...]], MultiPolygon one level deeper.
    internal fun firstCoordinate(koordinaten: JsonElement?): Pair<Double, Double>? {
        var e: JsonElement? = koordinaten
        repeat(4) {
            val a = e as? JsonArray ?: return null
            val erst = a.firstOrNull() ?: return null
            if (erst is JsonPrimitive) {
                val lon = a.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return null
                val lat = a.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return null
                return lon to lat
            }
            e = erst
        }
        return null
    }

    // Latest geometry per event (last entry) and its centre, as far as it is a point or a first
    // polygon point.
    fun parseSpaceEvents(text: String): List<Ereignis> = runCatching {
        val events = json.parseToJsonElement(text).jsonObject["events"] as? JsonArray ?: return emptyList()
        events.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val titel = o["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val kat = ((o["categories"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty()
            val geo = (o["geometry"] as? JsonArray)?.lastOrNull() as? JsonObject
            val punkt = firstCoordinate(geo?.get("coordinates"))
            Ereignis(id, titel, kat, geo?.get("date")?.jsonPrimitive?.contentOrNull, punkt?.second, punkt?.first)
        }
    }.getOrDefault(emptyList())

    fun parseLaunches(text: String): List<Start> = runCatching {
        val res = json.parseToJsonElement(text).jsonObject["results"] as? JsonArray ?: return emptyList()
        fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        res.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.s("id").ifBlank { return@mapNotNull null }
            val name = o.s("name").ifBlank { return@mapNotNull null }
            val anbieter = (o["launch_service_provider"] as? JsonObject)?.s("name").orEmpty()
            val status = (o["status"] as? JsonObject)?.s("abbrev").orEmpty()
            val ort = (((o["pad"] as? JsonObject)?.get("location")) as? JsonObject)?.s("name").orEmpty()
            Start(id, name, anbieter, o.s("net"), status, ort)
        }.sortedBy { it.zeit }
    }.getOrDefault(emptyList())

    private class Eintrag<T>(val zeit: Long, val wert: T)
    @Volatile private var flaresCache: Eintrag<List<Flare>>? = null
    @Volatile private var ereignisCache: Eintrag<List<Ereignis>>? = null
    @Volatile private var startsCache: Eintrag<List<Start>>? = null

    private suspend fun fetchOrGet(url: String, max: Int): String? = runCatching { api.buildRequest(url, kopf, max = max).takeIf { it.ok }?.text }.getOrNull()

    suspend fun loadFlares(): List<Flare> {
        val jetzt = System.currentTimeMillis()
        flaresCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val l = fetchOrGet(FLARES_ADRESSE, 400_000)?.let(::parseFlares).orEmpty()
        if (l.isNotEmpty()) flaresCache = Eintrag(jetzt, l)
        return l.ifEmpty { flaresCache?.wert.orEmpty() }
    }

    suspend fun loadSpaceEvents(): List<Ereignis> {
        val jetzt = System.currentTimeMillis()
        ereignisCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val l = fetchOrGet(EONET_ADRESSE, 1_500_000)?.let(::parseSpaceEvents).orEmpty()
        if (l.isNotEmpty()) ereignisCache = Eintrag(jetzt, l)
        return l.ifEmpty { ereignisCache?.wert.orEmpty() }
    }

    suspend fun loadLaunches(): List<Start> {
        val jetzt = System.currentTimeMillis()
        startsCache?.takeIf { jetzt - it.zeit < STARTS_CACHE_MS }?.let { return it.wert }
        val l = fetchOrGet(STARTS_ADRESSE, 1_500_000)?.let(::parseLaunches).orEmpty()
        if (l.isNotEmpty()) startsCache = Eintrag(jetzt, l)
        return l.ifEmpty { startsCache?.wert.orEmpty() }
    }
}
