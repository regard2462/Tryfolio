package app.tryfolio

import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Faktornoten
import app.tryfolio.market.Catalog
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

// Factor grades and dividend grades of a stock (Faktornoten.kt): loading the comparison securities. The whole catalog serves as comparison
// (batch fetch as in the stock finder, remembered for 30 minutes). For the stock's sector there are additionally the profiles, annual statements and
// dividend series of up to FAKTOR_VERGLEICHER securities, with the usual throttled fetches (profile and statements are then
// on the device). Everything except the batch fetch runs in the background; the page shows after each stage what has already been computed.

internal const val FAKTOR_VERGLEICHER = 24

// This many dividend payers with a history the group of dividend grades needs (Faktornoten.MIN_GRUPPE), with a reserve for securities
// without two full payment years
internal const val FAKTOR_MIN_ZAHLER = 16

// Time limits: per dividend fetch, for the profiles and statements of the comparison securities, for all dividend fetches together.
// After that, what is there applies; the loading indicator always ends.
internal const val FAKTOR_ABRUF_MS = 12_000L
internal const val FAKTOR_STUFE2_MS = 45_000L
internal const val FAKTOR_STUFE3_MS = 30_000L

// Concurrent dividend fetches (the gate at the host additionally limits the side fetches)
internal const val FAKTOR_PARALLEL = 4

internal object FaktorSpeicher {
    private const val GUELTIG_MS = 30 * 60_000L
    private const val DIVIDENDE_MS = 12 * 3_600_000L
    // A state that is missing values is only valid briefly; after that the next opening fetches what is missing
    private const val LUECKE_MS = 3 * 60_000L
    @Volatile var zeit = 0L
    @Volatile var universum: List<Aktienfinder.Daten> = emptyList()
    val dividenden = ConcurrentHashMap<String, Pair<Long, Faktornoten.Statistik?>>()
    val stand = ConcurrentHashMap<String, Pair<Long, FaktorStand>>()

    fun freshOne(jetzt: Long): Boolean = universum.isNotEmpty() && jetzt - zeit < GUELTIG_MS

    fun freshDividend(symbol: String, jetzt: Long): Boolean = dividenden[symbol]?.let { jetzt - it.first < DIVIDENDE_MS } == true

    fun freshFactorState(symbol: String, jetzt: Long): FaktorStand? =
        stand[symbol]?.takeIf { jetzt - it.first < (if (it.second.luecken) LUECKE_MS else GUELTIG_MS) && it.second.fertig }?.second
}

// ziel: the data of the stock with everything that is loaded; gesamt: the grades; vergleich: number of securities in the list; fertig: all stages loaded.
// stufe: 1 catalog loaded, 2 sector loaded (the dividend histories are still missing), 3 finished.
// luecken: finished, but fetches remained at the time limit or without a response.
internal class FaktorStand(
    val ziel: Aktienfinder.Daten, val gesamt: Faktornoten.Gesamt, val vergleich: Int, val fertig: Boolean, val stufe: Int = if (fertig) 3 else 1,
    val luecken: Boolean = false,
)

// Grades of the stock ziel against the list. stat: dividend statistics per security (only for the loaded ones).
internal fun computeFactors(ziel: Aktienfinder.Daten, liste: List<Aktienfinder.Daten>, stat: Map<String, Faktornoten.Statistik?>): Faktornoten.Gesamt {
    fun z(d: Aktienfinder.Daten) = Faktornoten.zeile(d, d.faktorWerte + stat[d.symbol]?.valuesOf().orEmpty())
    val zeilen = liste.filter { it.symbol != ziel.symbol }.map { z(it) } + z(ziel)
    return Faktornoten.allOf(z(ziel), zeilen)
}

// Peers of the stock: securities of the same industry in the catalog, largest first; if there are fewer than twelve, securities of the same sector are added.
internal fun factorPeers(ziel: Aktienfinder.Daten, liste: List<Aktienfinder.Daten>, hoechstens: Int = FAKTOR_VERGLEICHER): List<Aktienfinder.Daten> {
    val andere = liste.filter { it.symbol != ziel.symbol }
    val branche = if (ziel.branche.isBlank()) emptyList() else andere.filter { it.branche == ziel.branche }
    val sektor = Faktornoten.sectorFor(ziel.branche, ziel.sektor)
    val erg = if (branche.size >= 12 || sektor.isBlank()) branche
    else branche + andere.filter { it.branche != ziel.branche && Faktornoten.sectorFor(it.branche, it.sektor) == sektor }
    return erg.sortedByDescending { it.boersenwert ?: 0.0 }.take(hoechstens)
}

// Fetches comparison securities and computes the grades. zwischen reports the state after each stage (fertig = false), fortschritt 0 to 1.
// null if no metrics come for the stock.
internal suspend fun AppState.fetchFactorGrades(symbol: String, name: String, fortschritt: (Float) -> Unit, zwischen: (FaktorStand) -> Unit): FaktorStand? {
    val jetzt0 = System.currentTimeMillis()
    FaktorSpeicher.freshFactorState(symbol, jetzt0)?.let { return it }
    val katalog = Catalog.loaded()
    val stock = katalog?.aktien?.firstOrNull { it.s == symbol } ?: Catalog.Stock(symbol, name)

    // Stage 1: the catalog as comparison, momentum, valuation by price figures
    var basis = FaktorSpeicher.universum.takeIf { FaktorSpeicher.freshOne(jetzt0) }
    if (basis == null && katalog != null) {
        basis = try {
            loadStockFinder("ALLE", finderStocksIn("ALLE", katalog), speichern = false) { fortschritt(it * 0.5f) }
        } catch (e: FinderOhneAntwort) { e.daten } catch (e: CancellationException) { throw e }
        if (basis.isNotEmpty()) { FaktorSpeicher.universum = basis; FaktorSpeicher.zeit = System.currentTimeMillis() }
    }
    val roh = basis.orEmpty()
    val ziel = rethrowCancellation { finderSingleStock(stock, mitBewertung = false) }.getOrNull() ?: return null
    fortschritt(0.55f)
    var liste = withContext(Dispatchers.Default) { refreshStockFinder(roh.filter { it.symbol != symbol }, speichern = false) + ziel }
    val statistik = HashMap<String, Faktornoten.Statistik?>()
    suspend fun computeFrom(fertig: Boolean, stufe: Int = if (fertig) 3 else 1): FaktorStand {
        val zd = liste.first { it.symbol == symbol }
        val g = withContext(Dispatchers.Default) { computeFactors(zd, liste, statistik) }
        return FaktorStand(zd, g, liste.size, fertig, stufe)
    }
    zwischen(computeFrom(false))

    // Stage 2: profiles and annual statements of the comparison securities from the sector and of the dividend payers that are missing for the group of
    // dividend grades (the safety grades need their metrics). Profiles and statements run side by side,
    // together at most FAKTOR_STUFE2_MS.
    var luecken = false
    val vergleicher = factorPeers(ziel, liste)
    val branchenZahler = (listOf(symbol) + vergleicher.filter { (it.dividende ?: 0.0) > 0.0 }.map { it.symbol }).distinct()
    val zielSektor = Faktornoten.sectorFor(ziel.branche, ziel.sektor)
    val mehrZahler = if (branchenZahler.size >= FAKTOR_MIN_ZAHLER) emptyList() else liste
        .filter { it.symbol != symbol && it.symbol !in branchenZahler && (it.dividende ?: 0.0) > 0.0 }
        .sortedWith(compareByDescending<Aktienfinder.Daten> { zielSektor.isNotBlank() && Faktornoten.sectorFor(it.branche, it.sektor) == zielSektor }
            .thenByDescending { it.boersenwert ?: 0.0 })
        .take(FAKTOR_MIN_ZAHLER - branchenZahler.size)
    val zuLaden = (vergleicher + mehrZahler).distinctBy { it.symbol }
    val ohneProfil = zuLaden.filter { !it.mitDetails }.map { it.symbol }
    val ohneAbschluss = zuLaden.filter { Aktienfinder.withFinancials(it.branche) && !FinderBilanzSpeicher.isAvailableNow(it.symbol) }.map { it.symbol }
    if (ohneProfil.isNotEmpty() || ohneAbschluss.isNotEmpty()) {
        val ok = withTimeoutOrNull(FAKTOR_STUFE2_MS) {
            coroutineScope {
                launch { if (ohneProfil.isNotEmpty()) loadFinderDetails(ohneProfil, emptyMap()) { fortschritt(0.55f + 0.25f * it) } }
                launch { if (ohneAbschluss.isNotEmpty()) fetchFinderFinancials(ohneAbschluss) { } }
            }
            true
        }
        if (ok == null) luecken = true
    }
    fortschritt(0.85f)
    liste = withContext(Dispatchers.Default) { refreshStockFinder(liste, speichern = false) }
    zwischen(computeFrom(false, 2))

    // Stage 3: dividend series of the stock and the paying comparison securities, limited concurrency, each fetch with a time limit and
    // in total at most FAKTOR_STUFE3_MS. A series without a response is not remembered (otherwise the gap would stay for twelve hours).
    val zahler = branchenZahler + mehrZahler.map { it.symbol }
    if ((liste.first { it.symbol == symbol }.dividende ?: 0.0) > 0.0) {
        val jetzt = System.currentTimeMillis()
        val platz = Semaphore(FAKTOR_PARALLEL)
        val offen = zahler.filter { !FaktorSpeicher.freshDividend(it, jetzt) }
        val ok = withTimeoutOrNull(FAKTOR_STUFE3_MS) {
            coroutineScope {
                offen.map { s ->
                    async {
                        platz.withPermit {
                            val z = withTimeoutOrNull(FAKTOR_ABRUF_MS) { rethrowCancellation { factorPayments(s) }.getOrNull() }
                            if (!z.isNullOrEmpty()) FaktorSpeicher.dividenden[s] = jetzt to Faktornoten.paymentStatistics(z, jetzt)
                        }
                    }
                }.awaitAll()
            }
            true
        }
        if (ok == null || offen.any { !FaktorSpeicher.dividenden.containsKey(it) }) luecken = true
    }
    zahler.forEach { s -> FaktorSpeicher.dividenden[s]?.let { statistik[s] = it.second } }
    val ende = computeFrom(true).let { FaktorStand(it.ziel, it.gesamt, it.vergleich, true, 3, luecken) }
    FaktorSpeicher.stand[symbol] = System.currentTimeMillis() to ende
    fortschritt(1f)
    return ende
}
