package app.tryfolio.engine

import app.tryfolio.market.Rss
import java.util.concurrent.ConcurrentHashMap

// [0.86] Headlines by industry or topic: assignment per report (computed once and remembered), count for the row
// "Nachrichten" in the trends and filter for the news page. The assignment itself is in NewsBranchen.
object NewsBranchenListe {

    private val bekannt = ConcurrentHashMap<String, Set<String>>()
    private const val MAX_GEMERKT = 20000

    // Topics of a report; computed only once per report (ID, title, teaser and security list determine the result)
    fun topicsOf(e: Rss.Eintrag, w: NewsBranchen.Werte = NewsBranchen.werte): Set<String> {
        val k = System.identityHashCode(w).toString() + "|" + e.id + "|" + e.titel
        bekannt[k]?.let { return it }
        val t = NewsBranchen.topicsOf(e.titel, e.zusammenfassung, w)
        if (bekannt.size > MAX_GEMERKT) bekannt.clear()
        bekannt[k] = t
        return t
    }

    // Like "Alle" in the news: no newsletters and blogs, from Trump only posts with significance for the economy and markets
    fun belongsToAll(e: Rss.Eintrag): Boolean =
        Rss.Kategorie.BRIEFE !in e.kategorien && Rss.Kategorie.BLOGS !in e.kategorien &&
            (Rss.Kategorie.TRUMP !in e.kategorien || e.themen.isNotEmpty())

    // Reports with the topic (order stays)
    fun listEntries(liste: List<Rss.Eintrag>, id: String, w: NewsBranchen.Werte = NewsBranchen.werte): List<Rss.Eintrag> =
        liste.filter { id in topicsOf(it, w) }

    // Only the newest reports are counted: the computation should not slow down the rest of the app even with thousands of headlines
    const val MAX_ZAEHLUNG = 1500

    private val NICHT_BUCHSTABE = Regex("[^\\p{L}\\p{N}]+")

    // Same report from several feeds: same title without punctuation and capitalization
    private fun titleKey(e: Rss.Eintrag) = e.titel.lowercase().replace(NICHT_BUCHSTABE, " ").trim()

    // The reports to count: newest first, at most MAX_ZAEHLUNG, filtered as under "Alle"
    fun countableEntries(liste: List<Rss.Eintrag>): List<Rss.Eintrag> =
        Rss.tercileLight(liste.filter { belongsToAll(it) }).sortedByDescending { it.zeit }.take(MAX_ZAEHLUNG)

    // Key of the news state: count and newest timestamp. The count is computed once per state and remembered.
    fun newsStateKey(liste: List<Rss.Eintrag>): Long = liste.size * 1_000_003L + (liste.maxOfOrNull { it.zeit } ?: 0L)

    @Volatile private var gezaehlt: Pair<Long, Map<String, Int>>? = null

    fun cachedCount(schluessel: Long): Map<String, Int>? = gezaehlt?.takeIf { it.first == schluessel }?.second

    fun cacheCount(schluessel: Long, z: Map<String, Int>) { gezaehlt = schluessel to z }

    // Number per topic from ready assignments; same titles count once
    fun countByTopic(zuordnung: List<Pair<Rss.Eintrag, Set<String>>>): Map<String, Int> {
        val je = HashMap<String, HashSet<String>>()
        for ((e, ids) in zuordnung) { val k = titleKey(e); for (id in ids) je.getOrPut(id) { HashSet() }.add(k) }
        return je.mapValues { it.value.size }
    }

    // Number of headlines per topic (without pauses between the reports, for tests and small lists)
    fun countThem(liste: List<Rss.Eintrag>, w: NewsBranchen.Werte = NewsBranchen.werte): Map<String, Int> =
        countByTopic(countableEntries(liste).map { it to topicsOf(it, w) })
}
