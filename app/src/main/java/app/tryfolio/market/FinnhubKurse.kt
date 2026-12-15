package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Rueckfall hinter Yahoo: Finnhub mit dem eigenen Schluessel der Person. Der kostenlose Tarif liefert laufende Kurse von
// US-Aktien, US-ETFs und Krypto (BINANCE:...USDT), dazu Firmenprofil (Name, Boersenwert) und Kennzahlen (52-Wochen-Spanne),
// aber keine Kerzen, Dividenden, Splits und keine Werte ausserhalb der USA (Status 403). Der Schluessel geht nur als
// Kopfzeile X-Finnhub-Token an den Anbieter, nie in eine Adresse. Hier stehen Adressen und Leser als reine Funktionen,
// darunter die Quelle mit Kontingent und Zwischenspeicher.
object FinnhubKurse {
    const val NAME = "Finnhub"
    const val SEITE = "https://finnhub.io"
    const val BASIS = "https://finnhub.io/api/v1"
    const val WAEHRUNG = "USD"
    const val KOPF = "X-Finnhub-Token"

    // Kerzen gibt es nur in bezahlten Tarifen; der Verlauf reicht dort weit zurueck
    const val VERLAUF_TAGE = 3_650L

    val ABSTAENDE = MassiveKurse.ABSTAENDE

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val US = Regex("[A-Z]{1,5}(-[A-Z])?")
    private val KRYPTO = Regex("([A-Z0-9]{2,10})-(USD|EUR)")
    private val US_SUCHE = Regex("[A-Z]{1,5}")

    // Kuerzel beim Anbieter. euro: der Kurs kommt in USDT und wird mit dem Eurokurs umgerechnet.
    class Abbildung(val symbol: String, val krypto: Boolean, val euro: Boolean)

    // Kuerzel der App beim Anbieter; null fuer alles, was der freie Tarif nicht liefert (Boersenzusatz wie .DE, Indizes
    // mit ^, Waehrungen mit =X, Terminkontrakte mit =F). US-Werte ohne Zusatz, BRK-B wird BRK.B. Krypto "BTC-USD" und
    // "BTC-EUR" wird BINANCE:BTCUSDT.
    fun abbilden(symbol: String): Abbildung? {
        if (US.matches(symbol)) return Abbildung(symbol.replace('-', '.'), krypto = false, euro = false)
        val m = KRYPTO.matchEntire(symbol) ?: return null
        return Abbildung("BINANCE:${m.groupValues[1]}USDT", krypto = true, euro = m.groupValues[2] == "EUR")
    }

    fun kopf(schluessel: String): Map<String, String> = mapOf(KOPF to schluessel)

    fun quoteAdresse(symbol: String): String = "$BASIS/quote?symbol=$symbol"
    fun profilAdresse(symbol: String): String = "$BASIS/stock/profile2?symbol=$symbol"
    fun metrikAdresse(symbol: String): String = "$BASIS/stock/metric?symbol=$symbol&metric=all"
    fun sucheAdresse(text: String): String = "$BASIS/search?q=" + java.net.URLEncoder.encode(text.trim(), "UTF-8")

    // Tageskerzen zwischen zwei Zeitpunkten in Sekunden (nur bezahlte Tarife)
    fun kerzenAdresse(symbol: String, vonSek: Long, bisSek: Long): String =
        "$BASIS/stock/candle?symbol=$symbol&resolution=D&from=$vonSek&to=$bisSek"

    private fun JsonObject.zahl(k: String): Double? = (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun objekt(text: String?): JsonObject? = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    // Text der Fehlerantwort ({"error":"..."}, etwa bei 403 oder 401); null, wenn die Antwort kein Fehler ist.
    fun fehlerLesen(text: String?): String? = objekt(text)?.text("error")

    // Kurs aus der Antwort von quote (c, d, dp, h, l, o, pc, t). jeEuro: Dollar je Euro, wenn der Kurs in Euro gemeint
    // ist (Krypto in USDT). null bei Fehler, ohne Kurs (unbekannter Wert liefert Nullen) oder bei anderer Form.
    fun quoteLesen(symbol: String, text: String, jetzt: Long, jeEuro: Double? = null): Quote? {
        val o = objekt(text) ?: return null
        if (fehlerLesen(text) != null) return null
        val teiler = jeEuro?.takeIf { it > 0 && it.isFinite() } ?: if (jeEuro == null) 1.0 else return null
        val p = o.zahl("c")?.takeIf { it > 0 } ?: return null
        val vor = o.zahl("pc")?.takeIf { it > 0 } ?: o.zahl("d")?.let { p - it }?.takeIf { it > 0 } ?: p
        val t = o.zahl("t")?.toLong()?.takeIf { it > 0 }
        fun e(x: Double) = x / teiler
        return Quote(
            symbol = symbol, name = Symbols.name(symbol), price = e(p), prevClose = e(vor),
            open = e(o.zahl("o")?.takeIf { it > 0 } ?: p), dayHigh = e(o.zahl("h")?.takeIf { it > 0 } ?: p),
            dayLow = e(o.zahl("l")?.takeIf { it > 0 } ?: p),
            nativeCurrency = if (jeEuro != null) "EUR" else WAEHRUNG, nativePrice = e(p), exchange = NAME,
            marketState = "UNKNOWN", updatedAt = jetzt, regularPrice = e(p), marketTime = t?.let { it * 1000L } ?: 0L,
        )
    }

    // Name und Boersenwert aus profile2 (marketCapitalization in Millionen); null bei Fehler oder leerer Antwort
    class Profil(val name: String, val marktwert: Double)

    fun profilLesen(text: String): Profil? {
        val o = objekt(text) ?: return null
        if (fehlerLesen(text) != null) return null
        val name = o.text("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return Profil(name, (o.zahl("marketCapitalization")?.takeIf { it > 0 } ?: 0.0) * 1_000_000.0)
    }

    // 52-Wochen-Spanne aus metric (metric.52WeekHigh und 52WeekLow); null, wenn eines fehlt
    class Spanne(val hoch: Double, val tief: Double)

    fun metrikLesen(text: String): Spanne? {
        val m = objekt(text)?.get("metric") as? JsonObject ?: return null
        val hoch = m.zahl("52WeekHigh")?.takeIf { it > 0 } ?: return null
        val tief = m.zahl("52WeekLow")?.takeIf { it > 0 } ?: return null
        return Spanne(hoch, tief)
    }

    // Kurs mit Name, Boersenwert und Jahresspanne ergaenzt, soweit bekannt; Werte in Handelswaehrung
    fun ergaenzen(q: Quote, profil: Profil?, spanne: Spanne?): Quote = q.copy(
        name = profil?.name ?: q.name,
        marketCap = profil?.marktwert ?: q.marketCap,
        weekHigh52 = spanne?.hoch?.let { maxOf(it, q.dayHigh) } ?: q.weekHigh52,
        weekLow52 = spanne?.tief?.let { minOf(it, q.dayLow.takeIf { l -> l > 0 } ?: it) } ?: q.weekLow52,
    )

    // Tageskerzen aus stock/candle (Felder s, t, o, h, l, c, v als Listen), aelteste zuerst; null bei Fehler oder anderer
    // Form, leer bei s = no_data
    fun kerzenLesen(text: String): List<Candle>? {
        val o = objekt(text) ?: return null
        if (fehlerLesen(text) != null) return null
        when (o.text("s")) {
            "no_data" -> return emptyList()
            "ok" -> {}
            else -> return null
        }
        fun liste(k: String): List<Double?>? = (o[k] as? JsonArray)?.map { (it as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { d -> d.isFinite() } }
        val t = liste("t") ?: return null
        val c = liste("c") ?: return null
        val op = liste("o"); val h = liste("h"); val l = liste("l"); val v = liste("v")
        return t.indices.mapNotNull { i ->
            val zeit = t[i]?.toLong()?.takeIf { it > 0 } ?: return@mapNotNull null
            val schluss = c.getOrNull(i)?.takeIf { it > 0 } ?: return@mapNotNull null
            Candle(zeit * 1000L, op?.getOrNull(i) ?: schluss, h?.getOrNull(i) ?: schluss, l?.getOrNull(i) ?: schluss, schluss, v?.getOrNull(i) ?: 0.0)
        }.sortedBy { it.t }
    }

    // Treffer der Suche (result mit symbol, description, type): nur US-Aktien und US-ETFs ohne Boersenzusatz im
    // Kuerzel. Viele Treffer tragen Kuerzel anderer Boersen (SIEMENS.BD); die liefert der Tarif nicht.
    fun sucheLesen(text: String): List<MarketApi.SearchHit> {
        val o = objekt(text) ?: return emptyList()
        val r = o["result"] as? JsonArray ?: return emptyList()
        return r.mapNotNull { e ->
            val d = e as? JsonObject ?: return@mapNotNull null
            val s = d.text("symbol")?.trim()?.takeIf { US_SUCHE.matches(it) } ?: return@mapNotNull null
            val art = when (d.text("type")?.trim()?.lowercase()) {
                "common stock" -> "EQUITY"
                "etp", "etf" -> "ETF"
                else -> return@mapNotNull null
            }
            MarketApi.SearchHit(s, d.text("description")?.trim()?.takeIf { it.isNotEmpty() } ?: s, art, "")
        }.distinctBy { it.symbol }.take(15)
    }

    // Tage, die ein Zeitraum der App zurueckreicht, wenn die Kerzen ihn ganz abdecken; null fuer Tages- und Wochenchart
    fun zeitraumTage(range: String): Long? = TiingoKurse.zeitraumTage(range)
}

// Die Quelle selbst: stumm ohne Schluessel und fuer jedes Kuerzel, das der freie Tarif nicht liefert. Je Wert ein Abruf
// von quote (30 Sekunden im Speicher), dazu profile2 (7 Tage) und metric (1 Tag), wenn das Kontingent noch zehn Abrufe
// frei hat. Die Abrufe laufen nacheinander mit dem Mindestabstand der Gruppe (Abrufkontingent.FINNHUB), ist das Kontingent
// aufgebraucht, antwortet die Quelle nicht. Kerzen gibt es nur in bezahlten Tarifen: ein Versuch je Schluessel, nach 403
// nicht mehr. Krypto in Euro wird mit usdJeEuro (Dollar je Euro) umgerechnet. Dividenden und Splits gehoeren nicht zu
// dieser Quelle.
class FinnhubQuelle(
    abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    schluessel: () -> String,
    kontingent: () -> Abrufkontingent? = { null },
    private val usdJeEuro: suspend () -> Double? = { null },
    uhr: () -> Long = System::currentTimeMillis,
) : RueckfallKern<List<Candle>>(abruf, schluessel, kontingent, uhr, Abrufkontingent.FINNHUB), KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = FinnhubKurse.WAEHRUNG

    private companion object {
        const val QUOTE_HALTEN_MS = 30_000L
        const val FEHLT_HALTEN_MS = 10 * 60_000L
        const val PROFIL_HALTEN_MS = 7 * 86_400_000L
        const val METRIK_HALTEN_MS = 86_400_000L
        // Soviele Abrufe muessen im Kontingent noch frei sein, damit profile2 und metric gefragt werden
        const val ZUSATZ_RESERVE = 10L
    }

    private val schluesselDavor = schluessel
    private val quotes = HashMap<String, Eintrag<Quote?>>()
    private val profile = HashMap<String, Eintrag<FinnhubKurse.Profil?>>()
    private val metriken = HashMap<String, Eintrag<FinnhubKurse.Spanne?>>()
    @Volatile private var kerzenFest = false

    override fun kopf(schluessel: String): Map<String, String> = FinnhubKurse.kopf(schluessel)

    override fun verwerfen() { quotes.clear(); profile.clear(); metriken.clear(); kerzenFest = false }

    // Gilt nur unter der Sperre. Ohne Antwort oder ohne Kontingent bleibt der Eintrag leer und wird nicht gemerkt.
    private suspend fun profil(t: String, s: String, jetzt: Long): FinnhubKurse.Profil? {
        profile[t]?.takeIf { jetzt - it.zeit < PROFIL_HALTEN_MS }?.let { return it.wert }
        val e = holen(FinnhubKurse.profilAdresse(t), s, ZUSATZ_RESERVE)
        val p = if (e.fest) null else e.text?.let(FinnhubKurse::profilLesen)
        if (e.fest || e.text != null) profile[t] = Eintrag(jetzt, p)
        return p
    }

    private suspend fun spanne(t: String, s: String, jetzt: Long): FinnhubKurse.Spanne? {
        metriken[t]?.takeIf { jetzt - it.zeit < METRIK_HALTEN_MS }?.let { return it.wert }
        val e = holen(FinnhubKurse.metrikAdresse(t), s, ZUSATZ_RESERVE)
        val m = if (e.fest) null else e.text?.let(FinnhubKurse::metrikLesen)
        if (e.fest || e.text != null) metriken[t] = Eintrag(jetzt, m)
        return m
    }

    private suspend fun quote(symbol: String, f: FinnhubKurse.Abbildung, jeEuro: Double?): Quote? = mitSchluessel { s ->
        val jetzt = uhr()
        quotes[symbol]?.takeIf { jetzt - it.zeit < (if (it.wert == null) FEHLT_HALTEN_MS else QUOTE_HALTEN_MS) }
            ?.let { return@mitSchluessel it.wert }
        val e = holen(FinnhubKurse.quoteAdresse(f.symbol), s)
        if (e.fest) { quotes[symbol] = Eintrag(jetzt, null); return@mitSchluessel null }
        val text = e.text ?: return@mitSchluessel null
        val q = FinnhubKurse.quoteLesen(symbol, text, jetzt, jeEuro)
        if (q == null) { quotes[symbol] = Eintrag(jetzt, null); return@mitSchluessel null }
        val fertig = if (f.krypto) q else FinnhubKurse.ergaenzen(q, profil(f.symbol, s, jetzt), spanne(f.symbol, s, jetzt))
        quotes[symbol] = Eintrag(jetzt, fertig)
        fertig
    }

    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        if (schluesselDavor().isBlank()) return aus
        for (k in kennungen) {
            val f = FinnhubKurse.abbilden(k) ?: continue
            val jeEuro: Double? = if (f.euro) (usdJeEuro()?.takeIf { it > 0 && it.isFinite() } ?: continue) else null
            quote(k, f, jeEuro)?.let { aus[k] = it }
        }
        return aus
    }

    // Tageskerzen eines US-Werts; null ohne Schluessel, ohne Entsprechung oder nachdem der Tarif sie verweigert hat
    private suspend fun tagesreihe(symbol: String): List<Candle>? {
        val f = FinnhubKurse.abbilden(symbol)?.takeIf { !it.krypto } ?: return null
        if (kerzenFest) return null
        return daten(f.symbol) { s ->
            val bis = Math.floorDiv(uhr(), 1000L)
            val e = holen(FinnhubKurse.kerzenAdresse(f.symbol, bis - FinnhubKurse.VERLAUF_TAGE * 86_400L, bis), s)
            if (e.fest) { kerzenFest = true; emptyList() } else e.text?.let(FinnhubKurse::kerzenLesen)
        }
    }

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series {
        val tage = FinnhubKurse.zeitraumTage(range)?.takeIf { interval in FinnhubKurse.ABSTAENDE } ?: return Series(emptyList())
        val ab = uhr() - tage * TAG
        return Series(MassiveKurse.verdichten(tagesreihe(kennung).orEmpty().filter { it.t >= ab }, interval))
    }

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in FinnhubKurse.ABSTAENDE || bisMs < vonMs) return Series(emptyList())
        return Series(MassiveKurse.verdichten(tagesreihe(kennung).orEmpty().filter { it.t in vonMs..bisMs }, interval))
    }

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    // Fragt immer; MarketApi.search ruft sie nur, wenn die Hauptquelle ausgefallen ist
    override suspend fun suche(text: String): List<MarketApi.SearchHit> {
        if (text.isBlank()) return emptyList()
        val treffer = mitSchluessel { s ->
            val e = holen(FinnhubKurse.sucheAdresse(text), s)
            if (e.fest) null else e.text?.let(FinnhubKurse::sucheLesen)
        }.orEmpty()
        treffer.forEach { Symbols.merkeArt(it.symbol, Symbols.artAusYahoo(it.type)) }
        return treffer
    }

    override suspend fun wechselkurse(): Map<String, Double> = emptyMap()
}
