package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Bildexporte von Chart, Depot und Heatmap: Dateiname, Kopf und Fuss, Betraege verbergen, Seitenaufbau.
class Fassung081BildExporteTest {

    private fun texte(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>().map { it.text }

    private fun kerzen(n: Int) = List(n) { i ->
        val c = 100.0 + i * 0.5 + (i % 7)
        Candle(1_700_000_000_000L + i * 86_400_000L, c, c + 2, c - 2, c + 1, 1000.0)
    }

    @Test
    fun dateinameMitArtKennungZusatzDatum() {
        assertEquals("tryfolio-chart-AAPL-3-Monate-2026-11-18.png", BildExporte.dateiname(BildExporte.Art.CHART, "AAPL", "3 Monate", "2026-11-18"))
        assertEquals("tryfolio-depot-prozent-2026-11-18.png", BildExporte.dateiname(BildExporte.Art.DEPOT, "", "prozent", "2026-11-18"))
        assertEquals("tryfolio-heatmap-DAX-1T-2026-11-18.png", BildExporte.dateiname(BildExporte.Art.HEATMAP, "DAX", "1T", "2026-11-18"))
    }

    @Test
    fun fussMitUebungsdepotNurBeimDepotUndUrteilNurWennImBild() {
        val chart = BildExporte.fuss(BildExporte.Art.CHART, false, "18.11.2026", true)
        assertEquals(listOf("Tryfolio · Stand 18.11.2026"), chart)
        val depot = BildExporte.fuss(BildExporte.Art.DEPOT, false, "18.11.2026", true)
        assertEquals(listOf("Tryfolio · Stand 18.11.2026", "Übungsdepot"), depot)
        val mit = BildExporte.fuss(BildExporte.Art.CHART, true, "18.11.2026", false)
        assertEquals(listOf("Tryfolio · As of 18.11.2026", "Not investment advice"), mit)
    }

    @Test
    fun kopfUnterzeileOhneLeereTeile() {
        assertEquals("AAPL · 3 Monate", BildExporte.chartUnterzeile("AAPL", "3 Monate"))
        assertEquals("AAPL", BildExporte.chartUnterzeile("AAPL", ""))
    }

    @Test
    fun betraegeVerbergen() {
        assertNull(BildExporte.betrag(1234.5, "EUR", true, true))
        assertEquals("1.234,50 EUR", BildExporte.betrag(1234.5, "EUR", false, true))
        assertEquals("1,234.50 EUR", BildExporte.betrag(1234.5, "EUR", false, false))
        assertEquals(10.0, BildExporte.prozentSeit(100.0, 110.0)!!, 1e-9)
        assertNull(BildExporte.prozentSeit(0.0, 110.0))
    }

    @Test
    fun chartSeiteMitKopfQuelleUndZeichnungen() {
        val k = kerzen(120)
        val z = listOf(
            Zeichnung(ChartZeichnungen.WAAGERECHT, k[10].t, 110.0),
            Zeichnung(ChartZeichnungen.LINIE, k[20].t, 105.0, k[80].t, 140.0),
            Zeichnung(ChartZeichnungen.NOTIZ, k[50].t, 120.0, text = "Ausbruch"),
        )
        val sma = ChartIndikatoren.Linie(k.map { it.close }, 0)
        val d = BildExporte.ChartBild("Sehr langer Firmenname Aktiengesellschaft und Kompanie International", "AAPL", "3 Monate", "18.11.2026", "Yahoo Finance", k, false, listOf(sma), emptyList(), z, listOf("a", "b"))
        val s = BildExporte.chart(d, true)
        val t = texte(s)
        assertTrue(t.contains("AAPL · 3 Monate"))
        assertTrue(t.contains("Quelle: Yahoo Finance"))
        assertTrue(t.contains("Ausbruch"))
        // Name bleibt ganz, nur an Wortgrenzen umgebrochen
        val unter = t.indexOf("AAPL · 3 Monate")
        assertEquals("Sehr langer Firmenname Aktiengesellschaft und Kompanie International", t.take(unter).filter { it != "18.11.2026" }.joinToString(" "))
        assertTrue(s.hoehe > 400f)
    }

    @Test
    fun depotVerborgenZeigtNurProzente() {
        val pos = listOf(DepotZeile0("Alpha AG", 6000.0, 60.0, 1.2), DepotZeile0("Beta Corp", 4000.0, 40.0, -0.5))
        fun bild(v: Boolean) = BildExporte.DepotBild(
            "Depot", "01.11.2026 – 18.11.2026", "18.11.2026", "EUR", 10000.0, 120.0, 1.2, List(30) { 9000.0 + it * 30 }, "01.11.2026", "18.11.2026",
            pos.map { BildExporte.DepotZeile(it.n, it.w, it.a, it.p) }, v,
        )
        val offen = texte(BildExporte.depot(bild(false), true))
        assertTrue(offen.any { it.contains("10.000,00 EUR") })
        assertTrue(offen.contains("Übungsdepot"))
        val zu = texte(BildExporte.depot(bild(true), true))
        assertFalse(zu.any { it.contains("EUR") })
        assertFalse(zu.any { it.contains("10.000") })
        assertTrue(zu.contains("Übungsdepot"))
        assertTrue(zu.any { it.contains("%") })
        assertTrue(zu.contains("Alpha AG"))
    }

    private class DepotZeile0(val n: String, val w: Double, val a: Double, val p: Double)

    @Test
    fun heatmapMitTitelStandUndLegende() {
        val kacheln = List(40) { i -> BildExporte.HeatKachel("S$i", "Firma $i", 100.0 + i, (i - 20) / 5.0, if (i % 2 == 0) "Technologie" else "Energie") }
        val s = BildExporte.heatmap(BildExporte.HeatBild("Heatmap · DAX", "1 Woche", "18.11.2026, 10:00", kacheln, true, 6.0), true)
        val t = texte(s)
        assertTrue(t.contains("Heatmap · DAX"))
        assertTrue(t.contains("18.11.2026, 10:00"))
        assertTrue(t.any { it.contains("steigen") })
        assertTrue(t.contains("0"))
        assertTrue(t.contains("Technologie"))
        assertNotNull(s.befehle.firstOrNull())
    }

    @Test
    fun textenFuerDieNeuenStellenInBeidenSprachen() {
        val de = app.tryfolio.i18n.BildVorschauTexte.schluessel(true)
        val en = app.tryfolio.i18n.BildVorschauTexte.schluessel(false)
        assertEquals(de, en)
        for (k in listOf("chart.knopf", "depot.knopf", "heat.knopf", "verbergen", "fuss.uebung", "fuss.keine")) assertTrue(k, k in de)
    }
}
