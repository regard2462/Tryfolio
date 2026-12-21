package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Abrufkontingent
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NachrichtenApis
import app.tryfolio.market.Prognose
import app.tryfolio.market.Rss
import app.tryfolio.market.Uebersetzer
import app.tryfolio.ui.PmTexte
import app.tryfolio.ui.pmText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

// Fetch quotas, news with own key (Guardian, Finnhub, Alpha Vantage), DeepL, history of bets,
// dictionary of the prediction markets, language by system. The test data only reproduce the structure of the responses,
// no contents of the providers.
class Fassung28Test {

    // Quota

    @Test
    fun quotaSlidingWindowAndSpacing() {
        var jetzt = 1_000_000_000L
        val k = Abrufkontingent(null) { jetzt }
        // Alpha Vantage: 22 per 24 hours, 4 per minute, 15 seconds apart
        repeat(5) { assertTrue(k.allowed(Abrufkontingent.ALPHAVANTAGE)); k.bookEntry(Abrufkontingent.ALPHAVANTAGE); jetzt += 15_000 }
        jetzt -= 15_000
        assertFalse("Mindestabstand", k.allowed(Abrufkontingent.ALPHAVANTAGE))
        assertEquals(15_000L, k.waitTimeFor(Abrufkontingent.ALPHAVANTAGE))
        repeat(17) { jetzt += 3_600_000L; k.bookEntry(Abrufkontingent.ALPHAVANTAGE) }
        jetzt += 60_000
        assertEquals(22L to 22L, k.stateOf(Abrufkontingent.ALPHAVANTAGE))
        assertFalse("Tageslimit", k.allowed(Abrufkontingent.ALPHAVANTAGE))
        // the first fetches drop out of the window after 24 hours
        jetzt += 7 * 3_600_000L
        assertTrue(k.allowed(Abrufkontingent.ALPHAVANTAGE))
    }

    @Test
    fun quotaCharactersAndFile() {
        var jetzt = 2_000_000_000L
        val datei = File.createTempFile("abrufe", ".json").apply { deleteOnExit() }
        val k = Abrufkontingent(datei) { jetzt }
        assertTrue(k.allowed(Abrufkontingent.DEEPL, 400_000))
        k.bookEntry(Abrufkontingent.DEEPL, 400_000)
        assertFalse(k.allowed(Abrufkontingent.DEEPL, 60_000))
        assertTrue(k.allowed(Abrufkontingent.DEEPL, 50_000))
        // after a restart the same state applies
        val neu = Abrufkontingent(datei) { jetzt }
        assertEquals(400_000L, neu.stateOf(Abrufkontingent.DEEPL).first)
        neu.markExhausted(Abrufkontingent.GUARDIAN)
        assertFalse(neu.allowed(Abrufkontingent.GUARDIAN))
        jetzt += 32 * 86_400_000L
        assertTrue(neu.allowed(Abrufkontingent.DEEPL, 400_000))
    }

    // Readers of the services

    @Test
    fun guardianListArticleAndError() {
        val liste = """{"response":{"status":"ok","results":[
            {"id":"business/2026/oct/14/beispiel","webTitle":"Beispielueberschrift","webUrl":"https://www.theguardian.com/business/2026/oct/14/beispiel",
             "webPublicationDate":"2026-10-14T20:00:00Z","fields":{"trailText":"<p>Anriss</p>","byline":"Autorin A"}}]}}"""
        val e = NachrichtenApis.parseGuardian(liste, "The Guardian", Rss.Kategorie.MAERKTE, "guardian-maerkte")
        assertNull(e.meldung)
        val x = e.eintraege.single()
        assertEquals("Autorin A", x.autor)
        assertEquals("Anriss", x.zusammenfassung)
        assertEquals("theguardian.com", x.herausgeber)
        assertEquals(java.time.Instant.parse("2026-10-14T20:00:00Z").toEpochMilli(), x.zeit)
        assertTrue(NachrichtenApis.isGuardianLink(x.link))
        assertEquals(
            "https://content.guardianapis.com/business/2026/oct/14/beispiel?show-fields=body,byline,headline&api-key=k1",
            NachrichtenApis.guardianArticle(x.link, "k1"),
        )
        val artikel = NachrichtenApis.parseGuardianArticle("""{"response":{"status":"ok","content":{"webTitle":"T","fields":{"headline":"H","byline":"B","body":"<p>Erster &amp; Absatz</p><figure>x</figure><p>Zweiter</p>"}}}}""")!!
        assertEquals(listOf("Erster & Absatz", "Zweiter"), artikel.absaetze)
        assertEquals("B", artikel.autor)
        assertEquals("Invalid key", NachrichtenApis.parseGuardian("""{"message":"Invalid key"}""", "G", Rss.Kategorie.MAERKTE, "g").meldung)
        assertFalse(NachrichtenApis.isGuardianLink("https://www.cnbc.com/x"))
    }

    @Test
    fun finnhubAndAlphaVantage() {
        val f = """[{"category":"top news","datetime":1791990000,"headline":"Kopfzeile","id":1,"image":"","related":"","source":"Reuters",
            "summary":"Kurz","url":"https://finnhub.io/api/news?id=abc"},
            {"category":"top news","datetime":1791990100,"headline":"Zweite","id":2,"source":"CNBC","summary":"","url":"https://www.cnbc.com/2026/10/14/x.html"}]"""
        val e = NachrichtenApis.parseFinnhubIpos(f, "Finnhub", Rss.Kategorie.MAERKTE, "finnhub-maerkte").eintraege
        assertEquals(2, e.size)
        assertEquals("reuters.com", e[0].herausgeber)
        assertEquals(1_791_990_000_000L, e[0].zeit)
        assertEquals("cnbc.com", e[1].herausgeber)
        assertEquals("Invalid API key.", NachrichtenApis.parseFinnhubIpos("""{"error":"Invalid API key."}""", "F", Rss.Kategorie.MAERKTE, "f").meldung)

        val av = """{"items":"1","feed":[{"title":"Titel","url":"https://www.benzinga.com/x","time_published":"20261014T205308",
            "summary":"Zusammenfassung","source":"Benzinga","source_domain":"www.benzinga.com","topics":[]}]}"""
        val a = NachrichtenApis.parseAlphaVantage(av, "Alpha Vantage", Rss.Kategorie.MAERKTE, "alphavantage").eintraege.single()
        assertEquals("benzinga.com", a.herausgeber)
        assertEquals(java.time.Instant.parse("2026-10-14T20:53:08Z").toEpochMilli(), a.zeit)
        val info = NachrichtenApis.parseAlphaVantage("""{"Information":"premium endpoint"}""", "A", Rss.Kategorie.MAERKTE, "a")
        assertTrue(info.eintraege.isEmpty())
        assertEquals("premium endpoint", info.meldung)
        assertTrue(NachrichtenApis.alphaVantageNewsUrl("k").contains("function=NEWS_SENTIMENT"))
    }

    @Test
    fun sourcesWithKey() {
        assertTrue(Rss.keyedSources("", "", "").isEmpty())
        val q = Rss.keyedSources("g", "f", "a")
        assertEquals(2, q.count { it.anbieter == Rss.Anbieter.GUARDIAN })
        assertEquals(4, q.count { it.anbieter == Rss.Anbieter.FINNHUB })
        assertEquals(1, q.count { it.anbieter == Rss.Anbieter.ALPHAVANTAGE })
        // with the intervals the fetches of a whole day fit into the quotas
        val tag = 86_400_000L
        assertTrue(q.filter { it.art == Rss.Art.GUARDIAN }.sumOf { tag / it.abstandMs } <= 450)
        assertTrue(q.filter { it.art == Rss.Art.ALPHAVANTAGE }.sumOf { tag / it.abstandMs } <= 24)
    }

    @Test
    fun cachedGuardianArticlesExpire() {
        val jetzt = 1_800_000_000_000L
        val g = Rss.Eintrag("G", "https://www.theguardian.com/a", jetzt, gemerktAm = jetzt - 25 * 3_600_000L)
        val g2 = Rss.Eintrag("G2", "https://www.theguardian.com/b", jetzt, gemerktAm = jetzt - 3_600_000L)
        val c = Rss.Eintrag("C", "https://www.cnbc.com/c", jetzt, gemerktAm = jetzt - 30 * 86_400_000L)
        assertEquals(listOf("G2", "C"), Rss.validCachedNews(listOf(g, g2, c), jetzt).map { it.titel })
        // Retention time is preserved when saving
        val zurueck = Rss.parseCachedNews(Rss.serializeCachedNews(listOf(g2)))
        assertEquals(g2.gemerktAm, zurueck.single().gemerktAm)
    }

    // DeepL

    @Test
    fun translatorCachesAndCounts() = runBlocking {
        val k = Abrufkontingent(null)
        val gesendet = ArrayList<List<String>>()
        val u = Uebersetzer({ url, kopf, formular ->
            assertEquals("https://api-free.deepl.com/v2/translate", url)
            assertEquals("DeepL-Auth-Key abc:fx", kopf["Authorization"])
            val texte = formular.filter { it.first == "text" }.map { it.second }
            gesendet += texte
            MarketApi.Antwort(200, """{"translations":[""" + texte.joinToString(",") { """{"text":"DE $it"}""" } + "]}")
        }, k, null)
        val erst = u.inGerman(listOf("Who will win?", "Who will win?", "Fed decision"), "abc:fx")
        assertEquals(mapOf("Who will win?" to "DE Who will win?", "Fed decision" to "DE Fed decision"), erst)
        assertEquals(1, gesendet.size)
        assertEquals(("Who will win?".length + "Fed decision".length).toLong(), k.stateOf(Abrufkontingent.DEEPL).first)
        // known texts cost nothing
        assertTrue(u.inGerman(listOf("Fed decision"), "abc:fx").isEmpty())
        assertEquals(1, gesendet.size)
        // Provider limit: quota exhausted
        val voll = Uebersetzer({ _, _, _ -> MarketApi.Antwort(456, "{}") }, k, null)
        assertTrue(voll.inGerman(listOf("neu"), "abc:fx").isEmpty())
        assertFalse(k.allowed(Abrufkontingent.DEEPL, 10))
    }

    @Test
    fun marketDictionary() {
        val vorher = I18n.lang
        try {
            I18n.lang = Lang.DE
            PmTexte.karte.clear()
            assertEquals("Unentschieden", pmText("Tie"))
            assertEquals("Unentschieden (A vs. B)", pmText("Draw (A vs. B)"))
            assertEquals("Ajax vs. PSV - More Markets", pmText("Ajax vs. PSV - More Markets"))
            assertEquals("Presidential Election Winner 2028", pmText("Presidential Election Winner 2028"))
            PmTexte.aktiv = true
            assertEquals("Ajax vs. PSV, weitere Märkte", pmText("Ajax vs. PSV - More Markets"))
            assertEquals("Presidential Election Sieger 2028", pmText("Presidential Election Winner 2028"))
            PmTexte.aktiv = false
            assertEquals("Andere", pmText("Other"))
            PmTexte.karte["Fed decision"] = "Fed-Entscheidung"
            assertEquals("Fed-Entscheidung", pmText("Fed decision"))
            I18n.lang = Lang.EN
            assertEquals("Tie", pmText("Tie"))
            assertEquals("Fed decision", pmText("Fed decision"))
        } finally {
            I18n.lang = vorher
            PmTexte.karte.clear()
        }
        assertEquals("https://assets.kalshi.com/series-images-webp/KXFEDDECISION.webp", Prognose.kalshiImageUrl("KXFEDDECISION"))
    }

    @Test
    fun languageBySystem() {
        val vorher = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals(Lang.DE, Lang.system())
            Locale.setDefault(Locale("de", "AT"))
            assertEquals(Lang.DE, Lang.system())
            Locale.setDefault(Locale.FRANCE)
            assertEquals(Lang.EN, Lang.system())
            assertEquals(Lang.EN, app.tryfolio.data.Settings(languageAuto = true, language = Lang.DE).sprache)
            assertEquals(Lang.DE, app.tryfolio.data.Settings(languageAuto = false, language = Lang.DE).sprache)
        } finally {
            Locale.setDefault(vorher)
        }
    }

    // History of bets

    @Test
    fun betHistoryFromBookingsAndPrices() {
        val t0 = 1_800_000_000_000L
        val tx = listOf(
            Transaction("1", t0, TxType.BET, "Ereignis", amount = -10.0, qty = 20.0, price = 0.5, key = "pm:w1", tag = "BET_BUY"),
            Transaction("2", t0 + 2_000, TxType.BET, "Ereignis", amount = 14.0, qty = 20.0, price = 0.7, key = "pm:w1", tag = "BET_SELL"),
        )
        val kurse = mapOf("w1" to listOf(t0 to 0.5, t0 + 1_000 to 0.6, t0 + 3_000 to 0.9))
        val v = Wetten.historyOf(tx, kurse, emptyMap(), jetzt = t0 + 4_000)
        // Purchase: -10 cash + 20 x 0.5 = 0; at 0.6: +2; after selling for 14: +4 and then fixed
        assertEquals(listOf(t0, t0 + 1_000, t0 + 2_000, t0 + 3_000, t0 + 4_000), v.map { it.first })
        assertEquals(listOf(0.0, 2.0, 4.0, 4.0, 4.0), v.map { Math.round(it.second * 1000) / 1000.0 })
        // open bet: current price at the end
        val offen = Wetten.historyOf(tx.take(1), kurse, mapOf("w1" to 0.8), jetzt = t0 + 4_000)
        assertEquals(6.0, offen.last().second, 1e-9)
        assertEquals(2, Wetten.betBookings(tx).size)
        assertTrue(Wetten.betBookings(tx).first().kauf)
    }
}
