package app.tryfolio.market

import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.engine.UsSitzung
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// Overnight price of US securities from Nasdaq's quote page (api.nasdaq.com/api/quote/<Kuerzel>/info). Yahoo does not
// deliver overnightMarketPrice; at night Nasdaq carries the last trade of the 24-hour session as primaryData with a
// timestamp in New York and next to it the close of the regular session (secondaryData, "Closed at ..."). A value counts only
// if the source flags it as real-time and its timestamp lies in the night window (20:00 to 4:00 New York). Requests are made only at
// night, only with consent to the Nasdaq source, at intervals and with a cache; after a refusal (403, 429) querying rests.
// Pure reading and application logic testable without network.
object NasdaqNacht {
    class Stand(val preis: Double, val zeitMs: Long, val schluss: Double)

    private val json = Json { ignoreUnknownKeys = true }
    private const val HALTBAR_MS = 4 * 60_000L
    private const val LEER_MS = 30 * 60_000L
    private const val RUHE_MS = 30 * 60_000L
    private const val HOECHSTENS = 60
    private const val ABSTAND_MS = 350L

    // Last fetch per symbol: time and state (null: Nasdaq knows the symbol or there was no trading at night)
    private val speicher = ConcurrentHashMap<String, Pair<Long, Stand?>>()
    @Volatile private var ruheBis = 0L

    fun addressFrom(symbol: String, etf: Boolean) =
        "https://api.nasdaq.com/api/quote/" + symbol.trim().uppercase() + "/info?assetclass=" + (if (etf) "etf" else "stocks")

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.content?.trim().orEmpty()

    private val ZEIT_A = DateTimeFormatter.ofPattern("MMM d, uuuu h:mm a", Locale.US)
    private val ZEIT_B = DateTimeFormatter.ofPattern("MMM d, uuuu h:mm:ss a", Locale.US)

    // "Dec 8, 2026 11:19 PM ET" (also with prefix "Closed at") in milliseconds; null for any other wording
    internal fun timeOf(s: String): Long? {
        val t = s.replace("Closed at", "", true).replace(Regex("\\s+(ET|EST|EDT)\\s*$"), "").trim().replace(Regex("\\s+"), " ")
        val dt = runCatching { LocalDateTime.parse(t, ZEIT_A) }.getOrNull() ?: runCatching { LocalDateTime.parse(t, ZEIT_B) }.getOrNull() ?: return null
        return dt.atZone(UsSitzung.ZONE).toInstant().toEpochMilli()
    }

    // Does the time lie in the night window, 20:00 to 4:00 in New York?
    internal fun isInNightWindow(ms: Long): Boolean {
        val t = Instant.ofEpochMilli(ms).atZone(UsSitzung.ZONE).toLocalTime()
        return t >= LocalTime.of(20, 0) || t < LocalTime.of(4, 0)
    }

    private fun priceFor(s: String): Double? = s.replace("$", "").replace(",", "").trim().toDoubleOrNull()?.takeIf { it > 0 }

    // State from the response: last real-time trade in the night window that differs from the close. Otherwise null.
    fun readFrom(text: String): Stand? = runCatching {
        val daten = json.parseToJsonElement(text).obj()?.get("data").obj() ?: return null
        val erst = daten["primaryData"].obj() ?: return null
        val zweit = daten["secondaryData"].obj()
        if (erst["isRealTime"].text() != "true") return null
        val p = priceFor(erst["lastSalePrice"].text()) ?: return null
        val z = timeOf(erst["lastTradeTimestamp"].text()) ?: return null
        if (!isInNightWindow(z)) return null
        val schluss = zweit?.let { s -> if (s["lastTradeTimestamp"].text().startsWith("Closed", true)) priceFor(s["lastSalePrice"].text()) else null } ?: return null
        if (p == schluss) return null
        Stand(p, z, schluss)
    }.getOrNull()

    // Is a price eligible for the query: US stock or fund in USD with a pure letter symbol, not outside the night
    internal fun searchQuery(symbol: String, q: Quote): Boolean =
        q.nativeCurrency == "USD" && NasdaqInsider.isFetchable(symbol) && !symbol.contains('.') &&
            Symbols.typeOf(symbol).let { it == AssetType.STOCK || it == AssetType.ETF }

    // Put the remembered state into the price as long as it is fresh; otherwise the price stays as it is.
    fun applyTo(symbol: String, q: Quote, jetzt: Long = System.currentTimeMillis()): Quote {
        val s = speicher[symbol.uppercase()]?.second ?: return q
        if (jetzt - s.zeitMs > 8 * 3_600_000L || s.zeitMs <= q.overnightTime) return q
        return q.copy(overnightPrice = s.preis, overnightTime = s.zeitMs, overnightBezug = s.schluss)
    }

    // Fetch missing or expired states (only at night, with consent, at most HOECHSTENS per run, short intervals).
    // abruf returns status code and text. Return value: whether anything new was stored.
    suspend fun loadNightQuotes(
        kurse: Map<String, Quote>, jetzt: Long = System.currentTimeMillis(), abruf: suspend (String) -> Pair<Int, String?>,
    ): Boolean {
        if (jetzt < ruheBis || !Quellenwahl.allowed(Q.NASDAQ)) return false
        if (UsSitzung.situationOf(Instant.ofEpochMilli(jetzt)).art != UsSitzung.Art.OVERNIGHT) return false
        var neu = false
        var geholt = 0
        for ((symbol, q) in kurse) {
            if (!searchQuery(symbol, q)) continue
            val k = symbol.uppercase()
            val alt = speicher[k]
            if (alt != null && jetzt - alt.first < (if (alt.second == null) LEER_MS else HALTBAR_MS)) continue
            if (geholt >= HOECHSTENS) break
            if (geholt > 0) delay(ABSTAND_MS)
            geholt++
            val etf = Symbols.typeOf(symbol) == AssetType.ETF
            val (code, text) = abruf(addressFrom(symbol, etf))
            if (code == 403 || code == 429) { ruheBis = jetzt + RUHE_MS; break }
            if (code == 0) break
            val stand = if (code in 200..299 && text != null) readFrom(text) else null
            speicher[k] = jetzt to stand
            if (stand != null) neu = true
        }
        return neu
    }

    internal fun clearAll() { speicher.clear(); ruheBis = 0L }
    internal fun setTo(symbol: String, s: Stand?, am: Long) { speicher[symbol.uppercase()] = am to s }
}
