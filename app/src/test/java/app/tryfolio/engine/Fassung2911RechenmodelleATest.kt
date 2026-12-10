package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [29.11. RM-1, RM-10, RM-13 bis RM-15] DCF mit Kasse und Schulden, Cluster-Grenzen der Waage, lognormaler Entnahmeplan.
// Alle Sollwerte sind von Hand (Python) nachgerechnet.
class Fassung2911RechenmodelleATest {

    // ------------------------------------------------------------ RM-1
    private fun jahr(ende: String, netto: Double, fcf: Double, kasse: Double? = null, schulden: Double? = null) = Qualitaet.Jahr(
        ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, aktien = 100.0, freierCashflow = fcf,
        gesamtschulden = schulden, kasse = kasse,
    )

    // Gewinne 100, 110, 121 (Wachstum 10 %), freier Cashflow 100 bei 100 Aktien, Kosten 7 %
    private fun jahre(kasse: Double? = null, schulden: Double? = null) = listOf(
        jahr("2021-12-31", 100.0, 100.0), jahr("2022-12-31", 110.0, 100.0), jahr("2023-12-31", 121.0, 100.0, kasse, schulden),
    )

    private fun eingabe(j: List<Qualitaet.Jahr>, kasse: Double? = null, schulden: Double? = null, gattung: Bewertungsmodelle.Gattung = Bewertungsmodelle.Gattung.NORMAL) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = kasse,
        schulden = schulden, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
    )

    @Test fun dcfRechnetNurKasseDazu() {
        // Ohne Angabe bleibt es beim Barwert der Cashflows: 35,446012
        assertEquals(35.446012, Bewertungsmodelle.dcf(eingabe(jahre())).wertJeAktie!!, 1e-5)
        // Kasse 200 bei 100 Aktien: plus 2,00 je Aktie, die Schulden zaehlen nicht
        val mit = Bewertungsmodelle.dcf(eingabe(jahre(), kasse = 200.0, schulden = 100.0))
        assertEquals(37.446012, mit.wertJeAktie!!, 1e-5)
        assertTrue(mit.annahmen.any { it.art == Bewertungsmodelle.Art.KASSE_JE_AKTIE && Math.abs(it.wert - 2.0) < 1e-9 })
        // Fehlt der Stand heute, gilt der letzte Abschluss: Kasse 300 gibt plus 3,00
        assertEquals(38.446012, Bewertungsmodelle.dcf(eingabe(jahre(kasse = 300.0, schulden = 100.0))).wertJeAktie!!, 1e-5)
        // Schulden allein aendern nichts: Schulden 1000 bei Kasse 0 gibt den reinen Barwert
        assertEquals(35.446012, Bewertungsmodelle.dcf(eingabe(jahre(), kasse = null, schulden = 1000.0)).wertJeAktie!!, 1e-5)
        // Auch sehr hohe Schulden ziehen nichts ab
        assertEquals(35.446012, Bewertungsmodelle.dcf(eingabe(jahre(), schulden = 5000.0)).wertJeAktie!!, 1e-5)
        // REIT wie alle Gattungen: nur die Kasse (200 / 100 Aktien = 2,00): 37,446012
        assertEquals(37.446012, Bewertungsmodelle.dcf(eingabe(jahre(), kasse = 200.0, schulden = 1000.0, gattung = Bewertungsmodelle.Gattung.REIT)).wertJeAktie!!, 1e-5)
        // Ohne Nettoposition keine zusätzliche Annahme
        assertFalse(Bewertungsmodelle.dcf(eingabe(jahre())).annahmen.any { it.art == Bewertungsmodelle.Art.KASSE_JE_AKTIE })
    }

    // ------------------------------------------------------------ RM-13 bis RM-15
    private fun p(k: BullBear.Kennzahl, faktor: Double = 1.0) = BullBear.Punkt(k.seite, kennzahl = k, faktor = faktor)

    @Test fun gewinnClusterZaehltHoechstensDrei() {
        val rohe = listOf(p(BullBear.Kennzahl.WACHSTUM), p(BullBear.Kennzahl.GEWINNWACHSTUM), p(BullBear.Kennzahl.GEWINNE_STEIGEN), p(BullBear.Kennzahl.ZYKLISCH))
        // vorher 4,0 gegen 0,5 (Waage 78), jetzt 3,0 gegen 0,5: (3,0 - 0,5) / 3,5 = 71,4 gerundet 71
        val w = BullBear.waage(rohe)!!
        assertEquals(3.0, w.dafuer, 1e-9)
        assertEquals(0.5, w.dagegen, 1e-9)
        assertEquals(71, w.wert)
        // Faktor 0,75 je Punkt: 1,5 mal 0,75 = 1,125 und 1,0 mal 0,75 = 0,75
        assertEquals(1.125, w.punkte.first { it.kennzahl == BullBear.Kennzahl.WACHSTUM }.gewicht, 1e-9)
        assertEquals(0.75, w.punkte.first { it.kennzahl == BullBear.Kennzahl.GEWINNE_STEIGEN }.gewicht, 1e-9)
        // genau an der Grenze (1,5 plus 1,5) bleibt alles unverändert
        val zwei = BullBear.waage(listOf(p(BullBear.Kennzahl.WACHSTUM), p(BullBear.Kennzahl.GEWINNWACHSTUM)))!!
        assertEquals(3.0, zwei.dafuer, 1e-9)
        assertEquals(1.5, zwei.punkte.first().gewicht, 1e-9)
        // Gegenseite: schrumpfender Umsatz 1,5 plus fallender Gewinn 1,5 plus Verlust 2,0 gibt 3,0
        val minus = BullBear.waage(listOf(p(BullBear.Kennzahl.SCHRUMPFT), p(BullBear.Kennzahl.GEWINN_FAELLT), p(BullBear.Kennzahl.VERLUST)))!!
        assertEquals(3.0, minus.dagegen, 1e-9)
        assertEquals(-100, minus.wert)
    }

    @Test fun bilanzClusterZaehltHoechstensZweiEinhalb() {
        // Schulden 1,5 plus Altman 1,5 plus Piotroski 1,0 sind 4,0, gedeckelt 2,5. Dazu ein Pluspunkt 2,5: Waage genau 0.
        val w = BullBear.waage(
            listOf(p(BullBear.Kennzahl.SCHULDEN), p(BullBear.Kennzahl.BILANZ_GEFAEHRDET), p(BullBear.Kennzahl.PIOTROSKI_SCHWACH), p(BullBear.Kennzahl.MARGE_HOCH, 2.5)),
        )!!
        assertEquals(2.5, w.dagegen, 1e-9)
        assertEquals(2.5, w.dafuer, 1e-9)
        assertEquals(0, w.wert)
        // Faktor 0,625: Schulden 1,5 mal 0,625 = 0,9375
        assertEquals(0.9375, w.punkte.first { it.kennzahl == BullBear.Kennzahl.SCHULDEN }.gewicht, 1e-9)
        // Beneish (Bilanzauffälligkeit) ist ein anderes Zeichen und zählt weiter voll
        val mitBeneish = BullBear.waage(listOf(p(BullBear.Kennzahl.SCHULDEN), p(BullBear.Kennzahl.BILANZ_AUFFAELLIG)))!!
        assertEquals(2.5, mitBeneish.dagegen, 1e-9)
    }

    @Test fun analystenClusterZaehltHoechstensEinsFuenf() {
        // Kursziel 1,0 plus Hochstufungen mit Vorsprung 2 (0,5 mal 2 = 1,0) sind 2,0, gedeckelt 1,5
        val w = BullBear.waage(listOf(p(BullBear.Kennzahl.ANALYSTEN_POSITIV), p(BullBear.Kennzahl.STUFEN_HOCH, 2.0)))!!
        assertEquals(1.5, w.dafuer, 1e-9)
        assertEquals(0.75, w.punkte.first { it.kennzahl == BullBear.Kennzahl.ANALYSTEN_POSITIV }.gewicht, 1e-9)
        // Gegenseite: skeptisch 1,0 plus Abstufungen 1,0 gibt 1,5
        val minus = BullBear.waage(listOf(p(BullBear.Kennzahl.ANALYSTEN_SKEPTISCH), p(BullBear.Kennzahl.STUFEN_AB, 2.0)))!!
        assertEquals(1.5, minus.dagegen, 1e-9)
        // Kursziel und Hochstufung unter 1,5 (1,0 plus 0,5) bleiben unverändert
        val klein = BullBear.waage(listOf(p(BullBear.Kennzahl.ANALYSTEN_POSITIV), p(BullBear.Kennzahl.STUFEN_HOCH)))!!
        assertEquals(1.5, klein.dafuer, 1e-9)
        assertEquals(1.0, klein.punkte.first { it.kennzahl == BullBear.Kennzahl.ANALYSTEN_POSITIV }.gewicht, 1e-9)
        // Auf Schlagzeilen-Themen und andere Kennzahlen wirkt die Grenze nicht
        val sonst = BullBear.waage(listOf(p(BullBear.Kennzahl.INSIDER_KAUFEN), p(BullBear.Kennzahl.NETTOKASSE), p(BullBear.Kennzahl.CASHFLOW_POSITIV)))!!
        assertEquals(4.0, sonst.dafuer, 1e-9)
    }

    // ------------------------------------------------------------ RM-10
    @Test fun lognormalParameterTreffenMittelUndStreuung() {
        // Aktien 5,5 % Mittel, 17 % Streuung: s = 0,1601059, mu = 0,0407238
        assertEquals(0.1601059, Entnahmeplan.logSigma(0.055, 0.17), 1e-6)
        assertEquals(0.0407238, Entnahmeplan.logMittel(0.055, 0.17), 1e-6)
        // Sicher 1 % und 7 %: s = 0,0692239, mu = 0,0075544
        assertEquals(0.0692239, Entnahmeplan.logSigma(0.01, 0.07), 1e-6)
        assertEquals(0.0075544, Entnahmeplan.logMittel(0.01, 0.07), 1e-6)
        // Erwartung und Varianz der Rendite stimmen genau mit den Eingaben überein
        val s = Entnahmeplan.logSigma(0.055, 0.17)
        val mu = Entnahmeplan.logMittel(0.055, 0.17)
        assertEquals(1.055, Math.exp(mu + s * s / 2), 1e-12)
        assertEquals(0.0289, (Math.exp(s * s) - 1) * Math.exp(2 * mu + s * s), 1e-12)
        // keine Streuung: die Rendite ist das Mittel
        assertEquals(0.0, Entnahmeplan.logSigma(0.03, 0.0), 1e-12)
        assertEquals(Math.log(1.03), Entnahmeplan.logMittel(0.03, 0.0), 1e-12)
    }

    @Test fun lognormalFolgenHabenMittelStreuungUndNieEinVollverlust() {
        val param = Entnahmeplan.NormalParameter(aktienRendite = 0.055, aktienStreuung = 0.17, sicherRendite = 0.01, sicherStreuung = 0.07, korrelation = 0.1)
        val folgen = Entnahmeplan.normalFolgen(10, param, verlaeufe = 5_000)
        assertEquals(5_000, folgen.size)
        val alle = folgen.flatMap { it.aktien.toList() }
        val mittel = alle.average()
        val sd = Math.sqrt(alle.sumOf { (it - mittel) * (it - mittel) } / alle.size)
        // 50 000 Ziehungen: Mittel 5,5 % und Streuung 17 % auf einen halben Punkt genau
        assertEquals(0.055, mittel, 0.005)
        assertEquals(0.17, sd, 0.005)
        // Lognormal: rechtsschief, Median unter dem Mittel (exp(mu) - 1 = 4,16 %)
        val median = alle.sorted()[alle.size / 2]
        assertEquals(Math.exp(0.0407238) - 1.0, median, 0.005)
        assertTrue(median < mittel)
        // Auch bei extremer Streuung bleibt jede Rendite über minus 100 %
        val wild = Entnahmeplan.normalFolgen(10, param.copy(aktienStreuung = 0.9), verlaeufe = 2_000)
        assertTrue(wild.all { f -> f.aktien.all { it > -1.0 } && f.sicher.all { it > -1.0 } })
        // gleiche Eingabe, gleiches Ergebnis
        val b = Entnahmeplan.normalFolgen(10, param, verlaeufe = 5_000)
        assertEquals(folgen[17].aktien[3], b[17].aktien[3], 0.0)
        assertNotNull(Entnahmeplan.normalverteilung(Entnahmeplan.Plan(1_000_000.0, 40_000.0, 30, 0.7, 0.002), param, verlaeufe = 300))
    }
}
