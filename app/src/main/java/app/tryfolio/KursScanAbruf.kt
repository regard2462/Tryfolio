package app.tryfolio

import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.KursScan
import app.tryfolio.market.Catalog
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// Scan for price patterns in the stock finder (0.78). Checked are the largest liquid securities of the loaded market
// (at most KursScan.HOECHSTENS), plus portfolio and watchlist. Prices and volumes for the filter come from the
// batch fetch the stock finder has already done. The daily closing prices of one year come via the
// existing batch fetch: 20 securities per fetch, in succession with a short pause, remembered for six hours. A scan over
// 400 securities thus needs at most 20 fetches and for up to 100 own securities 5 more; a second scan within
// six hours none. After three empty responses in a row the run ends. The result per market is on the
// device in kursmuster-scan.json.
object KursScanLauf {

    data class Zustand(
        val universum: String? = null,
        val stand: KursScan.Stand? = null,
        val fertig: Int = 0,
        val gesamt: Int = 0,
        val laeuft: Boolean = false,
        val ohneAntwort: Boolean = false,
    )

    val zustand = MutableStateFlow(Zustand())

    private const val REIHEN_MS = 6 * 3_600_000L
    private const val PAUSE_MS = 150L
    private const val ABBRUCH = 3
    private const val JE_ABRUF = 20

    private var lauf: Job? = null
    private val reihen = ConcurrentHashMap<String, Pair<Long, Pair<List<Long>, List<Double>>>>()
    private val sperre = Mutex()
    @Volatile private var staende: Map<String, KursScan.Stand>? = null

    private fun fileOf(state: AppState) = SichereDatei(File(state.store.ordner, "kursmuster-scan.json"))

    private suspend fun storedValue(state: AppState): Map<String, KursScan.Stand> {
        staende?.let { return it }
        return sperre.withLock {
            staende ?: withContext(Dispatchers.IO) {
                runCatching { KursScan.readFrom(fileOf(state).readFrom().toString(Charsets.UTF_8)) }.getOrDefault(emptyMap())
            }.also { staende = it }
        }
    }

    // Show the stored result of the market; a running scan keeps going.
    suspend fun readFrom(state: AppState, universum: String) {
        val alle = storedValue(state)
        zustand.update { if (it.laeuft || (it.universum == universum && it.stand != null)) it else Zustand(universum, alle[universum]) }
    }

    fun startUp(state: AppState, universum: String, daten: List<Aktienfinder.Daten>, minKurs: Double, minVolumen: Double) {
        if (lauf?.isActive == true || daten.isEmpty()) return
        lauf = state.hintergrundScope.launch {
            try {
                coreOf(state, universum, daten, minKurs, minVolumen)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            } finally {
                zustand.update { it.copy(laeuft = false) }
            }
        }
    }

    private suspend fun coreOf(state: AppState, universum: String, daten: List<Aktienfinder.Daten>, minKurs: Double, minVolumen: Double) {
        // Own securities with names: positions without leveraged products, then the watchlist
        val konto = state.account.value
        val katalog = Catalog.loaded()?.aktien?.associateBy { it.s }.orEmpty()
        val eigene = LinkedHashMap<String, String>()
        konto.positions.filter { !it.isDerivative }.forEach { eigene[it.symbol] = it.name }
        konto.watchlist.forEach { s -> if (s !in eigene) eigene[s] = katalog[s]?.n ?: state.quotes.value[s]?.name?.ifBlank { null } ?: s }
        val nachSymbol = daten.associateBy { it.symbol }
        val werte = KursScan.selectionOf(
            daten.map { KursScan.Kandidat(it.symbol, it.werte[Feld.KURS], it.werte[Feld.VOLUMEN_SCHNITT], it.boersenwert) },
            eigene.keys.toList(), minKurs, minVolumen,
        )
        val start = System.currentTimeMillis()
        val offen = werte.filter { s -> reihen[s]?.takeIf { start - it.first < REIHEN_MS } == null }
        var fertig = werte.size - offen.size
        zustand.update { Zustand(universum, it.stand?.takeIf { s -> s.universum == universum }, fertig, werte.size, laeuft = true) }
        var leer = 0
        var erhalten = 0
        for (teil in offen.chunked(JE_ABRUF)) {
            val antwort = state.closingPrices(teil, "1y")
            val jetzt = System.currentTimeMillis()
            for ((s, kerzen) in antwort) {
                val sauber = kerzen.filter { it.close.isFinite() && it.close > 0 }
                reihen[s] = jetzt to (sauber.map { it.t } to sauber.map { it.close })
                erhalten++
            }
            if (antwort.isEmpty()) { if (++leer >= ABBRUCH) break } else leer = 0
            fertig += teil.size
            val f = fertig
            zustand.update { it.copy(fertig = f) }
            delay(PAUSE_MS)
        }
        // If nothing came for any open security, that is an outage; the last result stays
        if (offen.isNotEmpty() && erhalten == 0) {
            zustand.update { it.copy(laeuft = false, ohneAntwort = true) }
            return
        }
        val jetzt = System.currentTimeMillis()
        val stand = withContext(Dispatchers.Default) {
            val da = werte.mapNotNull { s -> reihen[s]?.takeIf { jetzt - it.first < REIHEN_MS }?.second?.takeIf { it.second.size >= KursScan.MIN_KURSE }?.let { s to it } }
            val kurse = state.quotes.value
            val treffer = da.flatMap { (s, r) ->
                KursScan.patternHitsFor(
                    s, nachSymbol[s]?.name ?: eigene[s] ?: s, r.second,
                    nachSymbol[s]?.werte?.get(Feld.KURS) ?: kurse[s]?.price?.takeIf { it > 0 },
                )
            }
            KursScan.Stand(
                universum, jetzt, minKurs, minVolumen, geprueft = da.size, ohneKurse = werte.size - da.size, treffer = treffer,
                bilanz = KursScan.lookBack(da.map { it.second }).mapKeys { it.key.name },
            )
        }
        val alle = storedValue(state) + (universum to stand)
        staende = alle
        withContext(Dispatchers.IO) { runCatching { fileOf(state).writeOut(KursScan.writeOut(alle, jetzt).toByteArray(Charsets.UTF_8)) } }
        zustand.value = Zustand(universum, stand)
    }
}
