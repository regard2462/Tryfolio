package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import app.tryfolio.engine.XlsLeser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Spot prices of the US Energy Information Administration EIA (public data, attribution with date): WTI (Cushing), Brent (Europe) and Henry Hub
// as daily values in Excel files without a key. Fallback behind Yahoo for the tickers CL=F, BZ=F and NG=F. These are spot prices
// and not futures contracts, the value arrives with a delay of about a week and only as a daily value with a date, never as a live price.
// Here are addresses, mapping and readers as pure functions, below them the source.
object EiaSpotKurse {
    // Origin of a price from this source (Quote.exchange and name in the priority order)
    const val NAME = "EIA Spot"
    const val SEITE = "https://www.eia.gov/dnav/pet/"

    private const val TAG = 86_400_000L

    // pfad: part of the address (pet for oil, ng for natural gas); datei: series without extension
    class Reihe(val pfad: String, val datei: String)

    // Series for a ticker of the app; null for every other ticker
    fun seriesOf(symbol: String): Reihe? = when (symbol.trim().uppercase()) {
        "CL=F" -> Reihe("pet", "RWTCd")
        "BZ=F" -> Reihe("pet", "RBRTEd")
        "NG=F" -> Reihe("ng", "RNGWHHDd")
        else -> null
    }

    fun addressFrom(r: Reihe): String = "https://www.eia.gov/dnav/${r.pfad}/hist_xls/${r.datei}.xls"

    // Daily candles from (day since 1970, price), oldest first. Values from zero (WTI traded negative in April 2020) are missing from
    // the series because the app's charts need positive prices; open, high and low equal the daily value.
    fun candlesFor(reihe: List<Pair<Long, Double>>): List<Candle> =
        reihe.filter { it.second > 0 && it.second.isFinite() }.sortedBy { it.first }.map { (t, p) -> Candle(t * TAG, p, p, p, p) }

    // Price from the last two daily values; the time of the price is the day of the value
    fun quote(symbol: String, kerzen: List<Candle>, jetzt: Long): Quote? {
        val l = kerzen.lastOrNull()?.takeIf { it.close > 0 } ?: return null
        val vor = kerzen.getOrNull(kerzen.size - 2)?.close?.takeIf { it > 0 } ?: l.close
        val jahr = kerzen.filter { it.t >= l.t - 365 * TAG }
        return Quote(
            symbol = symbol, name = Symbols.name(symbol), price = l.close, prevClose = vor, open = l.close,
            dayHigh = l.close, dayLow = l.close, weekHigh52 = jahr.maxOf { it.close }, weekLow52 = jahr.minOf { it.close },
            nativeCurrency = "USD", nativePrice = l.close, exchange = NAME, marketState = "CLOSED", updatedAt = jetzt,
            regularPrice = l.close, marketTime = l.t,
        )
    }
}

// The source: answers only for CL=F, BZ=F and NG=F, otherwise empty. Each file is fetched at most every six hours (after
// a failure only after half an hour again) and stays in memory. Candles only as daily, weekly and
// monthly candles, no intraday history. There are no dividends, splits or search.
class EiaQuelle(
    private val datei: suspend (String) -> ByteArray?,
    private val uhr: () -> Long = System::currentTimeMillis,
) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    private class Stand(val am: Long, val kerzen: List<Candle>)

    private val speicher = java.util.concurrent.ConcurrentHashMap<String, Stand>()
    private val sperre = Mutex()

    private suspend fun dailyValues(symbol: String): List<Candle> {
        val r = EiaSpotKurse.seriesOf(symbol) ?: return emptyList()
        val adr = EiaSpotKurse.addressFrom(r)
        fun freshOne(s: Stand?) = s != null && uhr() - s.am < (if (s.kerzen.isEmpty()) FEHLER_MS else FRISCH_MS)
        speicher[adr]?.takeIf(::freshOne)?.let { return it.kerzen }
        return sperre.withLock {
            speicher[adr]?.takeIf(::freshOne)?.let { return@withLock it.kerzen }
            val k = runCatching {
                val bytes = datei(adr) ?: return@runCatching emptyList()
                withContext(Dispatchers.Default) { EiaSpotKurse.candlesFor(XlsLeser.seriesOf(bytes)) }
            }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else emptyList() }
            speicher[adr] = Stand(uhr(), k)
            k
        }
    }

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for (k in kennungen) {
            if (EiaSpotKurse.seriesOf(k) == null) continue
            EiaSpotKurse.quote(k, dailyValues(k), uhr())?.let { aus[k] = it }
        }
        return aus
    }

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE) return Series(emptyList())
        val k = dailyValues(kennung).takeIf { it.isNotEmpty() } ?: return Series(emptyList())
        val ab = if (range == "max") 0L else k.last().t - Kursarchiv.daysOf(range) * 86_400_000L
        return Series(MassiveKurse.densify(k.filter { it.t >= ab }, interval))
    }

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE) return Series(emptyList())
        return Series(MassiveKurse.densify(dailyValues(kennung).filter { it.t in vonMs..bisMs }, interval))
    }

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun exchangeRates(): Map<String, Double> = emptyMap()

    private companion object {
        const val FRISCH_MS = 6 * 3_600_000L
        const val FEHLER_MS = 30 * 60_000L
    }
}
