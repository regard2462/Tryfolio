package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

// World Bank API v2 (CC BY 4.0): per metric the latest value of each country (mrnev=1), key ISO alpha-3.
// One fetch per metric returns all countries (30 to 65 KB). Stored for one week.
object Weltbank {
    @Serializable
    data class Wert(val jahr: Int, val wert: Double)

    @Serializable
    data class Reihe(val kennung: String, val abgerufen: Long, val werte: Map<String, Wert>)

    const val GUELTIG_MS = 7 * 24 * 3_600_000L

    // quelle: 2 = World Development Indicators, 3 = Worldwide Governance Indicators
    fun addressFrom(kennung: String, quelle: Int = 2): String =
        "https://api.worldbank.org/v2/country/all/indicator/$kennung?format=json&per_page=20000&mrnev=1&source=$quelle"

    fun isOutdated(r: Reihe?, jetzt: Long): Boolean = r == null || jetzt - r.abgerufen >= GUELTIG_MS || jetzt < r.abgerufen

    private val json = Json { ignoreUnknownKeys = true }

    // Response: [ {seite}, [ {countryiso3code, date, value}, ... ] ]. Aggregates (regions) also have a code,
    // they stay in; the UI only queries countries.
    fun readFrom(kennung: String, text: String, jetzt: Long): Reihe? = runCatching {
        val wurzel = json.parseToJsonElement(text) as? JsonArray ?: return null
        val liste = wurzel.getOrNull(1) as? JsonArray ?: return null
        val aus = HashMap<String, Wert>()
        for (e in liste) {
            val o = e as? JsonObject ?: continue
            // In the governance data the World Bank lists Taiwan under the code of Syria (SYR) and without its own country ID
            val taiwan = (o["country"] as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull == "Taiwan, China"
            val code = (if (taiwan) "TWN" else o["countryiso3code"]?.jsonPrimitive?.contentOrNull)?.takeIf { it.length == 3 } ?: continue
            val v = o["value"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull ?: continue
            val j = o["date"]?.jsonPrimitive?.contentOrNull?.take(4)?.toIntOrNull() ?: continue
            val alt = aus[code]
            if (alt == null || alt.jahr < j) aus[code] = Wert(j, v)
        }
        if (aus.isEmpty()) null else Reihe(kennung, jetzt, aus)
    }.getOrNull()

    // Fetch a series fresh. holen returns the response text (null without a response or on an error status), lesen turns it into the
    // series. Without a readable response fehlerAm remembers the time (no new fetches for an hour, Weltbank.veraltet does not know it).
    // A cancelled coroutine (section scrolled out of view, sheet closed) is not an error: it propagates upwards and
    // does not lock the series. Before, the cancellation while scrolling locked the series for an hour, the rows stayed missing.
    suspend fun freshOne(
        kennung: String, jetzt: Long, fehlerAm: MutableMap<String, Long>,
        holen: suspend () -> String?, lesen: suspend (String) -> Reihe?,
    ): Reihe? {
        val text = try { holen() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        val neu = text?.let { lesen(it) }
        if (neu == null) fehlerAm[kennung] = jetzt
        return neu
    }

    // India: the World Bank adds up NSE and BSE. Almost all NSE companies are also listed on the BSE, so the market cap
    // (in dollars and relative to GDP) is twice as high as the market (about 5.3 instead of 10.6 tn $) and the number of companies is too high as well.
    // The market cap is halved, the company count is omitted (the series provides no figure without double counting).
    private const val DOPPELT_INDIEN = "IND"
    fun cleaned(r: Reihe): Reihe {
        if (DOPPELT_INDIEN !in r.werte) return r
        return when (r.kennung) {
            "CM.MKT.LCAP.GD.ZS", "CM.MKT.LCAP.CD" -> r.werte.getValue(DOPPELT_INDIEN).let { w -> r.copy(werte = r.werte + (DOPPELT_INDIEN to Wert(w.jahr, w.wert / 2.0))) }
            "CM.MKT.LDOM.NO" -> r.copy(werte = r.werte - DOPPELT_INDIEN)
            else -> r
        }
    }

    fun writeOut(r: Reihe): String = json.encodeToString(Reihe.serializer(), r)
    fun parseStoredState(text: String): Reihe? = runCatching { json.decodeFromString(Reihe.serializer(), text) }.getOrNull()
}
