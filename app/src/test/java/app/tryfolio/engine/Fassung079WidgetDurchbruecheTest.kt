package app.tryfolio.engine

import app.tryfolio.data.WidgetKarten
import app.tryfolio.i18n.WichtigTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Widget order, breakthroughs for every row of the trend list and breakthroughs as a subcategory of „Wichtigste“.
class Fassung079WidgetDurchbruecheTest {

    private val jetzt = 1_794_000_000_000L
    private val tag = 86_400_000L

    private fun messageOf(thema: String, titel: String, zeit: Long, link: String = "https://x/$thema/$titel") =
        Durchbrueche.Meldung(thema, titel, link, zeit, "Quelle")

    // 1. Widgets: breakthroughs right after the sentiment

    @Test
    fun breakthroughsAreTopOfWidgetList() {
        val i = WidgetKarten.ANLEGBAR.indexOf(WidgetKarten.DURCHBRUECHE)
        assertTrue("Platz $i", i in 0..2)
        assertEquals(WidgetKarten.STIMMUNG, WidgetKarten.ANLEGBAR.first())
        assertEquals(1, WidgetKarten.ANLEGBAR.count { it == WidgetKarten.DURCHBRUECHE })
        assertEquals(WidgetKarten.ANLEGBAR.size, WidgetKarten.ANLEGBAR.toSet().size)
    }

    // 2. Every row of the trend list has themes with sources

    @Test
    fun everyRowHasTopicWithSearchTermsInBothLanguages() {
        val ids = Durchbrueche.THEMEN.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        TrendListe.EINTRAEGE.forEach { e ->
            assertTrue("${e.id} ohne Thema", e.durchbrueche.isNotEmpty())
            e.durchbrueche.forEach { assertNotNull("${e.id}: $it", Durchbrueche.topicOf(it)) }
        }
        Durchbrueche.THEMEN.forEach { t ->
            assertTrue("${t.id} Name", t.de.isNotBlank() && t.en.isNotBlank())
            assertTrue("${t.id} Stichwoerter", t.stichwoerter.isNotEmpty())
            assertTrue("${t.id} Fonds", t.etfs.isNotEmpty())
            assertTrue("${t.id} Suche en", Durchbrueche.searchTerm(t, false).let { it.contains("breakthrough") && it.endsWith("when:14d") })
            assertTrue("${t.id} Suche de", Durchbrueche.searchTerm(t, true).let { it.contains("Durchbruch") && it.endsWith("when:14d") })
        }
        // Every theme of the list is in exactly one row
        assertEquals(ids.sorted(), TrendListe.EINTRAEGE.flatMap { it.durchbrueche }.sorted())
    }

    @Test
    fun trendBlocksGiveEveryTopicABlock() {
        val leer = Durchbrueche.trendBlocks(null, emptyList(), jetzt)
        assertEquals(Durchbrueche.THEMEN.map { it.id }.toSet(), leer.map { it.thema.id }.toSet())
        assertTrue(leer.all { it.neu.isEmpty() })
        val z = TrendListe.linesFor(emptyMap(), emptyMap(), leer)
        assertEquals(TrendListe.EINTRAEGE.size, z.size)
        assertTrue(z.all { it.bloecke.isNotEmpty() })
        // A theme with a news item is listed only once, with its news item
        val m = listOf(messageOf("solar", "Solar zeigt Rekord", jetzt - 1000))
        val mit = Durchbrueche.trendBlocks(null, m, jetzt)
        assertEquals(1, mit.count { it.thema.id == "solar" })
        assertEquals(1, mit.first { it.thema.id == "solar" }.neu.size)
    }

    @Test
    fun feedItemsFindTheNewTopics() {
        assertEquals("wasserstoff", Durchbrueche.assignSymbols("New fuel cell design sets efficiency record")?.id)
        assertEquals("industrie", Durchbrueche.assignSymbols("Scientists unveil a new 3D printing method for steel parts")?.id)
        assertEquals("krypto", Durchbrueche.assignSymbols("Bitcoin network hash rate reaches record")?.id)
        // Previous assignment stays
        assertEquals("raumfahrt", Durchbrueche.assignSymbols("Starship reaches orbit again")?.id)
        assertNull(Durchbrueche.assignSymbols("Don't miss: Meteor showers light up the night sky"))
    }

    @Test
    fun gamesMayUseTheWordGame() {
        val titel = "World's first fully playable video game runs on a quantum computer"
        // Without an exception „game“ counts as a product announcement
        assertFalse(Durchbrueche.isBreakthrough(titel, "Heise"))
        val r = Durchbrueche.Roh("spiele", titel, "https://x/spiel", jetzt - tag, "Heise")
        assertEquals(1, Durchbrueche.filterItems(listOf(r), jetzt).size)
        // Sports news stay out
        val sport = Durchbrueche.Roh("spiele", "Team sets world record in esports league final", "https://x/sport", jetzt - tag, "Heise")
        assertTrue(Durchbrueche.filterItems(listOf(sport), jetzt).isEmpty())
    }

    @Test
    fun duplicatesCountPerRow() {
        val titel = "Researchers set world record for perovskite solar cell efficiency"
        val a = Durchbrueche.Roh("energie", titel, "https://x/1", jetzt - tag, "Phys.org")
        val b = Durchbrueche.Roh("solar", titel, "https://x/1", jetzt - tag, "Phys.org")
        val c = Durchbrueche.Roh("solar", titel.replace("Researchers", "Scientists"), "https://x/2", jetzt - tag + 1000, "Phys.org")
        val liste = Durchbrueche.filterItems(listOf(a, b, c), jetzt)
        // Energy and solar are two rows, in solar the story stays once
        assertEquals(1, liste.count { it.thema == "energie" })
        assertEquals(1, liste.count { it.thema == "solar" })
    }

    // 5. Breakthroughs in Wichtigste

    @Test
    fun topItemsGroupedByTopicFreshestFirst() {
        val m = listOf(
            messageOf("ki", "KI a", jetzt - 3 * tag),
            messageOf("krebs", "Krebs a", jetzt - 1 * tag),
            messageOf("ki", "KI b", jetzt - 2 * tag),
            messageOf("fusion", "Fusion alt", jetzt - 20 * tag),
        ) + List(7) { messageOf("solar", "Solar $it", jetzt - 5 * tag - it * 1000L) }
        val teil = WichtigThemen.breakthroughsOf(m, jetzt)!!
        assertEquals(listOf("krebs", "ki", "solar"), teil.gruppen.map { it.thema.id })
        assertEquals(3, teil.themen)
        // At most five per theme, older than 14 days are missing
        assertEquals(1 + 2 + Durchbrueche.JE_THEMA, teil.anzahl)
        assertEquals(listOf("KI b", "KI a"), teil.gruppen[1].meldungen.map { it.titel })
        assertTrue(teil.gruppen.none { it.thema.id == "fusion" })
    }

    @Test
    fun topItemsWithoutNewsHaveNoSubcategory() {
        assertNull(WichtigThemen.breakthroughsOf(null, jetzt))
        assertNull(WichtigThemen.breakthroughsOf(emptyList(), jetzt))
        assertNull(WichtigThemen.breakthroughsOf(listOf(messageOf("ki", "alt", jetzt - 30 * tag)), jetzt))
    }

    @Test
    fun tapOpensArticleOrTopic() {
        val m = messageOf("quanten", "Quanten Rekord", jetzt - tag, link = "https://x/quanten-rekord")
        val e = WichtigThemen.toFeedEntry(m)
        assertEquals("https://x/quanten-rekord", e.link)
        assertEquals("https://x/quanten-rekord", e.id)
        assertEquals("Quanten Rekord", e.titel)
        assertEquals(m.zeit, e.zeit)
        assertEquals("maerkte/trends/durchbrueche:quanten", WichtigThemen.topicRoute("quanten"))
        // The theme is in the trend list, the path leads there
        assertNotNull(TrendListe.entryForBreakthrough("quanten"))
    }

    @Test
    fun summaryLine() {
        assertEquals("12 neu in 5 Themen", WichtigTexte.breakthroughsOf(true, 12, 5))
        assertEquals("1 neu in 1 Thema", WichtigTexte.breakthroughsOf(true, 1, 1))
        assertEquals("12 new in 5 topics", WichtigTexte.breakthroughsOf(false, 12, 5))
        assertEquals("3 new in 1 topic", WichtigTexte.breakthroughsOf(false, 3, 1))
        assertEquals("Zum Thema", WichtigTexte.onTopicText(true))
        assertEquals("Open topic", WichtigTexte.onTopicText(false))
    }
}
