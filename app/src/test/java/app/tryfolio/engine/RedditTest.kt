package app.tryfolio.engine

import app.tryfolio.engine.RedditAuswertung.Beitrag
import app.tryfolio.engine.RedditAuswertung.Kandidat
import app.tryfolio.market.Abrufkontingent
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NewsRepository
import app.tryfolio.market.RedditApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Invented posts.
class RedditTest {

    private val sap = Kandidat("SAP.DE", "SAP")
    private val rheinmetall = Kandidat("RHM.DE", "Rheinmetall")
    private val mercedes = Kandidat("MBG.DE", "Mercedes-Benz Group")
    private val nvidia = Kandidat("NVDA", "NVIDIA Corporation")
    private val allstate = Kandidat("ALL", "Allstate")
    private val block = Kandidat("XYZ", "Block")

    private fun b(id: String, titel: String, text: String = "", stunden: Double = 1.0, punkte: Int = 10) =
        Beitrag(id, titel, text, "wallstreetbetsGER", punkte, 3, JETZT - (stunden * 3_600_000).toLong(), "https://www.reddit.com/r/x/$id")

    @Test
    fun shortNames() {
        assertEquals("Mercedes-Benz", RedditAuswertung.shortSecurityName("Mercedes-Benz Group"))
        assertEquals("Volkswagen", RedditAuswertung.shortSecurityName("Volkswagen Vz."))
        assertEquals("NVIDIA", RedditAuswertung.shortSecurityName("NVIDIA Corporation"))
        assertEquals("Münchener Rück", RedditAuswertung.shortSecurityName("Münchener Rück AG"))
    }

    @Test
    fun detectsStocks() {
        assertTrue(RedditAuswertung.mentions("Rheinmetall geht durch die Decke", rheinmetall))
        assertTrue(RedditAuswertung.mentions("Calls auf \$RHM gekauft", rheinmetall))
        assertTrue(RedditAuswertung.mentions("Was haltet ihr von SAP?", sap))
        assertTrue(RedditAuswertung.mentions("Mercedes-Benz nach den Zahlen", mercedes))
        assertTrue(RedditAuswertung.mentions("NVDA earnings morgen", nvidia))
        assertTrue(RedditAuswertung.mentions("Nvidia ist zu teuer", nvidia))
        // Partial words and ordinary words do not count.
        assertFalse(RedditAuswertung.mentions("Rheinmetallaktie", rheinmetall))
        assertFalse(RedditAuswertung.mentions("Ich habe ALL in gesetzt", allstate))
        assertTrue(RedditAuswertung.mentions("\$ALL nach Zahlen", allstate))
        assertFalse(RedditAuswertung.mentions("Ein Block an Aktien", block))
        assertFalse(RedditAuswertung.mentions("Saphir ist kein Wert", sap))
    }

    @Test
    fun moodOf() {
        assertEquals(1, RedditAuswertung.directionOf(b("1", "Calls auf Rheinmetall, to the moon 🚀")))
        assertEquals(-1, RedditAuswertung.directionOf(b("2", "Puts auf SAP, das crasht")))
        assertEquals(0, RedditAuswertung.directionOf(b("3", "Was haltet ihr von SAP?")))
        val s = RedditAuswertung.moodOf(listOf(b("1", "long rakete"), b("2", "short"), b("3", "Frage"), b("4", "Bulle")))
        assertEquals(2, s.steigend)
        assertEquals(1, s.fallend)
        assertEquals(1, s.offen)
    }

    @Test
    fun countThem() {
        val beitraege = listOf(
            b("1", "Rheinmetall Calls", stunden = 1.0, punkte = 50),
            b("2", "RHM und SAP", stunden = 2.0, punkte = 5),
            b("3", "Rheinmetall Rheinmetall Rheinmetall", stunden = 3.0),
            b("3", "doppelt geliefert: Rheinmetall", stunden = 3.0),
            b("4", "SAP gestern", stunden = 30.0),
            b("5", "SAP vorgestern", stunden = 47.0),
            b("6", "alt", stunden = 60.0),
        )
        val z = RedditAuswertung.countThem(beitraege, listOf(sap, rheinmetall, nvidia), JETZT)
        assertEquals(listOf("RHM.DE", "SAP.DE"), z.map { it.symbol })
        assertEquals(3, z[0].erwaehnungen)
        assertEquals(0, z[0].vorher)
        assertEquals(1, z[1].erwaehnungen)
        assertEquals(2, z[1].vorher)
        // If the posts do not reach back two days, there is no previous value.
        val kurz = RedditAuswertung.countThem(beitraege.take(3), listOf(sap, rheinmetall), JETZT)
        assertNull(kurz.first().vorher)
    }

    @Test
    fun loginAndListing() = runBlocking {
        val anfragen = ArrayList<Triple<String, Map<String, String>, List<Pair<String, String>>?>>()
        val liste = """{"kind":"Listing","data":{"children":[
            {"kind":"t3","data":{"id":"a1","title":"Rheinmetall Calls","selftext":"Text","subreddit":"wallstreetbetsGER","score":42,"num_comments":7,"created_utc":1900000000.0,"permalink":"/r/wallstreetbetsGER/comments/a1/x/","over_18":false,"stickied":false}},
            {"kind":"t3","data":{"id":"a2","title":"Angeheftet","subreddit":"wallstreetbetsGER","score":1,"num_comments":0,"created_utc":1900000000.0,"permalink":"/r/x/","stickied":true}},
            {"kind":"t3","data":{"id":"a3","title":"NSFW","subreddit":"x","score":1,"num_comments":0,"created_utc":1900000000.0,"permalink":"/r/x/","over_18":true}}
        ]}}"""
        val api = RedditApi({ url, kopf, formular ->
            anfragen += Triple(url, kopf, formular)
            if (url == RedditApi.TOKEN) MarketApi.Antwort(200, """{"access_token":"t0k","token_type":"bearer","expires_in":86400}""")
            else MarketApi.Antwort(200, liste)
        }, Abrufkontingent(null, clockText()), { JETZT })
        val url = RedditApi.newPostsUrl(RedditAuswertung.DEUTSCHE_SUBS)
        val l = api.listOfItems(url, "meine-id", "")!!
        assertEquals(1, l.size)
        assertEquals("Rheinmetall Calls", l[0].titel)
        assertEquals(42, l[0].punkte)
        assertEquals(1_900_000_000_000L, l[0].zeit)
        assertEquals("https://www.reddit.com/r/wallstreetbetsGER/comments/a1/x/", l[0].link)
        // Without secret as installed app, without device ID.
        assertEquals("https://oauth.reddit.com/grants/installed_client", anfragen[0].third!!.toMap()["grant_type"])
        assertEquals("DO_NOT_TRACK_THIS_DEVICE", anfragen[0].third!!.toMap()["device_id"])
        assertTrue(anfragen[0].second["Authorization"]!!.startsWith("Basic "))
        assertEquals("bearer t0k", anfragen[1].second["Authorization"])
        // The access key is reused.
        api.listOfItems(url, "meine-id", "")
        assertEquals(1, anfragen.count { it.first == RedditApi.TOKEN })
        assertNull(api.meldung)
    }

    @Test
    fun rejectedKey() = runBlocking {
        val api = RedditApi({ _, _, _ -> MarketApi.Antwort(401, """{"message":"Unauthorized","error":401}""") }, Abrufkontingent(null) { JETZT }, { JETZT })
        assertNull(api.listOfItems(RedditApi.newPostsUrl(listOf("Aktien")), "falsch", "geheim"))
        assertEquals(NewsRepository.SCHLUESSEL, api.meldung)
        assertNull(api.listOfItems(RedditApi.newPostsUrl(listOf("Aktien")), "", ""))
    }

    @Test
    fun questionAndUrls() {
        assertEquals("\"RHM\" OR \"Rheinmetall\"", RedditApi.searchQuery("RHM.DE", "Rheinmetall AG"))
        assertEquals("\"SAP\"", RedditApi.searchQuery("SAP.DE", "SAP"))
        assertEquals("\"BTC\" OR \"Bitcoin\"", RedditApi.searchQuery("BTC-EUR", "Bitcoin"))
        val a = RedditApi.searchUrl(listOf("Aktien", "Finanzen"), "\"SAP\"")
        assertTrue(a.startsWith("https://oauth.reddit.com/r/Aktien+Finanzen/search?q=%22SAP%22&restrict_sr=1&sort=new"))
        assertEquals(listOf("grant_type" to "client_credentials"), RedditApi.loginForm("geheim"))
    }

    // Runs one second further at each look, because of the minimum interval between fetches.
    private fun clockText(): () -> Long { var t = JETZT; return { t += 1_000; t } }

    private companion object {
        const val JETZT = 1_900_100_000_000L
    }
}
