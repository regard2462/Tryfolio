package app.tryfolio.market

import app.tryfolio.data.Quote
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

// Live stream from Finnhub (WebSocket) with the person's own key. Here is only the computation core without network:
// address, subscription selection, reading of the messages, throttling, reconnection pauses and feeding a trade
// into a quote. According to the provider the key goes only as the address part ?token= to wss://ws.finnhub.io (the API
// knows no headers) and must never appear in logs, errors or messages: mask text with maskSeparators() before every output.
object FinnhubStrom {
    const val ADRESSE = "wss://ws.finnhub.io"

    // Limit of the free plan: this many symbols at the same time
    const val MAX_SYMBOLE = 50

    // At most one update per symbol and second to the UI
    const val DROSSEL_MS = 1_000L

    // A price counts as live as long as the last trade is this young (trading breaks, closed exchange)
    const val LIVE_MS = 60_000L

    // A connection that lasted this long resets the pauses
    const val STABIL_MS = 30_000L

    // A trade that deviates this far from the last price counts as an outlier and is not adopted
    const val AUSREISSER = 0.25

    private val PAUSEN_MS = longArrayOf(2_000L, 5_000L, 15_000L, 60_000L)
    private val SCHLUESSEL = Regex("[A-Za-z0-9_.-]{8,100}")
    private val TOKEN = Regex("(?i)token=[^&\\s\"']*")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Address with key; null if the key does not have the usual form (then no stream)
    fun addressFrom(schluessel: String): String? {
        val s = schluessel.trim()
        return if (SCHLUESSEL.matches(s)) "$ADRESSE?token=$s" else null
    }

    // Text without key and without token=...: for everything that is displayed, remembered or output
    fun maskSeparators(text: String?, schluessel: String = ""): String {
        var t = text ?: return ""
        val s = schluessel.trim()
        if (s.isNotEmpty()) t = t.replace(s, "***")
        return TOKEN.replace(t, "token=***")
    }

    // Symbols of a subscription: those of the app (a crypto pair in dollars and in euros shares the same symbol at the provider)
    // and the symbol at the provider
    class Abos(val anbieter: List<String>, val zuordnung: Map<String, List<String>>) {
        val leer: Boolean get() = anbieter.isEmpty()
    }

    // Selection of the symbols: open page, then portfolio, then watchlist; only securities that the free plan delivers
    // (FinnhubKurse.abbilden), each provider symbol once, at most MAX_SYMBOLE. The order of the
    // input applies, with identical provider symbols all app symbols stay assigned.
    fun selectItems(offen: List<String>, depot: List<String>, merkliste: List<String>, max: Int = MAX_SYMBOLE): Abos {
        val anbieter = LinkedHashSet<String>()
        val zuordnung = LinkedHashMap<String, MutableList<String>>()
        for (k in offen.asReversed() + depot + merkliste) {
            if (k.isBlank() || Symbols.isBondSymbol(k)) continue
            val a = FinnhubKurse.mapHoldings(k) ?: continue
            if (a.symbol !in anbieter) {
                if (anbieter.size >= max) continue
                anbieter += a.symbol
            }
            val liste = zuordnung.getOrPut(a.symbol) { mutableListOf() }
            if (k !in liste) liste += k
        }
        return Abos(anbieter.toList(), zuordnung)
    }

    // What to subscribe and unsubscribe when the state changes from alt to neu
    fun matchUp(alt: Collection<String>, neu: Collection<String>): Pair<List<String>, List<String>> =
        neu.filter { it !in alt } to alt.filter { it !in neu }

    private fun symbolText(typ: String, symbol: String): String =
        "{\"type\":\"$typ\",\"symbol\":${JsonPrimitive(symbol)}}"

    fun subscribeMessage(symbol: String): String = symbolText("subscribe", symbol)
    fun unsubscribeMessage(symbol: String): String = symbolText("unsubscribe", symbol)

    class Handel(val symbol: String, val preis: Double, val zeit: Long, val menge: Double)

    // Read message: art is trade, ping, error or andere; handel only with trade (all entries), fehler = text
    // of the provider (masked on display)
    class Nachricht(val art: String, val handel: List<Handel> = emptyList(), val fehler: String? = null)

    private fun JsonObject.numberFrom(k: String): Double? = (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    // {"type":"trade","data":[{"s":"AAPL","p":Preis,"t":ZeitMs,"v":Menge}]}; entries without price, time or symbol are dropped
    fun readFrom(text: String?): Nachricht {
        val o = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return Nachricht("andere")
        return when (val art = o.text("type")) {
            "trade" -> Nachricht("trade", ((o["data"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { e ->
                val d = e as? JsonObject ?: return@mapNotNull null
                val s = d.text("s")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val p = d.numberFrom("p")?.takeIf { it > 0 } ?: return@mapNotNull null
                val t = d.numberFrom("t")?.toLong()?.takeIf { it > 0 } ?: return@mapNotNull null
                Handel(s, p, t, d.numberFrom("v") ?: 0.0)
            })
            "ping" -> Nachricht("ping")
            "error" -> Nachricht("error", fehler = o.text("msg"))
            else -> Nachricht(art ?: "andere")
        }
    }

    // Pause before attempt number versuch (0 = first retry): 2, 5, 15, 60 seconds, then it stays at 60
    fun pauseMillisFor(versuch: Int): Long = PAUSEN_MS[versuch.coerceIn(0, PAUSEN_MS.size - 1)]

    // Status after which there is no retry: key rejected (401, 403) or limit (429)
    fun shouldGiveUp(status: Int?): Boolean = status == 401 || status == 403 || status == 429

    // Message for the page Zugaenge for the status; null if the status is not a task
    fun messageOf(status: Int?): String? = when (status) {
        401, 403 -> NewsRepository.SCHLUESSEL
        429 -> NewsRepository.LIMIT
        else -> null
    }

    // Should the connection be up? Key present, app in front, at least one suitable symbol visible
    fun isWanted(schluessel: String, vordergrund: Boolean, abos: Abos): Boolean =
        vordergrund && !abos.leer && addressFrom(schluessel) != null

    // Only the latest trade per symbol, at most once per DROSSEL_MS to the UI: ein(...) collects, ab(jetzt)
    // hands out what is due after the pause. A trade that arrives during the pause waits for the next round.
    class Drossel(private val abstandMs: Long = DROSSEL_MS) {
        private val offen = LinkedHashMap<String, Handel>()
        private val zuletzt = HashMap<String, Long>()

        @Synchronized fun turnOn(h: Handel) {
            val alt = offen[h.symbol]
            if (alt == null || h.zeit >= alt.zeit) offen[h.symbol] = h
        }

        @Synchronized fun ab(jetzt: Long): List<Handel> {
            val faellig = offen.values.filter { jetzt - (zuletzt[it.symbol] ?: Long.MIN_VALUE / 2) >= abstandMs }
            faellig.forEach { offen.remove(it.symbol); zuletzt[it.symbol] = jetzt }
            return faellig
        }

        @Synchronized fun clearAll() { offen.clear(); zuletzt.clear() }
    }

    // Quote with the price of a trade (in dollars or USDT) and its time; daily values stay. null if the trade
    // does not apply: not a dollar or crypto-euro quote, not newer than the quote, unknown dollar rate or outlier.
    // usdJeEuro: dollars per euro. The quote in euros is computed with the same dollar rate as with the HTTP fetches.
    fun applyTo(q: Quote, preis: Double, zeitMs: Long, jetzt: Long, usdJeEuro: Double, krypto: Boolean): Quote? {
        if (!preis.isFinite() || preis <= 0 || zeitMs <= 0 || zeitMs <= q.marketTime) return null
        if (!usdJeEuro.isFinite() || usdJeEuro <= 0) return null
        val nativ: Double
        val rate: Double
        when {
            q.nativeCurrency == "USD" -> { nativ = preis; rate = usdJeEuro }
            q.nativeCurrency == "EUR" && krypto -> { nativ = preis / usdJeEuro; rate = 1.0 }
            else -> return null
        }
        if (q.nativePrice > 0 && abs(nativ / q.nativePrice - 1.0) > AUSREISSER) return null
        return q.copy(price = nativ / rate, nativePrice = nativ, marketTime = zeitMs, updatedAt = jetzt, secondaryExchange = "")
    }

    // If an HTTP quote arrives while the stream has a newer price, price and time of the stream stay and the
    // daily values come from the HTTP state; otherwise the HTTP quote applies.
    fun blendColors(strom: Quote?, http: Quote): Quote {
        if (strom == null || strom.marketTime <= http.marketTime) return http
        return http.copy(price = strom.price, nativePrice = strom.nativePrice, marketTime = strom.marketTime, secondaryExchange = strom.secondaryExchange)
    }

    // Does the page show „Live“? The price is that of the stream (same time) and the trade is not older than LIVE_MS
    fun live(kursZeit: Long, stromZeit: Long?, angewendetAm: Long?, jetzt: Long): Boolean =
        stromZeit != null && angewendetAm != null && kursZeit == stromZeit && jetzt - angewendetAm < LIVE_MS
}
