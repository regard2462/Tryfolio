package app.tryfolio.market

import app.tryfolio.engine.Ersatzquellen
import app.tryfolio.engine.VxKurve
import app.tryfolio.engine.WeitereQuellen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

// Fetches of the further sources (since 5.92, calculation part in engine/WeitereQuellen.kt): CBOE, Drewry, AAR, WSTS without
// a key, CourtListener with own token and Bluesky with own app password. All fetches identify themselves openly with
// name and version of the app and send nothing about the person. Results stay only in memory.
class WeitereAbrufe(private val api: MarketApi, private val kontingent: () -> Abrufkontingent) {

    companion object {
        const val COURTLISTENER = Abrufkontingent.COURTLISTENER
        const val BLUESKY = Abrufkontingent.BLUESKY
        const val BLUESKY_ANMELDUNG = Abrufkontingent.BLUESKY_ANMELDUNG

        // Messages for display under Zugaenge
        const val ABGELEHNT = "abgelehnt"
        const val LIMIT = "limit"
    }

    private val kopf = mapOf("User-Agent" to Ersatzabrufe.KENNUNG)

    private class Speicher<T>(val dauer: Long) {
        val sperre = Mutex()
        @Volatile var stand: Pair<Long, T>? = null
    }

    private suspend fun <T> fetchOrGet(s: Speicher<T>, neu: Boolean, laden: suspend () -> T?): T? = s.sperre.withLock {
        val now = System.currentTimeMillis()
        s.stand?.takeIf { !neu && now - it.first < s.dauer }?.let { return@withLock it.second }
        val wert = runCatching { laden() }.getOrNull()
        if (wert != null) { s.stand = now to wert; wert } else s.stand?.second
    }

    // ------------------------------------------------------------ Without a key

    private val putCall = Speicher<WeitereQuellen.PutCall>(3 * 3_600_000L)
    private val vx = Speicher<VxKurve.Stand>(3 * 3_600_000L)
    private val wci = Speicher<WeitereQuellen.Wci>(12 * 3_600_000L)
    private val bahn = Speicher<WeitereQuellen.Bahnwoche>(12 * 3_600_000L)
    private val chips = Speicher<WeitereQuellen.Halbleiter>(24 * 3_600_000L)

    // Put/call of the last complete trading day (one request, no search over days without a file).
    suspend fun putCall(neu: Boolean = false): WeitereQuellen.PutCall? = fetchOrGet(putCall, neu) {
        val tag = WeitereQuellen.cboeDay(LocalDateTime.now(ZoneId.of("America/New_York")))
        val a = api.buildRequest(WeitereQuellen.cboeUrl(tag), kopf, max = 200_000)
        a.takeIf { it.ok }?.text?.let { WeitereQuellen.parsePutCall(it, tag) ?: Quellen.failUnexpected("stimmung", "cboe") }
    }

    // Archive of the put/call ratio of equity options (closed, 2006 to 2019): one request, kept one day in
    // memory, nothing stored on the device.
    private val putCallArchiv = Speicher<app.tryfolio.engine.PutCallRueckblick.Archiv>(24 * 3_600_000L)

    suspend fun putCallArchive(): app.tryfolio.engine.PutCallRueckblick.Archiv? = fetchOrGet(putCallArchiv, false) {
        val a = api.buildRequest(app.tryfolio.engine.PutCallRueckblick.ADRESSE, kopf, max = 400_000)
        a.takeIf { it.ok }?.text?.let { app.tryfolio.engine.PutCallRueckblick.readFrom(it) ?: Quellen.failUnexpected("stimmung", "cboe") }
    }

    // Cboe VX futures curve from the day's settlement file; if it stays empty or is missing (holiday),
    // at most one further attempt on the previous US trading day.
    suspend fun vx(neu: Boolean = false): VxKurve.Stand? = fetchOrGet(vx, neu) {
        val heute = WeitereQuellen.cboeDay(LocalDateTime.now(ZoneId.of("America/New_York")))
        val a = api.buildRequest(VxKurve.addressFrom(heute), kopf, max = 200_000)
        a.takeIf { it.ok }?.text?.let { VxKurve.readFrom(it, heute) } ?: run {
            var tag = heute.minusDays(1)
            while (!WeitereQuellen.isUsTradingDay(tag)) tag = tag.minusDays(1)
            api.buildRequest(VxKurve.addressFrom(tag), kopf, max = 200_000).takeIf { it.ok }?.text?.let { VxKurve.readFrom(it, tag) }
        }
    }

    suspend fun fetchWci(neu: Boolean = false): WeitereQuellen.Wci? = fetchOrGet(wci, neu) {
        val a = api.buildRequest(WeitereQuellen.DREWRY_SEITE, kopf + ("Accept" to "text/html"), max = 1_500_000)
        a.takeIf { it.ok }?.text?.let { WeitereQuellen.parseWci(it) ?: Quellen.failUnexpected("fruehsignale", "drewry") }
    }

    suspend fun fetchRailWeek(neu: Boolean = false): WeitereQuellen.Bahnwoche? = fetchOrGet(bahn, neu) {
        val a = api.buildRequest(WeitereQuellen.AAR_FEED, kopf + ("Accept" to "application/rss+xml, application/xml"), max = 2_000_000)
        a.takeIf { it.ok }?.text?.let { WeitereQuellen.parseAarRail(it) ?: Quellen.failUnexpected("fruehsignale", "aar") }
    }

    // Semiconductor sales: WSTS page, then the file linked there (a good 150 KB).
    suspend fun fetchSemiconductors(neu: Boolean = false): WeitereQuellen.Halbleiter? = fetchOrGet(chips, neu) {
        val seite = api.buildRequest(WeitereQuellen.WSTS_SEITE, kopf + ("Accept" to "text/html"), max = 1_500_000).takeIf { it.ok }?.text ?: return@fetchOrGet null
        val link = WeitereQuellen.wstsLink(seite) ?: Quellen.failUnexpected("fruehsignale", "wsts link")
        val bytes = api.fileOf(link, 3_000_000, kopf) ?: return@fetchOrGet null
        withContext(Dispatchers.Default) { WeitereQuellen.semiconductorsFromSheets(RegisterImport.xlsx(bytes)) } ?: Quellen.failUnexpected("fruehsignale", "wsts xlsx")
    }

    // ------------------------------------------------------------ CourtListener (own token)

    // Message of the service about the token: ABGELEHNT, LIMIT or null.
    @Volatile var clMeldung: String? = null
        private set

    // A transaction with the name of the person, as far as it is already known.
    data class Richter(val geschaefte: List<WeitereQuellen.RichterGeschaeft>, val namen: Map<Long, String>, val stand: Long)

    private val richter = Speicher<Richter>(12 * 3_600_000L)
    private val namen = ConcurrentHashMap<Long, String>()

    private suspend fun cl(url: String, token: String): String? {
        val k = kontingent()
        if (!k.allowed(COURTLISTENER)) { clMeldung = LIMIT; return null }
        k.bookEntry(COURTLISTENER)
        val a = api.buildRequest(url, kopf + ("Authorization" to "Token $token") + ("Accept" to "application/json"), max = 6_000_000)
        clMeldung = when (a.code) {
            401, 403 -> ABGELEHNT
            429 -> { k.markExhausted(COURTLISTENER); LIMIT }
            else -> if (a.ok) null else clMeldung
        }
        return a.takeIf { it.ok }?.text
    }

    // Search in the court records (company block legal disputes): only addresses on CourtListener, with the person's token
    suspend fun fetchCourtDockets(url: String, token: String): String? {
        if (token.isBlank() || !url.startsWith(Klagen.CL_BASIS + "/api/")) return null
        return cl(url, token.trim())
    }

    // Most recently recorded disclosures with transactions and the names of the first three persons (one fetch per name, the app
    // thus stays under four fetches per minute). Further names are added on later calls.
    suspend fun fetchJudge(token: String, neu: Boolean = false): Richter? {
        if (token.isBlank()) return null
        val r = fetchOrGet(richter, neu) {
            val text = cl(WeitereQuellen.courtListenerDisclosuresUrl(), token) ?: return@fetchOrGet null
            val liste = withContext(Dispatchers.Default) { WeitereQuellen.parseJudgeDisclosures(text) }
            Richter(liste, emptyMap(), System.currentTimeMillis())
        } ?: return null
        val offen = r.geschaefte.map { it.person }.distinct().filter { !namen.containsKey(it) }.take(3)
        for (id in offen) {
            val n = cl(WeitereQuellen.courtListenerPersonUrl(id), token)?.let(WeitereQuellen::parseJudgeName) ?: break
            namen[id] = n
        }
        return r.copy(namen = r.geschaefte.map { it.person }.distinct().mapNotNull { id -> namen[id]?.let { id to it } }.toMap())
    }

    // ------------------------------------------------------------ Bluesky (own app password)

    @Volatile var bskyMeldung: String? = null
        private set

    private val bskySperre = Mutex()
    @Volatile private var sitzung: Triple<String, Long, WeitereQuellen.BskySitzung>? = null
    private val bskyCache = ConcurrentHashMap<String, Pair<Long, WeitereQuellen.BlueskyWoche>>()

    // Login with handle and app password; the session counts as valid here for 90 minutes (Bluesky: about two hours).
    private suspend fun signIn(handle: String, passwort: String, neu: Boolean): WeitereQuellen.BskySitzung? {
        val schluessel = "$handle|${passwort.hashCode()}"
        sitzung?.takeIf { !neu && it.first == schluessel && System.currentTimeMillis() - it.second < 90 * 60_000L }?.let { return it.third }
        val k = kontingent()
        if (!k.allowed(BLUESKY_ANMELDUNG)) { bskyMeldung = LIMIT; return null }
        k.bookEntry(BLUESKY_ANMELDUNG)
        val koerper = kotlinx.serialization.json.JsonObject(mapOf(
            "identifier" to kotlinx.serialization.json.JsonPrimitive(handle),
            "password" to kotlinx.serialization.json.JsonPrimitive(passwort),
        )).toString()
        val a = api.buildRequest(WeitereQuellen.BSKY_ANMELDUNG, kopf + ("Accept" to "application/json"), json = koerper, max = 200_000)
        if (a.code == 401 || a.code == 400) { bskyMeldung = ABGELEHNT; sitzung = null; return null }
        if (a.code == 429) { bskyMeldung = LIMIT; return null }
        val s = a.takeIf { it.ok }?.text?.let(WeitereQuellen::parseBskySession) ?: return null
        bskyMeldung = null
        sitzung = Triple(schluessel, System.currentTimeMillis(), s)
        return s
    }

    // Posts with the name in a period, at most three pages of 100. Null on error, -1 after an expired session.
    private suspend fun countThem(s: WeitereQuellen.BskySitzung, begriff: String, von: Instant, bis: Instant): Pair<Int, Boolean>? {
        var n = 0
        var cursor: String? = null
        repeat(3) {
            val k = kontingent()
            if (!k.allowed(BLUESKY)) { kotlinx.coroutines.delay(k.waitTimeFor(BLUESKY).coerceAtMost(1_000L)); if (!k.allowed(BLUESKY)) return null }
            k.bookEntry(BLUESKY)
            val a = api.buildRequest(WeitereQuellen.searchUrl(s.pds, begriff, von, bis, cursor), kopf + ("Authorization" to "Bearer ${s.zugriff}"), max = 2_000_000)
            if (a.code == 400 || a.code == 401) return -1 to false
            val seite = a.takeIf { it.ok }?.text?.let(WeitereQuellen::parseSearchPage) ?: return null
            n += seite.beitraege
            cursor = seite.cursor ?: return n to false
        }
        return n to (cursor != null)
    }

    // Posts about a company in this and the previous week, stored six hours per name. Null without access.
    suspend fun blueskyWeek(handle: String, passwort: String, name: String): WeitereQuellen.BlueskyWoche? {
        val h = WeitereQuellen.cleanedHandle(handle) ?: return null
        if (!WeitereQuellen.isAppPasswordValid(passwort)) return null
        val begriff = Ersatzquellen.searchName(name).takeIf { it.length >= 3 } ?: return null
        val now = System.currentTimeMillis()
        bskyCache[begriff]?.takeIf { now - it.first < 6 * 3_600_000L }?.let { return it.second }
        return bskySperre.withLock {
            bskyCache[begriff]?.takeIf { now - it.first < 6 * 3_600_000L }?.let { return@withLock it.second }
            val jetzt = Instant.ofEpochMilli(now)
            val vor7 = jetzt.minusSeconds(7 * 86_400L)
            val vor14 = jetzt.minusSeconds(14 * 86_400L)
            var s = signIn(h, passwort.trim(), neu = false) ?: return@withLock null
            var woche = countThem(s, begriff, vor7, jetzt) ?: return@withLock null
            if (woche.first < 0) {
                s = signIn(h, passwort.trim(), neu = true) ?: return@withLock null
                woche = countThem(s, begriff, vor7, jetzt)?.takeIf { it.first >= 0 } ?: return@withLock null
            }
            val vorher = countThem(s, begriff, vor14, vor7)?.takeIf { it.first >= 0 } ?: return@withLock null
            val aus = WeitereQuellen.BlueskyWoche(woche.first, vorher.first, woche.second || vorher.second)
            bskyCache[begriff] = now to aus
            aus
        }
    }

    // New access: discard the old session and stored numbers.
    fun forgetBluesky() {
        sitzung = null
        bskyCache.clear()
        bskyMeldung = null
    }
}
