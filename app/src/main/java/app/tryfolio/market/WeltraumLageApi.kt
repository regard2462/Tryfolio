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

// Weltraumwetter, Naturereignisse und Raketenstarts:
// 1. NOAA SWPC, Sonnenflares der letzten sieben Tage (US-Regierung, gemeinfrei, ohne Schluessel).
// 2. NASA EONET v3, offene Naturereignisse (gemeinfrei, ohne Schluessel). Ein Punkt ist [lon, lat], Ereignisse mit Flaechen
//    (Eis, grosse Braende) tragen verschachtelte Koordinaten.
// 3. The Space Devs, Launch Library 2: anstehende Raketenstarts (mit Quellenangabe, laut Anbieter 15 Abrufe je Stunde ohne
//    Schluessel, deshalb hoechstens einer je Stunde).
// Die Lesefunktionen sind rein; die Abrufe gehen ueber MarketApi.
object WeltraumLageApi {

    const val NOAA_QUELLE = "NOAA Space Weather Prediction Center"
    const val EONET_QUELLE = "NASA Earth Observatory Natural Event Tracker (EONET)"
    const val STARTS_QUELLE = "The Space Devs, Launch Library 2"

    const val FLARES_ADRESSE = "https://services.swpc.noaa.gov/json/goes/primary/xray-flares-7-day.json"
    const val EONET_ADRESSE = "https://eonet.gsfc.nasa.gov/api/v3/events?status=open&limit=50"
    const val STARTS_ADRESSE = "https://ll.thespacedevs.com/2.2.0/launch/upcoming/?limit=15"

    private const val CACHE_MS = 30L * 60_000L
    // Launch Library 2 erlaubt 15 Abrufe je Stunde: hoechstens einer je Stunde.
    private const val STARTS_CACHE_MS = 60L * 60_000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val api by lazy { MarketApi() }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    // Sonnenflare: Klasse nach GOES-Roentgenfluss (A, B, C, M, X mit Zahl, X ist die staerkste) und Zeitpunkt des Maximums.
    data class Flare(val maxZeit: String, val klasse: String, val fluss: Double?)

    data class Ereignis(val id: String, val titel: String, val kategorie: String, val datum: String?, val breite: Double?, val laenge: Double?)

    data class Start(val id: String, val name: String, val anbieter: String, val zeit: String, val status: String, val ort: String)

    // Rang der Flare-Klasse: A < B < C < M < X, innerhalb der Klasse nach der Zahl (M5.2 ist staerker als M1.0).
    fun staerke(klasse: String): Double {
        val k = klasse.trim().uppercase()
        val stufe = "ABCMX".indexOf(k.firstOrNull() ?: return -1.0)
        if (stufe < 0) return -1.0
        return stufe * 100.0 + (k.drop(1).toDoubleOrNull() ?: 0.0)
    }

    // M und X gelten als merklich fuer Funk und Satelliten (NOAA-Skala R1 beginnt bei M1).
    fun merklich(f: Flare): Boolean = staerke(f.klasse) >= staerke("M1.0")

    fun parseFlares(text: String): List<Flare> = runCatching {
        val arr = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val zeit = o["max_time"]?.jsonPrimitive?.contentOrNull ?: o["begin_time"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val klasse = o["max_class"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Flare(zeit, klasse, o["max_xrlong"]?.jsonPrimitive?.doubleOrNull)
        }.sortedBy { it.maxZeit }
    }.getOrDefault(emptyList())

    // Erster Punkt einer Geometrie: Point liefert [lon, lat], Polygon [[[lon, lat], ...]], MultiPolygon eine Ebene tiefer.
    internal fun ersterPunkt(koordinaten: JsonElement?): Pair<Double, Double>? {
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

    // Juengste Geometrie je Ereignis (letzter Eintrag) und deren Mittelpunkt, soweit es ein Punkt oder ein erster
    // Polygonpunkt ist.
    fun parseEreignisse(text: String): List<Ereignis> = runCatching {
        val events = json.parseToJsonElement(text).jsonObject["events"] as? JsonArray ?: return emptyList()
        events.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val titel = o["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val kat = ((o["categories"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty()
            val geo = (o["geometry"] as? JsonArray)?.lastOrNull() as? JsonObject
            val punkt = ersterPunkt(geo?.get("coordinates"))
            Ereignis(id, titel, kat, geo?.get("date")?.jsonPrimitive?.contentOrNull, punkt?.second, punkt?.first)
        }
    }.getOrDefault(emptyList())

    fun parseStarts(text: String): List<Start> = runCatching {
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

    private suspend fun holen(url: String, max: Int): String? = runCatching { api.anfrage(url, kopf, max = max).takeIf { it.ok }?.text }.getOrNull()

    suspend fun flaresLaden(): List<Flare> {
        val jetzt = System.currentTimeMillis()
        flaresCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val l = holen(FLARES_ADRESSE, 400_000)?.let(::parseFlares).orEmpty()
        if (l.isNotEmpty()) flaresCache = Eintrag(jetzt, l)
        return l.ifEmpty { flaresCache?.wert.orEmpty() }
    }

    suspend fun ereignisseLaden(): List<Ereignis> {
        val jetzt = System.currentTimeMillis()
        ereignisCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val l = holen(EONET_ADRESSE, 1_500_000)?.let(::parseEreignisse).orEmpty()
        if (l.isNotEmpty()) ereignisCache = Eintrag(jetzt, l)
        return l.ifEmpty { ereignisCache?.wert.orEmpty() }
    }

    suspend fun startsLaden(): List<Start> {
        val jetzt = System.currentTimeMillis()
        startsCache?.takeIf { jetzt - it.zeit < STARTS_CACHE_MS }?.let { return it.wert }
        val l = holen(STARTS_ADRESSE, 1_500_000)?.let(::parseStarts).orEmpty()
        if (l.isNotEmpty()) startsCache = Eintrag(jetzt, l)
        return l.ifEmpty { startsCache?.wert.orEmpty() }
    }
}
