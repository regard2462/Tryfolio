package app.tryfolio.market

import app.tryfolio.engine.RedditAuswertung.Beitrag
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Official Reddit API with own key. Each person creates their own app at reddit.com/prefs/apps and
// enters its client ID (for „script“ or „web app“ also the secret). Reddit grants new access only on application.
// Without a Reddit account the app authenticates only for itself („application only“) and only reads: search in a few
// stock market subreddits and their newest posts. Conditions it complies with: non-commercial, at most
// 100 fetches per minute (the app fewer, see Abrufkontingent), its own identifier in the User-Agent without information about the
// person, contents only cached and with a link to the post; it does not show 18+ posts.
class RedditApi(
    private val anfrage: suspend (url: String, kopf: Map<String, String>, formular: List<Pair<String, String>>?) -> MarketApi.Antwort,
    private val kontingent: Abrufkontingent,
    private val uhr: () -> Long = System::currentTimeMillis,
) {
    constructor(api: MarketApi, kontingent: Abrufkontingent) :
        this({ url, kopf, formular -> api.buildRequest(url, kopf, formular) }, kontingent)

    companion object {
        const val TOKEN = "https://www.reddit.com/api/v1/access_token"
        const val OAUTH = "https://oauth.reddit.com"
        // Page for creating an app at Reddit.
        const val APPS = "https://www.reddit.com/prefs/apps"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
        private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

        // Address of the search for frage in subs, newest first, in the period zeit (day, week, month, year).
        fun searchUrl(subs: List<String>, frage: String, zeit: String = "month", anzahl: Int = 50): String =
            "$OAUTH/r/${subs.joinToString("+")}/search?q=${enc(frage)}&restrict_sr=1&sort=new&t=$zeit&limit=$anzahl&raw_json=1"

        fun newPostsUrl(subs: List<String>, anzahl: Int = 100, nach: String? = null): String =
            "$OAUTH/r/${subs.joinToString("+")}/new?limit=$anzahl&raw_json=1" + (nach?.let { "&after=${enc(it)}" } ?: "")

        // One page of the newest posts: oldest time (without pinned posts, also of the
        // omitted 18+ posts) and the marker of the next page, null at the end of the list.
        class Seite(val beitraege: List<Beitrag>, val aeltesteMs: Long?, val nach: String?)

        fun parseProjectionPage(text: String): Seite? = runCatching {
            val daten = json.parseToJsonElement(text).obj()?.get("data").obj() ?: return null
            val kinder = daten["children"] as? JsonArray ?: return null
            val zeiten = kinder.mapNotNull { k ->
                val d = k.obj()?.get("data").obj() ?: return@mapNotNull null
                if (d["stickied"].text() == "true") null else d["created_utc"].text()?.toDoubleOrNull()?.let { (it * 1000).toLong() }
            }
            Seite(parsePosts(text), zeiten.minOrNull(), daten["after"].text()?.takeIf { it.isNotBlank() })
        }.getOrNull()

        // Search query for a security: symbol (without exchange suffix) or name, each in quotation marks.
        fun searchQuery(symbol: String, name: String): String {
            val basis = symbol.substringBefore('.').substringBefore('-')
            val kurz = app.tryfolio.engine.RedditAuswertung.shortSecurityName(name)
            return listOf(basis, kurz).filter { it.length >= 2 }.distinctBy { it.lowercase() }.joinToString(" OR ") { "\"$it\"" }
        }

        // Login as a form: with secret as a confidential app, otherwise as an installed app without device ID.
        fun loginForm(secret: String): List<Pair<String, String>> =
            if (secret.isNotBlank()) listOf("grant_type" to "client_credentials")
            else listOf("grant_type" to "https://oauth.reddit.com/grants/installed_client", "device_id" to "DO_NOT_TRACK_THIS_DEVICE")

        @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
        fun loginHeaders(id: String, secret: String): Map<String, String> =
            mapOf("Authorization" to "Basic " + kotlin.io.encoding.Base64.encode("${id.trim()}:${secret.trim()}".encodeToByteArray()))

        // Access token and validity in seconds from the login response.
        fun parseToken(text: String): Pair<String, Long>? = runCatching {
            val o = json.parseToJsonElement(text).obj() ?: return null
            val t = o["access_token"].text()?.takeIf { it.isNotBlank() } ?: return null
            t to (o["expires_in"].text()?.toLongOrNull() ?: 3600L)
        }.getOrNull()

        // Posts of a list (search or newest); without pinned posts and without 18+ posts.
        fun parsePosts(text: String): List<Beitrag> = runCatching {
            val kinder = json.parseToJsonElement(text).obj()?.get("data").obj()?.get("children") as? JsonArray ?: return emptyList()
            kinder.mapNotNull { k ->
                val d = k.obj()?.get("data").obj() ?: return@mapNotNull null
                if (d["over_18"].text() == "true" || d["stickied"].text() == "true") return@mapNotNull null
                val titel = d["title"].text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                Beitrag(
                    id = d["id"].text().orEmpty(),
                    titel = titel,
                    text = d["selftext"].text().orEmpty().take(2_000),
                    sub = d["subreddit"].text().orEmpty(),
                    punkte = d["score"].text()?.toDoubleOrNull()?.toInt() ?: 0,
                    kommentare = d["num_comments"].text()?.toDoubleOrNull()?.toInt() ?: 0,
                    zeit = ((d["created_utc"].text()?.toDoubleOrNull() ?: 0.0) * 1000).toLong(),
                    link = "https://www.reddit.com" + d["permalink"].text().orEmpty(),
                )
            }
        }.getOrDefault(emptyList())
    }

    // Last message (wrong key, limit, Reddit's text); null if the last fetch worked.
    @Volatile var meldung: String? = null
        private set

    @Volatile private var token: Pair<String, Long>? = null
    @Volatile private var tokenFuer: String = ""
    private val sperre = kotlinx.coroutines.sync.Mutex()

    private suspend fun signIn(id: String, secret: String): String? {
        val schluessel = "$id:$secret"
        token?.takeIf { tokenFuer == schluessel && it.second > uhr() + 60_000L }?.let { return it.first }
        if (!placeFor()) return null
        val a = anfrage(TOKEN, loginHeaders(id, secret), loginForm(secret))
        if (a.code == 401 || a.code == 403) { meldung = NewsRepository.SCHLUESSEL; return null }
        if (a.code == 429) { kontingent.markExhausted(Abrufkontingent.REDDIT); meldung = NewsRepository.LIMIT; return null }
        if (a.code == 0) return null
        val t = a.text?.takeIf { a.ok }?.let(::parseToken)
        if (t == null) { meldung = a.text?.let { redditErrorText(it) } ?: "HTTP ${a.code}"; return null }
        token = t.first to uhr() + t.second * 1000L
        tokenFuer = schluessel
        return t.first
    }

    // Wait out the minimum interval, then book a fetch; false if a limit is reached.
    private suspend fun placeFor(): Boolean {
        val w = kontingent.waitTimeFor(Abrufkontingent.REDDIT)
        if (w > 0) kotlinx.coroutines.delay(w)
        if (!kontingent.allowed(Abrufkontingent.REDDIT)) { meldung = NewsRepository.LIMIT; return false }
        kontingent.bookEntry(Abrufkontingent.REDDIT)
        return true
    }

    private fun redditErrorText(text: String): String? = runCatching {
        json.parseToJsonElement(text).obj()?.let { o -> o["message"].text() ?: o["error"].text() }
    }.getOrNull()

    // Fetch a list; empty without key, without quota or on errors (then the reason is in meldung).
    suspend fun listOfItems(url: String, id: String, secret: String): List<Beitrag>? = fetchData(url, id, secret)?.let(::parsePosts)

    // The newest posts of a subreddit, page by page (100 each) back to bis (milliseconds) or up to
    // maxSeiten pages. vollstaendig: the list reaches back to bis or has ended, otherwise older items are missing.
    // null if already the first page is missing.
    class Verlauf(val beitraege: List<Beitrag>, val vollstaendig: Boolean, val aeltesteMs: Long?)

    suspend fun fetchNewPostsUntil(sub: String, bis: Long, id: String, secret: String, maxSeiten: Int = 8): Verlauf? {
        val alle = ArrayList<Beitrag>()
        var nach: String? = null
        var aelteste: Long? = null
        for (n in 1..maxSeiten) {
            val text = fetchData(newPostsUrl(listOf(sub), 100, nach), id, secret)
            val seite = text?.let(::parseProjectionPage)
            if (seite == null) return if (n == 1) null else Verlauf(alle, false, aelteste)
            alle += seite.beitraege
            seite.aeltesteMs?.let { aelteste = minOf(aelteste ?: it, it) }
            if (seite.nach == null || seite.aeltesteMs == null) return Verlauf(alle, true, aelteste)
            if (seite.aeltesteMs <= bis) return Verlauf(alle, true, aelteste)
            nach = seite.nach
        }
        return Verlauf(alle, false, aelteste)
    }

    // Response text of a fetch with access token; null without key, without quota or on errors.
    private suspend fun fetchData(url: String, id: String, secret: String): String? {
        if (id.isBlank()) return null
        sperre.lock()
        try {
            val t = signIn(id, secret) ?: return null
            if (!placeFor()) return null
            val a = anfrage(url, mapOf("Authorization" to "bearer $t"), null)
            return when {
                a.code == 0 -> null
                a.code == 401 -> { token = null; meldung = NewsRepository.SCHLUESSEL; null }
                a.code == 429 -> { kontingent.markExhausted(Abrufkontingent.REDDIT); meldung = NewsRepository.LIMIT; null }
                !a.ok -> { meldung = a.text?.let { redditErrorText(it) } ?: "HTTP ${a.code}"; null }
                else -> { meldung = null; a.text }
            }
        } finally { sperre.unlock() }
    }
}
