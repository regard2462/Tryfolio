package app.tryfolio.market

import app.tryfolio.engine.EtfRueckwaerts
import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.engine.Uhr
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// Reverse search "In which ETFs": the app does not ship the positions of the ETFs, it fetches them itself. If Yahoo Finance
// is switched on, it loads the largest positions per ETF of the catalog in the background (module topHoldings, via the app's existing
// fetch), with a two-second pause between fetches, and stores them in the app folder. An ETF is fetched again at most once per
// week. If Yahoo answers with 403 or 429, the run aborts; the next one follows only after the block period (remembered beyond
// a restart).
object EtfRueckwaertsAbruf {
    const val DATEI = "etf-positionen.json"
    const val PAUSE_MS = 2_000L
    const val ERNEUERUNG_TAGE = 7L

    // After 403 or 429 there is no fetch for one day.
    const val SPERRE_MS = 24 * 3_600_000L

    // After this many fetches in a row without a usable answer (no network, no crumb, server error) the run also ends.
    private const val MAX_OHNE_ANTWORT = 3
    private const val SPEICHERN_ALLE = 10

    @Serializable
    class Position(val s: String, val g: Double)

    // t: day of the fetch (days since 1970), n: name of the ETF, p: the largest positions (empty if Yahoo names none)
    @Serializable
    class Eintrag(val t: Long, val n: String, val p: List<Position> = emptyList())

    // gesperrtBis: time (ms) before which nothing is fetched after a block by Yahoo
    @Serializable
    class Datei(val v: Int = 1, val etfs: Map<String, Eintrag> = emptyMap(), val gesperrtBis: Long = 0L)

    // fertig: number of ETFs with a current state, gesamt: number of ETFs of the catalog
    data class Zustand(val laeuft: Boolean = false, val fertig: Int = 0, val gesamt: Int = 0, val gesperrt: Boolean = false)

    private val json = Json { ignoreUnknownKeys = true }
    private val _zustand = MutableStateFlow(Zustand())
    val zustand: StateFlow<Zustand> get() = _zustand.asStateFlow()

    // Counts every change of the data (the card reads anew)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> get() = _version.asStateFlow()

    @Volatile private var eintraege: Map<String, Eintrag> = emptyMap()
    @Volatile private var gesperrtBis = 0L
    @Volatile private var ablage: SichereDatei? = null
    @Volatile private var gemerkt: Pair<Int, EtfRueckwaerts.Daten?>? = null
    private val laeuft = AtomicBoolean(false)
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Once per process: read the stored state and mirror it into the state right away (also after a restart with an active block).
    fun startUp(ordner: File, jetzt: () -> Long = Uhr::nowValue) {
        val d = SichereDatei(File(ordner, DATEI))
        ablage = d
        val gelesen = runCatching { json.decodeFromString(Datei.serializer(), d.readFrom().decodeToString()) }.getOrNull()
        if (gelesen != null) {
            eintraege = gelesen.etfs
            gesperrtBis = gelesen.gesperrtBis
            val etfs = runCatching { catalogEtfs() }.getOrDefault(emptyList())
            val t = jetzt()
            val fertig = if (etfs.isNotEmpty()) etfs.size - dueOnes(etfs, eintraege, t).size else eintraege.size
            val gesamt = if (etfs.isNotEmpty()) etfs.size else eintraege.size
            _zustand.value = Zustand(laeuft = false, fertig = fertig, gesamt = gesamt, gesperrt = t < gesperrtBis)
            _version.update { it + 1 }
        }
    }

    // The ETFs of the catalog with names as in the card (provider and name).
    internal fun catalogEtfs(): List<Pair<String, String>> =
        Catalog.get().etfs.map { it.s to (it.a + " " + it.n).trim() }

    // Data from memory; null as long as nothing is loaded.
    fun daten(): EtfRueckwaerts.Daten? {
        val v = _version.value
        gemerkt?.takeIf { it.first == v }?.let { return it.second }
        val l = eintraege.filterValues { it.p.isNotEmpty() }
        val d = EtfRueckwaerts.aus(
            l.map { (s, e) -> EtfRueckwaerts.Bestand(s, e.n, e.p.map { it.s to it.g }) },
            l.values.maxOfOrNull { it.t }?.let { java.time.LocalDate.ofEpochDay(it).toString() }.orEmpty(),
        )
        gemerkt = v to d
        return d
    }

    // Days since 1970 according to the app clock
    private fun dayOf(jetzt: Long): Long = Math.floorDiv(jetzt, 86_400_000L)

    // ETFs whose state is missing or older than ERNEUERUNG_TAGE.
    internal fun dueOnes(etfs: List<Pair<String, String>>, vorhanden: Map<String, Eintrag>, jetzt: Long): List<Pair<String, String>> =
        etfs.filter { (s, _) -> vorhanden[s]?.let { dayOf(jetzt) - it.t >= ERNEUERUNG_TAGE } ?: true }

    // Triggers a run in the background if Yahoo is switched on and ETFs are missing or outdated.
    fun triggerRefresh(market: MarketRepository) {
        if (!Quellenwahl.allowed(Q.YAHOO)) return
        bereich.launch { loadFrom({ market.etfTop(it) }) }
    }

    // The run itself; abruf fetches the positions of an ETF. Returns the number of newly fetched ETFs. Only one run at a time.
    suspend fun loadFrom(
        abruf: suspend (String) -> MarketApi.EtfTop,
        etfs: List<Pair<String, String>> = catalogEtfs(),
        erlaubt: () -> Boolean = { Quellenwahl.allowed(Q.YAHOO) },
        pause: Long = PAUSE_MS,
        jetzt: () -> Long = Uhr::nowValue,
    ): Int {
        if (!erlaubt() || etfs.isEmpty()) return 0
        val tJetzt = jetzt()
        if (tJetzt < gesperrtBis) {
            _zustand.value = Zustand(
                laeuft = false,
                fertig = etfs.size - dueOnes(etfs, eintraege, tJetzt).size,
                gesamt = etfs.size,
                gesperrt = true,
            )
            return 0
        }
        if (!laeuft.compareAndSet(false, true)) return 0
        var neu = 0
        try {
            val offen = dueOnes(etfs, eintraege, jetzt())
            fun currentOne() = etfs.size - dueOnes(etfs, eintraege, jetzt()).size
            _zustand.value = Zustand(laeuft = offen.isNotEmpty(), fertig = currentOne(), gesamt = etfs.size)
            var ohneAntwort = 0
            for ((symbol, name) in offen) {
                currentCoroutineContext().ensureActive()
                if (!erlaubt()) break
                val a = abruf(symbol)
                if (a.code == 403 || a.code == 429) {
                    gesperrtBis = jetzt() + SPERRE_MS
                    _zustand.update { it.copy(gesperrt = true) }
                    persist()
                    break
                }
                // Final answers (positions or: Yahoo knows none) are recorded with the day, so that the ETF is not asked again on every
                // run; everything else (no network, expired crumb, server error) is retried on the next run
                if (a.code == 200 || a.code == 404) {
                    ohneAntwort = 0
                    eintraege = eintraege + (symbol to Eintrag(dayOf(jetzt()), name, a.positionen.map { Position(it.first, it.second) }))
                    neu++
                    _version.update { it + 1 }
                    _zustand.update { it.copy(fertig = currentOne()) }
                    if (neu % SPEICHERN_ALLE == 0) persist()
                } else if (++ohneAntwort >= MAX_OHNE_ANTWORT) break
                delay(pause)
            }
            if (neu > 0) persist()
        } finally {
            _zustand.update { it.copy(laeuft = false, fertig = etfs.size - dueOnes(etfs, eintraege, jetzt()).size) }
            laeuft.set(false)
        }
        return neu
    }

    private fun persist() {
        val d = ablage ?: return
        runCatching { d.writeOut(json.encodeToString(Datei.serializer(), Datei(1, eintraege, gesperrtBis)).toByteArray(Charsets.UTF_8)) }
    }

    // Only for tests: empty the memory, read the file anew
    internal fun resetState() {
        eintraege = emptyMap()
        gesperrtBis = 0L
        ablage = null
        gemerkt = null
        _zustand.value = Zustand()
        _version.update { it + 1 }
        laeuft.set(false)
    }

    // Is the run still needed? The card shows the loading state as long as it runs or ETFs are still missing and Yahoo is on.
    fun isRefreshRunning(z: Zustand = _zustand.value): Boolean = z.laeuft
}
