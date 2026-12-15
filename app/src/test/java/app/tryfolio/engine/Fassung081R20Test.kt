package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 20: fehlender Gewinn je Aktie sperrt KGV, Modelle und Urteil (Michelin 1802, 3801), Urteil nur aus drei Modellen, Median gegen Kurs,
// EBITDA gegen Bruttogewinn und Gewinn je Aktie gegen Aktienzahl (NVIDIA 3953).
class Fassung081R20Test {

    // Profil wie das von Michelin: Gewinn je Aktie fehlt (vom Abruf geleert), das KGV kommt nur noch aus dem Kursabruf
    private fun ohneEps() = MarketApi.Profile(
        financialCurrency = "EUR", eps = 0.0, trailingPe = 0.0, priceToBook = 1.2,
        netIncome = 1.9e9, equity = 22.8e9, marketCap = 0.0,
        mehr = MarketApi.MehrKennzahlen(aktien = 712e6),
    )

    @Test fun fehlenderGewinnSperrtAktienDauerhaft() {
        val p = ProfilPlausibel.bereinigt(ohneEps(), kurs = 33.3, boersenwert = null, handelsWaehrung = "EUR", aktie = true)
        assertTrue(p.jeAktieGesperrt)
        assertEquals(0.0, p.trailingPe, 0.0)
        // ein gemerktes Profil mit KGV, aber ohne Gewinn je Aktie bekommt kein KGV
        val alt = ProfilPlausibel.bereinigt(ohneEps().copy(trailingPe = 3.15), kurs = 33.3, boersenwert = null, handelsWaehrung = "EUR", aktie = true)
        assertTrue(alt.jeAktieGesperrt)
        assertEquals(0.0, alt.trailingPe, 0.0)
        // ETF und Krypto bleiben unberuehrt
        val etf = ProfilPlausibel.bereinigt(ohneEps().copy(trailingPe = 20.0), kurs = 33.3, boersenwert = null, handelsWaehrung = "EUR", aktie = false)
        assertFalse(etf.jeAktieGesperrt)
        assertEquals(20.0, etf.trailingPe, 0.0)
        // mit Gewinn je Aktie bleibt alles, wie es ist
        val ok = ProfilPlausibel.bereinigt(ohneEps().copy(eps = 2.7, trailingPe = 12.0), kurs = 33.3, boersenwert = null, handelsWaehrung = "EUR", aktie = true)
        assertFalse(ok.jeAktieGesperrt)
        assertEquals(12.0, ok.trailingPe, 0.0)
    }

    private fun erg(m: Bewertungsmodelle.Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)

    @Test fun urteilNurAusVierModellenUndMedianNahAmKurs() {
        val sieben = listOf(
            Bewertungsmodelle.Modell.DCF, Bewertungsmodelle.Modell.GRAHAM_ZAHL, Bewertungsmodelle.Modell.GRAHAM_FORMEL, Bewertungsmodelle.Modell.EPV,
            Bewertungsmodelle.Modell.GORDON, Bewertungsmodelle.Modell.RESIDUAL, Bewertungsmodelle.Modell.LYNCH,
        ).map { erg(it, 68.78) }
        // Michelin: Median 68,78 bei Kurs 36,54 (1,88-fach), Kennzahlen fehlen: kein Urteil
        assertNull(Bewertungsmodelle.gesamt(sieben, 36.54, null, true))
        // dieselben Modelle mit vollen Kennzahlen: Urteil wie bisher
        assertTrue(Bewertungsmodelle.gesamt(sieben, 36.54, null, false) != null)
        // weniger als das 0,45-Fache
        assertNull(Bewertungsmodelle.gesamt(sieben, 160.0, null, true))
        // innerhalb der Grenzen trotz fehlender Kennzahlen
        assertTrue(Bewertungsmodelle.gesamt(sieben, 50.0, null, true) != null)
        // zwei Modelle: nie ein Urteil
        assertNull(Bewertungsmodelle.gesamt(sieben.take(2), 60.0, null, false))
        // [0.90] Auch drei Modelle tragen kein Urteil (Mindestzahl vier)
        assertNull(Bewertungsmodelle.gesamt(sieben.take(3), 60.0, null, false))
        // [RM-35] Die Graham-Formel zaehlt nicht in die Spanne: vier Modelle ohne sie
        val ohneGraham = sieben.filter { it.modell != Bewertungsmodelle.Modell.GRAHAM_FORMEL }
        assertTrue(Bewertungsmodelle.gesamt(ohneGraham.take(4), 60.0, null, false) != null)
        assertNull(Bewertungsmodelle.gesamt(sieben.take(4), 60.0, null, false))
    }

    @Test fun kennzahlenFehlen() {
        assertTrue(Runde20.kennzahlenFehlen(0.0, 1e9, 12.0, false))
        assertTrue(Runde20.kennzahlenFehlen(2.0, null, 12.0, false))
        assertTrue(Runde20.kennzahlenFehlen(2.0, 1e9, null, false))
        assertTrue(Runde20.kennzahlenFehlen(2.0, 1e9, 12.0, true))
        assertFalse(Runde20.kennzahlenFehlen(2.0, 1e9, 12.0, false))
    }

    @Test fun ebitdaUeberBruttogewinnEntfaellt() {
        // NVIDIA: EBITDA 201,27 bei Umsatz 215,94 und Bruttomarge 74,7 %, ohne Bruttogewinn im Abschluss
        assertTrue(Runde20.ebitdaFalsch(201.27e9, 215.94e9, 74.7, null))
        assertTrue(Runde20.ebitdaFalsch(201.27e9, 215.94e9, 74.7, 0.0))
        assertFalse(Runde20.ebitdaFalsch(120.0e9, 215.94e9, 74.7, null))
        // mit Bruttogewinn aus dem Abschluss
        assertTrue(Runde20.ebitdaFalsch(180e9, 215.94e9, null, 161.0e9))
        // ohne Angaben keine Entscheidung
        assertFalse(Runde20.ebitdaFalsch(180e9, null, null, null))
        val p = MarketApi.Profile(
            ebitda = 201.27e9, revenue = 215.94e9, grossMargin = 74.7, mehr = MarketApi.MehrKennzahlen(ebitdaMarge = 93.2),
            yearly = listOf(MarketApi.FinPeriod("2026", 0L, 215.94e9, 120.07e9)),
        )
        val b = ProfilPlausibel.bereinigt(p, aktie = true)
        assertEquals(0.0, b.ebitda, 0.0)
        assertEquals(0.0, b.mehr.ebitdaMarge, 0.0)
    }

    @Test fun gewinnJeAktieGegenAktienzahl() {
        // NVIDIA: 9,31 mal 24,15 Mrd. Aktien ist 225 Mrd., der Jahresgewinn daneben 120,07 Mrd.: passt nicht, passt zu den zwoelf Monaten
        assertEquals(Runde20.EpsZeile.ZWOELF_MONATE, Runde20.epsZeile(9.31, 24.15e9, 120.07e9, 224.0e9, false))
        // passt zu keinem von beiden: entfaellt
        assertEquals(Runde20.EpsZeile.WEG, Runde20.epsZeile(9.31, 24.15e9, 120.07e9, 150.0e9, false))
        // Quartalsseite nennt den Zeitraum schon: nur normal oder weg
        assertEquals(Runde20.EpsZeile.WEG, Runde20.epsZeile(9.31, 24.15e9, 120.0e9, 120.0e9, true))
        assertEquals(Runde20.EpsZeile.NORMAL, Runde20.epsZeile(4.97, 24.15e9, 120.07e9, 224.0e9, false))
        // 35 % Abweichung sind erlaubt
        assertEquals(Runde20.EpsZeile.NORMAL, Runde20.epsZeile(1.0, 100.0, 134.0, null, false))
        assertEquals(Runde20.EpsZeile.WEG, Runde20.epsZeile(1.0, 100.0, 160.0, null, false))
        // ohne Aktienzahl oder Gewinn nichts zu pruefen
        assertEquals(Runde20.EpsZeile.NORMAL, Runde20.epsZeile(9.31, null, 120.07e9, null, false))
        assertEquals(Runde20.EpsZeile.NORMAL, Runde20.epsZeile(9.31, 24.15e9, null, null, false))
    }
}
