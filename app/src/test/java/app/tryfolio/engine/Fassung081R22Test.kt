package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 22: Bilanzzahlen in Millionen statt Einheiten (SAP 4050, 4051), Altman-Z-Sperre, Piotroski-Zaehler und Urteil bei Kurs 32 % ueber dem Median (4054).
class Fassung081R22Test {

    // SAP-artig: Umsatz, Gewinn, EBIT, Betriebskapital und Ruecklagen in Einheiten, Bilanzsumme und Verbindlichkeiten in Millionen Euro
    private fun sapJahr(ende: String, ta: Double, tl: Double) = Qualitaet.Jahr(
        ende = ende, waehrung = "EUR", umsatz = 34.2e9, nettogewinn = 3.2e9, ebit = 8.1e9, bruttogewinn = 26e9,
        bilanzsumme = ta, verbindlichkeiten = tl, umlaufvermoegen = 20e9, kurzfristSchulden = 15e9, betriebskapital = 5e9,
        gewinnruecklagen = 18e9, langfristSchulden = 6.4e9, cashflow = 7.5e9,
    )

    @Test fun bilanzsummeInMillionenWirdAufEinheitenGebracht() {
        val roh = listOf(sapJahr("2023-12-31", 74_900.0, 32_100.0), sapJahr("2024-12-31", 81_300.0, 35_000.0))
        val neu = Qualitaet.einheitBereinigt(roh)
        assertEquals(81.3e9, neu.last().bilanzsumme!!, 1.0)
        assertEquals(35e9, neu.last().verbindlichkeiten!!, 1.0)
        // Posten in Einheiten bleiben stehen
        assertEquals(20e9, neu.last().umlaufvermoegen!!, 1.0)
        assertEquals(18e9, neu.last().gewinnruecklagen!!, 1.0)
        // zweimal bereinigen aendert nichts
        assertEquals(81.3e9, Qualitaet.einheitBereinigt(neu).last().bilanzsumme!!, 1.0)
    }

    @Test fun altmanDerMillionenJahreIstEinstellig() {
        val j = sapJahr("2024-12-31", 81_300.0, 35_000.0)
        val z = Qualitaet.altman(j, 250e9, Qualitaet.Fassung.HERSTELLER)
        assertNotNull(z)
        assertTrue(z!!.z in -20.0..50.0)
        val a = Qualitaet.altman(j, null, Qualitaet.Fassung.ANDERE)
        assertTrue(a!!.z in -20.0..50.0)
    }

    @Test fun fehltJederFaktorEntfaelltDieZeile() {
        // Bilanzsumme 3 bei Umsatz 34 Mrd.: weder 1.000 noch 1.000.000 stellt den Abgleich her
        assertNull(Runde20.bilanzFaktor(3.0, 34.2e9, null))
        assertEquals(1_000_000.0, Runde20.bilanzFaktor(81_300.0, 34.2e9, 250e9)!!, 0.0)
        assertEquals(1_000.0, Runde20.bilanzFaktor(8_130_000.0, 34.2e9, null)!!, 0.0)
        assertEquals(1.0, Runde20.bilanzFaktor(81.3e9, 34.2e9, 250e9)!!, 0.0)
        val j = Qualitaet.einheitBereinigt(listOf(sapJahr("2024-12-31", 3.0, 1.0))).single()
        assertNull(j.bilanzsumme)
        assertNull(j.verbindlichkeiten)
    }

    @Test fun altmanAusserhalbDerGrenzenWirdNichtGezeigt() {
        assertTrue(Runde20.altmanBrauchbar(2.4))
        assertTrue(!Runde20.altmanBrauchbar(918_486.47))
        assertTrue(!Runde20.altmanBrauchbar(-20.5))
        assertTrue(!Runde20.altmanBrauchbar(Double.NaN))
    }

    @Test fun profilBilanzInMillionen() {
        val p = MarketApi.Profile(
            financialCurrency = "EUR", revenue = 34.2e9, totalAssets = 81_300.0, totalLiabilities = 35_000.0, equity = 46_000.0,
            totalCash = 9_000.0,
        )
        val b = ProfilPlausibel.bereinigt(p, handelsWaehrung = "EUR")
        assertEquals(81.3e9, b.totalAssets, 1.0)
        assertEquals(35e9, b.totalLiabilities, 1.0)
        assertEquals(46e9, b.equity, 1.0)
    }

    @Test fun piotroskiMitFehlendemPunktZaehltNur8() {
        val j1 = sapJahr("2023-12-31", 74.9e9, 32.1e9).copy(aktien = null, aktienAusgegeben = null)
        val j2 = sapJahr("2024-12-31", 81.3e9, 35e9).copy(aktien = null, aktienAusgegeben = null)
        val p = Qualitaet.piotroski(listOf(j1, j2))!!
        assertEquals(9, p.pruefungen.size)
        assertEquals(8, p.geprueft)
        val de = app.tryfolio.i18n.Verstaendnis081Texte.text(true, "v.pio.fehlt", "8", "1")
        val en = app.tryfolio.i18n.Verstaendnis081Texte.text(false, "v.pio.fehlt", "8", "1")
        assertTrue(de.contains("8") && en.contains("8"))
    }

    // Apple: Median 268,70, Kurs 354,38 (32 % darueber). Auch bei bester Waage ueberbewertet und Verkaufen.
    @Test fun kursUeberMedianIstUeberbewertetAuchBeiGuterWaage() {
        fun erg(m: Bewertungsmodelle.Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)
        val l = listOf(
            erg(Bewertungsmodelle.Modell.DCF, 235.23), erg(Bewertungsmodelle.Modell.GRAHAM_ZAHL, 260.0),
            erg(Bewertungsmodelle.Modell.EPV, 277.4), erg(Bewertungsmodelle.Modell.GORDON, 300.0),
        )
        for (w in listOf<Int?>(null, -100, 0, 60, 100)) {
            val g = Bewertungsmodelle.gesamt(l, 354.38, w)!!
            assertEquals("waage $w", Bewertungsmodelle.Einordnung.UEBERBEWERTET, g.einordnung)
            assertEquals("waage $w", Bewertungsmodelle.Einstufung.VERKAUFEN, g.einstufung)
        }
    }
}
