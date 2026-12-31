package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.CompanyInfo
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.engine.Quellenstand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import app.tryfolio.engine.findAllSparingly

// Request to the SEC without an entered contact address: is not sent and does not count as a missing connection.
class OhneSecKontakt : IOException("SEC ohne Kontakt")

// Price data from Yahoo Finance, master data from Wikidata and Wikipedia, deposit rate from the ECB data portal.
// The quote endpoint requires a session cookie and crumb token. If that fails, the chart endpoint delivers the same key data
// in its meta block as a fallback. All fetches run with BROWSER_UA (Ersatzabrufe.KENNUNG has been
// the same Chrome identifier since 0.69), except Wikimedia and SEC (Browserkennung.userAgentFor).
// pruefAbfang: only for tests, replaces the network with invented responses (at the end of the application interceptor chain)
class MarketApi(private val pruefAbfang: okhttp3.Interceptor? = null) {

    companion object {
        // Chief executive among the officers of the profile (title with CEO or chief executive, not of a division); the salutation is dropped
        internal fun chiefFrom(profile: JsonObject?): String = (profile?.get("companyOfficers") as? JsonArray).orEmpty().firstNotNullOfOrNull { e ->
            val o = e as? JsonObject
            val title = (o?.get("title") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            val name = (o?.get("name") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            if (name.isBlank() || !CHIEF.containsMatchIn(title)) null else name.replace(SALUTATION, "").replace(Regex("\\s+"), " ").trim()
        }.orEmpty()

        private val CHIEF = Regex("(?i)^(?!.*\\b(?:former|deputy|regional|division|assistant|advisor)\\b).*(?:\\bCEO\\b(?! of\\b)|chief executive officer(?! of\\b)|\\bgroup chief executive\\b)")
        private val SALUTATION = Regex("^(?:(?:Mr|Ms|Mrs|Dr|Prof|Sir|Dame|Ing|Dipl)\\.? (?:-?Ing\\.? )?)+")

        // Maximum number of securities in a spark query (schlusskurse); quoteChunks splits longer lists
        const val SPARK_MAX = 20
        fun quoteChunks(symbole: List<String>): List<List<String>> = symbole.chunked(SPARK_MAX)

        // Key of the block for Wikipedia, Wikidata and Wikimedia (source "wikipedia" in AbrufAblage)
        const val WIKI_SPERRE = "q:wikipedia"
        // Chrome identifier with a moving major version (Browserkennung), adjustable via the source bundle.
        private val UA: String get() = Browserkennung.windows()
        // Browser identifier for Yahoo and CNN Fear & Greed; no details about the person.
        val BROWSER_UA: String get() = UA
        private const val ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val Q1 = "https://query1.finance.yahoo.com"
        private const val Q2 = "https://query2.finance.yahoo.com"
        // Largest response in bytes that get reads.
        private const val MAX_ANTWORT = 16_000_000

        // Identifier for all sources except Yahoo, since 0.69 the same Chrome identifier.
        private val WIKI_UA = Ersatzabrufe.KENNUNG
        // Neutral identifier of the library for hosts that do not answer the Chrome identifier (OHNE_BROWSER).
        private val NEUTRAL_UA = "okhttp/" + okhttp3.OkHttp.VERSION
        // Hosts that do not answer the Chrome identifier at all (connection hangs), list verified on 07.11.2026.
        // eia.gov answers it with 403 (checked on 22.12.2026).
        private val OHNE_BROWSER = listOf("stlouisfed.org", "gpw.pl", "imf.org", "finra.org", "eia.gov")

        // Hits from the response of the Yahoo search; options, futures and news are dropped.
        internal fun parseSearchResults(body: String): List<SearchHit> {
            val env = runCatching { suchJson.decodeFromString<SearchEnvelope>(body) }.getOrNull() ?: return emptyList()
            return env.quotes.orEmpty().mapNotNull { hit ->
                val sym = hit.symbol ?: return@mapNotNull null
                val type = hit.quoteType?.uppercase() ?: ""
                if (type !in setOf("EQUITY", "ETF", "CRYPTOCURRENCY", "INDEX", "MUTUALFUND")) return@mapNotNull null
                Symbols.rememberAssetType(sym, Symbols.assetTypeFromYahoo(type))
                SearchHit(sym, hit.longname ?: hit.shortname ?: sym, type, hit.exchDisp ?: "", hit.sector ?: "", hit.industry ?: "")
            }
        }

        private val suchJson = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

        // Collective reports such as event calendars and overviews of dpa-AFX, which Yahoo assigns to every company named.
        private val SAMMELMELDUNG = Regex(
            "^(tages|wochen|monats|jahres)vorschau\\b|\\btermine (am|bis|vom|im)\\b|^dpa-afx[- ]?(überblick|börsentag)|" +
                "börsentag auf einen blick|^(earnings|economic|dividend) calendar\\b|^week ahead\\b|^(the )?day ahead\\b",
            RegexOption.IGNORE_CASE,
        )

        fun isRoundup(titel: String): Boolean = SAMMELMELDUNG.containsMatchIn(titel.trim())
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val cookies = mutableMapOf<String, MutableList<Cookie>>()

    private val client: OkHttpClient = OkHttpClient.Builder()
        // Nothing from GitHub and relatives except the version check (OhneGithub)
        .addInterceptor(OhneGithub.sperre)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        // Hosts that do not send their intermediate certificate get it attached on desktop (Android: network_security_config)
        .let { app.tryfolio.plattform.ZusatzVertrauen.applyTo(it) }
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, list: List<Cookie>) = synchronized(cookies) {
                val host = url.topPrivateDomain() ?: url.host
                val store = cookies.getOrPut(host) { mutableListOf() }
                for (c in list) {
                    store.removeAll { it.name == c.name }
                    store += c
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(cookies) {
                val host = url.topPrivateDomain() ?: url.host
                cookies[host]?.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) } ?: emptyList()
            }
        })
        // Without network, further fetches fail immediately instead of each running into the time limit (connection watcher). The
        // fetch does not even reach interceptor, source counters and per-source pauses and does not count there as a source error.
        .addInterceptor { chain ->
            val host = app.tryfolio.engine.Runde10c.hostOperator(chain.request().url.host)
            val jetzt = System.currentTimeMillis()
            if (waechter.shouldBlock(jetzt)) throw java.net.UnknownHostException("offline")
            try {
                chain.proceed(chain.request()).also { waechter.answerFor(System.currentTimeMillis()) }
            } catch (e: IOException) {
                // Only line errors count; blocks and switch-offs of the app (other IOException) say nothing about the network
                if (chain.call().isCanceled() || !(e is java.net.SocketException || e is java.net.UnknownHostException || e is java.io.InterruptedIOException)) waechter.endProbe()
                else waechter.recordFailure(System.currentTimeMillis(), host)
                throw e
            }
        }
        // Substitute addresses, switch-off and health counters per source (since 5.92, Quellen.kt)
        .addInterceptor(Quellen.abfang)
        // Block after 429/403 for hosts without a source, also across a restart (AbrufAblage)
        .addInterceptor(Quellen.abfangSonstige)
        // [0.75] Whether the last fetch got any response at all: in the tools this distinguishes a missing connection
        // from missing data. Cancelled fetches (page left) do not count.
        .addInterceptor { chain ->
            try {
                chain.proceed(chain.request()).also { antwortAm = System.currentTimeMillis() }
            } catch (e: IOException) {
                if (!chain.call().isCanceled() && e !is OhneSecKontakt && e !is SecPause) netzfehlerAm = System.currentTimeMillis()
                throw e
            }
        }
        .addInterceptor { chain ->
            val host = chain.request().url.host
            val wiki = host.endsWith("wikipedia.org") || host.endsWith("wikidata.org") || host.endsWith("wikimedia.org") ||
                host.endsWith("sec.gov") || host.endsWith("house.gov") || host.endsWith("polymarket.com") || host.endsWith("kalshi.com") ||
                host.endsWith("guardianapis.com") || host.endsWith("finnhub.io") || host.endsWith("alphavantage.co") || host.endsWith("deepl.com") ||
                host.endsWith("github.com") || host.endsWith("reddit.com") || host.endsWith("usaspending.gov") || host.endsWith("finra.org") ||
                host.endsWith("fec.gov") || host.endsWith("texas.gov") || host.endsWith("uspto.gov")
            // Fetches with Chrome identifier or neutral identifier for OHNE_BROWSER; on 403 it is aborted cleanly.
            val yahoo = host.endsWith("yahoo.com") || host.endsWith("yimg.com")
            val gesetzt = chain.request().header("User-Agent")
            val standard = if (!yahoo && (gesetzt == null || gesetzt == UA) && OHNE_BROWSER.any { host == it || host.endsWith(".$it") }) NEUTRAL_UA
                else gesetzt ?: if (yahoo) UA else WIKI_UA
            // The SEC gets the app identifier with contact address (Browserkennung.userAgentFor); without contact no fetch at all.
            val kennung = Browserkennung.userAgentFor(host, standard, gesetzt) ?: throw OhneSecKontakt()
            val anfrage = chain.request().newBuilder()
                .header("User-Agent", kennung)
                // A set Accept header stays, news feeds ask for XML
                .header("Accept", chain.request().header("Accept") ?: if (wiki) "application/json" else ACCEPT)
                .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.8")
                .build()
            chain.proceed(anfrage)
        }
        .apply { pruefAbfang?.let { addInterceptor(it) } }
        // One rate for all SEC hosts (SecTakt): at most four fetches per second, pause after a block
        .addNetworkInterceptor(SecTakt.abfang)
        .addNetworkInterceptor(OhneGithub.sperre)
        .addNetworkInterceptor(OhneAdresse.sperre)
        .addNetworkInterceptor(Zertifikatssperre.pruefung)
        .build()


    // [0.75] Time of the last response (whatever the status) and of the last fetch without response.
    @Volatile private var antwortAm = 0L
    @Volatile private var netzfehlerAm = 0L
    // Connection watcher: without network fetches fail immediately (see interceptor in client)
    internal val waechter = app.tryfolio.engine.Runde10c.Waechter()
    init {
        // Loss and return of the network go to NetzRueckkehr (second path besides the system callback)
        waechter.beiAusfall = { NetzRueckkehr.markLost() }
        waechter.beiRueckkehr = { NetzRueckkehr.reportIt() }
    }

    // The network is back: renew the line's connections (after switching between airplane mode, Wi-Fi, mobile data pooled
    // connections hang until they run into the time limit), clear the watcher's error state and the pauses after line
    // errors. Pauses after 429 and 403 stay (AbrufAblage), as do ranking and switch-offs.
    fun onNetworkRestored() {
        runCatching { client.connectionPool.evictAll() }
        waechter.resetState(System.currentTimeMillis())
        antwortAm = System.currentTimeMillis()
        runCatching { ezb.clearNetworkPause() }
        runCatching { rueckfall.clearNetworkPause() }
        runCatching { finnhub.clearNetworkPause() }
        runCatching { tiingo.clearNetworkPause() }
        runCatching { twelve.clearNetworkPause() }
        runCatching { frankfurter.clearNetworkPause() }
        runCatching { freiKrypto.clearNetworkPause() }
        runCatching { NasdaqAbrufe.onNetworkRestored() }
    }

    // true if the latest fetch got no response (no network, timeout, server not reachable).
    fun isOffline(): Boolean = netzfehlerAm > antwortAm || waechter.withoutNetwork(System.currentTimeMillis())

    // Short time limits for sources that often hang (Moscow exchange): six seconds for connect and read, ten overall;
    // the client shares cookies and connections with the normal one
    private val schnellClient: OkHttpClient by lazy {
        client.newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()
    }

    // [0.81] Secondary fetches per host at the gate (AbrufVorrang): price and chart of the open page keep free slots
    @Volatile internal var schleuse = HostSchleuse()

    // [0.86] Fetches that failed on the network (UnknownHost, timeout, I/O error), with time. HTTP errors like 403 and 429 are not in it.
    private val netzFehlerAbrufe = java.util.concurrent.ConcurrentLinkedDeque<Pair<String, Long>>()

    // Has a chart fetch of symbol failed on the network since seitMs?
    internal fun hadNetworkErrorFor(symbol: String, seitMs: Long): Boolean {
        val teil = "/chart/" + enc(symbol)
        return netzFehlerAbrufe.any { it.second >= seitMs && it.first.substringBefore('?').endsWith(teil) }
    }

    private suspend fun get(url: String, c: OkHttpClient = client): String? {
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?')
        return schleuse.withHostPriority(host) { getUngated(url, c) }
    }

    private suspend fun getUngated(url: String, c: OkHttpClient): String? = suspendCancellableCoroutine { continuation ->
        val call = c.newCall(Request.Builder().url(url).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // [0.86] Remember network errors (no HTTP status, no cancellation by the app): with this the day chart asks the main venue again
                if (!call.isCanceled()) {
                    netzFehlerAbrufe.addLast(call.request().url.toString() to System.currentTimeMillis())
                    while (netzFehlerAbrufe.size > 60) netzFehlerAbrufe.pollFirst()
                }
                if (continuation.isActive) continuation.resume(null)
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.use { r ->
                    // At most 16 MB, so that a hostile response does not fill the memory
                    try {
                        val b = r.body
                        if (!r.isSuccessful || b == null) null
                        else readUntil(b.byteStream(), MAX_ANTWORT + 1).takeIf { it.size <= MAX_ANTWORT }
                            ?.toString(b.contentType()?.charset() ?: Charsets.UTF_8)
                    } catch (_: IOException) { null }
                }
                if (continuation.isActive) continuation.resume(body)
            }
        })
    }

    // Cookie and crumb, needed only once per session.
    // [0.81] One fetch for all (EinmalHolen): on the first start prices, profile, holders and analysts each asked three times in a row
    // for cookie and crumb at the same time. Now one fetches, the others wait for its result, even for a failed one; the two cookie pages
    // run side by side.
    private val crumbHolen = EinmalHolen<String> {
        // With priority: price and chart wait for the crumb, a secondary fetch must not hold it up
        withContext(AbrufVorrangMarke) { fetchCrumb() }
    }

    private suspend fun fetchCrumb(): String? {
        kotlinx.coroutines.coroutineScope {
            val a = async { get("https://finance.yahoo.com/") }
            val b = async { get("https://fc.yahoo.com/") }
            a.await(); b.await()
        }
        return get("$Q1/v1/test/getcrumb")?.trim()?.takeIf { it.isNotEmpty() && it.length < 40 && !it.startsWith("<") }
    }

    private suspend fun ensureCrumb(): String? = crumbHolen.getOrFetch()

    // The crumb did not work (expired or source disturbed): forget it so that the next fetch gets a new one; one newly
    // fetched in the meantime stays.
    private fun discardCrumb(benutzt: String?) = crumbHolen.discardStore(benutzt)

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    // ------------------------------------------------------------ Further price sources

    // Securities with a prefix in the ticker ("MOEX:GAZP") do not come from Yahoo but from the exchange itself (KursQuelle)
    // [0.78] If the exchange does not answer, the general price query delivers the last known state (ArchivQuelle)
    private val weitere: List<KursQuelle> = listOf(KursQuellenKette(listOf(
        MoexQuelle { url -> get(url, schnellClient) },
        ArchivQuelle(
            KursQuellen.MOEX, "RUB", { symbole -> quotes(symbole) },
            { s, von, bis, abstand -> chart("$Q1/v8/finance/chart/${enc(s)}?interval=$abstand&period1=$von&period2=$bis&includePrePost=false") },
        ),
    )))

    private fun sourceFor(symbol: String): Pair<KursQuelle, String>? {
        val (praefix, kennung) = KursQuellen.partsOf(symbol) ?: return null
        return weitere.firstOrNull { it.praefix == praefix }?.let { it to kennung }
    }

    // true if the security's price source has not answered several times in a row
    fun isExternalOutage(symbol: String): Boolean = sourceFor(symbol)?.first?.antwortetNicht == true

    suspend fun externalQuotes(symbols: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for ((praefix, liste) in symbols.mapNotNull { s -> KursQuellen.partsOf(s)?.let { it.first to it.second } }.groupBy({ it.first }, { it.second })) {
            val q = weitere.firstOrNull { it.praefix == praefix } ?: continue
            aus += runCatching { q.pricesOf(liste) }.getOrDefault(emptyMap())
        }
        return aus
    }

    // Units of the trading currency of the further price sources per euro (e.g. rubles)
    suspend fun externalExchangeRates(): Map<String, Double> {
        val aus = HashMap<String, Double>()
        for (q in weitere) aus += runCatching { q.exchangeRates() }.getOrDefault(emptyMap())
        return aus
    }

    // ------------------------------------------------------------ Fallback behind the main source

    // Securities without prefix: first Yahoo, behind it Finnhub (current prices of US stocks and crypto), Massive (US stocks only,
    // daily candles after market close), Tiingo and Twelve Data, each with the user's own key. Without
    // a set-up key a source stays silent. Exchange rates (EURUSD=X and others) come as a substitute from the
    // ECB reference rates, without key.
    @Volatile private var rueckfallSchluessel: () -> String = { "" }
    @Volatile private var rueckfallKontingent: Abrufkontingent? = null
    val rueckfall = MassiveQuelle({ url, kopf -> buildRequest(url, kopf) }, { rueckfallSchluessel() }, { rueckfallKontingent })

    // ECB reference rates; the data is on the device (setUpEcb)
    @Volatile private var ezbLesen: () -> StandSpeicher.Eintrag? = { null }
    @Volatile private var ezbSchreiben: (String) -> Unit = {}
    val ezb = EzbQuelle({ url, kopf -> buildRequest(url, kopf) }, { ezbLesen() }, { ezbSchreiben(it) })

    fun setUpEcb(lesen: () -> StandSpeicher.Eintrag?, schreiben: (String) -> Unit) {
        ezbLesen = lesen
        ezbSchreiben = schreiben
    }

    // Finnhub: current prices of US stocks and crypto; crypto in euros is converted with the ECB dollar rate
    @Volatile private var finnhubSchluessel: () -> String = { "" }
    val finnhub = FinnhubQuelle({ url, kopf -> buildRequest(url, kopf) }, { finnhubSchluessel() }, { rueckfallKontingent }, { ezb.perEuro("USD") })

    // Without key: crypto from Kraken and Binance, exchange rates behind the ECB from Frankfurter (see KryptoFreiKurse)
    val freiKrypto = KryptoFreiQuelle(KryptoFreiKurse.Anbieter.values().map { a ->
        KryptoFreiStufe(a, { url, kopf -> buildRequest(url, kopf) }, { rueckfallKontingent })
    })
    val frankfurter = FrankfurterQuelle({ url, kopf -> buildRequest(url, kopf) }, { rueckfallKontingent })
    // EIA spot prices for oil and natural gas behind Yahoo (market/EiaSpotKurse.kt)
    val eia = EiaQuelle({ url -> fileOf(url, 4_000_000) })
    // World Bank monthly averages (Pink Sheet) for metals and agricultural commodities behind the EIA, monthly candles only (market/PinkSheetKurse.kt)
    val pinkSheet = PinkSheetQuelle({ url -> buildRequest(url, mapOf("Accept" to "text/html"), max = 3_000_000).takeIf { it.ok }?.text }, { url -> fileOf(url, 8_000_000) })

    // Behind them Tiingo (US daily prices, splits, dividends) and Twelve Data, each with the person's own key
    @Volatile private var tiingoSchluessel: () -> String = { "" }
    @Volatile private var twelveSchluessel: () -> String = { "" }
    val tiingo = TiingoQuelle({ url, kopf -> buildRequest(url, kopf) }, { tiingoSchluessel() }, { rueckfallKontingent })
    val twelve = TwelveDataQuelle({ url, kopf -> buildRequest(url, kopf) }, { twelveSchluessel() }, { rueckfallKontingent })

    fun setUpFallbacks(
        schluessel: () -> String, kontingent: Abrufkontingent, tiingoKey: () -> String = { "" }, twelveKey: () -> String = { "" },
        finnhubKey: () -> String = { "" },
    ) {
        rueckfallSchluessel = schluessel
        finnhubSchluessel = finnhubKey
        rueckfallKontingent = kontingent
        tiingoSchluessel = tiingoKey
        twelveSchluessel = twelveKey
    }

    // Yahoo as first source of the chain. Dividends and splits do not run via the chain: an empty response there
    // usually means "does not exist" and shall not cost quota of the second source.
    private inner class Hauptquelle(private val prePost: Boolean) : KursQuelle {
        override val praefix = ""
        override val waehrung = ""
        // A security under the Frankfurt alias (.F) that Yahoo does not carry there is asked under the canonical ticker (.DE)
        override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> =
            buildMap {
                for (s in kennungen) {
                    val q = chartQuote(s) ?: Symbolabbild.canonicalCycleKey(s).takeIf { it != s }?.let { k -> chartQuote(k)?.copy(symbol = s) }
                    if (q != null) put(s, q)
                }
            }
        override suspend fun candlesFor(kennung: String, range: String, interval: String): Series =
            chart("$Q1/v8/finance/chart/${enc(kennung)}?interval=$interval&range=$range&includePrePost=$prePost").ifLeer {
                Symbolabbild.canonicalCycleKey(kennung).takeIf { it != kennung }?.let { k -> chart("$Q1/v8/finance/chart/${enc(k)}?interval=$interval&range=$range&includePrePost=$prePost") }
            }
        override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series =
            chart("$Q1/v8/finance/chart/${enc(kennung)}?interval=$interval&period1=${vonMs / 1000L}&period2=${bisMs / 1000L}&includePrePost=false").ifLeer {
                Symbolabbild.canonicalCycleKey(kennung).takeIf { it != kennung }?.let { k -> chart("$Q1/v8/finance/chart/${enc(k)}?interval=$interval&period1=${vonMs / 1000L}&period2=${bisMs / 1000L}&includePrePost=false") }
            }
        override suspend fun dividendsOf(kennung: String): List<DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<app.tryfolio.engine.Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<SearchHit> = emptyList()
        override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
    }

    // [0.81] The chains are built from the central ranking (engine/Quellenrang.kt): same order for every asset class, every
    // source stays silent for securities it does not carry. A disabled source (user or source bundle) is skipped.
    // Sources without key come before those with key only where the list specifies it.
    private fun quoteSourceImpl(schluessel: String, prePost: Boolean): KursQuelle? = when (schluessel) {
        Q.YAHOO -> Hauptquelle(prePost)
        Q.KRAKEN, Q.BINANCE -> freiKrypto
        Q.FINNHUB -> finnhub
        Q.MASSIVE -> rueckfall
        Q.TIINGO -> tiingo
        Q.TWELVE -> twelve
        Q.EZB -> ezb
        Q.FRANKFURTER -> frankfurter
        Q.EIA -> eia
        Q.PINKSHEET -> pinkSheet
        Q.EIGENE -> EigeneQuelle()
        else -> KursZusatz.quelle(schluessel, this)
    }

    internal fun buildSourceChain(art: Quellenrang.Datenart, prePost: Boolean): KursQuellenKette {
        val teile = ArrayList<Pair<MutableList<String>, KursQuelle>>()
        for (k in Quellenrang.chainOf(art)) {
            val impl = quoteSourceImpl(k, prePost) ?: continue
            val letzte = teile.lastOrNull()
            if (letzte != null && letzte.second === impl) letzte.first += k else teile += mutableListOf(k) to impl
        }
        // Yahoo gets the symbol of the listing (also the Frankfurt alias), all others the canonical symbol
        return KursQuellenKette(teile.map { (ks, q) -> Schaltbar(ks, q, kanonisch = ks.first() != Q.YAHOO) }, teile.map { it.first }, art)
    }

    private val kursKette by lazy { buildSourceChain(Quellenrang.Datenart.KURS, false) }
    private val allgemein by lazy { buildSourceChain(Quellenrang.Datenart.HISTORIE_TAGE, true) }
    private val allgemeinOhneRand by lazy { buildSourceChain(Quellenrang.Datenart.HISTORIE_TAGE, false) }

    // Sources of the chain in the order of the code (for the test against the ranking)
    internal fun chainKeys(art: Quellenrang.Datenart): List<String> = when (art) {
        Quellenrang.Datenart.KURS -> kursKette
        else -> allgemein
    }.stufen.flatten()

    // ------------------------------------------------------------ Prices

    suspend fun quotes(symbols: List<String>): Map<String, Quote> {
        if (symbols.isEmpty()) return emptyMap()
        if (symbols.any { KursQuellen.isExternalSymbol(it) }) {
            val (extern, yahoo) = symbols.partition { KursQuellen.isExternalSymbol(it) }
            return externalQuotes(extern) + quotes(yahoo)
        }
        val viaBatch = batchQuotes(symbols)
        val missing = symbols.filter { it !in viaBatch }
        if (missing.isEmpty()) return viaBatch
        val fallback = mutableMapOf<String, Quote>()
        // Each security individually: key data from the chart endpoint, otherwise the next sources of the ranking. [0.81] Up to three at once instead
        // of one after another: otherwise the main price of a page waited behind the chains of secondary listing and freshness sources. Pauses and
        // blocks per source still apply (interceptor), never more than three run at the same time.
        val tor = kotlinx.coroutines.sync.Semaphore(FALLBACK_PARALLEL)
        val einzeln = kotlinx.coroutines.coroutineScope {
            missing.map { s -> async { tor.withPermit { s to kursKette.pricesOf(listOf(s))[s] } } }.awaitAll()
        }
        for ((s, q) in einzeln) if (q != null) fallback[s] = q
        return viaBatch + fallback
    }

    // Metrics for the portfolio finder per ticker: P/E, P/B, earnings per share (last twelve months and expected),
    // book value per share and dividend yield. Up to 100 tickers per query. zusatz: further fields (stock finder, 5.92);
    // texts like „2.3 - Buy“ count with the number before it.
    suspend fun metricsFor(symbols: List<String>, zusatz: List<String> = emptyList()): Map<String, Map<String, Double>> {
        if (symbols.isEmpty() || !Quellenwahl.allowed(Q.YAHOO)) return emptyMap()
        // [0.81] Second attempt with a fresh crumb: an expired crumb (response 401) otherwise left the whole run of the stock finder empty
        var body: String? = null
        for (versuch in 0 until 2) {
            val c = ensureCrumb() ?: return emptyMap()
            body = get("$Q1/v7/finance/quote?format=json&symbols=${symbols.take(100).joinToString(",") { enc(it) }}&crumb=${enc(c)}")
            if (body != null) break
            discardCrumb(c)
        }
        val text = body ?: return emptyMap()
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyMap()
        val res = root["quoteResponse"]?.jsonObject?.get("result") as? JsonArray ?: return emptyMap()
        val felder = Quellen.fieldsOf("yahoo", "kennzahlen", listOf("trailingPE", "priceToBook", "epsTrailingTwelveMonths", "epsForward", "bookValue", "trailingAnnualDividendYield")) + zusatz + "trailingAnnualDividendRate"
        return res.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val s = o["symbol"]?.jsonPrimitive?.content ?: return@mapNotNull null
            s to felder.distinct().mapNotNull { f ->
                val t = (o[f] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
                // Extra fields may also be booleans (true 1, false 0)
                (t.toDoubleOrNull() ?: if (f in zusatz) when (t) { "true" -> 1.0; "false" -> 0.0; else -> t.trim().substringBefore(' ').toDoubleOrNull() } else null)?.let { f to it }
            }.toMap().let { app.tryfolio.engine.Runde13b.cleanedMetrics(it) }
        }.toMap()
    }

    // Without individual fetch of missing securities, for long lists such as the Entdecken pages.
    private val FALLBACK_PARALLEL = 3

    suspend fun quotesBatchOnly(symbols: List<String>): Map<String, Quote> {
        if (symbols.isEmpty()) return emptyMap()
        val (extern, yahoo) = symbols.partition { KursQuellen.isExternalSymbol(it) }
        return externalQuotes(extern) + (if (yahoo.isEmpty()) emptyMap() else batchQuotes(yahoo))
    }

    private suspend fun batchQuotes(symbols: List<String>): Map<String, Quote> {
        if (!Quellenwahl.allowed(Q.YAHOO)) return emptyMap()
        val c = ensureCrumb() ?: return emptyMap()
        val list = symbols.joinToString(",") { enc(it) }
        val url = "$Q1/v7/finance/quote?format=json&symbols=$list&crumb=${enc(c)}"
        val body = get(url) ?: run { discardCrumb(c); return emptyMap() }
        val parsed = runCatching { json.decodeFromString<QuoteEnvelope>(body) }.getOrNull() ?: run { Quellen.recordSchemaDrift("yahoo"); return emptyMap() }
        val now = System.currentTimeMillis()
        return parsed.quoteResponse?.result.orEmpty().mapNotNull { it.toQuote(now) }.associateBy { it.symbol }
            .also { if (it.isNotEmpty()) Quellenstand.recordAnswer(Quellenrang.Datenart.KURS, Q.YAHOO) }
    }

    // Key data from the chart endpoint, works without crumb too.
    suspend fun chartQuote(symbol: String): Quote? {
        val body = get("$Q1/v8/finance/chart/${enc(symbol)}?interval=1d&range=5d") ?: return null
        return chartQuoteAus(symbol, body)
    }

    // Quote from the chart response; ChartVortag determines the previous day from candles and market time.
    internal fun chartQuoteAus(symbol: String, body: String): Quote? {
        val env = runCatching { json.decodeFromString<ChartEnvelope>(body) }.getOrNull() ?: run { Quellen.recordSchemaDrift("yahoo"); return null }
        val res = env.chart?.result?.firstOrNull() ?: return null
        val m = res.meta ?: return null
        val price = m.regularMarketPrice ?: return null
        val prev = ChartVortag.priorDayClose(
            res.timestamp, res.indicators?.quote?.firstOrNull()?.close, m.regularMarketTime, m.gmtoffset,
            m.previousClose, m.chartPreviousClose, price,
        )
        return Quote(
            symbol = m.symbol ?: symbol,
            name = (m.longName ?: m.shortName)?.let { app.tryfolio.engine.KlammerUmbruch.singleSpaced(it) } ?: Symbols.name(symbol),
            price = price,
            prevClose = prev,
            dayHigh = m.regularMarketDayHigh ?: 0.0,
            dayLow = m.regularMarketDayLow ?: 0.0,
            weekHigh52 = m.fiftyTwoWeekHigh ?: 0.0,
            weekLow52 = m.fiftyTwoWeekLow ?: 0.0,
            volume = m.regularMarketVolume ?: 0.0,
            nativeCurrency = m.currency ?: "EUR",
            nativePrice = price,
            regularPrice = price,
            exchange = m.exchangeName ?: "",
            marketState = "UNKNOWN",
            updatedAt = System.currentTimeMillis(),
            marketTime = (m.regularMarketTime ?: 0L) * 1000L,
        )
    }

    // ------------------------------------------------------------ History

    // Price series including pre- and post-market trading. For intraday ranges the day's
    // trading window provides the frame of the time axis.
    suspend fun candles(symbol: String, range: String, interval: String, prePost: Boolean = true): Series {
        if (range == "max") return candlesMax(symbol, interval, prePost)
        sourceFor(symbol)?.let { (q, k) -> return q.candlesFor(k, range, interval) }
        val kette = if (prePost) allgemein else allgemeinOhneRand
        val roh = kette.candlesFor(symbol, range, interval)
        val kanon = Symbolabbild.canonicalCycleKey(symbol)
        // Record daily closing prices of the securities in portfolio and watchlist locally; if the sources fail, the recording fills the history
        withContext(Dispatchers.IO) { Kursspur.recordIntraday(kanon, roh.candles, interval, kette.zuletztSchluessel) }
        // [0.87] Record the intraday candles of the charts 1T, 5T and 1M as well; the stored candles fill gaps of the response (market/Intradayspur.kt)
        val mitSpur = if (!prePost) roh else withContext(Dispatchers.IO) {
            Intradayspur.recordIntraday(kanon, roh.candles, interval, kette.zuletztSchluessel)
            Intradayspur.supplemented(kanon, roh, range, interval)
        }
        return Kursspur.supplemented(kanon, EigeneKurse.supplemented(kanon, mitSpur, range, interval), range, interval).orLocalIfEmpty(roh)
    }

    private val MAX_GENUG_KERZEN = 400

    // Whole history of a security (range Max): unlike range=max (quarterly values), the fetch from the beginning of time keeps the
    // weekly values. If the chain delivers only little this way, the fetch of the last ten years applies if it has more candles.
    private suspend fun candlesMax(symbol: String, interval: String, prePost: Boolean): Series {
        if (sourceFor(symbol) != null) return candles(symbol, "10y", interval, prePost)
        // Directly at Yahoo: in the chain a source with only a few own prices comes before it, which would deliver a short series
        val voll = (if (Quellenwahl.allowed(Q.YAHOO)) runCatching { Hauptquelle(false).candlesInRange(symbol, 0L, System.currentTimeMillis(), interval) }.getOrNull() else null)
            ?.takeIf { it.candles.isNotEmpty() }
            ?: runCatching { candlesBetween(symbol, 0L, System.currentTimeMillis() / 1000L, interval) }.getOrNull()
        if (voll != null && voll.candles.size >= MAX_GENUG_KERZEN) return voll
        val zehn = candles(symbol, "10y", interval, prePost)
        return if (voll != null && voll.candles.size >= zehn.candles.size) voll else zehn
    }

    // Times in seconds since 1970. Unlike with range=max the resolution is preserved,
    // with max Yahoo delivers weekly values only as quarterly values.
    suspend fun candlesBetween(symbol: String, fromSec: Long, toSec: Long, interval: String = "1d"): Series {
        sourceFor(symbol)?.let { (q, k) -> return q.candlesInRange(k, fromSec * 1000L, toSec * 1000L, interval) }
        val kanon = Symbolabbild.canonicalCycleKey(symbol)
        val roh = allgemeinOhneRand.candlesInRange(symbol, fromSec * 1000L, toSec * 1000L, interval)
        withContext(Dispatchers.IO) { Kursspur.recordIntraday(kanon, roh.candles, interval, allgemeinOhneRand.zuletztSchluessel) }
        return Kursspur.supplemented(kanon, EigeneKurse.supplemented(kanon, roh, fromSec * 1000L, toSec * 1000L, interval), fromSec * 1000L, toSec * 1000L, interval).orLocalIfEmpty(roh)
    }

    private fun Series.orLocalIfEmpty(roh: Series): Series = if (roh.candles.isEmpty() && candles.isNotEmpty()) copy(nurLokal = true) else this

    // Up to 20 securities in one query. Securities without response are missing from the map.
    suspend fun closingPrices(symbols: List<String>, range: String, interval: String = "1d"): Map<String, List<Candle>> {
        if (symbols.isEmpty()) return emptyMap()
        if (symbols.any { KursQuellen.isExternalSymbol(it) }) {
            val (extern, yahoo) = symbols.partition { KursQuellen.isExternalSymbol(it) }
            val ext = extern.mapNotNull { s -> sourceFor(s)?.let { (q, k) -> runCatching { q.candlesFor(k, range, interval).candles }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { s to it } } }.toMap()
            return ext + closingPrices(yahoo, range, interval)
        }
        // [0.90] More than 20 securities (sector phase USA with 21 sector ETFs): in chunks of 20, otherwise the last security was silently dropped
        if (symbols.size > SPARK_MAX) {
            val alle = HashMap<String, List<Candle>>()
            for (stueck in quoteChunks(symbols)) alle.putAll(closingPrices(stueck, range, interval))
            return alle
        }
        val liste = symbols.take(20).joinToString(",") { enc(it) }
        val aus = HashMap<String, List<Candle>>()
        val body = get("$Q1/v7/finance/spark?symbols=$liste&range=$range&interval=${enc(interval)}")
        val env = body?.let { b -> runCatching { json.decodeFromString<SparkEnvelope>(b) }.getOrNull() }
        for (r in env?.spark?.result.orEmpty()) {
            val d = r.response?.firstOrNull() ?: continue
            val ts = d.timestamp ?: continue
            val schluss = d.indicators?.quote?.firstOrNull()?.close ?: continue
            val kerzen = ts.indices.mapNotNull { i -> schluss.getOrNull(i)?.let { c -> Candle(ts[i] * 1000L, c, c, c, c) } }
            if (kerzen.isNotEmpty() && r.symbol.isNotBlank()) aus[r.symbol] = kerzen
        }
        // Crypto and exchange rates that Yahoo did not deliver (outage, empty response): at most six per query from the
        // sources without key
        for (s in symbols.take(20).filter { it !in aus && (KryptoFreiKurse.pairOf(it) != null || EzbKurse.pairOf(it) != null || EiaSpotKurse.seriesOf(it) != null) }.take(6)) {
            val l = runCatching { freeCandles(s, range, interval) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: continue
            aus[s] = l
        }
        return aus
    }

    // Candles from the sources without key: crypto (Kraken, Binance), exchange rate (Frankfurter) or oil and natural gas (EIA)
    private suspend fun freeCandles(symbol: String, range: String, interval: String): List<Candle> =
        (if (KryptoFreiKurse.pairOf(symbol) != null) freiKrypto else if (EiaSpotKurse.seriesOf(symbol) != null) eia else frankfurter).candlesFor(symbol, range, interval).candles

    // Mentions on Reddit according to ApeWisdom: rank, mentions and upvotes of the last 24 hours and before.
    data class Erwaehnung(
        val rang: Int, val ticker: String, val name: String, val erwaehnungen: Int, val upvotes: Int,
        val rangVorher: Int?, val erwaehnungenVorher: Int?,
    )

    // Funds are listed at ApeWisdom as "Provider - fund name"; the fund name alone is the usable label
    internal fun apeName(name: String): String = name.substringAfter(" - ", name).trim().ifEmpty { name }

    // Tickers that in posts almost always mean something other than the security (authorities, countries, technical terms)
    internal val APE_KEIN_WERT = setOf("CIA", "FBI", "IRS", "USA", "CEO", "IPO", "DD", "DTE", "AM")

    // Most mentioned stocks on Reddit via the free interface of ApeWisdom (https://apewisdom.io/api/).
    // 100 securities per page, sorted by mentions of the last 24 hours. Empty if the service does not answer.
    suspend fun apeWisdom(filter: String = "all-stocks"): List<Erwaehnung> {
        val body = get("https://apewisdom.io/api/v1.0/filter/${enc(filter)}/page/1") ?: return emptyList()
        val wurzel = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        val liste = wurzel["results"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        fun kotlinx.serialization.json.JsonObject.numberFrom(k: String): Int? =
            (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()?.toDoubleOrNull()?.toInt()
        fun kotlinx.serialization.json.JsonObject.text(k: String): String =
            (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it != "null" }.orEmpty()
        return liste.mapNotNull { e ->
            val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val ticker = o.text("ticker").trim().uppercase().takeIf { it.isNotEmpty() && it !in APE_KEIN_WERT } ?: return@mapNotNull null
            Erwaehnung(o.numberFrom("rank") ?: 0, ticker, apeName(unescape(o.text("name"))), o.numberFrom("mentions") ?: 0, o.numberFrom("upvotes") ?: 0,
                o.numberFrom("rank_24h_ago"), o.numberFrom("mentions_24h_ago"))
        }
    }

    // Securities of a region currently viewed a lot on Yahoo Finance.
    suspend fun trending(region: String, anzahl: Int = 25): List<String> {
        val body = get("$Q1/v1/finance/trending/${enc(region)}?count=$anzahl") ?: return emptyList()
        return parseYahooSymbols(body)
    }

    // Predefined lists of Yahoo Finance such as most_actives, day_gainers or day_losers.
    suspend fun screener(id: String, anzahl: Int = 25): List<String> {
        val c = ensureCrumb()
        val body = get("$Q1/v1/finance/screener/predefined/saved?scrIds=${enc(id)}&count=$anzahl&formatted=false" + (c?.let { "&crumb=${enc(it)}" } ?: ""))
            ?: return emptyList()
        return parseYahooSymbols(body)
    }

    private fun parseYahooSymbols(body: String): List<String> = runCatching {
        val r = (json.parseToJsonElement(body).jsonObject["finance"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject
        (r?.get("quotes") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("symbol")?.jsonPrimitive?.content?.takeIf { s -> s.isNotBlank() } }
    }.getOrDefault(emptyList())

    // Daily views of a Wikipedia article without bots via the Wikimedia interface, oldest first.
    // The data is free (CC0) and delayed by about a day. artikel is the title as in the address.
    suspend fun wikiPageViews(sprache: String, artikel: String, tage: Int = 60): List<Int> {
        fun dayOf(ms: Long) = java.time.LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L)).let { "%04d%02d%02d".format(it.year, it.monthValue, it.dayOfMonth) }
        val jetzt = System.currentTimeMillis()
        val bis = dayOf(jetzt - 86_400_000L)
        val von = dayOf(jetzt - tage * 86_400_000L)
        val titel = enc(java.net.URLDecoder.decode(artikel, "UTF-8").replace(' ', '_'))
        val body = get("https://wikimedia.org/api/rest_v1/metrics/pageviews/per-article/${enc(sprache)}.wikipedia/all-access/user/$titel/daily/$von/$bis")
            ?: return emptyList()
        return runCatching {
            (json.parseToJsonElement(body).jsonObject["items"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonObject)?.get("views")?.jsonPrimitive?.content?.toDoubleOrNull()?.toInt()
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun chart(url: String): Series {
        val body = get(url) ?: return Series(emptyList())
        val env = runCatching { json.decodeFromString<ChartEnvelope>(body) }.getOrNull() ?: return Series(emptyList())
        val res = env.chart?.result?.firstOrNull() ?: return Series(emptyList())
        val ts = res.timestamp ?: return Series(emptyList())
        val q = res.indicators?.quote?.firstOrNull() ?: return Series(emptyList())
        val out = ArrayList<Candle>(ts.size)
        for (i in ts.indices) {
            val close = q.close?.getOrNull(i) ?: continue
            out += Candle(
                t = ts[i] * 1000L,
                open = q.open?.getOrNull(i) ?: close,
                high = q.high?.getOrNull(i) ?: close,
                low = q.low?.getOrNull(i) ?: close,
                close = close,
                volume = q.volume?.getOrNull(i) ?: 0.0,
            )
        }
        val period = res.meta?.currentTradingPeriod
        val start = (period?.pre?.start ?: period?.regular?.start ?: 0L) * 1000L
        val end = (period?.post?.end ?: period?.regular?.end ?: 0L) * 1000L
        return Series(out, start, end)
    }

    // ------------------------------------------------------------ Dividends

    // A distribution date: ex date and amount per share in the trading currency.
    data class DividendEvent(val exDate: Long, val amount: Double)

    // Dividends of the last months from the chart endpoint (events=div).
    // Yahoo delivers only past ex dates; future dates are in the profile's calendar.
    suspend fun dividends(symbol: String, range: String = "1y"): List<DividendEvent> {
        sourceFor(symbol)?.let { (q, k) ->
            val seit = System.currentTimeMillis() - Iss.daysOf(range) * 86_400_000L
            return runCatching { q.dividendsOf(k) }.getOrDefault(emptyList()).filter { it.exDate >= seit }
        }
        // rang:dividenden:yahoo
        val body = if (Quellenwahl.allowed(Q.YAHOO)) get("$Q1/v8/finance/chart/${enc(symbol)}?interval=1d&range=$range&events=div") else null
        if (body == null) return dividendFallback(symbol, range)
        return parseDividends(body)
    }

    // All dividends since the start of the listing (period1=0 as with the daily candles of the whole history). interval: grid of the candles,
    // the dates are independent of it; "1wk" delivers the same dividends with about a fifth of the data volume.
    suspend fun allDividends(symbol: String, bisSec: Long, interval: String = "1d"): List<DividendEvent> {
        sourceFor(symbol)?.let { (q, k) -> return runCatching { q.dividendsOf(k) }.getOrDefault(emptyList()).filter { it.exDate <= bisSec * 1000L } }
        val body = if (Quellenwahl.allowed(Q.YAHOO)) get("$Q1/v8/finance/chart/${enc(symbol)}?interval=$interval&period1=0&period2=$bisSec&events=div") else null
        if (body == null) return dividendFallback(symbol, null).filter { it.exDate <= bisSec * 1000L }
        return parseDividends(body)
    }

    // [0.81] Same ranking for both queries: without response from Yahoo Massive, then Tiingo, each with own key and
    // only if its history covers the range completely (range null: whole history, then only Tiingo with its ten years).
    private suspend fun dividendFallback(symbol: String, range: String?): List<DividendEvent> {
        val tage = (if (range == null) TiingoKurse.rangeInDays("10y") else TiingoKurse.rangeInDays(range)) ?: return emptyList()
        val seit = System.currentTimeMillis() - tage * 86_400_000L
        // rang:dividenden:massive
        if (range != null && MassiveKurse.rangeInDays(range) != null && Quellenwahl.allowed(Q.MASSIVE)) {
            val m = runCatching { rueckfall.dividendsOf(symbol) }.getOrDefault(emptyList()).filter { it.exDate >= seit }
            if (m.isNotEmpty()) { Quellenstand.recordAnswer(Quellenrang.Datenart.DIVIDENDEN, Q.MASSIVE); return m }
        }
        // rang:dividenden:tiingo
        if (!Quellenwahl.allowed(Q.TIINGO)) return emptyList()
        return runCatching { tiingo.dividendsOf(symbol) }.getOrDefault(emptyList()).let { l -> if (range == null) l else l.filter { it.exDate >= seit } }
            .also { if (it.isNotEmpty()) Quellenstand.recordAnswer(Quellenrang.Datenart.DIVIDENDEN, Q.TIINGO) }
    }

    private fun parseDividends(body: String?): List<DividendEvent> {
        if (body == null) return emptyList()
        val env = runCatching { json.decodeFromString<ChartEnvelope>(body) }.getOrNull() ?: return emptyList()
        val divs = env.chart?.result?.firstOrNull()?.events?.dividends ?: return emptyList()
        return divs.values.mapNotNull { d ->
            val ts = d.date ?: return@mapNotNull null
            val amt = d.amount ?: return@mapNotNull null
            if (amt <= 0) null else DividendEvent(ts * 1000L, amt)
        }.sortedBy { it.exDate }
    }

    // The largest positions of a fund (module topHoldings) for the reverse search: tickers with weight in percent.
    // Only with Yahoo Finance switched on. code 0: no response (also without crumb), 403 and 429: blocked.
    class EtfTop(val code: Int, val positionen: List<Pair<String, Double>>)

    suspend fun etfTop(symbol: String): EtfTop {
        if (!Quellenwahl.allowed(Q.YAHOO)) return EtfTop(0, emptyList())
        val c = ensureCrumb() ?: return EtfTop(0, emptyList())
        val a = buildRequest("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=topHoldings&crumb=${enc(c)}")
        if (a.code == 401) discardCrumb(c)
        val liste = a.text?.let { t ->
            runCatching {
                json.parseToJsonElement(t).jsonObject["quoteSummary"]?.jsonObject?.get("result")?.let { it as? JsonArray }
                    ?.firstOrNull()?.jsonObject?.get("topHoldings")?.jsonObject?.get("holdings") as? JsonArray
            }.getOrNull()
        }.orEmpty().mapNotNull { h ->
            val o = h as? JsonObject ?: return@mapNotNull null
            val s = o["symbol"]?.jsonPrimitive?.content.orEmpty().trim()
            val raw = (o["holdingPercent"] as? JsonObject)?.get("raw")?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@mapNotNull null
            if (s.isEmpty() || raw <= 0) null else s to Math.round(raw * 10_000.0) / 100.0
        }
        return EtfTop(a.code, liste)
    }

    // Fund profile for the ETF products in the stock finder (quoteSummary, modules fundProfile and summaryDetail): expense ratio, family, category,
    // volume, yield. code 0: no response or Yahoo switched off, 403 and 429: blocked (the collection then aborts).
    class EtfProfilAntwort(val code: Int, val profil: app.tryfolio.engine.EtfProdukte.Profil?)

    suspend fun etfProfil(symbol: String): EtfProfilAntwort {
        if (!Quellenwahl.allowed(Q.YAHOO)) return EtfProfilAntwort(0, null)
        val c = ensureCrumb() ?: return EtfProfilAntwort(0, null)
        val a = buildRequest("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=fundProfile,summaryDetail&crumb=${enc(c)}")
        if (a.code == 401) discardCrumb(c)
        return EtfProfilAntwort(a.code, a.text?.let { app.tryfolio.engine.EtfProdukte.parseEtfProfile(it) })
    }

    // Largest positions, sectors and asset classes of a fund (quoteSummary, module topHoldings); null without data.
    suspend fun etfHoldings(symbol: String): app.tryfolio.engine.Durchschau.Bestand? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=topHoldings,fundProfile&crumb=${enc(c)}") ?: return null
        val ergebnis = runCatching {
            json.parseToJsonElement(body).jsonObject["quoteSummary"]?.jsonObject?.get("result")?.let { it as? JsonArray }
                ?.firstOrNull()?.jsonObject
        }.getOrNull()
        val th = ergebnis?.get("topHoldings") as? JsonObject ?: JsonObject(emptyMap())
        if (ergebnis == null) return null
        // TER (5.94): fundProfile.feesExpensesInvestment.annualReportExpenseRatio as a fraction
        val kosten = ((ergebnis["fundProfile"] as? JsonObject)?.get("feesExpensesInvestment") as? JsonObject)?.get("annualReportExpenseRatio")
        fun raw(e: JsonElement?): Double = when (e) {
            is JsonObject -> e["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
            null -> 0.0
            else -> runCatching { e.jsonPrimitive.content.toDoubleOrNull() }.getOrNull() ?: 0.0
        }
        val positionen = (th["holdings"] as? JsonArray).orEmpty().mapNotNull { h ->
            val o = h as? JsonObject ?: return@mapNotNull null
            val a = raw(o["holdingPercent"]).takeIf { it > 0 } ?: return@mapNotNull null
            val s = o["symbol"]?.jsonPrimitive?.content.orEmpty()
            app.tryfolio.engine.Durchschau.Position(s, o["holdingName"]?.jsonPrimitive?.content.orEmpty().ifBlank { s }, a)
        }
        val branchen = (th["sectorWeightings"] as? JsonArray).orEmpty().mapNotNull { e ->
            val (k, v) = (e as? JsonObject)?.entries?.firstOrNull() ?: return@mapNotNull null
            val a = raw(v).takeIf { it > 0 } ?: return@mapNotNull null
            app.tryfolio.engine.Durchschau.sectorBubble(k) to a
        }.sortedByDescending { it.second }
        val ter = raw(kosten).takeIf { it > 0 && it < 0.05 }?.times(100)
        if (positionen.isEmpty() && branchen.isEmpty() && ter == null) return null
        return app.tryfolio.engine.Durchschau.Bestand(
            positionen, branchen, raw(th["stockPosition"]), raw(th["bondPosition"]), raw(th["cashPosition"]),
            ter = ter,
        )
    }

    // Stock splits of the last ten years (monthly candles keep the response small). The time is the start of the
    // split day in UTC.
    suspend fun splits(symbol: String, bereich: String = "10y"): List<app.tryfolio.engine.Splits.Split>? {
        sourceFor(symbol)?.let { (q, k) -> return runCatching { q.splits(k) }.getOrNull() }
        // rang:splits:yahoo
        val body = (if (Quellenwahl.allowed(Q.YAHOO)) get("$Q1/v8/finance/chart/${enc(symbol)}?interval=1mo&range=$bereich&events=split") else null)
            // rang:splits:tiingo
            ?: return if (Quellenwahl.allowed(Q.TIINGO)) runCatching { tiingo.splitsOrNull(symbol) }.getOrNull() else null
        val env = runCatching { json.decodeFromString<ChartEnvelope>(body) }.getOrNull() ?: return null
        val splits = env.chart?.result?.firstOrNull()?.events?.splits ?: return emptyList()
        return splits.values.mapNotNull { s ->
            val ts = s.date ?: return@mapNotNull null
            val z = s.numerator?.takeIf { it > 0 } ?: return@mapNotNull null
            val n = s.denominator?.takeIf { it > 0 } ?: return@mapNotNull null
            app.tryfolio.engine.Splits.Split(ts * 1000L / 86_400_000L * 86_400_000L, z, n)
        }.sortedBy { it.t }
    }

    // ------------------------------------------------------------ Master data, metrics, financials

    // A reporting period of the financials: revenue and earnings in the reporting currency.
    @Serializable
    data class FinPeriod(val label: String, val endDate: Long, val revenue: Double, val earnings: Double,
                         val grossProfit: Double = 0.0, val operatingIncome: Double = 0.0)

    @Serializable
    data class EpsPeriod(val label: String, val actual: Double, val estimate: Double)

    @Serializable
    data class Profile(
        val financialCurrency: String = "",
        val description: String = "",
        val sector: String = "",
        val industry: String = "",
        val country: String = "",
        val website: String = "",
        // Investor relations page from the company profile; empty if the source names none
        val irWebsite: String = "",
        val employees: Int = 0,
        val targetPrice: Double = 0.0,
        val targetLow: Double = 0.0,
        val targetHigh: Double = 0.0,
        val recommendation: String = "",
        val recommendationMean: Double = 0.0,
        val analystCount: Int = 0,
        // Fetch time of the analyst values (price targets, recommendation, count); 0 for older stored profiles
        val analystenStand: Long = 0L,
        val eps: Double = 0.0,
        val forwardPe: Double = 0.0,
        // Expected earnings per share (Yahoo or analyst estimate), 0 = unknown; basis of the plausibility check
        val epsErwartet: Double = 0.0,
        val priceToBook: Double = 0.0,
        val beta: Double = 0.0,
        val dividendYield: Double = 0.0,
        val dividendRate: Double = 0.0,
        val payoutRatio: Double = 0.0,
        val enterpriseValue: Double = 0.0,
        val revenue: Double = 0.0,
        val ebitda: Double = 0.0,
        val netIncome: Double = 0.0,
        val revenueGrowth: Double = 0.0,
        val earningsGrowth: Double = 0.0,
        val grossMargin: Double = 0.0,
        val operatingMargin: Double = 0.0,
        val profitMargin: Double = 0.0,
        val totalCash: Double = 0.0,
        val totalDebt: Double = 0.0,
        val freeCashflow: Double = 0.0,
        val operatingCashflow: Double = 0.0,
        val returnOnEquity: Double = 0.0,
        val totalAssets: Double = 0.0,
        val totalLiabilities: Double = 0.0,
        val equity: Double = 0.0,
        val earningsDate: Long = 0L,
        val earningsEstimate: Double = 0.0,
        val exDividendDate: Long = 0L,
        val dividendDate: Long = 0L,
        val yearly: List<FinPeriod> = emptyList(),
        val quarterly: List<FinPeriod> = emptyList(),
        val epsHistory: List<EpsPeriod> = emptyList(),
        val shortName: String = "",
        val longName: String = "",
        // For the metric comparison (since 5.91): P/E, P/S, EV/EBITDA, debt to equity (ratio),
        // price and market capitalization in the trading currency
        val trailingPe: Double = 0.0,
        val priceToSales: Double = 0.0,
        val evToEbitda: Double = 0.0,
        val debtToEquity: Double = 0.0,
        val currentPrice: Double = 0.0,
        val marketCap: Double = 0.0,
        // 5.92: further metrics for the sheet „Alle Kennzahlen“ (fractions in percent as above)
        val mehr: MehrKennzahlen = MehrKennzahlen(),
        // Name of the chief executive from the company profile, "" if the source names none
        val chief: String = "",
        // 5.97: expectations for the next quarterly figures and history of the last ones (Quartalsblick)
        val quartal: Quartalsblick.Daten? = null,
        // [0.81] Fields that Yahoo left empty and that are computed from the SEC statements (SecRueckfall.Feld); empty if everything comes from Yahoo
        val secFelder: List<String> = emptyList(),
        // [0.88 Welle 3] Fields supplemented from the ESEF statements (filings.xbrl.org) (EsefRueckfall); empty if everything comes from Yahoo
        val esefFelder: List<String> = emptyList(),
        // Set by ProfilPlausibel: the source's per-share values do not fit the totals and have been emptied
        val jeAktieGesperrt: Boolean = false,
        // Set by ProfilPlausibel: P/E and EPS are computed from market capitalization, net profit and share count
        val kgvAbgeglichen: Boolean = false,
        // [0.83] Estimate revisions (earningsTrend: epsTrend, epsRevisions) for current and next year; empty without data
        val revisionen: List<app.tryfolio.engine.Revisionen.Eingabe> = emptyList(),
    )

    // Further metrics from defaultKeyStatistics, financialData, summaryDetail, majorHoldersBreakdown, earningsTrend
    // and calendarEvents (5.92). Fractions in percent, amounts in the reporting currency, 0 = no data.
    @Serializable
    data class MehrKennzahlen(
        val peg: Double = 0.0,
        val gesamtkapitalRendite: Double = 0.0,
        val ebitdaMarge: Double = 0.0,
        val liquiditaet1: Double = 0.0,
        val liquiditaet2: Double = 0.0,
        val dividendeFuenfJahre: Double = 0.0,
        val leerQuote: Double = 0.0,
        val leerTage: Double = 0.0,
        val leerAktien: Double = 0.0,
        val leerAktienVormonat: Double = 0.0,
        val insider: Double = 0.0,
        val institutionen: Double = 0.0,
        val aktien: Double = 0.0,
        // Several share classes recognizable, but no reliable total number: the number of shares only counts one class
        val aktienNurGattung: Boolean = false,
        val buchwertJeAktie: Double = 0.0,
        val quartalEnde: Long = 0L,
        val jahrEnde: Long = 0L,
        val gewinnErwartet: Double = 0.0,
        val kurszielMedian: Double = 0.0,
        val gewinnWachstumJahr: Double = 0.0,
        val gewinnWachstumFolgejahr: Double = 0.0,
        val umsatzWachstumFolgejahr: Double = 0.0,
        val umsatzErwartet: Double = 0.0,
        val jahresVeraenderung: Double = 0.0,
    )

    // Analyst assessments (5.92): distribution of the last months (recommendationTrend, current month first)
    // and individual upgrades and downgrades with price target (upgradeDowngradeHistory, newest first; Yahoo only carries them
    // for US stocks).
    data class Analystenverlauf(
        val verteilung: List<app.tryfolio.engine.Analystenbilanz.Verteilung>,
        val urteile: List<app.tryfolio.engine.Analystenbilanz.Urteil>,
    )

    // Needs the crumb; null without response.
    suspend fun analystSituation(symbol: String): Analystenverlauf? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=recommendationTrend,upgradeDowngradeHistory&crumb=${enc(c)}")
            ?: run { discardCrumb(c); return null }
        return runCatching {
            val r = (json.parseToJsonElement(body).jsonObject["quoteSummary"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject
                ?: return null
            fun numberFrom(o: JsonObject, k: String): Double = when (val v = o[k]) {
                null -> 0.0
                is JsonObject -> v["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
                else -> (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
            }
            fun text(o: JsonObject, k: String): String = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it != "null" }.orEmpty()
            val verteilung = ((r["recommendationTrend"] as? JsonObject)?.get("trend") as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                app.tryfolio.engine.Analystenbilanz.Verteilung(
                    text(o, "period"), numberFrom(o, "strongBuy").toInt(), numberFrom(o, "buy").toInt(), numberFrom(o, "hold").toInt(),
                    numberFrom(o, "sell").toInt(), numberFrom(o, "strongSell").toInt(),
                )
            }
            val urteile = ((r["upgradeDowngradeHistory"] as? JsonObject)?.get("history") as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val t = numberFrom(o, "epochGradeDate").toLong() * 1000L
                val haus = text(o, "firm").trim()
                if (t <= 0 || haus.isBlank()) return@mapNotNull null
                app.tryfolio.engine.Analystenbilanz.Urteil(
                    haus, t, text(o, "toGrade"), text(o, "fromGrade"), text(o, "action"), numberFrom(o, "currentPriceTarget"), numberFrom(o, "priorPriceTarget"),
                )
            }
            Analystenverlauf(verteilung, urteile)
        }.getOrNull()
    }

    // Largest institutional holders and funds as well as shares of insiders and institutions (quoteSummary); needs the crumb.
    suspend fun holdersOf(symbol: String): Halter.Daten? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=institutionOwnership,fundOwnership,majorHoldersBreakdown&crumb=${enc(c)}")
            ?: run { discardCrumb(c); return null }
        return Halter.parse(body)
    }

    // Needs the same crumb as the batch query, without it the profile stays empty.
    // Fallback for analysts and earnings history (08.12.2026): only the modules financialData, recommendationTrend and earningsHistory in a
    // slim query. It applies where the full profile delivers no analysts or no earnings history. The result is a profile with only these fields; null without response or without usable data.
    suspend fun leanProfile(anfrage: String): Profile? {
        if (!Quellenwahl.allowed(Q.YAHOO)) return null
        val symbol = Kursarchiv.fallbackSymbol(anfrage) ?: anfrage
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=financialData,recommendationTrend,earningsHistory&crumb=${enc(c)}") ?: return null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val r = root["quoteSummary"]?.jsonObject?.get("result")?.let { it as? JsonArray }?.firstOrNull()?.jsonObject ?: return null
        val fin = r["financialData"] as? JsonObject
        fun raw(o: JsonObject?, key: String): Double = when (val v = o?.get(key)) {
            null -> 0.0
            is JsonObject -> v["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
            else -> v.jsonPrimitive.content.toDoubleOrNull() ?: 0.0
        }
        fun str(o: JsonObject?, key: String): String = (o?.get(key) as? JsonElement)?.let { e ->
            if (e is JsonObject) e["fmt"]?.jsonPrimitive?.content else e.jsonPrimitive.content
        }.orEmpty().takeIf { it != "null" }.orEmpty()
        val verteilung = (r["recommendationTrend"] as? JsonObject)?.get("trend") as? JsonArray
        val anzahl = verteilung.orEmpty().firstNotNullOfOrNull { e ->
            val o = e as? JsonObject ?: return@firstNotNullOfOrNull null
            if (o["period"]?.jsonPrimitive?.content != "0m") return@firstNotNullOfOrNull null
            listOf("strongBuy", "buy", "hold", "sell", "strongSell").sumOf { k -> raw(o, k).toInt() }.takeIf { it > 0 }
        } ?: raw(fin, "numberOfAnalystOpinions").toInt()
        val quartal = Quartalsblick.parseQuarterOverviewText(body)
        val eps = quartal?.verlauf.orEmpty().mapNotNull { q -> EpsPeriod(q.ende, q.ist ?: return@mapNotNull null, q.erwartet ?: return@mapNotNull null) }
        val p = Profile(
            financialCurrency = str(fin, "financialCurrency"),
            targetPrice = raw(fin, "targetMeanPrice"), targetLow = raw(fin, "targetLowPrice"), targetHigh = raw(fin, "targetHighPrice"),
            recommendation = str(fin, "recommendationKey"), recommendationMean = raw(fin, "recommendationMean"),
            analystCount = anzahl, analystenStand = System.currentTimeMillis(), quartal = quartal, epsHistory = eps,
        )
        return p.takeIf { it.targetPrice > 0 || it.analystCount > 0 || it.recommendation.isNotBlank() || eps.isNotEmpty() }
    }

    suspend fun profile(anfrage: String): Profile? {
        // [0.78] Securities of further price sources: company data for the last known state under the substitute ticker
        val symbol = Kursarchiv.fallbackSymbol(anfrage) ?: anfrage
        val c = ensureCrumb() ?: return null
        val modules = "assetProfile,financialData,defaultKeyStatistics,summaryDetail,calendarEvents,earnings,earningsHistory," +
            "incomeStatementHistory,incomeStatementHistoryQuarterly,balanceSheetHistory,cashflowStatementHistory,price," +
            "majorHoldersBreakdown,earningsTrend,recommendationTrend"
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=$modules&crumb=${enc(c)}")
            ?: run { discardCrumb(c); return null }
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val r = root["quoteSummary"]?.jsonObject?.get("result")?.let { it as? JsonArray }?.firstOrNull()?.jsonObject ?: return null

        fun obj(name: String): JsonObject? = r[name] as? JsonObject
        fun raw(o: JsonObject?, key: String): Double = when (val v = o?.get(key)) {
            null -> 0.0
            is JsonObject -> v["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
            else -> v.jsonPrimitive.content.toDoubleOrNull() ?: 0.0
        }
        fun str(o: JsonObject?, key: String): String = (o?.get(key) as? JsonElement)?.let { e ->
            if (e is JsonObject) e["fmt"]?.jsonPrimitive?.content else e.jsonPrimitive.content
        }.orEmpty().takeIf { it != "null" }.orEmpty()

        val ap = obj("assetProfile")
        val fin = obj("financialData")
        val key = obj("defaultKeyStatistics")
        val sum = obj("summaryDetail")
        val cal = obj("calendarEvents")
        val earn = obj("earnings")
        val price = obj("price")

        fun periods(arr: JsonElement?): List<FinPeriod> = (arr as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val label = o["date"]?.jsonPrimitive?.content ?: return@mapNotNull null
            FinPeriod(label, 0L, raw(o, "revenue"), raw(o, "earnings"))
        }
        val chart = earn?.get("financialsChart") as? JsonObject
        var yearly = periods(chart?.get("yearly"))
        var quarterly = periods(chart?.get("quarterly"))

        // More detailed profit and loss statement, if available
        fun statements(module: String): List<FinPeriod> =
            ((obj(module)?.get("incomeStatementHistory")) as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val end = raw(o, "endDate").toLong() * 1000L
                if (end <= 0) return@mapNotNull null
                FinPeriod(str(o, "endDate"), end, raw(o, "totalRevenue"), raw(o, "netIncome"), raw(o, "grossProfit"), raw(o, "operatingIncome"))
            }
        val isY = statements("incomeStatementHistory")
        val isQ = statements("incomeStatementHistoryQuarterly")
        if (yearly.isEmpty() && isY.isNotEmpty()) yearly = isY.sortedBy { it.endDate }.map { it.copy(label = it.label.take(4)) }
        else if (isY.isNotEmpty()) yearly = yearly.map { y -> isY.firstOrNull { it.label.startsWith(y.label) }?.let { y.copy(endDate = it.endDate, grossProfit = it.grossProfit, operatingIncome = it.operatingIncome) } ?: y }
        if (quarterly.isEmpty() && isQ.isNotEmpty()) quarterly = isQ.sortedBy { it.endDate }

        // Same series as in the Quartalsblick: only quarters with reported and expected value, missing ones are never 0
        val quartal = Quartalsblick.readFrom(r)
        val eps = quartal?.verlauf.orEmpty().mapNotNull { q ->
            EpsPeriod(q.ende, q.ist ?: return@mapNotNull null, q.erwartet ?: return@mapNotNull null)
        }
        val bs = ((obj("balanceSheetHistory")?.get("balanceSheetStatements")) as? JsonArray)?.firstOrNull() as? JsonObject
        val cf = ((obj("cashflowStatementHistory")?.get("cashflowStatements")) as? JsonArray)?.firstOrNull() as? JsonObject
        val earningsDates = (cal?.get("earnings") as? JsonObject)?.get("earningsDate") as? JsonArray
        val earningsDate = (earningsDates?.firstOrNull() as? JsonObject)?.let { raw(it, "raw").takeIf { v -> v > 0 } ?: it["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0 } ?: 0.0
        val earningsAvg = ((cal?.get("earnings") as? JsonObject)?.get("earningsAverage"))?.let { e -> if (e is JsonObject) raw(e, "raw") else e.jsonPrimitive.content.toDoubleOrNull() ?: 0.0 } ?: 0.0

        // Earnings of the last twelve months implausible against the expectation (data error of the source): P/E, price-to-book and EPS stay empty
        // If forwardEps is missing, the analyst estimate of the current or next year counts as expectation
        fun trendEps(periode: String): Double? = ((obj("earningsTrend")?.get("trend")) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it["period"]?.jsonPrimitive?.content == periode }?.let { raw(it["earningsEstimate"] as? JsonObject, "avg") }?.takeIf { it > 0.0 }
        val epsErw = app.tryfolio.engine.Runde14z.expectedEps(raw(key, "forwardEps"), trendEps("0y"), trendEps("+1y"))
        val trailingBad = app.tryfolio.engine.Runde14z.isEarningsUnusable(raw(key, "trailingEps"), epsErw, raw(sum, "trailingPE"))
        return Profile(
            financialCurrency = str(fin, "financialCurrency").ifBlank { str(earn, "financialCurrency") },
            description = str(ap, "longBusinessSummary"),
            sector = str(ap, "sector"),
            industry = str(ap, "industry"),
            country = str(ap, "country"),
            website = str(ap, "website"),
            irWebsite = str(ap, "irWebsite"),
            chief = chiefFrom(ap),
            employees = raw(ap, "fullTimeEmployees").toInt(),
            targetPrice = raw(fin, "targetMeanPrice"),
            targetLow = raw(fin, "targetLowPrice"),
            targetHigh = raw(fin, "targetHighPrice"),
            recommendation = str(fin, "recommendationKey"),
            recommendationMean = raw(fin, "recommendationMean"),
            // The number of analysts is the sum of the current month's distribution (all five levels, also sell and
            // strong sell), the same number as in the sheet; without distribution the source's number of assessments
            analystCount = ((obj("recommendationTrend")?.get("trend") as? JsonArray).orEmpty().firstNotNullOfOrNull { e ->
                val o = e as? JsonObject ?: return@firstNotNullOfOrNull null
                if (o["period"]?.jsonPrimitive?.content != "0m") return@firstNotNullOfOrNull null
                listOf("strongBuy", "buy", "hold", "sell", "strongSell").sumOf { k -> raw(o, k).toInt() }.takeIf { it > 0 }
            }) ?: raw(fin, "numberOfAnalystOpinions").toInt(),
            analystenStand = System.currentTimeMillis(),
            eps = if (trailingBad) 0.0 else raw(key, "trailingEps"),
            // [0.90] Toyota and others: forwardPE is only in summaryDetail
            forwardPe = raw(key, "forwardPE").takeIf { it != 0.0 } ?: raw(sum, "forwardPE"),
            epsErwartet = epsErw ?: 0.0,
            // Reconcile price-to-book with P/E and return on equity (depositary receipts: price in dollars, book value in rupees)
            priceToBook = if (trailingBad) 0.0 else app.tryfolio.engine.Runde10c.consistentPb(raw(key, "priceToBook"), raw(sum, "trailingPE"), raw(fin, "returnOnEquity") * 100.0, str(ap, "country")),
            beta = raw(key, "beta"),
            dividendYield = if (trailingBad && raw(sum, "dividendRate") > (epsErw ?: 0.0)) 0.0 else raw(sum, "dividendYield") * 100.0,
            dividendRate = if (trailingBad && raw(sum, "dividendRate") > (epsErw ?: 0.0)) 0.0 else raw(sum, "dividendRate"),
            payoutRatio = raw(sum, "payoutRatio") * 100.0,
            enterpriseValue = raw(key, "enterpriseValue"),
            revenue = raw(fin, "totalRevenue"),
            ebitda = raw(fin, "ebitda"),
            netIncome = yearly.lastOrNull()?.earnings ?: 0.0,
            // Change from the prior-year quarter only if the latest quarter per the provider (mostRecentQuarter) is not older than
            // QuartalFrische.MAX_TAGE. The quarterly chart (financialsChart) can be much older without the change being so (ASR: chart up to 4Q2017, quarter 30.06.2026).
            revenueGrowth = if (app.tryfolio.engine.QuartalFrische.isStaleMillis((raw(key, "mostRecentQuarter") * 1000.0).toLong(), System.currentTimeMillis())) 0.0 else raw(fin, "revenueGrowth") * 100.0,
            earningsGrowth = if (app.tryfolio.engine.QuartalFrische.isStaleMillis((raw(key, "mostRecentQuarter") * 1000.0).toLong(), System.currentTimeMillis())) 0.0 else raw(fin, "earningsGrowth") * 100.0,
            grossMargin = raw(fin, "grossMargins") * 100.0,
            operatingMargin = raw(fin, "operatingMargins") * 100.0,
            profitMargin = raw(fin, "profitMargins") * 100.0,
            totalCash = raw(fin, "totalCash"),
            totalDebt = raw(fin, "totalDebt"),
            // A free cash flow above the operating one is an error of the source (investments are never negative): no value (round 8b, 974)
            freeCashflow = app.tryfolio.engine.Runde8bLogik.unleveredCashFlow(raw(fin, "operatingCashflow"), raw(fin, "freeCashflow")),
            operatingCashflow = raw(fin, "operatingCashflow"),
            // [3011] ROE from the statements (annual profit by equity), fallback the source's return
            returnOnEquity = app.tryfolio.engine.RoeEinheitlich.percentOf(yearly.lastOrNull()?.earnings ?: 0.0, raw(bs, "totalStockholderEquity"), raw(fin, "returnOnEquity") * 100.0),
            totalAssets = raw(bs, "totalAssets"),
            totalLiabilities = raw(bs, "totalLiab"),
            equity = raw(bs, "totalStockholderEquity"),
            earningsDate = earningsDate.toLong() * 1000L,
            earningsEstimate = earningsAvg,
            exDividendDate = raw(cal, "exDividendDate").toLong() * 1000L,
            dividendDate = raw(cal, "dividendDate").toLong() * 1000L,
            yearly = yearly,
            quarterly = quarterly,
            epsHistory = eps,
            shortName = str(price, "shortName"),
            longName = str(price, "longName"),
            trailingPe = if (trailingBad) 0.0 else raw(sum, "trailingPE"),
            priceToSales = raw(sum, "priceToSalesTrailing12Months"),
            evToEbitda = raw(key, "enterpriseToEbitda"),
            // Yahoo states the ratio in percent
            debtToEquity = raw(fin, "debtToEquity") / 100.0,
            currentPrice = raw(fin, "currentPrice"),
            marketCap = raw(price, "marketCap").takeIf { it > 0 } ?: raw(sum, "marketCap"),
            mehr = run {
                val halter = obj("majorHoldersBreakdown")
                // Growth expectation per period: 0y current, +1y following fiscal year
                val trend = ((obj("earningsTrend")?.get("trend")) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                fun expectationOf(periode: String, teil: String): Double =
                    trend.firstOrNull { it["period"]?.jsonPrimitive?.content == periode }?.let { raw(it[teil] as? JsonObject, "growth") } ?: 0.0
                val earnCal = cal?.get("earnings") as? JsonObject
                val aktienWahl = app.tryfolio.engine.Aktienzahl.chooseValue(
                    raw(key, "sharesOutstanding"), raw(key, "impliedSharesOutstanding").takeIf { it > 0 },
                    raw(price, "marketCap").takeIf { it > 0 } ?: raw(sum, "marketCap"), raw(price, "regularMarketPrice").takeIf { it > 0 },
                    app.tryfolio.engine.Aktienzahl.isDepositaryReceipt(str(price, "longName") + " " + str(price, "shortName"), str(ap, "country"), str(price, "currency").ifBlank { null }),
                )
                MehrKennzahlen(
                    peg = if (trailingBad) 0.0 else raw(key, "pegRatio"),
                    gesamtkapitalRendite = raw(fin, "returnOnAssets") * 100.0,
                    ebitdaMarge = raw(fin, "ebitdaMargins") * 100.0,
                    liquiditaet1 = raw(fin, "currentRatio"),
                    liquiditaet2 = raw(fin, "quickRatio"),
                    // Yahoo states this value already in percent
                    dividendeFuenfJahre = raw(sum, "fiveYearAvgDividendYield"),
                    leerQuote = raw(key, "shortPercentOfFloat") * 100.0,
                    leerTage = raw(key, "shortRatio"),
                    leerAktien = raw(key, "sharesShort"),
                    leerAktienVormonat = raw(key, "sharesShortPriorMonth"),
                    insider = (raw(halter, "insidersPercentHeld").takeIf { it > 0 } ?: raw(key, "heldPercentInsiders")) * 100.0,
                    institutionen = (raw(halter, "institutionsPercentHeld").takeIf { it > 0 } ?: raw(key, "heldPercentInstitutions")) * 100.0,
                    // Several share classes (Novo Nordisk): sharesOutstanding counts only one, impliedSharesOutstanding all (Aktienzahl.waehle)
                    aktien = aktienWahl.aktien,
                    aktienNurGattung = aktienWahl.nurGattung,
                    buchwertJeAktie = if (trailingBad) 0.0 else raw(key, "bookValue"),
                    // End of the latest quarter and of the last fiscal year per the provider, in ms (0 = no data)
                    quartalEnde = (raw(key, "mostRecentQuarter") * 1000.0).toLong(), jahrEnde = (raw(key, "lastFiscalYearEnd") * 1000.0).toLong(),
                    gewinnErwartet = raw(key, "forwardEps"),
                    kurszielMedian = raw(fin, "targetMedianPrice"),
                    gewinnWachstumJahr = expectationOf("0y", "earningsEstimate") * 100.0,
                    gewinnWachstumFolgejahr = expectationOf("+1y", "earningsEstimate") * 100.0,
                    umsatzWachstumFolgejahr = expectationOf("+1y", "revenueEstimate") * 100.0,
                    umsatzErwartet = raw(earnCal, "revenueAverage"),
                    jahresVeraenderung = raw(key, "52WeekChange") * 100.0,
                )
            },
            quartal = quartal,
            revisionen = app.tryfolio.engine.Revisionen.readFrom(obj("earningsTrend")?.get("trend") as? JsonArray),
        )
    }

    // Annual statements of the last four years (raw text of ws/fundamentals-timeseries) for Piotroski and Altman,
    // without crumb. felder: names like annualNetIncome; null without response.
    suspend fun annualStatements(symbol: String, felder: List<String>): String? {
        val bis = System.currentTimeMillis() / 1000L
        return get("$Q1/ws/fundamentals-timeseries/v1/finance/timeseries/${enc(symbol)}?type=${felder.joinToString(",")}&period1=1500000000&period2=$bis")
    }

    // Similar securities according to Yahoo (those who view one also view these), without crumb.
    suspend fun similarStocks(symbol: String): List<String> {
        val body = get("$Q1/v6/finance/recommendationsbysymbol/${enc(symbol)}") ?: return emptyList()
        return runCatching {
            val r = (json.parseToJsonElement(body).jsonObject["finance"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject
            (r?.get("recommendedSymbols") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("symbol")?.jsonPrimitive?.content?.takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
    }

    // Sector or industry page of Yahoo (companies with weight, sub-industries, largest funds)
    suspend fun sectorRawJson(schluessel: String, istBranche: Boolean): String? {
        val c = ensureCrumb() ?: return null
        val art = if (istBranche) "industries" else "sectors"
        val body = get("$Q1/v1/finance/$art/${enc(schluessel)}?formatted=true&withReturns=true&lang=en-US&region=US&crumb=${enc(c)}")
        if (body == null) discardCrumb(c)
        return body
    }

    // ------------------------------------------------------------ News

    @Serializable
    data class NewsItem(
        val title: String, val link: String, val published: Long, val summary: String = "", val source: String = "",
        // The summary ends in the middle of the text; the sheet shows the fade there.
        val summaryGekuerzt: Boolean = false,
    ) {
        val id: String get() = link.ifBlank { title }
    }

    private val itemRegex = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
    private val titleRegex = Regex("<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</title>", RegexOption.DOT_MATCHES_ALL)
    private val linkRegex = Regex("<link>(.*?)</link>", RegexOption.DOT_MATCHES_ALL)
    private val dateRegex = Regex("<pubDate>(.*?)</pubDate>", RegexOption.DOT_MATCHES_ALL)
    private val descRegex = Regex("<description>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</description>", RegexOption.DOT_MATCHES_ALL)

    // Rss.text reads the encoding from the XML header line. Only successful responses, at most 2 MB.
    // Nothing that identifies the person is sent along.
    suspend fun feedBytes(url: String, kopf: Map<String, String> = emptyMap()): ByteArray? =
        bytes(url, "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.8", 2_000_000, kopf)

    // HTTP status (0 without connection) and text, also on errors. kopf: header lines with names in lowercase.
    data class Antwort(val code: Int, val text: String?, val kopf: Map<String, String> = emptyMap()) {
        val ok: Boolean get() = code in 200..299 && text != null
    }

    // GET, with formular as POST (application/x-www-form-urlencoded), kopf for additional header lines.
    // For POST bodies also with another methode or a JSON body json.
    suspend fun buildRequest(
        url: String, kopf: Map<String, String> = emptyMap(), formular: List<Pair<String, String>>? = null, max: Int = 4_000_000,
        methode: String? = null, json: String? = null, lesezeitS: Int = 0,
    ): Antwort {
        // [0.81] Only plain fetches (GET) run through the gate; language models and forms (POST) need their slots
        if (formular != null || json != null || (methode != null && methode != "GET")) return ungatedRequest(url, kopf, formular, max, methode, json, lesezeitS)
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?')
        return schleuse.withHostPriority(host) { ungatedRequest(url, kopf, formular, max, methode, json, lesezeitS) }
    }

    private suspend fun ungatedRequest(
        url: String, kopf: Map<String, String>, formular: List<Pair<String, String>>?, max: Int, methode: String?, json: String?, lesezeitS: Int,
    ): Antwort =
        suspendCancellableCoroutine { continuation ->
            val request = runCatching {
                val b = Request.Builder().url(url).header("Accept", "application/json")
                kopf.forEach { (k, v) -> b.header(k, v) }
                val koerper = when {
                    formular != null -> okhttp3.FormBody.Builder().apply { formular.forEach { (k, v) -> add(k, v) } }.build()
                    json != null -> json.toRequestBody("application/json; charset=utf-8".toMediaType())
                    else -> null
                }
                val m = methode ?: if (koerper != null) "POST" else "GET"
                b.method(m, koerper ?: if (m == "POST" || m == "PUT" || m == "PATCH") ByteArray(0).toRequestBody(null) else null)
                b.build()
            }.getOrNull()
            if (request == null) {
                continuation.resume(Antwort(0, null))
                return@suspendCancellableCoroutine
            }
            // lesezeitS: longer waiting time for responses that the server only generates (language models)
            val call = (if (lesezeitS > 0) client.newBuilder().readTimeout(lesezeitS.toLong(), TimeUnit.SECONDS).build() else client).newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(Antwort(0, null))
                }
                override fun onResponse(call: Call, response: Response) {
                    val a = response.use { r ->
                        val kopf = r.header("Retry-After")?.let { mapOf("retry-after" to it) } ?: emptyMap()
                        try { Antwort(r.code, r.body?.byteStream()?.use { s -> readUntil(s, max) }?.toString(Charsets.UTF_8), kopf) } catch (_: IOException) { Antwort(r.code, null, kopf) }
                    }
                    if (continuation.isActive) continuation.resume(a)
                }
            })
        }

    // GET where lesen gets the response body as a stream (large files, without keeping everything in memory); null on
    // network error or status outside 200 to 299. A cancellation of the coroutine aborts the fetch.
    suspend fun <T> streamOf(url: String, kopf: Map<String, String> = emptyMap(), lesen: (java.io.InputStream) -> T): T? = withContext(Dispatchers.IO) {
        val request = runCatching {
            Request.Builder().url(url).header("Accept", "*/*").apply { kopf.forEach { (k, v) -> header(k, v) } }.build()
        }.getOrNull() ?: return@withContext null
        val call = client.newCall(request)
        val abbruch = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { r -> if (!r.isSuccessful) null else r.body?.byteStream()?.use { lesen(it) } }
        } catch (_: IOException) {
            null
        } finally {
            abbruch?.dispose()
        }
    }

    // Only successful responses, at most max bytes. kopf for additional header lines, such as the app's identifier.
    suspend fun fileOf(url: String, max: Int = 8_000_000, kopf: Map<String, String> = emptyMap()): ByteArray? = bytes(url, "*/*", max, kopf)

    private suspend fun bytes(url: String, accept: String, max: Int, kopf: Map<String, String> = emptyMap()): ByteArray? = suspendCancellableCoroutine { continuation ->
        val request = runCatching {
            Request.Builder().url(url).header("Accept", accept).apply { kopf.forEach { (k, v) -> header(k, v) } }.build()
        }.getOrNull()
        if (request == null) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resume(null)
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.use { r ->
                    try {
                        if (!r.isSuccessful) null
                        else r.body?.byteStream()?.use { s -> readUntil(s, max) }
                    } catch (_: IOException) { null }
                }
                if (continuation.isActive) continuation.resume(body)
            }
        })
    }

    // Response as bytes, at most max (the rest is not read); the caller chooses the character set.
    suspend fun bytes(url: String, kopf: Map<String, String> = emptyMap(), max: Int = 4_000_000): ByteArray? = streamOf(url, kopf) { readUntil(it, max) }

    // readNBytes only exists from Android 13.
    private fun readUntil(s: java.io.InputStream, max: Int): ByteArray = Antwortgrenze.readUntil(s, max)

    // Headlines from the public RSS feed in the desired language, needs no crumb.
    suspend fun news(symbol: String, lang: String = "de", limit: Int = 10): List<NewsItem> {
        val region = if (lang == "de") "region=DE&lang=de-DE" else "region=US&lang=en-US"
        val xml = get("https://feeds.finance.yahoo.com/rss/2.0/headline?s=${enc(symbol)}&$region") ?: return emptyList()
        val fmt = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", java.util.Locale.ENGLISH)
        return itemRegex.findAllSparingly(xml).mapNotNull { m ->
            val block = m.groupValues[1]
            val title = titleRegex.find(block)?.groupValues?.get(1)?.trim()?.let(::unescape)?.let(Rss::cleanFeedTitle) ?: return@mapNotNull null
            if (title.isBlank() || isRoundup(title)) return@mapNotNull null
            val link = linkRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty().substringBefore("?.tsrc")
            val ts = dateRegex.find(block)?.groupValues?.get(1)?.trim()
                ?.let { d -> runCatching { fmt.parse(d)?.time }.getOrNull()?.takeIf { it > 0 } ?: Rss.timeOf(d).takeIf { it > 0 } } ?: 0L
            val desc = descRegex.find(block)?.groupValues?.get(1)?.trim()?.let(::unescape)?.replace(Regex("<[^>]+>"), "")?.trim().orEmpty()
            val source = runCatching { java.net.URI(link).host.removePrefix("www.") }.getOrDefault("")
            NewsItem(title, link, ts ?: 0L, desc, source)
        }.take(limit).toList()
    }

    private fun unescape(s: String): String = s
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ")

    // ------------------------------------------------------------ Search

    // Yahoo hits, plus the hits of the further price sources (securities of exchanges without Yahoo coverage)
    suspend fun search(query: String): List<SearchHit> {
        if (query.isBlank()) return emptyList()
        // Exchange sources and Yahoo ask at the same time (before one after another, the waiting times added up). The extra searches only
        // supplement: at most four seconds overall, after Yahoo's hits only briefly (SucheFrist), one attempt per extra source.
        val (extern, yahoo0) = kotlinx.coroutines.coroutineScope {
            val start = System.currentTimeMillis()
            val e = async { weitere.flatMap { q -> runCatching { q.suche(query) }.getOrDefault(emptyList()) } }
            val y = async { searchYahoo(query) }
            val yahooTreffer = y.await()
            SucheFrist.awaitSupplement(e, !yahooTreffer.isNullOrEmpty(), System.currentTimeMillis() - start) to yahooTreffer
        }
        // If Yahoo does not answer (unreachable, switch off, no network), Finnhub's US hits do the search; otherwise there would be
        // duplicate and foreign hits
        // rang:suche:yahoo
        val yahoo = yahoo0
            // rang:suche:finnhub
            ?: (if (Quellenwahl.allowed(Q.FINNHUB)) runCatching { finnhub.suche(query) }.getOrDefault(emptyList()) else emptyList())
        // [0.90] An exact ticker hit comes first, even if exchange sources answer before it
        if (yahoo.isNotEmpty()) return app.tryfolio.engine.Wertsuche.exactFirst(query, extern.take(5) + yahoo) { it.symbol }
        // [0.81] If Yahoo returns nothing: US companies from the SEC's ticker list, crypto from CoinGecko's search
        // rang:suche:sec
        // rang:suche:coingecko
        val rueck = try { secRueckfall.suche(query) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        rueck.forEach { Symbols.rememberAssetType(it.symbol, Symbols.assetTypeFromYahoo(it.type)) }
        return app.tryfolio.engine.Wertsuche.exactFirst(query, extern.take(5) + rueck) { it.symbol }
    }

    // [0.81] Fallbacks behind Yahoo with sources that allow the fetch (SEC, CoinGecko, Wikimedia): metrics, search, news, trends
    val secRueckfall: SecRueckfallAbruf by lazy { SecRueckfallAbruf(this) }
    // [0.88 Welle 3] ESEF statements from filings.xbrl.org
    val esef: EsefAbruf by lazy { EsefAbruf(this) }

    // [0.81] Complete holdings list of a US ETF from the SEC's N-PORT filing (Yahoo names only the ten largest positions)
    val nport: NportAbruf by lazy { NportAbruf(this) }
    val etfAnbieter: EtfAnbieterAbruf by lazy { EtfAnbieterAbruf(this) }

    // null if Yahoo has not answered; empty if there are no hits
    private suspend fun searchYahoo(query: String): List<SearchHit>? {
        if (query.isBlank()) return emptyList()
        if (!Quellenwahl.allowed(Q.YAHOO)) return null
        val body = get("$Q2/v1/finance/search?q=${enc(query)}&quotesCount=15&newsCount=0&listsCount=0&enableFuzzyQuery=false")
            ?: return null
        return parseSearchResults(body)
    }

    // ISIN or WKN at OpenFIGI (free, without login, 25 queries per minute); null on network error or block.
    suspend fun figi(koerper: String): String? {
        val a = buildRequest("https://api.openfigi.com/v3/mapping", json = koerper, max = 2_000_000)
        return if (a.ok) a.text else null
    }

    data class SearchHit(val symbol: String, val name: String, val type: String, val exchange: String, val sector: String = "", val industry: String = "")

    // All listings of a stock via the Yahoo lookup without crumb, e.g. for the German secondary listing.
    // Delivers symbol, exchange code such as FRA or STU and last price. lookupAntwort returns null if there is
    // no readable response (network error), and an empty list for a response without hits.
    suspend fun lookup(query: String): List<Zweitnotiz.Kandidat> = lookupAntwort(query).orEmpty()

    suspend fun lookupAntwort(query: String): List<Zweitnotiz.Kandidat>? {
        if (query.isBlank()) return emptyList()
        val body = get("$Q1/v1/finance/lookup?query=${enc(query)}&type=equity&count=50&start=0") ?: return null
        val env = runCatching { json.decodeFromString<LookupEnvelope>(body) }.getOrNull() ?: return null
        return env.finance?.result.orEmpty().flatMap { it.documents.orEmpty() }.mapNotNull { d ->
            val s = d.symbol ?: return@mapNotNull null
            Zweitnotiz.Kandidat(s, d.exchange.orEmpty(), d.regularMarketPrice?.raw ?: 0.0, d.shortName.orEmpty())
        }
    }

    @Serializable
    private data class LookupEnvelope(@SerialName("finance") val finance: LookupFinance? = null)

    @Serializable
    private data class LookupFinance(@SerialName("result") val result: List<LookupResult>? = null)

    @Serializable
    private data class LookupResult(@SerialName("documents") val documents: List<LookupDoc>? = null)

    @Serializable
    private data class LookupDoc(
        @SerialName("symbol") val symbol: String? = null,
        @SerialName("exchange") val exchange: String? = null,
        @SerialName("shortName") val shortName: String? = null,
        @SerialName("regularMarketPrice") val regularMarketPrice: RawValue? = null,
    )

    @Serializable
    private data class RawValue(@SerialName("raw") val raw: Double? = null)

    // ------------------------------------------------------------ Options volume (long/short)

    // day is the time of the last trade in ms.
    // herkunft: exchange whose options volume was counted.
    enum class Herkunft { US, EURONEXT, HKEX, EUREX, TAIFEX, JPX }

    // offen: open contracts were counted instead of daily volume (only where the volume was too small).
    data class OptionVolumes(val calls: Long, val puts: Long, val day: Long, val herkunft: Herkunft = Herkunft.US, val offen: Boolean = false) {
        val total: Long get() = calls + puts

        // Calls count as long, puts as short.
        val longPct: Double get() = if (total > 0) calls * 100.0 / total else 0.0
    }

    // Sum of calls and puts on US exchanges over the next expiries expiry dates, where almost all
    // volume lies; the same expiries and the same calculation as the put/call ratio of the option chain
    // (Optionsanalyse.umsatz). Needs the crumb; if it is missing or the first fetch fails, IOException instead of null,
    // so that the caller does not treat a network error like "no data".
    suspend fun optionVolumes(symbol: String, expiries: Int = app.tryfolio.engine.Optionsanalyse.UMSATZ_VERFAELLE): OptionVolumes? {
        val c = ensureCrumb() ?: throw IOException("kein crumb")
        val first = get("$Q1/v7/finance/options/${enc(symbol)}?crumb=${enc(c)}")
            ?: run { discardCrumb(c); throw IOException("Optionen nicht abrufbar") }
        val (_, dates, erste) = parseChain(first) ?: return null
        val alle = ArrayList(erste)
        for (d in dates.drop(1).take(expiries - 1)) {
            // If an expiry is missing, the sum would be incomplete and would distort long and short: treat like a network error
            val body = get("$Q1/v7/finance/options/${enc(symbol)}?date=$d&crumb=${enc(c)}") ?: throw IOException("Verfall nicht abrufbar")
            alle += parseChain(body)?.third ?: throw IOException("Verfall nicht lesbar")
        }
        return volumesFrom(alle).takeIf { it.total > 0 }
    }

    // Long/short distribution of an option chain.
    internal fun volumesFrom(kontrakte: List<app.tryfolio.engine.Optionsanalyse.Kontrakt>): OptionVolumes =
        app.tryfolio.engine.Optionsanalyse.revenueOf(kontrakte).let { OptionVolumes(it.calls, it.puts, it.tag) }

    // Response of the Euronext search for an ISIN (JSON); null on network error or block.
    suspend fun euronextSearch(isin: String): String? {
        val a = buildRequest(app.tryfolio.engine.EuronextOptionen.urlForSearch(isin), kopf = mapOf("Accept" to "application/json, */*"), max = 500_000)
        return if (a.ok) a.text else null
    }

    // Price tables of the stock options of a Euronext class for the next expiries (HTML); null on network error.
    suspend fun euronextTables(k: app.tryfolio.engine.EuronextOptionen.Klasse, jahr: Int, monat: Int): String? {
        val a = buildRequest(
            app.tryfolio.engine.EuronextOptionen.tableUrl(k),
            kopf = mapOf("Accept" to "text/html, */*", "X-Requested-With" to "XMLHttpRequest"),
            formular = app.tryfolio.engine.EuronextOptionen.formOf(jahr, monat), max = 6_000_000,
        )
        return if (a.ok) a.text else null
    }

    // HKEX daily report on stock options (CSV, only the beginning with the summary). Status 404 means: there is no report
    // for that day; status 0 is a network error.
    suspend fun hkexReport(jahr: Int, monat: Int, tag: Int): Antwort =
        buildRequest(app.tryfolio.engine.HkexOptionen.url(jahr, monat, tag), kopf = mapOf("Accept" to "text/csv, */*"), max = 80_000)

    // Eurex product page for an ISIN (only the beginning). Status 404 means: no product; status 0 is a network error.
    suspend fun eurexProduct(isin: String): Antwort =
        buildRequest(app.tryfolio.engine.EurexOptionen.productUrl(isin), kopf = mapOf("Accept" to "text/html, */*"), max = app.tryfolio.engine.EurexOptionen.PRODUKT_MAX)

    // Eurex page with the links of the snapshot reports (HTML) and the report itself (text, only the options part).
    suspend fun eurexReportsPage(): String? {
        val a = buildRequest(app.tryfolio.engine.EurexOptionen.BERICHTE_SEITE, kopf = mapOf("Accept" to "text/html, */*"), max = app.tryfolio.engine.EurexOptionen.SEITE_MAX)
        return if (a.ok) a.text else null
    }

    suspend fun eurexReport(url: String): String? {
        val a = buildRequest(url, kopf = mapOf("Accept" to "text/plain, */*"), max = app.tryfolio.engine.EurexOptionen.BERICHT_MAX)
        return if (a.ok) a.text else null
    }

    // TAIFEX open data: list of stock options and daily report of the options (only the beginning, JSON).
    suspend fun taifexList(): String? {
        val a = buildRequest(app.tryfolio.engine.TaifexOptionen.LISTE_URL, max = 200_000)
        return if (a.ok) a.text else null
    }

    suspend fun taifexReport(): String? {
        val a = buildRequest(app.tryfolio.engine.TaifexOptionen.BERICHT_URL, max = app.tryfolio.engine.TaifexOptionen.BERICHT_MAX)
        return if (a.ok) a.text else null
    }

    // Directory of the JPX daily files (JSON) and the price CSV of the stock options.
    suspend fun jpxDirectory(): String? {
        val a = buildRequest(app.tryfolio.engine.JpxOptionen.VERZEICHNIS_URL, max = app.tryfolio.engine.JpxOptionen.VERZEICHNIS_MAX)
        return if (a.ok) a.text else null
    }

    suspend fun jpxFile(pfad: String): String? {
        val a = buildRequest(app.tryfolio.engine.JpxOptionen.SERVER + pfad, kopf = mapOf("Accept" to "text/csv, */*"), max = app.tryfolio.engine.JpxOptionen.DATEI_MAX)
        return if (a.ok) a.text else null
    }

    // Contracts of the next faelligkeiten dates with strike, prices, volume, open contracts and
    // implied volatility, plus the price of the underlying. Needs the crumb.
    suspend fun optionChain(symbol: String, faelligkeiten: Int = app.tryfolio.engine.Optionsanalyse.UMSATZ_VERFAELLE): Pair<Double, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>? {
        val c = ensureCrumb() ?: return null
        val erste = get("$Q1/v7/finance/options/${enc(symbol)}?crumb=${enc(c)}") ?: run { discardCrumb(c); return null }
        val (kurs, termine, kontrakte) = parseChain(erste) ?: return null
        val alle = ArrayList(kontrakte)
        for (d in termine.drop(1).take(faelligkeiten - 1)) {
            // If an expiry is missing, the chain would be incomplete: null, then the Nasdaq chain applies
            val body = get("$Q1/v7/finance/options/${enc(symbol)}?date=$d&crumb=${enc(c)}") ?: return null
            alle += parseChain(body)?.third ?: return null
        }
        return if (alle.isEmpty() || kurs <= 0) null else kurs to alle
    }

    // Price, all expiry dates and the contracts of the queried response of the option chain.
    internal fun parseChain(body: String): Triple<Double, List<Long>, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val r = (root["optionChain"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val kurs = (r["quote"] as? JsonObject)?.get("regularMarketPrice")?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
        val termine = (r["expirationDates"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.content.toLongOrNull() }
        val o = (r["options"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return Triple(kurs, termine, emptyList())
        fun numberFrom(k: JsonObject, f: String) = (k[f] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
        fun listOfItems(key: String, call: Boolean) = (o[key] as? JsonArray).orEmpty().mapNotNull { e ->
            val k = e as? JsonObject ?: return@mapNotNull null
            val strike = numberFrom(k, "strike") ?: return@mapNotNull null
            val verfall = numberFrom(k, "expiration")?.toLong() ?: return@mapNotNull null
            app.tryfolio.engine.Optionsanalyse.Kontrakt(
                call, strike, verfall, numberFrom(k, "lastPrice") ?: 0.0, numberFrom(k, "bid") ?: 0.0, numberFrom(k, "ask") ?: 0.0,
                numberFrom(k, "volume")?.toLong() ?: 0L, numberFrom(k, "openInterest")?.toLong() ?: 0L, numberFrom(k, "impliedVolatility") ?: 0.0,
                numberFrom(k, "lastTradeDate")?.toLong() ?: 0L,
            )
        }
        return Triple(kurs, termine, listOfItems("calls", true) + listOfItems("puts", false))
    }

    // All listed expiry dates (seconds) of a security, one fetch.
    suspend fun optionExpiries(symbol: String): List<Long>? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v7/finance/options/${enc(symbol)}?crumb=${enc(c)}") ?: run { discardCrumb(c); return null }
        return parseChain(body)?.second?.takeIf { it.isNotEmpty() }
    }

    // Contracts of a single expiry date (seconds), one fetch.
    suspend fun optionsAtExpiry(symbol: String, datum: Long): List<app.tryfolio.engine.Optionsanalyse.Kontrakt>? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v7/finance/options/${enc(symbol)}?date=$datum&crumb=${enc(c)}") ?: return null
        return parseChain(body)?.third?.takeIf { it.isNotEmpty() }
    }

    // All expiry dates and the contracts of the queried expiry.
    internal fun parseOptionChain(body: String): Pair<List<Long>, List<OptionTrade>>? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val r = (root["optionChain"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val dates = (r["expirationDates"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.content.toLongOrNull() }
        val o = (r["options"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return dates to emptyList()
        fun trades(key: String, call: Boolean): List<OptionTrade> = (o[key] as? JsonArray).orEmpty().mapNotNull { e ->
            val k = e as? JsonObject ?: return@mapNotNull null
            val vol = k["volume"]?.jsonPrimitive?.content?.toDoubleOrNull()?.toLong() ?: return@mapNotNull null
            val t = k["lastTradeDate"]?.jsonPrimitive?.content?.toLongOrNull() ?: return@mapNotNull null
            if (vol <= 0) null else OptionTrade(call, vol, t * 1000L)
        }
        return dates to (trades("calls", true) + trades("puts", false))
    }

    // time is the time of the last trade in ms.
    data class OptionTrade(val call: Boolean, val volume: Long, val time: Long)

    // Only contracts from the day of the latest trade count, older ones still carry the volume of an earlier day.
    internal fun sumOptionVolumes(teile: List<List<OptionTrade>>): OptionVolumes {
        val u = app.tryfolio.engine.Optionsanalyse.dailyOptionVolume(teile.flatten().map { Triple(it.call, it.volume, it.time) })
        return OptionVolumes(u.calls, u.puts, u.tag)
    }

    // ------------------------------------------------------------ ECB deposit rate

    data class EcbRate(val ratePct: Double, val since: String)

    // Deposit facility from the ECB's public data portal, CSV without key.
    suspend fun ecbDepositRate(): EcbRate? {
        val csv = get("https://data-api.ecb.europa.eu/service/data/FM/D.U2.EUR.4F.KR.DFR.LEV?startPeriod=2020-01-01&format=csvdata")
            ?: return null
        val lines = csv.lines().filter { it.isNotBlank() }
        if (lines.size < 2) return null
        val header = lines[0].split(",")
        val iPeriod = header.indexOf("TIME_PERIOD"); val iValue = header.indexOf("OBS_VALUE")
        if (iPeriod < 0 || iValue < 0) return null
        var rate: Double? = null; var since = ""
        for (l in lines.drop(1)) {
            val cols = l.split(",")
            val v = cols.getOrNull(iValue)?.toDoubleOrNull() ?: continue
            val p = cols.getOrNull(iPeriod) ?: continue
            if (rate == null || v != rate) { rate = v; since = p }
        }
        return rate?.let { EcbRate(it, since) }
    }

    // ------------------------------------------------------------ Wikidata / Wikipedia

    // Master data of a company: Wikidata delivers ISIN (P946), logo (P154), website (P856)
    // and the article titles; Wikipedia delivers the short description in German and English.
    // Mapping: with a known ISIN via the Wikidata search for the ISIN (unambiguous, independent of the name), otherwise
    // via the name. A response is often only temporarily missing (Wikimedia limits fetches with 429): every fetch
    // is tried up to three times, if one stays without response and the hit is missing because of it, null is returned and
    // the security does not count as "without entry". Only a search that got responses and found nothing yields missing.
    suspend fun companyInfo(symbol: String, name: String, isin: String = ""): CompanyInfo? {
        val now = System.currentTimeMillis()
        var luecke = false
        suspend fun fetchWikiPage(url: String): String? {
            // After a fetch without response ask no further, otherwise the display waits for minutes
            if (luecke) return null
            for (versuch in 0..2) {
                // If the source is blocked (429 with waiting time, also from an earlier run), there is no fetch and no waiting time
                if (AbrufAblage.isBlocked(WIKI_SPERRE)) break
                // An error page instead of data counts like a missing response, never as "no hit"
                get(url)?.takeIf { !app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(it) }?.let { return it }
                if (versuch < 2) delay(if (versuch == 0) 2_000L else 5_000L)
            }
            luecke = true
            return null
        }
        suspend fun decodeEntity(id: String): JsonObject? =
            fetchWikiPage("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$id&props=claims|sitelinks&format=json")
                ?.let { runCatching { json.parseToJsonElement(it).jsonObject["entities"]?.jsonObject?.get(id)?.jsonObject }.getOrNull() }
        var entity: JsonObject? = null
        if (isin.length == 12) {
            val body = fetchWikiPage("https://www.wikidata.org/w/api.php?action=query&list=search&srsearch=haswbstatement:P946=${enc(isin)}&srlimit=1&format=json")
            val id = body?.let {
                runCatching { (json.parseToJsonElement(it).jsonObject["query"]?.jsonObject?.get("search") as? JsonArray)?.firstOrNull() }.getOrNull()
                    ?.let { h -> (h as? JsonObject)?.get("title")?.jsonPrimitive?.content }
            }
            if (id != null) entity = decodeEntity(id)
        }
        if (entity == null) for (q in nameCandidates(name)) {
            val body = fetchWikiPage("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=${enc(q)}&language=en&limit=5&format=json&type=item")
                ?: continue
            val hits = runCatching { json.parseToJsonElement(body).jsonObject["search"] as? JsonArray }.getOrNull().orEmpty()
            for (h in hits.take(4)) {
                val id = (h as? JsonObject)?.get("id")?.jsonPrimitive?.content ?: continue
                val e = decodeEntity(id) ?: continue
                val claims = e["claims"] as? JsonObject
                if (claims?.containsKey("P946") == true || claims?.containsKey("P249") == true) { entity = e; break }
            }
            if (entity != null) break
        }
        val e = entity ?: return if (luecke) null else CompanyInfo(symbol, fetchedAt = now, missing = true)
        val claims = e["claims"] as? JsonObject
        fun first(prop: String): String? = ((claims?.get(prop) as? JsonArray)?.firstOrNull() as? JsonObject)
            ?.get("mainsnak")?.jsonObject?.get("datavalue")?.jsonObject?.get("value")?.let { v ->
                if (v is JsonObject) v["text"]?.jsonPrimitive?.content else v.jsonPrimitive.content
            }
        // Several statements P946 (old and new ISIN after a stock split): not the first but the preferred one without end time
        // with a correct check digit; the searched ISIN, if Wikidata carries it, takes precedence
        val isinWd = chooseIsin(claims?.get("P946") as? JsonArray, isin, symbol).ifBlank { first("P946").orEmpty() }
        val logo = first("P154")?.let { "https://commons.wikimedia.org/wiki/Special:FilePath/${enc(it.replace(' ', '_'))}?width=256" }.orEmpty()
        val site = first("P856").orEmpty()
        val links = e["sitelinks"] as? JsonObject
        val de = (links?.get("dewiki") as? JsonObject)?.get("title")?.jsonPrimitive?.content
        val en = (links?.get("enwiki") as? JsonObject)?.get("title")?.jsonPrimitive?.content
        val sumDe = de?.let { wikiSummaryWithDate("de", it) }
        val sumEn = en?.let { wikiSummaryWithDate("en", it) }
        return CompanyInfo(
            symbol, isinWd.ifBlank { isin }, logo, site, sumDe?.first.orEmpty(), sumEn?.first.orEmpty(), now, missing = false,
            articleDe = de?.let { wikiArticle("de", it) }.orEmpty(), articleEn = en?.let { wikiArticle("en", it) }.orEmpty(),
            standDe = sumDe?.second ?: 0L, standEn = sumEn?.second ?: 0L,
        )
    }

    // If several ISINs of equal rank remain (old and new after a stock split, Umicore), GLEIF decides: only the live
    // ISIN is assigned to an LEI. The country of the ticker's exchange puts ISINs of this country (not the ADR ISIN) first.
    private suspend fun chooseIsin(aussagen: JsonArray?, gesucht: String, symbol: String): String {
        val kand = app.tryfolio.engine.IsinKatalog.candidatesFor(
            aussagen.orEmpty().mapNotNull { a ->
                val o = a as? JsonObject ?: return@mapNotNull null
                val isin = o["mainsnak"]?.jsonObject?.get("datavalue")?.jsonObject?.get("value")?.jsonPrimitive?.content ?: return@mapNotNull null
                val rang = when (o["rank"]?.jsonPrimitive?.content) { "preferred" -> 2; "deprecated" -> 0; else -> 1 }
                app.tryfolio.engine.IsinKatalog.Aussage(isin, rang, (o["qualifiers"] as? JsonObject)?.containsKey("P582") == true)
            },
            gesucht, app.tryfolio.engine.IsinKatalog.exchangeCountry(symbol),
        )
        if (kand.size < 2 || kand.first() == gesucht.trim().uppercase()) return kand.firstOrNull().orEmpty()
        // Only check ISINs of the country of first choice (at most three fetches)
        val land = kand.first().take(2)
        val gleich = kand.filter { it.startsWith(land) }.take(3)
        if (gleich.size < 2) return kand.first()
        val lebend = gleich.filter { i ->
            val t = get(Gleif.leiSearchUrl(i))?.takeIf { !app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(it) }
            t != null && (app.tryfolio.engine.IsinKatalog.gleifHitCount(t) ?: 0) > 0
        }
        return if (lebend.size == 1) lebend.first() else kand.first()
    }

    // Home page of a company as text (for the symbols in the page header); null without response
    suspend fun pageText(url: String): String? =
        get(url)?.takeIf { it.length > 200 }

    // Logo of a fund provider from Wikidata (P154, Wikimedia Commons): first hit of the name search whose description
    // names a fund company. Null without response or without logo.
    suspend fun providerLogo(name: String): String? {
        if (AbrufAblage.isBlocked(WIKI_SPERRE)) return null
        val treffer = get("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=${enc(name)}&language=en&limit=5&format=json&type=item")
            ?.takeIf { !app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(it) } ?: return null
        val ids = runCatching { json.parseToJsonElement(treffer).jsonObject["search"] as? JsonArray }.getOrNull().orEmpty().mapNotNull { h ->
            val o = h as? JsonObject ?: return@mapNotNull null
            val beschr = o["description"]?.jsonPrimitive?.content.orEmpty().lowercase()
            if (listOf("asset manag", "investment manag", "fund", "etf", "exchange-traded").none { it in beschr }) null
            else o["id"]?.jsonPrimitive?.content
        }.take(2)
        for (id in ids) {
            val body = get("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$id&props=claims&format=json")
                ?.takeIf { !app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(it) } ?: continue
            val claims = runCatching { json.parseToJsonElement(body).jsonObject["entities"]?.jsonObject?.get(id)?.jsonObject?.get("claims") as? JsonObject }.getOrNull()
            val datei = ((claims?.get("P154") as? JsonArray)?.firstOrNull() as? JsonObject)
                ?.get("mainsnak")?.jsonObject?.get("datavalue")?.jsonObject?.get("value")?.jsonPrimitive?.content
            if (datei != null) return "https://commons.wikimedia.org/wiki/Special:FilePath/${enc(datei.replace(' ', '_'))}?width=256"
        }
        return null
    }

    // Company details from Wikidata (employees, founding, headquarters, owners, website); null without a matching entry
    suspend fun companyWikidata(name: String, sprache: String): FirmaWikidata.Angaben? =
        FirmaWikidata.loadFrom(name, sprache, ::enc) { get(it)?.takeIf { t -> !app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(t) } }

    fun wikiArticle(lang: String, title: String): String = "https://$lang.wikipedia.org/wiki/${enc(title.replace(' ', '_'))}"

    // First paragraph of a Wikipedia article.
    suspend fun wikiSummary(lang: String, title: String): String? = wikiSummaryWithDate(lang, title)?.first

    // First paragraph and time of the article's last edit (milliseconds, 0 without data)
    suspend fun wikiSummaryWithDate(lang: String, title: String): Pair<String, Long>? = wikiSummaryStand(lang, title).wert

    // [0.88] Short version with state of the response (see WikiRueckfall): a missing article (404, disambiguation, empty text) is
    // FEHLT and is not repeated; without response (network, server error) at most two further attempts; on 403 and 429 no
    // repeating (the block is set by the interceptor, WIKI_SPERRE).
    suspend fun wikiSummaryStand(lang: String, title: String): WikiRueckfall.Versuch<Pair<String, Long>> {
        val url = WikiRueckfall.summaryUrl(lang, title)
        var antwort: Antwort? = null
        for (versuch in 0..2) {
            if (AbrufAblage.isBlocked(WIKI_SPERRE)) return WikiRueckfall.Versuch.unbekannt
            val a = buildRequest(url, max = 400_000)
            antwort = a
            val wiederholbar = a.code == 0 || a.code in 500..599 || (a.ok && app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(a.text))
            if (!wiederholbar || versuch == 2) break
            delay(if (versuch == 0) 2_000L else 5_000L)
        }
        val a = antwort ?: return WikiRueckfall.Versuch.unbekannt
        val stand = WikiRueckfall.stateFromStatus(a.code, a.text != null)
        if (stand == WikiRueckfall.Stand.FEHLT) return WikiRueckfall.Versuch.fehlt
        if (stand != WikiRueckfall.Stand.DA || app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(a.text)) return WikiRueckfall.Versuch.unbekannt
        val ergebnis = WikiRueckfall.parseSummary(a.text.orEmpty())
        return if (ergebnis == null) WikiRueckfall.Versuch.fehlt else WikiRueckfall.Versuch.da(ergebnis)
    }

    // Search terms: full name, without legal form, first word.
    private fun nameCandidates(name: String): List<String> {
        val legal = Regex("\\b(Inc\\.?|Corp\\.?|Corporation|Co\\.?|Ltd\\.?|Limited|plc|PLC|AG|SE|N\\.?V\\.?|S\\.?A\\.?|SA|A/S|ASA|AB|Oyj|S\\.?p\\.?A\\.?|KGaA|GmbH|Holdings?|Group|Vz\\.?|St\\.?|\\(The\\)|The)\\b\\.?", RegexOption.IGNORE_CASE)
        val clean = name.replace(legal, " ").replace(Regex("[,&]"), " ").replace(Regex("\\s+"), " ").trim()
        val out = linkedSetOf<String>()
        if (name.isNotBlank()) out += name.trim()
        if (clean.isNotBlank()) out += clean
        clean.split(" ").firstOrNull()?.takeIf { it.length >= 3 }?.let { out += it }
        return out.toList()
    }

    // ------------------------------------------------------------ JSON models

    @Serializable
    private data class QuoteEnvelope(@SerialName("quoteResponse") val quoteResponse: QuoteResult? = null)

    @Serializable
    private data class QuoteResult(@SerialName("result") val result: List<YahooQuote>? = null)

    @Serializable
    private data class YahooQuote(
        @SerialName("symbol") val symbol: String? = null,
        @SerialName("shortName") val shortName: String? = null,
        @SerialName("longName") val longName: String? = null,
        @SerialName("currency") val currency: String? = null,
        @SerialName("exchange") val exchange: String? = null,
        @SerialName("fullExchangeName") val fullExchangeName: String? = null,
        @SerialName("marketState") val marketState: String? = null,
        @SerialName("quoteType") val quoteType: String? = null,
        @SerialName("regularMarketPrice") val price: Double? = null,
        @SerialName("regularMarketPreviousClose") val prevClose: Double? = null,
        @SerialName("regularMarketOpen") val open: Double? = null,
        @SerialName("regularMarketDayHigh") val dayHigh: Double? = null,
        @SerialName("regularMarketDayLow") val dayLow: Double? = null,
        @SerialName("regularMarketVolume") val volume: Double? = null,
        @SerialName("averageDailyVolume10Day") val avgVolume10: Double? = null,
        @SerialName("fiftyTwoWeekHigh") val high52: Double? = null,
        @SerialName("fiftyTwoWeekLow") val low52: Double? = null,
        @SerialName("marketCap") val marketCap: Double? = null,
        @SerialName("trailingPE") val pe: Double? = null,
        @SerialName("epsTrailingTwelveMonths") val epsLetzte: Double? = null,
        @SerialName("epsForward") val epsErwartet: Double? = null,
        @SerialName("preMarketPrice") val preMarketPrice: Double? = null,
        @SerialName("postMarketPrice") val postMarketPrice: Double? = null,
        @SerialName("regularMarketTime") val regularTime: Long? = null,
        @SerialName("preMarketTime") val preTime: Long? = null,
        @SerialName("postMarketTime") val postTime: Long? = null,
        @SerialName("gmtOffSetMilliseconds") val gmtOffset: Long? = null,
        // Night price (overnight), only in the night session of the US venues; without the field it stays 0
        @SerialName("overnightMarketPrice") val overnightPrice: Double? = null,
        @SerialName("overnightMarketTime") val overnightTime: Long? = null,
    ) {
        fun toQuote(now: Long): Quote? {
            val s = symbol ?: return null
            val regular = price ?: return null
            Symbols.rememberAssetType(s, Symbols.assetTypeFromYahoo(quoteType))
            // Pre- and post-market the last traded price counts.
            val pre = marketState.equals("PRE", true) || marketState.equals("PREPRE", true)
            val post = marketState.equals("POST", true) || marketState.equals("POSTPOST", true)
            // A pre-market price only counts if it arose after the last regular trade: Yahoo leaves the morning price
            // in place when it switches to PREPRE in the evening. It would otherwise replace the closing price and set the reference to 0,00 %.
            val preNeu = (preMarketPrice ?: 0.0) > 0 && (preTime == null || regularTime == null || preTime > regularTime)
            val p = when {
                post -> postMarketPrice?.takeIf { it > 0 } ?: regular
                pre -> preMarketPrice?.takeIf { preNeu } ?: regular
                else -> regular
            }
            // Time of the price used, in seconds
            val zeit = when {
                post && (postMarketPrice ?: 0.0) > 0 -> postTime ?: regularTime
                pre && preNeu -> preTime ?: regularTime
                else -> regularTime
            }
            // Before trading starts in the USA the last regular close is the reference value. regularMarketPreviousClose
            // is then still the close before it, otherwise the daily change would count the previous day's movement twice.
            // If the exchange has already traded today (Europe and Asia in the evening, when Yahoo jumps to PREPRE), the close
            // before it still applies: otherwise a fund would stand at 0,00 % after market close despite visible movement of the day.
            val vorKurs = pre && preNeu
            val reference = app.tryfolio.engine.Runde7Logik.changeReferencePrice(pre, regular, prevClose, regularTime?.let { it * 1000L }, gmtOffset, now, vorKurs)
            val letzteSitzung = app.tryfolio.engine.Runde7Logik.useLastSessionAsReference(pre, vorKurs, prevClose, regularTime?.let { it * 1000L }, gmtOffset, now)
            return Quote(
                symbol = s,
                name = (longName ?: shortName)?.let { app.tryfolio.engine.KlammerUmbruch.singleSpaced(it) } ?: Symbols.name(s),
                price = p,
                prevClose = reference,
                open = open ?: 0.0,
                dayHigh = dayHigh ?: 0.0,
                dayLow = dayLow ?: 0.0,
                weekHigh52 = high52 ?: 0.0,
                weekLow52 = low52 ?: 0.0,
                marketCap = marketCap ?: 0.0,
                // A P/E from earnings of the last twelve months that are implausibly high against the expectation does not count
                peRatio = pe?.takeUnless { app.tryfolio.engine.Runde13b.isTrailingUnusable(epsLetzte, epsErwartet, it) } ?: 0.0,
                volume = volume ?: 0.0,
                avgVolume10 = avgVolume10 ?: 0.0,
                nativeCurrency = currency ?: "EUR",
                nativePrice = p,
                regularPrice = regular,
                schlussDavor = prevClose ?: 0.0,
                exchange = fullExchangeName ?: exchange ?: "",
                marketState = marketState ?: "",
                updatedAt = now,
                marketTime = (zeit ?: 0L) * 1000L,
                letzteSitzung = letzteSitzung,
                overnightPrice = overnightPrice?.takeIf { it > 0 } ?: 0.0,
                overnightTime = (overnightTime ?: 0L) * 1000L,
                epsErwartet = epsErwartet ?: 0.0,
            )
        }
    }

    @Serializable
    private data class SparkEnvelope(@SerialName("spark") val spark: SparkResult? = null)

    @Serializable
    private data class SparkResult(@SerialName("result") val result: List<SparkWert>? = null)

    @Serializable
    private data class SparkWert(@SerialName("symbol") val symbol: String = "", @SerialName("response") val response: List<ChartData>? = null)

    @Serializable
    private data class ChartEnvelope(@SerialName("chart") val chart: ChartResult? = null)

    @Serializable
    private data class ChartResult(@SerialName("result") val result: List<ChartData>? = null)

    @Serializable
    private data class ChartData(
        @SerialName("meta") val meta: ChartMeta? = null,
        @SerialName("timestamp") val timestamp: List<Long>? = null,
        @SerialName("indicators") val indicators: Indicators? = null,
        @SerialName("events") val events: ChartEvents? = null,
    )

    @Serializable
    private data class ChartEvents(
        @SerialName("dividends") val dividends: Map<String, DividendJson>? = null,
        @SerialName("splits") val splits: Map<String, SplitJson>? = null,
    )

    @Serializable
    private data class SplitJson(
        @SerialName("date") val date: Long? = null,
        @SerialName("numerator") val numerator: Double? = null,
        @SerialName("denominator") val denominator: Double? = null,
    )

    @Serializable
    private data class DividendJson(
        @SerialName("amount") val amount: Double? = null,
        @SerialName("date") val date: Long? = null,
    )

    @Serializable
    private data class TradingPeriod(@SerialName("start") val start: Long? = null, @SerialName("end") val end: Long? = null)

    @Serializable
    private data class TradingPeriods(
        @SerialName("pre") val pre: TradingPeriod? = null,
        @SerialName("regular") val regular: TradingPeriod? = null,
        @SerialName("post") val post: TradingPeriod? = null,
    )

    @Serializable
    private data class ChartMeta(
        @SerialName("symbol") val symbol: String? = null,
        @SerialName("currency") val currency: String? = null,
        @SerialName("exchangeName") val exchangeName: String? = null,
        @SerialName("shortName") val shortName: String? = null,
        @SerialName("longName") val longName: String? = null,
        @SerialName("regularMarketPrice") val regularMarketPrice: Double? = null,
        @SerialName("chartPreviousClose") val chartPreviousClose: Double? = null,
        @SerialName("previousClose") val previousClose: Double? = null,
        @SerialName("regularMarketDayHigh") val regularMarketDayHigh: Double? = null,
        @SerialName("regularMarketDayLow") val regularMarketDayLow: Double? = null,
        @SerialName("regularMarketVolume") val regularMarketVolume: Double? = null,
        @SerialName("regularMarketTime") val regularMarketTime: Long? = null,
        @SerialName("gmtoffset") val gmtoffset: Long? = null,
        @SerialName("fiftyTwoWeekHigh") val fiftyTwoWeekHigh: Double? = null,
        @SerialName("fiftyTwoWeekLow") val fiftyTwoWeekLow: Double? = null,
        @SerialName("currentTradingPeriod") val currentTradingPeriod: TradingPeriods? = null,
    )

    @Serializable
    private data class Indicators(@SerialName("quote") val quote: List<Ohlc>? = null)

    @Serializable
    private data class Ohlc(
        @SerialName("open") val open: List<Double?>? = null,
        @SerialName("high") val high: List<Double?>? = null,
        @SerialName("low") val low: List<Double?>? = null,
        @SerialName("close") val close: List<Double?>? = null,
        @SerialName("volume") val volume: List<Double?>? = null,
    )

    @Serializable
    private data class SearchEnvelope(@SerialName("quotes") val quotes: List<SearchQuote>? = null)

    @Serializable
    private data class SearchQuote(
        @SerialName("symbol") val symbol: String? = null,
        @SerialName("shortname") val shortname: String? = null,
        @SerialName("longname") val longname: String? = null,
        @SerialName("quoteType") val quoteType: String? = null,
        @SerialName("exchDisp") val exchDisp: String? = null,
        @SerialName("sector") val sector: String? = null,
        @SerialName("industry") val industry: String? = null,
    )
}

// Replace an empty price series with the response of the substitute query (null: there is no substitute query)
private suspend inline fun Series.ifLeer(ersatz: () -> Series?): Series = if (candles.isNotEmpty()) this else ersatz() ?: this
