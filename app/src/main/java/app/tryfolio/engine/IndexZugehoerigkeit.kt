package app.tryfolio.engine

import app.tryfolio.market.FirmaGeschichte
import app.tryfolio.market.FirmaGeschichte.Art
import app.tryfolio.market.FirmaGeschichte.Ereignis
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

// Index membership of a stock (0.83): inclusion and removal with date as events of the timeline in the history.
// Sources: the bundled member lists of the S&P 500 and Nasdaq-100 (both MIT licence, file indizes/*.json) and the
// statement "Teil von" (part of, P361) with start and end from Wikidata (CC0). Only statements with a date become events, a membership
// without a date is dropped. Pure functions without network.
object IndexZugehoerigkeit {

    class Index(val qid: String, val name: String)

    // Indices that are read from Wikidata (identifiers searched and checked at Wikidata on 23.11.2026)
    val INDIZES: List<Index> = listOf(
        Index("Q242345", "S&P 500"), Index("Q507306", "Nasdaq-100"), Index("Q180816", "Dow Jones"),
        Index("Q155718", "DAX"), Index("Q595622", "MDAX"), Index("Q448445", "SDAX"), Index("Q378967", "TecDAX"),
        Index("Q981010", "Euro Stoxx 50"), Index("Q466496", "FTSE 100"), Index("Q648828", "CAC 40"),
        Index("Q291539", "AEX"), Index("Q938032", "IBEX 35"), Index("Q767273", "OMX Stockholm 30"),
    )

    const val SP500 = "S&P 500"
    const val NASDAQ100 = "Nasdaq-100"

    const val QUELLE_SP500 = "https://github.com/fja05680/sp500"
    const val QUELLE_NASDAQ100 = "https://github.com/jmccarrell/n100tickers"

    fun isIndexKind(art: Art): Boolean = art == Art.INDEX_AUFNAHME || art == Art.INDEX_STREICHUNG

    private val json = Json { ignoreUnknownKeys = true }

    // Statements "Teil von" (P361) with a start or end whose target is a known index
    fun eventsFromWikidata(anspruch: JsonObject, link: String): List<Ereignis> {
        val aus = ArrayList<Ereignis>()
        for (a in FirmaGeschichte.statementsOf(anspruch, "P361")) {
            val index = INDIZES.firstOrNull { it.qid == a.id } ?: continue
            a.start?.takeIf { it.isNotBlank() }?.let { aus += Ereignis(Art.INDEX_AUFNAHME, it, a = index.name, link = link) }
            a.ende?.takeIf { it.isNotBlank() }?.let { aus += Ereignis(Art.INDEX_STREICHUNG, it, a = index.name, link = link) }
        }
        return aus
    }

    private fun norm(s: String) = s.trim().uppercase().replace('-', '.')

    // Inclusion in the index according to the bundled list (format as indizes/sp500_mitglieder.json): only if the symbol is a member
    // today. The day is the first inclusion day from "seit", otherwise the start of today's period if it lies after the
    // start of the list. Without a documented day no event. Earlier periods do not count (symbols get reused).
    fun eventFromList(text: String, index: String, symbol: String, link: String): Ereignis? = runCatching {
        val k = norm(symbol)
        if (k.isEmpty()) return null
        val o = json.parseToJsonElement(text) as JsonObject
        val a = (o["a"] as JsonArray).mapNotNull { e ->
            val z = e as? JsonArray ?: return@mapNotNull null
            val kuerzel = (z.getOrNull(0) as? JsonPrimitive)?.content ?: return@mapNotNull null
            val ab = (z.getOrNull(1) as? JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
            val bis = (z.getOrNull(2) as? JsonPrimitive)?.content?.toLongOrNull()
            Triple(norm(kuerzel), ab, bis)
        }
        if (a.isEmpty()) return null
        val beginn = a.minOf { it.second }
        val heute = a.firstOrNull { it.first == k && it.third == null } ?: return null
        val seit = (o["seit"] as? JsonObject)?.entries?.firstOrNull { norm(it.key) == k }?.value?.let { (it as? JsonPrimitive)?.content?.toLongOrNull() }
        val tag = seit ?: heute.second.takeIf { it > beginn } ?: return null
        Ereignis(Art.INDEX_AUFNAHME, LocalDate.ofEpochDay(tag).toString(), a = index, link = link)
    }.getOrNull()

    // List events take precedence: for an index with an inclusion from the list, the inclusions from Wikidata are dropped
    fun tidyUp(liste: List<Ereignis>): List<Ereignis> {
        val ausListe = liste.filter { it.art == Art.INDEX_AUFNAHME && it.link.contains("github.com") }.map { it.a }.toSet()
        return liste.filterNot { it.art == Art.INDEX_AUFNAHME && it.a in ausListe && !it.link.contains("github.com") }
    }
}
