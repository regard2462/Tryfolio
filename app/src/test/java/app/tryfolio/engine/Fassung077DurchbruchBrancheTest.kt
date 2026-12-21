package app.tryfolio.engine

import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung077DurchbruchBrancheTest {

    private val jetzt = Rss.timeOf("Sat, 07 Nov 2026 00:00:00 GMT")
    private val symbole = Branchentrends.BRANCHEN.map { it.symbol }.toSet()

    private fun messageOf(thema: String, titel: String, zeit: Long) = Durchbrueche.Meldung(thema, titel, "https://x/$titel", zeit, "Quelle")
    private fun expectedOnes(bis: String, art: String = "") = Durchbrueche.Eintrag(de = "Ereignis $bis", en = "Event $bis", bis = bis, art = art)

    private fun block(id: String, neu: List<Durchbrueche.Meldung> = emptyList(), e: List<Durchbrueche.Eintrag> = emptyList()) =
        Durchbrueche.Block(Durchbrueche.topicOf(id)!!, neu, Durchbrueche.ThemaInhalt(id, e = e), jetzt)

    @Test
    fun assignmentOnlyWithExistingIndustries() {
        val ids = Durchbrueche.THEMEN.map { it.id }.toSet()
        Durchbrueche.THEMEN.forEach { t ->
            assertTrue(t.id in ids)
            Durchbrueche.sectorsOf(t).forEach { assertTrue("${t.id}: $it", it in symbole) }
        }
        // Every sector with topics: ticker is in the funds of the topic
        Branchentrends.BRANCHEN.forEach { b ->
            Durchbrueche.THEMEN.filter { b.symbol in Durchbrueche.sectorsOf(it) }.forEach { assertTrue(b.symbol in it.etfs) }
        }
    }

    @Test
    fun assignmentConcrete() {
        assertEquals(listOf("SMH"), Durchbrueche.sectorsOf(Durchbrueche.topicOf("halbleiter")!!))
        assertEquals(listOf("XBI"), Durchbrueche.sectorsOf(Durchbrueche.topicOf("krebs")!!))
        assertEquals(listOf("ICLN"), Durchbrueche.sectorsOf(Durchbrueche.topicOf("energie")!!))
        assertEquals(emptyList<String>(), Durchbrueche.sectorsOf(Durchbrueche.topicOf("quanten")!!))
        assertEquals(emptyList<String>(), Durchbrueche.sectorsOf(Durchbrueche.topicOf("raumfahrt")!!))
    }

    @Test
    fun newsBeforeExpectedEvent() {
        val neu = listOf(messageOf("halbleiter", "neu", jetzt - 1000), messageOf("halbleiter", "alt", jetzt - 5000))
        val z = Durchbrueche.sectorRows("SMH", listOf(block("halbleiter", neu, listOf(expectedOnes("2027-03")))))
        assertEquals(1, z.size)
        assertEquals("neu", z[0].meldung?.titel)
        assertNull(z[0].erwartet)
        assertEquals(2, z[0].neu)
    }

    @Test
    fun nextExpectedWithoutNews() {
        val e = listOf(expectedOnes("2027-09"), expectedOnes("2027-03"), expectedOnes("2027-06", Durchbrueche.ART_ANGEKUENDIGT))
        val z = Durchbrueche.sectorRows("SMH", listOf(block("halbleiter", e = e)))
        assertEquals(1, z.size)
        assertNull(z[0].meldung)
        // Announced ones first, then by expiry month
        assertEquals("2027-06", z[0].erwartet?.bis)
        assertEquals(0, z[0].neu)
    }

    @Test
    fun expiredDoesNotCount() {
        val z = Durchbrueche.sectorRows("SMH", listOf(block("halbleiter", e = listOf(expectedOnes("2026-01")))))
        assertTrue(z.isEmpty())
    }

    @Test
    fun emptyCases() {
        assertTrue(Durchbrueche.sectorRows("SMH", emptyList()).isEmpty())
        // Sector without an assigned topic
        val b = block("halbleiter", listOf(messageOf("halbleiter", "x", jetzt)))
        assertTrue(Durchbrueche.sectorRows("XLF", listOf(b)).isEmpty())
        assertTrue(Durchbrueche.sectorRows("GDX", listOf(b)).isEmpty())
        // A topic without a sector appears nowhere
        val q = block("quanten", listOf(messageOf("quanten", "q", jetzt)))
        Branchentrends.BRANCHEN.forEach { assertTrue(Durchbrueche.sectorRows(it.symbol, listOf(q)).isEmpty()) }
    }

    @Test
    fun severalTopicsOfIndustryKeepOrder() {
        val a = block("krebs", listOf(messageOf("krebs", "k", jetzt - 10)))
        val b = block("medizin", listOf(messageOf("medizin", "m", jetzt - 5)))
        val z = Durchbrueche.sectorRows("XBI", listOf(b, a))
        assertEquals(listOf("medizin", "krebs"), z.map { it.thema.id })
        assertNotNull(z[0].meldung)
    }
}
