package app.tryfolio

import app.tryfolio.engine.HausGegenlauf
import app.tryfolio.engine.HausListe
import app.tryfolio.engine.PortfolioTools
import app.tryfolio.market.Gesamt13f
import app.tryfolio.market.Haus13f
import kotlinx.coroutines.async
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// [0.88] Analyst houses against the own holdings: ratings of the houses (Yahoo), holdings first from the holder lists (Yahoo, overall picture of the
// 13F), otherwise from the house's 13F filing at the SEC (Haus13f, read and stored once per house and quarter). The calculation is in
// HausGegenlauf. Result remembered for twelve hours, after an incomplete run only one.
private val gegenlaufSpeicher = ConcurrentHashMap<String, Pair<Long, List<HausGegenlauf.Fall>>>()

// The security page and the analyst sheet do not read more than this many new tables per call (the tables of large banks are large).
private const val MAX_NEUE_TABELLEN = 4

// Already computed cases without a new fetch; empty as long as there are none.
fun cachedHouseCountertrend(symbol: String): List<HausGegenlauf.Fall> = gegenlaufSpeicher[symbol]?.second.orEmpty()

private fun periodEndMs(stichtag: String): Long = (runCatching { LocalDate.parse(stichtag).toEpochDay() }.getOrDefault(0L) + 1) * 86_400_000L - 1

suspend fun AppState.houseCountertrend(symbol: String, land: String?): List<HausGegenlauf.Fall> {
    val jetzt = System.currentTimeMillis()
    gegenlaufSpeicher[symbol]?.takeIf { jetzt - it.first < 12 * 3_600_000L }?.let { return it.second }
    // Only the rating history is awaited, not the hit record of the analyst page (prices, benchmark index, calculation): it was the reason
    // that the point only came after 45 to 60 s. The same history (one fetch per stock) later feeds the analyst page.
    val (quelle, verlauf) = runCatching { analystHistory(symbol) }.getOrNull() ?: return emptyList()
    val urteile = verlauf.urteile
    val haltungen = HausGegenlauf.analystStances(urteile, jetzt)
    if (haltungen.isEmpty()) { gegenlaufSpeicher[symbol] = jetzt to emptyList(); return emptyList() }

    val bestaende = ArrayList<HausGegenlauf.Bestand>()
    // Fetch Yahoo's holder list and daily prices of the listing at the same time (the page has both in memory anyway or needs them)
    val (halterDaten, kurse) = kotlinx.coroutines.coroutineScope {
        val h = async { runCatching { holdersFor(symbol) }.getOrNull() }
        val k = async { runCatching { dailyCloses(quelle) }.getOrDefault(emptyList()) }
        h.await() to k.await()
    }
    // Yahoo's holder list: the change compared with the previous quarter is included
    halterDaten?.halter.orEmpty().forEach { e ->
        HausGegenlauf.caseFromHolder(e.name, e.stichtag, e.stueck, e.wert, e.aenderung, HausGegenlauf.Quelle.YAHOO)?.let { bestaende += it }
    }
    // Overall picture of the 13F: the five largest holders with change
    val g = Gesamt13f.aktuell
    val stichtagG = runCatching { LocalDate.parse(g?.stichtag.orEmpty()).toEpochDay() * 86_400_000L }.getOrDefault(0L)
    Gesamt13f.forItem(g, symbol)?.top.orEmpty().forEach { h ->
        HausGegenlauf.caseFromHolder(h.name, stichtagG, h.stueck, h.wert, h.aenderung, HausGegenlauf.Quelle.GESAMT13F)?.let { bestaende += it }
    }

    // The 13F of the houses at the SEC: only for houses with an entry in the list and only for US securities in dollars
    var luecke = false
    val cusips = Haus13f.cusips(g?.cusip.orEmpty(), symbol)
    val usd = quotes.value[quelle]?.nativeCurrency == "USD" || quotes.value[symbol]?.nativeCurrency == "USD"
    val abrufer = if (cusips.isNotEmpty() && usd) house13fFetcher() else null
    if (abrufer != null) {
        val kurs = { stichtag: String -> PortfolioTools.closeAt(kurse, periodEndMs(stichtag)) ?: 0.0 }
        val heute = LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L))
        val jeHaus = haltungen.mapNotNull { h -> HausListe.findMatch(h.haus)?.let { it to h } }.groupBy({ it.first }, { it.second })
        for ((haus, hl) in jeHaus) {
            val stichtage = hl.flatMap { it.einstufungen }.flatMap { u ->
                val q = HausGegenlauf.quarterEnd(u.zeit)
                listOf(HausGegenlauf.quarterEnd(q.minusMonths(3)), q, HausGegenlauf.followingQuarterEnd(q))
            }.filter { it <= heute }.map { it.toString() }.toSet()
            val rest = MAX_NEUE_TABELLEN - abrufer.neuGeholt
            val quartale = abrufer.quartale(haus, stichtage, cusips, maxNeu = rest.coerceAtLeast(0))
            if (quartale == null || quartale.size < stichtage.size) luecke = true
            if (quartale != null) {
                val summen = quartale.map { q -> HausGegenlauf.QuartalSumme(q.stichtag, q.zeilen, cusips.sumOf { q.positionen[it] ?: 0.0 }) }
                val aenderungen = HausGegenlauf.changesOf(summen, kurs)
                if (aenderungen.isNotEmpty()) bestaende += HausGegenlauf.Bestand(haus.name, aenderungen)
            }
            if (abrufer.lage == Haus13f.Lage.GESPERRT || abrufer.lage == Haus13f.Lage.KEIN_NETZ) { luecke = true; break }
        }
    }
    val splits = runCatching { market.splits(symbol) }.getOrNull().orEmpty().map { it.t }
    val faelle = HausGegenlauf.counterMoveCases(urteile, bestaende, jetzt, splits)
    // After a run with gaps (filing missing, upper limit, block) the result is valid for only one hour
    gegenlaufSpeicher[symbol] = (if (luecke) jetzt - 11 * 3_600_000L else jetzt) to faelle
    return faelle
}
