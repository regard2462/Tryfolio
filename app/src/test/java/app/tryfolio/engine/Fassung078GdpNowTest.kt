package app.tryfolio.engine

import app.tryfolio.i18n.GdpNowTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// GDPNow in the outlook (0.78): reading states of the series on several days. The files under resources/konjunktur have
// the structure of the source's CSV, the numbers are invented.
class Fassung078GdpNowTest {

    private fun fileOf(name: String): String = javaClass.classLoader!!.getResourceAsStream("konjunktur/$name.txt")!!.readBytes().toString(Charsets.UTF_8)

    private fun dayOf(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t).toEpochDay()

    @Test
    fun currentQuarterWithHistory() {
        val s = GdpNow.readFrom(listOf(fileOf("gdpnow-fern"), fileOf("gdpnow-nah")))!!
        assertEquals(dayOf(2030, 10, 1), s.quartal)
        assertEquals(4, s.nummer)
        assertEquals(2030, s.jahr)
        assertEquals(-0.3, s.wert, 1e-9)
        // The value applies since the first day of the last equal states
        assertEquals(dayOf(2030, 11, 9), s.stand)
        // Days without an estimate for the quarter are missing from the history
        assertEquals(listOf(dayOf(2030, 10, 29), dayOf(2030, 11, 5), dayOf(2030, 11, 8), dayOf(2030, 11, 9)), s.verlauf.take(4).map { it.first })
        assertEquals(7, s.verlauf.size)
        assertEquals(0.8, s.verlauf.first().second, 1e-9)
        // Previous quarter: newest state
        assertEquals(2.2, s.vorquartal!!, 1e-9)
    }

    @Test
    fun oneFileSuffices() {
        val s = GdpNow.readFrom(listOf(fileOf("gdpnow-fern")))!!
        assertEquals(0.4, s.wert, 1e-9)
        assertEquals(dayOf(2030, 11, 5), s.stand)
        assertEquals(2, s.verlauf.size)
    }

    @Test
    fun unreadableYieldsNothing() {
        assertNull(GdpNow.readFrom(emptyList()))
        assertNull(GdpNow.readFrom(listOf("<html>Fehler</html>")))
        assertNull(GdpNow.readFrom(listOf("observation_date,GDPNOW\n2030-10-01,0.4")))
        assertNull(GdpNow.readFrom(listOf("observation_date,GDPNOW_20301105\n2030-10-01,.")))
    }

    @Test
    fun urlAndDays() {
        val heute = LocalDate.of(2030, 11, 12)
        val nah = GdpNow.nearTermDays(heute)
        val fern = GdpNow.farTermDays(heute)
        assertEquals(GdpNow.SPALTEN, nah.size)
        assertEquals(heute, nah.last())
        assertEquals(heute.minusDays(11), nah.first())
        assertEquals(heute.minusWeeks(2), fern.last())
        assertTrue(fern.first() < nah.first())
        val a = GdpNow.addressFrom(listOf(LocalDate.of(2030, 11, 5), heute))
        assertEquals("https://alfred.stlouisfed.org/graph/alfredgraph.csv?id=GDPNOW,GDPNOW&vintage_date=2030-11-05,2030-11-12", a)
    }

    @Test
    fun levelsOf() {
        assertEquals(0, GdpNow.levelOf(-0.1))
        assertEquals(1, GdpNow.levelOf(0.0))
        assertEquals(1, GdpNow.levelOf(0.9))
        assertEquals(2, GdpNow.levelOf(1.0))
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(GdpNowTexte.keyOf(true), GdpNowTexte.keyOf(false))
        for (k in GdpNowTexte.keyOf(true)) for (d in listOf(true, false)) {
            val t = GdpNowTexte.text(d, k, listOf("1", "2"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains("{"))
            assertFalse(k, t.contains("—") || t.contains("–"))
        }
    }
}
