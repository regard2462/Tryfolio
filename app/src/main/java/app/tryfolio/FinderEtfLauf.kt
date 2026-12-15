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

// Hintergrund-Auftrag fuer die Grundmenge "Bestaende eines ETFs" im Aktienfinder: Bestandsliste holen (dieselbe Reihenfolge wie die
// Heatmap der Wertpapierseite: N-PORT der SEC oder Liste des Anbieters oder US-Zwilling, sonst die zehn groessten Positionen bei
// Yahoo), Positionen ohne Kuerzel ueber die ISIN zuordnen und die bewertbaren Titel an FinderLauf uebergeben. Die Rechnung steht in
// engine/FinderEtf.kt. Zuordnen und Kurse laufen gedrosselt: drei Suchen gleichzeitig, Portionen zu 30, dazwischen eine Pause, die
// groessten Anteile zuerst und hoechstens 150 Suchen je ETF.
object FinderEtfLauf {

    enum class Phase { BESTAND, ZUORDNEN, FERTIG, KEINER }

    class Stand(
        val symbol: String,
        val name: String,
        val phase: Phase,
        val abbildung: FinderEtf.Abbildung? = null,
        val zugeordnet: Int = 0,
        val zuordnen: Int = 0,
        // Berichtstag der Meldung (JJJJ-MM-TT); null bei der Liste der zehn groessten Positionen
        val stand: String? = null,
        val nurZehn: Boolean = false,
        val herkunft: EtfAnbieterBestand.Herkunft? = null,
        val geladenAm: Long = 0L,
        // Positionen mit ISIN, die noch nie gesucht wurden ("Weitere Titel zuordnen" startet die naechste Portion)
        val weitere: Int = 0,
    )

    // Stand des zuletzt gewaehlten ETFs; die Oberflaeche liest nur ihn.
    val zustand = MutableStateFlow<Stand?>(null)

    // Handelswaehrung der Aktien, die nicht im Katalog stehen: aktienfinderAuffrischen liest sie fuer Boersenwert und Bilanz.
    val waehrungen = ConcurrentHashMap<String, String>()

    private val fertige = ConcurrentHashMap<String, Stand>()

    // Bereits versuchte und gefundene Zuordnungen je ETF (ISIN zu Kuerzel und Name): Erneutes Oeffnen und "Weitere Titel zuordnen"
    // suchen nur, was noch nie gesucht wurde. Bleibt, solange die App laeuft.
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

    // Bewertbare Aktien eines geladenen ETFs (leer, solange er nicht geladen ist), fuer finderAktienIm.
    fun aktien(code: String): List<Catalog.Stock> = fertige[code]?.abbildung?.aktien.orEmpty()

    fun stand(code: String): Stand? = fertige[code]

    fun abbrechen() {
        job?.cancel()
        job = null
        jobCode = null
    }

    // Laedt den Bestand (oder nimmt den frischen gemerkten) und startet danach den Finder mit den bewertbaren Aktien.
    // weitere: die naechste Portion der noch nie gesuchten Positionen zuordnen (sonst nur die erste Portion, danach gemerkte Treffer)
    fun starten(state: AppState, symbol: String, name: String, gewichte: Map<Aktienfinder.Bereich, Double>, neu: Boolean = false, weitere: Boolean = false) {
        val code = FinderEtf.code(symbol)
        if (!neu && job?.isActive == true && jobCode == code) return
        job?.cancel()
        jobCode = code
        job = state.hintergrundScope.launch {
            val frisch = fertige[code]?.takeIf { !neu && System.currentTimeMillis() - it.geladenAm < FRISCH_MS }
            val stand = frisch ?: laden(state, symbol, name, weitere)
            zustand.value = stand
            val a = stand.abbildung
            if (stand.phase == Phase.FERTIG && a != null && a.aktien.isNotEmpty()) FinderLauf.starten(state, code, a.aktien, gewichte)
        }
    }

    private suspend fun laden(state: AppState, symbol: String, name: String, weitere: Boolean): Stand {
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
            val yahoo = try { state.etfBestand(symbol) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            nurZehn = true
            yahoo?.positionen.orEmpty().filter { it.anteil.isFinite() && it.anteil > 0 }
                .map { Komponenten.Komponente(it.symbol, NportBestand.kurzname(it.name), it.anteil, null, "") }
        }
        if (komponenten.size < 2 || FinderEtf.nurAnleihen(komponenten)) {
            return Stand(symbol, name, Phase.KEINER, nurZehn = nurZehn, herkunft = herkunft).also { fertige.remove(code) }
        }
        val katalog = withContext(Dispatchers.IO) { Catalog.get() }.aktien.associateBy { it.s }

        // Positionen ohne Kuerzel ueber die ISIN zuordnen: groesste Anteile zuerst, in Portionen, drei Suchen gleichzeitig
        val alle = komponenten.filter { it.symbol.isBlank() && it.isin.length == 12 }.sortedByDescending { it.anteil }
        // Nur was noch nie gesucht wurde; nach der ersten Portion sucht nur "Weitere Titel zuordnen" weiter
        val offen = if (za.versucht.isNotEmpty() && !weitere) emptyList()
            else alle.filter { it.isin !in za.versucht && it.isin !in za.gefunden }.take(ZUORDNEN_HOECHSTENS)
        val gefunden = HashMap<String, String>()
        if (offen.isNotEmpty()) {
            fun fortschritt(n: Int) { zustand.value = Stand(symbol, name, Phase.ZUORDNEN, zugeordnet = minOf(n, offen.size), zuordnen = offen.size, herkunft = herkunft) }
            fortschritt(0)
            val platz = Semaphore(3)
            suspend fun suchen(liste: List<Komponenten.Komponente>, neuVersuch: Boolean) {
                coroutineScope {
                    liste.map { k -> async { platz.withPermit { k.isin to state.symbolZuIsin(k.isin, neuVersuch) } } }.awaitAll()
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
            // Eine leere Antwort kann eine Ablehnung sein: die groessten Fehlschlaege bekommen nach einer Pause einen zweiten Versuch
            val nochmal = offen.filter { it.isin !in gefunden }.take(40)
            if (nochmal.isNotEmpty()) {
                delay(2_500)
                suchen(nochmal, true)
            }
        }
        za.versucht += offen.map { it.isin }
        za.gefunden += gefunden
        // Titel ohne Katalogeintrag tragen den Namen der Yahoo-Suche, falls vorhanden (sonst bleibt der Name der Meldung, der in
        // FinderEtf.abbilden eine behutsame Gross- und Kleinschreibung bekommt)
        var zugeordnet = komponenten.map { k ->
            if (k.symbol.isBlank()) za.gefunden[k.isin]?.let { s -> k.copy(symbol = s, name = za.namen[k.isin]?.takeIf { it.isNotBlank() } ?: k.name) } ?: k else k
        }
        val ungesucht = alle.count { it.isin !in za.versucht && it.isin !in za.gefunden }

        // Aktien ausserhalb des Katalogs: Handelswaehrung aus dem Kurs; ein Kuerzel ohne Kurs bei Yahoo wird nicht bewertet
        var abb = FinderEtf.abbilden(zugeordnet, katalog) { waehrungen[it].orEmpty() }
        val fremd = abb.aktien.filter { katalog[it.s] == null }.map { it.s }
        if (fremd.isNotEmpty()) {
            val kurse = HashMap<String, app.tryfolio.data.Quote>()
            for (stapel in fremd.chunked(40)) {
                kurse.putAll(try { state.durchbruchKurse(stapel, nurSammel = true) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() })
            }
            kurse.forEach { (s, q) -> q.nativeCurrency.takeIf { it.isNotBlank() }?.let { waehrungen[s] = it } }
            // Kam gar keine Antwort (Ausfall), bleiben alle; sonst fallen Kuerzel ohne Kurs heraus
            val ohneKurs = if (kurse.isEmpty()) emptySet() else fremd.filter { it !in kurse }.toSet()
            if (ohneKurs.isNotEmpty()) zugeordnet = zugeordnet.map { if (it.symbol in ohneKurs) it.copy(symbol = "") else it }
            abb = FinderEtf.abbilden(zugeordnet, katalog) { waehrungen[it].orEmpty() }
        }
        val ergebnis = Stand(symbol, name, Phase.FERTIG, abb, stand = tag, nurZehn = nurZehn, herkunft = herkunft, geladenAm = System.currentTimeMillis(), weitere = ungesucht)
        fertige[code] = ergebnis
        return ergebnis
    }
}
