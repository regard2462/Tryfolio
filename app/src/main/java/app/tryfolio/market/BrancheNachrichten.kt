package app.tryfolio.market

import app.tryfolio.engine.NewsBranchen
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0.86] Older headlines on a sector or topic: a search in Google News (the app's source for name and
// keyword searches) with the topic's search terms, 30 days back, in the app language. Once per topic and language,
// remembered for one hour; a failure is not repeated for ten minutes, with 403 or 429 not at all for six hours.
// No information about the person is sent along. The assignment to the topic is checked afterwards by NewsBranchen, not by the search.
object BrancheNachrichten {
    private class Stand(val am: Long, val liste: List<Rss.Eintrag>)

    private val gemerkt = ConcurrentHashMap<String, Stand>()
    private val fehlerAm = ConcurrentHashMap<String, Long>()

    @Volatile private var gesperrtBis = 0L

    internal const val HALTBAR_MS = 3_600_000L
    internal const val FEHLER_PAUSE_MS = 600_000L
    internal const val SPERRE_MS = 6 * 3_600_000L
    private const val MAX = 100

    private val netz by lazy { MarketApi() }

    internal fun addressFrom(id: String, deutsch: Boolean): String? {
        val t = NewsBranchen.topicOf(id) ?: return null
        return Rss.googleNewsSearchUrl("(" + t.suche(deutsch) + ") when:30d", deutsch)
    }

    // Whether a new fetch is allowed (pure, for the test)
    internal fun mayFetch(jetzt: Long, letzterFehler: Long?, gesperrtBis: Long): Boolean =
        jetzt >= gesperrtBis && (letzterFehler == null || jetzt - letzterFehler >= FEHLER_PAUSE_MS)

    suspend fun fetchOrGet(id: String, deutsch: Boolean, jetzt: Long = System.currentTimeMillis()): List<Rss.Eintrag> {
        val schluessel = id + "_" + (if (deutsch) "de" else "en")
        val alt = gemerkt[schluessel]
        if (alt != null && jetzt - alt.am < HALTBAR_MS) return alt.liste
        if (!mayFetch(jetzt, fehlerAm[schluessel], gesperrtBis)) return alt?.liste.orEmpty()
        val url = addressFrom(id, deutsch) ?: return emptyList()
        val a = try { netz.buildRequest(url, max = 2_000_000) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        if (a == null || !a.ok) {
            fehlerAm[schluessel] = jetzt
            if (a != null && (a.code == 403 || a.code == 429)) gesperrtBis = jetzt + SPERRE_MS
            return alt?.liste.orEmpty()
        }
        val liste = withContext(Dispatchers.Default) {
            Rss.joinTogether(listOf(Rss.readFrom(a.text.orEmpty(), "Google News", Rss.Kategorie.UNTERNEHMEN, google = true)), jetzt, 30).take(MAX)
        }
        if (liste.isEmpty()) { fehlerAm[schluessel] = jetzt; return alt?.liste.orEmpty() }
        gemerkt[schluessel] = Stand(jetzt, liste)
        return liste
    }
}
