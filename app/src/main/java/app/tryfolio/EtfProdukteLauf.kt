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

// Hintergrund-Auftrag fuer die Grundmenge "ETF-Produkte" im Aktienfinder: Die mitgelieferten Angaben (SEC Form N-CEN, Katalog) stehen
// sofort da, die Profile bei Yahoo (Kostenquote, Familie, Kategorie, Volumen, Rendite) werden in Portionen nachgeholt und lokal abgelegt,
// wie bei den Stufen des Finders. Gedrosselt: drei Abrufe gleichzeitig, Portionen zu 15, zwei Sekunden Pause dazwischen, hoechstens 300 je Lauf,
// zuerst die Katalog-ETFs, dann die groessten Fonds. 403 und 429 beenden den Lauf sofort. Ein Profil gilt 14 Tage.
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

    private fun datei(state: AppState): SichereDatei =
        SichereDatei(File(File(state.store.ordner, "etf-produkte").apply { mkdirs() }, "yahoo.txt"))

    private fun veroeffentlichen(laeuft: Boolean, geladen: Int, gesamt: Int, gesperrt: Boolean) {
        val map = profile.mapValues { it.value.profil }
        zustand.value = Stand(
            EtfProdukte.zusammen(sec, katalog, zusatz, map), secStand, geladen, gesamt, laeuft, gesperrt, !Quellenwahl.erlaubt(Quellenrang.Q.YAHOO), EtfListeZusatz.quelle,
        )
    }

    // Mitgelieferte Angaben, Katalog und gespeicherte Profile lesen; danach holt der Lauf, was fehlt oder zu alt ist.
    fun starten(state: AppState) {
        if (job?.isActive == true) return
        job = state.hintergrundScope.launch {
            try { lauf(state) } catch (e: CancellationException) { throw e } catch (_: Exception) {
                veroeffentlichen(false, zustand.value.geladen, zustand.value.gesamt, zustand.value.gesperrt)
            }
        }
    }

    fun abbrechen() { job?.cancel(); job = null }

    private suspend fun lauf(state: AppState) {
        if (!basisGeladen) {
            withContext(Dispatchers.IO) {
                val d = runCatching { EtfProdukte.lesen(Daten.text(EtfProdukte.DATEI)) }.getOrNull()
                sec = d?.produkte.orEmpty()
                secStand = d?.stand.orEmpty()
                katalog = EtfProdukte.ausKatalog(runCatching { Catalog.get().etfs }.getOrDefault(emptyList()).map {
                    EtfProdukte.KatalogEtf(
                        it.s, it.n, it.a, it.ter, it.x?.let { x -> Catalog.indexName(x) }, when (it.d) { "acc" -> true; "dist" -> false; else -> null },
                    )
                })
                val gespeichert = runCatching { SichereDatei(File(File(state.store.ordner, "etf-produkte"), "yahoo.txt")).lesen().toString(Charsets.UTF_8) }.getOrNull()
                if (gespeichert != null) EtfProdukte.laden(gespeichert).forEach { profile[it.symbol] = it }
            }
            basisGeladen = true
        }
        veroeffentlichen(true, 0, 0, false)
        // Zusatzquelle (nur in der Fassung, die eine hat)
        if (zusatz.isEmpty()) {
            zusatz = runCatching { EtfListeZusatz.laden(state) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
            veroeffentlichen(true, 0, 0, false)
        }
        if (!Quellenwahl.erlaubt(Quellenrang.Q.YAHOO)) { veroeffentlichen(false, 0, 0, false); return }
        val jetzt = System.currentTimeMillis()
        // Reihenfolge: Katalog-ETFs, dann nach Volumen; ohne Profil vor altem Profil.
        val katalogSymbole = katalog.map { it.symbol }.toSet()
        val alle = (katalog + EtfProdukte.zusammen(sec, emptyList(), zusatz, emptyMap()))
            .distinctBy { it.symbol }
            .sortedWith(compareBy<EtfProdukte.Produkt> { it.symbol !in katalogSymbole }.thenByDescending { it.volumenMio ?: 0.0 })
        val offen = alle.filter { p -> profile[p.symbol]?.let { jetzt - it.zeit >= FRISCH_MS } ?: true }.take(HOECHSTENS)
        if (offen.isEmpty()) { veroeffentlichen(false, 0, 0, false); return }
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
                // Ein Fonds ohne Profil bekommt trotzdem einen Zeitstempel, damit er nicht bei jedem Lauf neu gefragt wird
                if (a.code in 200..299) profile[s] = EtfProdukte.Gespeichert(s, jetzt, a.profil ?: EtfProdukte.Profil(null, null, null, null, null, null, null))
            }
            geladen += teil.size
            withContext(Dispatchers.IO) { runCatching { datei(state).schreiben(EtfProdukte.speichern(profile.values).toByteArray(Charsets.UTF_8)) } }
            veroeffentlichen(true, geladen, offen.size, gesperrt)
            if (gesperrt) break
        }
        veroeffentlichen(false, geladen, offen.size, gesperrt)
    }
}
