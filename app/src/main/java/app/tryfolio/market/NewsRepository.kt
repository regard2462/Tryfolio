package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.util.concurrent.ConcurrentHashMap

// Loads the news feeds and holds the merged headlines. Each feed is queried at most
// every two minutes, at most four at the same time; if a feed fails, its last
// headlines remain.
class NewsRepository(
    private val api: MarketApi,
    val kontingent: Abrufkontingent = Abrufkontingent(null),
    // File on the device for the last loaded state; null = memory only. The state survives
    // closing the app and restarting the device and only bridges the waiting time after opening.
    standDatei: StandDatei? = null,
) {

    // State of the news: headlines, time of the last load, whether loading is in progress, sources without a response.
    data class Stand(
        val eintraege: List<Rss.Eintrag> = emptyList(),
        val geladenAm: Long = 0L,
        val laedt: Boolean = false,
        val fehler: List<String> = emptyList(),
        // Messages of the providers with their own key per group (wrong key, limit, premium).
        val meldungen: Map<String, String> = emptyMap(),
        // true: the headlines come from the stored state (geladenAm is then their fetch time) and not yet
        // from a fetch of this session.
        val gespeichert: Boolean = false,
    )

    private val _stand = MutableStateFlow(Stand())
    val stand: StateFlow<Stand> = _stand.asStateFlow()

    private val cache = ConcurrentHashMap<String, Pair<Long, List<Rss.Eintrag>>>()
    private val lock = Mutex()
    private val gleichzeitig = Semaphore(4)
    private val hostPause = HostPause()
    private val meldungen = ConcurrentHashMap<String, String>()
    private val gruppenSperren = ConcurrentHashMap<String, Mutex>()

    // nurEnglisch: already present headlines of hidden sources (Rss.NICHT_ENGLISCH) disappear before the fetch.
    data class Auftrag(val quellen: List<Rss.Quelle>, val deutsch: Boolean, val ohneAbruf: Set<String> = emptySet(), val nurEnglisch: Boolean = false) {
        fun fetchData(q: Rss.Quelle): Boolean = q.schluessel !in ohneAbruf
    }

    // Load all feeds of the job; neu ignores the cache (pull to refresh).
    suspend fun loadFrom(auftrag: Auftrag, neu: Boolean = false) {
        restoreFromState()
        if (auftrag.nurEnglisch) lock.withLock {
            val v = _stand.value
            val rest = Rss.dropNonEnglish(v.eintraege)
            if (rest.size != v.eintraege.size) _stand.value = v.copy(eintraege = rest)
        }
        loadLocked(auftrag, neu)
        enrichEntries(auftrag)
        writeState()
    }

    private val speicher = standDatei?.let { StandSpeicher(listOf(it), maxZeichen = 2_000_000, maxEintraege = 2) }
    private val standJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; allowSpecialFloatingPointValues = true }
    private var standGelesen = false
    private var zuletztGeschrieben: Pair<Int, Long> = 0 to 0L

    // Put the stored headlines of the last start into the state immediately, as long as nothing has been loaded yet. Without
    // a file, with a damaged file or if headlines are already there, nothing happens.
    suspend fun restoreFromState() {
        val sp = speicher ?: return
        if (standGelesen) return
        standGelesen = true
        val e = withContext(Dispatchers.IO) { sp.readFrom(STAND_SCHLUESSEL) } ?: return
        val liste = withContext(Dispatchers.Default) {
            runCatching { standJson.decodeFromString<List<Rss.Eintrag>>(e.wert) }.getOrNull()?.let { Rss.shortenStoredTeasers(it) }
        }?.takeIf { it.isNotEmpty() } ?: return
        lock.withLock {
            if (_stand.value.eintraege.isEmpty() && _stand.value.geladenAm == 0L) _stand.value = Stand(liste, e.t, false, gespeichert = true)
        }
    }

    // Store the fresh state for the next start: the newest 400 headlines without full text, at most every
    // ten minutes if only the time changes.
    private suspend fun writeState() {
        val sp = speicher ?: return
        val s = _stand.value
        if (s.gespeichert || s.eintraege.isEmpty() || s.geladenAm == 0L) return
        val kennung = s.eintraege.size to s.eintraege.maxOf { it.zeit }
        if (kennung.first == zuletztGeschrieben.first && kennung.second == zuletztGeschrieben.second && s.geladenAm - lastSchreib < 600_000L) return
        zuletztGeschrieben = kennung
        lastSchreib = s.geladenAm
        withContext(Dispatchers.IO) {
            runCatching {
                val text = standJson.encodeToString(Rss.shortenStoredTeasers(s.eintraege.sortedByDescending { it.zeit }.take(400).map { it.copy(absaetze = emptyList()) }))
                sp.writeOut(STAND_SCHLUESSEL, text, s.geladenAm)
                sp.backUp()
            }
        }
    }
    private var lastSchreib = 0L

    private suspend fun loadLocked(auftrag: Auftrag, neu: Boolean) = lock.withLock {
        _stand.value = _stand.value.copy(laedt = true)
        val now = System.currentTimeMillis()
        val fehler = java.util.Collections.synchronizedList(mutableListOf<String>())
        try {
            val listen = coroutineScope {
                auftrag.quellen.map { q ->
                    async {
                        // Sources without a fetch: cache only
                        val liste = if (!auftrag.fetchData(q)) withTeasers(cache[q.adresse]?.second.orEmpty())
                        else if (q.art.gruppe.isNotEmpty()) fetchFromApi(q, neu, now)
                        else fetchOrGet(q.adresse, neu, now, q.abstandMs, q.browserKennung, pauseMs = FeedAnzeige.pauseMillisFor(q)) { xml -> readFrom(q, xml, auftrag.deutsch) }?.let { if (q.anrissVonSeite) withTeasers(it) else it }
                            ?: run { fehler += q.name; withTeasers(cache[q.adresse]?.second.orEmpty()) }
                        // Limit per source before all lists are merged
                        Rss.limited(q, liste)
                    }
                }.awaitAll()
            }
            val frisch = withContext(Dispatchers.Default) { Rss.joinTogether(listen, now) }
            val vorher = _stand.value
            // After starting from the stored state: feeds without a response keep their stored headlines,
            // and with no response at all the state stays with its fetch time (gespeichert = true)
            if (vorher.gespeichert && frisch.isEmpty()) {
                _stand.value = vorher.copy(laedt = false, fehler = fehler.distinct(), meldungen = meldungen.toMap())
                return@withLock
            }
            val alle = if (vorher.gespeichert && fehler.isNotEmpty()) {
                val da = frisch.mapTo(HashSet()) { it.id }
                (frisch + vorher.eintraege.filter { it.quelle in fehler && it.id !in da }).sortedByDescending { it.zeit }
            } else frisch
            _stand.value = Stand(alle, now, false, fehler.distinct(), meldungen.toMap())
        } catch (e: CancellationException) {
            _stand.value = _stand.value.copy(laedt = false)
            throw e
        }
    }

    // Fetch a source with its own key: at most as often as its interval and the group's quota
    // allow; fetches of one group one after another with a minimum interval. Guardian content expires after 23 hours.
    // If the provider reports an error, the message remains for display.
    private suspend fun fetchFromApi(q: Rss.Quelle, neu: Boolean, now: Long): List<Rss.Eintrag> {
        val gruppe = q.art.gruppe
        cache[q.adresse]?.let { (t, liste) ->
            if (q.art == Rss.Art.GUARDIAN && now - t > NachrichtenApis.GUARDIAN_HALTBAR_MS) cache.remove(q.adresse)
            else if (now - t < (if (neu) minOf(q.abstandMs, maxOf(60_000L, q.abstandMs / 4)) else q.abstandMs)) return liste
        }
        val alt = cache[q.adresse]?.second.orEmpty()
        return gruppenSperren.getOrPut(gruppe) { Mutex() }.withLock {
            val w = kontingent.waitTimeFor(gruppe)
            if (w in 1..20_000) kotlinx.coroutines.delay(w)
            if (!kontingent.allowed(gruppe)) {
                meldungen[gruppe] = LIMIT
                return@withLock alt
            }
            kontingent.bookEntry(gruppe)
            val a = gleichzeitig.withPermit { api.buildRequest(q.adresse, q.kopf) }
            if (a.code == 0 || a.text == null) return@withLock alt
            if (a.code == 401 || a.code == 403) { meldungen[gruppe] = SCHLUESSEL; return@withLock alt }
            if (a.code == 429) { meldungen[gruppe] = LIMIT; return@withLock alt }
            val e = withContext(Dispatchers.Default) {
                when (q.art) {
                    Rss.Art.GUARDIAN -> NachrichtenApis.parseGuardian(a.text, q.name, q.kategorie, q.schluessel)
                    Rss.Art.FINNHUB -> NachrichtenApis.parseFinnhubIpos(a.text, q.name, q.kategorie, q.schluessel)
                    Rss.Art.ALPHAVANTAGE -> NachrichtenApis.parseAlphaVantage(a.text, q.name, q.kategorie, q.schluessel)
                    Rss.Art.RSS, Rss.Art.TRUTH, Rss.Art.SEITE -> NachrichtenApis.Ergebnis(emptyList())
                }
            }
            if (e.meldung != null) {
                meldungen[gruppe] = e.meldung
                // Alpha Vantage reports a reached daily limit in the text; then do not ask again until tomorrow
                if (q.art == Rss.Art.ALPHAVANTAGE && Regex("(?i)rate limit|requests per day").containsMatchIn(e.meldung)) kontingent.markExhausted(gruppe)
                return@withLock alt
            }
            meldungen.remove(gruppe)
            cache[q.adresse] = now to e.eintraege
            e.eintraege
        }
    }

    // Teasers from the page (ECB, SNB, Fed): read once per link, empty if the page has no text. Failed attempts
    // (no connection, 429, 5xx) again after ten minutes at the earliest.
    private val anrisse = ConcurrentHashMap<String, Anriss.Ergebnis>()
    private val anrissFehler = ConcurrentHashMap<String, Long>()
    private val anrissLaeuft: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun withTeasers(liste: List<Rss.Eintrag>): List<Rss.Eintrag> = liste.map { e ->
        if (e.zusammenfassung.isNotBlank()) e
        else anrisse[e.link]?.takeIf { it.text.isNotBlank() }?.let { e.copy(zusammenfassung = it.text, zusammenfassungGekuerzt = it.gekuerzt) } ?: e
    }

    // After loading: read missing teasers of the newest entries (visible 7 days, also without date) from the page, at most eight per
    // pass, and then complete the list. Runs outside the lock, the headlines are already there.
    private suspend fun enrichEntries(auftrag: Auftrag) {
        val now = System.currentTimeMillis()
        val offen = auftrag.quellen.filter { it.anrissVonSeite }.flatMap { cache[it.adresse]?.second.orEmpty() }
            .filter { e ->
                e.zusammenfassung.isBlank() && e.link.startsWith("https://") && (e.zeit == 0L || e.zeit in (now - 7 * 86_400_000L)..(now + 3_600_000L)) &&
                    !anrisse.containsKey(e.link) && (anrissFehler[e.link]?.let { now - it > 10 * 60_000L } ?: true)
            }
            .sortedByDescending { it.zeit }.take(8)
            .filter { anrissLaeuft.add(it.link) }
        if (offen.isEmpty()) return
        var neu = false
        try {
            coroutineScope {
                offen.map { e ->
                    async {
                        val a = gleichzeitig.withPermit { api.buildRequest(e.link, kopf = mapOf("Accept" to "text/html,application/xhtml+xml")) }
                        if (a.code == 0 || a.code == 429 || a.code >= 500) anrissFehler[e.link] = now
                        else {
                            val t = if (a.ok) withContext(Dispatchers.Default) { runCatching { Anriss.readFrom(a.text.orEmpty(), e.titel) }.getOrDefault(Anriss.Ergebnis("")) } else Anriss.Ergebnis("")
                            anrisse[e.link] = t
                            anrissFehler.remove(e.link)
                            if (t.text.isNotBlank()) neu = true
                        }
                    }
                }.awaitAll()
            }
        } finally {
            offen.forEach { anrissLaeuft.remove(it.link) }
        }
        if (neu) lock.withLock { _stand.value = _stand.value.copy(eintraege = withTeasers(_stand.value.eintraege)) }
    }

    // Text of a Guardian article via the Content API; null without key, without quota or on error.
    // The text stays only in the sheet's memory.
    suspend fun guardianArticle(link: String, schluessel: String): NachrichtenApis.Artikel? {
        if (schluessel.isBlank()) return null
        val url = NachrichtenApis.guardianArticle(link, schluessel) ?: return null
        val gruppe = Abrufkontingent.GUARDIAN
        return gruppenSperren.getOrPut(gruppe) { Mutex() }.withLock {
            val w = kontingent.waitTimeFor(gruppe)
            if (w in 1..20_000) kotlinx.coroutines.delay(w)
            if (!kontingent.allowed(gruppe)) return@withLock null
            kontingent.bookEntry(gruppe)
            val a = api.buildRequest(url)
            if (!a.ok) null else withContext(Dispatchers.Default) { NachrichtenApis.parseGuardianArticle(a.text!!) }
        }
    }

    // Check whether there is a feed at url; number of headlines, 0 without a feed.
    suspend fun verify(url: String): Int {
        val bytes = runCatching { api.feedBytes(url) }.getOrNull() ?: return 0
        return Rss.readFrom(Rss.text(bytes), "", Rss.Kategorie.EIGENE, basis = url).size
    }

    // Result of checking an own source (5.96): erreichbar = response with content, anzahl = headlines read, titel of the feed.
    // feed: the content is an RSS or Atom feed, even without entries
    // adresse: the feed found if the input was a web page (discovery); status: HTTP status of the input (0 without response)
    data class Pruefung(val erreichbar: Boolean, val anzahl: Int, val titel: String, val feed: Boolean = anzahl > 0, val adresse: String? = null, val status: Int = 200)

    // Check a source: fetch the address with the app's identifier, at most 30 seconds, and read it as a feed.
    // If the input is a web page without a feed, the app searches it for links and common paths (discovery,
    // EigenerFeed.kandidaten), at most six fetches with a pause per host. A block (401, 403, 429) ends the search; nothing
    // is circumvented.
    suspend fun checkFeed(url: String): Pruefung {
        val erste = fetchForCheck(url) ?: return Pruefung(false, 0, "")
        if (erste.code == 0) return Pruefung(false, 0, "", status = 0)
        val text = erste.text
        if (erste.ok && text != null) {
            val p = checkAsFeed(text, url)
            if (p.feed) return p
        }
        if (app.tryfolio.engine.EigenerFeed.isAccessDenied(erste.code)) return Pruefung(true, 0, "", feed = false, status = erste.code)
        if (text == null || !app.tryfolio.engine.EigenerFeed.isWebPage(text)) return Pruefung(true, 0, "", feed = false, status = erste.code)
        for (k in app.tryfolio.engine.EigenerFeed.candidatesFor(url, text)) {
            val a = fetchForCheck(k) ?: continue
            if (app.tryfolio.engine.EigenerFeed.isAccessDenied(a.code)) break
            val t = a.text
            if (!a.ok || t == null) continue
            val p = checkAsFeed(t, k)
            if (p.feed) return p.copy(adresse = k)
        }
        return Pruefung(true, 0, "", feed = false, status = erste.code)
    }

    private suspend fun fetchForCheck(url: String): MarketApi.Antwort? {
        hostPause.waitTimeFor(HostPause.host(url), FeedAnzeige.EIGENE_ABSTAND_MS)
        return kotlinx.coroutines.withTimeoutOrNull(30_000L) {
            runCatching {
                api.buildRequest(url, mapOf("Accept" to "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, text/html;q=0.8, */*;q=0.5"), max = 2_000_000)
            }.getOrNull()
        }
    }

    private suspend fun checkAsFeed(text: String, url: String): Pruefung = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val anzahl = runCatching { Rss.readFrom(text, "", Rss.Kategorie.EIGENE, basis = url).size }.getOrDefault(0)
        val titel = app.tryfolio.engine.EigenerFeed.feedTitle(text)
        Pruefung(true, anzahl, titel, anzahl > 0 || app.tryfolio.engine.EigenerFeed.isFeedText(text), adresse = null)
    }

    private fun readFrom(q: Rss.Quelle, xml: String, deutsch: Boolean): List<Rss.Eintrag> {
        if (q.art == Rss.Art.TRUTH) return TruthNews.listEntries(xml, q)
        if (q.art == Rss.Art.SEITE) return Briefquellen.readFrom(xml, q, deutsch)
        val liste = Rss.readFrom(xml, q.name, q.kategorie, herausgeberAusLink = q.sammelt, schluessel = q.schluessel, basis = q.adresse, google = q.google, volltext = q.volltext)
            .let { l -> if (Rss.isPublisherFeed(q)) l.map { Rss.shortenTeaser(it) } else l }
            .let { l -> FeedAnzeige.processedFeed(q, l) }
            .let { l -> if (q.nurKonflikt) l.filter { app.tryfolio.engine.KriegStichwoerter.isWarHeadline(it.titel, it.zusammenfassung) } else l }
        if (q.nurHerausgeber.isNotBlank()) return Rss.onlyPublisher(liste, q.nurHerausgeber)
        if (!q.nurSprache) return liste
        val teil = if (deutsch) "/de/" else "/en/press/press-releases/"
        return liste.filter { teil in it.link }
    }

    // Fetch and read a feed, with cache; null if it does not respond. browser: fetch with
    // MarketApi.BROWSER_UA.
    private suspend fun fetchOrGet(url: String, neu: Boolean, now: Long, abstand: Long, browser: Boolean = false, pauseMs: Long = 0L, lesen: (String) -> List<Rss.Eintrag>): List<Rss.Eintrag>? {
        // Even „neu“ does not query a feed more often than every half minute, or than its source allows
        cache[url]?.let { (t, liste) -> if (now - t < lockupDays(abstand, neu)) return liste }
        // Pause per host (arXiv, own feeds): same interval for all feeds of the same host, after a failure a rest
        val host = HostPause.host(url)
        if (pauseMs > 0L) {
            if (hostPause.isResting(host)) return null
            hostPause.waitTimeFor(host, pauseMs)
        }
        val bytes = gleichzeitig.withPermit { runCatching { api.feedBytes(url, kopf = if (browser) mapOf("User-Agent" to MarketApi.BROWSER_UA) else emptyMap()) }.getOrNull() }
        if (bytes == null) {
            if (pauseMs > 0L) hostPause.recordFailure(host)
            return null
        }
        val xml = Rss.text(bytes)
        val liste = withContext(Dispatchers.Default) { runCatching { lesen(xml) }.getOrDefault(emptyList()) }
        // An empty response (such as an error page) does not replace existing headlines, not even those of the last start
        if (liste.isEmpty() && (cache[url] != null || app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(xml))) return null
        cache[url] = now to liste
        return liste
    }

    companion object {
        // Period within which a feed is not queried again after a fetch; shorter for „neu“ (pull to refresh), but never under 30 seconds.
        internal fun lockupDays(abstand: Long, neu: Boolean): Long = if (neu) minOf(abstand, maxOf(30_000L, abstand - TTL_MS)) else abstand

        // Messages for display (the UI translates them).
        const val LIMIT = "#limit"
        const val SCHLUESSEL = "#schluessel"

        // Cache per feed: two minutes (feeds rarely change faster; spares the sources).
        const val TTL_MS = 2 * 60_000L
        private const val STAND_SCHLUESSEL = "alle"
    }
}
