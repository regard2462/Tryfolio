package app.tryfolio.engine

import app.tryfolio.engine.WichtigThemen.Kat
import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Topics in tab „Wichtigste“ (most important): assignment to categories, alternation of categories, bundling. All titles are invented.
class WichtigThemenTest {

    private val t = 1_790_000_000_000L
    private fun e(titel: String, her: String = "cnbc.com", zeit: Long = t, link: String = titel, kategorien: Set<Rss.Kategorie> = emptySet()) =
        Rss.Eintrag(titel, link, zeit, herausgeber = her, quelle = her, kategorien = kategorien)

    private fun categoryOf(titel: String, kategorien: Set<Rss.Kategorie> = emptySet()): Kat {
        val x = e(titel, kategorien = kategorien)
        return WichtigThemen.categoryOfNews(x, Wichtig.assess(x).gruende)
    }

    @Test
    fun categoriesByKeywords() {
        assertEquals(Kat.ZENTRALBANKEN, categoryOf("Fed cuts rates by half a point in emergency move"))
        assertEquals(Kat.ZENTRALBANKEN, categoryOf("EZB senkt den Leitzins auf 1,5 Prozent"))
        assertEquals(Kat.KONJUNKTUR, categoryOf("Consumer prices rose 4.1% annually in June"))
        assertEquals(Kat.POLITIK, categoryOf("US imposes new tariffs on chip imports"))
        assertEquals(Kat.POLITIK, categoryOf("Oil prices surge 9% after attack on tanker near Hormuz"))
        assertEquals(Kat.POLITIK, categoryOf("Trump says we don't need a deal with Iran"))
        assertEquals(Kat.KRYPTO, categoryOf("Bitcoin plunges 12% in sell-off, liquidations top \$1 billion"))
        assertEquals(Kat.UNTERNEHMEN, categoryOf("Samsung meldet Rekordgewinn im dritten Quartal"))
        assertEquals(Kat.ROHSTOFFE, categoryOf("Gold hits a record as the Fed signals patience"))
        assertEquals(Kat.MAERKTE, categoryOf("Dax steigt erstmals über 27 000 Punkte"))
        // Without keyword the feed applies, otherwise markets (Märkte)
        assertEquals(Kat.KRYPTO, categoryOf("Wallet makers face an uphill path", setOf(Rss.Kategorie.KRYPTO)))
        assertEquals(Kat.MAERKTE, categoryOf("Quiet session for regional lenders"))
    }

    private fun topicOf(id: String, kat: Kat, punkte: Int, zeit: Long = t) = WichtigThemen.Thema(e(id, link = id, zeit = zeit), emptyList(), kat, punkte)

    @Test
    fun categoriesAlternateByImportance() {
        val themen = listOf(
            topicOf("m1", Kat.MAERKTE, 8), topicOf("m2", Kat.MAERKTE, 7, t + 1), topicOf("m3", Kat.MAERKTE, 7),
            topicOf("p1", Kat.POLITIK, 9), topicOf("p2", Kat.POLITIK, 6),
            topicOf("k1", Kat.KRYPTO, 5),
        )
        val reihe = WichtigThemen.interleaveTopics(themen).map { it.kopf.id }
        // Round 1: per category the most important, by points; round 2: the second most important; round 3: the rest
        assertEquals(listOf("p1", "m1", "k1", "m2", "p2", "m3"), reihe)
    }

    @Test
    fun storyBecomesOneTopicWithMore() {
        val tanker = listOf("reuters.com", "bloomberg.com", "cnn.com").mapIndexed { i, h ->
            e("Oil prices surge 9% after attack on tanker near Hormuz", h, zeit = t + i * 600_000L, link = "tanker$i")
        }
        val einzeln = listOf(
            e("Fed cuts rates by half a point in emergency move", link = "fed"),
            e("Bitcoin plunges 12% in sell-off, liquidations top \$1 billion", link = "btc"),
            e("Samsung meldet Rekordgewinn im dritten Quartal", "tagesschau.de", link = "samsung"),
        )
        val ruhig = (1..30).map { e("Quiet trading in regional markets number $it", "reuters.com", link = "r$it") }
        val themen = WichtigThemen.topicsOf(tanker + einzeln + ruhig)
        assertEquals(4, themen.size)
        val politik = themen.single { it.kat == Kat.POLITIK }
        assertTrue(politik.kopf.id.startsWith("tanker"))
        assertEquals(2, politik.weitere.size)
        // Every category occurs once, the round is ordered by points
        assertEquals(setOf(Kat.POLITIK, Kat.ZENTRALBANKEN, Kat.KRYPTO, Kat.UNTERNEHMEN), themen.map { it.kat }.toSet())
        assertEquals(themen.map { it.punkte }, themen.map { it.punkte }.sortedDescending())
        // The same selection as the marking of the news page
        assertEquals(Wichtig.selectImportantNews(tanker + einzeln + ruhig), themen.map { it.kopf.id }.toSet())
    }
}
