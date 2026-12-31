package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Globe layers: ranking, portfolio shares per country, recession signs from FRED CSV, colors of the new layers.
class GlobusEbenenTest {
    @Test
    fun rankingSplitsWithFewValues() {
        val w = (1..8).map { GlobusEbenen.Rang("L$it", it.toDouble()) }
        val (oben, unten) = GlobusEbenen.rankingOf(w, 5)
        assertEquals(listOf("L8", "L7", "L6", "L5", "L4"), oben.map { it.code })
        assertEquals(listOf("L1", "L2", "L3"), unten.map { it.code })
        assertTrue(GlobusEbenen.rankingOf(emptyList()).first.isEmpty())
    }

    @Test
    fun portfolioShares() {
        val land = mapOf("AAPL" to "US", "SAP.DE" to "DE", "MSFT" to "US")
        val a = GlobusEbenen.sharesOf(listOf("AAPL" to 300.0, "MSFT" to 200.0, "SAP.DE" to 100.0, "EUNL.DE" to 300.0, "BTC-USD" to 100.0)) { land[it] }
        assertEquals(0.5, a.nachLand["US"]!!, 1e-9)
        assertEquals(0.1, a.nachLand["DE"]!!, 1e-9)
        assertEquals(0.4, a.unzuordenbar, 1e-9)
        assertEquals("US", a.groesstes!!.key)
        assertTrue(GlobusEbenen.sharesOf(emptyList()) { null }.leer)
    }

    @Test
    fun parsesFredSeries() {
        val csv = "observation_date,T10Y3M\n2026-11-03,0.71\n2026-11-04,0.69\n2026-11-05,0.67\n"
        val w = WeltRezession.lastValueOf(csv)!!
        assertEquals(0.67, w.wert, 1e-9)
        assertEquals(java.time.LocalDate.of(2026, 11, 5).toEpochDay(), w.tag)
        // Point as missing value is dropped
        assertEquals(0.4, WeltRezession.lastValueOf("observation_date,RECPROUSM156N\n2026-08-01,0.20\n2026-09-01,0.40\n2026-10-01,.\n")!!.wert, 1e-9)
        assertNull(WeltRezession.lastValueOf("observation_date,X\n"))
    }

    @Test
    fun mergeAndStoreRecessionData() {
        val alt = WeltRezession.Daten(1L, WeltRezession.Wert(1, 0.5), WeltRezession.Wert(2, 0.0), null)
        val neu = WeltRezession.joinTogether(WeltRezession.Daten(9L, null, WeltRezession.Wert(3, 0.1), WeltRezession.Wert(3, 0.4)), alt)
        assertEquals(0.5, neu.zinskurve!!.wert, 1e-9)
        assertEquals(0.1, neu.sahm!!.wert, 1e-9)
        assertEquals(neu, WeltRezession.parseStoredState(WeltRezession.writeOut(neu)))
        assertTrue(WeltRezession.isOutdated(neu, 9L + WeltRezession.GUELTIG_MS))
        assertFalse(WeltRezession.isOutdated(neu, 10L))
    }

    @Test
    fun colorsOfTheNewLayers() {
        val up = 0xFF00FF00.toInt()
        val down = 0xFFFF0000.toInt()
        val n = 0xFFFFAA00.toInt()
        // Unemployment and debt: low is good
        assertEquals(up, GlobusFarbe.colorFor(GlobusModus.ARBEITSLOS, 0.0, up, down, n))
        assertEquals(down, GlobusFarbe.colorFor(GlobusModus.ARBEITSLOS, 20.0, up, down, n))
        assertEquals(up, GlobusFarbe.colorFor(GlobusModus.SCHULDEN, 0.0, up, down, n))
        assertEquals(down, GlobusFarbe.colorFor(GlobusModus.SCHULDEN, 120.0, up, down, n))
        assertEquals(up, GlobusFarbe.colorFor(GlobusModus.LEISTUNG, 8.0, up, down, n))
        assertEquals(down, GlobusFarbe.colorFor(GlobusModus.LEISTUNG, -8.0, up, down, n))
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusFarbe.colorFor(GlobusModus.SCHULDEN, null, up, down, n))
        assertEquals(up, GlobusFarbe.phase(Fruehindikator.Phase.AUFSCHWUNG, up, down, n))
        assertEquals(n, GlobusFarbe.phase(Fruehindikator.Phase.ABSCHWAECHUNG, up, down, n))
        assertEquals(down, GlobusFarbe.phase(Fruehindikator.Phase.ABSCHWUNG, up, down, n))
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusFarbe.phase(null, up, down, n))
        assertEquals(up, GlobusFarbe.tradeOf(true, up))
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusFarbe.tradeOf(null, up))
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusFarbe.shareOf(0.0, n))
        assertEquals(n, GlobusFarbe.shareOf(0.5, n))
        // Overall picture: points from 0 to 100, gray at 50, red at the bottom, green at the top
        assertEquals(up, GlobusFarbe.colorFor(GlobusModus.GESAMT, 100.0, up, down, n))
        assertEquals(down, GlobusFarbe.colorFor(GlobusModus.GESAMT, 0.0, up, down, n))
        assertEquals(0f, GlobusFarbe.strengthOf(GlobusModus.GESAMT, 50.0), 1e-6f)
        assertEquals(0.5f, GlobusFarbe.strengthOf(GlobusModus.GESAMT, 75.0), 1e-6f)
        assertEquals(-0.5f, GlobusFarbe.strengthOf(GlobusModus.GESAMT, 25.0), 1e-6f)
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusFarbe.colorFor(GlobusModus.GESAMT, null, up, down, n))
        // Since 0.70 the overall picture comes first; the following layers keep their order (stored selection, widget)
        assertEquals(0, GlobusModus.GESAMT.ordinal)
        assertEquals(1, GlobusModus.BOERSE.ordinal)
        assertEquals(4, GlobusModus.INFLATION.ordinal)
    }

    // If several areas share a code, the main area stands for it; secondary areas tap the main country
    @Test
    fun duplicateCodesYieldMainTerritory() {
        val f = listOf("src/main/assets/globus/laender.json", "../app/src/main/assets/globus/laender.json").map { File(it) }.first { it.exists() }
        val k = GlobusLesen.readFrom(f.readText())!!
        assertEquals("Brasilien", k.landByA3("BRA")!!.de)
        assertEquals("Brasilien", k.landByA2("BR")!!.de)
        assertEquals("Australien", k.landByA3("AUS")!!.de)
        assertEquals("Australien", k.landByA2("AU")!!.de)
        assertEquals("Frankreich", k.landByA3("FRA")!!.de)
        assertEquals("Frankreich", k.landByA2("FR")!!.de)
        // Every area with a shared code stands for the main area, the other areas remain separate entries
        for (a3 in listOf("BRA", "AUS", "FRA")) {
            val haupt = k.landByA3(a3)!!
            val gebiete = k.laender.filter { it.a3 == a3 }
            assertTrue(gebiete.size > 1)
            for (g in gebiete) assertTrue(g.de, k.mainTerritory(g) === haupt)
        }
        // Unique codes stay untouched, also areas without a2
        for (l in k.laender.filter { g -> k.laender.count { it.a3 == g.a3 } == 1 }) assertTrue(l.de, k.landByA3(l.a3) === l && k.mainTerritory(l) === l)
        // Tapping Brazil
        assertEquals("BRA", k.landAt(-52.0, -10.0)?.a3)
    }
}
