package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.MarktTexte
import app.tryfolio.ui.PortfolioTool
import app.tryfolio.ui.WERKZEUG_GRUPPEN
import app.tryfolio.ui.toolShapes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Tool „Markt schlagen“ (beat the market): stored numbers with source, calculations, texts in both languages, place in the list.
class Fassung078MarktTest {
    private val m = MarktSchlagen

    @Test
    fun everyFigureHasSourceAndUrl() {
        assertEquals(22, m.ZAHLEN.size)
        assertEquals(m.ZAHLEN.size, m.ZAHLEN.map { it.schluessel }.toSet().size)
        m.ZAHLEN.forEach { z ->
            assertTrue(z.schluessel, z.wert.isFinite() && z.wert > 0)
            assertTrue(z.schluessel, z.quelle in m.QUELLEN)
        }
        m.QUELLEN.forEach { q ->
            assertTrue(q.name, q.herausgeber.isNotBlank() && q.titel.isNotBlank() && q.stand.isNotBlank())
            assertTrue(q.name, q.jahr in 2000..2026)
            assertTrue(q.name, q.url.startsWith("https://") && !q.url.contains(' '))
            assertEquals(q.name, "${q.herausgeber}: ${q.titel} (${q.jahr})", q.name)
            // No source without a number, unless it provides a data set
            assertTrue(q.name, m.ZAHLEN.any { it.quelle == q } || q in m.DATENQUELLEN || q in m.AUSSAGEQUELLEN)
        }
        assertEquals(m.QUELLEN.size, m.QUELLEN.map { it.name }.toSet().size)
        assertEquals(m.QUELLEN.size, m.QUELLEN.map { it.url }.toSet().size)
        assertTrue(Regex("\\d{4}-\\d{2}-\\d{2}").matches(m.STAND))
    }

    @Test
    fun everyBuildingBlockHasSources() {
        assertEquals(8, MarktSchlagen.Baustein.entries.size)
        MarktSchlagen.Baustein.entries.forEach { b ->
            val q = m.sourcesOf(b)
            assertTrue(b.name, q.isNotEmpty() && q.all { it in m.QUELLEN })
        }
        assertEquals(m.QUELLEN.toSet(), MarktSchlagen.Baustein.entries.flatMap { m.sourcesOf(it) }.toSet())
    }

    @Test
    fun storedReferenceValues() {
        assertEquals(7.6, m.FONDS_AKTIV.wert, 0.0)
        assertEquals(9.3, m.FONDS_ETF.wert, 0.0)
        assertEquals(9.3, m.FONDS_PASSIV.wert, 0.0)
        assertEquals(1.39, m.KOSTEN_AKTIV.wert, 0.0)
        assertEquals(0.26, m.KOSTEN_ETF.wert, 0.0)
        assertEquals(4.0, m.WENIGE_USA.wert, 0.0)
        assertEquals(55.2, m.SCHATZ_USA.wert, 0.0)
        assertEquals(57.4, m.SCHATZ_WELT.wert, 0.0)
        assertEquals(17.9, m.HAUSHALTE_MARKT.wert, 0.0)
        assertEquals(16.4, m.HAUSHALTE_SCHNITT.wert, 0.0)
        assertEquals(11.4, m.HAUSHALTE_VIEL.wert, 0.0)
        assertEquals(97.0, m.BRASILIEN_VERLUST.wert, 0.0)
        assertTrue(m.ANLEIHEN_AKTIV.wert > m.ANLEIHEN_PASSIV.wert)
    }

    @Test
    fun intervalDistances() {
        assertEquals(1.7, m.fundGap(), 1e-9)
        assertEquals(6.5, m.householdGap(), 1e-9)
    }

    @Test
    fun costCalculation() {
        val ohne = m.costCurve(0.0)
        assertEquals(m.RECHNUNG_JAHRE + 1, ohne.size)
        assertEquals(m.RECHNUNG_START, ohne.first(), 0.0)
        assertEquals(10_000 * Math.pow(1.06, 30.0), ohne.last(), 1e-6)
        // One year: growth, then costs on the year-end value
        assertEquals(1000 * 1.10 * 0.99, m.costCurve(1.0, start = 1000.0, bruttoProzent = 10.0, jahre = 1).last(), 1e-9)
        assertEquals(listOf(500.0), m.costCurve(1.0, start = 500.0, jahre = 0))
        val etf = m.costCurve(m.KOSTEN_ETF.wert)
        val aktiv = m.costCurve(m.KOSTEN_AKTIV.wert)
        assertEquals(10_000 * Math.pow(1.06 * 0.9974, 30.0), etf.last(), 1e-6)
        assertEquals(10_000 * Math.pow(1.06 * 0.9861, 30.0), aktiv.last(), 1e-6)
        // Every year the gap grows
        for (i in 1 until etf.size) assertTrue(etf[i] - aktiv[i] > etf[i - 1] - aktiv[i - 1])
        assertEquals(etf.last() - aktiv.last(), m.costGap(), 1e-9)
        assertEquals(m.finalValueAfterCosts(m.KOSTEN_ETF.wert), etf.last(), 0.0)
        assertTrue(m.costGap() > 15_000 && m.costGap() < 16_000)
    }

    @Test
    fun gridPoints() {
        assertEquals(4, m.pointsOf(m.WENIGE_USA.wert))
        assertEquals(1, m.pointsOf(m.TAIWAN_GRENZE.wert))
        assertEquals(97, m.pointsOf(m.BRASILIEN_VERLUST.wert))
        assertEquals(0, m.pointsOf(-3.0))
        assertEquals(100, m.pointsOf(140.0))
        assertEquals(57, m.pointsOf(57.4))
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(MarktTexte.keyOf(true), MarktTexte.keyOf(false))
        for (k in MarktTexte.keyOf(true)) for (d in listOf(true, false)) {
            val t = MarktTexte.text(d, k, listOf("1", "2", "3", "4"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{'))
            assertFalse(k, t.contains('–') || t.contains('—') || t.contains('…') || t.contains('?'))
        }
        for (b in MarktSchlagen.Baustein.entries) for (teil in listOf(".titel", ".satz")) {
            assertTrue(b.name + teil, b.name + teil in MarktTexte.keyOf(true))
        }
        assertEquals("1,7 Prozentpunkte", MarktTexte.text(true, "punkte", listOf("1,7")))
        assertEquals("74 to 89%", MarktTexte.text(false, "spanne", listOf("74", "89%")))
        assertEquals("Kosten über 30 Jahre", MarktTexte.text(true, "KOSTEN.titel", listOf("30")))
    }

    @Test
    fun factorToolIsListed() {
        val name = PortfolioTool.MARKT.name
        assertEquals(1, WERKZEUG_GRUPPEN.count { g -> g.second.any { name in it.werkzeuge } })
        assertTrue(toolShapes(name).isNotEmpty())
        assertEquals("Markt schlagen", De.ptTitle(name))
        assertEquals("Beating the market", En.ptTitle(name))
        for (s in listOf(De, En)) {
            assertTrue(s.ptSubtitle(name).isNotBlank())
            assertFalse(s.ptSubtitle(name).contains('?'))
        }
    }
}
