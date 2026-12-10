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

// Nachtkurs (Overnight) der US-Werte aus der Kursseite der Nasdaq (api.nasdaq.com/api/quote/<Kuerzel>/info). Yahoo liefert
// overnightMarketPrice nicht; die Nasdaq fuehrt in der Nacht den letzten Handel der 24-Stunden-Sitzung als primaryData mit
// Zeitstempel in New York und daneben den Schluss der regulaeren Sitzung (secondaryData, "Closed at ..."). Ein Wert zaehlt nur,
// wenn die Quelle ihn als Echtzeit ausweist und sein Zeitstempel im Nachtfenster (20:00 bis 4:00 New York) liegt. Gefragt wird nur in der
// Nacht, nur mit Zustimmung zur Quelle Nasdaq, in Abstaenden und mit Zwischenspeicher; nach einer Ablehnung (403, 429) ruht die Abfrage.
// Reine Lese- und Anwendungslogik ohne Netz pruefbar.
object NasdaqNacht {
    class Stand(val preis: Double, val zeitMs: Long, val schluss: Double)

    private val json = Json { ignoreUnknownKeys = true }
    private const val HALTBAR_MS = 4 * 60_000L
    private const val LEER_MS = 30 * 60_000L
    private const val RUHE_MS = 30 * 60_000L
    private const val HOECHSTENS = 60
    private const val ABSTAND_MS = 350L

    // Letzter Abruf je Kuerzel: Zeitpunkt und Stand (null: die Nasdaq kennt das Kuerzel oder es gab nachts keinen Handel)
    private val speicher = ConcurrentHashMap<String, Pair<Long, Stand?>>()
    @Volatile private var ruheBis = 0L

    fun adresse(symbol: String, etf: Boolean) =
        "https://api.nasdaq.com/api/quote/" + symbol.trim().uppercase() + "/info?assetclass=" + (if (etf) "etf" else "stocks")

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.content?.trim().orEmpty()

    private val ZEIT_A = DateTimeFormatter.ofPattern("MMM d, uuuu h:mm a", Locale.US)
    private val ZEIT_B = DateTimeFormatter.ofPattern("MMM d, uuuu h:mm:ss a", Locale.US)

    // "Dec 8, 2026 11:19 PM ET" (auch mit Vorsatz "Closed at") in Millisekunden; null bei anderem Wortlaut
    internal fun zeit(s: String): Long? {
        val t = s.replace("Closed at", "", true).replace(Regex("\\s+(ET|EST|EDT)\\s*$"), "").trim().replace(Regex("\\s+"), " ")
        val dt = runCatching { LocalDateTime.parse(t, ZEIT_A) }.getOrNull() ?: runCatching { LocalDateTime.parse(t, ZEIT_B) }.getOrNull() ?: return null
        return dt.atZone(UsSitzung.ZONE).toInstant().toEpochMilli()
    }

    // Liegt der Zeitpunkt im Nachtfenster, 20:00 bis 4:00 in New York?
    internal fun imNachtfenster(ms: Long): Boolean {
        val t = Instant.ofEpochMilli(ms).atZone(UsSitzung.ZONE).toLocalTime()
        return t >= LocalTime.of(20, 0) || t < LocalTime.of(4, 0)
    }

    private fun preis(s: String): Double? = s.replace("$", "").replace(",", "").trim().toDoubleOrNull()?.takeIf { it > 0 }

    // Stand aus der Antwort: letzter Handel in Echtzeit im Nachtfenster, der vom Schluss abweicht. Sonst null.
    fun lesen(text: String): Stand? = runCatching {
        val daten = json.parseToJsonElement(text).obj()?.get("data").obj() ?: return null
        val erst = daten["primaryData"].obj() ?: return null
        val zweit = daten["secondaryData"].obj()
        if (erst["isRealTime"].text() != "true") return null
        val p = preis(erst["lastSalePrice"].text()) ?: return null
        val z = zeit(erst["lastTradeTimestamp"].text()) ?: return null
        if (!imNachtfenster(z)) return null
        val schluss = zweit?.let { s -> if (s["lastTradeTimestamp"].text().startsWith("Closed", true)) preis(s["lastSalePrice"].text()) else null } ?: return null
        if (p == schluss) return null
        Stand(p, z, schluss)
    }.getOrNull()

    // Kommt ein Kurs fuer die Abfrage in Frage: US-Aktie oder Fonds in USD mit reinem Buchstabenkuerzel, nicht ausserhalb der Nacht
    internal fun frage(symbol: String, q: Quote): Boolean =
        q.nativeCurrency == "USD" && NasdaqInsider.abrufbar(symbol) && !symbol.contains('.') &&
            Symbols.typeOf(symbol).let { it == AssetType.STOCK || it == AssetType.ETF }

    // Gemerkten Stand in den Kurs setzen, solange er frisch ist; sonst bleibt der Kurs, wie er ist.
    fun anwenden(symbol: String, q: Quote, jetzt: Long = System.currentTimeMillis()): Quote {
        val s = speicher[symbol.uppercase()]?.second ?: return q
        if (jetzt - s.zeitMs > 8 * 3_600_000L || s.zeitMs <= q.overnightTime) return q
        return q.copy(overnightPrice = s.preis, overnightTime = s.zeitMs, overnightBezug = s.schluss)
    }

    // Fehlende oder abgelaufene Staende holen (nur in der Nacht, mit Zustimmung, hoechstens HOECHSTENS je Lauf, kleine Abstaende).
    // abruf liefert Statuscode und Text. Rueckgabe: ob etwas Neues gespeichert wurde.
    suspend fun nachladen(
        kurse: Map<String, Quote>, jetzt: Long = System.currentTimeMillis(), abruf: suspend (String) -> Pair<Int, String?>,
    ): Boolean {
        if (jetzt < ruheBis || !Quellenwahl.erlaubt(Q.NASDAQ)) return false
        if (UsSitzung.lage(Instant.ofEpochMilli(jetzt)).art != UsSitzung.Art.OVERNIGHT) return false
        var neu = false
        var geholt = 0
        for ((symbol, q) in kurse) {
            if (!frage(symbol, q)) continue
            val k = symbol.uppercase()
            val alt = speicher[k]
            if (alt != null && jetzt - alt.first < (if (alt.second == null) LEER_MS else HALTBAR_MS)) continue
            if (geholt >= HOECHSTENS) break
            if (geholt > 0) delay(ABSTAND_MS)
            geholt++
            val etf = Symbols.typeOf(symbol) == AssetType.ETF
            val (code, text) = abruf(adresse(symbol, etf))
            if (code == 403 || code == 429) { ruheBis = jetzt + RUHE_MS; break }
            if (code == 0) break
            val stand = if (code in 200..299 && text != null) lesen(text) else null
            speicher[k] = jetzt to stand
            if (stand != null) neu = true
        }
        return neu
    }

    internal fun leeren() { speicher.clear(); ruheBis = 0L }
    internal fun setzen(symbol: String, s: Stand?, am: Long) { speicher[symbol.uppercase()] = am to s }
}
