package app.tryfolio.market

import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

// Live-Strom von Yahoo Finance (WebSocket), nur als Schalter und ab Werk aus. Hier steht der Rechenkern ohne Netz: Adresse,
// Abo-Auswahl, Abo-Nachricht, Lesen der Nachrichten (Umschlag als JSON, darin Base64 und ein Protobuf-Satz), Pausen der
// Wiederverbindung und das Einspeisen eines Preises in einen Kurs. Das Protokoll ist inoffiziell: Aufbau nach der
// oeffentlichen Beschreibung des Protobuf-Wire-Formats (Google, CC BY 4.0) und eigener Beobachtung; ein Schluessel
// oder eine Anmeldung gibt es nicht, Yahoo kann den Weg jederzeit aendern. Die Felder werden von Hand gelesen,
// ohne Protobuf-Bibliothek.
object YahooStrom {
    const val ADRESSE = "wss://streamer.finance.yahoo.com/?version=2"

    // Mehr Symbole gleichzeitig abonniert die App nicht (Akku, Daten, Hoeflichkeit gegenueber dem Anbieter)
    const val MAX_SYMBOLE = 20

    // Hoechstens eine Aktualisierung je Symbol und Sekunde an die Oberflaeche
    const val DROSSEL_MS = 1_000L

    // Eine Verbindung, die so lange hielt, setzt die Pausen zurueck
    const val STABIL_MS = 30_000L

    // Ein Preis, der so weit vom letzten Kurs abweicht, gilt als Ausreisser und wird nicht uebernommen
    const val AUSREISSER = 0.25

    // Feld marketHours des Satzes: 1 = regulaere Sitzung. Nur diese Preise ersetzen den Kurs; Vor- und Nachboerse laufen
    // ueber den HTTP-Weg.
    const val REGULAER = 1

    private val PAUSEN_MS = longArrayOf(2_000L, 5_000L, 15_000L, 60_000L)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Symbole eines Abos: Anbieter-Symbol (so heisst es bei Yahoo) und die Symbole der App dazu
    // (Zweitnotiz und Alias koennen auf dasselbe Anbieter-Symbol zeigen)
    fun auswaehlen(
        offen: List<String>, depot: List<String>, merkliste: List<String>,
        abbilden: (String) -> String? = { it }, max: Int = MAX_SYMBOLE,
    ): FinnhubStrom.Abos {
        val anbieter = LinkedHashSet<String>()
        val zuordnung = LinkedHashMap<String, MutableList<String>>()
        for (k in offen.asReversed() + depot + merkliste) {
            if (k.isBlank() || Symbols.istAnleihe(k) || KursQuellen.istExtern(k)) continue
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

    // Was zu abonnieren und abzubestellen ist, wenn der Stand von alt auf neu wechselt
    fun abgleich(alt: Collection<String>, neu: Collection<String>): Pair<List<String>, List<String>> =
        neu.filter { it !in alt } to alt.filter { it !in neu }

    private fun listeText(art: String, symbole: Collection<String>): String =
        "{\"$art\":" + JsonArray(symbole.map { JsonPrimitive(it) }).toString() + "}"

    fun abonnieren(symbole: Collection<String>): String = listeText("subscribe", symbole)
    fun abbestellen(symbole: Collection<String>): String = listeText("unsubscribe", symbole)

    // ------------------------------------------------------------ Lesen

    // Ein Satz des Stroms: Symbol, Preis, Zeit in ms, Waehrung, Boerse, Sitzung (marketHours) und Tagesvolumen
    class Preis(
        val symbol: String, val preis: Double, val zeit: Long, val waehrung: String = "", val boerse: String = "",
        val sitzung: Int = -1, val volumen: Long = 0L,
    )

    // Umschlag: {"type":"pricing","message":"<Base64 eines Protobuf-Satzes>"}; null, wenn nichts Lesbares darin steht
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun lesen(text: String?): Preis? {
        val o = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return null
        val m = (o["message"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val roh = runCatching { kotlin.io.encoding.Base64.Mime.decode(m) }.getOrNull() ?: return null
        return satz(roh)
    }

    // Protobuf-Wire-Format: je Feld ein Schluessel (Feldnummer * 8 + Typ), Typ 0 Varint, 1 feste 8 Byte, 2 Laenge und Inhalt,
    // 5 feste 4 Byte (Little Endian). Gelesen werden: 1 Symbol, 2 Preis (Float), 3 Zeit (sint64), 4 Waehrung, 5 Boerse,
    // 7 Sitzung, 9 Tagesvolumen (sint64). Alles andere wird uebersprungen. Ohne Symbol, Preis > 0 und Zeit gibt es null.
    fun satz(b: ByteArray): Preis? {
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
        fun zickzack(v: Long): Long = (v ushr 1) xor -(v and 1L)
        while (p < b.size) {
            val schluessel = varint() ?: return null
            val feld = (schluessel ushr 3).toInt()
            when ((schluessel and 7L).toInt()) {
                0 -> { val v = varint() ?: return null
                    when (feld) { 3 -> zeit = zickzack(v); 7 -> sitzung = v.toInt(); 9 -> volumen = zickzack(v) } }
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
        // Zeit in Sekunden statt Millisekunden (vor dem Jahr 5138 in ms nie unter 1e11)
        if (zeit < 100_000_000_000L) zeit *= 1000L
        return Preis(symbol, preis, zeit, waehrung, boerse, sitzung, volumen)
    }

    // Preis als Handel der gemeinsamen Drossel; null, wenn nicht die regulaere Sitzung
    fun alsHandel(p: Preis, appSymbol: String): FinnhubStrom.Handel? =
        if (p.sitzung != REGULAER) null else FinnhubStrom.Handel(appSymbol, p.preis, p.zeit, p.volumen.toDouble())

    // Pause vor dem Versuch Nummer versuch (0 = erster Wiederholungsversuch): 2, 5, 15, 60 Sekunden, dann bleibt es bei 60
    fun pauseMs(versuch: Int): Long = PAUSEN_MS[versuch.coerceIn(0, PAUSEN_MS.size - 1)]

    // Status, nach dem nicht wiederholt wird: Ablehnung (401, 403) oder Limit (429); der Schalter bleibt, bis er aus- und
    // wieder eingeschaltet wird oder die App neu startet
    fun aufgeben(status: Int?): Boolean = status == 401 || status == 403 || status == 429

    // Soll die Verbindung stehen? Schalter an, App vorn, mindestens ein Symbol sichtbar
    fun soll(an: Boolean, vordergrund: Boolean, abos: FinnhubStrom.Abos): Boolean = an && vordergrund && !abos.leer

    // Kurs mit dem Preis des Stroms (in der Handelswaehrung des Kurses) und seiner Zeit; Tageswerte bleiben. Der
    // Umrechnungsfaktor zum Euro kommt aus dem Kurs selbst (Handelswaehrung je Euro = nativePrice / price). null, wenn der Preis nicht gilt:
    // nicht juenger als der Kurs, Kurs ohne Preis, abweichende Waehrung oder Ausreisser.
    fun anwenden(q: Quote, preis: Double, zeitMs: Long, jetzt: Long, waehrung: String = ""): Quote? {
        if (!preis.isFinite() || preis <= 0 || zeitMs <= 0 || zeitMs <= q.marketTime) return null
        if (q.price <= 0 || q.nativePrice <= 0) return null
        if (waehrung.isNotBlank() && !waehrung.equals(q.nativeCurrency, true)) return null
        if (abs(preis / q.nativePrice - 1.0) > AUSREISSER) return null
        val rate = q.nativePrice / q.price
        return q.copy(price = preis / rate, nativePrice = preis, marketTime = zeitMs, updatedAt = jetzt, secondaryExchange = "")
    }
}
