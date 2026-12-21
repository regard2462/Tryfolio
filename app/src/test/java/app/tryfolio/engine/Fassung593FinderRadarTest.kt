package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.Aktienfinder.Daten
import app.tryfolio.engine.Radar.Art
import app.tryfolio.engine.Radar.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.93: radar in the stock finder. Flag „Im Gespraech“ (talked about), filtering the matches and the proof that
// attention does not change the points of the stock finder.
class Fassung593FinderRadarTest {

    private val heute = 20_000L

    private fun matchFor(symbol: String, vararg signale: Signal, bekannt: Boolean = false) =
        Radar.Treffer(symbol, signale.toList(), 50.0, heute, signale.size, bekannt)

    @Test fun talkedAboutWithAttention() {
        assertTrue(Radar.isBeingDiscussed(matchFor("A", Signal("A", Art.ERWAEHNUNGEN, heute, 0.5))))
        assertTrue(Radar.isBeingDiscussed(matchFor("B", Signal("B", Art.WIKIPEDIA, heute, 0.5))))
        // Widely known securities count too, insider notes alone do not
        assertTrue(Radar.isBeingDiscussed(matchFor("C", bekannt = true)))
        assertFalse(Radar.isBeingDiscussed(matchFor("D", Signal("D", Art.INSIDER_KAUF, heute, 0.5))))
        assertFalse(Radar.isBeingDiscussed(matchFor("E", Signal("E", Art.KONGRESS, heute, 0.5))))
    }

    @Test fun filteringWithoutRestrictionKeepsAll() {
        val l = listOf(
            matchFor("A", Signal("A", Art.WIKIPEDIA, heute, 0.5)),
            matchFor("B", Signal("B", Art.ERWAEHNUNGEN, heute, 0.5)),
            matchFor("C", Signal("C", Art.INSIDER_KAUF, heute, 0.5)),
        )
        assertEquals(3, Radar.filterItems(l, null, null).size)
        l.forEachIndexed { i, t -> assertSame(t, Radar.filterItems(l, null, null)[i]) }
    }

    @Test fun filteringByWikipedia() {
        val wiki = matchFor("A", Signal("A", Art.WIKIPEDIA, heute, 0.5))
        val beide = matchFor("AB", Signal("AB", Art.ERWAEHNUNGEN, heute, 0.5), Signal("AB", Art.WIKIPEDIA, heute, 0.5))
        val l = listOf(wiki, beide, matchFor("C", Signal("C", Art.ERWAEHNUNGEN, heute, 0.5)))
        assertEquals(listOf("A", "AB"), Radar.filterItems(l, setOf(Art.WIKIPEDIA), null).map { it.symbol })
    }

    @Test fun filteringBySymbolsKeepsOrder() {
        val a = matchFor("A", Signal("A", Art.ERWAEHNUNGEN, heute, 0.5))
        val b = matchFor("B", Signal("B", Art.ERWAEHNUNGEN, heute, 0.5))
        assertEquals(listOf("A"), Radar.filterItems(listOf(b, a), null, setOf("A")).map { it.symbol })
        assertEquals(listOf("B", "A"), Radar.filterItems(listOf(b, a), null, setOf("A", "B")).map { it.symbol })
        // Types and symbols together
        assertEquals(listOf("B"), Radar.filterItems(listOf(b, a), setOf(Art.ERWAEHNUNGEN), setOf("B")).map { it.symbol })
    }

    // Mentions count only in the sentiment area; all other areas and their metrics stay the same.
    @Test fun mentionsChangeOnlySentiment() {
        fun daten(e: Int?, vorher: Int?) = listOf(
            Daten("S0", "Firma 0", land = "US", branche = "SOFTWARE", kgv = 10.0, kgvErwartet = 10.0, erwaehnungen = e, erwaehnungenVorher = vorher),
            Daten("S1", "Firma 1", land = "US", branche = "SOFTWARE", kgv = 20.0, kgvErwartet = 20.0, erwaehnungen = e, erwaehnungenVorher = vorher?.let { it * 4 }),
        )
        val ohne = Aktienfinder.assess(daten(null, null)).associateBy { it.symbol }
        val mit = Aktienfinder.assess(daten(40, 10)).associateBy { it.symbol }
        listOf("S0", "S1").forEach { s ->
            Bereich.entries.filter { it != Bereich.STIMMUNG }.forEach { b ->
                assertEquals(ohne.getValue(s).bereiche[b], mit.getValue(s).bereiche[b])
            }
            assertEquals(null, ohne.getValue(s).bereiche[Bereich.STIMMUNG])
            assertNotNull(mit.getValue(s).bereiche[Bereich.STIMMUNG])
            assertEquals(ohne.getValue(s).gruende.map { it.kennzahl }.filter { it != Aktienfinder.Kennzahl.ERWAEHNUNGEN },
                mit.getValue(s).gruende.map { it.kennzahl }.filter { it != Aktienfinder.Kennzahl.ERWAEHNUNGEN })
        }
    }
}
