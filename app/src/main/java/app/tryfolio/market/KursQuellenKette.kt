package app.tryfolio.market

import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits

// [0.73] Ordered list of sources for the same securities: each source repeats its fetches itself (MoexQuelle: three
// attempts); if it then delivers nothing, the next one takes its turn. An empty response counts as failure. The last
// valid state stays in the source itself (Quote.marketTime names its time), the chain only records which
// source answered last. New sources for the same prefix simply go behind the existing ones.
// [0.81] schluessel: source keys per stage (engine/Quellenrang), art: data type for the state "zuletzt geantwortet" of the page
// Datenquellen. Without a value (tests, prefix sources) nothing is entered.
class KursQuellenKette(
    private val quellen: List<KursQuelle>,
    private val schluessel: List<List<String>> = emptyList(),
    private val art: app.tryfolio.engine.Quellenrang.Datenart? = null,
) : KursQuelle {
    init {
        require(quellen.isNotEmpty()) { "Eine Kette braucht mindestens eine Quelle" }
        require(quellen.map { it.praefix }.distinct().size == 1) { "Alle Quellen einer Kette tragen dasselbe Praefix" }
    }

    override val praefix: String = quellen.first().praefix
    override val waehrung: String = quellen.first().waehrung

    // Index of the source that answered last (0 = first)
    @Volatile var zuletztAntwortete: Int = 0
        private set

    // Key of the source that answered last; null as long as none has answered or the chain knows no keys
    @Volatile var zuletztSchluessel: String? = null
        private set

    // Keys of the stages in the order of the chain
    val stufen: List<List<String>> get() = schluessel

    // gefunden: the key of the stage that delivered (null for a stage with several providers); this way the fetch of
    // candles per ticker remembers the actual source (round 9b, image export of the chart)
    private suspend fun <T> firstOne(
        daten: app.tryfolio.engine.Quellenrang.Datenart?, leer: (T) -> Boolean, gefunden: ((String?) -> Unit)? = null, abruf: suspend (KursQuelle) -> T,
    ): T? {
        quellen.forEachIndexed { i, q ->
            // A cancellation (page left) no longer asks the next source
            val r = try { abruf(q) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } ?: return@forEachIndexed
            if (!leer(r)) {
                zuletztAntwortete = i
                val ks = schluessel.getOrNull(i)
                // Several keys in one stage (Kraken, Binance): the stage itself enters the provider
                if (ks != null && ks.size == 1) { zuletztSchluessel = ks[0]; (daten ?: art)?.let { a -> app.tryfolio.engine.Quellenstand.recordAnswer(a, ks[0]) } }
                if (ks != null) gefunden?.invoke(ks.singleOrNull())
                return r
            }
        }
        return null
    }

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> =
        firstOne<Map<String, Quote>>(app.tryfolio.engine.Quellenrang.Datenart.KURS, { it.isEmpty() }) { it.pricesOf(kennungen) }.orEmpty()

    // Candles with minutes or hours count as intraday, everything else as daily candles
    private fun candleDataKind(interval: String) =
        if (interval.endsWith("m") || interval.endsWith("h")) app.tryfolio.engine.Quellenrang.Datenart.HISTORIE_INTRADAY else app.tryfolio.engine.Quellenrang.Datenart.HISTORIE_TAGE

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series =
        firstOne<Series>(candleDataKind(interval), { it.candles.isEmpty() }, { k -> app.tryfolio.engine.Runde9bLogik.cacheHistorySource(kennung, candleDataKind(interval), k) }) { it.candlesFor(kennung, range, interval) } ?: Series(emptyList())

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series =
        firstOne<Series>(candleDataKind(interval), { it.candles.isEmpty() }, { k -> app.tryfolio.engine.Runde9bLogik.cacheHistorySource(kennung, candleDataKind(interval), k) }) { it.candlesInRange(kennung, vonMs, bisMs, interval) } ?: Series(emptyList())

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> =
        firstOne<List<MarketApi.DividendEvent>>(app.tryfolio.engine.Quellenrang.Datenart.DIVIDENDEN, { it.isEmpty() }) { it.dividendsOf(kennung) }.orEmpty()

    override suspend fun splits(kennung: String): List<Splits.Split> =
        firstOne<List<Splits.Split>>(app.tryfolio.engine.Quellenrang.Datenart.SPLITS, { it.isEmpty() }) { it.splits(kennung) }.orEmpty()

    // Hits of all sources, duplicate tickers once
    override suspend fun suche(text: String): List<MarketApi.SearchHit> =
        quellen.flatMap { q -> runCatching { q.suche(text) }.getOrDefault(emptyList()) }.distinctBy { it.symbol }

    override val antwortetNicht: Boolean get() = quellen.all { it.antwortetNicht }

    override suspend fun exchangeRates(): Map<String, Double> =
        firstOne<Map<String, Double>>(app.tryfolio.engine.Quellenrang.Datenart.KURS, { it.isEmpty() }) { it.exchangeRates() }.orEmpty()
}


// [0.81] Switch before every source of the chain: a disabled source (user or source bundle) is skipped without
// asking. kanonisch: the source gets the canonical symbol (Frankfurt alias .F becomes .DE), responses run under the
// requested symbol. A stage has more than one key if a source has several providers.
class Schaltbar(private val schluessel: List<String>, private val innen: KursQuelle, private val kanonisch: Boolean = true) : KursQuelle {
    override val praefix: String = innen.praefix
    override val waehrung: String = innen.waehrung
    override val antwortetNicht: Boolean get() = innen.antwortetNicht

    private fun an() = schluessel.any { app.tryfolio.engine.Quellenwahl.allowed(it) }
    private fun k(s: String) = if (kanonisch) Symbolabbild.canonicalCycleKey(s) else s

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        if (!an()) return emptyMap()
        val abbild = kennungen.associateWith { k(it) }
        if (abbild.all { (a, b) -> a == b }) return innen.pricesOf(kennungen)
        val r = innen.pricesOf(abbild.values.distinct())
        return abbild.mapNotNull { (a, b) -> r[b]?.let { q -> a to (if (a == b) q else q.copy(symbol = a)) } }.toMap()
    }

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series =
        if (an()) innen.candlesFor(k(kennung), range, interval) else Series(emptyList())

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series =
        if (an()) innen.candlesInRange(k(kennung), vonMs, bisMs, interval) else Series(emptyList())

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = if (an()) innen.dividendsOf(k(kennung)) else emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = if (an()) innen.splits(k(kennung)) else emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = if (an()) innen.suche(text) else emptyList()

    override suspend fun exchangeRates(): Map<String, Double> = if (an()) innen.exchangeRates() else emptyMap()
}
