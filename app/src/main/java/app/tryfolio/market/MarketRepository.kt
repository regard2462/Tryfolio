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

// Holds the live prices. All prices are converted to EUR so that portfolio and orders calculate in one
// currency; the original price stays in Quote.nativePrice.
// Xetra stocks (.DE) come from Frankfurt (.F) where possible, which trades from 8 to 22 o'clock, Xetra only until 17:30.
// If no Frankfurt listing is found, it is checked again after half an hour.
// Foreign stocks get a German secondary listing: outside the trading hours of their home venue its
// newer price applies, and the day chart supplements the time before and after. The mapping is in zweitDatei.
class MarketRepository(
    private val api: MarketApi,
    private val scope: CoroutineScope,
    private val zweitDatei: File? = null,
    // Folder for the saved state (candles, prices, master data); null = memory only
    standOrdner: File? = null,
) {

    private val _quotes = MutableStateFlow<Map<String, Quote>>(emptyMap())
    val quotes: StateFlow<Map<String, Quote>> = _quotes.asStateFlow()

    // Finnhub live stream (only with key, only on Android and desktop): trades replace price and time in the quote,
    // daily values stay from the last HTTP state. stand: time of the trade and time of takeover per symbol.
    class LiveStand(val handelZeit: Long, val angewendetAm: Long)

    private val _live = MutableStateFlow<Map<String, LiveStand>>(emptyMap())
    val liveStand: StateFlow<Map<String, LiveStand>> = _live.asStateFlow()

    val strom: FinnhubStromLauf by lazy {
        FinnhubStromLauf(scope, { app.tryfolio.plattform.LiveStromPlattform.streamConnector() }, { applyLiveTrades(it) })
    }

    // Yahoo stream (switch in the data sources, off by default): same paths as the Finnhub stream, price in the trading currency
    val yahooStrom: YahooStromLauf by lazy {
        YahooStromLauf(scope, { app.tryfolio.plattform.LiveStromPlattform.streamConnector() }, { h, w -> applyYahooTrades(h, w) })
    }

    private fun applyYahooTrades(handel: List<FinnhubStrom.Handel>, waehrung: Map<String, String>) {
        val jetzt = System.currentTimeMillis()
        val stand = HashMap<String, LiveStand>()
        _quotes.update { alt ->
            stand.clear()
            var neu: HashMap<String, Quote>? = null
            for (h in handel) {
                val q = (neu?.get(h.symbol) ?: alt[h.symbol]) ?: continue
                val k = YahooStrom.applyTo(q, h.preis, h.zeit, jetzt, waehrung[h.symbol].orEmpty()) ?: continue
                if (neu == null) neu = HashMap()
                neu[h.symbol] = k
                stand[h.symbol] = LiveStand(h.zeit, jetzt)
            }
            if (neu == null) alt else alt + neu
        }
        if (stand.isNotEmpty()) _live.update { it + stand }
    }

    // Take over throttled trades (per app symbol the latest) into the prices, in one step
    private fun applyLiveTrades(handel: List<FinnhubStrom.Handel>) {
        val usd = fx.value["USD"]?.takeIf { it > 0 } ?: return
        val jetzt = System.currentTimeMillis()
        val stand = HashMap<String, LiveStand>()
        _quotes.update { alt ->
            stand.clear()
            var neu: HashMap<String, Quote>? = null
            for (h in handel) {
                val q = (neu?.get(h.symbol) ?: alt[h.symbol]) ?: continue
                val krypto = FinnhubKurse.mapHoldings(h.symbol)?.krypto == true
                val k = FinnhubStrom.applyTo(q, h.preis, h.zeit, jetzt, usd, krypto) ?: continue
                if (neu == null) neu = HashMap()
                neu[h.symbol] = k
                stand[h.symbol] = LiveStand(h.zeit, jetzt)
            }
            if (neu == null) alt else alt + neu
        }
        if (stand.isNotEmpty()) _live.update { it + stand }
    }

    // HTTP price, but a newer price of the stream stays
    // Night prices of US stocks (Nasdaq, only at night and with consent): fetch in the background, then put into the prices. One run at a time.
    private val nachtLaeuft = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun loadOvernight(kurse: Map<String, Quote>) {
        if (kurse.isEmpty() || !nachtLaeuft.compareAndSet(false, true)) return
        scope.launch {
            try {
                val neu = NasdaqNacht.loadNightQuotes(kurse) { u -> api.buildRequest(u, NasdaqKalender.KOPF).let { it.code to it.text } }
                if (neu) _quotes.update { alt -> alt.mapValues { (k, q) -> NasdaqNacht.applyTo(k, q) } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                nachtLaeuft.set(false)
            }
        }
    }

    private fun withStreamedPrice(alt: Quote?, http: Quote): Quote {
        val l = _live.value[http.symbol]
        return FinnhubStrom.blendColors(if (alt != null && l != null && alt.marketTime == l.handelZeit) alt else null, http)
    }

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    // Error code: null, "UNREACHABLE", "FX_MISSING", "PARTIAL".
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    // Symbols that are kept up to date in the background.
    private val tracked = MutableStateFlow<Set<String>>(emptySet())

    // Units of the foreign currency per 1 EUR.
    private val fx = MutableStateFlow(mapOf("EUR" to 1.0))

    // For converting foreign amounts.
    val fxKurse: StateFlow<Map<String, Double>> = fx.asStateFlow()

    // 0 = still unknown.
    val usdJeEuro: StateFlow<Double> = fx.map { it["USD"] ?: 0.0 }.stateIn(scope, SharingStarted.Eagerly, 0.0)

    // Load exchange rates if there are none yet or only old ones, and return the dollar rate.
    suspend fun dollarRate(): Double? {
        runCatching { refreshFx() }
        return fx.value["USD"]?.takeIf { it > 0 }
    }

    private val candleCache = mutableMapOf<String, Pair<Long, Series>>()

    // Put into the candle cache (under candleLock); with more than 300 entries the oldest are dropped.
    private fun cacheCandles(key: String, data: Series, zeit: Long = System.currentTimeMillis()) {
        candleCache[key] = zeit to data
        if (candleCache.size > 300) candleCache.entries.sortedBy { it.value.first }.take(100).map { it.key }.forEach { candleCache.remove(it) }
    }
    private val candleLock = Mutex()

    // Series of the calculators (total period, indices since 1928) additionally as a file: on a network error the last state applies also after
    // a restart ("veraltet erlaubt", stale allowed, engine/Zeitgrenzen). null = memory only.
    private val reihenDatei = standOrdner?.let { TagesreihenDatei(File(it, "reihen")) }
    // [0912] Version states (earlier state of price targets, prediction market and macro values), only with storage folder
    val versionen: VersionsSpeicher = VersionsSpeicher(standOrdner?.let { File(it, "versionen.bin") }, scope)
    init { if (standOrdner != null) VersionsHalter.aktuell = versionen }

    // Series in memory, otherwise (auchDatei) in the file. Fresh within the limit; veraltetErlaubt also takes an
    // expired state (after a network error) as long as it is not older than DATEI_MAX_ALTER_MS. Null without a state.
    private suspend fun validSeries(key: String, grenzeMs: Long, veraltetErlaubt: Boolean = false, auchDatei: Boolean = false): Series? {
        val jetzt = System.currentTimeMillis()
        candleLock.withLock { candleCache[key] }?.takeIf { (ts, d) -> d.candles.isNotEmpty() && app.tryfolio.engine.Zeitgrenzen.appliesTo(ts, grenzeMs, jetzt, veraltetErlaubt) }
            ?.let { return it.second }
        if (!auchDatei) return null
        val d = withContext(kotlinx.coroutines.Dispatchers.Default) { reihenDatei?.readFrom(key) } ?: return null
        if (!app.tryfolio.engine.Zeitgrenzen.appliesTo(d.abgerufen, grenzeMs, jetzt, veraltetErlaubt)) return null
        val serie = Series(d.kerzen)
        candleLock.withLock { cacheCandles(key, serie, d.abgerufen) }
        return serie
    }

    private suspend fun cacheSeries(key: String, data: Series, auchDatei: Boolean = false) {
        candleLock.withLock { cacheCandles(key, data) }
        if (auchDatei) reihenDatei?.let { dat -> withContext(kotlinx.coroutines.Dispatchers.Default) { dat.writeOut(key, System.currentTimeMillis(), data.candles) } }
    }

    // Saved state on the device: only bridges the waiting time after opening, never replaces the fetch.
    private val kerzenStand = standOrdner?.let { o -> StandSpeicher((0 until 8).map { SichereStandDatei(File(o, "kerzen$it.txt")) }, 800_000, 40) }
    private val kurseStand = standOrdner?.let { o -> StandSpeicher(listOf(SichereStandDatei(File(o, "kurse.txt"))), 600_000, 400) }
    private val datenStand = standOrdner?.let { o -> StandSpeicher((0 until 2).map { SichereStandDatei(File(o, "daten$it.txt")) }, 1_500_000, 150) }
    // Daily values of the 30-day volatility per symbol (one line per symbol, at most 400 days)
    private val ivStand = standOrdner?.let { o -> StandSpeicher((0 until 2).map { SichereStandDatei(File(o, "iv$it.txt")) }, 1_500_000, 150) }
    // ECB reference rates (EzbQuelle): one entry with the table of all currencies, stays there at startup even without network
    private val ezbStand = standOrdner?.let { o -> StandSpeicher(listOf(SichereStandDatei(File(o, "ezb.txt"))), 20_000, 2) }
    init {
        if (ezbStand != null) api.setUpEcb({ ezbStand.readFrom("ezb") }, { text -> ezbStand.writeOut("ezb", text); scheduleStateSave() })
    }
    private val standJson = Json { ignoreUnknownKeys = true; allowSpecialFloatingPointValues = true }
    private var standJob: kotlinx.coroutines.Job? = null

    // Write changed files in the background a few seconds after the last change.
    private fun scheduleStateSave() {
        val alle = listOfNotNull(kerzenStand, kurseStand, datenStand, ivStand, ezbStand)
        if (alle.isEmpty()) return
        synchronized(this) {
            if (standJob?.isActive == true) return
            standJob = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                var runden = 0
                do {
                    delay(4_000)
                    alle.forEach { runCatching { it.backUp() } }
                } while (alle.any { it.openOnes() } && ++runden < 5)
            }
        }
    }

    // Totals of the saved state (characters, entries) for report and tests
    fun stateSize(): Pair<Int, Int> {
        val alle = listOfNotNull(kerzenStand, kurseStand, datenStand, ivStand)
        return alle.sumOf { it.signsOf() } to alle.sumOf { it.listEntries() }
    }

    // Write immediately (tests, exit)
    fun saveStateNow() { listOfNotNull(kerzenStand, kurseStand, datenStand, ivStand, ezbStand).forEach { runCatching { it.backUp() } } }

    fun ivHistory(symbol: String): String? = ivStand?.readFrom(symbol)?.wert
    fun saveIvHistory(symbol: String, text: String) { ivStand?.writeOut(symbol, text); scheduleStateSave() }

    // Saved text with fetch time for master data, news and the like
    fun storedData(key: String): StandSpeicher.Eintrag? = datenStand?.readFrom(key)
    fun storeData(key: String, text: String) { datenStand?.writeOut(key, text); scheduleStateSave() }

    companion object {
        // [0.86] Waiting time (ms) until the home venue is asked again after a network error, and attempts per security and session
        @Volatile internal var vorlaeufigMs = 25_000L
        const val HEIMAT_VERSUCHE = 3
    }

    private fun seriesTtl(range: Range): Long = if (range == Range.D1) 60_000L else if (range.intraday) 5 * 60_000L else 15 * 60_000L

    // [30.11.] Day chart without splinters (Ticks.withoutFragments), also for the saved state
    private fun adjustedDailySeries(range: Range, s: Series): Series {
        if (range != Range.D1) return s
        // [01.12.] then a first price far off the following course (Ticks.withoutStartOutliers)
        // Single prices that jump more than 0.5 % against both neighbors and return immediately are dropped in the whole course
        val k = Ticks.despike(Ticks.withoutStartOutliers(Ticks.withoutFragments(s.candles)), Zweitnotiz.PLATZ_SPITZE, Zweitnotiz.PLATZ_SPITZE_ABSTAND)
        return if (k === s.candles) s else s.copy(candles = k)
    }

    private fun candlesFromState(key: String): Pair<Long, Series>? {
        val st = kerzenStand ?: return null
        val e = st.readFrom(key) ?: return null
        val serie = SerieCodec.readFrom(e.wert)?.takeIf { it.candles.isNotEmpty() }?.let { adjustedDailySeries(if (key.endsWith("|D1")) Range.D1 else Range.W1, it) }
        if (serie == null) { st.removeEntry(key); return null }
        return e.t to serie
    }

    // Identifier of the venues from which the response of the day chart would arise now (home venue and remembered secondary listing); empty except in the day chart.
    fun expectedExchange(symbol: String, range: Range): String =
        if (range == Range.D1) app.tryfolio.engine.ChartStart.placeFor(dataSymbol(symbol), secondaryListing(symbol)) else ""

    // Price series from the cache without fetch, also beyond the period of validity (then frisch = false); null without entry.
    suspend fun storedSeries(symbol: String, range: Range): StandRegel.Gespeichert<Series>? {
        val key = "$symbol|${range.name}"
        val e = candleLock.withLock { candleCache[key] }?.takeIf { it.second.candles.isNotEmpty() } ?: candlesFromState(key) ?: return null
        val jetzt = System.currentTimeMillis()
        return StandRegel.Gespeichert(e.second, e.first, StandRegel.freshOne(e.first, seriesTtl(range), jetzt))
    }

    // Prices from the cache of the last start. They are only here and never in quotes: orders, purchases, alerts and
    // valuations calculate with quotes, i.e. only with prices of this session. A security disappears here as soon as its
    // fresh price is there.
    data class AltKurs(val quote: Quote, val abgerufen: Long)

    private val gemerkteKurse = MutableStateFlow<Map<String, AltKurs>>(emptyMap())
    val altKurse: StateFlow<Map<String, AltKurs>> =
        kotlinx.coroutines.flow.combine(_quotes, gemerkteKurse) { frisch, alt -> if (alt.isEmpty()) alt else alt.filterKeys { it !in frisch } }
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    private var letzteKurseSicherung = 0L

    private fun cacheQuotes(kurse: Map<String, Quote>, erzwingen: Boolean = false) {
        val st = kurseStand ?: return
        val jetzt = System.currentTimeMillis()
        // At most once a minute, since the prices come every few seconds; always when leaving the app
        if (!erzwingen && jetzt - letzteKurseSicherung < 60_000L) return
        letzteKurseSicherung = jetzt
        kurse.forEach { (k, q) ->
            if (q.price.isFinite() && q.price > 0) runCatching {
                st.writeOut(k, standJson.encodeToString(q), jetzt)
                // The type (ETF, crypto ...) of a security outside the catalog stays remembered with the price: otherwise without network an ETF shows as a stock
                if (Symbols.find(k) == null) Symbols.knownAssetType(k)?.let { art -> st.writeOut(app.tryfolio.engine.Runde12.assetTypeKey(k), art.name, jetzt) }
            }
        }
        scheduleStateSave()
    }

    // When leaving the app: store last prices and everything unwritten immediately, in the background (0.80)
    fun onAppPause() {
        if (kurseStand == null) return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { cacheQuotes(_quotes.value, erzwingen = true) }
            runCatching { Intradayspur.backUp() }
            saveStateNow()
        }
    }

    // Portfolio curve of the start page per range (0.80): schluessel belongs to the holdings, a purchase makes the entry unusable.
    // Reading is blocking (caller: background thread), remembering in the background.
    fun storedPortfolioCurve(zeitraum: Range, schluessel: String): Series? {
        val st = kerzenStand ?: return null
        val e = st.readFrom("depotkurve|${zeitraum.name}") ?: return null
        val serie = DepotKurveCodec.readFrom(e.wert, schluessel)
        if (serie == null) st.removeEntry("depotkurve|${zeitraum.name}")
        return serie
    }

    fun rememberPortfolioCurve(zeitraum: Range, schluessel: String, serie: Series) {
        val st = kerzenStand ?: return
        if (serie.candles.size < 2) return
        st.writeOut("depotkurve|${zeitraum.name}", DepotKurveCodec.encodeText(serie, schluessel))
        scheduleStateSave()
    }

    init {
        val st = kurseStand
        if (st != null) scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // Remembered types first: the page of a security reads them when opening, even without network
            runCatching { st.allOf().forEach { (k, e) -> app.tryfolio.engine.Runde12.parseAssetType(k, e.wert)?.let { (sym, art) -> Symbols.rememberAssetType(sym, art) } } }
            val geladen = runCatching {
                st.allOf().mapNotNull { (k, e) ->
                    runCatching { k to AltKurs(standJson.decodeFromString<Quote>(e.wert), e.t) }.getOrNull()
                        ?.takeIf { it.second.quote.price > 0 }
                }.toMap()
            }.getOrDefault(emptyMap())
            gemerkteKurse.value = geladen
        }
    }

    // App symbol -> data symbol (e.g. SAP.DE -> SAP.F); value equal to key = no redirection.
    private val alias = java.util.concurrent.ConcurrentHashMap<String, String>()

    // When the Frankfurt listing of a Xetra stock was last checked (ms).
    private val aliasZeit = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // Foreign stock -> German secondary listing (e.g. NOVO-B.CO -> NOV.F); empty = none found.
    private val zweit = java.util.concurrent.ConcurrentHashMap<String, ZweitEintrag>()
    private val zweitSuche = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val zweitJson = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class ZweitEintrag(val z: String, val t: Long)

    init {
        // Load remembered mappings; found ones are valid for 30 days, unsuccessful searches are repeated after one day
        runCatching {
            val f = zweitDatei?.takeIf { it.exists() } ?: return@runCatching
            zweit.putAll(zweitJson.decodeFromString<Map<String, ZweitEintrag>>(f.readText()))
        }
        // Secondary listings are price-checked listings of the same stock, so also the same for the logo
        zweit.forEach { (s, e) -> if (e.z.isNotEmpty()) Gleichwerte.connectStream(setOf(s, e.z), merken = false) }
    }

    // Listings of the same stock that Yahoo delivers without delay: at most two from Gleichwerte, not on
    // a German venue. Only for delayed securities and for securities with secondary listing, which would otherwise stand still.
    private fun freshSources(symbol: String): List<String> {
        val fam = Gleichwerte.familien.value[symbol] ?: return emptyList()
        val daten = dataSymbol(symbol)
        return fam.filter { it != symbol && it != daten && !Zweitnotiz.isDelayedSymbol(it) }.sorted().take(2)
    }

    // Last used fresher listing per security (ticker and raw price), for the day chart.
    private val frischGenutzt = java.util.concurrent.ConcurrentHashMap<String, Quote>()

    private fun applyFreshQuote(key: String, q: Quote, roh: Map<String, Quote>): Quote {
        val andere = freshSources(key).mapNotNull { m -> roh[m]?.let { r -> ExchangeRates.toEur(r, fx.value)?.let { r to it } } }
        if (andere.isEmpty()) { frischGenutzt.remove(key); return q }
        val neu = Zweitnotiz.freshestQuote(q, andere.map { it.second })
        val quelle = andere.firstOrNull { it.second.marketTime == neu.marketTime && neu !== q }?.first
        if (quelle != null) frischGenutzt[key] = quelle else frischGenutzt.remove(key)
        return neu
    }

    fun secondaryListing(symbol: String): String? = zweit[symbol]?.z?.takeIf { it.isNotEmpty() }

    private fun isSecondaryDue(symbol: String, now: Long): Boolean {
        if (!Zweitnotiz.needsSecondListing(symbol, Symbols.typeOf(symbol))) return false
        val e = zweit[symbol] ?: return true
        return now - e.t > Zweitnotiz.deadlineForListing(e.z)
    }

    // Search missing secondary listings in the background; eur are the home prices in EUR (for checking the price).
    private fun findSecondaryListings(symbols: List<String>, eur: Map<String, Quote>) {
        val now = System.currentTimeMillis()
        val offen = symbols.filter { isSecondaryDue(it, now) && eur[it] != null && zweitSuche.add(it) }
        if (offen.isEmpty()) return
        scope.launch {
            var geaendert = false
            try {
                for (s in offen) {
                    val heimat = eur[s] ?: continue
                    val begriff = Zweitnotiz.searchTerm(securityName(s, heimat.name) ?: s).ifBlank { s }
                    val treffer = runCatching { api.lookupAntwort(begriff) }.getOrNull()
                    // Without response (no network) remember nothing, try again at the next fetch
                    if (treffer.isNullOrEmpty()) continue
                    val gefunden = Zweitnotiz.chooseListing(treffer, heimat.price).orEmpty()
                    zweit[s] = ZweitEintrag(Zweitnotiz.keepPreviousListing(zweit[s]?.z.orEmpty(), gefunden), System.currentTimeMillis())
                    if (gefunden.isNotEmpty()) Gleichwerte.connectStream(setOf(s, gefunden), merken = false)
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
    // Wake-up call for the price loop and counter of network returns (pages then reload price and chart)
    private val wecken = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val _netz = MutableStateFlow(0)
    val netzZaehler: StateFlow<Int> = _netz.asStateFlow()
    // Currencies that a price of the app needed but did not find
    private val fxFehlt = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // The network is back: renew the sources' connections and error pauses, fetch exchange rates again (if any are missing), wake the price loop
    private fun onNetworkBack() {
        api.onNetworkRestored()
        // If a price was missing because of the outage, the fetch of exchange rates may run again immediately
        lastFxVersuch = 0L
        _error.value = null
        _netz.update { it + 1 }
        wecken.trySend(Unit)
        // Without a running loop (app in the background) this one fetch gets the prices
        if (pollJob?.isActive != true && tracked.value.isNotEmpty()) scope.launch(AbrufVorrangMarke) { runCatching { refresh() } }
    }

    private val netzHoerer: () -> Unit = { onNetworkBack() }

    init {
        NetzRueckkehr.addReturnListener(netzHoerer) { _error.value != null || api.isOffline() }
    }
    private var pollingInterval = 15_000L
    private var pollJob: kotlinx.coroutines.Job? = null

    fun track(symbols: Collection<String>) {
        if (symbols.isEmpty()) return
        tracked.update { it + symbols.filter { symbol -> symbol.isNotBlank() && !Symbols.isBondSymbol(symbol) } }
    }

    fun setTracked(symbols: Collection<String>) {
        tracked.value = symbols.filter { it.isNotBlank() && !Symbols.isBondSymbol(it) }.toSet()
    }

    fun dataSymbol(symbol: String): String = alias[symbol] ?: symbol

    // Starts the refresh loop. Outside trading hours a slow rate is enough.
    @Synchronized
    fun startPolling(intervalMs: Long = 15_000L) {
        val safeInterval = intervalMs.coerceIn(5_000L, 300_000L)
        if (pollJob?.isActive == true && pollingInterval == safeInterval) return
        pollJob?.cancel()
        pollingInterval = safeInterval
        // [0.81] With priority: the price loop does not hang behind secondary fetches of an open page
        pollJob = scope.launch(AbrufVorrangMarke) {
            while (isActive) {
                try { refresh() } catch (e: CancellationException) { throw e } catch (_: Exception) { _error.value = "UNREACHABLE" }
                val open = _quotes.value.isEmpty() || _quotes.value.values.any { it.isOpen || it.isExtendedHours || it.marketState == "UNKNOWN" }
                // A "network back" notice wakes the loop immediately; as long as the last fetch failed, it does not wait the long interval
                // With closed exchanges slower, but never so slow that a price for trading (Runde12.HANDEL_MAX_ALTER_MS) becomes outdated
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
            // Assign the Frankfurt listing to unchecked Xetra stocks. Without a hit again after half an hour,
            // because before the first Frankfurt volume in the morning the check comes out negative.
            val now = System.currentTimeMillis()
            val unresolved = symbols.filter {
                it.endsWith(".DE") && (!alias.containsKey(it) || (alias[it] == it && now - (aliasZeit[it] ?: 0L) > 30 * 60_000L))
            }
            val zweitSymbole = symbols.mapNotNull { secondaryListing(it) }
            val frischSymbole = symbols.flatMap { freshSources(it) }
            val request = (symbols.map { dataSymbol(it) } + symbols.filter { it.endsWith(".DE") && dataSymbol(it) != it } + unresolved.map { it.removeSuffix(".DE") + ".F" } + zweitSymbole + frischSymbole).distinct()
            val fetched = mutableMapOf<String, Quote>()
            // Yahoo does not like overlong symbol lists
            request.chunked(40).forEach { chunk -> fetched += api.quotes(chunk) }
            for (s in unresolved) {
                val xetra = fetched[s] ?: continue
                val fra = fetched[s.removeSuffix(".DE") + ".F"]
                // Frankfurt applies if it is traded there: volume today or a price of the last five days
                val aktiv = fra != null && (fra.volume > 0 || fra.marketTime > now - 5L * 86_400_000L)
                val neu = if (fra != null && aktiv && fra.price > 0 &&
                    abs(fra.price / xetra.price - 1.0) < 0.02 && fra.nativeCurrency == xetra.nativeCurrency) fra.symbol else s
                // [0.81] The fallback sources get the canonical symbol (.DE), only Yahoo asks for the alias
                alias[s]?.takeIf { it != s && it != neu }?.let { Symbolabbild.forgetAll(it) }
                alias[s] = neu
                Symbolabbild.rememberIt(neu, s)
                aliasZeit[s] = now
            }
            val bySymbol = symbols.mapNotNull { s -> (fetched[dataSymbol(s)] ?: fetched[s])?.let { s to Zweitnotiz.withMainVenue(it, if (dataSymbol(s) != s) fetched[s] else null).copy(symbol = s) } }.toMap()
            if (bySymbol.isEmpty()) {
                _error.value = "UNREACHABLE"
            } else {
                val heimat = bySymbol.mapNotNull { (key, quote) ->
                    ExchangeRates.toEur(quote, fx.value)?.let { key to it } ?: run { noteMissingFx(quote); null }
                }.toMap()
                // Outside the trading hours of the home venue the newer price of the German secondary listing applies
                val converted = heimat.mapValues { (key, q) ->
                    val z = secondaryListing(key)?.let { fetched[it] }?.let { ExchangeRates.toEur(it, fx.value) }
                    applyFreshQuote(key, Zweitnotiz.chooseValue(q, z), fetched)
                }
                findSecondaryListings(symbols, heimat)
                _error.value = when {
                    converted.size < bySymbol.size -> "FX_MISSING"
                    bySymbol.size < symbols.size -> "PARTIAL"
                    else -> null
                }
                _quotes.update { alt -> alt + converted.mapValues { (k, n) -> NasdaqNacht.applyTo(k, withStreamedPrice(alt[k], n)) } }
                cacheQuotes(converted)
                loadOvernight(converted)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _error.value = "UNREACHABLE"
        } finally {
            _loading.value = false
        }
    }

    // Reload a single security immediately, e.g. for the detail page.
    // [0.81] One fetch per security: whoever calls refreshOne for the same security while one is running (page, chart, order) shares its result.
    private val einzelAbrufe = GeteilteAbrufe<String, Quote?>(scope)

    // maxAlterMs: if the security's last price (fetch or price loop) is less than that long ago, it is returned without a new fetch.
    // 0 = always fetch (orders, price file). The page of a security asks with a few seconds, so that reopening does not fetch anything twice.
    suspend fun refreshOne(symbol: String, maxAlterMs: Long = 0L): Quote? {
        // The app's bonds have no exchange listing, their price comes from the yield curves
        if (Symbols.isBondSymbol(symbol)) return _quotes.value[symbol]
        if (maxAlterMs > 0) {
            _quotes.value[symbol]?.takeIf { System.currentTimeMillis() - it.updatedAt in 0 until maxAlterMs }?.let { return it }
        }
        return einzelAbrufe.fetchOrGet(symbol) { fetchSingleQuote(symbol) }
    }

    private suspend fun fetchSingleQuote(symbol: String): Quote? {
        ensureFxRates()
        val z = secondaryListing(symbol)
        val res = api.quotes((listOfNotNull(dataSymbol(symbol), z, symbol.takeIf { dataSymbol(symbol) != it && it.endsWith(".DE") }) + freshSources(symbol)).distinct())
        val q = res[dataSymbol(symbol)]?.let { Zweitnotiz.withMainVenue(it, if (dataSymbol(symbol) != symbol) res[symbol] else null) }?.copy(symbol = symbol) ?: return _quotes.value[symbol]
        val heimat = ExchangeRates.toEur(q, fx.value)
        if (heimat == null) {
            noteMissingFx(q)
            _error.value = "FX_MISSING"
            return null
        }
        val eur = applyFreshQuote(symbol, Zweitnotiz.chooseValue(heimat, z?.let { res[it] }?.let { ExchangeRates.toEur(it, fx.value) }), res)
        _quotes.update { alt -> alt + (symbol to NasdaqNacht.applyTo(symbol, withStreamedPrice(alt[symbol], eur))) }
        cacheQuotes(mapOf(symbol to eur))
        loadOvernight(mapOf(symbol to eur))
        findSecondaryListings(listOf(symbol), mapOf(symbol to heimat))
        return eur
    }

    // [0.81] Exchange rates for the page of a security: if rates are there (even older ones), the price does not wait for a running or
    // due fetch (21 pairs plus further sources, hourly); that runs in the background, the price loop fetches it anyway.
    // Only without any rate (first start) is it waited for.
    private suspend fun ensureFxRates() {
        // A table without dollar does not count as present (gold, currency pairs and US stocks calculate with it)
        if (fx.value.size > 1 && "USD" in fx.value) {
            if (System.currentTimeMillis() - lastFx >= 3_600_000L) scope.launch { runCatching { refreshFx() } }
            return
        }
        refreshFx()
    }

    private fun needsFxRefresh(): Boolean =
        app.tryfolio.engine.Runde11.shouldRefetchFx(fx.value, fxFehlt.toSet(), lastFx, lastFxVersuch, System.currentTimeMillis())

    private suspend fun refreshFx() {
        // Return without the lock if the rates are fresh: a running fetch holds nobody up
        if (!needsFxRefresh()) return
        // With priority: price and chart of every page wait for these rates
        withContext(AbrufVorrangMarke) { fetchFxRates() }
    }

    private suspend fun fetchFxRates() = fxLock.withLock {
        if (!needsFxRefresh()) return@withLock
        lastFxVersuch = System.currentTimeMillis()
        val pairs = listOf(
            "EURUSD=X", "EURGBP=X", "EURCHF=X", "EURJPY=X", "EURDKK=X", "EURSEK=X", "EURNOK=X", "EURCAD=X", "EURAUD=X", "EURHKD=X",
            // for the securities of the Entdecken pages from Asia, Eastern Europe and Latin America
            "EURKRW=X", "EURTWD=X", "EURINR=X", "EURSGD=X", "EURCNY=X", "EURPLN=X", "EURCZK=X", "EURHUF=X", "EURBRL=X", "EURMXN=X", "EURZAR=X", "EURILS=X", "EURNZD=X",
        )
        val res = api.quotes(pairs)
        // Rubles and other currencies of the further price sources (central bank fixing, free and without login)
        val extra = runCatching { api.externalExchangeRates() }.getOrDefault(emptyMap())
        if (res.isEmpty() && extra.isEmpty()) return@withLock
        val map = fx.value.toMutableMap()
        extra.forEach { (cur, v) -> if (v.isFinite() && v > 0) map[cur] = v }
        res.values.forEach { q ->
            val cur = q.symbol.removePrefix("EUR").removeSuffix("=X")
            if (cur.isNotEmpty() && q.price.isFinite() && q.price > 0) map[cur] = q.price
        }
        fx.value = map
        fxFehlt.removeAll { it in map }
        // Only a table with dollar counts as success; otherwise the next fetch tries again after one minute
        if (app.tryfolio.engine.Runde11.isFxComplete(map)) lastFx = System.currentTimeMillis()
    }

    @Volatile private var lastFxVersuch = 0L

    // A price could not be converted for lack of an exchange rate: remember the currency so that the fetch of rates is repeated
    private fun noteMissingFx(q: Quote) {
        ExchangeRates.baseCurrencyOf(q.nativeCurrency)?.let { fxFehlt.add(it) }
    }
    @Volatile private var lastFx = 0L

    private fun convert(raw: Series, rate: Double): Series =
        if (rate == 1.0) raw else raw.copy(candles = raw.candles.map {
            Candle(it.t, it.open / rate, it.high / rate, it.low / rate, it.close / rate, it.volume)
        })

    // Price history with short cache so that switching ranges stays smooth.
    // [0.83] vorab: for the day chart the series of the home venue as soon as it is there (without waiting for secondary listing and sister venues);
    // only a day after which no newer one can have started (ChartTag), never the previous day as today's state.
    suspend fun series(symbol: String, range: Range, vorab: ((Series) -> Unit)? = null): Series {
        if (Symbols.isBondSymbol(symbol)) return Series(emptyList())
        // Own intraday series from an import takes precedence (only 1T, 1W, 1M), in euros at today's rate like the series of the sources
        if (range.intraday) app.tryfolio.engine.ImportIntraday.seriesFor(symbol, range)?.let { (own, waehrung) ->
            ensureFxRates()
            return convert(own, ExchangeRates.rate(waehrung, fx.value) ?: 1.0)
        }
        val key = "$symbol|${range.name}"
        val ttl = seriesTtl(range)
        // In memory, otherwise in the saved state; both only apply within the period of validity
        val cached = candleLock.withLock {
            (candleCache[key] ?: candlesFromState(key)?.also { candleCache[key] = it })?.takeIf { (ts, data) ->
                System.currentTimeMillis() - ts < ttl && data.candles.isNotEmpty()
            }?.second
        }
        if (cached != null) return cached
        // [0.81] One fetch per series: volatility and historical volatility fetch the same yearly series at the same time
        return serienAbrufe.fetchOrGet(key) { fetchSeries(symbol, range, key, vorab) }
    }

    private val serienAbrufe = GeteilteAbrufe<String, Series>(scope)

    // [0.86] Network error at the home venue in the day chart: the course comes from the secondary venues and is thin. After vorlaeufigMs the app asks the
    // home venue again, at most HEIMAT_VERSUCHE times per security and session (no repeating on HTTP errors like 403 and 429, which are not
    // network errors). If it succeeds, serieNeu reports the security, the page only swaps the line (same axis).
    private val heimatVersuche = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val vorlaeufigeReihen: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val _serieNeu = MutableStateFlow(0 to "")
    val serieNeu: StateFlow<Pair<Int, String>> = _serieNeu.asStateFlow()

    private fun backfillHomeSeries(symbol: String, range: Range) {
        val n = heimatVersuche.merge(symbol, 1, Int::plus) ?: 1
        if (n > HEIMAT_VERSUCHE) return
        scope.launch {
            delay(vorlaeufigMs + 500L)
            val neu = runCatching { series(symbol, range) }.getOrNull() ?: return@launch
            // This time the fetch was complete (not provisional again): the page swaps the line
            if (neu.candles.isNotEmpty() && "$symbol|${range.name}" !in vorlaeufigeReihen) _serieNeu.update { it.first + 1 to symbol }
        }
    }

    // [0.81] Price, main series, secondary listing with sisters and freshness source run at the same time instead of one after another (before up to four rounds
    // in the day chart; without a remembered price the chart also first waited for the whole price fetch). Mixing happens afterwards as before, once.
    private suspend fun fetchSeries(symbol: String, range: Range, key: String, vorab: ((Series) -> Unit)? = null): Series = kotlinx.coroutines.coroutineScope {
        val abrufStart = System.currentTimeMillis()
        val kursA = async { _quotes.value[symbol] ?: refreshOne(symbol) }
        // [0.86] A Xetra stock with Frankfurt alias (.F): Yahoo carries Frankfurt in the day chart with a dozen prices (Siemens 21, SAP 27 against 226 on Xetra),
        // a line of few points with long straight segments. The day chart takes Xetra as home venue and Frankfurt as secondary listing for the time before and after.
        val aliasPlatz = if (range == Range.D1 && symbol.endsWith(".DE")) dataSymbol(symbol).takeIf { it != symbol && it.endsWith(".F") } else null
        val heimatSymbol = if (aliasPlatz != null) symbol else dataSymbol(symbol)
        // All other ranges: Xetra is the main venue, Frankfurt only as fallback if Xetra stays empty (no second fetch on success)
        val aliasRueckfall = range != Range.D1 && symbol.endsWith(".DE") && dataSymbol(symbol).let { it != symbol && it.endsWith(".F") }
        val rohA = async {
            if (!aliasRueckfall) api.candles(heimatSymbol, range.yahooRange, range.yahooInterval)
            else api.candles(symbol, range.yahooRange, range.yahooInterval).let { x ->
                if (x.candles.isNotEmpty()) x else api.candles(dataSymbol(symbol), range.yahooRange, range.yahooInterval)
            }
        }
        val z = if (range == Range.D1) secondaryListing(symbol) else null
        val zweitSymbol = z ?: aliasPlatz
        val zweitA = zweitSymbol?.let { zz ->
            async {
                val roh = api.candles(zz, range.yahooRange, range.yahooInterval)
                // Fill gaps with real prices: the same stock on the other German trading venues (0.77)
                val weitere = kotlinx.coroutines.coroutineScope {
                    Zweitnotiz.siblingListings(zz).filter { it != symbol }.map { s -> async { runCatching { api.candles(s, range.yahooRange, range.yahooInterval).candles }.getOrNull() } }.awaitAll()
                }.filterNotNull()
                roh to weitere
            }
        }
        // Delayed listing: known if the price was already there; otherwise only after the price fetch
        val f0 = if (range == Range.D1) frischGenutzt[symbol] else null
        val frischA = f0?.let { ff -> async { runCatching { api.candles(ff.symbol, range.yahooRange, range.yahooInterval) } } }
        fun cancelIt() { rohA.cancel(); zweitA?.cancel(); frischA?.cancel() }
        val quote = try { kursA.await() } catch (e: Exception) { cancelIt(); throw e }
        if (quote == null) { cancelIt(); return@coroutineScope Series(emptyList()) }
        ensureFxRates()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value)
        if (rate == null) { cancelIt(); return@coroutineScope Series(emptyList()) }
        val raw = rohA.await()
        // [0.86] Home venue in the day chart without response due to a network error: the course from the secondary venues only counts as provisional
        val heimatNetzfehler = range == Range.D1 && raw.candles.isEmpty() && api.hadNetworkErrorFor(heimatSymbol, abrufStart)
        val valid = raw.candles.filter { it.close.isFinite() && it.close > 0 }
        // Single wrong prices, especially after hours, otherwise produce vertical spikes in price and portfolio curve.
        val heimat = convert(raw.copy(candles = if (range.intraday) Ticks.despike(valid) else valid), rate)
        // Preliminary only as long as the home venue trades regularly and leads (ChartStart.showsPreview): otherwise the German listing often leads with
        // a different level, different density and different time axis, and the preliminary series would jump when the final one arrives.
        if (vorab != null && range == Range.D1 && (zweitA != null || frischA != null) && heimat.candles.isNotEmpty() &&
            app.tryfolio.engine.ChartStart.isHomeTrading(quote.marketState, quote.secondaryExchange) &&
            !app.tryfolio.engine.ChartTag.isNewDayPossible(heimat, System.currentTimeMillis(), MarketHours.zone)) runCatching { vorab(adjustedDailySeries(range, heimat)) }
        // Day chart: the German secondary listing supplements the time before the opening and after the close of the home venue
        val gemischt = if (zweitA == null) heimat else {
            val (roh, weitere) = zweitA.await()
            val zweitKerzen = Ticks.despike(Ticks.despike(Zweitnotiz.uniteCandles(roh.candles, weitere)), Zweitnotiz.PLATZ_SPITZE, Zweitnotiz.PLATZ_SPITZE_ABSTAND)
            Zweitnotiz.interpolateBounds(heimat, roh.copy(candles = zweitKerzen), MarketHours.zone)
        }
        val f = if (range == Range.D1) frischGenutzt[symbol] else null
        val data = if (f == null) gemischt else runCatching {
            val fr = ExchangeRates.rate(f.nativeCurrency, fx.value) ?: return@runCatching gemischt
            val roh = (if (frischA != null && f0?.symbol == f.symbol) frischA.await().getOrThrow() else api.candles(f.symbol, range.yahooRange, range.yahooInterval))
            val kerzen = Ticks.despike(roh.candles.filter { it.close.isFinite() && it.close > 0 })
            Zweitnotiz.interpolateBounds(gemischt, convert(roh.copy(candles = kerzen), fr), MarketHours.zone)
        }.getOrDefault(gemischt)
        if (frischA != null && f == null) frischA.cancel()
        // The day chart remembers from which venues it arose: when saved, the page only shows it if the expected response has the same ones
        val bereinigt = adjustedDailySeries(range, data)
        val ergebnis = if (range == Range.D1) bereinigt.copy(platz = app.tryfolio.engine.ChartStart.placeFor(dataSymbol(symbol), z)) else bereinigt
        if (heimatNetzfehler && ergebnis.candles.isNotEmpty()) {
            // Provisional: only briefly in memory (expires after vorlaeufigMs), never as saved state; the main venue is caught up
            candleLock.withLock { cacheCandles(key, ergebnis, System.currentTimeMillis() - (seriesTtl(range) - vorlaeufigMs)) }
            vorlaeufigeReihen += key
            backfillHomeSeries(symbol, range)
            return@coroutineScope ergebnis
        }
        vorlaeufigeReihen -= key
        candleLock.withLock { cacheCandles(key, ergebnis) }
        if (ergebnis.candles.isNotEmpty()) kerzenStand?.let { runCatching { it.writeOut(key, SerieCodec.encodeText(ergebnis)) }; scheduleStateSave() }
        ergebnis
    }

    suspend fun candles(symbol: String, range: Range): List<Candle> = series(symbol, range).candles

    // [0.78] 5-minute candles of the main session over about 60 days in trading currency, for the intraday review.
    // One fetch per security and calendar day, afterwards from the cache.
    suspend fun intraday5m(symbol: String): List<Candle> {
        val key = "$symbol|INTRA5"
        val heute = MarketHours.dayStart(System.currentTimeMillis())
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> MarketHours.dayStart(ts) == heute && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val raw = api.candles(dataSymbol(symbol), "60d", "5m", prePost = false)
        val data = Series(raw.candles.filter { it.close.isFinite() && it.close > 0 })
        if (data.candles.isNotEmpty()) candleLock.withLock { cacheCandles(key, data) }
        return data.candles
    }

    // Price history for a freely chosen period, von to bis in milliseconds, in EUR.
    suspend fun periodFor(symbol: String, von: Long, bis: Long): Series {
        val key = "$symbol|Z|$von|$bis"
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> app.tryfolio.engine.Zeitgrenzen.freshOne(ts, app.tryfolio.engine.Zeitgrenzen.ZEITRAUM_MS, System.currentTimeMillis()) && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return Series(emptyList())
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return Series(emptyList())
        val jetzt = System.currentTimeMillis()
        val imFenster: (Candle) -> Boolean = { it.t in von..bis && it.close.isFinite() && it.close > 0 }
        val intervall = Zeitraum.intervalOf(von, bis, jetzt)
        val gueltig = api.candlesBetween(dataSymbol(symbol), von / 1000, bis / 1000, intervall).candles.filter(imFenster)
        val data = convert(Series(if (Zeitraum.intraday(intervall)) Ticks.despike(gueltig) else gueltig), rate)
        candleLock.withLock { cacheCandles(key, data) }
        return data
    }

    // Candles in EUR at today's exchange rate from von to bis (ms) with fixed interval, one fetch without cache:
    // for orders and savings plans that are caught up after a pause of the app. Empty if nothing comes.
    suspend fun candlesInRange(symbol: String, von: Long, bis: Long, intervall: String): List<Candle> {
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        val gueltig = api.candlesBetween(dataSymbol(symbol), von / 1000, bis / 1000 + 1, intervall).candles
            .filter { it.t in von..bis && it.close.isFinite() && it.close > 0 }
        return convert(Series(if (Zeitraum.intraday(intervall)) Ticks.despike(gueltig) else gueltig), rate).candles
    }

    private val fxVerlaufLock = Mutex()
    private val fxVerlaufFehler = HashMap<String, Long>()

    // Daily closing prices of the pair EUR<waehrung>=X (units per euro) of the last ten years, cached for six hours,
    // only one fetch per currency. Empty if Yahoo delivers nothing; a failure is not repeated for ten minutes.
    suspend fun historyOfExchangeRate(waehrung: String): List<Candle> = fxVerlaufLock.withLock {
        val key = "EUR$waehrung=X|FXH"
        val jetzt = System.currentTimeMillis()
        candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> app.tryfolio.engine.Zeitgrenzen.freshOne(ts, app.tryfolio.engine.Zeitgrenzen.TAGESKERZEN_MS, jetzt) && data.candles.isNotEmpty() }?.second?.candles
        }?.let { return@withLock it }
        // After a failure or without response the last state applies, even expired (stale allowed)
        suspend fun oldOne() = candleLock.withLock { candleCache[key]?.second?.candles.orEmpty() }
        if (jetzt - (fxVerlaufFehler[waehrung] ?: 0L) < app.tryfolio.engine.Zeitgrenzen.FEHLER_PAUSE_MS) return@withLock oldOne()
        val roh = runCatching { api.candles("EUR$waehrung=X", "10y", "1d", prePost = false) }.getOrNull()
        val data = roh?.copy(candles = roh.candles.filter { it.close.isFinite() && it.close > 0 })
        if (data == null || data.candles.size < 2) { fxVerlaufFehler[waehrung] = jetzt; return@withLock oldOne() }
        candleLock.withLock { cacheCandles(key, data) }
        data.candles
    }

    // Bring candles of a security that are in euros at today's rate (series, daily) to the exchange rate of the respective
    // day, as the bookings carry it too (purchase in euros at the rate of that time). For course and breakdown of the
    // portfolio. Euro stocks, the day chart and missing exchange rate history stay unchanged.
    suspend fun withHistoricalRates(symbol: String, kerzen: List<Candle>): List<Candle> {
        if (kerzen.isEmpty()) return kerzen
        val waehrung = ExchangeRates.baseCurrencyOf(_quotes.value[symbol]?.nativeCurrency.orEmpty()) ?: return kerzen
        val heute = fx.value[waehrung] ?: return kerzen
        val verlauf = historyOfExchangeRate(waehrung)
        return ExchangeRates.withDailyRate(kerzen, heute, verlauf)
    }

    suspend fun withHistoricalRates(symbol: String, serie: Series, range: Range): Series =
        if (range == Range.D1) serie else serie.copy(candles = withHistoricalRates(symbol, serie.candles))

    // Daily closing prices over up to ten years in EUR, for the purchase price on import. Cached for a long time,
    // because the past does not change.
    suspend fun daily(symbol: String): List<Candle> {
        val key = "$symbol|DAILY"
        validSeries(key, app.tryfolio.engine.Zeitgrenzen.TAGESKERZEN_MS)?.let { return it.candles }
        // Without response the last state applies, even expired
        suspend fun oldOne() = validSeries(key, app.tryfolio.engine.Zeitgrenzen.TAGESKERZEN_MS, veraltetErlaubt = true)?.candles.orEmpty()
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return oldOne()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return oldOne()
        val raw = api.candles(symbol, "10y", "1d", prePost = false)
        val data = convert(raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 }), rate)
        if (data.candles.isEmpty() || data.nurLokal) return oldOne().ifEmpty { data.candles }
        cacheSeries(key, data)
        return data.candles
    }

    // All daily closing prices since the start of the listing in trading currency (for Apple since 1980), for the long-term
    // hit record of the indicators. With range=max Yahoo only delivers monthly candles, hence via period1=0. Cached for one
    // day, because the past does not change.
    suspend fun totalReturnHistory(symbol: String): List<Candle> {
        val key = "$symbol|GESAMT"
        validSeries(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, auchDatei = true)?.let { return it.candles }
        // Even after an error the older saved series applies, not only after an empty response
        val raw = rethrowCancellation { api.candlesBetween(symbol, 0L, System.currentTimeMillis() / 1000) }.getOrElse { Series(emptyList()) }
        val data = raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 })
        // Only the recording on the device (no source answered): the saved long series stays, nothing is remembered
        if (data.candles.isEmpty() || data.nurLokal) return validSeries(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, veraltetErlaubt = true, auchDatei = true)?.candles?.takeIf { it.isNotEmpty() } ?: data.candles
        cacheSeries(key, data, auchDatei = true)
        return data.candles
    }

    // Daily closing prices of an index from the end of 1927 in trading currency (S&P 500 since 1928), for reviews over the whole 20th
    // century: with period1=0 totalReturnHistory only starts in 1970. Cached for one day; empty without response.
    suspend fun longIndexHistory(symbol: String): List<Candle> {
        val key = "$symbol|LANG"
        validSeries(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, auchDatei = true)?.let { return it.candles }
        // Even after an error the older saved series applies, not only after an empty response
        val raw = rethrowCancellation { api.candlesBetween(symbol, INDEX_AB_SEK, System.currentTimeMillis() / 1000) }.getOrElse { Series(emptyList()) }
        val data = raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 })
        // Only the recording on the device (no source answered): the saved long series stays, nothing is remembered
        if (data.candles.isEmpty() || data.nurLokal) return validSeries(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, veraltetErlaubt = true, auchDatei = true)?.candles?.takeIf { it.isNotEmpty() } ?: data.candles
        cacheSeries(key, data, auchDatei = true)
        return data.candles
    }

    // Like totalReturnHistory, but in euros at today's rate (like daily). Cached for one day, empty without price
    // or exchange rate.
    suspend fun fullHistoryEur(symbol: String): List<Candle> {
        val key = "$symbol|GESAMTEUR"
        validSeries(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS)?.let { return it.candles }
        suspend fun oldOne() = validSeries(key, app.tryfolio.engine.Zeitgrenzen.GESAMTREIHE_MS, veraltetErlaubt = true)?.candles.orEmpty()
        val roh = totalReturnHistory(symbol)
        if (roh.isEmpty()) return oldOne()
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return oldOne()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return oldOne()
        val data = convert(Series(roh), rate)
        cacheSeries(key, data)
        return data.candles
    }

    // All dividends since the start of the listing in euros per share (at today's exchange rate), matching fullHistoryEur.
    suspend fun fullDividends(symbol: String): List<MarketApi.DividendEvent> {
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        return api.allDividends(symbol, System.currentTimeMillis() / 1000).map { if (rate == 1.0) it else it.copy(amount = it.amount / rate) }
    }

    // Like fullDividends, but in trading currency without conversion, matching totalReturnHistory (review Top 20).
    suspend fun fullDividendsNative(symbol: String, interval: String = "1d"): List<MarketApi.DividendEvent> =
        api.allDividends(symbol, System.currentTimeMillis() / 1000, interval)

    // Total return of a security in trading currency since the start of the listing (leverage simulator): the prices of the whole history with
    // dividends reinvested on the ex date (HebelSimulator.gesamtrendite). If the whole history is missing, the daily series of the last
    // ten years without dividends applies (its prices are trading currency times a fixed factor, so the returns are those of the trading currency).
    // mitDividenden false for indices whose series already is the total return. Cached for twelve hours.
    suspend fun leveragePrices(symbol: String, mitDividenden: Boolean = true): List<Candle> {
        var voll = false
        return totalReturnLine(
            "$symbol|HEBEL" + if (mitDividenden) "" else "I", app.tryfolio.engine.Zeitgrenzen.GESAMTRENDITE_MS, symbol,
            { totalReturnHistory(symbol).also { voll = it.isNotEmpty() }.ifEmpty { daily(symbol) } },
            if (mitDividenden) ({ if (voll) fullDividendsNative(symbol) else emptyList() }) else null,
        ).let { if (it.size >= 2) it else emptyList() }
    }

    // Shared cache of the total return series (price with dividends reinvested on the ex date, engine/Gesamtrendite).
    // kerzen and dividenden must be in the same currency and at the same conversion rate. It is an index from the first price,
    // not a price: where a price, high or low is needed, the price series stays. Without a dividend source (null), for securities that
    // cannot pay any (crypto, currencies, indices, commodities) and on a fetch error the price series applies, a cancellation
    // passes through. A response without dividends and an error are only remembered for 30 minutes, so that a network error does not count
    // as „keine Dividenden“ (no dividends) for hours.
    private suspend fun totalReturnLine(
        key: String, haltbar: Long, symbol: String,
        kerzen: suspend () -> List<Candle>, dividenden: (suspend () -> List<MarketApi.DividendEvent>)?,
    ): List<Candle> {
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> System.currentTimeMillis() - ts < haltbar && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val roh = kerzen()
        if (roh.size < 2 || dividenden == null || !app.tryfolio.engine.Gesamtrendite.paysDividends(Symbols.typeOf(symbol))) {
            return app.tryfolio.engine.Gesamtrendite.seriesOf(roh, emptyList())
        }
        if (System.currentTimeMillis() - (ohneDividenden[key] ?: 0L) < 30 * 60_000L) return app.tryfolio.engine.Gesamtrendite.seriesOf(roh, emptyList())
        val divs = try { dividenden() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
            ohneDividenden[key] = System.currentTimeMillis()
            return app.tryfolio.engine.Gesamtrendite.seriesOf(roh, emptyList())
        }
        if (divs.isEmpty()) {
            ohneDividenden[key] = System.currentTimeMillis()
            return app.tryfolio.engine.Gesamtrendite.seriesOf(roh, emptyList())
        }
        val data = Series(app.tryfolio.engine.Gesamtrendite.seriesOf(roh, divs.map { it.exDate to it.amount }))
        if (data.candles.size >= 2) candleLock.withLock { cacheCandles(key, data) }
        return data.candles
    }

    private val ohneDividenden = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // Daily closing prices up to ten years in EUR (like daily) with reinvested dividends (dividendHistory, EUR at the same rate):
    // for every return, volatility and every drawdown of a security over time. Cached for six hours.
    suspend fun dailyTotalReturn(symbol: String): List<Candle> =
        totalReturnLine("$symbol|DAILYTR", 6 * 3_600_000L, symbol, { daily(symbol) }, { dividendHistory(symbol) })

    // Like earlyDaily (1999 to at least the end of 2016, EUR) with reinvested dividends (fullDividends, EUR): for the earlier crises.
    suspend fun earlyTotalReturn(symbol: String): List<Candle> =
        totalReturnLine("$symbol|EARLYTR", 12 * 3_600_000L, symbol, { earlyDaily(symbol) }, { fullDividends(symbol) })

    // Like dailyNative (six years, trading currency) with reinvested dividends (in trading currency).
    suspend fun nativeTotalReturn(symbol: String): List<Candle> =
        totalReturnLine("$symbol|NATIVTR", 6 * 3_600_000L, symbol, { dailyNative(symbol) }, { fullDividendsNative(symbol) })

    // Trading currency of a security (code like USD, EUR, GBp) from its price, null without price.
    suspend fun tradingCurrency(symbol: String): String? = (_quotes.value[symbol] ?: refreshOne(symbol))?.nativeCurrency?.takeIf { it.isNotBlank() }

    // Distribution and history of analyst ratings (5.92), without cache.
    suspend fun analystSituation(symbol: String): MarketApi.Analystenverlauf? = api.analystSituation(dataSymbol(symbol))

    // Largest institutional holders of a stock (5.93), without cache.
    suspend fun holdersOf(symbol: String): Halter.Daten? = api.holdersOf(dataSymbol(symbol))

    // Daily closing prices for up to 20 securities in one query, without cache.
    suspend fun closingPrices(symbols: List<String>, range: String, interval: String = "1d"): Map<String, List<Candle>> = api.closingPrices(symbols, range, interval)

    suspend fun apeWisdom(filter: String = "all-stocks"): List<MarketApi.Erwaehnung> = api.apeWisdom(filter)
    suspend fun trending(region: String): List<String> = api.trending(region)
    suspend fun screener(id: String): List<String> = api.screener(id)
    suspend fun wikiPageViews(sprache: String, artikel: String): List<Int> = api.wikiPageViews(sprache, artikel)

    // Daily closing prices in trading currency without conversion, e.g. for portfolio histories in copytrading and EURUSD=X.
    // Six years, cached for six hours. Needs no price from the price list.
    suspend fun dailyNative(symbol: String): List<Candle> {
        val key = "$symbol|NATIV"
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> System.currentTimeMillis() - ts < app.tryfolio.engine.Zeitgrenzen.TAGESKERZEN_MS && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val raw = api.candles(symbol, "6y", "1d", prePost = false)
        val data = raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 })
        if (data.candles.isNotEmpty()) candleLock.withLock { cacheCandles(key, data) }
        return data.candles
    }

    // Daily closing prices from December 1999 to at least the end of 2016, in EUR at today's exchange rate (changes
    // in percent thus stay those of the trading currency). For the crash test with the crises before the daily series (daily,
    // rolling ten years) and their recovery; the end moves along so that both series always overlap
    // (PortfolioTools.earlyEnd). Cached for half a day.
    suspend fun earlyDaily(symbol: String): List<Candle> {
        val key = "$symbol|EARLY"
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> System.currentTimeMillis() - ts < app.tryfolio.engine.Zeitgrenzen.GESAMTRENDITE_MS && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        val raw = api.candlesBetween(symbol, EARLY_FROM, app.tryfolio.engine.PortfolioTools.earlyEnd(System.currentTimeMillis()) / 1000L)
        val data = convert(raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 }), rate)
        if (data.candles.isNotEmpty()) candleLock.withLock { cacheCandles(key, data) }
        return data.candles
    }

    // [0.72] Monthly closing prices since the end of 2014 in trading currency (one query instead of thousands of daily prices), for the
    // savings plan review. The timestamp of a monthly candle is the start of the month, the close the month's level.
    // Cached for twelve hours.
    suspend fun monthlyPrices(symbol: String): List<Candle> {
        val key = "$symbol|MONAT"
        val cached = candleLock.withLock {
            candleCache[key]?.takeIf { (ts, data) -> System.currentTimeMillis() - ts < app.tryfolio.engine.Zeitgrenzen.GESAMTRENDITE_MS && data.candles.isNotEmpty() }?.second
        }
        if (cached != null) return cached.candles
        val raw = api.candlesBetween(symbol, MONAT_AB, System.currentTimeMillis() / 1000L, interval = "1mo")
        val data = raw.copy(candles = raw.candles.filter { it.close.isFinite() && it.close > 0 })
        if (data.candles.isNotEmpty()) candleLock.withLock { cacheCandles(key, data) }
        return data.candles
    }

    // Holdings of a fund (ETF look-through); null without data.
    suspend fun etfHoldings(symbol: String): app.tryfolio.engine.Durchschau.Bestand? = api.etfHoldings(symbol)

    suspend fun etfProfil(symbol: String): MarketApi.EtfProfilAntwort = api.etfProfil(symbol)

    suspend fun etfTop(symbol: String): MarketApi.EtfTop = api.etfTop(symbol)

    // Stock splits of the last ten years; null if Yahoo does not answer.
    suspend fun splits(symbol: String, bereich: String = "10y"): List<app.tryfolio.engine.Splits.Split>? = api.splits(symbol, bereich)

    // Dividend dates in EUR per share (Yahoo range, otherwise one year).
    suspend fun dividends(symbol: String, range: String = "1y"): List<MarketApi.DividendEvent> {
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        return api.dividends(symbol, range).map { if (rate == 1.0) it else it.copy(amount = it.amount / rate) }
    }

    // Dividends of the whole history in EUR per share (at today's exchange rate). [0.90] Before only ten years: "years increased in a row" stayed
    // stuck at the number of years of the query (Apple 8 instead of 14). The grid 1mo keeps the data volume small, the dates are independent of it.
    suspend fun dividendHistory(symbol: String): List<MarketApi.DividendEvent> {
        val quote = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        refreshFx()
        val rate = ExchangeRates.rate(quote.nativeCurrency, fx.value) ?: return emptyList()
        val voll = api.allDividends(symbol, System.currentTimeMillis() / 1000, "1mo").ifEmpty { api.dividends(symbol, "10y") }
        return voll.map { if (rate == 1.0) it else it.copy(amount = it.amount / rate) }
    }

    private val snapshotCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Quote>>()

    // [0.81] Follow-up for lists (Entdecken, heatmap): securities without response of the batch query ask the chain of the detail page individually,
    // at most HOECHSTENS_NACHTRAG per call and in the background. Each security is not asked again for ten minutes after one attempt.
    // Afterwards nachtrag counts up so that lists re-read their prices from the cache.
    private val nachgefragt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val _nachtrag = MutableStateFlow(0)
    val nachtrag: StateFlow<Int> = _nachtrag

    private fun backfillQuotes(fehlt: List<String>, ablegen: (String, Quote) -> Unit) {
        val jetzt = System.currentTimeMillis()
        val dran = fehlt.filter { !Symbols.isBondSymbol(it) && !KursQuellen.isExternalSymbol(it) && jetzt - (nachgefragt[it] ?: 0L) > 10 * 60_000L }.take(HOECHSTENS_NACHTRAG)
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

    // Prices for long lists of the Entdecken pages: one batch query per
    // hundred securities, cached for five minutes. Continuously watched securities are fresher and take precedence.
    // Without batch query (no crumb) it stays with the watched securities.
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
                // [0.81] What the batch query did not deliver is fetched by the same chain as the detail page (at most 20 per list, in the background)
                backfillQuotes(missing.filter { it !in out }) { sym, q ->
                    val eur = ExchangeRates.toEur(q, fx.value) ?: return@backfillQuotes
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

    // Prices in the national currency of the listing, without conversion (for percentage changes, e.g. the leading indices of the
    // globe): one batch query, cached for five minutes. Missing values are also missing in the result.
    // nurSammel: without individual fetch of missing securities (long lists such as the heatmap of a fund)
    suspend fun rawQuotes(symbols: Collection<String>, maxAgeMs: Long = 5 * 60_000L, nurSammel: Boolean = false): Map<String, Quote> {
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
                if (nurSammel) backfillQuotes(fehlt.filter { it !in out }) { sym, q ->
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

    // US listing per symbol with time ("" = none found): hits are valid for one day, „none“ for 30 minutes.
    // An empty hit list (network error, block) is not remembered.
    private val usNotizen = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    private fun usListing(symbol: String): String? {
        val e = usNotizen[symbol] ?: return null
        val dauer = if (e.second.isEmpty()) 30 * 60_000L else 24 * 3_600_000L
        if (System.currentTimeMillis() - e.first < dauer) return e.second
        usNotizen.remove(symbol, e)
        return null
    }

    // Name of a security for name searches: the catalog name, otherwise that of a known equivalent listing, otherwise
    // kursName or the Yahoo name from the price.
    private fun securityName(symbol: String, kursName: String? = null): String? {
        Symbols.find(symbol)?.name?.let { return it }
        Gleichwerte.familien.value[symbol]?.firstNotNullOfOrNull { Symbols.find(it)?.name }?.let { return it }
        val name = kursName ?: _quotes.value[symbol]?.name ?: return null
        return name.takeIf { it.isNotEmpty() && it != symbol }
    }

    // Ticker under which there can be US options: the own one for US stocks, otherwise the US listing of the same
    // company (e.g. SAP for SAP.DE or NVO for Novo Nordisk), searched by name (5.94). Hits are valid
    // for one day, „none“ for 30 minutes; without a name or on network error nothing is remembered.
    private suspend fun optionsTicker(symbol: String): String? {
        val key = dataSymbol(symbol)
        if (hasUsOptions(key)) return key
        // Only stocks have a US listing of the same company; indices, funds, crypto and commodities do not
        if (!shouldSearchUsListing(symbol)) return null
        usListing(symbol)?.let { return it.ifEmpty { null } }
        val name = securityName(symbol)
            ?: try { refreshOne(symbol)?.name } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (name.isNullOrEmpty() || name == symbol) return null
        // Ask each search term in turn; without response (network error) remember nothing, only once all
        // have been answered and none fits, „none“
        val gefunden = Zweitnotiz.searchUsListing(name) {
            try { api.lookupAntwort(it) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
        if (gefunden == null) return null
        usNotizen[symbol] = System.currentTimeMillis() to gefunden
        return gefunden.ifEmpty { null }
    }

    private fun shouldSearchUsListing(symbol: String): Boolean = Symbols.typeOf(symbol) == app.tryfolio.data.AssetType.STOCK

    // Long/short distribution from options volume (calls = long, puts = short), cached for 30 minutes.
    // US exchanges first; foreign stocks take their US listing. If the security has no options there, the
    // volume of the stock options on Euronext applies, found via the ISIN (0.76). A network error is not
    // remembered, a genuine empty response is.
    suspend fun optionVolumes(symbol: String, isin: String = ""): MarketApi.OptionVolumes? {
        usOptionVolumes(symbol)?.let { return it }
        val eigen = dataSymbol(symbol)
        return when {
            HkexOptionen.code(eigen) != null -> hkexVolumes(symbol)
            TaifexOptionen.code(eigen) != null -> taifexVolumes(eigen)
            JpxOptionen.code(eigen) != null -> jpxVolumes(eigen)
            lacksOptionSource(eigen) -> null
            else -> euronextVolumes(symbol, isin) ?: eurexVolumes(symbol, isin)
        }
    }

    // Exchanges for which there is no free source with calls and puts per stock (Korea: KRX requires a login;
    // India: the NSE prohibits automated fetching, the BSE has practically no volume in stock options).
    private fun lacksOptionSource(yahooSymbol: String): Boolean {
        val s = yahooSymbol.uppercase()
        return s.endsWith(".KS") || s.endsWith(".KQ") || s.endsWith(".NS") || s.endsWith(".BO")
    }

    private suspend fun usOptionVolumes(symbol: String): MarketApi.OptionVolumes? {
        val key = optionsTicker(symbol) ?: return null
        val now = System.currentTimeMillis()
        optionCache[key]?.let { (t, v) -> if (now - t < 30 * 60_000L) return v }
        val v = try { api.optionVolumes(key) } catch (e: CancellationException) { throw e } catch (_: Exception) {
            // Without response from the first source the volume of the Nasdaq chain counts (nothing is remembered if it is missing too)
            val n = nasdaqChainOnly(symbol, key)?.second?.let { k -> app.tryfolio.engine.Optionsanalyse.revenueOf(k) }?.takeIf { it.gesamt > 0 }
                ?.let { MarketApi.OptionVolumes(it.calls, it.puts, it.tag) } ?: return null
            optionCache[key] = now to n
            return n
        }
        optionCache[key] = now to v
        return v
    }

    // Class of the Euronext stock options per ISIN with time (null = none): hits and „none“ are valid for six hours.
    private val euronextKlassen = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, app.tryfolio.engine.EuronextOptionen.Klasse?>>()
    private val euronextCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, MarketApi.OptionVolumes?>>()
    // Last volume with a hit: Euronext counts the daily volume anew from the start of trading, before that yesterday's stays.
    private val euronextLetzte = java.util.concurrent.ConcurrentHashMap<String, MarketApi.OptionVolumes>()

    private val hkexCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, MarketApi.OptionVolumes?>>()

    // Stocks from Hong Kong: options volume of the latest HKEX report day (today, otherwise up to five days back).
    // A network error is not remembered; if the underlying is missing in the report, it has no options.
    private suspend fun hkexVolumes(symbol: String): MarketApi.OptionVolumes? {
        val code = HkexOptionen.code(dataSymbol(symbol)) ?: return null
        val now = System.currentTimeMillis()
        hkexCache[code]?.let { (t, v) -> if (now - t < 30 * 60_000L) return v }
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Hong_Kong"))
        for (n in 0 until HkexOptionen.TAGE) {
            val tag = heute.minusDays(n.toLong())
            val a = try { api.hkexReport(tag.year, tag.monthValue, tag.dayOfMonth) } catch (e: CancellationException) { throw e } catch (_: Exception) { return null }
            if (a.code == 0) return null
            if (!a.ok) continue
            val summen = HkexOptionen.readFrom(a.text.orEmpty(), code)
            val v = summen?.takeIf { it.first + it.second >= HkexOptionen.MINDESTUMSATZ }?.let { MarketApi.OptionVolumes(it.first, it.second, now, MarketApi.Herkunft.HKEX) }
            hkexCache[code] = now to v
            return v
        }
        return null
    }

    private val berichtSperre = Mutex()
    private val tagesFrist = 3 * 3_600_000L

    // Eurex: product code per ISIN (hit 24 hours, "none" 6 hours) and the day's report (3 hours).
    private val eurexCodes = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String?>>()
    @Volatile private var eurexTag: Pair<Long, Map<String, OptionsZahlen>>? = null

    private fun freshEurexCode(i: String, now: Long): Pair<Long, String?>? =
        eurexCodes[i]?.takeIf { now - it.first < (if (it.second != null) 24 else 6) * 3_600_000L }

    private suspend fun eurexCode(i: String): String? {
        val now = System.currentTimeMillis()
        freshEurexCode(i, now)?.let { return it.second }
        val a = try { api.eurexProduct(i) } catch (e: CancellationException) { throw e } catch (_: Exception) { return null }
        if (a.code == 404) { eurexCodes[i] = now to null; return null }
        if (!a.ok) return null
        val c = EurexOptionen.codeOfProduct(a.text.orEmpty(), i)
        eurexCodes[i] = now to c
        return c
    }

    private suspend fun fetchEurexReport(): Map<String, OptionsZahlen>? {
        val now = System.currentTimeMillis()
        eurexTag?.let { if (now - it.first < tagesFrist) return it.second }
        return berichtSperre.withLock {
            eurexTag?.let { if (System.currentTimeMillis() - it.first < tagesFrist) return@withLock it.second }
            try {
                val seite = api.eurexReportsPage() ?: return@withLock null
                val url = EurexOptionen.reportUrl(seite) ?: return@withLock null
                val karte = EurexOptionen.readFrom(api.eurexReport(url) ?: return@withLock null)
                if (karte.isEmpty()) return@withLock null
                eurexTag = System.currentTimeMillis() to karte
                karte
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
    }

    private fun valueOfDay(z: OptionsZahlen?, herkunft: MarketApi.Herkunft): MarketApi.OptionVolumes? =
        z?.choiceOf()?.let { (zahlen, offen) -> MarketApi.OptionVolumes(zahlen.first, zahlen.second, System.currentTimeMillis(), herkunft, offen) }

    // Stocks with options on Eurex without US options and without Euronext options (Germany, Switzerland and others).
    private suspend fun eurexVolumes(symbol: String, isin: String): MarketApi.OptionVolumes? {
        val i = optionLookupIsin(symbol, isin)
        if (!isEuronextEligible(symbol, i)) return null
        val code = eurexCode(i) ?: return null
        return valueOfDay(fetchEurexReport()?.get(code), MarketApi.Herkunft.EUREX)
    }

    // Taiwan: contract code per stock code (24 hours) and totals per contract from the daily report (3 hours).
    // The large report is only fetched if the stock is in the list.
    @Volatile private var taifexListe: Pair<Long, Map<String, String>>? = null
    @Volatile private var taifexTag: Pair<Long, Map<String, OptionsZahlen>>? = null

    private suspend fun taifexContracts(): Map<String, String>? {
        val now = System.currentTimeMillis()
        taifexListe?.let { if (now - it.first < 24 * 3_600_000L) return it.second }
        val karte = try { api.taifexList()?.let { TaifexOptionen.contractMap(it) } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (karte.isNullOrEmpty()) return null
        taifexListe = now to karte
        return karte
    }

    private suspend fun fetchTaifexReport(vertraege: Set<String>): Map<String, OptionsZahlen>? {
        val now = System.currentTimeMillis()
        taifexTag?.let { if (now - it.first < tagesFrist) return it.second }
        return berichtSperre.withLock {
            taifexTag?.let { if (System.currentTimeMillis() - it.first < tagesFrist) return@withLock it.second }
            try {
                val karte = TaifexOptionen.readFrom(api.taifexReport() ?: return@withLock null, vertraege)
                if (karte.isEmpty()) return@withLock null
                taifexTag = System.currentTimeMillis() to karte
                karte
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
    }

    private suspend fun taifexVolumes(yahoo: String): MarketApi.OptionVolumes? {
        val code = TaifexOptionen.code(yahoo) ?: return null
        val vertraege = taifexContracts() ?: return null
        val vertrag = vertraege[code] ?: return null
        return valueOfDay(fetchTaifexReport(vertraege.values.toSet())?.get(vertrag), MarketApi.Herkunft.TAIFEX)
    }

    // Japan: price CSV of the stock options of JPX, totals per securities code, one hour.
    @Volatile private var jpxTag: Pair<Long, Map<String, OptionsZahlen>>? = null

    private suspend fun jpxVolumeMap(): Map<String, OptionsZahlen>? {
        val now = System.currentTimeMillis()
        jpxTag?.let { if (now - it.first < 3_600_000L) return it.second }
        return berichtSperre.withLock {
            jpxTag?.let { if (System.currentTimeMillis() - it.first < 3_600_000L) return@withLock it.second }
            try {
                val pfad = api.jpxDirectory()?.let { JpxOptionen.filePath(it) } ?: return@withLock null
                val k = JpxOptionen.readFrom(api.jpxFile(pfad) ?: return@withLock null)
                if (k.isEmpty()) return@withLock null
                jpxTag = System.currentTimeMillis() to k
                k
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
    }

    private suspend fun jpxVolumes(yahoo: String): MarketApi.OptionVolumes? {
        val code = JpxOptionen.code(yahoo) ?: return null
        return valueOfDay(jpxVolumeMap()?.get(code), MarketApi.Herkunft.JPX)
    }

    // ISIN of the security: the passed one, otherwise the curated one; empty if none is known.
    private fun optionLookupIsin(symbol: String, isin: String): String =
        isin.takeIf { it.length == 12 } ?: Symbols.find(symbol)?.isin?.takeIf { it.length == 12 }.orEmpty()

    // Only stocks with a non-US home are eligible; US stocks without options have none on Euronext either.
    private fun isEuronextEligible(symbol: String, isin: String): Boolean =
        isin.isNotEmpty() && !isin.startsWith("US") && shouldSearchUsListing(symbol)

    private suspend fun euronextVolumes(symbol: String, isin: String): MarketApi.OptionVolumes? {
        val i = optionLookupIsin(symbol, isin)
        if (!isEuronextEligible(symbol, i)) return null
        val now = System.currentTimeMillis()
        euronextCache[i]?.let { (t, v) -> if (now - t < 30 * 60_000L) return v }
        val klasse = euronextKlassen[i]?.takeIf { now - it.first < 6 * 3_600_000L }?.second ?: run {
            if (euronextKlassen[i]?.let { now - it.first < 6 * 3_600_000L } == true) return null
            val antwort = try { api.euronextSearch(i) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return null
            val k = app.tryfolio.engine.EuronextOptionen.classFor(antwort)
            euronextKlassen[i] = now to k
            k ?: return null
        }
        val heute = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Paris"))
        val html = try { api.euronextTables(klasse, heute.year, heute.monthValue) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return null
        val summen = app.tryfolio.engine.EuronextOptionen.callPutTotals(html) ?: return null
        val neu = summen.takeIf { it.first + it.second >= app.tryfolio.engine.EuronextOptionen.MINDESTUMSATZ }
            ?.let { MarketApi.OptionVolumes(it.first, it.second, now, MarketApi.Herkunft.EURONEXT) }
        if (neu != null) euronextLetzte[i] = neu
        val v = neu ?: euronextLetzte[i]?.takeIf { now - it.day < 18 * 3_600_000L }
        euronextCache[i] = now to v
        return v
    }

    // Whether the security itself is a US options ticker, without searching for a US listing.
    fun hasDirectOptions(symbol: String): Boolean = hasUsOptions(dataSymbol(symbol))

    // Cache only, without fetch: returns hits (also "no data" as null in Pair) or nothing.
    // Returns Pair(gueltig, wert) if a fresh entry (under 30 minutes) exists, otherwise null.
    fun optionVolumesCached(symbol: String, isin: String = ""): Pair<Boolean, MarketApi.OptionVolumes?>? {
        val eigen = dataSymbol(symbol)
        if (!hasUsOptions(eigen) && !shouldSearchUsListing(symbol)) return Pair(true, null)
        val us: Pair<Boolean, MarketApi.OptionVolumes?>? = run {
            val key = if (hasUsOptions(eigen)) eigen else when (val u = usListing(symbol)) {
                null -> return@run null
                "" -> return@run Pair(true, null)
                else -> u
            }
            val e = optionCache[key] ?: return@run null
            if (System.currentTimeMillis() - e.first < 30 * 60_000L) Pair(true, e.second) else null
        }
        if (us == null || us.second != null) return us
        // No US options: the exchange of the stock, as far as already asked
        val jetzt = System.currentTimeMillis()
        HkexOptionen.code(eigen)?.let { c ->
            val e = hkexCache[c] ?: return null
            return if (jetzt - e.first < 30 * 60_000L) Pair(true, e.second) else null
        }
        TaifexOptionen.code(eigen)?.let { c ->
            val liste = taifexListe?.takeIf { jetzt - it.first < 24 * 3_600_000L } ?: return null
            val vertrag = liste.second[c] ?: return us
            val tag = taifexTag?.takeIf { jetzt - it.first < tagesFrist } ?: return null
            return Pair(true, valueOfDay(tag.second[vertrag], MarketApi.Herkunft.TAIFEX))
        }
        JpxOptionen.code(eigen)?.let { c ->
            val tag = jpxTag?.takeIf { jetzt - it.first < 3_600_000L } ?: return null
            return Pair(true, valueOfDay(tag.second[c], MarketApi.Herkunft.JPX))
        }
        if (lacksOptionSource(eigen)) return us
        val i = optionLookupIsin(symbol, isin)
        if (i.isEmpty()) return null
        if (!isEuronextEligible(symbol, i)) return us
        val klasse = euronextKlassen[i]?.takeIf { jetzt - it.first < 6 * 3_600_000L } ?: return null
        if (klasse.second != null) {
            val e = euronextCache[i] ?: return null
            if (jetzt - e.first >= 30 * 60_000L) return null
            if (e.second != null) return Pair(true, e.second)
        }
        // No Euronext options or no volume there: Eurex
        val code = freshEurexCode(i, jetzt) ?: return null
        val c = code.second ?: return us
        val tag = eurexTag?.takeIf { jetzt - it.first < tagesFrist } ?: return null
        return Pair(true, valueOfDay(tag.second[c], MarketApi.Herkunft.EUREX))
    }

    // A listing of the same security on an exchange; price in EUR.
    data class Handelsplatz(val symbol: String, val boerse: String, val waehrung: String, val kurs: Double, val zeit: Long)

    // Listings of symbol on all exchanges that Yahoo knows (search by name). A listing counts as the same stock
    // if its price in euros deviates at most 10 % from the own one; depositary receipts with a different
    // ratio thus drop out. The security itself comes first.
    suspend fun tradingVenues(symbol: String): List<Handelsplatz> {
        val eigen = _quotes.value[symbol] ?: refreshOne(symbol) ?: return emptyList()
        val begriff = Zweitnotiz.searchTerm(securityName(symbol, eigen.name) ?: symbol).ifBlank { symbol }
        val kandidaten = runCatching { api.lookup(begriff) }.getOrDefault(emptyList()).map { it.symbol }.filter { it != symbol }.distinct().take(60)
        val q = snapshot(kandidaten + symbol)
        val liste = (listOf(symbol) + kandidaten).mapNotNull { s ->
            val k = (if (s == symbol) eigen else q[s]) ?: return@mapNotNull null
            if (s != symbol && (!(k.price > 0) || !(eigen.price > 0) || kotlin.math.abs(k.price / eigen.price - 1.0) > 0.10)) return@mapNotNull null
            Handelsplatz(s, k.exchange.ifBlank { s.substringAfter('.', "") }, k.nativeCurrency, k.price, k.marketTime)
        }
        return liste.take(1) + liste.drop(1).sortedBy { it.boerse }
    }

    // Search at Yahoo.
    suspend fun search(query: String): List<MarketApi.SearchHit> = api.search(query)

    // [0.81] Fallbacks behind Yahoo (SEC, CoinGecko, Wikimedia): metrics from the statements, 8-K as news, trends
    suspend fun nportBestand(symbol: String, name: String = ""): app.tryfolio.engine.NportBestand.Ergebnis? = api.nport.holdingOf(symbol, name)
    suspend fun etfProviderHoldings(isin: String, fondsName: String, anbieter: String = ""): app.tryfolio.engine.EtfAnbieterBestand.Bestand? = api.etfAnbieter.holdingOf(isin, fondsName, anbieter)
    suspend fun secCalculation(symbol: String, kurs: Double): SecRueckfall.Rechnung? = api.secRueckfall.signalTally(symbol, kurs)
    suspend fun esefStatements(isin: String): EsefRueckfall.Stand? = api.esef.loadFrom(isin)
    suspend fun eightKNews(symbol: String, deutsch: Boolean): List<MarketApi.NewsItem> = api.secRueckfall.parseEightKFeed(symbol, deutsch)
    suspend fun trendFallback(sprache: String): List<String> = api.secRueckfall.trend(sprache)
    fun coinGeckoTrendSymbols(): Set<String> = api.secRueckfall.coinTrendSymbole

    // Search always at Yahoo (mapping of ISIN on import).
    suspend fun searchYahoo(query: String): List<MarketApi.SearchHit> = api.search(query)

    private val kennungCache = java.util.concurrent.ConcurrentHashMap<String, List<MarketApi.SearchHit>>()

    // Search by ISIN or WKN. ISIN asks Yahoo first; if Yahoo finds nothing (WKN always, some ISINs), OpenFIGI maps
    // the identifier to exchange tickers, and each ticker is confirmed at Yahoo. The venues are ordered:
    // home exchange for land, main exchange of the ISIN, US, rest. Only hits are cached.
    suspend fun identifierSearch(kennung: String, wkn: Boolean, land: String): List<MarketApi.SearchHit> {
        val schluessel = kennung + "|" + land
        kennungCache[schluessel]?.let { return it }
        val yahoo = if (wkn) emptyList() else api.search(kennung)
        var erg = yahoo
        if (erg.isEmpty() || wkn) {
            val figi = api.figi(app.tryfolio.engine.WertsucheFigi.buildRequest(wkn, kennung))
                ?.let { app.tryfolio.engine.WertsucheFigi.readFrom(it) }.orEmpty()
            val kandidaten = app.tryfolio.engine.WertsucheFigi.candidatesFor(figi, kennung, land)
            val bestaetigt = kotlinx.coroutines.coroutineScope {
                kandidaten.map { k -> async { api.search(k).firstOrNull { it.symbol.equals(k, ignoreCase = true) } } }.awaitAll().filterNotNull()
            }
            erg = if (bestaetigt.isNotEmpty() || !wkn) bestaetigt + yahoo
            // WKN without mapping: the Yahoo search with the character string as ticker (e.g. six-digit Asian codes)
            else api.search(kennung)
        }
        val geordnet = app.tryfolio.engine.Wertsuche.orderListings(erg.distinctBy { it.symbol }, kennung, land)
        if (geordnet.isNotEmpty()) kennungCache[schluessel] = geordnet
        return geordnet
    }

    suspend fun profile(symbol: String): MarketApi.Profile? = api.profile(symbol)

    // Slim fallback for analysts and earnings history (financialData, earningsHistory), see MarketApi.leanProfile
    suspend fun leanProfile(symbol: String): MarketApi.Profile? = api.leanProfile(symbol)

    // First paragraph of a Wikipedia article for a title (null if there is none)
    suspend fun wikiExcerpt(sprache: String, titel: String): String? = api.wikiSummary(sprache, titel)
    suspend fun wikiExcerptWithDate(sprache: String, titel: String) = api.wikiSummaryStand(sprache, titel)

    // Securities of further price sources: does the source not answer repeatedly (network filter, VPN, outage)?
    fun isSourceUnresponsive(symbol: String): Boolean = api.isExternalOutage(symbol)

    // Second price source behind the main source: user's key and the shared fetch quota
    fun setUpQuoteFallback(
        schluessel: () -> String, kontingent: Abrufkontingent, tiingoKey: () -> String = { "" }, twelveKey: () -> String = { "" },
        finnhubKey: () -> String = { "" },
    ) = api.setUpFallbacks(schluessel, kontingent, tiingoKey, twelveKey, finnhubKey)

    // Last message of the second price source (limit, rejected key) for the page Zugaenge
    val kursRueckfallMeldung: String? get() = api.rueckfall.meldung
    val tiingoMeldung: String? get() = api.tiingo.meldung
    val twelveMeldung: String? get() = api.twelve.meldung
    val finnhubMeldung: String? get() = api.finnhub.meldung ?: strom.meldung

    suspend fun companyWikidata(name: String, sprache: String): FirmaWikidata.Angaben? = api.companyWikidata(name, sprache)
    suspend fun metricsFor(symbols: List<String>, zusatz: List<String> = emptyList()): Map<String, Map<String, Double>> = api.metricsFor(symbols, zusatz)
    // Option chain of the security: ticker without exchange suffix (US stocks also like "BRK-B", indices) directly, otherwise via the
    // US listing of the same company.
    suspend fun optionChain(symbol: String): Pair<Double, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>? {
        val ticker = if ('.' !in symbol) symbol else optionsTicker(symbol) ?: return null
        // rang:optionskette:yahoo
        // Without an answer from the first source (switched off, refused, outage) the chain comes from Nasdaq alone (3304)
        val (kurs, kontrakte) = api.optionChain(ticker) ?: nasdaqChainOnly(symbol, ticker) ?: return null
        // rang:optionskette:nasdaq
        val ergaenzt = nasdaqSupplemented(symbol, ticker, kurs, kontrakte)
        // The chain names the close of the regular session, the security page the latest price (also after or
        // before hours): band and percentages of the expected move refer to the price one sees. Only with the same currency and
        // plausible closeness (at most 20 %), otherwise the chain's price stays.
        val live = _quotes.value[symbol]?.takeIf { '.' !in symbol && it.nativeCurrency.equals("USD", true) }?.nativePrice
            ?.takeIf { it.isFinite() && it > 0 && kurs > 0 && kotlin.math.abs(it / kurs - 1.0) <= 0.2 }
        return (live ?: kurs) to ergaenzt
    }

    // All listed expiry dates (seconds) of the option chain, loaded once per session.
    private val optionsTermineCache = java.util.concurrent.ConcurrentHashMap<String, List<Long>>()
    private val optionsTerminCache = java.util.concurrent.ConcurrentHashMap<String, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>()

    suspend fun optionExpiries(symbol: String): List<Long>? {
        val ticker = if ('.' !in symbol) symbol else optionsTicker(symbol) ?: return null
        optionsTermineCache[ticker]?.let { return it }
        val t = api.optionExpiries(ticker) ?: nasdaqFullGreeks(symbol, ticker)?.keys?.map { it.verfall }?.filter { it > System.currentTimeMillis() / 1000 - 86_400L }?.distinct()?.sorted()?.takeIf { it.isNotEmpty() }
            ?: return null
        optionsTermineCache[ticker] = t
        return t
    }

    // Contracts of an expiry date, one fetch per date and session; null without response.
    suspend fun optionsAtExpiry(symbol: String, datum: Long): List<app.tryfolio.engine.Optionsanalyse.Kontrakt>? {
        val ticker = if ('.' !in symbol) symbol else optionsTicker(symbol) ?: return null
        val key = "$ticker|$datum"
        optionsTerminCache[key]?.let { return it }
        val k = api.optionsAtExpiry(ticker, datum) ?: nasdaqExpiry(symbol, ticker, datum) ?: return null
        optionsTerminCache[key] = k
        return k
    }

    // Whether there can be an option chain for the security, without fetch: ticker without exchange suffix or remembered US listing.
    fun isOptionsCandidate(symbol: String): Boolean {
        if (symbol.any { it == '-' || it == '=' }) return false
        return '.' !in symbol || optionsListing(symbol) != null
    }

    // Own fetcher so that a failure pauses neither calendar nor Greeks
    private val nasdaqKetteAbruf by lazy { NasdaqAbruf({ api.buildRequest(it, NasdaqKalender.KOPF) }, sperre = AbrufAblage) }

    // Whole Nasdaq chain (all expiry dates of the next 400 days), remembered for 30 minutes; null without response or if
    // Nasdaq does not carry the security. The price of the underlying in dollars comes from the price list.
    private suspend fun nasdaqFullGreeks(symbol: String, ticker: String): Map<app.tryfolio.engine.NasdaqGriechen.Schluessel, app.tryfolio.engine.NasdaqKette.Zeile>? {
        if (ticker.isBlank() || ticker.any { it == '.' || it == '-' || it == '^' || it == '=' }) return null
        val jetztS = System.currentTimeMillis() / 1000
        val etf = Symbols.typeOf(symbol) == app.tryfolio.data.AssetType.ETF || Symbols.typeOf(ticker) == app.tryfolio.data.AssetType.ETF
        for (klasse in listOf(etf, !etf)) {
            val m = rethrowCancellation {
                nasdaqKetteAbruf.fetchOrGet(app.tryfolio.engine.NasdaqKette.addressFrom(ticker, klasse, jetztS, jetztS + 400L * 86_400L), { _ -> 30 * 60_000L }, app.tryfolio.engine.NasdaqKette::readFrom)
            }.getOrNull() ?: return null
            if (m.isNotEmpty()) return m
        }
        return null
    }

    // [0.84 B12 Nr. 11] US price of the underlying for the Nasdaq option chain fallback. If the US ticker is missing in _quotes
    // (e.g. for European stocks like SAP.DE with US listing SAP), it is reloaded via refreshOne instead of converting EUR.
    internal suspend fun usdPrice(
        symbol: String,
        ticker: String,
        loadNightQuotes: suspend (String) -> Quote? = { rethrowCancellation { refreshOne(it, maxAlterMs = 60_000L) }.getOrNull() },
    ): Double? {
        fun usdValue(q: Quote?): Double? =
            q?.nativePrice?.takeIf { it.isFinite() && it > 0.0 && q.nativeCurrency.equals("USD", true) }
        usdValue(_quotes.value[ticker])?.let { return it }
        usdValue(_quotes.value[symbol])?.let { return it }
        if (ticker.isBlank()) return null
        return usdValue(loadNightQuotes(ticker))
    }

    private suspend fun nasdaqChainOnly(symbol: String, ticker: String): Pair<Double, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>? {
        val kurs = usdPrice(symbol, ticker) ?: return null
        val m = nasdaqFullGreeks(symbol, ticker) ?: return null
        val kontrakte = app.tryfolio.engine.NasdaqKette.toContracts(kurs, m, System.currentTimeMillis() / 1000)
        return if (kontrakte.isEmpty()) null else kurs to kontrakte
    }

    private suspend fun nasdaqExpiry(symbol: String, ticker: String, datum: Long): List<app.tryfolio.engine.Optionsanalyse.Kontrakt>? {
        val kurs = usdPrice(symbol, ticker) ?: return null
        val m = nasdaqFullGreeks(symbol, ticker) ?: return null
        val tag = datum.floorDiv(86_400L) * 86_400L
        val nurTag = m.filterKeys { it.verfall == tag }
        return app.tryfolio.engine.NasdaqKette.toContracts(kurs, nurTag, tag - 86_400L, 1).takeIf { it.isNotEmpty() }
    }

    // If the chain lacks open contracts or bid and ask (NasdaqKette.luecke), the Nasdaq chain fills it,
    // one fetch for all expiries, cached for 30 minutes. Without response the chain stays as is.
    private suspend fun nasdaqSupplemented(
        symbol: String, ticker: String, kurs: Double, kontrakte: List<app.tryfolio.engine.Optionsanalyse.Kontrakt>,
    ): List<app.tryfolio.engine.Optionsanalyse.Kontrakt> {
        if (!app.tryfolio.engine.NasdaqKette.gapIn(kontrakte)) return kontrakte
        if (ticker.isBlank() || ticker.any { it == '.' || it == '-' || it == '^' || it == '=' }) return kontrakte
        val jetztS = System.currentTimeMillis() / 1000
        val verfaelle = kontrakte.map { it.verfall }.filter { it > jetztS - 86_400L }
        val von = verfaelle.minOrNull() ?: return kontrakte
        val bis = verfaelle.max()
        val etf = Symbols.typeOf(symbol) == app.tryfolio.data.AssetType.ETF || Symbols.typeOf(ticker) == app.tryfolio.data.AssetType.ETF
        // Nasdaq carries each security only under one asset class; the other answers empty
        for (klasse in listOf(etf, !etf)) {
            val m = rethrowCancellation {
                nasdaqKetteAbruf.fetchOrGet(app.tryfolio.engine.NasdaqKette.addressFrom(ticker, klasse, von, bis), { _ -> 30 * 60_000L }, app.tryfolio.engine.NasdaqKette::readFrom)
            }.getOrNull() ?: return kontrakte
            if (m.isNotEmpty()) return app.tryfolio.engine.NasdaqKette.supplement(kurs, kontrakte, m, jetztS)
        }
        return kontrakte
    }

    // The remembered US listing of the symbol if it differs from the symbol (without fetch).
    fun optionsListing(symbol: String): String? {
        val u = usListing(symbol) ?: return null
        return u.takeIf { it.isNotEmpty() && it != symbol }
    }

    suspend fun news(symbol: String, lang: String): List<MarketApi.NewsItem> = api.news(symbol, lang)

    // [0.75] true if the latest fetch got no response; in the tools this separates "no connection" from "no data".
    fun isOffline(): Boolean = api.isOffline()

    // Google News for the name of a security, without legal form (Zweitnotiz.suchbegriff), in the app's language.
    suspend fun googleNewsReason(name: String, lang: String): List<MarketApi.NewsItem> {
        val deutsch = lang == "de"
        // [0.86] Ambiguous short names ("Yamato") search with the full name or with company words included
        val anfrage = app.tryfolio.engine.WertNachrichten.googleQuery(name, deutsch).ifBlank { return emptyList() }
        val bytes = api.feedBytes(Rss.googleNewsSearchUrl(anfrage, deutsch)) ?: return emptyList()
        return Rss.readFrom(Rss.text(bytes), "Google News", Rss.Kategorie.UNTERNEHMEN, google = true).take(10)
            .map { MarketApi.NewsItem(it.titel, it.link, it.zeit, "", it.herausgeber) }
    }

    suspend fun ecbRate(): MarketApi.EcbRate? = api.ecbDepositRate()

    suspend fun companyInfo(symbol: String, name: String, isin: String = "") = api.companyInfo(symbol, name, isin)

    suspend fun pageText(url: String) = api.pageText(url)

    suspend fun providerLogo(name: String) = api.providerLogo(name)

    // Annual statements for Piotroski and Altman, similar securities for the metric comparison (since 5.91).
    suspend fun annualStatements(symbol: String, felder: List<String>): String? = api.annualStatements(symbol, felder)
    suspend fun similarStocks(symbol: String): List<String> = api.similarStocks(symbol)
    suspend fun sectorRawJson(schluessel: String, istBranche: Boolean): String? = api.sectorRawJson(schluessel, istBranche)
}

// Start for MarketRepository.earlyDaily: 01.12.1999 (seconds since 1970, UTC); the end is computed by PortfolioTools.earlyEnd.
private const val EARLY_FROM = 944_006_400L

// 30 December 1927 in seconds since 1970 (negative), start of the long index series
private const val INDEX_AB_SEK = -1_325_635_200L

// [0.72] Start of the monthly closes for the savings plan review: 01.12.2014.
private const val MONAT_AB = 1_417_724_800L

// US stocks and US ETFs have a ticker without exchange suffix at Yahoo (AAPL, NVDA, SPY).
internal fun hasUsOptions(yahooSymbol: String): Boolean = Regex("^[A-Z]{1,5}$").matches(yahooSymbol)

// The follow-up asks individually for at most this many securities per list (Entdecken lists, heatmap)
private const val HOECHSTENS_NACHTRAG = 20
