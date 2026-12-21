package app.tryfolio.market

import app.tryfolio.engine.UkRegister
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Fetch of the reported interests from the register of the British House of Commons (0.78, readers in engine/UkRegister.kt).
// Without a key and without any details about the person. The whole register of the category (around 200 entries, 20 per page)
// stays in memory for one day; after a failure a new attempt follows after ten minutes at the earliest.
class UkRegisterAbruf(private val api: MarketApi) {

    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")
    private val sperre = Mutex()
    @Volatile private var stand: Pair<Long, List<UkRegister.Beteiligung>>? = null
    @Volatile private var fehler = 0L

    // erzwingen: „Erneut versuchen“ does not wait out the pause after a failure (round 9a, 2513)
    suspend fun shareholdingLinks(erzwingen: Boolean = false): List<UkRegister.Beteiligung>? = sperre.withLock {
        val now = System.currentTimeMillis()
        stand?.takeIf { now - it.first < DAUER }?.let { return@withLock it.second }
        if (!erzwingen && now - fehler < PAUSE) return@withLock stand?.second
        val neu = try { loadFrom() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        if (neu != null) { stand = now to neu; neu } else { fehler = now; stand?.second }
    }

    // Page by page; if one page breaks off, the fetch counts as failed (no half register).
    private suspend fun loadFrom(): List<UkRegister.Beteiligung>? {
        val alle = ArrayList<UkRegister.Beteiligung>()
        var skip = 0
        var gesamt = Int.MAX_VALUE
        var seiten = 0
        while (skip < gesamt && seiten++ < SEITEN_MAX) {
            val seite = api.buildRequest(UkRegister.addressFrom(skip), kopf, max = 1_000_000).takeIf { it.ok }?.text?.let(UkRegister::parseProjectionPage) ?: return null
            gesamt = seite.gesamt
            alle.addAll(seite.eintraege)
            if (seite.gelesen == 0) break
            skip += seite.gelesen
        }
        return UkRegister.sortiert(alle.distinctBy { it.id })
    }

    private companion object {
        const val DAUER = 24 * 3_600_000L
        const val PAUSE = 10 * 60_000L
        const val SEITEN_MAX = 25
    }
}
