package app.tryfolio.market

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

// Fetches the open US registers of a company (clinical trials, vehicle recalls, product recalls) and remembers
// each result for one day in memory. A result without hits is a valid result (empty) and is remembered,
// null means: not a single response, try again later. The page omits empty sections.
class RegisterAbruf(private val api: MarketApi) {

    private val gemerkt = ConcurrentHashMap<String, Pair<Long, Any>>()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> merken(schluessel: String, laden: suspend () -> Any?): T? {
        gemerkt[schluessel]?.takeIf { System.currentTimeMillis() - it.first < TAG_MS }?.let { return it.second as T }
        val v = runCatching { laden() }.getOrNull()
        if (v is Teil<*>) return v.wert as T
        if (v != null) gemerkt[schluessel] = System.currentTimeMillis() to v
        return v as T?
    }

    // Result for which one of the queries failed: it applies to this display and is not remembered
    private class Teil<T : Any>(val wert: T)

    private fun heute() = LocalDate.now(ZoneOffset.UTC)

    private suspend fun text(url: String): String? = api.anfrage(url).takeIf { it.ok }?.text

    // Clinical trials: two fetches per name (ongoing, recently completed), at most three names.
    suspend fun studien(firma: String): Studien.Ergebnis? = merken("studien|$firma") {
        val namen = Studien.namen(firma).take(3)
        if (namen.isEmpty()) return@merken null
        val h = heute()
        val von = h.minusYears(1).toString()
        val bis = h.toString()
        coroutineScope {
            val suchen = RegisterName.suchbegriffe(namen)
            val a = suchen.map { s -> async { text(Studien.laufendAdresse(s))?.let { Studien.lesen(it, namen) } } }
            val b = suchen.map { s -> async { text(Studien.fertigAdresse(s, von, bis))?.let { Studien.lesen(it, namen) } } }
            val la = a.awaitAll()
            val fe = b.awaitAll()
            if (la.all { it == null } && fe.all { it == null }) null
            else Studien.Ergebnis(la.filterNotNull().flatten().distinctBy { it.nct }, fe.filterNotNull().flatten().distinctBy { it.nct })
                .let { if ((la + fe).any { l -> l == null }) Teil(it) else it }
        }
    }

    private class NhtsaAlle(val rueckrufe: List<Fahrzeugrueckrufe.Rueckruf>, val untersuchungen: List<Fahrzeugrueckrufe.Untersuchung>)

    // All recalls of the last 24 months and the latest investigations of all manufacturers, once per day. The lists
    // are sorted by date and not filterable; they are fetched in groups of four until the page behind the cutoff date ends.
    private suspend fun nhtsaAlle(): NhtsaAlle? = merken("nhtsa|alle") {
        val seit = heute().minusMonths(24).toString()
        val rueck = ArrayList<Fahrzeugrueckrufe.Rueckruf>()
        var seite = 0
        var fertig = false
        while (!fertig && seite < Fahrzeugrueckrufe.MAX_SEITEN_RUECKRUFE) {
            val gruppe = coroutineScope {
                (seite until seite + 4).map { s -> async { text(Fahrzeugrueckrufe.rueckrufAdresse(s * 100))?.let { Fahrzeugrueckrufe.rueckrufeLesen(it) } } }.awaitAll()
            }
            // A missing page makes the list incomplete: remember nothing
            if (gruppe.any { it == null }) return@merken null
            gruppe.filterNotNull().forEach { rueck.addAll(it) }
            fertig = gruppe.any { it!!.isEmpty() || it.last().tag < seit }
            seite += 4
        }
        val unter = coroutineScope {
            (0 until Fahrzeugrueckrufe.SEITEN_UNTERSUCHUNGEN).map { s -> async { text(Fahrzeugrueckrufe.untersuchungAdresse(s * 100))?.let { Fahrzeugrueckrufe.untersuchungenLesen(it) } } }.awaitAll()
        }
        if (unter.any { it == null }) return@merken null
        NhtsaAlle(rueck.filter { it.tag >= seit }, unter.filterNotNull().flatten())
    }

    suspend fun fahrzeuge(firma: String): Fahrzeugrueckrufe.Ergebnis? {
        val namen = Fahrzeugrueckrufe.namen(firma)
        if (namen.isEmpty()) return null
        val alle = nhtsaAlle() ?: return null
        val seit = heute().minusMonths(24).toString()
        return Fahrzeugrueckrufe.Ergebnis(
            Fahrzeugrueckrufe.rueckrufeFuer(alle.rueckrufe, namen, seit),
            Fahrzeugrueckrufe.untersuchungenFuer(alle.untersuchungen, namen),
        )
    }

    // Product recalls of the last 24 months: per search term one fetch in the manufacturer field and one in the title.
    suspend fun produkte(firma: String): List<Produktrueckrufe.Rueckruf>? = merken("cpsc|$firma") {
        val namen = Produktrueckrufe.namen(firma).take(3)
        if (namen.isEmpty()) return@merken null
        val seit = heute().minusMonths(24).toString()
        coroutineScope {
            val suchen = Produktrueckrufe.suchbegriffe(namen)
            val a = suchen.flatMap { s ->
                listOf(Produktrueckrufe.herstellerAdresse(s, seit), Produktrueckrufe.titelAdresse(s, seit)).map { u ->
                    async { text(u)?.let { Produktrueckrufe.lesen(it, namen, seit) } }
                }
            }.awaitAll()
            if (a.all { it == null }) null
            else a.filterNotNull().flatten().distinctBy { it.id }.sortedByDescending { it.tag }.let { if (a.any { l -> l == null }) Teil(it) else it }
        }
    }

    private companion object {
        const val TAG_MS = 24 * 3_600_000L
    }
}
