package app.tryfolio.engine

import app.tryfolio.i18n.Korrektur081Texte
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Korrekturen aus dem Nutzertest (0.81): Bewertung aus einer Rechnung, Depot-Check-Zaehlung, Analysten, Nachrichten,
// Heatmap nach Land, Stimmung.
class Fassung081KorrekturTest {

    private fun schnitt(lage: GewinnSchnitt.Lage, stetig: Boolean, kgv: Double = 40.0) =
        GewinnSchnitt.Ergebnis(kgv, 5.0, 5, 2025, 9.0, 80.0, lage, stetig)

    @Test
    fun spitzenKgvNurBeiGewinnspitze() {
        // Spitze ohne stetiges Wachstum: das KGV auf den Schnittgewinn gilt
        assertEquals(40.0, GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UEBER, false), zyklisch = false)!!, 0.0)
        // Stetiges Wachstum behaelt seine Bewertung, ausser in zyklischen Branchen
        assertNull(GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UEBER, true), zyklisch = false))
        assertEquals(40.0, GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UEBER, true), zyklisch = true)!!, 0.0)
        assertNull(GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.GLEICH, false), zyklisch = true))
        assertNull(GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UNTER, false), zyklisch = true))
        assertNull(GewinnSchnitt.spitzenKgv(null, zyklisch = true))
        assertNull(GewinnSchnitt.spitzenKgv(schnitt(GewinnSchnitt.Lage.UEBER, false, kgv = 0.0), zyklisch = false))
    }

    @Test
    fun startWachstumLiegtBeimKurs() {
        // Mit dem Startwert liegt der faire Wert nahe am Kurs: Wachstum 8 % bei KGV 15 und Ziel 15 und 8 % Rendite
        assertEquals(8, ReverseDcf.startWachstum(15.0, 15.0))
        val g = ReverseDcf.startWachstum(30.0, 20.0)!!
        val fair = ReverseDcf.wertHeute(g.toDouble(), 10, 20.0, 8.0)
        assertTrue(kotlin.math.abs(fair / 30.0 - 1.0) < 0.06)
        // Ausserhalb des Reglers (0 bis 25)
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
        // Ohne Begriffe (Index, Krypto, ETF) gilt jede Meldung
        assertTrue(WertNachrichten.bezogen("Irgendeine Meldung", "", emptyList()))
    }

    @Test
    fun heatmapIndizesNachLand() {
        val alle = listOf("DAX", "MDAX", "TECDAX", "SDAX", "SP500", "NDX", "DJIA", "ESTX50", "FTSE100", "SMI")
        assertEquals(listOf("SP500", "NDX", "DJIA"), HeatmapLand.ordnen(alle, "US").take(3))
        assertEquals(listOf("DAX", "MDAX", "TECDAX", "SDAX", "ESTX50"), HeatmapLand.ordnen(alle, "DE").take(5))
        assertEquals("FTSE100", HeatmapLand.ordnen(alle, "GB").first())
        // Nichts geht verloren, ohne Heimatindex bleibt die Reihenfolge
        assertEquals(alle, HeatmapLand.ordnen(alle, "BR"))
        assertEquals(alle.sorted(), HeatmapLand.ordnen(alle, "US").sorted())
        // Ein Index, den der Katalog nicht kennt, taucht nicht auf
        assertFalse("SP500" in HeatmapLand.ordnen(listOf("DAX", "MDAX"), "US"))
    }

    @Test
    fun vixStufeAuchInAbsoluterHoehe() {
        val s = Stimmungsbarometer.Stufe.values()
        // VIX 23,5 im oberen Viertel des Jahres: Angst, nicht extreme Angst
        assertEquals(Stimmungsbarometer.Stufe.ANGST, Stimmungsbarometer.vixStufe(10.0, 23.5))
        // Unter VIX 20 keine Angst
        assertEquals(Stimmungsbarometer.Stufe.NEUTRAL, Stimmungsbarometer.vixStufe(10.0, 18.0))
        assertEquals(Stimmungsbarometer.Stufe.NEUTRAL, Stimmungsbarometer.vixStufe(35.0, 19.0))
        // Ab VIX 30 gilt der Rang
        assertEquals(Stimmungsbarometer.Stufe.EXTREME_ANGST, Stimmungsbarometer.vixStufe(5.0, 35.0))
        // Gier bleibt, wie sie ist
        assertEquals(Stimmungsbarometer.Stufe.EXTREME_GIER, Stimmungsbarometer.vixStufe(95.0, 12.0))
        assertEquals(5, s.size)
        // Das Barometer selbst: ein ruhiges Jahr und ein Anstieg auf 23,5 ist Angst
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
