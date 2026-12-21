package app.tryfolio.market

import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.EurexOptionen
import app.tryfolio.engine.HkexOptionen
import app.tryfolio.engine.JpxOptionen
import app.tryfolio.engine.OptionsZahlen
import app.tryfolio.engine.TaifexOptionen
import app.tryfolio.engine.MarketHours
import app.tryfolio.engine.Ticks
import app.tryfolio.engine.Zeitraum
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs

// Haelt die Live-Kurse. Alle Preise werden auf EUR umgerechnet, damit Depot und Orders in einer
// Waehrung rechnen; der Originalkurs bleibt in Quote.nativePrice.
// Xetra-Werte (.DE) kommen wenn moeglich von Frankfurt (.F), das von 8 bis 22 Uhr handelt, Xetra nur bis 17:30.
// Findet sich keine Frankfurter Notierung, wird nach einer halben Stunde erneut geprueft.
// Auslaendische Aktien bekommen eine deutsche Zweitnotiz: ausserhalb der Handelszeit ihres Heimatplatzes gilt
// deren juengerer Kurs, und der Tageschart ergaenzt die Zeit davor und danach. Die Zuordnung steht in zweitDatei.
class MarketRepository(
    private val api: MarketApi,
    private val scope: CoroutineScope,
    private val zweitDatei: File? = null,
    // Ordner fuer den gespeicherten Stand (Kerzen, Kurse, Stammdaten); null = nur Arbeitsspeicher
    standOrdner: File? = null,
) {

    private val _quotes = MutableStateFlow<Map<String, Quote>>(emptyMap())
    val quotes: StateFlow<Map<String, Quote>> = _quotes.asStateFlow()

    // Live-Strom von Finnhub (nur mit Schluessel, nur auf Android und Desktop): Trades ersetzen Preis und Zeit im Kurs,
    // Tageswerte bleiben vom letzten HTTP-Stand. stand: Zeit des Trades und Zeit der Uebernahme je Symbol.
    class LiveStand(val handelZeit: Long, val angewendetAm: Long)

    private val _live = MutableStateFlow<Map<String, LiveStand>>(emptyMap())
    val liveStand: StateFlow<Map<String, LiveStand>> = _live.asStateFlow()

    val strom: FinnhubStromLauf by lazy {
        FinnhubStromLauf(scope, { app.tryfolio.plattform.LiveStromPlattform.anbindung() }, { liveAnwenden(it) })
    }

    // Yahoo-Strom (Schalter in den Datenquellen, ab Werk aus): gleiche Wege wie der Finnhub-Strom, Preis in der Handelswaehrung
    val yahooStrom: YahooStromLauf by lazy {
        YahooStromLauf(scope, { app.tryfolio.plattform.LiveStromPlattform.anbindung() }, { h, w -> yahooAnwenden(h, w) })
    }

    private fun yahooAnwenden(handel: List<FinnhubStrom.Handel>, waehrung: Map<String, String>) {
        val jetzt = System.currentTimeMillis()
        val stand = HashMap<String, LiveStand>()
        _quotes.update { alt ->
            stand.clear()
            var neu: HashMap<String, Quote>? = null
            for (h in handel) {
                val q = (neu?.get(h.symbol) ?: alt[h.symbol]) ?: continue
                val k = YahooStrom.anwenden(q, h.preis, h.zeit, jetzt, waehrung[h.symbol].orEmpty()) ?: continue
                if (neu == null) neu = HashMap()
                neu[h.symbol] = k
                stand[h.symbol] = LiveStand(h.zeit, jetzt)
            }
            if (neu == null) alt else alt + neu
        }
        if (stand.isNotEmpty()) _live.update { it + stand }
    }

    // Gedrosselte Trades (je Symbol der App der juengste) in die Kurse uebernehmen, in einem Schritt
    private fun liveAnwenden(handel: List<FinnhubStrom.Handel>) {
        val usd = fx.value["USD"]?.takeIf { it > 0 } ?: return
        val jetzt = System.currentTimeMillis()
        val stand = HashMap<String, LiveStand>()
        _quotes.update { alt ->
            stand.clear()
            var neu: HashMap<String, Quote>? = null
            for (h in handel) {
                val q = (neu?.get(h.symbol) ?: alt[h.symbol]) ?: continue
                val krypto = FinnhubKurse.abbilden(h.symbol)?.krypto == true
                val k = FinnhubStrom.anwenden(q, h.preis, h.zeit, jetzt, usd, krypto) ?: continue
                if (neu == null) neu = HashMap()
                neu[h.symbol] = k
                stand[h.symbol] = LiveStand(h.zeit, jetzt)
            }
            if (neu == null) alt else alt + neu
        }
        if (stand.isNotEmpty()) _live.update { it + stand }
    }

    // HTTP-Kurs, aber ein juengerer Preis des Stroms bleibt
    // Nachtkurse der US-Werte (Nasdaq, nur nachts und mit Zustimmung): im Hintergrund holen, danach in die Kurse setzen. Ein Lauf zugleich.
    private val nachtLaeuft = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun nachtLaden(kurse: Map<String, Quote>) {
        if (kurse.isEmpty() || !nachtLaeuft.compareAndSet(false, true)) return
        scope.launch {
            try {
                val neu = NasdaqNacht.nachladen(kurse) { u -> api.anfrage(u, NasdaqKalender.KOPF).let { it.code to it.text } }
                if (neu) _quotes.update { alt -> alt.mapValues { (k, q) -> NasdaqNacht.anwenden(k, q) } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                nachtLaeuft.set(false)
            }
        }
    }

    private fun mitStrom(alt: Quote?, http: Quote): Quote {
        val l = _live.value[http.symbol]
        return FinnhubStrom.mischen(if (alt != null && l != null && alt.marketTime == l.handelZeit) alt else null, http)
    }

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    // Fehlercode: null, "UNREACHABLE", "FX_MISSING", "PARTIAL".
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    // Symbole, die im Hintergrund aktuell gehalten werden.
    private val tracked = MutableStateFlow<Set<String>>(emptySet())

    // Einheiten der Fremdwaehrung je 1 EUR.
    private val fx = MutableStateFlow(mapOf("EUR" to 1.0))

    // Fuer die Umrechnung fremder Betraege.
    val fxKurse: StateFlow<Map<String, Double>> = fx.asStateFlow()

    // 0 = noch unbekannt.
    val usdJeEuro: StateFlow<Double> = fx.map { it["USD"] ?: 0.0 }.stateIn(scope, SharingStarted.Eagerly, 0.0)

    // Devisenkurse laden, falls noch keine oder nur alte da sind, und den Dollarkurs liefern.
    suspend fun dollarKurs(): Double? {
        runCatching { refreshFx() }
        return fx.value["USD"]?.takeIf { it > 0 }
    }

    private val candleCache = mutableMapOf<String, Pair<Long, Series>>()

    // In den Kerzenspeicher legen (unter candleLock); bei mehr als 300 Eintraegen fallen die aeltesten weg.
    private fun kerzenMerken(key: String, data: Series, zeit: Long = System.currentTimeMillis()) {
        candleCache[key] = zeit to data
        if (candleCache.size > 300) candleCache.entries.sortedBy { it.value.first }.take(100).map { it.key }.forEach { candleCache.remove(it) }
    }
    private val candleLock = Mutex()

    // Reihen der Rechner (Gesamtzeit, Indizes seit 1928) zusaetzlich als Datei: bei einem Netzfehler gilt der letzte Stand auch nach
    // einem Neustart ("veraltet erlaubt", engine/Zeitgrenzen). null = nur Arbeitsspeicher.
    private val reihenDatei = standOrdner?.let { TagesreihenDatei(File(it, "reihen")) }
    // [0912] Versionsstaende (frueherer Stand von Kurszielen, Prognosemarkt und Makrowerten), nur mit Ablage-Ordner
    val versionen: VersionsSpeicher = VersionsSpeicher(standOrdner?.let { File(it, "versionen.bin") }, scope)
    init { if (standOrdner != null) VersionsHalter.aktuell = versionen }

    // Reihe im Arbeitsspeicher, sonst (auchDatei) in der Datei. Innerhalb der Grenze frisch; veraltetErlaubt nimmt auch einen
    // abgelaufenen Stand (nach einem Netzfehler), solange er nicht ueber DATEI_MAX_ALTER_MS alt ist. Null ohne Stand.
    private suspend fun reiheGueltig(key: String, grenzeMs: Long, veraltetErlaubt: Boolean = false, auchDatei: Boolean = false): Series? {
        val jetzt = System.currentTimeMillis()
        candleLock.withLock { candleCache[key] }?.takeIf { (ts, d) -> d.candles.isNotEmpty() && app.tryfolio.engine.Zeitgrenzen.gilt(ts, grenzeMs, jetzt, veraltetErlaubt) }
            ?.let { return it.second }
        if (!auchDatei) return null
        val d = withContext(kotlinx.coroutines.Dispatchers.Default) { reihenDatei?.lesen(key) } ?: return null
        if (!app.tryfolio.engine.Zeitgrenzen.gilt(d.abgerufen, grenzeMs, jetzt, veraltetErlaubt)) return null
        val serie = Series(d.kerzen)
        candleLock.withLock { kerzenMerken(key, serie, d.abgerufen) }
        return serie
    }

    private suspend fun reiheMerken(key: String, data: Series, auchDatei: Boolean = false) {
        candleLock.withLock { kerzenMerken(key, data) }
        if (auchDatei) reihenDatei?.let { dat -> withContext(kotlinx.coroutines.Dispatchers.Default) { dat.schreiben(key, System.currentTimeMillis(), data.candles) } }
    }

    // Gespeicherter Stand auf dem Geraet: ueberbrueckt nur die Wartezeit nach dem Oeffnen, ersetzt nie den Abruf.
    private val kerzenStand = standOrdner?.let { o -> StandSpeicher((0 until 8).map { SichereStandDatei(File(o, "kerzen$it.txt")) }, 800_000, 40) }
    private val kurseStand = standOrdner?.let { o -> StandSpeicher(listOf(SichereStandDatei(File(o, "kurse.txt"))), 600_000, 400) }
    private val datenStand = standOrdner?.let { o -> StandSpeicher((0 until 2).map { SichereStandDatei(File(o, "daten$it.txt")) }, 1_500_000, 150) }
    // Tageswerte der 30-Tage-Volatilitaet je Symbol (eine Zeile je Symbol, hoechstens 400 Tage)
    private val ivStand = standOrdner?.let { o -> StandSpeicher((0 until 2).map { SichereStandDatei(File(o, "iv$it.txt")) }, 1_500_000, 150) }
    // Referenzkurse der EZB (EzbQuelle): ein Eintrag mit der Tabelle aller Waehrungen, bleibt auch ohne Netz beim Start da
    private val ezbStand = standOrdner?.let { o -> StandSpeicher(listOf(SichereStandDatei(File(o, "ezb.txt"))), 20_000, 2) }
    init {
        if (ezbStand != null) api.ezbEinrichten({ ezbStand.lesen("ezb") }, { text -> ezbStand.schreiben("ezb", text); standSichern() })
    }
    private val standJson = Json { ignoreUnknownKeys = true; allowSpecialFloatingPointValues = true }
    private var standJob: kotlinx.coroutines.Job? = null

    // Geaenderte Dateien einige Sekunden nach der letzten Aenderung im Hintergrund schreiben.
    private fun standSichern() {
        val alle = listOfNotNull(kerzenStand, kurseStand, datenStand, ivStand, ezbStand)
        if (alle.isEmpty()) return
        synchronized(this) {
            if (standJob?.isActive == true) return
            standJob = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                var runden = 0
                do {
                    delay(4_000)
                    alle.forEach { runCatching { it.sichern() } }
                } while (alle.any { it.offen() } && ++runden < 5)
            }
        }
    }

    // Summen des gespeicherten Stands (Zeichen, Eintraege) fuer Bericht und Tests
    fun standGroesse(): Pair<Int, Int> {
        val alle = listOfNotNull(kerzenStand, kurseStand, datenStand, ivStand)
        return alle.sumOf { it.zeichen() } to alle.sumOf { it.eintraege() }
    }

    // Sofort schreiben (Tests, Beenden)
    fun standJetztSichern() { listOfNotNull(kerzenStand, kurseStand, datenStand, ivStand, ezbStand).forEach { runCatching { it.sichern() } } }

    fun ivVerlauf(symbol: String): String? = ivStand?.lesen(symbol)?.wert
    fun ivMerken(symbol: String, text: String) { ivStand?.schreiben(symbol, text); standSichern() }

    // Gespeicherter Text mit Abrufzeit fuer Stammdaten, Nachrichten und aehnliches
    fun datenGespeichert(key: String): StandSpeicher.Eintrag? = datenStand?.lesen(key)
    fun datenMerken(key: String, text: String) { datenStand?.schreiben(key, text); standSichern() }

    companion object {
        // [0.86] Wartezeit (ms), bis der Heimatplatz nach einem Netzfehler erneut gefragt wird, und Versuche je Wert und Sitzung
        @Volatile internal var vorlaeufigMs = 25_000L
        const val HEIMAT_VERSUCHE = 3
    }

    private fun serienFrist(range: Range): Long = if (range == Range.D1) 60_000L else if (range.intraday) 5 * 60_000L else 15 * 60_000L

    // [30.11.] Tageschart ohne Splitter (Ticks.ohneSplitter), auch fuer den gespeicherten Stand
    private fun tagesBereinigt(range: Range, s: Series): Series {
        if (range != Range.D1) return s
        // [01.12.] danach ein erster Kurs weit neben dem folgenden Verlauf (Ticks.ohneStartAusreisser)
        // Einzelkurse, die mehr als 0,5 % gegen beide Nachbarn springen und sofort zurueckkehren, fallen im ganzen Verlauf weg
        val k = Ticks.despike(Ticks.ohneStartAusreisser(Ticks.ohneSplitter(s.candles)), Zweitnotiz.PLATZ_SPITZE, Zweitnotiz.PLATZ_SPITZE_ABSTAND)
        return if (k === s.candles) s else s.copy(candles = k)
    }

    private fun kerzenAusStand(key: String): Pair<Long, Series>? {
        val st = kerzenStand ?: return null
        val e = st.lesen(key) ?: return null
        val serie = SerieCodec.lesen(e.wert)?.takeIf { it.candles.isNotEmpty() }?.let { tagesBereinigt(if (key.endsWith("|D1")) Range.D1 else Range.W1, it) }
        if (serie == null) { st.entfernen(key); return null }
        return e.t to serie
    }

    // Kennung der Plaetze, aus denen die Antwort des Tagescharts jetzt entstuende (Heimatplatz und gemerkte Zweitnotiz); leer ausser im Tageschart.
    fun erwarteterPlatz(symbol: String, range: Range): String =
        if (range == Range.D1) app.tryfolio.engine.ChartStart.platz(dataSymbol(symbol), zweitnotiz(symbol)) else ""

    // Kursreihe aus dem Speicher ohne Abruf, auch ausserhalb der Frist (dann frisch = false); null ohne Eintrag.
    suspend fun serieGespeichert(symbol: String, range: Range): StandRegel.Gespeichert<Series>? {
        val key = "$symbol|${range.name}"
        val e = candleLock.withLock { candleCache[key] }?.takeIf { it.second.candles.isNotEmpty() } ?: kerzenAusStand(key) ?: return null
        val jetzt = System.currentTimeMillis()
        return StandRegel.Gespeichert(e.second, e.first, StandRegel.frisch(e.first, serienFrist(range), jetzt))
    }

    // Kurse aus dem Speicher des letzten Starts. Sie stehen nur hier und nie in quotes: Orders, Kaeufe, Alarme und
    // Bewertungen rechnen mit quotes, also nur mit Kursen dieser Sitzung. Ein Wert verschwindet hier, sobald sein
    // frischer Kurs da ist.
    data class AltKurs(val quote: Quote, val abgerufen: Long)

    private val gemerkteKurse = MutableStateFlow<Map<String, AltKurs>>(emptyMap())
    val altKurse: StateFlow<Map<String, AltKurs>> =
        kotlinx.coroutines.flow.combine(_quotes, gemerkteKurse) { frisch, alt -> if (alt.isEmpty()) alt else alt.filterKeys { it !in frisch } }
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    private var letzteKurseSicherung = 0L

    private fun kurseMerken(kurse: Map<String, Quote>, erzwingen: Boolean = false) {
        val st = kurseStand ?: return
        val jetzt = System.currentTimeMillis()
        // Hoechstens einmal je Minute, denn die Kurse kommen alle paar Sekunden; beim Verlassen der App immer
        if (!erzwingen && jetzt - letzteKurseSicherung < 60_000L) return
        letzteKurseSicherung = jetzt
        kurse.forEach { (k, q) ->
            if (q.price.isFinite() && q.price > 0) runCatching {
                st.schreiben(k, standJson.encodeToString(q), jetzt)
                // Die Gattung (ETF, Krypto ...) eines Werts ausserhalb des Katalogs bleibt mit dem Kurs gemerkt: ohne Netz steht ein ETF sonst als Aktie da
                if (Symbols.find(k) == null) Symbols.bekannteArt(k)?.let { art -> st.schreiben(app.tryfolio.engine.Runde12.artSchluessel(k), art.name, jetzt) }
            }
        }
        standSichern()
    }

    // Beim Verlassen der App: letzte Kurse und alles Ungeschriebene sofort ablegen, im Hintergrund (0.80)
    fun beimPause() {
        if (kurseStand == null) return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { kurseMerken(_quotes.value, erzwingen = true) }
            runCatching { Intradayspur.sichern() }
            standJetztSichern()
        }
    }

    // Depotkurve der Startseite je Zeitraum (0.80): schluessel gehoert zum Bestand, ein Kauf macht den Eintrag unbrauchbar.
    // Gelesen wird blockierend (Aufrufer: Hintergrundfaden), gemerkt im Hintergrund.
    fun depotKurveGespeichert(zeitraum: Range, schluessel: String): Series? {
        val st = kerzenStand ?: return null
        val e = st.lesen("depotkurve|${zeitraum.name}") ?: return null
        val serie = DepotKurveCodec.lesen(e.wert, schluessel)
        if (serie == null) st.entfernen("depotkurve|${zeitraum.name}")
        return serie
    }

    fun depotKurveMerken(zeitraum: Range, schluessel: String, serie: Series) {
        val st = kerzenStand ?: return
        if (serie.candles.size < 2) return
        st.schreiben("depotkurve|${zeitraum.name}", DepotKurveCodec.kodieren(serie, schluessel))
        standSichern()
    }

    init {
        val st = kurseStand
        if (st != null) scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // Gemerkte Gattungen zuerst: die Seite eines Werts liest sie beim Oeffnen, auch ohne Netz
            runCatching { st.alle().forEach { (k, e) -> app.tryfolio.engine.Runde12.artLesen(k, e.wert)?.let { (sym, art) -> Symbols.merkeArt(sym, art) } } }
            val geladen = runCatching {
                st.alle().mapNotNull { (k, e) ->
                    runCatching { k to AltKurs(standJson.decodeFromString<Quote>(e.wert), e.t) }.getOrNull()
                        ?.takeIf { it.second.quote.price > 0 }
                }.toMap()
            }.getOrDefault(emptyMap())
            gemerkteKurse.value = geladen
        }
    }

    // App-Symbol -> Datensymbol (z. B. SAP.DE -> SAP.F); Wert gleich Schluessel = keine Umleitung.
    private val alias = java.util.concurrent.ConcurrentHashMap<String, String>()

    // Wann die Frankfurter Notierung eines Xetra-Werts zuletzt geprueft wurde (ms).
    private val aliasZeit = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // Auslaendische Aktie -> deutsche Zweitnotiz (z. B. NOVO-B.CO -> NOV.F); leer = keine gefunden.
    private val zweit = java.util.concurrent.ConcurrentHashMap<String, ZweitEintrag>()
    private val zweitSuche = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val zweitJson = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class ZweitEintrag(val z: String, val t: Long)

    init {
        // Gemerkte Zuordnungen laden; gefundene gelten 30 Tage, erfolglose Suchen werden nach einem Tag wiederholt
        runCatching {
            val f = zweitDatei?.takeIf { it.exists() } ?: return@runCatching
            zweit.putAll(zweitJson.decodeFromString<Map<String, ZweitEintrag>>(f.readText()))
        }
        // Zweitnotizen sind am Kurs gepruefte Notierungen derselben Aktie, also auch fuer das Logo gleich
        zweit.forEach { (s, e) -> if (e.z.isNotEmpty()) Gleichwerte.verbinden(setOf(s, e.z), merken = false) }
    }

    // Notierungen derselben Aktie, die Yahoo ohne Verzoegerung liefert: hoechstens zwei aus Gleichwerte, nicht an
    // einem deutschen Platz. Nur fuer verzoegerte Werte und fuer Werte mit Zweitnotiz, die sonst stehen bleiben.
    private fun frischQuellen(symbol: String): List<String> {
        val fam = Gleichwerte.familien.value[symbol] ?: return emptyList()
        val daten = dataSymbol(symbol)
        return fam.filter { it != symbol && it != daten && !Zweitnotiz.verzoegert(it) }.sorted().take(2)
    }

    // Zuletzt genutzte frischere Notierung je Wert (Kuerzel und Rohkurs), fuer den Tageschart.
    private val frischGenutzt = java.util.concurrent.ConcurrentHashMap<String, Quote>()

    private fun frischAnwenden(key: String, q: Quote, roh: Map<String, Quote>): Quote {
        val andere = frischQuellen(key).mapNotNull { m -> roh[m]?.let { r -> ExchangeRates.toEur(r, fx.value)?.let { r to it } } }
        if (andere.isEmpty()) { frischGenutzt.remove(key); return q }
        val neu = Zweitnotiz.frischer(q, andere.map { it.second })
        val quelle = andere.firstOrNull { it.second.marketTime == neu.marketTime && neu !== q }?.first
        if (quelle != null) frischGenutzt[key] = quelle else frischGenutzt.remove(key)
        return neu
    }

    fun zweitnotiz(symbol: String): String? = zweit[symbol]?.z?.takeIf { it.isNotEmpty() }

    private fun zweitFaellig(symbol: String, now: Long): Boolean {
        if (!Zweitnotiz.braucht(symbol, Symbols.typeOf(symbol))) return false
        val e = zweit[symbol] ?: return true
        return now - e.t > Zweitnotiz.fristFuer(e.z)
    }

    // Fehlende Zweitnotizen im Hintergrund suchen; eur sind die Heimatkurse in EUR (zur Pruefung des Kurses).
    private fun zweitSuchen(symbols: List<String>, eur: Map<String, Quote>) {
        val now = System.currentTimeMillis()
        val offen = symbols.filter { zweitFaellig(it, now) && eur[it] != null && zweitSuche.add(it) }
        if (offen.isEmpty()) return
        scope.launch {
            var geaendert = false
            try {
                for (s in offen) {
                    val heimat = eur[s] ?: continue
                    val begriff = Zweitnotiz.suchbegriff(wertName(s, heimat.name) ?: s).ifBlank { s }
                    val treffer = runCatching { api.lookupAntwort(begriff) }.getOrNull()
                    // Ohne Antwort (kein Netz) nichts merken, beim naechsten Abruf erneut versuchen
                    if (treffer.isNullOrEmpty()) continue
                    val gefunden = Zweitnotiz.waehleNotierung(treffer, heimat.price).orEmpty()
                    zweit[s] = ZweitEintrag(Zweitnotiz.beibehalten(zweit[s]?.z.orEmpty(), gefunden), System.currentTimeMillis())
                    if (gefunden.isNotEmpty()) Gleichwerte.verbinden(setOf(s, gefunden), merken = false)
                    geaendert = true
                }
            } finally {
                zweitSuche.removeAll(offen.toSet())
                if (geaendert) runCatching { zweitDatei?.writeText(zweitJson.encodeToString(HashMap(zweit))) }
            }
        }
    }

    private val refreshLock = Mutex()
    private val fxLock = Mutex()
    // Weckruf fuer die Kursschleife und Zaehler der Netzrueckkehr (Seiten laden daraufhin Kurs und Chart neu)
    private val wecken = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val _netz = MutableStateFlow(0)
    val netzZaehler: StateFlow<Int> = _netz.asStateFlow()
    // Waehrungen, die ein Kurs der App gebraucht, aber nicht gefunden hat
    private val fxFehlt = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // Das Netz ist zurueck: Verbindungen und Fehlerpausen der Quellen erneuern, Wechselkurse neu holen (wenn welche fehlen), Kursschleife wecken
    private fun netzZurueck() {
        api.netzNeu()
        // Fehlte durch den Ausfall ein Kurs, darf der Abruf der Wechselkurse sofort wieder laufen
        lastFxVersuch = 0L
        _error.value = null
        _netz.update { it + 1 }
        wecken.trySend(Unit)
        // Ohne laufende Schleife (App im Hintergrund) holt dieser eine Abruf die Kurse
        if (pollJob?.isActive != true && tracked.value.isNotEmpty()) scope.launch(AbrufVorrangMarke) { runCatching { refresh() } }
    }

    private val netzHoerer: () -> Unit = { netzZurueck() }

    init {
        NetzRueckkehr.hoeren(netzHoerer) { _error.value != null || api.ohneVerbindung() }
    }
    private var pollingInterval = 15_000L
    private var pollJob: kotlinx.coroutines.Job? = null

    fun track(symbols: Collection<String>) {
        if (symbols.isEmpty()) return
        tracked.update { it + symbols.filter { symbol -> symbol.isNotBlank() && !Symbols.istAnleihe(symbol) } }
    }

    fun setTracked(symbols: Collection<String>) {
        tracked.value = symbols.filter { it.isNotBlank() && !Symbols.istAnleihe(it) }.toSet()
    }

    fun dataSymbol(symbol: String): String = alias[symbol] ?: symbol

    // Startet die Aktualisierungsschleife. Ausserhalb der Handelszeiten reicht ein langsamer Takt.
    @Synchronized
    fun startPolling(intervalMs: Long = 15_000L) {
        val safeInterval = intervalMs.coerceIn(5_000L, 300_000L)
        if (pollJob?.isActive == true && pollingInterval == safeInterval) return
        pollJob?.cancel()
        pollingInterval = safeInterval
        // [0.81] Mit Vorrang: die Kursschleife haengt nicht hinter Nebenabrufen einer geoeffneten Seite
        pollJob = scope.launch(AbrufVorrangMarke) {
            while (isActive) {
                try { refresh() } catch (e: CancellationException) { throw e } catch (_: Exception) { _error.value = "UNREACHABLE" }
                val open = _quotes.value.isEmpty() || _quotes.value.values.any { it.isOpen || it.isExtendedHours || it.marketState == "UNKNOWN" }
                // Eine Meldung "Netz zurueck" weckt die Schleife sofort; solange der letzte Abruf scheiterte, wartet sie nicht den langen Takt
                // Bei geschlossenen Boersen langsamer, aber nie so langsam, dass ein Kurs fuer den Handel (Runde12.HANDEL_MAX_ALTER_MS) veraltet
                val warten = if (open && _error.value != "UNREACHABLE") safeInterval else if (open) minOf(safeInterval, 10_000L) else minOf(safeInterval * 4, 120_000L)
                kotlinx.coroutines.withTimeoutOrNull(warten) { wecken.receive() }
            }
        }
    }

    @Synchronized
    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    suspend fun refresh() = refreshLock.withLock {
        val symbols = tracked.value.toList()
        if (symbols.isEmpty()) return@withLock
        _loading.value = true
        try {
            refreshFx()
            // Ungeprueften Xetra-Werten die Frankfurter Notierung zuordnen. Ohne Treffer nach einer halben Stunde
            // erneut, denn vor dem ersten Frankfurter Umsatz am Morgen faellt die Pruefung negativ aus.
            val now = System.currentTimeMillis()
            val unresolved = symbols.filter {
                it.endsWith(".DE") && (!alias.containsKey(it) || (alias[it] == it && now - (aliasZeit[it] ?: 0L) > 30 * 60_000L))
            }
            val zweitSymbole = symbols.mapNotNull { zweitnotiz(it) }
            val frischSymbole = symbols.flatMap { frischQuellen(it) }
            val request = (symbols.map { dataSymbol(it) } + symbols.filter { it.endsWith(".DE") && dataSymbol(it) != it } + unresolved.map { it.removeSuffix(".DE") + ".F" } + zweitSymbole + frischSymbole).distinct()
            val fetched = mutableMapOf<String, Quote>()
            // Yahoo mag keine ueberlangen Symbollisten
            request.chunked(40).forEach { chunk -> fetched += api.quotes(chunk) }
            for (s in unresolved) {
                val xetra = fetched[s] ?: continue
                val fra = fetched[s.removeSuffix(".DE") + ".F"]
                // Frankfurt gilt, wenn dort gehandelt wird: Umsatz heute oder ein Kurs der letzten fuenf Tage
                val aktiv = fra != null && (fra.volume > 0 || fra.marketTime > now - 5L * 86_400_000L)
                val neu = if (fra != null && aktiv && fra.price > 0 &&
                    abs(fra.price / xetra.price - 1.0) < 0.02 && fra.nativeCurrency == xetra.nativeCurrency) fra.symbol else s
                // [0.81] Die Rueckfallquellen bekommen das kanonische Symbol (.DE), nur Yahoo fragt den Alias
                alias[s]?.takeIf { it != s && it != neu }?.let { Symbolabbild.vergessen(it) }
                alias[s] = neu
                Symbolabbild.merken(neu, s)
                aliasZeit[s] = now
            }
            val bySymbol = symbols.mapNotNull { s -> (fetched[dataSymbol(s)] ?: fetched[s])?.let { s to Zweitnotiz.mitHauptplatz(it, if (dataSymbol(s) != s) fetched[s] else null).copy(symbol = s) } }.toMap()
            if (bySymbol.isEmpty()) {
                _error.value = "UNREACHABLE"
            } else {
                val heimat = bySymbol.mapNotNull { (key, quote) ->
                    ExchangeRates.toEur(quote, fx.value)?.let { key to it } ?: run { fxVermisst(quote); null }
                }.toMap()
                // Ausserhalb der Handelszeit des Heimatplatzes gilt der juengere Kurs der deutschen Zweitnotiz
                val converted = heimat.mapValues { (key, q) ->
                    val z = zweitnotiz(key)?.let { fetched[it] }?.let { ExchangeRates.toEur(it, fx.value) }
                    frischAnwenden(key, Zweitnotiz.waehle(q, z), fetched)
                }
                zweitSuchen(symbols, heimat)
                _error.value = when {
                    converted.size < bySymbol.size -> "FX_MISSING"
                    bySymbol.size < symbols.size -> "PARTIAL"
                    else -> null
                }
                _quotes.update { alt -> alt + converted.mapValues { (k, n) -> NasdaqNacht.anwenden(k, mitStrom(alt[k], n)) } }
                kurseMerken(converted)
                nachtLaden(converted)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _error.value = "UNREACHABLE"
        } finally {
            _loading.value = false
        }
    }

    // Einzelnen Wert sofort nachladen, etwa fuer die Detailseite.
    // [0.81] Ein Abruf je Wert: Wer refreshOne fuer denselben Wert aufruft, solange einer laeuft (Seite, Chart, Order), teilt dessen Ergebnis.
    private val einzelAbrufe = GeteilteAbrufe<String, Quote?>(scope)

    // maxAlterMs: Liegt der letzte Kurs des Werts (Abruf oder Kursschleife) weniger lang zurueck, kommt er ohne neuen Abruf zurueck.
    // 0 = immer abrufen (Orders, Kursdatei). Die Seite eines Werts fragt mit wenigen Sekunden, damit Wiederoeffnen nichts doppelt holt.
    suspend fun refreshOne(symbol: String, maxAlterMs: Long = 0L): Quote? {
        // Anleihen der App haben keine Boersennotierung, ihr Kurs kommt aus den Zinskurven
        if (Symbols.istAnleihe(symbol)) return _quotes.value[symbol]
        if (maxAlterMs > 0) {
            _quotes.value[symbol]?.takeIf { System.currentTimeMillis() - it.updatedAt in 0 until maxAlterMs }?.let { return it }
        }
        return einzelAbrufe.holen(symbol) { einzelAbrufen(symbol) }
    }

    private suspend fun einzelAbrufen(symbol: String): Quote? {
        fxBereit()
        val z = zweitnotiz(symbol)
        val res = api.quotes((listOfNotNull(dataSymbol(symbol), z, symbol.takeIf { dataSymbol(symbol) != it && it.endsWith(".DE") }) + frischQuellen(symbol)).distinct())
        val q = res[dataSymbol(symbol)]?.let { Zweitnotiz.mitHauptplatz(it, if (dataSymbol(symbol) != symbol) res[symbol] else null) }?.copy(symbol = symbol) ?: return _quotes.value[symbol]
        val heimat = ExchangeRates.toEur(q, fx.value)
        if (heimat == null) {
            fxVermisst(q)
            _error.value = "FX_MISSING"
            return null
        }
        val eur = frischAnwenden(symbol, Zweitnotiz.waehle(heimat, z?.let { res[it] }?.let { ExchangeRates.toEur(it, fx.value) }), res)
        _quotes.update { alt -> alt + (symbol to NasdaqNacht.anwenden(symbol, mitStrom(alt[symbol], eur))) }
        kurseMerken(mapOf(symbol to eur))
        nachtLaden(mapOf(symbol to eur))
        zweitSuchen(listOf(symbol), mapOf(symbol to heimat))
        return eur
    }

    // [0.81] Wechselkurse fuer die Seite eines Werts: Sind Kurse da (auch aeltere), wartet der Kurs nicht auf einen laufenden oder
    // faelligen Abruf (21 Paare plus weitere Quellen, stuendlich); der laeuft im Hintergrund, die Kursschleife holt ihn ohnehin.
    // Nur ohne jeden Kurs (erster Start) wird gewartet.
    private suspend fun fxBereit() {
        // Eine Tabelle ohne Dollar gilt nicht als da (Gold, Devisenpaare und US-Werte rechnen damit)
        if (fx.value.size > 1 && "USD" in fx.value) {
            if (System.currentTimeMillis() - lastFx >= 3_600_000L) scope.launch { runCatching { refreshFx() } }
            return
        }
        refreshFx()
    }

    private fun fxBrauchtNeu(): Boolean =
        app.tryfolio.engine.Runde11.fxNeuHolen(fx.value, fxFehlt.toSet(), lastFx, lastFxVersuch, System.currentTimeMillis())

    private suspend fun refreshFx() {
        // Ohne die Sperre zurueck, wenn die Kurse frisch sind: ein laufender Abruf haelt niemanden auf
        if (!fxBrauchtNeu()) return
        // Mit Vorrang: Kurs und Chart jeder Seite warten auf diese Kurse
        withContext(AbrufVorrangMarke) { fxHolen() }
    }

    private suspend fun fxHolen() = fxLock.withLock {
        if (!fxBrauchtNeu()) return@withLock
        lastFxVersuch = System.currentTimeMillis()
        val pairs = listOf(
            "EURUSD=X", "EURGBP=X", "EURCHF=X", "EURJPY=X", "EURDKK=X", "EURSEK=X", "EURNOK=X", "EURCAD=X", "EURAUD=X", "EURHKD=X",
            // fuer die Werte der Entdecken-Seiten aus Asien, Osteuropa und Lateinamerika
            "EURKRW=X", "EURTWD=X", "EURINR=X", "EURSGD=X", "EURCNY=X", "EURPLN=X", "EURCZK=X", "EURHUF=X", "EURBRL=X", "EURMXN=X", "EURZAR=X", "EURILS=X", "EURNZD=X",
        )
        val res = api.quotes(pairs)
        // Rubel und andere Waehrungen der weiteren Kursquellen (Fixing der Zentralbank, frei und ohne Anmeldung)
        val extra = runCatching { api.externeWechselkurse() }.getOrDefault(emptyMap())
        if (res.isEmpty() && extra.isEmpty()) return@withLock
        val map = fx.value.toMutableMap()
        extra.forEach { (cur, v) -> if (v.isFinite() && v > 0) map[cur] = v }
        res.values.forEach { q ->
            val cur = q.symbol.removePrefix("EUR").removeSuffix("=X")
            if (cur.isNotEmpty() && q.price.isFinite() && q.price > 0) map[cur] = q.price
        }
        fx.value = map
        fxFehlt.removeAll { it in map }
        // Nur eine Tabelle mit Dollar zaehlt als Erfolg; sonst versucht der naechste Abruf es nach einer Minute wieder
        if (app.tryfolio.engine.Runde11.fxVollstaendig(map)) lastFx = System.currentTimeMillis()
    }

    @Volatile private var lastFxVersuch = 0L

    // Ein Kurs liess sich mangels Wechselkurs nicht umrechnen: die Waehrung merken, damit der Abruf der Wechselkurse wiederholt wird
    private fun fxVermisst(q: Quote) {
        ExchangeRates.basisWaehrung(q.nativeCurrency)?.let { fxFehlt.add(it) }
    }
    @Volatile private var lastFx = 0L

    private fun convert(raw: Series, rate: Double): Series =
        if (rate == 1.0) raw else raw.copy(candles = raw.candles.map {
            Candle(it.t, it.open / rate, it.high / rate, it.low / rate, it.close / rate, it.volume)
        })

    // Kurshistorie mit kurzem Cache, damit das Umschalten der Zeitraeume fluessig bleibt.
    // [0.83] vorab: beim Tageschart die Reihe des Heimatplatzes, sobald sie da ist (ohne auf Zweitnotiz und Schwesterplaetze zu warten);
    // nur ein Tag, nach dem kein neuerer begonnen haben kann (ChartTag), nie der Vortag als Stand von heute.
    suspend fun series(symbol: String, range: Range, vorab: ((Series) -> Unit)? = null): Series {
        if (Symbols.istAnleihe(symbol)) return Series(emptyList())
        // Eigene Intraday-Reihe aus einem Import hat Vorrang (nur 1T, 1W, 1M), in Euro zum heutigen Kurs wie die Reihen der Quellen
        if (range.intraday) app.tryfolio.engine.ImportIntraday.serie(symbol, range)?.let { (own, waehrung) ->
            fxBereit()
            return convert(own, ExchangeRates.rate(waehrung, fx.value) ?: 1.0)
        }
        val key = "$symbol|${range.name}"
        val ttl = serienFrist(range)
        // Im Arbeitsspeicher, sonst im gespeicherten Stand; beides gilt nur innerhalb der Frist
        val cached = candleLock.withLock {
            (candleCache[key] ?: kerzenAusStand(key)?.also { candleCache[key] = it })?.takeIf { (ts, data) ->
                System.currentTimeMillis() - ts < ttl && data.candles.isNotEmpty()
            }?.second
        }
        if (cached != null) return cached
        // [0.81] Ein Abruf je Reihe: Schwankung und historische Schwankung holen dieselbe Jahresreihe zugleich
        return serienAbrufe.holen(key) { serieAbrufen(symbol, range, key, vorab) }
    }

    private val serienAbrufe = GeteilteAbrufe<String, Series>(scope)

    // [0.86] Netzfehler beim Heimatplatz im Tageschart: der Verlauf kommt aus den Nebenplaetzen und ist duenn. Nach vorlaeufigMs fragt die App den
    // Heimatplatz noch einmal, hoechstens HEIMAT_VERSUCHE Mal je Wert und Sitzung (kein Wiederholen bei HTTP-Fehlern wie 403 und 429, die kein
    // Netzfehler sind). Gelingt es, meldet serieNeu den Wert, die Seite tauscht nur die Linie (gleiche Achse).
    private val heimatVersuche = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val vorlaeufigeReihen: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val _serieNeu = MutableStateFlow(0 to "")
    val serieNeu: StateFlow<Pair<Int, String>> = _serieNeu.asStateFlow()

    private fun heimatNachholen(symbol: String, range: Range) {
        val n = heimatVersuche.merge(symbol, 1, Int::plus) ?: 1
        if (n > HEIMAT_VERSUCHE) return
        scope.launch {
            delay(vorlaeufigMs + 500L)
            val neu = runCatching { series(symbol, range) }.getOrNull() ?: return@launch
            // Der Abruf war diesmal vollstaendig (nicht wieder vorlaeufig): die Seite tauscht die Linie
            if (neu.candles.isNotEmpty() && "$symbol|${range.name}" !in vorlaeufigeReihen) _serieNeu.update { it.first + 1 to symbol }
        }
    }

    // [0.81] Kurs, Hauptreihe, Zweitnotiz mit Schwestern und Frischquelle laufen gleichzeitig statt nacheinander (bisher bis zu vier Runden
    // im Tageschart; ohne gemerkten Kurs wartete der Chart zudem erst auf den ganzen Kursabruf). Gemischt wird danach wie zuvor, einmal.
    private suspend fun serieAbrufen(symbol: String, range: Range, key: String, vorab: ((Series) -> Unit)? = null): Series = kotlinx.coroutines.coroutineScope {
        val abrufStart = System.currentTimeMillis()
        val kursA = async { _quotes.value[symbol] ?: refreshOne(symbol) }
        // [0.86] Ein Xetra-Wert mit Frankfurter Alias (.F): Yahoo fuehrt Frankfurt im Tageschart mit einem Dutzend Kurse (Siemens 21, SAP 27 gegen 226 an Xetra),
        // eine Linie aus wenigen Punkten mit langen Geraden. Der Tageschart nimmt Xetra als Heimatplatz und Frankfurt als Zweitnotiz fuer die Zeit davor und danach.
        val aliasPlatz = if (range == Range.D1 && symbol.endsWith(".DE")) dataSymbol(symbol).takeIf { it != symbol && it.endsWith(".F") } else null
        val heimatSymbol = if (aliasPlatz != null) symbol else dataSymbol(symbol)
        // Alle anderen Zeitraeume: Xetra ist der Hauptplatz, Frankfurt nur als Rueckfall, wenn Xetra leer bleibt (kein zweiter Abruf bei Erfolg)
        val aliasRueckfall = range != Range.D1 && symbol.endsWith(".DE") && dataSymbol(symbol).let { it != symbol && it.endsWith(".F") }
        val rohA = async {
            if (!aliasRueckfall) api.candles(heimatSymbol, range.yahooRange, range.yahooInterval)
            else api.candles(symbol, range.yahooRange, range.yahooInterval).let { x ->
                if (x.candles.isNotEmpty()) x else api.candles(dataSymbol(symbol), range.yahooRange, range.yahooInterval)
            }
        }
        val z = if (range == Range.D1) zweitnotiz(symbol) else null
        val zweitSymbol = z ?: aliasPlatz
        val zweitA = zweitSymbol?.let { zz ->
            async {
                val roh = api.candles(zz, range.yahooRange, range.yahooInterval)
                // Luecken mit echten Kursen fuellen: dieselbe Aktie an den anderen deutschen Handelsplaetzen (0.77)
                val weitere = kotlinx.coroutines.coroutineScope {
                    Zweitnotiz.schwestern(zz).filter { it != symbol }.map { s -> async { runCatching { api.candles(s, range.yahooRange, range.yahooInterval).candles }.getOrNull() } }.awaitAll()
                }.filterNotNull()
                roh to weitere
            }
        }
        // Verzoegerte Notierung: bekannt, wenn der Kurs schon da war; sonst erst nach dem Kursabruf
        val f0 = if (range == Range.D1) frischGenutzt[symbol] else null
        val frischA = f0?.let { ff -> async { runCatching { api.candles(ff.symbol, range.yahooRange, range.yahooInterval) } } }
        fun abbrechen() { rohA.cancel(); zweitA?.cancel(); frischA?.cancel() }
        val quote = try { kursA.await() } catch (e: Exception) { abbrechen(); throw e }
        if (quote == null) { abbrechen(); return@coroutineScope Series(emptyList()) }
        fxBereit()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value)
        if (rate == null) { abbrechen(); return@coroutineScope Series(emptyList()) }
        val raw = rohA.await()
        // [0.86] Heimatplatz im Tageschart wegen eines Netzfehlers ohne Antwort: der Verlauf aus den Nebenplaetzen gilt nur vorlaeufig
        val heimatNetzfehler = range == Range.D1 && raw.candles.isEmpty() && api.netzFehlerBei(heimatSymbol, abrufStart)
        val valid = raw.candles.filter { it.close.isFinite() && it.close > 0 }
        // Einzelne Fehlkurse, vor allem nachboerslich, ergeben sonst senkrechte Zacken in Kurs- und Depotkurve.
        val heimat = convert(raw.copy(candles = if (range.intraday) Ticks.despike(valid) else valid), rate)
        // Vorab nur, solange der Heimatplatz regulaer handelt und fuehrt (ChartStart.vorabZeigen): sonst fuehrt oft die deutsche Notierung mit
        // anderem Niveau, anderer Dichte und anderer Zeitachse, und die Vorab-Reihe spraenge beim Eintreffen der endgueltigen.
        if (vorab != null && range == Range.D1 && (zweitA != null || frischA != null) && heimat.candles.isNotEmpty() &&
            app.tryfolio.engine.ChartStart.heimatHandelt(quote.marketState, quote.secondaryExchange) &&
            !app.tryfolio.engine.ChartTag.neuerTagMoeglich(heimat, System.currentTimeMillis(), MarketHours.zone)) runCatching { vorab(tagesBereinigt(range, heimat)) }
        // Tageschart: die deutsche Zweitnotiz ergaenzt die Zeit vor der Eroeffnung und nach dem Schluss des Heimatplatzes
        val gemischt = if (zweitA == null) heimat else {
            val (roh, weitere) = zweitA.await()
            val zweitKerzen = Ticks.despike(Ticks.despike(Zweitnotiz.vereine(roh.candles, weitere)), Zweitnotiz.PLATZ_SPITZE, Zweitnotiz.PLATZ_SPITZE_ABSTAND)
            Zweitnotiz.mische(heimat, roh.copy(candles = zweitKerzen), MarketHours.zone)
        }
        val f = if (range == Range.D1) frischGenutzt[symbol] else null
        val data = if (f == null) gemischt else runCatching {
            val fr = ExchangeRates.rate(f.nativeCurrency, fx.value) ?: return@runCatching gemischt
            val roh = (if (frischA != null && f0?.symbol == f.symbol) frischA.await().getOrThrow() else api.candles(f.symbol, range.yahooRange, range.yahooInterval))
            val kerzen = Ticks.despike(roh.candles.filter { it.close.isFinite() && it.close > 0 })
            Zweitnotiz.mische(gemischt, convert(roh.copy(candles = kerzen), fr), MarketHours.zone)
        }.getOrDefault(gemischt)
        if (frischA != null && f == null) frischA.cancel()
        // Der Tageschart merkt, aus welchen Plaetzen er entstand: gespeichert zeigt ihn die Seite nur, wenn die erwartete Antwort dieselben hat
        val bereinigt = tagesBereinigt(range, data)
        val ergebnis = if (range == Range.D1) bereinigt.copy(platz = app.tryfolio.engine.ChartStart.platz(dataSymbol(symbol), z)) else bereinigt
        if (heimatNetzfehler && ergebnis.candles.isNotEmpty()) {
            // Vorlaeufig: nur kurz im Arbeitsspeicher (laeuft nach vorlaeufigMs ab), nie als gespeicherter Stand; der Hauptplatz wird nachgeholt
            candleLock.withLock { kerzenMerken(key, ergebnis, System.currentTimeMillis() - (serienFrist(range) - vorlaeufigMs)) }
            vorlaeufigeReihen += key
            heimatNachholen(symbol, range)
            return@coroutineScope ergebnis
        }
        vorlaeufigeReihen -= key
        candleLock.withLock { kerzenMerken(key, ergebnis) }
        if (ergebnis.candles.isNotEmpty()) kerzenStand?.let { runCatching { it.schreiben(key, SerieCodec.kodieren(ergebnis)) }; standSichern() }
        ergebnis
    }

    suspend fun candles(symbol: String, range: Range): List<Candle> = series(symbol, range).candles

    // [0.78] 5-Minuten-Kerzen der Hauptsitzung ueber rund 60 Tage in Handelswaehrung, fuer den Intraday-Rueckblick.
    // Ein Abruf je Wert und Kalendertag, danach aus dem Zwischenspeicher.
    suspend fun intraday5m(symbol: String): List<Candle> {
        val key = "$symbol|INTRA5"
        val heute = MarketHours.dayStart(System.currentTimeMillis())
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> MarketHours.dayStart(ts) == heute && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val raw = api.candles(dataSymbol(symbol), "60d", "5m", prePost = false)
        val data = Series(raw.candles.filter { it.close.isFinite() && it.close > 0 })
        if (data.candles.isNotEmpty()) candleLock.withLock { kerzenMerken(key, data) }
        return data.candles
    }

    // Kurshistorie fuer einen frei gewaehlten Zeitraum, von bis bis in Millisekunden, in EUR.
    suspend fun zeitraum(symbol: String, von: Long, bis: Long): Series {
        val key = "$symbol|Z|$von|$bis"
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> app.tryfolio.engine.Zeitgrenzen.frisch(ts, app.tryfolio.engine.Zeitgrenzen.ZEITRAUM_MS, System.currentTimeMillis()) && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return Series(emptyList())
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return Series(emptyList())
        val jetzt = System.currentTimeMillis()
        val imFenster: (Candle) -> Boolean = { it.t in von..bis && it.close.isFinite() && it.close > 0 }
        val intervall = Zeitraum.intervall(von, bis, jetzt)
        val gueltig = api.candlesBetween(dataSymbol(symbol), von / 1000, bis / 1000, intervall).candles.filter(imFenster)
        val data = convert(Series(if (Zeitraum.intraday(intervall)) Ticks.despike(gueltig) else gueltig), rate)
        candleLock.withLock { kerzenMerken(key, data) }
        return data
    }

    // Kerzen in EUR zum heutigen Wechselkurs von von bis bis (ms) mit festem Abstand, ein Abruf ohne Zwischenspeicher:
    // fuer Orders und Sparplaene, die nach einer Pause der App nachgeholt werden. Leer, wenn nichts kommt.
    suspend fun kerzenZwischen(symbol: String, von: Long, bis: Long, intervall: String): List<Candle> {
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        val gueltig = api.candlesBetween(dataSymbol(symbol), von / 1000, bis / 1000 + 1, intervall).candles
            .filter { it.t in von..bis && it.close.isFinite() && it.close > 0 }
        return convert(Series(if (Zeitraum.intraday(intervall)) Ticks.despike(gueltig) else gueltig), rate).candles
    }

    private val fxVerlaufLock = Mutex()
    private val fxVerlaufFehler = HashMap<String, Long>()

    // Tagesschlusskurse des Paars EUR<waehrung>=X (Einheiten je Euro) der letzten zehn Jahre, sechs Stunden
    // zwischengespeichert, je Waehrung nur ein Abruf. Leer, wenn Yahoo nichts liefert; ein Fehlschlag wird zehn Minuten
    // lang nicht wiederholt.
    suspend fun wechselkursVerlauf(waehrung: String): List<Candle> = fxVerlaufLock.withLock {
        val key = "EUR$waehrung=X|FXH"
        val jetzt = System.currentTimeMillis()
        candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> app.tryfolio.engine.Zeitgrenzen.frisch(ts, app.tryfolio.engine.Zeitgrenzen.TAGESKERZEN_MS, jetzt) && data.candles.isNotEmpty() }?.second?.candles
        }?.let { return@withLock it }
        // Nach einem Fehlschlag oder ohne Antwort gilt der letzte Stand, auch abgelaufen (veraltet erlaubt)
        suspend fun alt() = candleLock.withLock { candleCache[key]?.second?.candles.orEmpty() }
        if (jetzt - (fxVerlaufFehler[waehrung] ?: 0L) < app.tryfolio.engine.Zeitgrenzen.FEHLER_PAUSE_MS) return@withLock alt()
        val roh = runCatching { api.candles("EUR$waehrung=X", "10y", "1d", prePost = false) }.getOrNull()
        val data = roh?.copy(candles = roh.candles.filter { it.close.isFinite() && it.close > 0 })
        if (data == null || data.candles.size < 2) { fxVerlaufFehler[waehrung] = jetzt; return@withLock alt() }
        candleLock.withLock { kerzenMerken(key, data) }
        data.candles
    }

    // Kerzen eines Werts, die in Euro zum heutigen Kurs vorliegen (series, daily), auf den Wechselkurs des jeweiligen
    // Tages bringen, wie ihn auch die Buchungen tragen (Kauf in Euro zum damaligen Kurs). Fuer Verlauf und Zerlegung des
    // Depots. Euro-Werte, der Tageschart und fehlende Wechselkurs-Historie bleiben unveraendert.
    suspend fun mitDamaligemKurs(symbol: String, kerzen: List<Candle>): List<Candle> {
        if (kerzen.isEmpty()) return kerzen
        val waehrung = ExchangeRates.basisWaehrung(_quotes.value[symbol]?.nativeCurrency.orEmpty()) ?: return kerzen
        val heute = fx.value[waehrung] ?: return kerzen
        val verlauf = wechselkursVerlauf(waehrung)
        return ExchangeRates.mitTageskurs(kerzen, heute, verlauf)
    }

    suspend fun mitDamaligemKurs(symbol: String, serie: Series, range: Range): Series =
        if (range == Range.D1) serie else serie.copy(candles = mitDamaligemKurs(symbol, serie.candles))

    // Tagesschlusskurse ueber bis zu zehn Jahre in EUR, fuer den Kaufkurs beim Import. Lange zwischengespeichert,
    // weil sich die Vergangenheit nicht aendert.
    suspend fun daily(symbol: String): List<Candle> {
        val key = "$symbol|DAILY"
        reiheGueltig(key, app.tryfolio.engine.Zeitgrenzen.TAGESKERZEN_MS)?.let { return it.candles }
        // Ohne Antwort gilt der letzte Stand, auch abgelaufen
        suspend fun alt() = reiheGueltig(key, app.tryfolio.engine.Zeitgrenzen.TAGESKERZEN_MS, veraltetErlaubt = true)?.candles.orEmpty()
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return alt()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return alt()
        val raw = api.candles(symbol, "10y", "1d", prePost = false)
        val data = convert(raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 }), rate)
        if (data.candles.isEmpty() || data.nurLokal) return alt().ifEmpty { data.candles }
        reiheMerken(key, data)
        return data.candles
    }

    // Alle Tagesschlusskurse seit Beginn der Notierung in Handelswaehrung (bei Apple seit 1980), fuer die langfristige
    // Trefferbilanz der Indikatoren. Yahoo liefert mit range=max nur Monatskerzen, deshalb ueber period1=0. Einen Tag
    // zwischengespeichert, weil sich die Vergangenheit nicht aendert.
    suspend fun gesamtHistorie(symbol: String): List<Candle> {
        val key = "$symbol|GESAMT"
        reiheGueltig(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, auchDatei = true)?.let { return it.candles }
        // Auch nach einem Fehler gilt die aeltere gespeicherte Reihe, nicht nur nach einer leeren Antwort
        val raw = ohneAbbruch { api.candlesBetween(symbol, 0L, System.currentTimeMillis() / 1000) }.getOrElse { Series(emptyList()) }
        val data = raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 })
        // Nur die Aufzeichnung auf dem Geraet (keine Quelle antwortete): die gespeicherte lange Reihe bleibt, gemerkt wird nichts
        if (data.candles.isEmpty() || data.nurLokal) return reiheGueltig(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, veraltetErlaubt = true, auchDatei = true)?.candles?.takeIf { it.isNotEmpty() } ?: data.candles
        reiheMerken(key, data, auchDatei = true)
        return data.candles
    }

    // Tagesschlusskurse eines Index ab Ende 1927 in Handelswaehrung (S&P 500 seit 1928), fuer Rueckblicke ueber das ganze 20.
    // Jahrhundert: gesamtHistorie beginnt mit period1=0 erst 1970. Einen Tag zwischengespeichert; leer ohne Antwort.
    suspend fun langeIndexHistorie(symbol: String): List<Candle> {
        val key = "$symbol|LANG"
        reiheGueltig(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, auchDatei = true)?.let { return it.candles }
        // Auch nach einem Fehler gilt die aeltere gespeicherte Reihe, nicht nur nach einer leeren Antwort
        val raw = ohneAbbruch { api.candlesBetween(symbol, INDEX_AB_SEK, System.currentTimeMillis() / 1000) }.getOrElse { Series(emptyList()) }
        val data = raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 })
        // Nur die Aufzeichnung auf dem Geraet (keine Quelle antwortete): die gespeicherte lange Reihe bleibt, gemerkt wird nichts
        if (data.candles.isEmpty() || data.nurLokal) return reiheGueltig(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, veraltetErlaubt = true, auchDatei = true)?.candles?.takeIf { it.isNotEmpty() } ?: data.candles
        reiheMerken(key, data, auchDatei = true)
        return data.candles
    }

    // Wie gesamtHistorie, aber in Euro zum heutigen Kurs (wie daily). Einen Tag zwischengespeichert, leer ohne Kurs
    // oder Wechselkurs.
    suspend fun gesamtHistorieEuro(symbol: String): List<Candle> {
        val key = "$symbol|GESAMTEUR"
        reiheGueltig(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS)?.let { return it.candles }
        suspend fun alt() = reiheGueltig(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, veraltetErlaubt = true)?.candles.orEmpty()
        val roh = gesamtHistorie(symbol)
        if (roh.isEmpty()) return alt()
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return alt()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return alt()
        val data = convert(Series(roh), rate)
        reiheMerken(key, data)
        return data.candles
    }

    // Alle Dividenden seit Beginn der Notierung in Euro je Stueck (zum heutigen Wechselkurs), passend zu gesamtHistorieEuro.
    suspend fun gesamtDividenden(symbol: String): List<MarketApi.DividendEvent> {
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        return api.dividendsGesamt(symbol, System.currentTimeMillis() / 1000).map { if (rate == 1.0) it else it.copy(amount = it.amount / rate) }
    }

    // Wie gesamtDividenden, aber in Handelswaehrung ohne Umrechnung, passend zu gesamtHistorie (Rueckblick Top 20).
    suspend fun gesamtDividendenNativ(symbol: String, interval: String = "1d"): List<MarketApi.DividendEvent> =
        api.dividendsGesamt(symbol, System.currentTimeMillis() / 1000, interval)

    // Gesamtrendite eines Werts in Handelswaehrung seit Beginn der Notierung (Hebel-Simulator): die Kurse der ganzen Historie mit am
    // Ex-Tag wiederangelegten Dividenden (HebelSimulator.gesamtrendite). Fehlt die ganze Historie, gilt die Tagesreihe der letzten
    // zehn Jahre ohne Dividenden (ihre Kurse sind Handelswaehrung mal ein fester Faktor, die Renditen also die der Handelswaehrung).
    // mitDividenden false fuer Indizes, deren Reihe schon die Gesamtrendite ist. Zwoelf Stunden zwischengespeichert.
    suspend fun hebelKurse(symbol: String, mitDividenden: Boolean = true): List<Candle> {
        var voll = false
        return gesamtrenditeReihe(
            "$symbol|HEBEL" + if (mitDividenden) "" else "I", app.tryfolio.engine.Zeitgrenzen.GESAMTRENDITE_MS, symbol,
            { gesamtHistorie(symbol).also { voll = it.isNotEmpty() }.ifEmpty { daily(symbol) } },
            if (mitDividenden) ({ if (voll) gesamtDividendenNativ(symbol) else emptyList() }) else null,
        ).let { if (it.size >= 2) it else emptyList() }
    }

    // Gemeinsamer Zwischenspeicher der Gesamtrendite-Reihen (Kurs mit am Ex-Tag wiederangelegten Dividenden, engine/Gesamtrendite).
    // kerzen und dividenden muessen in derselben Waehrung und demselben Umrechnungskurs vorliegen. Es ist ein Index ab dem ersten Kurs,
    // kein Kurs: Wo ein Preis, Hoch oder Tief gebraucht wird, bleibt die Kursreihe. Ohne Dividenden-Quelle (null), fuer Werte, die
    // keine zahlen koennen (Krypto, Devisen, Indizes, Rohstoffe), und bei einem Fehler des Abrufs gilt die Kursreihe, ein Abbruch
    // laeuft durch. Eine Antwort ohne Dividenden und ein Fehler werden nur 30 Minuten gemerkt, damit ein Netzfehler nicht
    // stundenlang als „keine Dividenden“ gilt.
    private suspend fun gesamtrenditeReihe(
        key: String, haltbar: Long, symbol: String,
        kerzen: suspend () -> List<Candle>, dividenden: (suspend () -> List<MarketApi.DividendEvent>)?,
    ): List<Candle> {
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> System.currentTimeMillis() - ts < haltbar && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val roh = kerzen()
        if (roh.size < 2 || dividenden == null || !app.tryfolio.engine.Gesamtrendite.traegtDividenden(Symbols.typeOf(symbol))) {
            return app.tryfolio.engine.Gesamtrendite.reihe(roh, emptyList())
        }
        if (System.currentTimeMillis() - (ohneDividenden[key] ?: 0L) < 30 * 60_000L) return app.tryfolio.engine.Gesamtrendite.reihe(roh, emptyList())
        val divs = try { dividenden() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
            ohneDividenden[key] = System.currentTimeMillis()
            return app.tryfolio.engine.Gesamtrendite.reihe(roh, emptyList())
        }
        if (divs.isEmpty()) {
            ohneDividenden[key] = System.currentTimeMillis()
            return app.tryfolio.engine.Gesamtrendite.reihe(roh, emptyList())
        }
        val data = Series(app.tryfolio.engine.Gesamtrendite.reihe(roh, divs.map { it.exDate to it.amount }))
        if (data.candles.size >= 2) candleLock.withLock { kerzenMerken(key, data) }
        return data.candles
    }

    private val ohneDividenden = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // Tagesschlusskurse bis zu zehn Jahre in EUR (wie daily) mit wiederangelegten Dividenden (dividendHistory, EUR zum selben Kurs):
    // fuer jede Rendite, Schwankung und jeden Rueckgang eines Werts ueber die Zeit. Sechs Stunden zwischengespeichert.
    suspend fun dailyGesamt(symbol: String): List<Candle> =
        gesamtrenditeReihe("$symbol|DAILYTR", 6 * 3_600_000L, symbol, { daily(symbol) }, { dividendHistory(symbol) })

    // Wie earlyDaily (1999 bis mindestens Ende 2016, EUR) mit wiederangelegten Dividenden (gesamtDividenden, EUR): fuer die frueheren Krisen.
    suspend fun earlyGesamt(symbol: String): List<Candle> =
        gesamtrenditeReihe("$symbol|EARLYTR", 12 * 3_600_000L, symbol, { earlyDaily(symbol) }, { gesamtDividenden(symbol) })

    // Wie taeglichNativ (sechs Jahre, Handelswaehrung) mit wiederangelegten Dividenden (in Handelswaehrung).
    suspend fun nativGesamt(symbol: String): List<Candle> =
        gesamtrenditeReihe("$symbol|NATIVTR", 6 * 3_600_000L, symbol, { taeglichNativ(symbol) }, { gesamtDividendenNativ(symbol) })

    // Handelswaehrung eines Werts (Kuerzel wie USD, EUR, GBp) aus seinem Kurs, null ohne Kurs.
    suspend fun handelswaehrung(symbol: String): String? = (_quotes.value[symbol] ?: refreshOne(symbol))?.nativeCurrency?.takeIf { it.isNotBlank() }

    // Verteilung und Verlauf der Analystenurteile (5.92), ohne Zwischenspeicher.
    suspend fun analysten(symbol: String): MarketApi.Analystenverlauf? = api.analysten(dataSymbol(symbol))

    // Groesste institutionelle Halter einer Aktie (5.93), ohne Zwischenspeicher.
    suspend fun halter(symbol: String): Halter.Daten? = api.halter(dataSymbol(symbol))

    // Tagesschlusskurse fuer bis zu 20 Werte in einer Abfrage, ohne Zwischenspeicher.
    suspend fun schlusskurse(symbols: List<String>, range: String, interval: String = "1d"): Map<String, List<Candle>> = api.schlusskurse(symbols, range, interval)

    suspend fun apeWisdom(filter: String = "all-stocks"): List<MarketApi.Erwaehnung> = api.apeWisdom(filter)
    suspend fun trending(region: String): List<String> = api.trending(region)
    suspend fun screener(id: String): List<String> = api.screener(id)
    suspend fun wikiAufrufe(sprache: String, artikel: String): List<Int> = api.wikiAufrufe(sprache, artikel)

    // Tagesschlusskurse in Handelswaehrung ohne Umrechnung, etwa fuer Portfolioverlaeufe im Copytrading und EURUSD=X.
    // Sechs Jahre, sechs Stunden zwischengespeichert. Braucht keinen Kurs aus der Kursliste.
    suspend fun taeglichNativ(symbol: String): List<Candle> {
        val key = "$symbol|NATIV"
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> System.currentTimeMillis() - ts < app.tryfolio.engine.Zeitgrenzen.TAGESKERZEN_MS && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val raw = api.candles(symbol, "6y", "1d", prePost = false)
        val data = raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 })
        if (data.candles.isNotEmpty()) candleLock.withLock { kerzenMerken(key, data) }
        return data.candles
    }

    // Tagesschlusskurse von Dezember 1999 bis mindestens Ende 2016, in EUR zum heutigen Wechselkurs (Veraenderungen
    // in Prozent bleiben so die der Handelswaehrung). Fuer den Crash-Test mit den Krisen vor der Tagesreihe (daily,
    // rollend zehn Jahre) und ihrer Erholung; das Ende wandert mit, damit sich beide Reihen immer ueberlappen
    // (PortfolioTools.fruehesEnde). Einen halben Tag zwischengespeichert.
    suspend fun earlyDaily(symbol: String): List<Candle> {
        val key = "$symbol|EARLY"
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> System.currentTimeMillis() - ts < app.tryfolio.engine.Zeitgrenzen.GESAMTRENDITE_MS && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        val raw = api.candlesBetween(symbol, EARLY_FROM, app.tryfolio.engine.PortfolioTools.fruehesEnde(System.currentTimeMillis()) / 1000L)
        val data = convert(raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 }), rate)
        if (data.candles.isNotEmpty()) candleLock.withLock { kerzenMerken(key, data) }
        return data.candles
    }

    // [0.72] Monatsschlusskurse seit Ende 2014 in Handelswaehrung (eine Abfrage statt tausender Tageskurse), fuer den
    // Sparplan-Rueckblick. Der Zeitstempel einer Monatskerze ist der Monatsanfang, der Schluss der Monatsstand.
    // Zwolf Stunden zwischengespeichert.
    suspend fun monatsKurse(symbol: String): List<Candle> {
        val key = "$symbol|MONAT"
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> System.currentTimeMillis() - ts < app.tryfolio.engine.Zeitgrenzen.GESAMTRENDITE_MS && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val raw = api.candlesBetween(symbol, MONAT_AB, System.currentTimeMillis() / 1000L, interval = "1mo")
        val data = raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 })
        if (data.candles.isNotEmpty()) candleLock.withLock { kerzenMerken(key, data) }
        return data.candles
    }

    // Bestand eines Fonds (ETF-Durchschau); null ohne Daten.
    suspend fun etfBestand(symbol: String): app.tryfolio.engine.Durchschau.Bestand? = api.etfBestand(symbol)

    suspend fun etfProfil(symbol: String): MarketApi.EtfProfilAntwort = api.etfProfil(symbol)

    suspend fun etfTop(symbol: String): MarketApi.EtfTop = api.etfTop(symbol)

    // Aktiensplits der letzten zehn Jahre; null, wenn Yahoo nicht antwortet.
    suspend fun splits(symbol: String, bereich: String = "10y"): List<app.tryfolio.engine.Splits.Split>? = api.splits(symbol, bereich)

    // Dividendentermine in EUR je Stueck (Yahoo-Zeitraum range, sonst ein Jahr).
    suspend fun dividends(symbol: String, range: String = "1y"): List<MarketApi.DividendEvent> {
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        return api.dividends(symbol, range).map { if (rate == 1.0) it else it.copy(amount = it.amount / rate) }
    }

    // Dividenden der ganzen Historie in EUR je Stueck (zum heutigen Wechselkurs). [0.90] Frueher nur zehn Jahre: "Jahre in Folge erhoeht" blieb bei
    // der Zahl der Jahre der Abfrage stehen (Apple 8 statt 14). Das Raster 1mo haelt die Datenmenge klein, die Termine sind davon unabhaengig.
    suspend fun dividendHistory(symbol: String): List<MarketApi.DividendEvent> {
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        val voll = api.dividendsGesamt(symbol, System.currentTimeMillis() / 1000, "1mo").ifEmpty { api.dividends(symbol, "10y") }
        return voll.map { if (rate == 1.0) it else it.copy(amount = it.amount / rate) }
    }

    private val snapshotCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Quote>>()

    // [0.81] Nachtrag fuer Listen (Entdecken, Heatmap): Werte ohne Antwort der Sammelabfrage fragen einzeln die Kette der Detailseite,
    // hoechstens HOECHSTENS_NACHTRAG je Aufruf und im Hintergrund. Jeder Wert wird nach einem Versuch zehn Minuten nicht erneut gefragt.
    // Danach zaehlt nachtrag hoch, damit Listen ihre Kurse aus dem Zwischenspeicher neu lesen.
    private val nachgefragt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val _nachtrag = MutableStateFlow(0)
    val nachtrag: StateFlow<Int> = _nachtrag

    private fun nachtragen(fehlt: List<String>, ablegen: (String, Quote) -> Unit) {
        val jetzt = System.currentTimeMillis()
        val dran = fehlt.filter { !Symbols.istAnleihe(it) && !KursQuellen.istExtern(it) && jetzt - (nachgefragt[it] ?: 0L) > 10 * 60_000L }.take(HOECHSTENS_NACHTRAG)
        if (dran.isEmpty()) return
        dran.forEach { nachgefragt[it] = jetzt }
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var neu = 0
            for (sym in dran) {
                val q = try { api.quotes(listOf(sym))[sym] } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: continue
                ablegen(sym, q)
                neu++
            }
            if (neu > 0) _nachtrag.update { it + 1 }
        }
    }

    // Kurse fuer lange Listen der Entdecken-Seiten: eine Sammelabfrage je
    // hundert Werte, fuenf Minuten zwischengespeichert. Laufend beobachtete Werte sind frischer und haben Vorrang.
    // Ohne Sammelabfrage (kein crumb) bleibt es bei den beobachteten Werten.
    suspend fun snapshot(symbols: Collection<String>, maxAgeMs: Long = 5 * 60_000L): Map<String, Quote> {
        if (symbols.isEmpty()) return emptyMap()
        val now = System.currentTimeMillis()
        val out = HashMap<String, Quote>()
        val missing = ArrayList<String>()
        for (s in symbols) {
            val c = snapshotCache[s]
            if (c != null && now - c.first < maxAgeMs) out[s] = c.second else missing += s
        }
        if (missing.isNotEmpty()) {
            try {
                refreshFx()
                for (chunk in missing.chunked(100)) {
                    val got = api.quotesBatchOnly(chunk)
                    if (got.isEmpty()) break
                    for ((sym, q) in got) {
                        val eur = ExchangeRates.toEur(q, fx.value) ?: continue
                        snapshotCache[sym] = now to eur
                        out[sym] = eur
                    }
                }
                // [0.81] Was die Sammelabfrage nicht lieferte, holt dieselbe Kette wie die Detailseite nach (hoechstens 20 je Liste, im Hintergrund)
                nachtragen(missing.filter { it !in out }) { sym, q ->
                    val eur = ExchangeRates.toEur(q, fx.value) ?: return@nachtragen
                    snapshotCache[sym] = System.currentTimeMillis() to eur
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        val live = _quotes.value
        for (s in symbols) live[s]?.let { out[s] = it }
        return out
    }

    private val rohCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Quote>>()

    // Kurse in der Landeswaehrung der Notierung, ohne Umrechnung (fuer Prozentaenderungen, etwa die Leitindizes des
    // Globus): eine Sammelabfrage, fuenf Minuten zwischengespeichert. Fehlende Werte fehlen auch im Ergebnis.
    // nurSammel: ohne Einzelabruf fehlender Werte (lange Listen wie die Heatmap eines Fonds)
    suspend fun kurseRoh(symbols: Collection<String>, maxAgeMs: Long = 5 * 60_000L, nurSammel: Boolean = false): Map<String, Quote> {
        if (symbols.isEmpty()) return emptyMap()
        val now = System.currentTimeMillis()
        val out = HashMap<String, Quote>()
        val fehlt = ArrayList<String>()
        for (s in symbols) {
            val c = rohCache[s]
            if (c != null && now - c.first < maxAgeMs) out[s] = c.second else fehlt += s
        }
        if (fehlt.isNotEmpty()) {
            try {
                for ((sym, q) in (if (nurSammel) api.quotesBatchOnly(fehlt) else api.quotes(fehlt))) {
                    if (q.price <= 0 || q.prevClose <= 0) continue
                    rohCache[sym] = now to q
                    out[sym] = q
                }
                if (nurSammel) nachtragen(fehlt.filter { it !in out }) { sym, q ->
                    if (q.price > 0 && q.prevClose > 0) rohCache[sym] = System.currentTimeMillis() to q
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        return out
    }

    private val optionCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, MarketApi.OptionVolumes?>>()

    // US-Notierung je Symbol mit Zeitpunkt ("" = keine gefunden): Treffer gelten einen Tag, „keine“ 30 Minuten.
    // Eine leere Trefferliste (Netzfehler, Sperre) wird nicht gemerkt.
    private val usNotizen = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    private fun usNotiz(symbol: String): String? {
        val e = usNotizen[symbol] ?: return null
        val dauer = if (e.second.isEmpty()) 30 * 60_000L else 24 * 3_600_000L
        if (System.currentTimeMillis() - e.first < dauer) return e.second
        usNotizen.remove(symbol, e)
        return null
    }

    // Name eines Werts fuer Namenssuchen: der Katalogname, sonst der einer bekannten gleichen Notierung, sonst
    // kursName beziehungsweise der Yahoo-Name aus dem Kurs.
    private fun wertName(symbol: String, kursName: String? = null): String? {
        Symbols.find(symbol)?.name?.let { return it }
        Gleichwerte.familien.value[symbol]?.firstNotNullOfOrNull { Symbols.find(it)?.name }?.let { return it }
        val name = kursName ?: _quotes.value[symbol]?.name ?: return null
        return name.takeIf { it.isNotEmpty() && it != symbol }
    }

    // Kuerzel, unter dem es US-Optionen geben kann: das eigene bei US-Werten, sonst die US-Notierung derselben
    // Firma (etwa SAP fuer SAP.DE oder NVO fuer Novo Nordisk), gesucht ueber den Namen (5.94). Treffer gelten
    // einen Tag, „keine“ 30 Minuten; ohne Namen oder bei Netzfehler wird nichts gemerkt.
    private suspend fun optionsKuerzel(symbol: String): String? {
        val key = dataSymbol(symbol)
        if (hasUsOptions(key)) return key
        // Nur Aktien haben eine US-Notierung derselben Firma; Indizes, Fonds, Krypto und Rohstoffe nicht
        if (!sucheUsNotiz(symbol)) return null
        usNotiz(symbol)?.let { return it.ifEmpty { null } }
        val name = wertName(symbol)
            ?: try { refreshOne(symbol)?.name } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (name.isNullOrEmpty() || name == symbol) return null
        // Jeden Suchbegriff der Reihe nach fragen; ohne Antwort (Netzfehler) nichts merken, erst wenn alle
        // beantwortet wurden und keiner passt, „keine“
        val gefunden = Zweitnotiz.usSuchen(name) {
            try { api.lookupAntwort(it) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
        if (gefunden == null) return null
        usNotizen[symbol] = System.currentTimeMillis() to gefunden
        return gefunden.ifEmpty { null }
    }

    private fun sucheUsNotiz(symbol: String): Boolean = Symbols.typeOf(symbol) == app.tryfolio.data.AssetType.STOCK

    // Long/Short-Verteilung aus dem Optionsumsatz (Calls = Long, Puts = Short), 30 Minuten zwischengespeichert.
    // Zuerst US-Boersen; auslaendische Aktien nehmen ihre US-Notierung. Hat der Wert dort keine Optionen, gilt der
    // Umsatz der Aktienoptionen an der Euronext, gefunden ueber die ISIN (0.76). Ein Netzfehler wird nicht
    // gemerkt, wohl aber eine echte leere Antwort.
    suspend fun optionVolumes(symbol: String, isin: String = ""): MarketApi.OptionVolumes? {
        usOptionVolumes(symbol)?.let { return it }
        val eigen = dataSymbol(symbol)
        return when {
            HkexOptionen.code(eigen) != null -> hkexVolumes(symbol)
            TaifexOptionen.code(eigen) != null -> taifexVolumes(eigen)
            JpxOptionen.code(eigen) != null -> jpxVolumes(eigen)
            ohneOptionsquelle(eigen) -> null
            else -> euronextVolumes(symbol, isin) ?: eurexVolumes(symbol, isin)
        }
    }

    // Boersen, fuer die es keine freie Quelle mit Calls und Puts je Aktie gibt (Korea: KRX verlangt eine Anmeldung;
    // Indien: die NSE untersagt den automatischen Abruf, die BSE hat so gut wie keinen Umsatz in Aktienoptionen).
    private fun ohneOptionsquelle(yahooSymbol: String): Boolean {
        val s = yahooSymbol.uppercase()
        return s.endsWith(".KS") || s.endsWith(".KQ") || s.endsWith(".NS") || s.endsWith(".BO")
    }

    private suspend fun usOptionVolumes(symbol: String): MarketApi.OptionVolumes? {
        val key = optionsKuerzel(symbol) ?: return null
        val now = System.currentTimeMillis()
        optionCache[key]?.let { (t, v) -> if (now - t < 30 * 60_000L) return v }
        val v = try { api.optionVolumes(key) } catch (e: CancellationException) { throw e } catch (_: Exception) {
            // Ohne Antwort der ersten Quelle zaehlt der Umsatz der Kette der Nasdaq (nichts wird gemerkt, wenn auch sie fehlt)
            val n = nasdaqKetteAllein(symbol, key)?.second?.let { k -> app.tryfolio.engine.Optionsanalyse.umsatz(k) }?.takeIf { it.gesamt > 0 }
                ?.let { MarketApi.OptionVolumes(it.calls, it.puts, it.tag) } ?: return null
            optionCache[key] = now to n
            return n
        }
        optionCache[key] = now to v
        return v
    }

    // Klasse der Euronext-Aktienoptionen je ISIN mit Zeitpunkt (null = keine): Treffer und „keine“ gelten sechs Stunden.
    private val euronextKlassen = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, app.tryfolio.engine.EuronextOptionen.Klasse?>>()
    private val euronextCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, MarketApi.OptionVolumes?>>()
    // Letzter Umsatz mit Treffer: Euronext zaehlt den Tagesumsatz ab Handelsbeginn neu, vorher bleibt der von gestern.
    private val euronextLetzte = java.util.concurrent.ConcurrentHashMap<String, MarketApi.OptionVolumes>()

    private val hkexCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, MarketApi.OptionVolumes?>>()

    // Aktien aus Hongkong: Optionsumsatz des juengsten Berichtstags der HKEX (heute, sonst bis zu fuenf Tage zurueck).
    // Ein Netzfehler wird nicht gemerkt; fehlt der Basiswert im Bericht, hat er keine Optionen.
    private suspend fun hkexVolumes(symbol: String): MarketApi.OptionVolumes? {
        val code = HkexOptionen.code(dataSymbol(symbol)) ?: return null
        val now = System.currentTimeMillis()
        hkexCache[code]?.let { (t, v) -> if (now - t < 30 * 60_000L) return v }
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Hong_Kong"))
        for (n in 0 until HkexOptionen.TAGE) {
            val tag = heute.minusDays(n.toLong())
            val a = try { api.hkexBericht(tag.year, tag.monthValue, tag.dayOfMonth) } catch (e: CancellationException) { throw e } catch (_: Exception) { return null }
            if (a.code == 0) return null
            if (!a.ok) continue
            val summen = HkexOptionen.lesen(a.text.orEmpty(), code)
            val v = summen?.takeIf { it.first + it.second >= HkexOptionen.MINDESTUMSATZ }?.let { MarketApi.OptionVolumes(it.first, it.second, now, MarketApi.Herkunft.HKEX) }
            hkexCache[code] = now to v
            return v
        }
        return null
    }

    private val berichtSperre = Mutex()
    private val tagesFrist = 3 * 3_600_000L

    // Eurex: Produktkuerzel je ISIN (Treffer 24 Stunden, "keins" 6 Stunden) und der Bericht des Tages (3 Stunden).
    private val eurexCodes = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String?>>()
    @Volatile private var eurexTag: Pair<Long, Map<String, OptionsZahlen>>? = null

    private fun eurexCodeFrisch(i: String, now: Long): Pair<Long, String?>? =
        eurexCodes[i]?.takeIf { now - it.first < (if (it.second != null) 24 else 6) * 3_600_000L }

    private suspend fun eurexCode(i: String): String? {
        val now = System.currentTimeMillis()
        eurexCodeFrisch(i, now)?.let { return it.second }
        val a = try { api.eurexProdukt(i) } catch (e: CancellationException) { throw e } catch (_: Exception) { return null }
        if (a.code == 404) { eurexCodes[i] = now to null; return null }
        if (!a.ok) return null
        val c = EurexOptionen.produktCode(a.text.orEmpty(), i)
        eurexCodes[i] = now to c
        return c
    }

    private suspend fun eurexBerichtHolen(): Map<String, OptionsZahlen>? {
        val now = System.currentTimeMillis()
        eurexTag?.let { if (now - it.first < tagesFrist) return it.second }
        return berichtSperre.withLock {
            eurexTag?.let { if (System.currentTimeMillis() - it.first < tagesFrist) return@withLock it.second }
            try {
                val seite = api.eurexBerichteSeite() ?: return@withLock null
                val url = EurexOptionen.berichtUrl(seite) ?: return@withLock null
                val karte = EurexOptionen.lesen(api.eurexBericht(url) ?: return@withLock null)
                if (karte.isEmpty()) return@withLock null
                eurexTag = System.currentTimeMillis() to karte
                karte
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
    }

    private fun tagesWert(z: OptionsZahlen?, herkunft: MarketApi.Herkunft): MarketApi.OptionVolumes? =
        z?.wahl()?.let { (zahlen, offen) -> MarketApi.OptionVolumes(zahlen.first, zahlen.second, System.currentTimeMillis(), herkunft, offen) }

    // Aktien mit Optionen an der Eurex ohne US-Optionen und ohne Euronext-Optionen (Deutschland, Schweiz u. a.).
    private suspend fun eurexVolumes(symbol: String, isin: String): MarketApi.OptionVolumes? {
        val i = optionsIsin(symbol, isin)
        if (!euronextMoeglich(symbol, i)) return null
        val code = eurexCode(i) ?: return null
        return tagesWert(eurexBerichtHolen()?.get(code), MarketApi.Herkunft.EUREX)
    }

    // Taiwan: Vertragskuerzel je Aktiencode (24 Stunden) und Summen je Vertrag aus dem Tagesbericht (3 Stunden).
    // Der grosse Bericht wird nur geholt, wenn die Aktie in der Liste steht.
    @Volatile private var taifexListe: Pair<Long, Map<String, String>>? = null
    @Volatile private var taifexTag: Pair<Long, Map<String, OptionsZahlen>>? = null

    private suspend fun taifexVertraege(): Map<String, String>? {
        val now = System.currentTimeMillis()
        taifexListe?.let { if (now - it.first < 24 * 3_600_000L) return it.second }
        val karte = try { api.taifexListe()?.let { TaifexOptionen.vertraege(it) } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (karte.isNullOrEmpty()) return null
        taifexListe = now to karte
        return karte
    }

    private suspend fun taifexBerichtHolen(vertraege: Set<String>): Map<String, OptionsZahlen>? {
        val now = System.currentTimeMillis()
        taifexTag?.let { if (now - it.first < tagesFrist) return it.second }
        return berichtSperre.withLock {
            taifexTag?.let { if (System.currentTimeMillis() - it.first < tagesFrist) return@withLock it.second }
            try {
                val karte = TaifexOptionen.lesen(api.taifexBericht() ?: return@withLock null, vertraege)
                if (karte.isEmpty()) return@withLock null
                taifexTag = System.currentTimeMillis() to karte
                karte
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
    }

    private suspend fun taifexVolumes(yahoo: String): MarketApi.OptionVolumes? {
        val code = TaifexOptionen.code(yahoo) ?: return null
        val vertraege = taifexVertraege() ?: return null
        val vertrag = vertraege[code] ?: return null
        return tagesWert(taifexBerichtHolen(vertraege.values.toSet())?.get(vertrag), MarketApi.Herkunft.TAIFEX)
    }

    // Japan: Kurs-CSV der Aktienoptionen der JPX, Summen je Wertpapiercode, eine Stunde.
    @Volatile private var jpxTag: Pair<Long, Map<String, OptionsZahlen>>? = null

    private suspend fun jpxKarte(): Map<String, OptionsZahlen>? {
        val now = System.currentTimeMillis()
        jpxTag?.let { if (now - it.first < 3_600_000L) return it.second }
        return berichtSperre.withLock {
            jpxTag?.let { if (System.currentTimeMillis() - it.first < 3_600_000L) return@withLock it.second }
            try {
                val pfad = api.jpxVerzeichnis()?.let { JpxOptionen.dateiPfad(it) } ?: return@withLock null
                val k = JpxOptionen.lesen(api.jpxDatei(pfad) ?: return@withLock null)
                if (k.isEmpty()) return@withLock null
                jpxTag = System.currentTimeMillis() to k
                k
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
    }

    private suspend fun jpxVolumes(yahoo: String): MarketApi.OptionVolumes? {
        val code = JpxOptionen.code(yahoo) ?: return null
        return tagesWert(jpxKarte()?.get(code), MarketApi.Herkunft.JPX)
    }

    // ISIN des Werts: die uebergebene, sonst die kuratierte; leer, wenn keine bekannt ist.
    private fun optionsIsin(symbol: String, isin: String): String =
        isin.takeIf { it.length == 12 } ?: Symbols.find(symbol)?.isin?.takeIf { it.length == 12 }.orEmpty()

    // Nur Aktien mit nicht-US-Heimat kommen in Frage; US-Werte ohne Optionen haben auch an der Euronext keine.
    private fun euronextMoeglich(symbol: String, isin: String): Boolean =
        isin.isNotEmpty() && !isin.startsWith("US") && sucheUsNotiz(symbol)

    private suspend fun euronextVolumes(symbol: String, isin: String): MarketApi.OptionVolumes? {
        val i = optionsIsin(symbol, isin)
        if (!euronextMoeglich(symbol, i)) return null
        val now = System.currentTimeMillis()
        euronextCache[i]?.let { (t, v) -> if (now - t < 30 * 60_000L) return v }
        val klasse = euronextKlassen[i]?.takeIf { now - it.first < 6 * 3_600_000L }?.second ?: run {
            if (euronextKlassen[i]?.let { now - it.first < 6 * 3_600_000L } == true) return null
            val antwort = try { api.euronextSuche(i) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return null
            val k = app.tryfolio.engine.EuronextOptionen.klasse(antwort)
            euronextKlassen[i] = now to k
            k ?: return null
        }
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Paris"))
        val html = try { api.euronextTabellen(klasse, heute.year, heute.monthValue) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return null
        val summen = app.tryfolio.engine.EuronextOptionen.summen(html) ?: return null
        val neu = summen.takeIf { it.first + it.second >= app.tryfolio.engine.EuronextOptionen.MINDESTUMSATZ }
            ?.let { MarketApi.OptionVolumes(it.first, it.second, now, MarketApi.Herkunft.EURONEXT) }
        if (neu != null) euronextLetzte[i] = neu
        val v = neu ?: euronextLetzte[i]?.takeIf { now - it.day < 18 * 3_600_000L }
        euronextCache[i] = now to v
        return v
    }

    // Ob der Wert selbst ein US-Optionskuerzel ist, ohne Suche nach einer US-Notierung.
    fun optionenDirekt(symbol: String): Boolean = hasUsOptions(dataSymbol(symbol))

    // Nur der Zwischenspeicher, ohne Abruf: liefert Treffer (auch "keine Daten" als null in Pair) oder nichts.
    // Gibt Pair(gueltig, wert) zurueck, wenn ein frischer Eintrag (unter 30 Minuten) existiert, sonst null.
    fun optionVolumesCached(symbol: String, isin: String = ""): Pair<Boolean, MarketApi.OptionVolumes?>? {
        val eigen = dataSymbol(symbol)
        if (!hasUsOptions(eigen) && !sucheUsNotiz(symbol)) return Pair(true, null)
        val us: Pair<Boolean, MarketApi.OptionVolumes?>? = run {
            val key = if (hasUsOptions(eigen)) eigen else when (val u = usNotiz(symbol)) {
                null -> return@run null
                "" -> return@run Pair(true, null)
                else -> u
            }
            val e = optionCache[key] ?: return@run null
            if (System.currentTimeMillis() - e.first < 30 * 60_000L) Pair(true, e.second) else null
        }
        if (us == null || us.second != null) return us
        // Keine US-Optionen: die Boerse der Aktie, soweit schon gefragt
        val jetzt = System.currentTimeMillis()
        HkexOptionen.code(eigen)?.let { c ->
            val e = hkexCache[c] ?: return null
            return if (jetzt - e.first < 30 * 60_000L) Pair(true, e.second) else null
        }
        TaifexOptionen.code(eigen)?.let { c ->
            val liste = taifexListe?.takeIf { jetzt - it.first < 24 * 3_600_000L } ?: return null
            val vertrag = liste.second[c] ?: return us
            val tag = taifexTag?.takeIf { jetzt - it.first < tagesFrist } ?: return null
            return Pair(true, tagesWert(tag.second[vertrag], MarketApi.Herkunft.TAIFEX))
        }
        JpxOptionen.code(eigen)?.let { c ->
            val tag = jpxTag?.takeIf { jetzt - it.first < 3_600_000L } ?: return null
            return Pair(true, tagesWert(tag.second[c], MarketApi.Herkunft.JPX))
        }
        if (ohneOptionsquelle(eigen)) return us
        val i = optionsIsin(symbol, isin)
        if (i.isEmpty()) return null
        if (!euronextMoeglich(symbol, i)) return us
        val klasse = euronextKlassen[i]?.takeIf { jetzt - it.first < 6 * 3_600_000L } ?: return null
        if (klasse.second != null) {
            val e = euronextCache[i] ?: return null
            if (jetzt - e.first >= 30 * 60_000L) return null
            if (e.second != null) return Pair(true, e.second)
        }
        // Keine Euronext-Optionen oder kein Umsatz dort: die Eurex
        val code = eurexCodeFrisch(i, jetzt) ?: return null
        val c = code.second ?: return us
        val tag = eurexTag?.takeIf { jetzt - it.first < tagesFrist } ?: return null
        return Pair(true, tagesWert(tag.second[c], MarketApi.Herkunft.EUREX))
    }

    // Eine Notierung desselben Werts an einer Boerse; Kurs in EUR.
    data class Handelsplatz(val symbol: String, val boerse: String, val waehrung: String, val kurs: Double, val zeit: Long)

    // Notierungen von symbol an allen Boersen, die Yahoo kennt (Suche ueber den Namen). Als dieselbe Aktie gilt eine
    // Notierung, deren Kurs in Euro hoechstens 10 % vom eigenen abweicht; Hinterlegungsscheine mit anderem
    // Bezugsverhaeltnis fallen so heraus. Der Wert selbst steht vorn.
    suspend fun handelsplaetze(symbol: String): List<Handelsplatz> {
        val eigen = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        val begriff = Zweitnotiz.suchbegriff(wertName(symbol, eigen.name) ?: symbol).ifBlank { symbol }
        val kandidaten = runCatching { api.lookup(begriff) }.getOrDefault(emptyList()).map { it.symbol }.filter { it != symbol }.distinct().take(60)
        val q = snapshot(kandidaten + symbol)
        val liste = (listOf(symbol) + kandidaten).mapNotNull { s ->
            val k = (if (s == symbol) eigen else q[s]) ?: return@mapNotNull null
            if (s != symbol && (!(k.price > 0) || !(eigen.price > 0) || kotlin.math.abs(k.price / eigen.price - 1.0) > 0.10)) return@mapNotNull null
            Handelsplatz(s, k.exchange.ifBlank { s.substringAfter('.', "") }, k.nativeCurrency, k.price, k.marketTime)
        }
        return liste.take(1) + liste.drop(1).sortedBy { it.boerse }
    }

    // Suche bei Yahoo.
    suspend fun search(query: String): List<MarketApi.SearchHit> = api.search(query)

    // [0.81] Rueckfaelle hinter Yahoo (SEC, CoinGecko, Wikimedia): Kennzahlen aus den Abschluessen, 8-K als Nachrichten, Trends
    suspend fun nportBestand(symbol: String, name: String = ""): app.tryfolio.engine.NportBestand.Ergebnis? = api.nport.bestand(symbol, name)
    suspend fun etfAnbieterBestand(isin: String, fondsName: String, anbieter: String = ""): app.tryfolio.engine.EtfAnbieterBestand.Bestand? = api.etfAnbieter.bestand(isin, fondsName, anbieter)
    suspend fun secRechnung(symbol: String, kurs: Double): SecRueckfall.Rechnung? = api.secRueckfall.rechnung(symbol, kurs)
    suspend fun esefAbschluss(isin: String): EsefRueckfall.Stand? = api.esef.laden(isin)
    suspend fun achtKNachrichten(symbol: String, deutsch: Boolean): List<MarketApi.NewsItem> = api.secRueckfall.achtK(symbol, deutsch)
    suspend fun trendRueckfall(sprache: String): List<String> = api.secRueckfall.trend(sprache)
    fun coinGeckoTrendSymbole(): Set<String> = api.secRueckfall.coinTrendSymbole

    // Suche immer bei Yahoo (Zuordnung von ISIN beim Import).
    suspend fun yahooSuche(query: String): List<MarketApi.SearchHit> = api.search(query)

    private val kennungCache = java.util.concurrent.ConcurrentHashMap<String, List<MarketApi.SearchHit>>()

    // Suche nach ISIN oder WKN. ISIN fragt zuerst Yahoo; findet Yahoo nichts (WKN immer, manche ISIN), bildet OpenFIGI
    // die Kennung auf Boersenkuerzel ab, und jedes Kuerzel wird bei Yahoo bestaetigt. Die Plaetze stehen geordnet:
    // Heimatboerse zum land, Hauptboerse der ISIN, US, Rest. Nur Treffer werden zwischengespeichert.
    suspend fun kennungSuche(kennung: String, wkn: Boolean, land: String): List<MarketApi.SearchHit> {
        val schluessel = kennung + "|" + land
        kennungCache[schluessel]?.let { return it }
        val yahoo = if (wkn) emptyList() else api.search(kennung)
        var erg = yahoo
        if (erg.isEmpty() || wkn) {
            val figi = api.figi(app.tryfolio.engine.WertsucheFigi.anfrage(wkn, kennung))
                ?.let { app.tryfolio.engine.WertsucheFigi.lesen(it) }.orEmpty()
            val kandidaten = app.tryfolio.engine.WertsucheFigi.kandidaten(figi, kennung, land)
            val bestaetigt = kotlinx.coroutines.coroutineScope {
                kandidaten.map { k -> async { api.search(k).firstOrNull { it.symbol.equals(k, ignoreCase = true) } } }.awaitAll().filterNotNull()
            }
            erg = if (bestaetigt.isNotEmpty() || !wkn) bestaetigt + yahoo
            // WKN ohne Abbildung: die Yahoo-Suche mit der Zeichenfolge als Kuerzel (etwa sechsstellige asiatische Codes)
            else api.search(kennung)
        }
        val geordnet = app.tryfolio.engine.Wertsuche.plaetzeOrdnen(erg.distinctBy { it.symbol }, kennung, land)
        if (geordnet.isNotEmpty()) kennungCache[schluessel] = geordnet
        return geordnet
    }

    suspend fun profile(symbol: String): MarketApi.Profile? = api.profile(symbol)

    // Schlanker Rückfall für Analysten und Gewinnverlauf (financialData, earningsHistory), siehe MarketApi.profilSchlank
    suspend fun profilSchlank(symbol: String): MarketApi.Profile? = api.profilSchlank(symbol)

    // Erster Absatz eines Wikipedia-Artikels zu einem Titel (null, wenn es keinen gibt)
    suspend fun wikiAuszug(sprache: String, titel: String): String? = api.wikiSummary(sprache, titel)
    suspend fun wikiAuszugStand(sprache: String, titel: String) = api.wikiSummaryStand(sprache, titel)

    // Werte weiterer Kursquellen: antwortet die Quelle mehrfach nicht (Netzfilter, VPN, Stoerung)?
    fun quelleAntwortetNicht(symbol: String): Boolean = api.externAusfall(symbol)

    // Zweite Kursquelle hinter der Hauptquelle: Schluessel des Nutzers und das gemeinsame Abrufkontingent
    fun kursRueckfall(
        schluessel: () -> String, kontingent: Abrufkontingent, tiingoKey: () -> String = { "" }, twelveKey: () -> String = { "" },
        finnhubKey: () -> String = { "" },
    ) = api.rueckfallEinrichten(schluessel, kontingent, tiingoKey, twelveKey, finnhubKey)

    // Letzte Meldung der zweiten Kursquelle (Limit, abgelehnter Schluessel) fuer die Seite Zugaenge
    val kursRueckfallMeldung: String? get() = api.rueckfall.meldung
    val tiingoMeldung: String? get() = api.tiingo.meldung
    val twelveMeldung: String? get() = api.twelve.meldung
    val finnhubMeldung: String? get() = api.finnhub.meldung ?: strom.meldung

    suspend fun firmaWikidata(name: String, sprache: String): FirmaWikidata.Angaben? = api.firmaWikidata(name, sprache)
    suspend fun kennzahlen(symbols: List<String>, zusatz: List<String> = emptyList()): Map<String, Map<String, Double>> = api.kennzahlen(symbols, zusatz)
    // Optionskette des Werts: Kuerzel ohne Boersenzusatz (US-Werte auch wie "BRK-B", Indizes) direkt, sonst ueber die
    // US-Notierung derselben Firma.
    suspend fun optionskette(symbol: String): Pair<Double, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>? {
        val ticker = if ('.' !in symbol) symbol else optionsKuerzel(symbol) ?: return null
        // rang:optionskette:yahoo
        // Ohne Antwort der ersten Quelle (abgeschaltet, Ablehnung, Ausfall) kommt die Kette allein von der Nasdaq (3304)
        val (kurs, kontrakte) = api.optionskette(ticker) ?: nasdaqKetteAllein(symbol, ticker) ?: return null
        // rang:optionskette:nasdaq
        val ergaenzt = nasdaqErgaenzt(symbol, ticker, kurs, kontrakte)
        // Die Kette nennt den Schluss der regulaeren Sitzung, die Wertpapierseite den juengsten Kurs (auch nach- oder
        // vorboerslich): Band und Prozente der erwarteten Bewegung beziehen sich auf den Kurs, den man sieht. Nur bei gleicher Waehrung und
        // plausibler Naehe (hoechstens 20 %), sonst bleibt der Kurs der Kette.
        val live = _quotes.value[symbol]?.takeIf { '.' !in symbol && it.nativeCurrency.equals("USD", true) }?.nativePrice
            ?.takeIf { it.isFinite() && it > 0 && kurs > 0 && kotlin.math.abs(it / kurs - 1.0) <= 0.2 }
        return (live ?: kurs) to ergaenzt
    }

    // Alle gelisteten Verfallstermine (Sekunden) der Optionskette, je Sitzung einmal geladen.
    private val optionsTermineCache = java.util.concurrent.ConcurrentHashMap<String, List<Long>>()
    private val optionsTerminCache = java.util.concurrent.ConcurrentHashMap<String, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>()

    suspend fun optionsTermine(symbol: String): List<Long>? {
        val ticker = if ('.' !in symbol) symbol else optionsKuerzel(symbol) ?: return null
        optionsTermineCache[ticker]?.let { return it }
        val t = api.optionsTermine(ticker) ?: nasdaqVoll(symbol, ticker)?.keys?.map { it.verfall }?.filter { it > System.currentTimeMillis() / 1000 - 86_400L }?.distinct()?.sorted()?.takeIf { it.isNotEmpty() }
            ?: return null
        optionsTermineCache[ticker] = t
        return t
    }

    // Kontrakte eines Verfallstermins, ein Abruf je Termin und Sitzung; ohne Antwort null.
    suspend fun optionsTermin(symbol: String, datum: Long): List<app.tryfolio.engine.Optionsanalyse.Kontrakt>? {
        val ticker = if ('.' !in symbol) symbol else optionsKuerzel(symbol) ?: return null
        val key = "$ticker|$datum"
        optionsTerminCache[key]?.let { return it }
        val k = api.optionsTermin(ticker, datum) ?: nasdaqTermin(symbol, ticker, datum) ?: return null
        optionsTerminCache[key] = k
        return k
    }

    // Ob es fuer den Wert eine Optionskette geben kann, ohne Abruf: Kuerzel ohne Boersenzusatz oder gemerkte US-Notierung.
    fun optionenMoeglich(symbol: String): Boolean {
        if (symbol.any { it == '-' || it == '=' }) return false
        return '.' !in symbol || optionsNotierung(symbol) != null
    }

    // Eigener Abrufer, damit ein Fehlschlag weder Kalender noch Griechen pausiert
    private val nasdaqKetteAbruf by lazy { NasdaqAbruf({ api.anfrage(it, NasdaqKalender.KOPF) }, sperre = AbrufAblage) }

    // Ganze Kette der Nasdaq (alle Verfallstermine der naechsten 400 Tage), 30 Minuten gemerkt; null ohne Antwort oder wenn die
    // Nasdaq den Wert nicht fuehrt. Der Kurs des Basiswerts in Dollar kommt aus der Kursliste.
    private suspend fun nasdaqVoll(symbol: String, ticker: String): Map<app.tryfolio.engine.NasdaqGriechen.Schluessel, app.tryfolio.engine.NasdaqKette.Zeile>? {
        if (ticker.isBlank() || ticker.any { it == '.' || it == '-' || it == '^' || it == '=' }) return null
        val jetztS = System.currentTimeMillis() / 1000
        val etf = Symbols.typeOf(symbol) == app.tryfolio.data.AssetType.ETF || Symbols.typeOf(ticker) == app.tryfolio.data.AssetType.ETF
        for (klasse in listOf(etf, !etf)) {
            val m = ohneAbbruch {
                nasdaqKetteAbruf.holen(app.tryfolio.engine.NasdaqKette.adresse(ticker, klasse, jetztS, jetztS + 400L * 86_400L), { _ -> 30 * 60_000L }, app.tryfolio.engine.NasdaqKette::lesen)
            }.getOrNull() ?: return null
            if (m.isNotEmpty()) return m
        }
        return null
    }

    // [0.84 B12 Nr. 11] US-Kurs des Basiswerts fuer den Nasdaq-Optionsketten-Rueckfall. Fehlt der US-Ticker in _quotes
    // (etwa bei europaeischen Aktien wie SAP.DE mit US-Notierung SAP), wird er ueber refreshOne nachgeladen statt EUR umzurechnen.
    internal suspend fun usdKurs(
        symbol: String,
        ticker: String,
        nachladen: suspend (String) -> Quote? = { ohneAbbruch { refreshOne(it, maxAlterMs = 60_000L) }.getOrNull() },
    ): Double? {
        fun usdWert(q: Quote?): Double? =
            q?.nativePrice?.takeIf { it.isFinite() && it > 0.0 && q.nativeCurrency.equals("USD", true) }
        usdWert(_quotes.value[ticker])?.let { return it }
        usdWert(_quotes.value[symbol])?.let { return it }
        if (ticker.isBlank()) return null
        return usdWert(nachladen(ticker))
    }

    private suspend fun nasdaqKetteAllein(symbol: String, ticker: String): Pair<Double, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>? {
        val kurs = usdKurs(symbol, ticker) ?: return null
        val m = nasdaqVoll(symbol, ticker) ?: return null
        val kontrakte = app.tryfolio.engine.NasdaqKette.alsKontrakte(kurs, m, System.currentTimeMillis() / 1000)
        return if (kontrakte.isEmpty()) null else kurs to kontrakte
    }

    private suspend fun nasdaqTermin(symbol: String, ticker: String, datum: Long): List<app.tryfolio.engine.Optionsanalyse.Kontrakt>? {
        val kurs = usdKurs(symbol, ticker) ?: return null
        val m = nasdaqVoll(symbol, ticker) ?: return null
        val tag = datum.floorDiv(86_400L) * 86_400L
        val nurTag = m.filterKeys { it.verfall == tag }
        return app.tryfolio.engine.NasdaqKette.alsKontrakte(kurs, nurTag, tag - 86_400L, 1).takeIf { it.isNotEmpty() }
    }

    // Fehlen der Kette offene Kontrakte oder Geld und Brief (NasdaqKette.luecke), fuellt sie die Kette der Nasdaq,
    // ein Abruf fuer alle Verfaelle, 30 Minuten zwischengespeichert. Ohne Antwort bleibt die Kette, wie sie ist.
    private suspend fun nasdaqErgaenzt(
        symbol: String, ticker: String, kurs: Double, kontrakte: List<app.tryfolio.engine.Optionsanalyse.Kontrakt>,
    ): List<app.tryfolio.engine.Optionsanalyse.Kontrakt> {
        if (!app.tryfolio.engine.NasdaqKette.luecke(kontrakte)) return kontrakte
        if (ticker.isBlank() || ticker.any { it == '.' || it == '-' || it == '^' || it == '=' }) return kontrakte
        val jetztS = System.currentTimeMillis() / 1000
        val verfaelle = kontrakte.map { it.verfall }.filter { it > jetztS - 86_400L }
        val von = verfaelle.minOrNull() ?: return kontrakte
        val bis = verfaelle.max()
        val etf = Symbols.typeOf(symbol) == app.tryfolio.data.AssetType.ETF || Symbols.typeOf(ticker) == app.tryfolio.data.AssetType.ETF
        // Die Nasdaq fuehrt jeden Wert nur unter einer Anlageklasse; die andere antwortet leer
        for (klasse in listOf(etf, !etf)) {
            val m = ohneAbbruch {
                nasdaqKetteAbruf.holen(app.tryfolio.engine.NasdaqKette.adresse(ticker, klasse, von, bis), { _ -> 30 * 60_000L }, app.tryfolio.engine.NasdaqKette::lesen)
            }.getOrNull() ?: return kontrakte
            if (m.isNotEmpty()) return app.tryfolio.engine.NasdaqKette.ergaenzen(kurs, kontrakte, m, jetztS)
        }
        return kontrakte
    }

    // Die gemerkte US-Notierung des Symbols, wenn sie sich vom Symbol unterscheidet (ohne Abruf).
    fun optionsNotierung(symbol: String): String? {
        val u = usNotiz(symbol) ?: return null
        return u.takeIf { it.isNotEmpty() && it != symbol }
    }

    suspend fun news(symbol: String, lang: String): List<MarketApi.NewsItem> = api.news(symbol, lang)

    // [0.75] true, wenn der juengste Abruf ohne Antwort blieb; trennt in den Werkzeugen "keine Verbindung" von "keine Daten".
    fun ohneVerbindung(): Boolean = api.ohneVerbindung()

    // Google News zum Namen eines Werts, ohne Rechtsform (Zweitnotiz.suchbegriff), in der Sprache der App.
    suspend fun googleNews(name: String, lang: String): List<MarketApi.NewsItem> {
        val deutsch = lang == "de"
        // [0.86] Mehrdeutige Kurznamen ("Yamato") suchen mit dem vollen Namen oder mit Firmenwoertern dabei
        val anfrage = app.tryfolio.engine.WertNachrichten.googleAnfrage(name, deutsch).ifBlank { return emptyList() }
        val bytes = api.feedBytes(Rss.googleSuche(anfrage, deutsch)) ?: return emptyList()
        return Rss.lesen(Rss.text(bytes), "Google News", Rss.Kategorie.UNTERNEHMEN, google = true).take(10)
            .map { MarketApi.NewsItem(it.titel, it.link, it.zeit, "", it.herausgeber) }
    }

    suspend fun ecbRate(): MarketApi.EcbRate? = api.ecbDepositRate()

    suspend fun companyInfo(symbol: String, name: String, isin: String = "") = api.companyInfo(symbol, name, isin)

    suspend fun seitenText(url: String) = api.seitenText(url)

    suspend fun anbieterLogo(name: String) = api.anbieterLogo(name)

    // Jahresabschluesse fuer Piotroski und Altman, aehnliche Werte fuer den Kennzahlenvergleich (seit 5.91).
    suspend fun jahresabschluesse(symbol: String, felder: List<String>): String? = api.jahresabschluesse(symbol, felder)
    suspend fun aehnliche(symbol: String): List<String> = api.aehnliche(symbol)
    suspend fun brancheRoh(schluessel: String, istBranche: Boolean): String? = api.brancheRoh(schluessel, istBranche)
}

// Beginn fuer MarketRepository.earlyDaily: 01.12.1999 (Sekunden seit 1970, UTC); das Ende rechnet PortfolioTools.fruehesEnde.
private const val EARLY_FROM = 944_006_400L

// 30. Dezember 1927 in Sekunden seit 1970 (negativ), Beginn der langen Indexreihen
private const val INDEX_AB_SEK = -1_325_635_200L

// [0.72] Beginn der Monatsschluesse fuer den Sparplan-Rueckblick: 01.12.2014.
private const val MONAT_AB = 1_417_724_800L

// US-Aktien und US-ETFs haben bei Yahoo ein Kuerzel ohne Boersenzusatz (AAPL, NVDA, SPY).
internal fun hasUsOptions(yahooSymbol: String): Boolean = Regex("^[A-Z]{1,5}$").matches(yahooSymbol)

// Hoechstens so viele Werte je Liste fragt der Nachtrag einzeln nach (Entdecken-Listen, Heatmap)
private const val HOECHSTENS_NACHTRAG = 20
