package app.tryfolio.market

import app.tryfolio.engine.KryptoHintergrund
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

// Fetches for the background of cryptocurrencies (0.78, computing part in engine/KryptoHintergrund.kt). All without key and
// without details about the person;
// results stay only in memory. After a failure the last state stays visible, a new attempt
// follows after ten minutes at the earliest.
class KryptoAbrufe(private val api: MarketApi) {

    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    private class Speicher<T>(val dauer: Long) {
        val sperre = Mutex()
        @Volatile var stand: Pair<Long, T>? = null
        @Volatile var fehler = 0L
    }

    private suspend fun <T> fetchOrGet(s: Speicher<T>, laden: suspend () -> T?): T? = s.sperre.withLock {
        val now = System.currentTimeMillis()
        s.stand?.takeIf { now - it.first < s.dauer }?.let { return@withLock it.second }
        if (now - s.fehler < PAUSE) return@withLock s.stand?.second
        val wert = try { laden() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        if (wert != null) { s.stand = now to wert; wert } else { s.fehler = now; s.stand?.second }
    }

    private suspend fun text(url: String, max: Int): String? = api.buildRequest(url, kopf, max = max).takeIf { it.ok }?.text

    // ------------------------------------------------------------ Funding rate

    private val finanzierung = ConcurrentHashMap<String, Speicher<KryptoHintergrund.Finanzierung>>()

    // Funding rate and open interest for a security, stored for one hour. First the first exchange (state and
    // history, two fetches), without a result the second one. Null if neither of the two lists the contract.
    suspend fun fundingData(symbol: String): KryptoHintergrund.Finanzierung? {
        val basis = KryptoHintergrund.basisOf(symbol) ?: return null
        return fetchOrGet(finanzierung.getOrPut(basis) { Speicher(3_600_000L) }) { kraken(basis) ?: deribit(basis) }
    }

    private suspend fun kraken(basis: String): KryptoHintergrund.Finanzierung? {
        if (!app.tryfolio.engine.Quellenwahl.allowed(app.tryfolio.engine.Quellenrang.Q.KRAKEN)) return null
        val stand = text(KryptoHintergrund.krakenStateUrl(basis), 200_000)?.let(KryptoHintergrund::parseKrakenState) ?: return null
        val stunden = text(KryptoHintergrund.krakenHistoryUrl(basis), 4_000_000)
            ?.let { withContext(Dispatchers.Default) { KryptoHintergrund.parseKrakenHistory(it) } }.orEmpty()
        return KryptoHintergrund.fundingData(KryptoHintergrund.KRAKEN, stand, stunden)
    }

    private suspend fun deribit(basis: String): KryptoHintergrund.Finanzierung? {
        val stand = text(KryptoHintergrund.deribitStateUrl(basis), 200_000)?.let { KryptoHintergrund.parseDeribitState(it, basis) } ?: return null
        val bis = System.currentTimeMillis()
        val stunden = text(KryptoHintergrund.deribitHistoryUrl(basis, bis - 42 * 86_400_000L, bis), 1_000_000)
            ?.let { withContext(Dispatchers.Default) { KryptoHintergrund.parseDeribitHistory(it) } }.orEmpty()
        return KryptoHintergrund.fundingData(KryptoHintergrund.DERIBIT, stand, stunden)
    }

    // ------------------------------------------------------------ DVOL

    private val dvol = ConcurrentHashMap<String, Speicher<app.tryfolio.engine.KryptoDvol.Stand>>()

    // Expected volatility (DVOL of Deribit) and realized volatility of the last 30 days, only for Bitcoin and Ether,
    // 30 minutes in memory. Two fetches at Deribit; without a price series DVOL stands alone.
    suspend fun dvol(symbol: String): app.tryfolio.engine.KryptoDvol.Stand? {
        val basis = app.tryfolio.engine.KryptoDvol.currencyOf(KryptoHintergrund.basisOf(symbol)) ?: return null
        return fetchOrGet(dvol.getOrPut(basis) { Speicher(30 * 60_000L) }) {
            val kd = app.tryfolio.engine.KryptoDvol
            val bis = System.currentTimeMillis()
            val index = text(kd.dvolUrl(basis, bis - 7 * 86_400_000L, bis), 200_000)?.let(kd::parseDvol).orEmpty()
            if (index.isEmpty()) null else {
                val kurse = text(kd.indexPriceUrl(basis, bis - 45 * 86_400_000L, bis), 300_000)?.let(kd::parseCryptoPrices).orEmpty()
                kd.stateOf(index, kurse)
            }
        }
    }

    // ------------------------------------------------------------ Stablecoins and locked capital

    private val stable = Speicher<List<Pair<Long, Double>>>(12 * 3_600_000L)
    private val tvl = ConcurrentHashMap<String, Speicher<List<Pair<Long, Double>>>>()

    // Circulation of all stablecoins per day over one year, stored for twelve hours (the source computes once a day).
    suspend fun stablecoins(): List<Pair<Long, Double>>? = fetchOrGet(stable) {
        text(KryptoHintergrund.STABLE_ADRESSE, 6_000_000)?.let { withContext(Dispatchers.Default) { KryptoHintergrund.parseStablecoins(it) } }?.takeIf { it.size >= 2 }
    }

    // Locked capital per day over one year: total (kette = null) or for one chain.
    suspend fun tvl(kette: String? = null): List<Pair<Long, Double>>? = fetchOrGet(tvl.getOrPut(kette.orEmpty()) { Speicher(12 * 3_600_000L) }) {
        text(kette?.let(KryptoHintergrund::tvlUrl) ?: KryptoHintergrund.TVL_ADRESSE, 2_000_000)
            ?.let { withContext(Dispatchers.Default) { KryptoHintergrund.parseTvl(it) } }?.takeIf { it.size >= 2 }
    }

    private companion object {
        const val PAUSE = 10 * 60_000L
    }
}
