package app.tryfolio.engine

import app.tryfolio.i18n.Zusatz0912Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// G5 (09.12.2026): Restabweichung nach dem Zukauf, Dividenden in 5, 10 und 20 Jahren, Renditen nach Aktienverguetung.
class Fassung0912G5Test {

    // ---------------------------------------------------------------- Umschichten, nur zukaufen

    @Test fun zukaufBringtAufZielOhneRest() {
        val werte = listOf("A" to 600.0, "B" to 400.0)
        val gew = listOf(50.0, 50.0)
        val trades = PortfolioTools.rebalance(werte, gew, 500.0, sell = false)
        val rest = PortfolioTools.restAbweichung(werte, gew, trades)!!
        assertEquals(0.0, rest.punkte, 1e-9)
    }

    @Test fun zuWenigGeldLaesstDenUeberhangStehen() {
        val werte = listOf("A" to 600.0, "B" to 400.0)
        val gew = listOf(50.0, 50.0)
        val trades = PortfolioTools.rebalance(werte, gew, 100.0, sell = false)
        val rest = PortfolioTools.restAbweichung(werte, gew, trades)!!
        // A bleibt bei 600, B steigt auf 500: beide liegen 4,55 Punkte neben dem Ziel (A darueber, B darunter)
        assertEquals(600.0 / 1100.0 * 100.0 - 50.0, kotlin.math.abs(rest.punkte), 1e-9)
    }

    @Test fun restGilltFuerDenWertMitDemGroesstenAbstandUndZeigtNachUnten() {
        // Ziel 70/10/20, 100 Euro reichen nicht: A bekommt alles und liegt danach am weitesten unter dem Ziel
        val werte = listOf("A" to 100.0, "B" to 600.0, "C" to 300.0)
        val gew = listOf(70.0, 10.0, 20.0)
        val trades = PortfolioTools.rebalance(werte, gew, 100.0, sell = false)
        val rest = PortfolioTools.restAbweichung(werte, gew, trades)!!
        assertEquals("A", rest.key)
        assertEquals(200.0 / 1100.0 * 100.0 - 70.0, rest.punkte, 1e-9)
        assertTrue(rest.punkte < 0)
    }

    @Test fun restOhneGueltigeEingabeIstNull() {
        assertNull(PortfolioTools.restAbweichung(emptyList(), emptyList(), emptyList()))
        val werte = listOf("A" to 100.0)
        assertNull(PortfolioTools.restAbweichung(werte, listOf(0.0), PortfolioTools.rebalance(werte, listOf(0.0), 0.0, false)))
    }

    // ---------------------------------------------------------------- Dividenden-Schneeball

    private fun wert(d: Double, w: Double = 10_000.0, g: Double? = 5.0, q: Double? = 50.0, gw: Double? = null) = DividendenSchneeball.Wert(d, w, g, q, gw)

    @Test fun ohneWachstumBleibtDieDividendeOhneWiederanlage() {
        val e = DividendenSchneeball.rechnen(listOf(wert(400.0, g = 0.0)), listOf(5, 10, 20))!!
        e.punkte.forEach { assertEquals(400.0, it.ohneWiederanlage, 1e-9) }
        assertEquals(400.0, e.heute, 1e-9)
    }

    @Test fun wachstumSchreibtMitZinseszinsFort() {
        val e = DividendenSchneeball.rechnen(listOf(wert(400.0, g = 5.0)), listOf(5, 10, 20))!!
        assertEquals(400.0 * 1.05.pow(10), e.punkte[1].ohneWiederanlage, 1e-9)
        assertEquals(400.0 * 1.05.pow(20), e.punkte[2].ohneWiederanlage, 1e-9)
    }

    @Test fun wiederanlageKaufMitWachsendemKursStuecke() {
        // Rendite 4 %, Wachstum 0: jedes Jahr 4 % mehr Stuecke
        val e = DividendenSchneeball.rechnen(listOf(wert(400.0, 10_000.0, g = 0.0)), listOf(10))!!
        assertEquals(400.0 * 1.04.pow(10), e.punkte[0].mitWiederanlage, 1e-9)
        // Nur der halbe Betrag wird angelegt (Steuer): 2 % mehr Stuecke
        val halb = DividendenSchneeball.rechnen(listOf(wert(400.0, 10_000.0, g = 0.0)), listOf(10), anlageAnteil = 0.5)!!
        assertEquals(400.0 * 1.02.pow(10), halb.punkte[0].mitWiederanlage, 1e-9)
        // Ohne Anlage gleich dem Ergebnis ohne Wiederanlage
        val keine = DividendenSchneeball.rechnen(listOf(wert(400.0, g = 5.0)), listOf(10), anlageAnteil = 0.0)!!
        assertEquals(keine.punkte[0].ohneWiederanlage, keine.punkte[0].mitWiederanlage, 1e-9)
    }

    @Test fun wiederanlageIstNieKleinerAlsOhne() {
        val e = DividendenSchneeball.rechnen(listOf(wert(300.0, 8_000.0, g = 7.0), wert(100.0, 5_000.0, g = -3.0)), listOf(5, 10, 20))!!
        e.punkte.forEach { assertTrue(it.mitWiederanlage >= it.ohneWiederanlage) }
    }

    @Test fun wachstumWirdBegrenzt() {
        // Obergrenze und Untergrenze
        assertEquals(15.0, DividendenSchneeball.wachstumGedeckelt(40.0, 30.0, null).first, 0.0)
        assertEquals(-10.0, DividendenSchneeball.wachstumGedeckelt(-25.0, 30.0, null).first, 0.0)
        // Hohe Ausschuettungsquote: nicht schneller als der Gewinn, ohne Angabe gar nicht
        assertEquals(3.0, DividendenSchneeball.wachstumGedeckelt(10.0, 90.0, 3.0).first, 0.0)
        assertEquals(0.0, DividendenSchneeball.wachstumGedeckelt(10.0, 90.0, null).first, 0.0)
        assertEquals(0.0, DividendenSchneeball.wachstumGedeckelt(10.0, 90.0, -8.0).first, 0.0)
        // Genau 80 % zaehlt noch nicht als hoch, fehlende Quote auch nicht
        assertEquals(10.0, DividendenSchneeball.wachstumGedeckelt(10.0, 80.0, 3.0).first, 0.0)
        assertEquals(10.0, DividendenSchneeball.wachstumGedeckelt(10.0, null, null).first, 0.0)
        // Ohne Wachstumsangabe 0 %, nicht als begrenzt gezaehlt
        assertEquals(0.0 to false, DividendenSchneeball.wachstumGedeckelt(null, 30.0, null))
        // Schon unter der Grenze: nicht begrenzt
        assertEquals(2.0 to false, DividendenSchneeball.wachstumGedeckelt(2.0, 90.0, 3.0))
    }

    @Test fun begrenzteWerteWerdenGezaehltUndLeereFallenWeg() {
        val e = DividendenSchneeball.rechnen(listOf(wert(100.0, g = 30.0), wert(100.0, g = 5.0), wert(0.0)), listOf(5))!!
        assertEquals(1, e.begrenzt)
        assertEquals(2, e.werte)
        assertEquals(200.0, e.heute, 1e-9)
        assertNull(DividendenSchneeball.rechnen(listOf(wert(0.0)), listOf(5)))
        assertNull(DividendenSchneeball.rechnen(emptyList(), listOf(5)))
    }

    @Test fun renditeAufDenKaufpreis() {
        assertEquals(5.0, DividendenSchneeball.renditeAufKaufpreis(500.0, 10_000.0)!!, 1e-9)
        assertNull(DividendenSchneeball.renditeAufKaufpreis(500.0, 0.0))
    }

    // ---------------------------------------------------------------- Rendite nach Aktienverguetung

    private fun jahr(rueck: Double? = 90e9, verg: Double? = 11e9, fcfNach: Double? = 95e9) =
        Kapitalverwendung.Jahr("2024-09-28", rueckkauf = rueck, verguetung = verg, fcfNachVerguetung = fcfNach)

    @Test fun renditeNachVerguetungUndNetto() {
        val r = Kapitalverwendung.nachVerguetung(jahr(), 3e12, 0.5)!!
        assertEquals(95e9 / 3e12 * 100.0, r.fcfRendite!!, 1e-9)
        assertEquals(0.5 + 90e9 / 3e12 * 100.0 - 11e9 / 3e12 * 100.0, r.netto!!, 1e-9)
        assertEquals(0.5, r.dividende!!, 1e-9)
    }

    @Test fun nettoKannNegativSein() {
        val r = Kapitalverwendung.nachVerguetung(jahr(rueck = 1e9, verg = 30e9), 1e12, 0.0)!!
        assertTrue(r.netto!! < 0.0)
    }

    @Test fun fehlendeAngabenLassenDieZahlWeg() {
        // Ohne Verguetung: kein Netto, die Rendite nach Verguetung bleibt
        val ohneVerg = Kapitalverwendung.nachVerguetung(jahr(verg = null), 3e12, 0.5)!!
        assertNull(ohneVerg.netto)
        assertNotNull(ohneVerg.fcfRendite)
        // Ohne Rueckkauf kein Netto, ohne Dividendenangabe auch nicht
        assertNull(Kapitalverwendung.nachVerguetung(jahr(rueck = null), 3e12, 0.5)!!.netto)
        assertNull(Kapitalverwendung.nachVerguetung(jahr(), 3e12, null)!!.netto)
        // Ohne Free Cashflow keine Rendite, Netto bleibt
        val ohneFcf = Kapitalverwendung.nachVerguetung(jahr(fcfNach = null), 3e12, 0.5)!!
        assertNull(ohneFcf.fcfRendite)
        assertNotNull(ohneFcf.netto)
        // Ohne Boersenwert nichts; ohne alles nichts
        assertNull(Kapitalverwendung.nachVerguetung(jahr(), null, 0.5))
        assertNull(Kapitalverwendung.nachVerguetung(jahr(), 0.0, 0.5))
        assertNull(Kapitalverwendung.nachVerguetung(jahr(null, null, null), 3e12, 0.5))
    }

    // ADR-Faelle: Boersenwert (quote.marketCap in Euro) und Betraege der SEC muessen vor dem Verhaeltnis in derselben Waehrung stehen
    @Test fun adrBoersenwertInBerichtswaehrung() {
        val fx = mapOf("USD" to 1.10, "TWD" to 35.0, "DKK" to 7.46)
        val p = app.tryfolio.market.MarketApi.Profile()
        val q = app.tryfolio.data.Quote("TSM", marketCap = 800e9)
        // 800 Mrd EUR sind 28.000 Mrd TWD; mit 1.400 Mrd TWD Free Cashflow nach Verguetung sind das 5 %
        val twd = app.tryfolio.ui.boersenwertBericht("TWD", p, q, fx)!!
        assertEquals(800e9 * 35.0, twd, 1.0)
        val r = Kapitalverwendung.nachVerguetung(Kapitalverwendung.Jahr("2024-12-31", fcfNachVerguetung = 1_400e9), twd, null)!!
        assertEquals(5.0, r.fcfRendite!!, 1e-9)
        // Dieselbe Rechnung mit dem Euro-Wert ohne Umrechnung waere um das 35-fache falsch
        assertEquals(175.0, 1_400e9 / 800e9 * 100.0, 1e-9)
        // Dänische Krone
        assertEquals(800e9 * 7.46, app.tryfolio.ui.boersenwertBericht("DKK", p, q, fx)!!, 1.0)
        // Dollar-Bericht eines Dollar-Boersenwerts
        assertEquals(800e9 * 1.10, app.tryfolio.ui.boersenwertBericht("USD", p, q, fx)!!, 1.0)
    }

    @Test fun ohneUmrechnungKeinBoersenwertUndKeineZeile() {
        val p = app.tryfolio.market.MarketApi.Profile()
        val q = app.tryfolio.data.Quote("TSM", marketCap = 800e9)
        // Kein Kurs fuer die Berichtswaehrung: null, die Zeilen entfallen
        val bw = app.tryfolio.ui.boersenwertBericht("TWD", p, q, mapOf("USD" to 1.10))
        assertNull(bw)
        assertNull(Kapitalverwendung.nachVerguetung(jahr(), bw, 0.5))
        assertNull(app.tryfolio.ui.boersenwertBericht("", p, q, mapOf("USD" to 1.10)))
    }

    // ---------------------------------------------------------------- Texte

    @Test fun texteInBeidenSprachenMitGleichenSchluesseln() {
        assertEquals(Zusatz0912Texte.schluessel(true), Zusatz0912Texte.schluessel(false))
        for (de in listOf(true, false)) for (k in Zusatz0912Texte.schluessel(de)) {
            val t = Zusatz0912Texte.text(de, k, "1", "2", "3")!!
            assertFalse(k, t.contains("·") || t.contains("—") || t.contains("–") || t.contains(";"))
            assertFalse(k, t.contains("Einstand"))
        }
        assertEquals("3,2 Punkte zu niedrig", Zusatz0912Texte.text(true, "um.rest.tief", "3,2"))
    }
}
