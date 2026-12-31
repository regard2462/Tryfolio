package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// [Globe exchanges 0.73] Keeps the state of the benchmark index per country: Yahoo values and self-fetch come from outside (eintragen),
// the direct exchanges are fetched by the loader in the background. At most four fetches at the same time, a short time limit per fetch; a
// failed source is retried individually after a growing pause without holding up the others. Every state is
// immediately in staende and in the cache (with time of fetch and date of the price per value).
class IndexLader(
    private val scope: CoroutineScope,
    private val heute: () -> LocalDate,
    private val jetzt: () -> Long,
    private val lesen: suspend () -> String?,
    private val schreiben: suspend (String) -> Unit,
    private val holen: suspend (BoersenDirekt.Quelle) -> String?,
    private val quellen: List<BoersenDirekt.Quelle> = BoersenDirekt.QUELLEN,
    private val ersteMs: Long = 20_000L,
    private val gueltigMs: Long = 30 * 60_000L,
    private val parallel: Int = 4,
) {
    companion object {
        const val MAX_FEHLER = 5
        const val MIN_STUMM = 3
        const val MAX_PAUSE_MS = 600_000L
        private const val MAX_RUNDEN = 40
        // Single values beyond this daily change count as a read error of the source
        const val MAX_PROZENT = 50.0
        private const val AUFBEWAHREN_MS = 60L * 24 * 3_600_000L
    }

    private class Plan(@Volatile var naechster: Long = 0L, @Volatile var fehler: Int = 0)

    private val alle = HashMap<String, HashMap<String, IndexStand.Wert>>()
    private val sperre = Mutex()
    @Volatile private var gelesen = false
    private val plaene = ConcurrentHashMap<String, Plan>()
    @Volatile private var job: Job? = null

    private val _staende = MutableStateFlow<Map<String, IndexStand.Wert>>(emptyMap())
    // Valid value per country, also an old one (it is shown in gray with its date)
    val staende: StateFlow<Map<String, IndexStand.Wert>> = _staende

    private val _stumm = MutableStateFlow<Set<String>>(emptySet())
    // Countries whose source has not answered several times (network filter, VPN, outage)
    val stumm: StateFlow<Set<String>> = _stumm

    private fun refreshQuietly() {
        _stumm.value = quellen.filter { (plaene[it.id]?.fehler ?: 0) >= MIN_STUMM }.flatMap { it.laender }.toSet()
    }

    // Fresh daily changes per country for the coloring
    fun percentagesOf(): Map<String, Double> = IndexStand.freshPercentChanges(_staende.value, heute())

    suspend fun loadFrom() = sperre.withLock { loadUnlocked() }

    private suspend fun loadUnlocked() {
        if (gelesen) return
        gelesen = true
        val text = runCatching { lesen() }.getOrNull().orEmpty()
        for ((land, werte) in IndexStand.readFrom(text)) alle.getOrPut(land) { HashMap() }.putAll(werte)
        for (q in quellen) {
            val letzter = q.laender.flatMap { alle[it]?.get("direkt:" + q.id)?.let { w -> listOf(w.abruf) }.orEmpty() }.maxOrNull() ?: continue
            plaene.getOrPut(q.id) { Plan() }.naechster = letzter + gueltigMs
        }
        _staende.value = IndexStand.mergeEntries(alle, heute())
    }

    // Enter values of a source (Yahoo, self-fetch): replaces the value of the same origin per country
    suspend fun enterInto(werte: Collection<IndexStand.Wert>) {
        if (werte.isEmpty()) return
        sperre.withLock {
            loadUnlocked()
            for (w in werte) alle.getOrPut(w.land) { HashMap() }[w.quelle] = w
            publishProgress()
        }
    }

    private suspend fun publishProgress() {
        val grenze = jetzt() - AUFBEWAHREN_MS
        for (m in alle.values) m.values.removeAll { it.abruf < grenze }
        alle.values.removeAll { it.isEmpty() }
        _staende.value = IndexStand.mergeEntries(alle, heute())
        runCatching { schreiben(IndexStand.writeOut(alle)) }
    }

    // Fetch direct exchanges in the background; if a run is already in progress, nothing happens. Sources that are still valid rest.
    fun triggerRefresh() {
        if (job?.isActive == true) return
        job = scope.launch {
            loadFrom()
            val jetzt0 = jetzt()
            for (p in plaene.values) if (p.fehler >= MAX_FEHLER && p.naechster <= jetzt0) p.fehler = MAX_FEHLER - 1
            val grenze = Semaphore(parallel)
            // Upper limit of rounds: a stalled clock never keeps the run going endlessly
            var runden = 0
            while (runden++ < MAX_RUNDEN) {
                val t = jetzt()
                val faellig = quellen.filter { q -> plaene[q.id].let { it == null || (it.naechster <= t && it.fehler < MAX_FEHLER) } }
                if (faellig.isEmpty()) {
                    val warten = plaene.values.filter { it.fehler in 1 until MAX_FEHLER }.minOfOrNull { it.naechster } ?: break
                    delay((warten - t).coerceAtLeast(1L))
                    continue
                }
                coroutineScope { faellig.map { q -> async { grenze.withPermit { evaluateCheck(q) } } }.awaitAll() }
            }
        }
    }

    private suspend fun evaluateCheck(q: BoersenDirekt.Quelle) {
        val plan = plaene.getOrPut(q.id) { Plan() }
        val stand = try {
            withTimeoutOrNull(q.zeitMs) { holen(q) }?.let { text -> runCatching { q.parse(text) }.getOrNull() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val t = jetzt()
        if (stand == null || !stand.prozent.isFinite() || kotlin.math.abs(stand.prozent) > MAX_PROZENT) {
            plan.fehler++
            plan.naechster = t + minOf(ersteMs shl (plan.fehler - 1).coerceAtMost(20), MAX_PAUSE_MS)
            refreshQuietly()
            return
        }
        plan.fehler = 0
        plan.naechster = t + gueltigMs
        refreshQuietly()
        val heute = heute()
        val datum = stand.datum?.takeIf { !it.isAfter(heute) } ?: heute
        enterInto(q.laender.map { IndexStand.Wert(it, "direkt:" + q.id, stand.prozent, stand.wert, datum, t) })
    }

    // For tests: failed attempts and next attempt per source
    internal fun errorCountOf(id: String): Int = plaene[id]?.fehler ?: 0

    internal fun pendingJob(): Job? = job
}
