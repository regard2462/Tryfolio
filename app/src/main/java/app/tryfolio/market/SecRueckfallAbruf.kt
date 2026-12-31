package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Fetches of the fallbacks behind Yahoo (calculation part and readers in SecRueckfall.kt). All fetches go through the app's client:
// for sec.gov it sets the app's SEC identifier with the entered contact address (no address, no fetch), for the
// other services the browser identifier, and it remembers rejections after 403 and 429 (AbrufAblage): the
// source then does not respond until the pause ends. Responses stay in memory so that nothing is loaded twice.
class SecRueckfallAbruf(private val api: MarketApi, private val uhr: () -> Long = System::currentTimeMillis) {
    companion object {
        const val TAG_MS = 86_400_000L
        const val HALTEN_MS = 12 * 3_600_000L
        // Ticker list file around 0.5 MB, companyfacts up to several MB depending on the company
        private const val MAX_FAKTEN = 16_000_000
        private const val MAX_LISTE = 4_000_000
    }

    private val sperre = Mutex()
    private val faktenSperre = Mutex()
    private val nachrichtSperre = Mutex()
    private var liste: Pair<Long, List<SecRueckfall.Firma>>? = null
    private val fakten = HashMap<Long, Pair<Long, SecRueckfall.Fakten?>>()
    private val achtKStand = HashMap<Long, Pair<Long, List<SecRueckfall.AchtK>>>()
    private var coinTrend: Pair<Long, List<SecRueckfall.Coin>>? = null

    // Tickers of the last trending list that come from CoinGecko (for the attribution next to the data)
    @Volatile var coinTrendSymbole: Set<String> = emptySet()
    private var wikiTrend: Pair<Long, List<String>>? = null

    private suspend fun sec(adresse: String, max: Int, kopf: Map<String, String> = emptyMap()): String? {
        if (AbrufAblage.isBlocked("q:sec")) return null
        // At most five fetches per second at the SEC
        delay(200)
        return runCatching { api.buildRequest(adresse, kopf, max = max) }.getOrElse { if (it is CancellationException) throw it else null }?.takeIf { it.ok }?.text
    }

    private suspend fun openOnes(adresse: String, max: Int = 2_000_000): String? =
        runCatching { api.buildRequest(adresse, max = max) }.getOrElse { if (it is CancellationException) throw it else null }?.takeIf { it.ok }?.text

    // SEC ticker list, once a day
    suspend fun companiesOf(): List<SecRueckfall.Firma> = sperre.withLock {
        val jetzt = uhr()
        liste?.takeIf { jetzt - it.first < TAG_MS }?.let { return@withLock it.second }
        val neu = sec(SecRueckfall.TICKER_ADRESSE, MAX_LISTE)?.let(SecRueckfall::companiesOf).orEmpty()
        if (neu.isNotEmpty()) liste = jetzt to neu
        neu.ifEmpty { liste?.second.orEmpty() }
    }

    // Metrics from the SEC financial statements for a US ticker; null for any other ticker, without an entry, without a statement or without
    // a response. kurs: price in US dollars.
    suspend fun signalTally(symbol: String, kurs: Double): SecRueckfall.Rechnung? {
        val firma = SecRueckfall.companyForSymbol(companiesOf(), symbol) ?: return null
        val jetzt = uhr()
        val f = faktenSperre.withLock {
            fakten[firma.cik]?.takeIf { jetzt - it.first < HALTEN_MS }?.second
                // [0.90] One file per company for all readers (FirmaFakten): extract instead of the whole companyfacts
                ?: FirmaFakten.fetchOrGet(firma.cik.toString(), jetzt) {
                    if (AbrufAblage.isBlocked("q:sec")) null else {
                        delay(200)
                        runCatching { api.buildRequest(SecRueckfall.companyFactsUrl(firma.cik), max = MAX_FAKTEN) }.getOrElse { if (it is CancellationException) throw it else null }
                    }
                }.text?.let(SecRueckfall::parseCompanyFacts)?.also { fakten[firma.cik] = jetzt to it }
        } ?: return null
        return SecRueckfall.calculateIt(f, kurs)
    }

    // Search when Yahoo delivers nothing: US companies from the ticker list, crypto at CoinGecko
    suspend fun suche(text: String): List<MarketApi.SearchHit> {
        val us = if (app.tryfolio.engine.Quellenwahl.allowed(app.tryfolio.engine.Quellenrang.Q.SEC)) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SecRueckfall.suche(companiesOf(), text) } else emptyList()
        val krypto: List<MarketApi.SearchHit> = if (AbrufAblage.isBlocked("q:coingecko") || !app.tryfolio.engine.Quellenwahl.allowed(app.tryfolio.engine.Quellenrang.Q.COINGECKO)) emptyList()
        else openOnes(SecRueckfall.COINGECKO_SUCHE + java.net.URLEncoder.encode(text.trim(), "UTF-8"))
            ?.let { SecRueckfall.coinSearchHits(SecRueckfall.parseCoinSearch(it)) }.orEmpty()
        return us + krypto
    }

    // Latest 8-K filings of a US security as news (title by language), newest first
    suspend fun parseEightKFeed(symbol: String, deutsch: Boolean): List<MarketApi.NewsItem> {
        val firma = SecRueckfall.companyForSymbol(companiesOf(), symbol) ?: return emptyList()
        val jetzt = uhr()
        val l = nachrichtSperre.withLock {
            achtKStand[firma.cik]?.takeIf { jetzt - it.first < HALTEN_MS }?.second
                ?: sec(SecRueckfall.eightKFeedUrl(firma.cik), 1_500_000, mapOf("Accept" to "application/atom+xml, application/xml;q=0.9"))
                    ?.let { SecRueckfall.parseEightKFeed(it) }?.also { achtKStand[firma.cik] = jetzt to it }
        }.orEmpty()
        return l.map { e ->
            MarketApi.NewsItem(
                SecRueckfallTexte.eightKTitle(deutsch, e.punkte), e.link, e.tag * TAG_MS + 12 * 3_600_000L, "", SecRueckfall.QUELLE_NAME,
            )
        }
    }

    // Trending tickers when Yahoo's trending list is empty: trending coins at CoinGecko, plus the most-read company articles
    // of Wikipedia (yesterday, in the language of the region), mapped via the SEC ticker list
    suspend fun trend(sprache: String): List<String> {
        val jetzt = uhr()
        val coins = nachrichtSperre.withLock {
            coinTrend?.takeIf { jetzt - it.first < HALTEN_MS / 4 }?.second
                ?: (if (AbrufAblage.isBlocked("q:coingecko")) null else openOnes(SecRueckfall.COINGECKO_TREND, 4_000_000))
                    ?.let(SecRueckfall::parseCoinTrending)?.also { coinTrend = jetzt to it }
        }.orEmpty()
        val tag = Math.floorDiv(jetzt, TAG_MS) - 2
        val artikel = nachrichtSperre.withLock {
            wikiTrend?.takeIf { jetzt - it.first < HALTEN_MS }?.second
                ?: (if (AbrufAblage.isBlocked(MarketApi.WIKI_SPERRE)) null else openOnes(SecRueckfall.wikiTopViewsUrl(sprache, tag), 3_000_000))
                    ?.let(SecRueckfall::parseWikiTop)?.also { wikiTrend = jetzt to it }
        }.orEmpty()
        val aktien = if (artikel.isEmpty()) emptyList() else SecRueckfall.trendingTickers(artikel, companiesOf())
        val krypto = coins.mapNotNull { SecRueckfall.coinSymbol(it) }.take(5)
        coinTrendSymbole = krypto.toSet()
        return (aktien + krypto).distinct()
    }
}

// Title of the 8-K news items: "8-K-Meldung bei der SEC, Punkte 8.01 und 9.01"
object SecRueckfallTexte {
    // punkte: text of the feed ("items 8.01 and 9.01")
    fun eightKTitle(deutsch: Boolean, punkte: String): String {
        val nummern = Regex("\\d{1,2}\\.\\d{2}").findAll(punkte).map { it.value }.toList()
        val liste = when (nummern.size) {
            0 -> ""
            1 -> nummern[0]
            else -> nummern.dropLast(1).joinToString(", ") + (if (deutsch) " und " else " and ") + nummern.last()
        }
        return if (deutsch) "8-K-Meldung bei der SEC" + (if (liste.isEmpty()) "" else ", Punkte $liste")
        else "8-K filing with the SEC" + (if (liste.isEmpty()) "" else ", items $liste")
    }
}
