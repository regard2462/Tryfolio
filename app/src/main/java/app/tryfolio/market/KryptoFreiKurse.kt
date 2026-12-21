package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Rueckfall hinter Yahoo fuer Krypto (BTC-USD, ETH-EUR), ohne Schluessel: Kraken, dahinter Binance (nur
// data-api.binance.vision, die Marktdaten-Adresse des Anbieters). Beide bieten oeffentliche Marktdaten ohne Konto. Hier stehen Zuordnung der Kuerzel, Adressen, Leser und die Auswahl der Stufe als reine Funktionen, darunter
// die Stufe mit Zwischenspeicher und Mindestabstand und die Quelle, die die Stufen der Reihe nach fragt.
object KryptoFreiKurse {
    private const val TAG = 86_400_000L

    // seitenGroesse: Kerzen je Abruf, maxSeiten: so viele Abrufe fuer einen
    // Verlauf, blaettern: false = der Anbieter haelt nur die letzten seitenGroesse Kerzen (Kraken), ein Blaettern bringt nichts.
    // waehrungen: Gegenwaehrungen, die der Anbieter als Paar fuehrt (Binance hat kein Paar in Dollar, nur in USDT; das gilt
    // nicht als Dollar und wird ausgelassen).
    enum class Anbieter(
        val anzeige: String, val seite: String, val gruppe: String, val seitenGroesse: Int, val maxSeiten: Int,
        val blaettern: Boolean, val waehrungen: Set<String>,
    ) {
        KRAKEN("Kraken", "https://www.kraken.com", Abrufkontingent.KRAKEN, 720, 1, false, setOf("USD", "EUR", "GBP")),
        BINANCE("Binance", "https://www.binance.com", Abrufkontingent.BINANCE, 1000, 5, true, setOf("EUR", "GBP")),
    }

    private val KRYPTO = Regex("([A-Z0-9]{2,10})-(USD|EUR|GBP)")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Basis und Gegenwaehrung eines Krypto-Kuerzels der App; null fuer jedes andere Kuerzel
    class Paar(val basis: String, val gegen: String)

    fun paar(symbol: String): Paar? = KRYPTO.matchEntire(symbol)?.let { Paar(it.groupValues[1], it.groupValues[2]) }

    // Stufen fuer ein Paar in der Reihenfolge Kraken, Binance; nur Anbieter, die die Gegenwaehrung als Paar fuehren
    fun reihenfolge(p: Paar): List<Anbieter> = Anbieter.values().filter { p.gegen in it.waehrungen }

    // Anbieter zu dem Namen, den ein Kurs in Quote.exchange traegt; null fuer andere Namen
    fun anbieterZu(exchange: String?): Anbieter? = Anbieter.values().firstOrNull { it.anzeige == exchange }

    // Kennung des Paars beim Anbieter: Kraken nennt Bitcoin XBT und Dogecoin XDG, Binance schreibt ohne Strich
    fun produkt(a: Anbieter, p: Paar): String = when (a) {
        Anbieter.KRAKEN -> (when (p.basis) { "BTC" -> "XBT"; "DOGE" -> "XDG"; else -> p.basis }) + p.gegen
        Anbieter.BINANCE -> p.basis + p.gegen
    }

    fun quoteAdresse(a: Anbieter, p: Paar): String = when (a) {
        Anbieter.KRAKEN -> "https://api.kraken.com/0/public/Ticker?pair=${produkt(a, p)}"
        Anbieter.BINANCE -> "https://data-api.binance.vision/api/v3/ticker/24hr?symbol=${produkt(a, p)}"
    }

    // Abstand der Kerzen beim Anbieter. code: Angabe in der Adresse, ms: Dauer einer Kerze, verdichten: Abstand der App
    // (1wk, 1mo), wenn der Anbieter ihn nicht fuehrt und die Kerzen aus Tageskerzen entstehen.
    class Abstand(val code: String, val ms: Long, val verdichten: String? = null)

    private const val MIN = 60_000L

    // Abstand der App (Yahoo-Schreibweise) beim Anbieter; null, wenn er ihn nicht liefern kann. Zwei Minuten gibt es bei
    // keinem der beiden, dafuer kommen Fuenf-Minuten-Kerzen (gleicher Zeitraum, groebere Kerzen).
    fun abstand(a: Anbieter, interval: String): Abstand? = when (a) {
        Anbieter.KRAKEN -> when (interval) {
            "1m" -> Abstand("1", MIN); "2m", "5m" -> Abstand("5", 5 * MIN); "15m" -> Abstand("15", 15 * MIN)
            "30m" -> Abstand("30", 30 * MIN); "60m", "1h" -> Abstand("60", 60 * MIN)
            "1d" -> Abstand("1440", TAG); "1wk" -> Abstand("10080", 7 * TAG)
            "1mo" -> Abstand("1440", TAG, "1mo")
            else -> null
        }
        Anbieter.BINANCE -> when (interval) {
            "1m" -> Abstand("1m", MIN); "2m", "5m" -> Abstand("5m", 5 * MIN); "15m" -> Abstand("15m", 15 * MIN)
            "30m" -> Abstand("30m", 30 * MIN); "60m", "1h" -> Abstand("1h", 60 * MIN)
            "1d" -> Abstand("1d", TAG); "1wk" -> Abstand("1w", 7 * TAG); "1mo" -> Abstand("1M", 30 * TAG)
            else -> null
        }
    }

    // Tage, die ein Zeitraum der App zurueckreicht; null fuer max und unbekannte Zeitraeume
    fun zeitraumTage(range: String): Long? = when (range) {
        "1d" -> 1L; "5d" -> 5L; "1mo" -> 31L; "3mo" -> 92L; "6mo" -> 183L; "ytd", "1y" -> 366L; "2y" -> 731L
        "5y" -> 1_830L; "6y" -> 2_200L; "10y" -> 3_660L
        else -> null
    }

    // Adresse einer Seite Kerzen ab startMs. Kraken liefert die letzten 720 Kerzen nach since, Binance bis zu 1000 ab startTime.
    fun kerzenAdresse(a: Anbieter, p: Paar, ab: Abstand, startMs: Long, bisMs: Long): String = when (a) {
        Anbieter.KRAKEN -> "https://api.kraken.com/0/public/OHLC?pair=${produkt(a, p)}&interval=${ab.code}&since=${maxOf(0L, startMs / 1000L - 1L)}"
        Anbieter.BINANCE -> "https://data-api.binance.vision/api/v3/klines?symbol=${produkt(a, p)}&interval=${ab.code}&startTime=$startMs&endTime=$bisMs&limit=${a.seitenGroesse}"
    }

    // Beginn der naechsten Seite; null, wenn nichts mehr zu holen ist (kurze Seite, Anbieter ohne Blaettern)
    fun naechsterStart(a: Anbieter, seite: List<Candle>, startMs: Long, schrittMs: Long): Long? = when {
        !a.blaettern || seite.size < a.seitenGroesse -> null
        else -> seite.last().t + 1L
    }

    // Status der Antwort: Kraken meldet Begrenzungen mit Status 200 und einem Fehlertext im Koerper
    fun statusVon(a: Anbieter, code: Int, text: String?): Int =
        if (a == Anbieter.KRAKEN && code in 200..299 && text != null && ("EAPI:Rate limit" in text || "Temporary lockout" in text)) 429 else code

    // Diese Antworten beenden die Nutzung des Anbieters fuer die Sitzung: nichts wiederholen
    fun sperrend(code: Int): Boolean = code == 403 || code == 418 || code == 429 || code == 451

    private fun objekt(text: String?): JsonObject? = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.content
    private fun JsonObject.zahl(k: String): Double? = text(k)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonPrimitive.zahl(): Double? = content.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonArray.zahl(i: Int): Double? = (getOrNull(i) as? JsonPrimitive)?.zahl()

    private fun krakenFehler(o: JsonObject): Boolean = (o["error"] as? JsonArray)?.isNotEmpty() == true

    // Laufender Kurs mit Veraenderung seit dem Vergleichskurs. Kraken: letzter Preis c und Eroeffnung des Tages o (UTC, bei
    // Krypto der Schluss des Vortags); Binance: lastPrice
    // und openPrice der letzten 24 Stunden (ticker/24hr). Preise in der Gegenwaehrung des Paars. Das Volumen fehlt, weil die
    // Anbieter es in der Basis melden und Yahoo in der Gegenwaehrung. null bei Fehlern, unbekanntem Paar oder anderer Form.
    fun quoteLesen(a: Anbieter, p: Paar, symbol: String, text: String, jetzt: Long): Quote? {
        val o = objekt(text) ?: return null
        // Reihenfolge: Preis, Vergleichskurs, Hoch, Tief
        val w: List<Double?> = when (a) {
            Anbieter.KRAKEN -> {
                if (krakenFehler(o)) return null
                val r = (o["result"] as? JsonObject)?.values?.firstOrNull() as? JsonObject ?: return null
                listOf((r["c"] as? JsonArray)?.zahl(0), r.zahl("o"), (r["h"] as? JsonArray)?.zahl(0), (r["l"] as? JsonArray)?.zahl(0))
            }
            Anbieter.BINANCE -> listOf(o.zahl("lastPrice"), o.zahl("openPrice"), o.zahl("highPrice"), o.zahl("lowPrice"))
        }
        val preis = w[0]; val vor = w[1]; val hoch = w[2]; val tief = w[3]
        val p0 = preis?.takeIf { it > 0 } ?: return null
        return Quote(
            symbol = symbol, name = Symbols.name(symbol), price = p0, prevClose = vor?.takeIf { it > 0 } ?: p0, open = vor?.takeIf { it > 0 } ?: p0,
            dayHigh = maxOf(hoch ?: p0, p0), dayLow = minOf(tief?.takeIf { it > 0 } ?: p0, p0),
            nativeCurrency = p.gegen, nativePrice = p0, exchange = a.anzeige, marketState = "REGULAR", updatedAt = jetzt,
            regularPrice = p0, marketTime = jetzt,
        )
    }

    // Kerzen einer Seite, aelteste zuerst; null bei Fehler oder anderer Form, leer ohne Kerzen.
    // Kraken: result.PAAR = [[Zeit in s, o, h, l, c, vwap, Menge, Anzahl]], Binance: [[Beginn in ms, o, h, l, c, Menge, ...]]
    fun kerzenLesen(a: Anbieter, text: String): List<Candle>? {
        val zeilen: List<JsonArray> = when (a) {
            Anbieter.KRAKEN -> {
                val o = objekt(text) ?: return null
                if (krakenFehler(o)) return null
                val r = o["result"] as? JsonObject ?: return null
                (r.values.firstOrNull { it is JsonArray } as? JsonArray ?: return null).mapNotNull { it as? JsonArray }
            }
            else -> (runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return null).mapNotNull { it as? JsonArray }
        }
        return zeilen.mapNotNull { z ->
            val t = z.zahl(0)?.toLong() ?: return@mapNotNull null
            when (a) {
                Anbieter.KRAKEN -> kerze(t * 1000L, z.zahl(1), z.zahl(2), z.zahl(3), z.zahl(4), z.zahl(6))
                Anbieter.BINANCE -> kerze(t, z.zahl(1), z.zahl(2), z.zahl(3), z.zahl(4), z.zahl(5))
            }
        }.sortedBy { it.t }
    }

    private fun kerze(t: Long, o: Double?, h: Double?, l: Double?, c: Double?, v: Double?): Candle? {
        val schluss = c?.takeIf { it > 0 } ?: return null
        return Candle(t, o?.takeIf { it > 0 } ?: schluss, h?.takeIf { it > 0 } ?: schluss, l?.takeIf { it > 0 } ?: schluss, schluss, v ?: 0.0)
    }

    // Vollstaendigkeit eines Verlaufs: Anbieter ohne Blaettern (Kraken) halten nur die letzten Kerzen; war die Seite voll und
    // beginnt sie nach dem Fenster, fehlt der Anfang, und die naechste Stufe ist dran. Abgeschnittene Reihen verfaelschen
    // Rechnungen, darum gilt sie als nicht geliefert.
    fun abgeschnitten(a: Anbieter, kerzen: List<Candle>, letzteSeiteVoll: Boolean, vonMs: Long, schrittMs: Long): Boolean =
        !a.blaettern && letzteSeiteVoll && (kerzen.firstOrNull()?.t ?: Long.MAX_VALUE) > vonMs + 2 * schrittMs
}

// Eine Stufe der Kette: ein Anbieter mit eigenem Mindestabstand und Kontingent (Abrufkontingent.KRAKEN, BINANCE),
// ohne Schluessel. Kurse bleiben 30 Sekunden im Speicher, Verlaeufe eine Minute (Abstaende unter einem Tag) oder zehn
// Minuten, ein Paar, das der Anbieter nicht kennt, zehn Minuten lang als fehlend. Nach 403, 418, 429 oder 451 fragt die Stufe in
// dieser Sitzung nicht mehr; Netzfehler pausieren fuenf Minuten (RueckfallKern).
class KryptoFreiStufe(
    val anbieter: KryptoFreiKurse.Anbieter,
    abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    kontingent: () -> Abrufkontingent? = { null },
    uhr: () -> Long = System::currentTimeMillis,
) : RueckfallKern<Unit>(abruf, { "frei" }, kontingent, uhr, anbieter.gruppe) {

    private companion object {
        const val QUOTE_HALTEN_MS = 30_000L
        const val FEHLT_HALTEN_MS = 10 * 60_000L
        const val KURZ_HALTEN_MS = 60_000L
        const val LANG_HALTEN_MS = 10 * 60_000L
    }

    // true, wenn der Anbieter in dieser Sitzung gesperrt hat
    @Volatile var gesperrt = false
        private set

    // Letzter Abruf ohne Antwort (Netz, Kontingent), nur innerhalb von mitSchluessel benutzt
    private var ohneAntwort = false

    private val quotes = HashMap<String, Eintrag<Quote?>>()
    private val reihen = HashMap<String, Eintrag<List<Candle>?>>()

    override fun kopf(schluessel: String): Map<String, String> = emptyMap()

    override fun status(a: MarketApi.Antwort): Int {
        val c = KryptoFreiKurse.statusVon(anbieter, a.code, a.text)
        if (KryptoFreiKurse.sperrend(c)) gesperrt = true
        return c
    }

    suspend fun quote(symbol: String, p: KryptoFreiKurse.Paar): Quote? {
        if (gesperrt) return null
        return mitSchluessel { s ->
            val jetzt = uhr()
            quotes[symbol]?.takeIf { jetzt - it.zeit < (if (it.wert == null) FEHLT_HALTEN_MS else QUOTE_HALTEN_MS) }
                ?.let { return@mitSchluessel it.wert }
            if (gesperrt) return@mitSchluessel null
            val e = holen(KryptoFreiKurse.quoteAdresse(anbieter, p), s)
            if (e.fest) { quotes[symbol] = Eintrag(jetzt, null); return@mitSchluessel null }
            val text = e.text ?: return@mitSchluessel null
            val q = KryptoFreiKurse.quoteLesen(anbieter, p, symbol, text, jetzt)
            quotes[symbol] = Eintrag(jetzt, q)
            q
        }
    }

    // Kerzen von vonMs bis bisMs im Abstand interval; null, wenn der Anbieter den Abstand nicht fuehrt, nichts oder nur
    // einen Teil des Fensters liefert. merke: Schluessel fuer den Zwischenspeicher (Zeitraum oder Fenster).
    suspend fun kerzen(symbol: String, p: KryptoFreiKurse.Paar, interval: String, vonMs: Long, bisMs: Long, merke: String): List<Candle>? {
        val ab = KryptoFreiKurse.abstand(anbieter, interval) ?: return null
        if (gesperrt || bisMs <= vonMs) return null
        return mitSchluessel { s ->
            val jetzt = uhr()
            val frist = if (ab.ms < TAG && ab.verdichten == null) KURZ_HALTEN_MS else LANG_HALTEN_MS
            reihen[merke]?.takeIf { jetzt - it.zeit < (if (it.wert == null) FEHLT_HALTEN_MS else frist) }?.let { return@mitSchluessel it.wert }
            ohneAntwort = false
            val r = laden(s, p, ab, interval, vonMs, bisMs)
            // Ohne Antwort (Netz, Kontingent) wird nichts gemerkt, ein fester Fehlschlag oder eine leere Reihe schon
            if (r != null || !gesperrt && !ohneAntwort) reihen[merke] = Eintrag(jetzt, r)
            r
        }
    }

    private suspend fun laden(s: String, p: KryptoFreiKurse.Paar, ab: KryptoFreiKurse.Abstand, interval: String, vonMs: Long, bisMs: Long): List<Candle>? {
        val alle = ArrayList<Candle>()
        var start = vonMs
        var seiten = 0
        var voll = false
        var fertig = false
        while (seiten < anbieter.maxSeiten) {
            val e = holen(KryptoFreiKurse.kerzenAdresse(anbieter, p, ab, start, bisMs), s)
            if (e.text == null && !e.fest) ohneAntwort = true
            val seite = e.text?.let { KryptoFreiKurse.kerzenLesen(anbieter, it) } ?: return null
            seiten++
            alle += seite
            voll = seite.size >= anbieter.seitenGroesse
            val n = KryptoFreiKurse.naechsterStart(anbieter, seite, start, ab.ms)
            if (n == null || n >= bisMs) { fertig = true; break }
            start = n
        }
        if (!fertig) return null
        val sortiert = alle.distinctBy { it.t }.sortedBy { it.t }.filter { it.t >= vonMs - ab.ms && it.t <= bisMs }
        if (sortiert.isEmpty() || KryptoFreiKurse.abgeschnitten(anbieter, sortiert, voll, vonMs, ab.ms)) return null
        return if (ab.verdichten != null) MassiveKurse.verdichten(sortiert, ab.verdichten) else sortiert
    }
}

// Die Quelle in der Kette hinter Yahoo: fragt fuer Kuerzel wie BTC-USD die Stufen Kraken, Binance der Reihe nach,
// die erste Antwort gilt; fuer alles andere ist sie stumm. Eine Stufe, die nichts liefert (unbekanntes Paar, Sperre, nur
// ein Teil des Verlaufs), gibt an die naechste weiter. Dividenden, Splits und Suche gibt es nicht.
class KryptoFreiQuelle(
    private val stufen: List<KryptoFreiStufe>,
    private val uhr: () -> Long = System::currentTimeMillis,
) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    // Netz zurueck: die Pausen nach Fehlern der Leitung fallen weg
    fun netzPauseAufheben() = stufen.forEach { it.netzPauseAufheben() }

    private fun dran(p: KryptoFreiKurse.Paar): List<KryptoFreiStufe> {
        val r = KryptoFreiKurse.reihenfolge(p)
        // [0.81] Ein abgeschalteter Anbieter (Nutzer oder Quellenbuendel) wird uebersprungen
        return stufen.filter { it.anbieter in r && app.tryfolio.engine.Quellenwahl.erlaubt(it.anbieter.name.lowercase()) }.sortedBy { r.indexOf(it.anbieter) }
    }

    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for (k in kennungen) {
            val p = KryptoFreiKurse.paar(k) ?: continue
            for (st in dran(p)) {
                val q = st.quote(k, p)
                if (q != null) { aus[k] = q; app.tryfolio.engine.Quellenstand.geantwortet(app.tryfolio.engine.Quellenrang.Datenart.KURS, st.anbieter.name.lowercase()); break }
            }
        }
        return aus
    }

    private suspend fun reihe(kennung: String, interval: String, von: Long, bis: Long, merke: String): Series {
        val p = KryptoFreiKurse.paar(kennung) ?: return Series(emptyList())
        for (st in dran(p)) {
            val l = st.kerzen(kennung, p, interval, von, bis, merke)
            if (!l.isNullOrEmpty()) {
                val art = if (interval.endsWith("m") || interval.endsWith("h")) app.tryfolio.engine.Quellenrang.Datenart.HISTORIE_INTRADAY else app.tryfolio.engine.Quellenrang.Datenart.HISTORIE_TAGE
                app.tryfolio.engine.Quellenstand.geantwortet(art, st.anbieter.name.lowercase())
                return Series(l)
            }
        }
        return Series(emptyList())
    }

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series {
        val tage = KryptoFreiKurse.zeitraumTage(range) ?: return Series(emptyList())
        val bis = uhr()
        return reihe(kennung, interval, bis - tage * 86_400_000L, bis, "$kennung|$interval|$range")
    }

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series =
        reihe(kennung, interval, vonMs, minOf(bisMs, uhr()), "$kennung|$interval|$vonMs|$bisMs")

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<app.tryfolio.engine.Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun wechselkurse(): Map<String, Double> = emptyMap()
}
