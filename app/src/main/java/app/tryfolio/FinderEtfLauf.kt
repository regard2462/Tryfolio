package app.tryfolio

import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.EtfAnbieterBestand
import app.tryfolio.engine.FinderEtf
import app.tryfolio.engine.Komponenten
import app.tryfolio.engine.NportBestand
import app.tryfolio.market.Catalog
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
import java.util.concurrent.ConcurrentHashMap

// Background job for the universe "Bestaende eines ETFs" (holdings of an ETF) in the stock finder: fetch the holdings list (the same order as the
// heatmap of the security page: SEC N-PORT or the provider's list or US twin, otherwise the ten largest positions at
// Yahoo), assign positions without a symbol via the ISIN and pass the valuable titles to FinderLauf. The calculation is in
// engine/FinderEtf.kt. Assignment and prices run throttled: three searches at the same time, batches of 30, a pause in between, the
// largest weights first and at most 150 searches per ETF.
object FinderEtfLauf {

    enum class Phase { BESTAND, ZUORDNEN, FERTIG, KEINER }

    class Stand(
        val symbol: String,
        val name: String,
        val phase: Phase,
        val abbildung: FinderEtf.Abbildung? = null,
        val zugeordnet: Int = 0,
        val zuordnen: Int = 0,
        // Report date of the filing (JJJJ-MM-TT); null for the list of the ten largest positions
        val stand: String? = null,
        val nurZehn: Boolean = false,
        val herkunft: EtfAnbieterBestand.Herkunft? = null,
        val geladenAm: Long = 0L,
        // Positions with ISIN that have never been searched ("Weitere Titel zuordnen" starts the next batch)
        val weitere: Int = 0,
    )

    // State of the most recently chosen ETF; the UI only reads it.
    val zustand = MutableStateFlow<Stand?>(null)

    // Trading currency of the stocks that are not in the catalog: refreshStockFinder reads it for market capitalization and balance sheet.
    val waehrungen = ConcurrentHashMap<String, String>()

    private val fertige = ConcurrentHashMap<String, Stand>()

    // Assignments already tried and found per ETF (ISIN to symbol and name): reopening and "Weitere Titel zuordnen"
    // only search what has never been searched. Stays as long as the app runs.
    private class Zuordnung {
        val versucht = HashSet<String>()
        val gefunden = HashMap<String, String>()
        val namen = HashMap<String, String>()
    }
    private val zuordnungen = ConcurrentHashMap<String, Zuordnung>()
    private const val FRISCH_MS = 30 * 60_000L
    private const val ZUORDNEN_HOECHSTENS = 150
    private const val PORTION = 30
    private const val PAUSE_MS = 1_500L

    private var job: Job? = null
    private var jobCode: String? = null

    // Valuable stocks of a loaded ETF (empty as long as it is not loaded), for finderStocksIn.
    fun stocksOf(code: String): List<Catalog.Stock> = fertige[code]?.abbildung?.aktien.orEmpty()

    fun stateOf(code: String): Stand? = fertige[code]

    fun cancelIt() {
        job?.cancel()
        job = null
        jobCode = null
    }

    // Loads the holdings (or takes the fresh remembered ones) and then starts the finder with the valuable stocks.
    // weitere: assign the next batch of the never-searched positions (otherwise only the first batch, then remembered hits)
    fun startUp(state: AppState, symbol: String, name: String, gewichte: Map<Aktienfinder.Bereich, Double>, neu: Boolean = false, weitere: Boolean = false) {
        val code = FinderEtf.code(symbol)
        if (!neu && job?.isActive == true && jobCode == code) return
        job?.cancel()
        jobCode = code
        job = state.hintergrundScope.launch {
            val frisch = fertige[code]?.takeIf { !neu && System.currentTimeMillis() - it.geladenAm < FRISCH_MS }
            val stand = frisch ?: loadFrom(state, symbol, name, weitere)
            zustand.value = stand
            val a = stand.abbildung
            if (stand.phase == Phase.FERTIG && a != null && a.aktien.isNotEmpty()) FinderLauf.startUp(state, code, a.aktien, gewichte)
        }
    }

    private suspend fun loadFrom(state: AppState, symbol: String, name: String, weitere: Boolean): Stand {
        val code = FinderEtf.code(symbol)
        val za = zuordnungen.getOrPut(code) { Zuordnung() }
        zustand.value = Stand(symbol, name, Phase.BESTAND)
        var herkunft: EtfAnbieterBestand.Herkunft? = null
        var tag: String? = null
        var nurZehn = false
        val nport = try { state.etfNport(symbol) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        val komponenten: List<Komponenten.Komponente> = if (nport != null && nport.komponenten.size >= 2) {
            herkunft = nport.herkunft
            tag = nport.stand
            nport.komponenten
        } else {
            val yahoo = try { state.etfHoldings(symbol) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            nurZehn = true
            yahoo?.positionen.orEmpty().filter { it.anteil.isFinite() && it.anteil > 0 }
                .map { Komponenten.Komponente(it.symbol, NportBestand.shortSecurityName(it.name), it.anteil, null, "") }
        }
        if (komponenten.size < 2 || FinderEtf.isBondsOnly(komponenten)) {
            return Stand(symbol, name, Phase.KEINER, nurZehn = nurZehn, herkunft = herkunft).also { fertige.remove(code) }
        }
        val katalog = withContext(Dispatchers.IO) { Catalog.get() }.aktien.associateBy { it.s }

        // Assign positions without a symbol via the ISIN: largest weights first, in batches, three searches at the same time
        val alle = komponenten.filter { it.symbol.isBlank() && it.isin.length == 12 }.sortedByDescending { it.anteil }
        // Only what has never been searched; after the first batch only "Weitere Titel zuordnen" searches further
        val offen = if (za.versucht.isNotEmpty() && !weitere) emptyList()
            else alle.filter { it.isin !in za.versucht && it.isin !in za.gefunden }.take(ZUORDNEN_HOECHSTENS)
        val gefunden = HashMap<String, String>()
        if (offen.isNotEmpty()) {
            fun fortschritt(n: Int) { zustand.value = Stand(symbol, name, Phase.ZUORDNEN, zugeordnet = minOf(n, offen.size), zuordnen = offen.size, herkunft = herkunft) }
            fortschritt(0)
            val platz = Semaphore(3)
            suspend fun suchen(liste: List<Komponenten.Komponente>, neuVersuch: Boolean) {
                coroutineScope {
                    liste.map { k -> async { platz.withPermit { k.isin to state.symbolForIsin(k.isin, neuVersuch) } } }.awaitAll()
                }.forEach { (isin, s) ->
                    if (s != null) {
                        gefunden[isin] = s
                        state.isinNamen[isin]?.let { za.namen[isin] = it }
                    }
                }
            }
            for ((i, teil) in offen.chunked(PORTION).withIndex()) {
                if (i > 0) delay(PAUSE_MS)
                suchen(teil, false)
                fortschritt((i + 1) * PORTION)
            }
            // An empty response can be a rejection: the largest failures get a second attempt after a pause
            val nochmal = offen.filter { it.isin !in gefunden }.take(40)
            if (nochmal.isNotEmpty()) {
                delay(2_500)
                suchen(nochmal, true)
            }
        }
        za.versucht += offen.map { it.isin }
        za.gefunden += gefunden
        // Titles without a catalog entry carry the name from the Yahoo search, if present (otherwise the name from the filing stays, which in
        // FinderEtf.abbilden gets careful upper and lower casing)
        var zugeordnet = komponenten.map { k ->
            if (k.symbol.isBlank()) za.gefunden[k.isin]?.let { s -> k.copy(symbol = s, name = za.namen[k.isin]?.takeIf { it.isNotBlank() } ?: k.name) } ?: k else k
        }
        val ungesucht = alle.count { it.isin !in za.versucht && it.isin !in za.gefunden }

        // Stocks outside the catalog: trading currency from the price; a symbol without a price at Yahoo is not valued
        var abb = FinderEtf.mapHoldings(zugeordnet, katalog) { waehrungen[it].orEmpty() }
        val fremd = abb.aktien.filter { katalog[it.s] == null }.map { it.s }
        if (fremd.isNotEmpty()) {
            val kurse = HashMap<String, app.tryfolio.data.Quote>()
            for (stapel in fremd.chunked(40)) {
                kurse.putAll(try { state.breakthroughQuotes(stapel, nurSammel = true) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() })
            }
            kurse.forEach { (s, q) -> q.nativeCurrency.takeIf { it.isNotBlank() }?.let { waehrungen[s] = it } }
            // If no response at all came (outage), all stay; otherwise symbols without a price drop out
            val ohneKurs = if (kurse.isEmpty()) emptySet() else fremd.filter { it !in kurse }.toSet()
            if (ohneKurs.isNotEmpty()) zugeordnet = zugeordnet.map { if (it.symbol in ohneKurs) it.copy(symbol = "") else it }
            abb = FinderEtf.mapHoldings(zugeordnet, katalog) { waehrungen[it].orEmpty() }
        }
        val ergebnis = Stand(symbol, name, Phase.FERTIG, abb, stand = tag, nurZehn = nurZehn, herkunft = herkunft, geladenAm = System.currentTimeMillis(), weitere = ungesucht)
        fertige[code] = ergebnis
        return ergebnis
    }
}
