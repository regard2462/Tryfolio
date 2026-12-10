package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.Praesidialdokumente
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 18: Absturz der Praesidialdokumente (3800), gesperrte Je-Aktie-Zahlen (3801), Plausibilitaet der Kennzahlen (3712), Namen (3713),
// freier Cashflow (3702), Heatmap-Namen (3807).
class Fassung081R18Test {

    @Test fun normOhneRegexUndBegrenzt() {
        assertEquals(" eli lilly and company ", Praesidialdokumente.norm("Eli Lilly, and Company!"))
        assertEquals(" a b ", Praesidialdokumente.norm("  A -- B  "))
        assertEquals(" ", Praesidialdokumente.norm("..."))
        // Umlaute und Ziffern bleiben
        assertEquals(" müller 2026 ", Praesidialdokumente.norm("Müller (2026)"))
        // sehr lange Eingabe wird begrenzt
        assertTrue(Praesidialdokumente.norm("x".repeat(100_000)).length <= 4_002)
    }

    @Test fun firmenMitVorbereiteterListe() {
        val vorb = Praesidialdokumente.vorbereiten(listOf("Micron Technology", "Intel", "Visa"))
        assertEquals(1, vorb.size)
        val d = Praesidialdokumente.Dokument("1", "2026-01-01", Praesidialdokumente.Art.ERLASS, "Tariffs on Micron Technology chips", "https://www.federalregister.gov/x")
        assertEquals(listOf("Micron Technology"), Praesidialdokumente.firmenVorbereitet(d, vorb))
        assertEquals(listOf("Micron Technology"), Praesidialdokumente.firmen(d, listOf("Micron Technology", "Intel")))
    }

    private fun profil(boersenwert: Double) = MarketApi.Profile(
        financialCurrency = "EUR", eps = 10.24, trailingPe = 3.1, currentPrice = 32.0, marketCap = boersenwert,
        equity = 11.5e9, priceToBook = 2.0, netIncome = 1.9e9,
        quarterly = List(4) { MarketApi.FinPeriod("q$it", 0L, 0.0, 475e6) },
        mehr = MarketApi.MehrKennzahlen(aktien = 712e6, buchwertJeAktie = 16.15),
    )

    @Test fun gesperrtesProfilOhneLaufendenBoersenwertHatKeinKgv() {
        // Boersenwert nur aus dem gemerkten Profil: gesperrt, aber kein KGV und kein KBV
        val p = ProfilPlausibel.bereinigt(profil(22.8e9), kurs = 32.0, boersenwert = null, handelsWaehrung = "EUR")
        assertTrue(p.jeAktieGesperrt)
        assertEquals(0.0, p.trailingPe, 0.0)
        assertEquals(0.0, p.priceToBook, 0.0)
        // mit laufendem Boersenwert wie bisher aus den Gesamtgroessen
        val q = ProfilPlausibel.bereinigt(profil(22.8e9), kurs = 32.0, boersenwert = 22.8e9, handelsWaehrung = "EUR")
        assertEquals(22.8e9 / 1.9e9, q.trailingPe, 1e-9)
    }

    private fun jahr(ende: String, netto: Double) = Qualitaet.Jahr(ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, umsatz = 500.0, aktien = 100.0)

    private fun eingabe(gesperrt: Boolean) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false,
        jahre = listOf(jahr("2021-12-31", 100.0), jahr("2022-12-31", 110.0), jahr("2023-12-31", 121.0)),
        aktien = 100.0, kasse = null, schulden = null, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0,
        dividendenrendite5J = 0.0, beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null, jeAktieGesperrt = gesperrt,
    )

    @Test fun gesperrteJeAktieZahlenGebenKeineModelleUndKeinUrteil() {
        val frei = Bewertungsmodelle.alle(eingabe(false))
        assertTrue(Bewertungsmodelle.werte(frei).isNotEmpty())
        val gesperrt = Bewertungsmodelle.alle(eingabe(true))
        assertTrue(gesperrt.none { it.anwendbar })
        assertTrue(gesperrt.filter { it.grund != Bewertungsmodelle.Grund.BANK && it.grund != Bewertungsmodelle.Grund.REIT }.all { it.grund == Bewertungsmodelle.Grund.KEINE_DATEN })
        assertNull(Bewertungsmodelle.gesamt(gesperrt, 100.0))
    }

    @Test fun margenUndEbitdaGegenDieAbschluesse() {
        // NVIDIA: Nettogewinn 120,07 bei Umsatz 215,94 ist 55,6 %, angegeben 63,7 %
        assertFalse(Runde18.margeOk(63.7, 120.07, 215.94))
        assertTrue(Runde18.margeOk(55.9, 120.07, 215.94))
        // ohne Umsatz oder Betrag gilt die Marge als brauchbar
        assertTrue(Runde18.margeOk(63.7, null, 215.94))
        assertTrue(Runde18.margeOk(63.7, 120.07, 0.0))
        // EBITDA 201,27 bei Bruttogewinn 161,3 und Umsatz 215,94 ist unmoeglich, 120 ist moeglich
        assertFalse(Runde18.ebitdaOk(201.27, 215.94, 161.3))
        assertTrue(Runde18.ebitdaOk(120.0, 215.94, 161.3))
        assertFalse(Runde18.ebitdaOk(300.0, 215.94, null))
    }

    @Test fun aktienzahlGegenBoersenwertDurchKurs() {
        // 3.648,8 Mrd. durch 152,11 sind 24,0 Mrd. Aktien; 15,6 Mrd. passen nicht, 24,3 Mrd. schon
        assertFalse(Runde18.aktienOk(15.6e9, 3_648.8e9, 152.11))
        assertTrue(Runde18.aktienOk(24.3e9, 3_648.8e9, 152.11))
        assertTrue(Runde18.aktienOk(15.6e9, null, 152.11))
    }

    @Test fun freierCashflowEineRechnung() {
        assertEquals(136.06, Runde18.freierCashflow(null, 145.10, -9.04)!!, 1e-9)
        assertEquals(136.06, Runde18.freierCashflow(null, 145.10, 9.04)!!, 1e-9)
        assertEquals(105.66, Runde18.freierCashflow(105.66, 145.10, 9.04)!!, 1e-9)
        assertNull(Runde18.freierCashflow(null, 145.10, null))
    }

    @Test fun firmennameOhneBindewortAmEnde() {
        assertEquals("Eli Lilly", NportBestand.kurzname("Eli Lilly and Co"))
        assertEquals("Eli Lilly", NportBestand.kurzname("Eli Lilly & Co"))
        assertEquals("Procter & Gamble", NportBestand.kurzname("Procter & Gamble Co"))
        assertEquals("Johnson & Johnson", NportBestand.kurzname("Johnson & Johnson"))
    }

    @Test fun heatmapNameStattRoherKennung() {
        assertEquals("EUR/USD", HeatmapBeschriftung.bezeichnung("EURUSD=X", "EUR/USD"))
        assertEquals("US Treasury 2 Jahre", HeatmapBeschriftung.bezeichnung("BOND:US:2:20261118:4875", "US Treasury 2 Jahre"))
        assertNull(HeatmapBeschriftung.bezeichnung("EURUSD=X", "EURUSD=X"))
        assertEquals("AAPL", HeatmapBeschriftung.bezeichnung("AAPL", "Apple"))
        assertEquals("SAP", HeatmapBeschriftung.bezeichnung("SAP.DE", "SAP"))
    }
}
