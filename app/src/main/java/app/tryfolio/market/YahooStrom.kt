package app.tryfolio.market

import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

// Live stream of Yahoo Finance (WebSocket), only as a switch and off by default. Here is the computing core without network: address,
// subscription selection, subscription message, reading the messages (envelope as JSON, containing Base64 and a Protobuf record), pauses of
// reconnection and feeding a price into a quote. The protocol is unofficial: structure according to the
// public description of the Protobuf wire format (Google, CC BY 4.0) and own observation; there is no key
// or login, Yahoo can change the route at any time. The fields are read by hand,
// without a Protobuf library.
object YahooStrom {
    const val ADRESSE = "wss://streamer.finance.yahoo.com/?version=2"

    // The app does not subscribe to more symbols at once (battery, data, courtesy towards the provider)
    const val MAX_SYMBOLE = 20

    // At most one update per symbol and second to the UI
    const val DROSSEL_MS = 1_000L

    // A connection that lasted this long resets the pauses
    const val STABIL_MS = 30_000L

    // A price that deviates this much from the last price counts as an outlier and is not taken over
    const val AUSREISSER = 0.25

    // Field marketHours of the record: 1 = regular session. Only these prices replace the quote; pre-market and after-hours go
    // through the HTTP route.
    const val REGULAER = 1

    private val PAUSEN_MS = longArrayOf(2_000L, 5_000L, 15_000L, 60_000L)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Symbols of a subscription: provider symbol (as it is called at Yahoo) and the app's symbols for it
    // (secondary listing and alias can point to the same provider symbol)
    fun selectItems(
        offen: List<String>, depot: List<String>, merkliste: List<String>,
        abbilden: (String) -> String? = { it }, max: Int = MAX_SYMBOLE,
    ): FinnhubStrom.Abos {
        val anbieter = LinkedHashSet<String>()
        val zuordnung = LinkedHashMap<String, MutableList<String>>()
        for (k in offen.asReversed() + depot + merkliste) {
            if (k.isBlank() || Symbols.isBondSymbol(k) || KursQuellen.isExternalSymbol(k)) continue
            if (Symbols.typeOf(k) == AssetType.BOND) continue
            val a = abbilden(k)?.takeIf { it.isNotBlank() } ?: continue
            if (a !in anbieter) {
                if (anbieter.size >= max) continue
                anbieter += a
            }
            val liste = zuordnung.getOrPut(a) { mutableListOf() }
            if (k !in liste) liste += k
        }
        return FinnhubStrom.Abos(anbieter.toList(), zuordnung)
    }

    // What to subscribe and unsubscribe when the state changes from alt to neu
    fun matchUp(alt: Collection<String>, neu: Collection<String>): Pair<List<String>, List<String>> =
        neu.filter { it !in alt } to alt.filter { it !in neu }

    private fun subscriptionListText(art: String, symbole: Collection<String>): String =
        "{\"$art\":" + JsonArray(symbole.map { JsonPrimitive(it) }).toString() + "}"

    fun subscribeMessage(symbole: Collection<String>): String = subscriptionListText("subscribe", symbole)
    fun unsubscribeMessage(symbole: Collection<String>): String = subscriptionListText("unsubscribe", symbole)

    // ------------------------------------------------------------ Reading

    // One record of the stream: symbol, price, time in ms, currency, exchange, session (marketHours) and daily volume
    class Preis(
        val symbol: String, val preis: Double, val zeit: Long, val waehrung: String = "", val boerse: String = "",
        val sitzung: Int = -1, val volumen: Long = 0L,
    )

    // Envelope: {"type":"pricing","message":"<Base64 of a Protobuf record>"}; null if there is nothing readable in it
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun readFrom(text: String?): Preis? {
        val o = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return null
        val m = (o["message"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val roh = runCatching { kotlin.io.encoding.Base64.Mime.decode(m) }.getOrNull() ?: return null
        return sentenceOrRate(roh)
    }

    // Protobuf wire format: per field a key (field number * 8 + type), type 0 varint, 1 fixed 8 bytes, 2 length and content,
    // 5 fixed 4 bytes (little endian). Read are: 1 symbol, 2 price (float), 3 time (sint64), 4 currency, 5 exchange,
    // 7 session, 9 daily volume (sint64). Everything else is skipped. Without symbol, price > 0 and time the result is null.
    fun sentenceOrRate(b: ByteArray): Preis? {
        var p = 0
        var symbol = ""; var preis = Double.NaN; var zeit = 0L; var waehrung = ""; var boerse = ""; var sitzung = -1; var volumen = 0L
        fun varint(): Long? {
            var r = 0L; var s = 0
            while (p < b.size && s < 64) {
                val x = b[p++].toInt() and 0xFF
                r = r or ((x and 0x7F).toLong() shl s)
                if (x and 0x80 == 0) return r
                s += 7
            }
            return null
        }
        fun decodeZigzag(v: Long): Long = (v ushr 1) xor -(v and 1L)
        while (p < b.size) {
            val schluessel = varint() ?: return null
            val feld = (schluessel ushr 3).toInt()
            when ((schluessel and 7L).toInt()) {
                0 -> { val v = varint() ?: return null
                    when (feld) { 3 -> zeit = decodeZigzag(v); 7 -> sitzung = v.toInt(); 9 -> volumen = decodeZigzag(v) } }
                1 -> { if (p + 8 > b.size) return null; p += 8 }
                2 -> {
                    val n = varint()?.toInt() ?: return null
                    if (n < 0 || p + n > b.size) return null
                    val s = b.decodeToString(p, p + n)
                    when (feld) { 1 -> symbol = s; 4 -> waehrung = s; 5 -> boerse = s }
                    p += n
                }
                5 -> {
                    if (p + 4 > b.size) return null
                    if (feld == 2) {
                        val bits = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
                            ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)
                        preis = Float.fromBits(bits).toDouble()
                    }
                    p += 4
                }
                else -> return null
            }
        }
        if (symbol.isBlank() || !preis.isFinite() || preis <= 0.0 || zeit <= 0L) return null
        // Time in seconds instead of milliseconds (before the year 5138 never below 1e11 in ms)
        if (zeit < 100_000_000_000L) zeit *= 1000L
        return Preis(symbol, preis, zeit, waehrung, boerse, sitzung, volumen)
    }

    // Price as a trade of the shared throttle; null if not the regular session
    fun toTrade(p: Preis, appSymbol: String): FinnhubStrom.Handel? =
        if (p.sitzung != REGULAER) null else FinnhubStrom.Handel(appSymbol, p.preis, p.zeit, p.volumen.toDouble())

    // Pause before attempt number versuch (0 = first retry): 2, 5, 15, 60 seconds, then it stays at 60
    fun pauseMillisFor(versuch: Int): Long = PAUSEN_MS[versuch.coerceIn(0, PAUSEN_MS.size - 1)]

    // Status after which there is no retry: rejection (401, 403) or limit (429); the switch stays until it is switched off and
    // on again or the app restarts
    fun shouldGiveUp(status: Int?): Boolean = status == 401 || status == 403 || status == 429

    // Should the connection be up? Switch on, app in the foreground, at least one symbol visible
    fun isWanted(an: Boolean, vordergrund: Boolean, abos: FinnhubStrom.Abos): Boolean = an && vordergrund && !abos.leer

    // Quote with the price of the stream (in the quote's trading currency) and its time; daily values stay. The
    // conversion factor to euros comes from the quote itself (trading currency per euro = nativePrice / price). null if the price does not apply:
    // not newer than the quote, quote without a price, different currency or outlier.
    fun applyTo(q: Quote, preis: Double, zeitMs: Long, jetzt: Long, waehrung: String = ""): Quote? {
        if (!preis.isFinite() || preis <= 0 || zeitMs <= 0 || zeitMs <= q.marketTime) return null
        if (q.price <= 0 || q.nativePrice <= 0) return null
        if (waehrung.isNotBlank() && !waehrung.equals(q.nativeCurrency, true)) return null
        if (abs(preis / q.nativePrice - 1.0) > AUSREISSER) return null
        val rate = q.nativePrice / q.price
        return q.copy(price = preis / rate, nativePrice = preis, marketTime = zeitMs, updatedAt = jetzt, secondaryExchange = "")
    }
}
