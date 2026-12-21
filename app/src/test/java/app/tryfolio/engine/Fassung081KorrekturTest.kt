package app.tryfolio.engine

import app.tryfolio.i18n.Korrektur081Texte
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// corrections from the user test (0.81): valuation from one calculation, portfolio check count, analysts, news,
// heatmap by country, sentiment.
class Fassung081KorrekturTest {

    private fun schnitt(lage: GewinnSchnitt.Lage, stetig: Boolean, kgv: Double = 40.0) =
        GewinnSchnitt.Ergebnis(kgv, 5.0, 5, 2025, 9.0, 80.0, lage, stetig)

    @Test
    fun spitzenKgvNurBeiGewinnspitze() {
        // peak without steady growth: the P/E on the average earnings applies
        assertEquals(40.0, GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UEBER, false), zyklisch = false)!!, 0.0)
        // steady growth keeps its valuation, except in cyclical sectors
        assertNull(GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UEBER, true), zyklisch = false))
        assertEquals(40.0, GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UEBER, true), zyklisch = true)!!, 0.0)
        assertNull(GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.GLEICH, false), zyklisch = true))
        assertNull(GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UNTER, false), zyklisch = true))
        assertNull(GewinnSchnitt.spitzenKgv(null, zyklisch = true))
        assertNull(GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UEBER, false, kgv = 0.0), zyklisch = false))
    }

    @Test
    fun startWachstumLiegtBeimKurs() {
        // with the start value the fair value lies close to the price: growth 8 % at P/E 15 and target 15 and 8 % return
        assertEquals(8, ReverseDcf.startWachstum(15.0, 15.0))
        val g = ReverseDcf.startWachstum(30.0, 20.0)!!
        val fair = ReverseDcf.wertHeute(g.toDouble(), 10, 20.0, 8.0)
        assertTrue(kotlin.math.abs(fair / 30.0 - 1.0) < 0.06)
        // outside the slider (0 to 25)
        assertEquals(25, ReverseDcf.startWachstum(400.0, 15.0))
        assertEquals(0, ReverseDcf.startWachstum(3.0, 30.0))
        assertNull(ReverseDcf.startWachstum(-5.0, 15.0))
    }

    @Test
    fun depotCheckZaehlungStimmtMitDenZeilen() {
        val b = listOf(
            DepotCheck.Befund(DepotCheck.Regel.GROESSTE, DepotCheck.Stufe.GUT),
            DepotCheck.Befund(DepotCheck.Regel.ANZAHL, DepotCheck.Stufe.KRITISCH),
            DepotCheck.Befund(DepotCheck.Regel.BRANCHE, DepotCheck.Stufe.GUT),
            DepotCheck.Befund(DepotCheck.Regel.HEBEL, DepotCheck.Stufe.ACHTUNG),
            DepotCheck.Befund(DepotCheck.Regel.SPARPLAN, DepotCheck.Stufe.HINWEIS),
            DepotCheck.Befund(DepotCheck.Regel.VERLUSTE, DepotCheck.Stufe.HINWEIS),
        )
        val z = DepotCheck.zaehlung(b)
        assertEquals(2, z.gut)
        assertEquals(4, z.bewertet)
        assertEquals(2, z.hinweise)
        assertEquals(b.size, z.bewertet + z.hinweise)
    }

    @Test
    fun analystenWenigeEinschaetzungen() {
        assertEquals(AnalystenAnzeige.Form.OHNE_ZAHL, AnalystenAnzeige.form(0))
        assertEquals(AnalystenAnzeige.Form.WENIGE, AnalystenAnzeige.form(1))
        assertEquals(AnalystenAnzeige.Form.WENIGE, AnalystenAnzeige.form(2))
        assertEquals(AnalystenAnzeige.Form.KLAR, AnalystenAnzeige.form(3))
        assertEquals(1, AnalystenAnzeige.richtung("strong_buy"))
        assertEquals(1, AnalystenAnzeige.richtung("BUY"))
        assertEquals(0, AnalystenAnzeige.richtung("hold"))
        assertEquals(-1, AnalystenAnzeige.richtung("strong_sell"))
        assertNull(AnalystenAnzeige.richtung("none"))
        assertEquals("1 Einschätzung: Kaufen", Korrektur081Texte.text(true, "an.wenige1", "1", Korrektur081Texte.text(true, "an.kaufen")))
        assertEquals("2 estimates: Hold", Korrektur081Texte.text(false, "an.wenige", "2", Korrektur081Texte.text(false, "an.halten")))
    }

    @Test
    fun nachrichtenNurMitBezugZumWert() {
        val begriffe = Wichtig.depotBegriffe(listOf("NVIDIA Corporation"), listOf("NVDA"))
        assertTrue(WertNachrichten.bezogen("NVIDIA beats estimates again", "", begriffe))
        assertTrue(WertNachrichten.bezogen("Chip stocks rally", "Led by NVDA and AMD", begriffe))
        assertFalse(WertNachrichten.bezogen("Where Will SCHD Be in 2036?", "A dividend ETF", begriffe))
        assertFalse(WertNachrichten.bezogen("Is Merck's Stock Still a Good Buy at \$150?", "", begriffe))
        // without terms (index, crypto, ETF) every item counts
        assertTrue(WertNachrichten.bezogen("Irgendeine Meldung", "", emptyList()))
    }

    @Test
    fun heatmapIndizesNachLand() {
        val alle = listOf("DAX", "MDAX", "TECDAX", "SDAX", "SP500", "NDX", "DJIA", "ESTX50", "FTSE100", "SMI")
        assertEquals(listOf("SP500", "NDX", "DJIA"), HeatmapLand.ordnen(alle, "US").take(3))
        assertEquals(listOf("DAX", "MDAX", "TECDAX", "SDAX", "ESTX50"), HeatmapLand.ordnen(alle, "DE").take(5))
        assertEquals("FTSE100", HeatmapLand.ordnen(alle, "GB").first())
        // nothing gets lost, without a home index the order stays
        assertEquals(alle, HeatmapLand.ordnen(alle, "BR"))
        assertEquals(alle.sorted(), HeatmapLand.ordnen(alle, "US").sorted())
        // an index the catalog does not know does not appear
        assertFalse("SP500" in HeatmapLand.ordnen(listOf("DAX", "MDAX"), "US"))
    }

    @Test
    fun vixStufeAuchInAbsoluterHoehe() {
        val s = Stimmungsbarometer.Stufe.values()
        // VIX 23.5 in the upper quarter of the year: fear, not extreme fear
        assertEquals(Stimmungsbarometer.Stufe.ANGST, Stimmungsbarometer.vixStufe(10.0, 23.5))
        // below VIX 20 no fear
        assertEquals(Stimmungsbarometer.Stufe.NEUTRAL, Stimmungsbarometer.vixStufe(10.0, 18.0))
        assertEquals(Stimmungsbarometer.Stufe.NEUTRAL, Stimmungsbarometer.vixStufe(35.0, 19.0))
        // from VIX 30 the rank applies
        assertEquals(Stimmungsbarometer.Stufe.EXTREME_ANGST, Stimmungsbarometer.vixStufe(5.0, 35.0))
        // greed stays as it is
        assertEquals(Stimmungsbarometer.Stufe.EXTREME_GIER, Stimmungsbarometer.vixStufe(95.0, 12.0))
        assertEquals(5, s.size)
        // the barometer itself: a calm year and a rise to 23.5 is fear
        val kurse = (0 until 200).map { it.toLong() to (if (it < 199) 13.0 + (it % 3) * 0.2 else 23.5) }
        val b = Stimmungsbarometer.vixBarometer(kurse)!!
        assertTrue(b.wert < 25)
        assertEquals(Stimmungsbarometer.Stufe.ANGST, b.stufe)
        assertEquals(Stimmungsbarometer.Stufe.ANGST, b.teile.first().stufe)
        assertNotNull(b.verlauf)
    }

    @Test
    fun textSchluesselInBeidenSprachen() {
        assertEquals(Korrektur081Texte.schluessel(true), Korrektur081Texte.schluessel(false))
        for (de in listOf(true, false)) for (k in Korrektur081Texte.schluessel(de)) {
            assertTrue("$k ($de)", Korrektur081Texte.text(de, k, "x", "y").isNotBlank())
            val t = Korrektur081Texte.text(de, k, "x", "y")
            assertFalse("Gedankenstrich in $k", '—' in t || '–' in t)
        }
    }
}
