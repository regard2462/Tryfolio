package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Rules for individual feeds: what of an entry is shown and how densely a host may be queried.
// arXiv: only title and link to the abstract page, at most one request every three seconds and host.
// Own feeds: title, shortened lead and link, never the whole post; two seconds pause per host.
object FeedAnzeige {
    const val ARXIV_PRAEFIX = "arxiv-"
    const val ARXIV_ABSTAND_MS = 3_000L
    const val EIGENE_ABSTAND_MS = 2_000L

    // Sources that show only title and link (no lead, no fetch of the page for a lead)
    fun isTitleOnly(q: Rss.Quelle): Boolean = q.schluessel.startsWith(ARXIV_PRAEFIX)

    // Smallest interval between two requests to the same host, 0 without a pause
    fun pauseMillisFor(q: Rss.Quelle): Long = when {
        isTitleOnly(q) -> ARXIV_ABSTAND_MS
        q.anbieter == Rss.Anbieter.EIGENE -> EIGENE_ABSTAND_MS
        else -> 0L
    }

    private fun withoutSummary(e: Rss.Eintrag): Rss.Eintrag = e.copy(zusammenfassung = "", zusammenfassungGekuerzt = false, absaetze = emptyList())

    // Prepare the entries of a source for display
    fun processedFeed(q: Rss.Quelle, liste: List<Rss.Eintrag>): List<Rss.Eintrag> = when {
        isTitleOnly(q) -> liste.map { withoutSummary(it) }
        q.anbieter == Rss.Anbieter.EIGENE -> liste.map { Rss.shortenTeaser(it.copy(absaetze = emptyList())) }
        q.schluessel in RssQuellen0812.ANRISS_KURZ -> liste.map { Rss.shortenTeaser(it.copy(absaetze = emptyList())) }
        else -> liste
    }
}

// Pause per host: requests to the same host keep the interval, even if several are waiting at once. After a
// failure the host rests for a while.
class HostPause(private val uhr: () -> Long = { System.currentTimeMillis() }) {
    private val frei = HashMap<String, Long>()
    private val ruhtBis = HashMap<String, Long>()
    private val sperre = Mutex()

    // Waiting time in milliseconds until one's own slot; the slot is thereby taken
    internal suspend fun reserveSlot(host: String, abstandMs: Long): Long {
        if (abstandMs <= 0L || host.isEmpty()) return 0L
        return sperre.withLock {
            val jetzt = uhr()
            val start = maxOf(jetzt, frei[host] ?: 0L)
            frei[host] = start + abstandMs
            start - jetzt
        }
    }

    suspend fun waitTimeFor(host: String, abstandMs: Long) {
        val w = reserveSlot(host, abstandMs)
        if (w > 0L) delay(w)
    }

    suspend fun isResting(host: String): Boolean = sperre.withLock { (ruhtBis[host] ?: 0L) > uhr() }

    suspend fun recordFailure(host: String, minuten: Long = RUHE_MIN) {
        sperre.withLock { ruhtBis[host] = uhr() + minuten * 60_000L }
    }

    companion object {
        const val RUHE_MIN = 15L

        // Host of an address in lower case, without port
        fun host(url: String): String =
            url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':').lowercase()
    }
}
