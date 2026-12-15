package app.tryfolio.market

import app.tryfolio.data.Quote
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

// Live-Strom von Finnhub (WebSocket) mit dem eigenen Schluessel der Person. Hier steht nur der Rechenkern ohne Netz:
// Adresse, Abo-Auswahl, Lesen der Nachrichten, Drosselung, Pausen der Wiederverbindung und das Einspeisen eines Trades
// in einen Kurs. Der Schluessel geht laut Anbieter nur als Adressteil ?token= an wss://ws.finnhub.io (Kopfzeilen kennt
// die Schnittstelle nicht) und darf nie in Protokolle, Fehler oder Meldungen: Text vor jeder Ausgabe mit maskieren().
object FinnhubStrom {
    const val ADRESSE = "wss://ws.finnhub.io"

    // Grenze des kostenlosen Tarifs: so viele Symbole gleichzeitig
    const val MAX_SYMBOLE = 50

    // Hoechstens eine Aktualisierung je Symbol und Sekunde an die Oberflaeche
    const val DROSSEL_MS = 1_000L

    // Ein Kurs gilt als live, solange der letzte Trade so jung ist (Handelspausen, geschlossene Boerse)
    const val LIVE_MS = 60_000L

    // Eine Verbindung, die so lange hielt, setzt die Pausen zurueck
    const val STABIL_MS = 30_000L

    // Ein Trade, der so weit vom letzten Kurs abweicht, gilt als Ausreisser und wird nicht uebernommen
    const val AUSREISSER = 0.25

    private val PAUSEN_MS = longArrayOf(2_000L, 5_000L, 15_000L, 60_000L)
    private val SCHLUESSEL = Regex("[A-Za-z0-9_.-]{8,100}")
    private val TOKEN = Regex("(?i)token=[^&\\s\"']*")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Adresse mit Schluessel; null, wenn der Schluessel nicht die uebliche Form hat (dann kein Strom)
    fun adresse(schluessel: String): String? {
        val s = schluessel.trim()
        return if (SCHLUESSEL.matches(s)) "$ADRESSE?token=$s" else null
    }

    // Text ohne Schluessel und ohne token=...: fuer alles, was angezeigt, gemerkt oder ausgegeben wird
    fun maskieren(text: String?, schluessel: String = ""): String {
        var t = text ?: return ""
        val s = schluessel.trim()
        if (s.isNotEmpty()) t = t.replace(s, "***")
        return TOKEN.replace(t, "token=***")
    }

    // Symbole eines Abos: die der App (ein Krypto-Paar in Dollar und in Euro teilt sich dasselbe Symbol beim Anbieter)
    // und das Symbol beim Anbieter
    class Abos(val anbieter: List<String>, val zuordnung: Map<String, List<String>>) {
        val leer: Boolean get() = anbieter.isEmpty()
    }

    // Auswahl der Symbole: offene Seite, dann Depot, dann Beobachtungsliste; nur Werte, die der freie Tarif liefert
    // (FinnhubKurse.abbilden), jedes Symbol des Anbieters einmal, hoechstens MAX_SYMBOLE. Die Reihenfolge der
    // Eingabe gilt, bei Gleichstand der Anbieter-Symbole bleiben alle Symbole der App zugeordnet.
    fun auswaehlen(offen: List<String>, depot: List<String>, merkliste: List<String>, max: Int = MAX_SYMBOLE): Abos {
        val anbieter = LinkedHashSet<String>()
        val zuordnung = LinkedHashMap<String, MutableList<String>>()
        for (k in offen.asReversed() + depot + merkliste) {
            if (k.isBlank() || Symbols.istAnleihe(k)) continue
            val a = FinnhubKurse.abbilden(k) ?: continue
            if (a.symbol !in anbieter) {
                if (anbieter.size >= max) continue
                anbieter += a.symbol
            }
            val liste = zuordnung.getOrPut(a.symbol) { mutableListOf() }
            if (k !in liste) liste += k
        }
        return Abos(anbieter.toList(), zuordnung)
    }

    // Was zu abonnieren und abzubestellen ist, wenn der Stand von alt auf neu wechselt
    fun abgleich(alt: Collection<String>, neu: Collection<String>): Pair<List<String>, List<String>> =
        neu.filter { it !in alt } to alt.filter { it !in neu }

    private fun symbolText(typ: String, symbol: String): String =
        "{\"type\":\"$typ\",\"symbol\":${JsonPrimitive(symbol)}}"

    fun abonnieren(symbol: String): String = symbolText("subscribe", symbol)
    fun abbestellen(symbol: String): String = symbolText("unsubscribe", symbol)

    class Handel(val symbol: String, val preis: Double, val zeit: Long, val menge: Double)

    // Gelesene Nachricht: art ist trade, ping, error oder andere; handel nur bei trade (alle Eintraege), fehler = Text
    // des Anbieters (maskiert beim Anzeigen)
    class Nachricht(val art: String, val handel: List<Handel> = emptyList(), val fehler: String? = null)

    private fun JsonObject.zahl(k: String): Double? = (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    // {"type":"trade","data":[{"s":"AAPL","p":Preis,"t":ZeitMs,"v":Menge}]}; Eintraege ohne Preis, Zeit oder Symbol fallen weg
    fun lesen(text: String?): Nachricht {
        val o = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return Nachricht("andere")
        return when (val art = o.text("type")) {
            "trade" -> Nachricht("trade", ((o["data"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { e ->
                val d = e as? JsonObject ?: return@mapNotNull null
                val s = d.text("s")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val p = d.zahl("p")?.takeIf { it > 0 } ?: return@mapNotNull null
                val t = d.zahl("t")?.toLong()?.takeIf { it > 0 } ?: return@mapNotNull null
                Handel(s, p, t, d.zahl("v") ?: 0.0)
            })
            "ping" -> Nachricht("ping")
            "error" -> Nachricht("error", fehler = o.text("msg"))
            else -> Nachricht(art ?: "andere")
        }
    }

    // Pause vor dem Versuch Nummer versuch (0 = erster Wiederholungsversuch): 2, 5, 15, 60 Sekunden, dann bleibt es bei 60
    fun pauseMs(versuch: Int): Long = PAUSEN_MS[versuch.coerceIn(0, PAUSEN_MS.size - 1)]

    // Status, nach dem nicht wiederholt wird: Schluessel abgelehnt (401, 403) oder Limit (429)
    fun aufgeben(status: Int?): Boolean = status == 401 || status == 403 || status == 429

    // Meldung fuer die Seite Zugaenge zum Status; null, wenn der Status keine Aufgabe ist
    fun meldung(status: Int?): String? = when (status) {
        401, 403 -> NewsRepository.SCHLUESSEL
        429 -> NewsRepository.LIMIT
        else -> null
    }

    // Soll die Verbindung stehen? Schluessel da, App vorn, mindestens ein passendes Symbol sichtbar
    fun soll(schluessel: String, vordergrund: Boolean, abos: Abos): Boolean =
        vordergrund && !abos.leer && adresse(schluessel) != null

    // Nur der juengste Trade je Symbol, hoechstens einmal je DROSSEL_MS an die Oberflaeche: ein(...) sammelt, ab(jetzt)
    // gibt heraus, was nach der Pause faellig ist. Ein Trade, der waehrend der Pause kommt, wartet auf die naechste Runde.
    class Drossel(private val abstandMs: Long = DROSSEL_MS) {
        private val offen = LinkedHashMap<String, Handel>()
        private val zuletzt = HashMap<String, Long>()

        @Synchronized fun ein(h: Handel) {
            val alt = offen[h.symbol]
            if (alt == null || h.zeit >= alt.zeit) offen[h.symbol] = h
        }

        @Synchronized fun ab(jetzt: Long): List<Handel> {
            val faellig = offen.values.filter { jetzt - (zuletzt[it.symbol] ?: Long.MIN_VALUE / 2) >= abstandMs }
            faellig.forEach { offen.remove(it.symbol); zuletzt[it.symbol] = jetzt }
            return faellig
        }

        @Synchronized fun leeren() { offen.clear(); zuletzt.clear() }
    }

    // Kurs mit dem Preis eines Trades (in Dollar bzw. USDT) und seiner Zeit; Tageswerte bleiben. null, wenn der Trade
    // nicht gilt: kein Dollar- oder Krypto-Euro-Kurs, nicht juenger als der Kurs, unbekannter Dollarkurs oder Ausreisser.
    // usdJeEuro: Dollar je Euro. Der Kurs in Euro wird mit demselben Dollarkurs wie bei den HTTP-Abrufen gerechnet.
    fun anwenden(q: Quote, preis: Double, zeitMs: Long, jetzt: Long, usdJeEuro: Double, krypto: Boolean): Quote? {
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

    // Kommt ein HTTP-Kurs, waehrend der Strom einen juengeren Preis hat, bleiben Preis und Zeit des Stroms und die
    // Tageswerte kommen vom HTTP-Stand; sonst gilt der HTTP-Kurs.
    fun mischen(strom: Quote?, http: Quote): Quote {
        if (strom == null || strom.marketTime <= http.marketTime) return http
        return http.copy(price = strom.price, nativePrice = strom.nativePrice, marketTime = strom.marketTime, secondaryExchange = strom.secondaryExchange)
    }

    // Zeigt die Seite „Live“? Der Kurs ist der des Stroms (gleiche Zeit) und der Trade ist nicht aelter als LIVE_MS
    fun live(kursZeit: Long, stromZeit: Long?, angewendetAm: Long?, jetzt: Long): Boolean =
        stromZeit != null && angewendetAm != null && kursZeit == stromZeit && jetzt - angewendetAm < LIVE_MS
}
