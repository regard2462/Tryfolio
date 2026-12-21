package app.tryfolio.engine

import app.tryfolio.i18n.Zusatz083Texte
import app.tryfolio.market.FirmaGeschichte
import app.tryfolio.market.FirmaGeschichte.Art
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// index membership: addition and removal from the bundled lists and from Wikidata (P361 with start and end).
class Fassung083ZusatzTest {

    private val liste = """{"stand":"2026-01-01","tage":"seit 1970-01-01","a":[["AAA",9497],["BBB",9497],["CCC",12000],["DDD",12000,13000],["DDD",14000],["META",19000]],"seit":{"AAA":4716,"META":16000}}"""

    @Test
    fun listUsesSinceBeforeStart() {
        val e = IndexZugehoerigkeit.eventFromList(liste, "S&P 500", "AAA", "q")
        assertNotNull(e)
        assertEquals(Art.INDEX_AUFNAHME, e!!.art)
        assertEquals("1982-11-30", e.tag)
        assertEquals("S&P 500", e.a)
    }

    @Test
    fun listWithoutDocumentedDayNoEvent() {
        // BBB has been in since the start of the list, an earlier day is not documented
        assertNull(IndexZugehoerigkeit.eventFromList(liste, "S&P 500", "BBB", "q"))
    }

    @Test
    fun listTakesDayOfTodaysSection() {
        assertEquals(java.time.LocalDate.ofEpochDay(12000).toString(), IndexZugehoerigkeit.eventFromList(liste, "X", "CCC", "q")!!.tag)
        assertEquals(java.time.LocalDate.ofEpochDay(14000).toString(), IndexZugehoerigkeit.eventFromList(liste, "X", "DDD", "q")!!.tag)
    }

    @Test
    fun renamedTickerUsesSince() {
        assertEquals(java.time.LocalDate.ofEpochDay(16000).toString(), IndexZugehoerigkeit.eventFromList(liste, "X", "META", "q")!!.tag)
    }

    @Test
    fun notAMemberOrUnreadable() {
        assertNull(IndexZugehoerigkeit.eventFromList(liste, "X", "ZZZ", "q"))
        assertNull(IndexZugehoerigkeit.eventFromList("kaputt", "X", "AAA", "q"))
        assertNull(IndexZugehoerigkeit.eventFromList(liste, "X", "", "q"))
    }

    @Test
    fun hyphenatedTickerMatches() {
        val l = """{"a":[["BRK.B",14000],["X",9000]],"seit":{"BRK.B":14000}}"""
        assertNotNull(IndexZugehoerigkeit.eventFromList(l, "S&P 500", "BRK-B", "q"))
    }

    private fun claims(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test
    fun wikidataWithStartAndEnd() {
        val c = claims(
            """{"P361":[
              {"mainsnak":{"datavalue":{"value":{"id":"Q155718"}}},"qualifiers":{"P580":[{"datavalue":{"value":{"time":"+1995-09-18T00:00:00Z","precision":11}}}]}},
              {"mainsnak":{"datavalue":{"value":{"id":"Q595622"}}},"qualifiers":{"P580":[{"datavalue":{"value":{"time":"+1994-04-11T00:00:00Z","precision":11}}}],"P582":[{"datavalue":{"value":{"time":"+1995-09-18T00:00:00Z","precision":11}}}]}},
              {"mainsnak":{"datavalue":{"value":{"id":"Q981010"}}}},
              {"mainsnak":{"datavalue":{"value":{"id":"Q3122864"}}},"qualifiers":{"P580":[{"datavalue":{"value":{"time":"+2020-01-01T00:00:00Z","precision":11}}}]}}
            ]}""",
        )
        val e = IndexZugehoerigkeit.eventsFromWikidata(c, "w")
        assertEquals(3, e.size)
        assertTrue(e.any { it.art == Art.INDEX_AUFNAHME && it.a == "DAX" && it.tag == "1995-09-18" })
        assertTrue(e.any { it.art == Art.INDEX_AUFNAHME && it.a == "MDAX" && it.tag == "1994-04-11" })
        assertTrue(e.any { it.art == Art.INDEX_STREICHUNG && it.a == "MDAX" && it.tag == "1995-09-18" })
    }

    @Test
    fun listBeatsWikidataForInclusion() {
        val wd = FirmaGeschichte.Ereignis(Art.INDEX_AUFNAHME, "2000-01-01", a = "S&P 500", link = "https://www.wikidata.org/wiki/Q1")
        val ls = FirmaGeschichte.Ereignis(Art.INDEX_AUFNAHME, "1999-01-01", a = "S&P 500", link = IndexZugehoerigkeit.QUELLE_SP500)
        val weg = FirmaGeschichte.Ereignis(Art.INDEX_STREICHUNG, "2001-01-01", a = "S&P 500", link = "https://www.wikidata.org/wiki/Q1")
        val dax = FirmaGeschichte.Ereignis(Art.INDEX_AUFNAHME, "1995-09-18", a = "DAX", link = "https://www.wikidata.org/wiki/Q1")
        val r = IndexZugehoerigkeit.tidyUp(listOf(wd, ls, weg, dax))
        assertEquals(listOf(ls, weg, dax), r)
    }

    @Test
    fun bilingualTextsWithPlaceholder() {
        for (k in Zusatz083Texte.keyOf(true)) {
            assertTrue(k, Zusatz083Texte.keyOf(false).contains(k))
            assertTrue(k, Zusatz083Texte.text(true, k, "DAX").isNotBlank() && Zusatz083Texte.text(false, k, "DAX").isNotBlank())
        }
        assertEquals("Aufnahme in den DAX", Zusatz083Texte.text(true, "idx.auf", "DAX"))
        assertEquals("Added to the DAX", Zusatz083Texte.text(false, "idx.auf", "DAX"))
    }

    @Test
    fun bundledListsAreReadable() {
        val dir = listOf("src/main/assets/indizes", "app/src/main/assets/indizes", "../app/src/main/assets/indizes").map { java.io.File(it) }.first { it.isDirectory }
        val sp = java.io.File(dir, "sp500_mitglieder.json").readText()
        val e = IndexZugehoerigkeit.eventFromList(sp, "S&P 500", "AAPL", IndexZugehoerigkeit.QUELLE_SP500)
        assertEquals("1982-11-30", e!!.tag)
        val ndx = java.io.File(dir, "ndx100_mitglieder.json").readText()
        assertNotNull(IndexZugehoerigkeit.eventFromList(ndx, "Nasdaq-100", "SHOP", IndexZugehoerigkeit.QUELLE_NASDAQ100))
        // Apple has been in the Nasdaq-100 since the start of the list, without documented day
        assertNull(IndexZugehoerigkeit.eventFromList(ndx, "Nasdaq-100", "AAPL", IndexZugehoerigkeit.QUELLE_NASDAQ100))
    }
}
