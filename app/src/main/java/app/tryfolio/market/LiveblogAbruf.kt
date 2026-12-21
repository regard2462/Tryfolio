package app.tryfolio.market

import app.tryfolio.engine.Liveblog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Fetch of the live blogs on wars (0.89). Loading only happens when the line „Liveblog“ is expanded (ZDFheute) or the source
// is tapped (large pages); blog links (Guardian, Al Jazeera) load when the tile is expanded. Cache in memory: 20 minutes, after an error 5 minutes until the next attempt;
// until then the last state stays visible. Quiet: errors give null, no notification. The requests run through MarketApi
// (browser identifier, rate per host), the mapping of sources per edition is in LiveblogFassung.
internal object LiveblogAbruf {
    private const val GUELTIG_MS = 20 * 60_000L
    private const val FEHLER_MS = 5 * 60_000L
    private const val KANAL_MS = 6 * 3_600_000L

    private val api by lazy { MarketApi() }
    private val sperre = Mutex()

    private class Stand(val am: Long, val liste: List<Liveblog.Eintrag>?, val fehler: Boolean)

    private val speicher = HashMap<String, Stand>()
    private val kanaele = HashMap<String, Pair<Long, String>>()

    // Entries of the source; null if nothing could be loaded and nothing is stored
    suspend fun getOrFetch(q: Liveblog.Quelle, jetzt: Long = System.currentTimeMillis()): List<Liveblog.Eintrag>? = sperre.withLock {
        val alt = speicher[q.id]
        if (alt != null && jetzt - alt.am < (if (alt.fehler) FEHLER_MS else GUELTIG_MS)) return@withLock alt.liste
        val neu = try {
            LiveblogFassung.loadFrom(q)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (neu == null || neu.isEmpty()) {
            speicher[q.id] = Stand(jetzt, alt?.liste, true)
            alt?.liste
        } else {
            speicher[q.id] = Stand(jetzt, neu, false)
            neu
        }
    }

    // Load page or interface; status 404 with content only counts if bestehen (SPA pages report 404 with a full page)
    suspend fun text(url: String, max: Int, accept: String, auchWennFehlt: Boolean = false): String? {
        val a = api.buildRequest(url, mapOf("Accept" to accept), max = max)
        return a.text?.takeIf { a.ok || (auchWennFehlt && a.code == 404) }
    }

    const val HTML = "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8"
    const val JSON = "application/json"
    const val XML = "application/xml, text/xml;q=0.9, */*;q=0.8"
    const val RSS = "application/rss+xml, application/xml;q=0.9, */*;q=0.8"

    // ZDFheute: the blog's identifier is in the HTML of the blog page (topic blogs change); if the page is not readable or the
    // remembered identifier leads nowhere, the fixed identifier of the source applies. Then the entries of the JSON interface.
    suspend fun zdfSource(q: Liveblog.Quelle, jetzt: Long = System.currentTimeMillis()): List<Liveblog.Eintrag>? {
        val gemerkt = kanaele[q.id]?.takeIf { jetzt - it.first < KANAL_MS }?.second
        val versuche = ArrayList<String>()
        if (gemerkt != null) versuche += gemerkt
        else {
            val seite = text(q.adresse, 1_500_000, HTML)
            val kanal = seite?.let { Liveblog.zdfChannel(it) }
            if (kanal != null) { kanaele[q.id] = jetzt to kanal; versuche += kanal }
        }
        if (q.kanalFest.isNotBlank() && q.kanalFest !in versuche) versuche += q.kanalFest
        for (kanal in versuche) {
            val antwort = text(Liveblog.zdfUrl(kanal), 1_500_000, JSON) ?: continue
            val liste = Liveblog.parseZdf(antwort, q, LiveblogFassung.ANRISS)
            if (liste.isNotEmpty()) return liste
        }
        kanaele.remove(q.id)
        return null
    }

    // The Guardian: topic feeds of the source, blogs of the day (Liveblog.parseGuardian); null if no feed could be loaded
    suspend fun guardianSource(q: Liveblog.Quelle, jetzt: Long = System.currentTimeMillis()): List<Liveblog.Eintrag>? {
        val muster = Regex(q.muster)
        val listen = (listOf(q.adresse) + q.weitere).mapNotNull { url -> text(url, 2_000_000, RSS)?.let { Liveblog.parseGuardian(it, jetzt, muster) } }
        return if (listen.isEmpty()) null else Liveblog.mergeGuardian(listen, q.bevorzugt.takeIf { it.isNotBlank() }?.let { Regex(it) })
    }
}
