package app.tryfolio.market

import app.tryfolio.engine.RedditAuswertung
import app.tryfolio.engine.RedditAuswertung.Beitrag
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Arctic Shift (arctic-shift.photon-reddit.com): freely accessible archive of Reddit posts, without a key and
// without an account. The app uses it for the line „Reddit-Beitraege“ of the trends if nobody has entered their own Reddit
// access. The API description (github.com/ArthurHeitmann/arctic_shift, api/README.md) names no
// terms of use, only: free service, without warranty, 429 with X-RateLimit-Reset on many fetches. The app
// fetches once per security and subreddit (search in title and text, one month, at most 100 hits), takes a
// fetch quota of its own, pauses after 429 and shows a link to Reddit for every post.
class ArcticShiftApi(
    private val anfrage: suspend (url: String, kopf: Map<String, String>) -> MarketApi.Antwort,
    private val kontingent: Abrufkontingent,
) {
    constructor(api: MarketApi, kontingent: Abrufkontingent) : this({ url, kopf -> api.buildRequest(url, kopf) }, kontingent)

    companion object {
        const val BASIS = "https://arctic-shift.photon-reddit.com"
        // A search returns no more hits than this; if it reaches the number, older ones are missing.
        const val LIMIT = 100

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

        // Search term: the short name of the company („Novo Nordisk“), otherwise the ticker without the exchange suffix.
        fun searchQuery(symbol: String, name: String): String {
            val kurz = RedditAuswertung.shortSecurityName(name)
            return kurz.takeIf { it.length >= 2 } ?: symbol.substringBefore('.').substringBefore('-')
        }

        // Search in a subreddit, newest first, last 30 days.
        fun searchUrl(sub: String, frage: String): String =
            "$BASIS/api/posts/search?subreddit=${enc(sub)}&query=${enc(frage)}&after=30d&limit=$LIMIT&sort=desc"

        // Latest posts of a subreddit; vor: only posts up to one second after this time (milliseconds), so two
        // pages overlap slightly, the identifier removes duplicates.
        fun newPostsUrl(sub: String, vor: Long? = null): String =
            "$BASIS/api/posts/search?subreddit=${enc(sub)}&limit=$LIMIT&sort=desc" +
                (vor?.let { "&before=" + app.tryfolio.engine.KiForen.iso(it + 1_000L) } ?: "")

        // Oldest timestamp of an answer (milliseconds), also of discarded entries; null without entries.
        fun oldestPostMillis(text: String): Long? = runCatching {
            ((json.parseToJsonElement(text) as? JsonObject)?.get("data") as? JsonArray)?.mapNotNull { e ->
                (e as? JsonObject)?.get("created_utc").text()?.toDoubleOrNull()?.let { (it * 1000).toLong() }
            }?.minOrNull()
        }.getOrNull()

        // Number of entries of an answer before filtering out.
        fun rawPostCount(text: String): Int = runCatching { ((json.parseToJsonElement(text) as? JsonObject)?.get("data") as? JsonArray)?.size ?: 0 }.getOrDefault(0)

        // Posts of an answer („data“ as a list); without pinned posts and without posts rated 18+. The API
        // names no permalink, the link leads to the post via the identifier.
        fun parsePosts(text: String): List<Beitrag>? = runCatching {
            val daten = (json.parseToJsonElement(text) as? JsonObject)?.get("data") as? JsonArray ?: return null
            daten.mapNotNull { e ->
                val d = e as? JsonObject ?: return@mapNotNull null
                if (d["over_18"].text() == "true" || d["stickied"].text() == "true") return@mapNotNull null
                val id = d["id"].text()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val titel = d["title"].text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val zeit = d["created_utc"].text()?.let { z -> z.toDoubleOrNull()?.let { (it * 1000).toLong() } ?: runCatching { java.time.Instant.parse(z).toEpochMilli() }.getOrNull() } ?: 0L
                val permalink = d["permalink"].text()?.takeIf { it.startsWith("/") }
                Beitrag(
                    id = id,
                    titel = titel,
                    text = d["selftext"].text().orEmpty().take(2_000),
                    sub = d["subreddit"].text().orEmpty(),
                    punkte = d["score"].text()?.toDoubleOrNull()?.toInt() ?: 0,
                    kommentare = d["num_comments"].text()?.toDoubleOrNull()?.toInt() ?: 0,
                    zeit = zeit,
                    link = "https://www.reddit.com" + (permalink ?: "/comments/$id"),
                )
            }
        }.getOrNull()
    }

    // Latest posts of a subreddit, page by page (100 each) back to bis (milliseconds) or up to maxSeiten pages.
    // gekappt: the list does not reach back to bis and is not at its end, older ones are missing.
    class Neueste(val beitraege: List<Beitrag>, val gekappt: Boolean)

    suspend fun latestNews(sub: String, bis: Long, jetzt: Long = System.currentTimeMillis(), maxSeiten: Int = 5): Neueste? {
        if (jetzt < pauseBis) return null
        val alle = ArrayList<Beitrag>()
        var vor: Long? = null
        for (n in 1..maxSeiten) {
            val w = kontingent.waitTimeFor(Abrufkontingent.ARCTIC)
            if (w > 0) kotlinx.coroutines.delay(w)
            // Wait out the quota (20 per minute) for many pages instead of skipping forums; stop after about 90 seconds
            var gewartet = 0
            while (!kontingent.allowed(Abrufkontingent.ARCTIC) && gewartet < 30) { kotlinx.coroutines.delay(3_000L); gewartet++ }
            if (!kontingent.allowed(Abrufkontingent.ARCTIC)) return if (n == 1) null else Neueste(alle, true)
            kontingent.bookEntry(Abrufkontingent.ARCTIC)
            val a = anfrage(newPostsUrl(sub, vor), emptyMap())
            // 403, 429 or a check page: the source is given up for this run, no second attempt
            val seite = a.text?.trimStart().orEmpty()
            if (a.code == 403 || a.code == 429 || (a.ok && seite.startsWith("<"))) {
                val sekunden = a.kopf["retry-after"]?.toLongOrNull() ?: 600L
                pauseBis = System.currentTimeMillis() + sekunden.coerceIn(10L, 600L) * 1000L
                return if (n == 1) null else Neueste(alle, true)
            }
            val text = a.text?.takeIf { a.ok }
            val liste = text?.let(::parsePosts)
            if (text == null || liste == null) return if (n == 1) null else Neueste(alle, true)
            alle += liste
            val roh = rawPostCount(text)
            val aelteste = oldestPostMillis(text)
            if (roh < LIMIT || aelteste == null || aelteste <= bis) return Neueste(alle, false)
            // No new page: the server ignored before
            if (vor != null && aelteste >= vor - 1_000L) return Neueste(alle, true)
            vor = aelteste
        }
        return Neueste(alle, true)
    }

    // Posts from the subreddits reached; gekappt: at least one search hit the upper limit.
    class Ergebnis(val beitraege: List<Beitrag>, val erreicht: Int, val gekappt: Boolean)

    // After a 429 the app pauses until this time.
    @Volatile private var pauseBis = 0L

    // Queries each subreddit once; null if none has answered or the pause is running.
    suspend fun suche(subs: List<String>, frage: String, jetzt: Long = System.currentTimeMillis()): Ergebnis? {
        if (jetzt < pauseBis) return null
        val alle = ArrayList<Beitrag>()
        var erreicht = 0
        var gekappt = false
        for (sub in subs) {
            val w = kontingent.waitTimeFor(Abrufkontingent.ARCTIC)
            if (w > 0) kotlinx.coroutines.delay(w)
            if (!kontingent.allowed(Abrufkontingent.ARCTIC)) break
            kontingent.bookEntry(Abrufkontingent.ARCTIC)
            val a = anfrage(searchUrl(sub, frage), emptyMap())
            if (a.code == 429) {
                val sekunden = a.kopf["retry-after"]?.toLongOrNull() ?: 60L
                pauseBis = System.currentTimeMillis() + sekunden.coerceIn(10L, 600L) * 1000L
                break
            }
            // A search that breaks off in a very active subreddit does not count as reached
            val liste = a.text?.takeIf { a.ok }?.let(::parsePosts) ?: continue
            erreicht++
            if ((a.text?.let(::rawPostCount) ?: 0) >= LIMIT) gekappt = true
            alle += liste
        }
        return if (erreicht == 0) null else Ergebnis(alle, erreicht, gekappt)
    }
}
