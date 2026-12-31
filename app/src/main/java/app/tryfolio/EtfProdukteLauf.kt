package app.tryfolio

import app.tryfolio.engine.EtfProdukte
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.market.Catalog
import app.tryfolio.market.Daten
import app.tryfolio.market.EtfListeZusatz
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

// Background job for the universe "ETF-Produkte" (ETF products) in the stock finder: the shipped details (SEC Form N-CEN, catalog) are
// there immediately, the profiles at Yahoo (expense ratio, family, category, volume, yield) are fetched in batches afterwards and stored locally,
// as with the stages of the finder. Throttled: three fetches at the same time, batches of 15, two seconds pause in between, at most 300 per run,
// first the catalog ETFs, then the largest funds. 403 and 429 end the run immediately. A profile is valid for 14 days.
object EtfProdukteLauf {

    class Stand(
        val produkte: List<EtfProdukte.Produkt> = emptyList(),
        val secStand: String = "",
        val geladen: Int = 0,
        val gesamt: Int = 0,
        val laeuft: Boolean = false,
        val gesperrt: Boolean = false,
        val yahooAus: Boolean = false,
        val zusatzQuelle: Pair<String, String>? = null,
    )

    val zustand = MutableStateFlow(Stand())

    private const val FRISCH_MS = 14L * 86_400_000L
    private const val PORTION = 15
    private const val PAUSE_MS = 2_000L
    private const val HOECHSTENS = 300

    private var job: Job? = null
    private val profile = HashMap<String, EtfProdukte.Gespeichert>()
    private var sec: List<EtfProdukte.Produkt> = emptyList()
    private var secStand = ""
    private var katalog: List<EtfProdukte.Produkt> = emptyList()
    private var zusatz: List<EtfProdukte.Produkt> = emptyList()
    private var basisGeladen = false

    private fun fileOf(state: AppState): SichereDatei =
        SichereDatei(File(File(state.store.ordner, "etf-produkte").apply { mkdirs() }, "yahoo.txt"))

    private fun publishProgress(laeuft: Boolean, geladen: Int, gesamt: Int, gesperrt: Boolean) {
        val map = profile.mapValues { it.value.profil }
        zustand.value = Stand(
            EtfProdukte.joinTogether(sec, katalog, zusatz, map), secStand, geladen, gesamt, laeuft, gesperrt, !Quellenwahl.allowed(Quellenrang.Q.YAHOO), EtfListeZusatz.quelle,
        )
    }

    // Read shipped details, catalog and stored profiles; after that the run fetches what is missing or too old.
    fun startUp(state: AppState) {
        if (job?.isActive == true) return
        job = state.hintergrundScope.launch {
            try { runOnce(state) } catch (e: CancellationException) { throw e } catch (_: Exception) {
                publishProgress(false, zustand.value.geladen, zustand.value.gesamt, zustand.value.gesperrt)
            }
        }
    }

    fun cancelIt() { job?.cancel(); job = null }

    private suspend fun runOnce(state: AppState) {
        if (!basisGeladen) {
            withContext(Dispatchers.IO) {
                val d = runCatching { EtfProdukte.readFrom(Daten.text(EtfProdukte.DATEI)) }.getOrNull()
                sec = d?.produkte.orEmpty()
                secStand = d?.stand.orEmpty()
                katalog = EtfProdukte.fromCatalog(runCatching { Catalog.get().etfs }.getOrDefault(emptyList()).map {
                    EtfProdukte.KatalogEtf(
                        it.s, it.n, it.a, it.ter, it.x?.let { x -> Catalog.indexName(x) }, when (it.d) { "acc" -> true; "dist" -> false; else -> null },
                    )
                })
                val gespeichert = runCatching { SichereDatei(File(File(state.store.ordner, "etf-produkte"), "yahoo.txt")).readFrom().toString(Charsets.UTF_8) }.getOrNull()
                if (gespeichert != null) EtfProdukte.loadFrom(gespeichert).forEach { profile[it.symbol] = it }
            }
            basisGeladen = true
        }
        publishProgress(true, 0, 0, false)
        // Additional source (only in the edition that has one)
        if (zusatz.isEmpty()) {
            zusatz = runCatching { EtfListeZusatz.loadFrom(state) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
            publishProgress(true, 0, 0, false)
        }
        if (!Quellenwahl.allowed(Quellenrang.Q.YAHOO)) { publishProgress(false, 0, 0, false); return }
        val jetzt = System.currentTimeMillis()
        // Order: catalog ETFs, then by volume; without profile before old profile.
        val katalogSymbole = katalog.map { it.symbol }.toSet()
        val alle = (katalog + EtfProdukte.joinTogether(sec, emptyList(), zusatz, emptyMap()))
            .distinctBy { it.symbol }
            .sortedWith(compareBy<EtfProdukte.Produkt> { it.symbol !in katalogSymbole }.thenByDescending { it.volumenMio ?: 0.0 })
        val offen = alle.filter { p -> profile[p.symbol]?.let { jetzt - it.zeit >= FRISCH_MS } ?: true }.take(HOECHSTENS)
        if (offen.isEmpty()) { publishProgress(false, 0, 0, false); return }
        val platz = Semaphore(3)
        var geladen = 0
        var gesperrt = false
        for ((i, teil) in offen.chunked(PORTION).withIndex()) {
            if (i > 0) delay(PAUSE_MS)
            val antworten = coroutineScope {
                teil.map { p -> async { platz.withPermit { p.symbol to runCatching { state.market.etfProfil(p.symbol) }.onFailure { if (it is CancellationException) throw it }.getOrNull() } } }.awaitAll()
            }
            for ((s, a) in antworten) {
                if (a == null) continue
                if (a.code == 403 || a.code == 429) gesperrt = true
                // A fund without a profile still gets a timestamp, so that it is not asked again on every run
                if (a.code in 200..299) profile[s] = EtfProdukte.Gespeichert(s, jetzt, a.profil ?: EtfProdukte.Profil(null, null, null, null, null, null, null))
            }
            geladen += teil.size
            withContext(Dispatchers.IO) { runCatching { fileOf(state).writeOut(EtfProdukte.persist(profile.values).toByteArray(Charsets.UTF_8)) } }
            publishProgress(true, geladen, offen.size, gesperrt)
            if (gesperrt) break
        }
        publishProgress(false, geladen, offen.size, gesperrt)
    }
}
