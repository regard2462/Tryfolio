package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.i18n.Bewertung090Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// 0.90 Paket 2 und 5: DCF-Transparenz, Szenario, Bankmodelle, Kiyohara, Bazin, Rankia, EV/EBITDA-Historie, Leasing. Jede Rechnung ist von Hand nachgerechnet,
// der Rechenweg steht jeweils im KDoc der Funktion in Bewertungsmodelle090.
class Fassung090Bewertung2Test {

    private fun tag(iso: String) = Historie078.tagZuMs(Historie078.datum(iso)!!)

    // Eingabe einer Bank: Eigenkapital je Jahr 100 (Bilanzsumme minus Verbindlichkeiten), ein Mitglied je Aktie, Rendite aus Gewinn durch Eigenkapital
    private fun bankJahre(gewinn: Double = 15.0, ek: Double = 100.0, extra: (Qualitaet.Jahr) -> Qualitaet.Jahr = { it }) = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
        extra(Qualitaet.Jahr(it, nettogewinn = gewinn, bilanzsumme = ek + 1000.0, verbindlichkeiten = 1000.0, aktien = 1.0))
    }

    // risikofrei 2 %, Beta 1,6: Eigenkapitalkosten 2 + 5 mal 1,6 = 10 %
    private fun bank(
        jahre: List<Qualitaet.Jahr> = bankJahre(), ausschuettung: Double = 0.0, risikofrei: Double = 2.0, beta: Double? = 1.6, aktien: Double = 1.0,
        kurs: Double? = 150.0,
    ) = Bewertungsmodelle.Eingabe(
        gattung = Gattung.BANK, kurs = kurs, kgv = 10.0, verlust = false, jahre = jahre, aktien = aktien, kasse = null, schulden = null, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = ausschuettung, dividendenrendite5J = 0.0, beta = beta, risikofrei = risikofrei,
        anleihezins = null, lynch = null,
    )

    private fun normal(
        jahre: List<Qualitaet.Jahr>, kurs: Double? = 20.0, kgv: Double? = 16.0, aktien: Double = 100.0, rf: Double = 5.0, beta: Double? = 1.0,
        sektor: String = "", branche: String = "", kasse: Double? = null, schulden: Double? = null, kurse: List<Candle> = emptyList(),
        gattung: Gattung = Gattung.NORMAL, ausschuettung: Double = 0.0, bazin: Double = 6.0,
        basen: List<Historie078.Basis> = emptyList(), sec: Boolean = false,
    ) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = kurs, kgv = kgv, verlust = false, jahre = jahre, aktien = aktien, kasse = kasse, schulden = schulden, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = ausschuettung, dividendenrendite5J = 0.0, beta = beta, risikofrei = rf,
        anleihezins = null, lynch = null, kursHistorie = kurse, sektor = sektor, branche = branche, bazinZiel = bazin,
        ebitdaBasen = basen, ebitdaBasenSec = sec,
    )

    // ---------------------------------------------------------------- DCF-Kern, Transparenz, Szenario

    @Test fun dcfKernHandrechnung() {
        // Flacher Cashflow 100 ohne Wachstum, Satz 10 %, Endwachstum 0: Barwert der zehn Jahre 614,457 plus Endwert 1000 durch 1,1^10 gleich 385,543, zusammen 1000
        val k = Bewertungsmodelle.dcfKern(100.0, 0.0, 10.0, 0.0)
        assertEquals(614.4567, k.summe, 1e-3)
        assertEquals(1000.0, k.endwertRoh, 1e-9)
        assertEquals(385.5433, k.ende, 1e-3)
        assertEquals(1000.0, k.summe + k.ende, 1e-9)
        assertEquals(1.0, k.faktor, 1e-12)
    }

    // Drei Jahre mit konstantem Gewinn (Wachstum 0) und freiem Cashflow 10 000 bei 100 Aktien: Basis 100 je Aktie, Satz 5 + 5 mal 1 = 10 %
    private fun dcfJahre() = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
        Qualitaet.Jahr(it, nettogewinn = 12_000.0, freierCashflow = 10_000.0, aktien = 100.0)
    }

    @Test fun matrixMitteIstDerDcfWertUndEndwertAnteilStimmt() {
        val e = normal(dcfJahre())
        val dcf = Bewertungsmodelle.dcf(e)
        assertTrue(dcf.anwendbar)
        val t = Bewertungsmodelle090.dcfTransparenz(e)!!
        // Mitte der Matrix gleich DCF-Wert (ohne Kasse im Beispiel)
        assertEquals(dcf.wertJeAktie!!, t.matrix[1][1]!!, 1e-9)
        assertEquals(listOf(9.0, 10.0, 11.0), t.zins)
        assertEquals(listOf(2.0, 2.5, 3.0), t.wachstum)
        // Hoeherer Diskontsatz senkt, hoeheres Endwachstum hebt den Wert
        for (j in 0..2) { assertTrue(t.matrix[0][j]!! > t.matrix[1][j]!!); assertTrue(t.matrix[1][j]!! > t.matrix[2][j]!!) }
        for (i in 0..2) { assertTrue(t.matrix[i][0]!! < t.matrix[i][1]!!); assertTrue(t.matrix[i][1]!! < t.matrix[i][2]!!) }
        // Endwert-Anteil gleich Barwert des Endwerts durch Barwert aller Cashflows
        val k = Bewertungsmodelle.dcfKern(100.0, 0.0, 10.0, 2.5)
        assertEquals(k.ende / (k.summe + k.ende) * 100.0, t.endwertAnteil, 1e-9)
        assertTrue(t.endwertAnteil in 30.0..70.0)
        // Exit-FCF-Vielfaches: (1 plus 2,5 %) durch (10 % minus 2,5 %) gleich 13,6667
        assertEquals(1.025 / 0.075, t.exitFcf, 1e-9)
        // Exit-KGV: Vielfaches mal Cashflow durch Gewinn je Aktie auf derselben Basis (Mittel der drei Jahre, 12 000 durch 100 Aktien gleich 120; der laufende
        // Gewinn gilt nur, wo der Cashflow laufend ist): 13,6667 mal 100 durch 120 gleich 11,39
        assertEquals(1.025 / 0.075 * 100.0 / 120.0, t.exitKgv!!, 1e-6)
        // Kosten 10 minus Endwachstum 2,5 gleich 7,5, kleinster Abstand der Matrix 9 minus 3 gleich 6
        assertEquals(7.5, t.abstand, 1e-9)
        assertEquals(6.0, t.abstandMin, 1e-9)
        assertFalse(t.abstandWarnung)
    }

    @Test fun dcfWarntBeiAbstandUnterDreiPunkten() {
        assertTrue(Bewertungsmodelle090.abstandWarnung(5.5, 3.0))
        assertFalse(Bewertungsmodelle090.abstandWarnung(6.0, 3.0))
        assertFalse(Bewertungsmodelle090.abstandWarnung(10.0, 2.5))
        // Banken haben kein DCF und keine Transparenz
        assertNull(Bewertungsmodelle090.dcfTransparenz(bank()))
    }

    @Test fun exitKgvVergleichtMittelMitMittelNichtMitDemGewinnVonHeute() {
        // Ein Anteil je Aktie. Cashflow 2, 4 und laufend 12 (Mittel 6), Gewinn 3, 6 und laufend 15 (Kurs 150 durch KGV 10, Mittel 8).
        // Endwertvielfaches (1 plus 2,5 %) durch (10 % minus 2,5 %) gleich 13,6667. Exit-KGV 13,6667 mal 6 durch 8 gleich 10,25.
        // Der Gewinn von heute allein (15) gaebe 13,6667 mal 6 durch 15 gleich 5,47: Mittelwert gegen Spitzenwert, der Fehler vor 0.90.
        val cf = listOf(2.0, 4.0, 9.0)
        val gew = listOf(3.0, 6.0, 9.0)
        val ebit = listOf(90.0, 190.0, 290.0)
        val j = listOf("2023-12-31", "2024-12-31", "2025-12-31").mapIndexed { i, d ->
            Qualitaet.Jahr(
                d, nettogewinn = gew[i], freierCashflow = cf[i], aktien = 1.0, ebit = ebit[i], abschreibungen = 10.0, gesamtschulden = 400.0, kasse = 100.0,
                freierCashflowLaufend = if (i == 2) 12.0 else null,
            )
        }
        val e = normal(j, kurs = 150.0, kgv = 10.0, aktien = 1.0)
        val t = Bewertungsmodelle090.dcfTransparenz(e)!!
        val mult = 1.025 / 0.075
        assertEquals(mult * 6.0 / 8.0, t.exitKgv!!, 1e-9)
        assertTrue(t.exitKgv!! > mult * 6.0 / 15.0 + 1.0)
        // EBITDA 100, 200, 300 gleich Mittel 200 (nicht das letzte Jahr 300); Endwert der Aktionaere mal F plus Nettoschulden 300 durch EBITDA 200 mal F
        val f = Bewertungsmodelle.dcfKern(6.0, Bewertungsmodelle.wachstum(e)!!, 10.0, 2.5).faktor
        assertEquals((mult * 6.0 * f + 300.0) / (200.0 * f), t.exitEvEbitda!!, 1e-6)
        // Ohne Gewinn in einem Jahr des Cashflows kein Exit-KGV, nie ein Vergleich mit dem Gewinn von heute
        val ohne = j.mapIndexed { i, x -> if (i == 0) x.copy(nettogewinn = null) else x }
        assertNull(Bewertungsmodelle090.dcfTransparenz(normal(ohne, kurs = 150.0, kgv = 10.0, aktien = 1.0))?.exitKgv)
    }

    @Test fun exitEvEbitdaMitSchuldenUndEbitda() {
        // EBITDA 300 (EBIT 250 plus 50), Schulden 400, Kasse 100. Cashflow und EBITDA wachsen in zehn Jahren um denselben Faktor F (Wachstum 0, dann abklingend
        // auf 2,5 %). Endwert der Aktionaere im Jahr zehn: 13,6667 mal 100 je Aktie mal 100 Aktien mal F, plus Nettoschulden 300, durch EBITDA 300 mal F
        val j = dcfJahre().map { it.copy(ebit = 250.0, abschreibungen = 50.0, gesamtschulden = 400.0, kasse = 100.0) }
        val t = Bewertungsmodelle090.dcfTransparenz(normal(j))!!
        val f = Bewertungsmodelle.dcfKern(100.0, 0.0, 10.0, 2.5).faktor
        assertTrue(f > 1.05 && f < 1.1)
        assertEquals((1.025 / 0.075 * 100.0 * 100.0 * f + 300.0) / (300.0 * f), t.exitEvEbitda!!, 1e-6)
        // Ohne EBIT kein Wert, nie eine Null
        assertNull(Bewertungsmodelle090.dcfTransparenz(normal(dcfJahre()))!!.exitEvEbitda)
    }

    @Test fun reinvestitionsrateUndImplizitesRone() {
        fun rone(fcf: Double, gewinn: Double): Bewertungsmodelle090.Reinvest {
            val j = listOf("2023-12-31", "2024-12-31", "2025-12-31").map { Qualitaet.Jahr(it, nettogewinn = gewinn, freierCashflow = fcf, aktien = 100.0) }
            return Bewertungsmodelle090.reinvest(normal(j), 2.5, 10.0)!!
        }
        // Rate 1 minus 60/100 gleich 0,4, RONE 2,5 durch 0,4 gleich 6,25 liegt unter den Kosten von 10
        val a = rone(60.0, 100.0)
        assertEquals(0.4, a.rate, 1e-12)
        assertEquals(6.25, a.rone!!, 1e-12)
        assertEquals(Bewertungsmodelle090.RoneHinweis.UNTER_KAPITALKOSTEN, a.hinweis)
        // Rate 0,03: RONE 83,3 liegt ueber 50
        assertEquals(Bewertungsmodelle090.RoneHinweis.ZU_HOCH, rone(97.0, 100.0).hinweis)
        // Rate 0,2: RONE 12,5, ueber den Kosten und unter 50: kein Hinweis
        val ok = rone(80.0, 100.0)
        assertEquals(12.5, ok.rone!!, 1e-12)
        assertEquals(Bewertungsmodelle090.RoneHinweis.OK, ok.hinweis)
        // FCF ueber dem Gewinn: Rate nicht positiv, kein RONE
        val keine = rone(120.0, 100.0)
        assertNull(keine.rone)
        assertEquals(Bewertungsmodelle090.RoneHinweis.KEINE_REINVESTITION, keine.hinweis)
        // Ohne Gewinn keine Aussage
        assertNull(Bewertungsmodelle090.reinvest(normal(listOf(Qualitaet.Jahr("2025-12-31", freierCashflow = 5.0))), 2.5, 10.0))
    }

    @Test fun szenarioBandbreiteUmFuenfPunkteWachstum() {
        val e = normal(dcfJahre())
        val s = Bewertungsmodelle090.szenario(e)!!
        assertEquals(Bewertungsmodelle.dcf(e).wertJeAktie!!, s.basis, 1e-9)
        // Baer: Wachstum 0 minus 5, Bulle: 0 plus 5, Endwachstum 2,5 und Satz 10 unveraendert
        val baer = Bewertungsmodelle.dcfKern(100.0, -5.0, 10.0, 2.5).let { it.summe + it.ende }
        val bulle = Bewertungsmodelle.dcfKern(100.0, 5.0, 10.0, 2.5).let { it.summe + it.ende }
        assertEquals(baer, s.baer, 1e-9)
        assertEquals(bulle, s.bulle, 1e-9)
        assertTrue(s.baer < s.basis && s.basis < s.bulle)
        // zaehlt nicht in die Spanne: kein Modell der Liste
        assertTrue(Bewertungsmodelle085.Modell.entries.none { it.name.contains("SZENARIO") })
    }

    // ---------------------------------------------------------------- Bank: Excess Return, Justified P/B, Buchwert ohne AOCI

    @Test fun excessReturnHandrechnung() {
        // Buchwert 100, Rendite 15 %, Kosten 10 %, Wachstum gleich Zins 2 %: Ueberrendite 5, Endwert 5 durch 0,08 gleich 62,5, Wert 162,5
        val r = Bewertungsmodelle090.excessReturn(bank())
        assertTrue(r.anwendbar)
        assertEquals(162.5, r.wertJeAktie!!, 1e-9)
        // Nur Banken
        assertFalse(Bewertungsmodelle090.excessReturn(normal(bankJahre())).anwendbar)
        // Rendite unter den Kosten: Wert unter dem Buchwert (Rendite 6 %: Ueberrendite minus 4, [0.90] ohne Wachstum: Endwert minus 40, Wert 60)
        assertEquals(60.0, Bewertungsmodelle090.excessReturn(bank(bankJahre(gewinn = 6.0))).wertJeAktie!!, 1e-9)
        // Das Wachstum liegt nie ueber 3 %, auch bei hohem Zins (Zins 5: Wachstum 3, Kosten 5 + 8 = 13, Endwert (15-13) durch 10 mal 100 = 20, Wert 120)
        assertEquals(120.0, Bewertungsmodelle090.excessReturn(bank(risikofrei = 5.0)).wertJeAktie!!, 1e-9)
    }

    @Test fun justifiedPbHandrechnung() {
        // Buchwert 50, Rendite 12 % (Gewinn 6), Ausschuettung 40 % (g 7,2 %, gedeckelt auf 4 %), Kosten 2 + 5 mal 1,4 gleich 9 %:
        // KBV (12 minus 4) durch (9 minus 4) gleich 1,6, Wert 80
        val j = bankJahre(gewinn = 6.0, ek = 50.0)
        val r = Bewertungsmodelle090.justifiedPb(bank(j, ausschuettung = 40.0, beta = 1.4))
        assertEquals(80.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        assertFalse(r.zaehlt)
        assertEquals(1.6, r.annahmen.first { it.art == Bewertungsmodelle085.Art.FAIRES_KBV }.wert, 1e-9)
        // Nachhaltiges Wachstum: ohne Quote und ohne Historie null
        assertEquals(4.0, Bewertungsmodelle090.nachhaltigesWachstum(12.0, 0.4, null, 9.0), 1e-12)
        assertEquals(2.0, Bewertungsmodelle090.nachhaltigesWachstum(10.0, 0.8, null, 9.0), 1e-12)
        assertEquals(0.0, Bewertungsmodelle090.nachhaltigesWachstum(10.0, null, null, 9.0), 1e-12)
    }

    @Test fun buchwertOhneAociHandrechnung() {
        // Eigenkapital der Stammaktionaere 1000, AOCI minus 100: bereinigt 1100. Gewinn 110: Rendite 10 %. Ausschuettung 20 % (g 8 %, gedeckelt 4 %), Kosten 9 %:
        // (10 minus 4) durch (9 minus 4) mal 1100 durch 10 Aktien gleich 132
        val j = bankJahre(gewinn = 110.0, ek = 1000.0) { it.copy(eigenkapitalStamm = 1000.0, aoci = -100.0, nettogewinnStamm = 110.0) }
        val r = Bewertungsmodelle090.buchwertOhneAoci(bank(j, ausschuettung = 20.0, beta = 1.4, aktien = 10.0))
        assertEquals(132.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        // Ohne das Feld kein Wert und der Grund steht da, keine Null
        val ohne = Bewertungsmodelle090.buchwertOhneAoci(bank(bankJahre { it.copy(eigenkapitalStamm = 1000.0) }, aktien = 10.0))
        assertFalse(ohne.anwendbar)
        assertNull(ohne.wertJeAktie)
        assertEquals(Bewertungsmodelle085.Grund.KEIN_AOCI, ohne.grund)
    }

    @Test fun excessReturnErsetztDasResidualeinkommenInDerSpanne() {
        val e = bank()
        val basis = Bewertungsmodelle.alle(e)
        val stand = Bewertungsmodelle085.alle(e)
        assertTrue(stand.modelle.first { it.modell == Bewertungsmodelle085.Modell.EXCESS_RETURN }.zaehlt)
        val ers = Bewertungsmodelle085.ersetzt(stand, Gattung.BANK)
        assertEquals(setOf(Bewertungsmodelle.Modell.RESIDUAL), ers)
        assertTrue(Bewertungsmodelle085.zaehlendeBasis(basis, stand, Gattung.BANK).none { it.modell == Bewertungsmodelle.Modell.RESIDUAL })
        // Der Excess-Return-Wert steht in der Spanne, der des Residualeinkommens nicht
        val werte = Bewertungsmodelle085.kombinierteWerte(basis, stand, Gattung.BANK)
        assertTrue(werte.any { kotlin.math.abs(it - 162.5) < 1e-9 })
        val resWert = basis.first { it.modell == Bewertungsmodelle.Modell.RESIDUAL }.wertJeAktie!!
        assertTrue(werte.none { kotlin.math.abs(it - resWert) < 1e-9 })
        // Normale Aktien: nichts ersetzt
        assertTrue(Bewertungsmodelle085.ersetzt(Bewertungsmodelle085.alle(normal(dcfJahre())), Gattung.NORMAL).isEmpty())
    }

    @Test fun bankFalleErkenntDenExcessReturnAlsBilanzModell() {
        // Der Excess-Return-Wert 162 liegt ueber dem Kurs 100: die Bilanz sagt guenstig, also keine Bankfalle. Ohne den Wert gaelte die Bank als ohne Bilanzmodell
        val basisOhneResidual = Bewertungsmodelle.alle(bank(kurs = 100.0)).filter { it.modell != Bewertungsmodelle.Modell.RESIDUAL }
        val mit = Bewertungsmodelle.gesamt(basisOhneResidual, 100.0, zusatzWerte = listOf(162.5, 150.0, 140.0, 130.0), bilanzModell = 162.5)
        val ohne = Bewertungsmodelle.gesamt(basisOhneResidual, 100.0, zusatzWerte = listOf(162.5, 150.0, 140.0, 130.0))
        assertNotNull(mit)
        assertFalse(mit!!.bankOhneBilanz)
        assertTrue(ohne!!.bankOhneBilanz)
    }

    @Test fun bankKennzahlenPtbvRotcePpnr() {
        // Boersenwert 3 mal 100 gleich 300, Tangible Book Value 100, Gewinn der Stammaktionaere 20: P/TBV 3, ROTCE 20 %.
        // PPNR gleich Vorsteuergewinn 28 plus Kreditvorsorge 7 gleich 35: P/PPNR 300 durch 35 gleich 8,571
        val j = bankJahre { it.copy(sachBuchwert = 100.0, nettogewinnStamm = 20.0, vorsteuergewinn = 28.0, kreditvorsorge = 7.0) }
        val b = Bewertungsmodelle090.bankKennzahlen(bank(j, kurs = 3.0, aktien = 100.0))!!
        assertEquals(3.0, b.ptbv!!, 1e-9)
        assertEquals(20.0, b.rotce!!, 1e-9)
        assertEquals(300.0 / 35.0, b.pPpnr!!, 1e-9)
        assertEquals(10.0, b.kapitalkosten, 1e-9)
        // Ohne Kreditvorsorge (Versicherer) kein P/PPNR, ohne TBV weder P/TBV noch ROTCE
        val ohneVorsorge = bankJahre { it.copy(sachBuchwert = 100.0, nettogewinnStamm = 20.0, vorsteuergewinn = 28.0) }
        assertNull(Bewertungsmodelle090.bankKennzahlen(bank(ohneVorsorge, kurs = 3.0, aktien = 100.0))!!.pPpnr)
        assertNull(Bewertungsmodelle090.bankKennzahlen(bank()))
        // Normale Aktien haben sie nicht
        assertNull(Bewertungsmodelle090.bankKennzahlen(normal(j)))
    }

    // ---------------------------------------------------------------- Kiyohara, Capex-Vielfaches

    @Test fun kiyoharaNetCashUndCnper() {
        // Umlaufvermoegen 500, Wertpapiere 200 (70 % gleich 140), Verbindlichkeiten 400: Net Cash 240. Boersenwert 6 mal 100 gleich 600: Quote 0,4.
        // Gewinn je Aktie 6 durch KGV 15 gleich 0,4, Gewinn 40: CNPER (600 minus 240) durch 40 gleich 9
        val j = listOf(Qualitaet.Jahr("2025-12-31", umlaufvermoegen = 500.0, wertpapiere = 200.0, verbindlichkeiten = 400.0, nettogewinn = 40.0, aktien = 100.0))
        val k = Bewertungsmodelle090.kiyohara(normal(j, kurs = 6.0, kgv = 15.0))!!
        assertEquals(240.0, k.netCash, 1e-9)
        assertEquals(0.4, k.quote, 1e-9)
        assertEquals(9.0, k.cnper!!, 1e-9)
        assertTrue(k.mitWertpapieren)
        // Ohne Wertpapierfeld: nur Umlaufvermoegen minus Verbindlichkeiten, die Zeile sagt es
        val ohne = Bewertungsmodelle090.kiyohara(normal(j.map { it.copy(wertpapiere = null) }, kurs = 6.0, kgv = 15.0))!!
        assertEquals(100.0, ohne.netCash, 1e-9)
        assertFalse(ohne.mitWertpapieren)
        // Negativer Net Cash: Quote negativ, kein CNPER
        val minus = Bewertungsmodelle090.kiyohara(normal(j.map { it.copy(umlaufvermoegen = 100.0, wertpapiere = null) }, kurs = 6.0, kgv = 15.0))!!
        assertEquals(-300.0, minus.netCash, 1e-9)
        assertNull(minus.cnper)
        // Ohne Umlaufvermoegen oder Verbindlichkeiten kein Wert, nie eine Null
        assertNull(Bewertungsmodelle090.kiyohara(normal(j.map { it.copy(umlaufvermoegen = null) }, kurs = 6.0, kgv = 15.0)))
        // Banken: nie
        assertNull(Bewertungsmodelle090.kiyohara(bank(j)))
    }

    @Test fun evEbitdaCapexNurBeiKapitalintensiven() {
        // Boersenwert 8 mal 100 gleich 800, Schulden 300, Kasse 100: Unternehmenswert 1000. EBITDA 150 plus 50 gleich 200, Capex 80: 1000 durch 120 gleich 8,333
        val j = listOf(Qualitaet.Jahr("2025-12-31", ebit = 150.0, abschreibungen = 50.0, capex = -80.0, aktien = 100.0))
        val c = Bewertungsmodelle090.evEbitdaCapex(normal(j, kurs = 8.0, sektor = "Utilities", kasse = 100.0, schulden = 300.0))!!
        assertEquals(1000.0 / 120.0, c.evEbitdaCapex, 1e-9)
        assertEquals(5.0, c.evEbitda, 1e-9)
        assertEquals(40.0, c.capexAnteil, 1e-9)
        // Technologie ist nicht kapitalintensiv
        assertNull(Bewertungsmodelle090.evEbitdaCapex(normal(j, kurs = 8.0, sektor = "Technology", kasse = 100.0, schulden = 300.0)))
        assertTrue(Bewertungsmodelle090.kapitalintensiv("Communication Services", "Telecom Services"))
        assertTrue(Bewertungsmodelle090.kapitalintensiv("Industrials", "Machinery"))
        assertFalse(Bewertungsmodelle090.kapitalintensiv("Consumer Defensive", "Beverages"))
        // Capex gleich EBITDA: kein Nenner
        assertNull(Bewertungsmodelle090.evEbitdaCapex(normal(j.map { it.copy(capex = -200.0) }, kurs = 8.0, sektor = "Utilities", kasse = 100.0, schulden = 300.0)))
    }

    // ---------------------------------------------------------------- Bazin, Rankia

    private fun dividendenJahre(vararg d: Double) = d.mapIndexed { i, x -> Qualitaet.Jahr("${2021 + i}-12-31", dividenden = x, aktien = 100.0, nettogewinn = 500.0) }

    @Test fun bazinPreisdach() {
        // Dividende je Aktie 1,0, 1,2, 1,4 (Mittel 1,2): bei 6 % gleich 20, bei 5 % gleich 24
        val j = dividendenJahre(100.0, 120.0, 140.0)
        assertEquals(20.0, Bewertungsmodelle090.bazin(normal(j)).wertJeAktie!!, 1e-9)
        assertEquals(24.0, Bewertungsmodelle090.bazin(normal(j, bazin = 5.0)).wertJeAktie!!, 1e-9)
        assertTrue(Bewertungsmodelle090.bazin(normal(j)).nebenwert)
        // Mehr als fuenf Jahre: nur die letzten fuenf (Mittel von 1,2 bis 2,0 gleich 1,6)
        val lang = dividendenJahre(50.0, 100.0, 120.0, 140.0, 160.0, 180.0, 200.0)
        assertEquals(160.0 / 100.0 / 0.06, Bewertungsmodelle090.bazin(normal(lang)).wertJeAktie!!, 1e-9)
        // Weniger als drei Jahre oder keine Dividende: kein Wert
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE, Bewertungsmodelle090.bazin(normal(dividendenJahre(100.0, 120.0))).grund)
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DIVIDENDE, Bewertungsmodelle090.bazin(normal(dividendenJahre(0.0, 0.0, 0.0))).grund)
    }

    @Test fun rankiaHalbwachstumHandrechnung() {
        // Gewinn 2, halbes Wachstum 5 %, KGV 15, Kosten 9 %: 2 mal 1,05^10 mal 15 durch 1,09^10 gleich 20,64
        val hand = 2.0 * 1.05.pow(10) * 15.0 / 1.09.pow(10)
        assertEquals(20.64, hand, 0.005)
        // Mit Daten: Gewinn je Aktie 2 (Kurs 40 durch KGV 20), Gewinne wachsen jedes Jahr um 10 %, Kurs zu jedem Stichtag 15 mal Gewinn
        val ni = listOf(1.1.pow(-3), 1.1.pow(-2), 1.1.pow(-1), 1.0).map { it * 200.0 }
        val enden = listOf("2022-12-31", "2023-12-31", "2024-12-31", "2025-12-31")
        val j = enden.mapIndexed { i, d -> Qualitaet.Jahr(d, nettogewinn = ni[i], aktien = 100.0) }
        val kurse = enden.mapIndexed { i, d -> Candle(tag(d), 0.0, 0.0, 0.0, 15.0 * ni[i] / 100.0) }
        val e = normal(j, kurs = 40.0, kgv = 20.0, kurse = kurse)
        val r = Bewertungsmodelle090.rankia(e)
        assertTrue(r.anwendbar)
        val g = Bewertungsmodelle.wachstum(j)!!
        val kosten = Kapitalkosten.eigenkapital(e)
        assertEquals(10.0, g, 0.3)
        assertEquals(2.0 * (1.0 + g / 200.0).pow(10) * 15.0 / (1.0 + kosten / 100.0).pow(10), r.wertJeAktie!!, 1e-6)
        assertTrue(r.nebenwert)
        // Ohne Kursverlauf kein Wert
        assertFalse(Bewertungsmodelle090.rankia(normal(j, kurs = 40.0, kgv = 20.0)).anwendbar)
    }

    // ---------------------------------------------------------------- EV/EBITDA-Historie, Leasing

    private fun ebitdaJahre(vararg enden: String) = enden.map { Qualitaet.Jahr(it, ebit = 200.0, abschreibungen = 50.0, gesamtschulden = 500.0, kasse = 100.0, aktien = 100.0, nettogewinn = 100.0) }

    // Kurs 16 an jedem Stichtag: Unternehmenswert 16 mal 100 plus 500 minus 100 gleich 2000, durch EBITDA 250 gleich 8
    private fun kurse16(vararg enden: String) = enden.map { Candle(tag(it), 16.0, 16.0, 16.0, 16.0) }

    @Test fun evEbitdaHistorieHandrechnung() {
        val enden = arrayOf("2022-12-31", "2023-12-31", "2024-12-31", "2025-12-31")
        val e = normal(ebitdaJahre(*enden), kurs = 20.0, kurse = kurse16(*enden), kasse = 100.0, schulden = 500.0)
        val r = Bewertungsmodelle090.evEbitdaHistorie(e)
        assertTrue(r.anwendbar)
        // Median 8 mal EBITDA heute 250 minus Schulden 500 plus Kasse 100, durch 100 Aktien gleich 16
        assertEquals(16.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.zaehlt)
        assertEquals(8.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.EV_EBITDA }.wert, 1e-9)
        // Aus Jahresabschluessen: Schulden enthalten Leasing
        assertEquals(1.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.LEASING }.wert, 1e-9)
        // Banken rechnen kein EV-Modell
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090.evEbitdaHistorie(bank()).grund)
        // Weniger als vier Stichtage: kein Wert
        val drei = normal(ebitdaJahre(*enden.drop(1).toTypedArray()), kurs = 20.0, kurse = kurse16(*enden), kasse = 100.0, schulden = 500.0)
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_STICHTAGE, Bewertungsmodelle090.evEbitdaHistorie(drei).grund)
    }

    @Test fun leasingStichtageVor2019ZaehlenBeiYahooNichtAberBeiSec() {
        val alt = arrayOf("2017-12-31", "2018-12-31", "2019-12-31", "2020-12-31", "2021-12-31")
        // Jahresabschluesse: nur 2019, 2020 und 2021 zaehlen (drei Stichtage, zu wenig)
        val jahre = normal(ebitdaJahre(*alt), kurs = 20.0, kurse = kurse16(*alt), kasse = 100.0, schulden = 500.0)
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_STICHTAGE, Bewertungsmodelle090.evEbitdaHistorie(jahre).grund)
        // SEC-Reihen (Schulden ohne Leasing) zaehlen mit allen Stichtagen
        val basen = alt.map { Historie078.Basis(Historie078.datum(it)!!, 2.0, 1000.0, 100.0, 250.0, 100.0, 500.0, 100.0) }
        val sec = Bewertungsmodelle090.evEbitdaHistorie(normal(ebitdaJahre(*alt), kurs = 20.0, kurse = kurse16(*alt), kasse = 100.0, schulden = 500.0, basen = basen, sec = true))
        assertTrue(sec.anwendbar)
        assertEquals(5.0, sec.annahmen.first { it.art == Bewertungsmodelle085.Art.JAHRE }.wert, 1e-9)
        assertEquals(0.0, sec.annahmen.first { it.art == Bewertungsmodelle085.Art.LEASING }.wert, 1e-9)
        // Dasselbe im EV/EBIT-Modell der Basis: Stichtage vor 2019 zaehlen nicht (von vier Jahren bleiben zwei, das Modell braucht drei)
        val vier = arrayOf("2017-12-31", "2018-12-31", "2019-12-31", "2020-12-31")
        val evEbit = Bewertungsmodelle.evEbitHistorie(normal(ebitdaJahre(*vier), kurs = 20.0, kurse = kurse16(*vier), kasse = 100.0, schulden = 500.0))
        assertEquals(Bewertungsmodelle.Grund.ZU_WENIG_JAHRE, evEbit.grund)
        // ab 2019 gerechnet: drei Jahre reichen, die Annahmenzeile nennt das Leasing
        val ab19 = arrayOf("2019-12-31", "2020-12-31", "2021-12-31")
        val ok = Bewertungsmodelle.evEbitHistorie(normal(ebitdaJahre(*ab19), kurs = 20.0, kurse = kurse16(*ab19), kasse = 100.0, schulden = 500.0))
        assertTrue(ok.anwendbar)
        assertEquals(1.0, ok.annahmen.first { it.art == Bewertungsmodelle.Art.LEASING }.wert, 1e-9)
    }

    // ---------------------------------------------------------------- Yahoo-Felder

    private fun reihe(typ: String, vararg punkte: Pair<String, Double>): String {
        val werte = punkte.joinToString(",") { "{\"asOfDate\":\"${it.first}\",\"reportedValue\":{\"raw\":${it.second}}}" }
        return "{\"meta\":{\"type\":[\"$typ\"]},\"$typ\":[$werte]}"
    }

    private fun antwort(vararg reihen: String) = "{\"timeseries\":{\"result\":[${reihen.joinToString(",")}],\"error\":null}}"

    @Test fun yahooFelderDerBankUndWertpapiere() {
        val j = Qualitaet.lesen(antwort(
            reihe("annualCommonStockEquity", "2025-12-31" to 342_393.0), reihe("annualStockholdersEquity", "2025-12-31" to 362_438.0),
            reihe("annualTangibleBookValue", "2025-12-31" to 277_935.0), reihe("annualGainsLossesNotAffectingRetainedEarnings", "2025-12-31" to -4_290.0),
            reihe("annualNetIncomeCommonStockholders", "2025-12-31" to 55_681.0), reihe("annualPretaxIncome", "2025-12-31" to 72_595.0),
            reihe("annualCreditLossesProvision", "2025-12-31" to -14_240.0), reihe("annualProvisionForLoanLeaseAndOtherLosses", "2025-12-31" to 14_212.0),
            reihe("annualAvailableForSaleSecurities", "2025-12-31" to 11.0), reihe("annualInvestmentsAndAdvances", "2025-12-31" to 99.0),
        )).single()
        // Eigenkapital der Stammaktionaere hat Vorrang vor dem gesamten Eigenkapital (Vorzugsaktien)
        assertEquals(342_393.0, j.eigenkapitalStamm!!, 1e-9)
        assertEquals(277_935.0, j.sachBuchwert!!, 1e-9)
        assertEquals(-4_290.0, j.aoci!!, 1e-9)
        assertEquals(55_681.0, j.nettogewinnStamm!!, 1e-9)
        assertEquals(72_595.0, j.vorsteuergewinn!!, 1e-9)
        // CreditLossesProvision ist negativ, wenn es Aufwand ist: Aufwand positiv gespeichert
        assertEquals(14_240.0, j.kreditvorsorge!!, 1e-9)
        // Wertpapiere: AvailableForSaleSecurities vor InvestmentsAndAdvances
        assertEquals(11.0, j.wertpapiere!!, 1e-9)
        val ersatz = Qualitaet.lesen(antwort(
            reihe("annualStockholdersEquity", "2025-12-31" to 5.0), reihe("annualProvisionForLoanLeaseAndOtherLosses", "2025-12-31" to 7.0),
            reihe("annualInvestmentinFinancialAssets", "2025-12-31" to 3.0), reihe("annualInvestmentsAndAdvances", "2025-12-31" to 9.0),
        )).single()
        assertEquals(5.0, ersatz.eigenkapitalStamm!!, 1e-9)
        assertEquals(7.0, ersatz.kreditvorsorge!!, 1e-9)
        assertEquals(3.0, ersatz.wertpapiere!!, 1e-9)
        // Felder, die fehlen, bleiben null
        val leer = Qualitaet.lesen(antwort(reihe("annualNetIncome", "2025-12-31" to 1.0))).single()
        assertNull(leer.aoci); assertNull(leer.wertpapiere); assertNull(leer.sachBuchwert); assertNull(leer.kreditvorsorge)
        assertTrue(Qualitaet.FELDER.containsAll(listOf("annualTangibleBookValue", "annualGainsLossesNotAffectingRetainedEarnings", "annualCreditLossesProvision", "annualAvailableForSaleSecurities")))
    }

    // ---------------------------------------------------------------- Texte und Gesamtanbindung

    @Test fun texteInBeidenSprachenUndOhneVerbotenesZeichen() {
        assertEquals(Bewertung090Texte.schluessel(true), Bewertung090Texte.schluessel(false))
        val de = Bewertung090Texte.schluessel(true)
        for (m in Bewertungsmodelle090.modelle(normal(dcfJahre())).map { it.modell }.distinct()) {
            for (p in listOf("m.", "e.", "r.", "q.")) assertTrue("$p${m.name}", "$p${m.name}" in de)
            if (m in Bewertungsmodelle090.NEBENWERTE) assertTrue("ni.${m.name}", "ni.${m.name}" in de)
        }
        for (a in listOf("BUCHWERT_JE_AKTIE", "BUCHWERT_BEREINIGT", "AOCI_JE_AKTIE", "UEBERRENDITE_JE_AKTIE", "EK_RENDITE", "FAIRES_KBV", "EV_EBITDA", "KGV", "GEWINN_JE_AKTIE", "ZIELRENDITE", "LEASING")) {
            assertTrue("a.$a", "a.$a" in de)
            Bewertungsmodelle085.Art.valueOf(a)
        }
        for (g in listOf("KEIN_AOCI", "KEIN_EBITDA", "ZU_WENIG_STICHTAGE")) assertTrue("g.$g", "g.$g" in de)
        for (de2 in listOf(true, false)) for (k in Bewertung090Texte.schluessel(de2)) {
            val t = Bewertung090Texte.text(de2, k)
            assertTrue(k, t.isNotBlank())
            assertFalse("$k: Semikolon", t.contains(';'))
            assertFalse("$k: Gedankenstrich", t.contains('—') || t.contains(" – "))
            assertFalse("$k: Emoji", t.any { it.code in 0x1F300..0x1FAFF })
        }
    }

    @Test fun neueModelleStehenInDerListeUndNebenwerteZaehlenNicht() {
        val stand = Bewertungsmodelle085.alle(bank())
        val namen = stand.modelle.map { it.modell }
        for (m in listOf("EXCESS_RETURN", "EV_EBITDA_HISTORIE", "JUSTIFIED_PB", "BV_OHNE_AOCI", "BAZIN", "RANKIA")) assertTrue(m, namen.any { it.name == m })
        for (m in Bewertungsmodelle090.NEBENWERTE) assertFalse(m.gesamt)
        assertTrue(Bewertungsmodelle085.Modell.EXCESS_RETURN.gesamt)
        assertTrue(Bewertungsmodelle085.Modell.EV_EBITDA_HISTORIE.gesamt)
        // Justified P/B der Bank hat einen Wert, zaehlt aber nicht: nicht in den Werten der Spanne
        val jp = stand.modelle.first { it.modell == Bewertungsmodelle085.Modell.JUSTIFIED_PB }
        assertTrue(jp.anwendbar)
        assertTrue(Bewertungsmodelle085.werte(stand).none { kotlin.math.abs(it - jp.wertJeAktie!!) < 1e-9 })
        // Der Zusatz der Bank hat keine DCF-Zeilen, aber Kennzahlen, wenn Felder da sind
        assertNull(stand.zusatz.dcf)
        assertNull(stand.zusatz.szenario)
    }

    @Test fun gesperrteJeAktieZahlenGebenKeineZeilen() {
        val e = normal(dcfJahre()).let {
            Bewertungsmodelle.Eingabe(
                gattung = it.gattung, kurs = it.kurs, kgv = it.kgv, verlust = false, jahre = it.jahre, aktien = it.aktien, kasse = null, schulden = null, ekRendite = null,
                buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 5.0, anleihezins = null, lynch = null,
                jeAktieGesperrt = true,
            )
        }
        assertTrue(Bewertungsmodelle090.zusatz(e).leer)
        assertTrue(Bewertungsmodelle085.alle(e).modelle.none { it.anwendbar })
    }
}
