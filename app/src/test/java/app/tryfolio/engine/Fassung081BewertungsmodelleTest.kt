package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.engine.Bewertungsmodelle.Grund
import app.tryfolio.engine.Bewertungsmodelle.Modell
import app.tryfolio.i18n.BewertungsmodelleTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Bewertung nach Modellen: je Modell eine von Hand gerechnete Zahl, Randfaelle (Verlust, keine Dividende, Bank, REIT),
// Gesamtspanne und Texte in beiden Sprachen.
class Fassung081BewertungsmodelleTest {

    private fun jahr(
        ende: String, netto: Double? = null, bilanzsumme: Double? = null, verbindlichkeiten: Double? = null, aktien: Double? = 100.0,
        umsatz: Double? = null, ebit: Double? = null, steuersatz: Double? = null, fcf: Double? = null, eps: Double? = null,
        umlauf: Double? = null, schulden: Double? = null, kasse: Double? = null,
    ) = Qualitaet.Jahr(
        ende = ende, nettogewinn = netto, bilanzsumme = bilanzsumme, verbindlichkeiten = verbindlichkeiten, aktien = aktien, umsatz = umsatz,
        ebit = ebit, steuersatz = steuersatz, freierCashflow = fcf, gewinnJeAktie = eps, umlaufvermoegen = umlauf, gesamtschulden = schulden, kasse = kasse,
    )

    // Gewinne 100, 110, 121: Wachstum genau 10 % pro Jahr. Eigenkapital 400 (1000 minus 600), 100 Aktien, Buchwert 4 je Aktie.
    private fun jahreWachstum() = listOf(
        jahr("2021-12-31", netto = 100.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0),
        jahr("2022-12-31", netto = 110.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0),
        jahr("2023-12-31", netto = 121.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0),
    )

    private fun eingabe(
        jahre: List<Qualitaet.Jahr> = jahreWachstum(), gattung: Gattung = Gattung.NORMAL, kurs: Double? = 100.0, kgv: Double? = 20.0,
        verlust: Boolean = false, aktien: Double? = 100.0, kasse: Double? = null, schulden: Double? = null, ekRendite: Double? = null,
        dividende: Double = 0.0, ausschuettung: Double = 0.0, dividende5J: Double = 0.0, beta: Double? = null, risikofrei: Double = 2.0,
        anleihe: Double? = 3.0, lynch: LynchTyp.Ergebnis? = null, kurse: List<Candle> = emptyList(), brancheKgv: Double? = null,
    ) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = kurs, kgv = kgv, verlust = verlust, jahre = jahre, aktien = aktien, kasse = kasse, schulden = schulden,
        ekRendite = ekRendite, buchwertJeAktie = null, dividendenrendite = dividende, ausschuettung = ausschuettung,
        dividendenrendite5J = dividende5J, beta = beta, risikofrei = risikofrei, anleihezins = anleihe, lynch = lynch,
        kursHistorie = kurse, brancheKgv = brancheKgv,
    )

    private fun kerze(tag: String, close: Double) = Candle(LocalDate.parse(tag).toEpochDay() * 86_400_000L, close, close, close, close)

    private fun lynch(typ: LynchTyp.Typ, wachstum: Double?, dividende: Double = 0.0) =
        LynchTyp.Ergebnis(typ, LynchTyp.Grund.GEWINNWACHSTUM, wachstum, null, dividende, null, null)

    private fun wert(e: Bewertungsmodelle.Ergebnis): Double = requireNotNull(e.wertJeAktie)

    @Test fun kosten_wachstum_und_gattung() {
        assertEquals(7.0, Bewertungsmodelle.eigenkapitalkosten(2.0, 1.0), 1e-9)
        assertEquals(11.0, Bewertungsmodelle.eigenkapitalkosten(4.0, 1.4), 1e-9)
        // Beta wird auf 1,6 begrenzt, die Kosten auf 14 %
        assertEquals(15.0, Bewertungsmodelle.eigenkapitalkosten(10.0, 2.0), 1e-9)
        // ohne Beta gilt 1, niedrige Zinsen heben auf den Mindestwert
        assertEquals(7.0, Bewertungsmodelle.eigenkapitalkosten(0.0, null), 1e-9)
        assertEquals(10.0, Bewertungsmodelle.wachstum(jahreWachstum())!!, 1e-9)
        // zwei Jahre reichen nicht, ohne Umsatz kein Wachstum
        assertNull(Bewertungsmodelle.wachstum(jahreWachstum().take(2)))
        // Begrenzung auf 15 %
        assertEquals(15.0, Bewertungsmodelle.wachstum(listOf(jahr("2021-12-31", netto = 100.0), jahr("2022-12-31", netto = 200.0), jahr("2023-12-31", netto = 400.0)))!!, 1e-9)
        assertEquals(Gattung.BANK, Bewertungsmodelle.gattung("Financial Services", "Banks - Regional"))
        assertEquals(Gattung.REIT, Bewertungsmodelle.gattung("Real Estate", "REIT - Retail"))
        assertEquals(Gattung.NORMAL, Bewertungsmodelle.gattung("Real Estate", "Real Estate Services"))
        assertEquals(Gattung.NORMAL, Bewertungsmodelle.gattung("Financial Services", "Asset Management"))
    }

    @Test fun grahamZahl() {
        // Gewinn je Aktie 100 / 20 = 5, Buchwert 400 / 100 = 4: Wurzel aus 22,5 * 5 * 4 = Wurzel aus 450
        val e = Bewertungsmodelle.grahamZahl(eingabe())
        assertTrue(e.anwendbar)
        assertEquals(21.2132, wert(e), 1e-3)
    }

    @Test fun grahamFormel() {
        // 5 * (8,5 + 2 * 10) * 4,4 / (3 + 1) = 5 * 28,5 * 1,1
        val e = Bewertungsmodelle.grahamFormel(eingabe())
        assertEquals(156.75, wert(e), 1e-9)
        // ohne Anleihezins keine Rechnung
        val ohne = Bewertungsmodelle.grahamFormel(eingabe(anleihe = null))
        assertFalse(ohne.anwendbar)
        assertEquals(Grund.KEIN_ANLEIHEZINS, ohne.grund)
        // der Zins wird nach unten bei 1 % begrenzt: 5 * 28,5 * 4,4 / 1
        assertEquals(627.0, wert(Bewertungsmodelle.grahamFormel(eingabe(anleihe = -2.0))), 1e-9)
    }

    @Test fun ertragswert() {
        // [RM-4] Marge 10 %, Umsatz 1000, Steuer 20 %: Gewinn 80, durch den WACC 6,958416 % (Zins 2 %, Beta 1, Boersenwert 10 000, Schulden 100)
        // = 1149,687, plus Kasse 200, minus Schulden 100, durch 100 Aktien gleich 12,49687 (mit starren 8 % waren es 11,0)
        val j = (2021..2023).map { jahr("$it-12-31", umsatz = 1000.0, ebit = 100.0, steuersatz = 0.2) }
        val e = Bewertungsmodelle.ertragswert(eingabe(jahre = j, kasse = 200.0, schulden = 100.0))
        assertEquals(12.49687, wert(e), 1e-4)
        // ohne Kasse keine Angabe
        assertEquals(Grund.KEINE_DATEN, Bewertungsmodelle.ertragswert(eingabe(jahre = j)).grund)
    }

    @Test fun gordon() {
        // Dividende 100 * 3 % = 3, Kosten 7 %, Wachstum: das Kleinste aus Rendite mal Gewinnrest, 10 % Gewinnwachstum und 4 % ist 4: 3 * 1,04 / 0,03 = 104
        val e = Bewertungsmodelle.gordon(eingabe(dividende = 3.0, ausschuettung = 50.0, dividende5J = 2.5, ekRendite = 10.0))
        assertEquals(104.0, wert(e), 1e-9)
        // keine Dividende, keine stabile Dividende, zu hohe Ausschuettung
        assertEquals(Grund.KEINE_DIVIDENDE, Bewertungsmodelle.gordon(eingabe()).grund)
        assertEquals(Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle.gordon(eingabe(dividende = 3.0, ausschuettung = 50.0)).grund)
        assertEquals(Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle.gordon(eingabe(dividende = 3.0, ausschuettung = 95.0, dividende5J = 2.5)).grund)
        // ein Verlustjahr unter den letzten drei Gewinnen
        val verlust = jahreWachstum().dropLast(1) + jahr("2023-12-31", netto = -5.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0)
        assertEquals(Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle.gordon(eingabe(jahre = verlust, dividende = 3.0, ausschuettung = 50.0, dividende5J = 2.5)).grund)
    }

    @Test fun residualeinkommen() {
        // [RM-3] Eigenkapitalrendite im Mittel (25 + 27,5 + 30,25) / 3 = 27,5833 %, Kosten 7 %, Buchwert 4, keine Angabe zur Ausschuettung
        // (Standard 50 %, also 50 % Einbehalt): fuenf Jahre mit wachsendem Buchwert, danach abklingende Ueberrendite (0.90: omega 0,9,
        // vorher 0,7 mit 10,4866), von Hand nachgerechnet 14,2970
        val e = Bewertungsmodelle.residualeinkommen(eingabe())
        assertEquals(14.2970, wert(e), 1e-3)
        // Rendite unter den Kosten zieht unter den Buchwert
        val schwach = jahreWachstum().map { it.copy(nettogewinn = 12.0) }
        assertTrue(wert(Bewertungsmodelle.residualeinkommen(eingabe(jahre = schwach))) < 4.0)
        // ein tiefer Verlust ergibt keinen positiven Wert
        val tief = jahreWachstum().map { it.copy(nettogewinn = -400.0) }
        assertEquals(Grund.WERT_NEGATIV, Bewertungsmodelle.residualeinkommen(eingabe(jahre = tief)).grund)
    }

    @Test fun dcf() {
        // freier Cashflow 100 bei 100 Aktien = 1 je Aktie, Wachstum 10 %, Kosten 7 %, Dauerwachstum 2,5 %
        val j = jahreWachstum().map { it.copy(freierCashflow = 100.0) }
        assertEquals(35.446, wert(Bewertungsmodelle.dcf(eingabe(jahre = j))), 1e-3)
        // der laufende Cashflow ersetzt den des letzten Jahres
        val laufend = j.dropLast(1) + j.last().copy(freierCashflowLaufend = 400.0)
        assertTrue(wert(Bewertungsmodelle.dcf(eingabe(jahre = laufend))) > 35.446)
        // negativer Cashflow
        val minus = j.map { it.copy(freierCashflow = -100.0) }
        assertEquals(Grund.KEIN_CASHFLOW, Bewertungsmodelle.dcf(eingabe(jahre = minus)).grund)
        // ohne Cashflow-Angabe
        assertEquals(Grund.KEINE_DATEN, Bewertungsmodelle.dcf(eingabe()).grund)
    }

    @Test fun lynch() {
        // 5 * (15 + 2)
        val e = Bewertungsmodelle.lynch(eingabe(lynch = lynch(LynchTyp.Typ.STETIG, 15.0, 2.0)))
        assertEquals(85.0, wert(e), 1e-9)
        // Wachstum wird bei 25 % begrenzt: 5 * 25
        assertEquals(125.0, wert(Bewertungsmodelle.lynch(eingabe(lynch = lynch(LynchTyp.Typ.SCHNELL, 60.0)))), 1e-9)
        // Typen, bei denen das KGV-gegen-Wachstum nicht gilt
        assertEquals(Grund.LYNCH_ZYKLIKER, Bewertungsmodelle.lynch(eingabe(lynch = lynch(LynchTyp.Typ.ZYKLIKER, 15.0))).grund)
        assertEquals(Grund.LYNCH_TURNAROUND, Bewertungsmodelle.lynch(eingabe(lynch = lynch(LynchTyp.Typ.TURNAROUND, 15.0))).grund)
        assertEquals(Grund.LYNCH_SUBSTANZ, Bewertungsmodelle.lynch(eingabe(lynch = lynch(LynchTyp.Typ.SUBSTANZ, 15.0))).grund)
    }

    @Test fun kennzahlenGegenHistorie() {
        val kurse = listOf(kerze("2021-12-31", 40.0), kerze("2022-12-31", 75.0), kerze("2023-12-31", 90.0))
        // KGV 40/4 = 10, 75/5 = 15, 90/6 = 15: Median 15, Gewinn je Aktie heute 5: 75
        val kgv = (2021..2023).zip(listOf(4.0, 5.0, 6.0)).map { (y, g) -> jahr("$y-12-31", eps = g) }
        assertEquals(75.0, wert(Bewertungsmodelle.kgvHistorie(eingabe(jahre = kgv, kurse = kurse))), 1e-9)
        // ohne Kursverlauf, mit zwei Jahren
        assertEquals(Grund.KEINE_KURSHISTORIE, Bewertungsmodelle.kgvHistorie(eingabe(jahre = kgv)).grund)
        assertEquals(Grund.ZU_WENIG_JAHRE, Bewertungsmodelle.kgvHistorie(eingabe(jahre = kgv.drop(1), kurse = kurse)).grund)
        // KUV: Boersenwert 4000, 7500, 9000 durch Umsatz 1000 = 4, 7,5, 9; Median 7,5 mal 1000 / 100 Aktien
        val kuv = (2021..2023).map { jahr("$it-12-31", umsatz = 1000.0) }
        assertEquals(75.0, wert(Bewertungsmodelle.kuvHistorie(eingabe(jahre = kuv, kurse = kurse))), 1e-9)
        // EV/EBIT: (Boersenwert + 200 - 100) / 500 = 8,2, 15,2, 18,2; Median 15,2; (15,2 * 500 - 200 + 100) / 100
        val ev = (2021..2023).map { jahr("$it-12-31", ebit = 500.0, schulden = 200.0, kasse = 100.0) }
        assertEquals(75.0, wert(Bewertungsmodelle.evEbitHistorie(eingabe(jahre = ev, kurse = kurse))), 1e-9)
    }

    @Test fun brancheUndNetNet() {
        // 12 * 5
        assertEquals(60.0, wert(Bewertungsmodelle.kgvBranche(eingabe(brancheKgv = 12.0))), 1e-9)
        assertEquals(Grund.KEINE_BRANCHE, Bewertungsmodelle.kgvBranche(eingabe()).grund)
        // Umlaufvermoegen 800 minus Verbindlichkeiten 500 durch 100 Aktien
        val j = listOf(jahr("2023-12-31", umlauf = 800.0, verbindlichkeiten = 500.0))
        assertEquals(3.0, wert(Bewertungsmodelle.netNet(eingabe(jahre = j))), 1e-9)
        val nein = listOf(jahr("2023-12-31", umlauf = 400.0, verbindlichkeiten = 500.0))
        assertEquals(Grund.NETTO_UMLAUF_NEGATIV, Bewertungsmodelle.netNet(eingabe(jahre = nein)).grund)
    }

    @Test fun verlustGibtKeineGewinnmodelle() {
        val e = eingabe(verlust = true, kgv = null, brancheKgv = 12.0, lynch = lynch(LynchTyp.Typ.STETIG, 15.0))
        assertEquals(Grund.VERLUST, Bewertungsmodelle.grahamZahl(e).grund)
        assertEquals(Grund.VERLUST, Bewertungsmodelle.grahamFormel(e).grund)
        assertEquals(Grund.VERLUST, Bewertungsmodelle.lynch(e).grund)
        assertEquals(Grund.VERLUST, Bewertungsmodelle.kgvBranche(e).grund)
        // der Gewinn je Aktie kommt sonst aus dem letzten Jahr, wenn das KGV fehlt
        val ohneKgv = eingabe(kgv = null, jahre = listOf(jahr("2023-12-31", eps = 6.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0)))
        assertEquals(6.0, Bewertungsmodelle.gewinnJeAktie(ohneKgv)!!, 1e-9)
    }

    @Test fun bankUndReitNutzenNurPassendeModelle() {
        val bank = Bewertungsmodelle.alle(eingabe(gattung = Gattung.BANK, dividende = 3.0, ausschuettung = 40.0, dividende5J = 2.5, ekRendite = 10.0))
        assertEquals(Modell.entries.size, bank.size)
        val gestrichen = bank.filter { it.grund == Grund.BANK }.map { it.modell }.toSet()
        assertEquals(setOf(Modell.DCF, Modell.EPV, Modell.EV_EBIT_HISTORIE, Modell.KUV_HISTORIE, Modell.NETNET, Modell.KGV_BRANCHE, Modell.GRAHAM_FORMEL, Modell.GRAHAM_ZAHL), gestrichen)
        // Gerechnet wird es; ob der Wert zum Kurs der Testdaten passt, prueft die Plausibilitaet (UNPLAUSIBEL zaehlt als gerechnet)
        fun gerechnet(l: List<Bewertungsmodelle.Ergebnis>, m: Modell) = l.first { it.modell == m }.let { it.anwendbar || it.grund == Grund.UNPLAUSIBEL }
        assertTrue(gerechnet(bank, Modell.RESIDUAL))
        assertTrue(gerechnet(bank, Modell.GORDON))
        val reit = Bewertungsmodelle.alle(eingabe(gattung = Gattung.REIT))
        assertTrue(reit.filter { it.modell != Modell.DCF && it.modell != Modell.GORDON && it.modell != Modell.RESIDUAL }.all { it.grund == Grund.REIT })
        assertTrue(gerechnet(reit, Modell.RESIDUAL))
    }

    @Test fun alleGibtJeModellEinErgebnis() {
        val a = Bewertungsmodelle.alle(eingabe())
        assertEquals(Modell.entries, a.map { it.modell })
        // wer anwendbar ist, hat einen Wert, wer nicht, hat einen Grund
        assertTrue(a.all { if (it.anwendbar) it.wertJeAktie != null && it.grund == null else it.wertJeAktie == null && it.grund != null })
    }

    private fun erg(m: Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)

    @Test fun gesamtSpanne() {
        val l = listOf(erg(Modell.DCF, 100.0), erg(Modell.GRAHAM_ZAHL, 120.0), erg(Modell.EPV, 140.0), erg(Modell.GORDON, 160.0), erg(Modell.NETNET, 5.0))
        val g = Bewertungsmodelle.gesamt(l, 110.0)!!
        // Net-Net zaehlt nicht; Median 130, unteres Viertel 115, oberes 145
        assertEquals(4, g.anzahl)
        assertEquals(130.0, g.median, 1e-9)
        assertEquals(115.0, g.unten, 1e-9)
        assertEquals(145.0, g.oben, 1e-9)
        assertEquals(3, g.ueberKurs)
        assertEquals(Bewertungsmodelle.Lage.UNTER_SPANNE, g.lage)
        assertEquals(110.0 / 130.0 * 100.0 - 100.0, g.abstandMedian!!, 1e-9)
        assertEquals(100.0 - 110.0 / 130.0 * 100.0, g.sicherheitsmarge!!, 1e-9)
        assertEquals(30.0 / 130.0 * 100.0, g.streuung, 1e-9)
        assertEquals(Bewertungsmodelle.Lage.IN_SPANNE, Bewertungsmodelle.gesamt(l, 130.0)!!.lage)
        assertEquals(Bewertungsmodelle.Lage.UEBER_SPANNE, Bewertungsmodelle.gesamt(l, 200.0)!!.lage)
        // ohne Kurs keine Lage
        assertNull(Bewertungsmodelle.gesamt(l, null)!!.lage)
        // [0.90, dritte Runde] Ein Urteil braucht mindestens vier Modelle (zuvor drei, mit Minimum bis Maximum als Spanne): drei, zwei und eines reichen nicht.
        // Der Median der drei steht nur als Information (infoMedian)
        val drei = listOf(erg(Modell.DCF, 100.0), erg(Modell.EPV, 200.0), erg(Modell.GORDON, 150.0))
        assertNull(Bewertungsmodelle.gesamt(drei, 150.0))
        assertEquals(150.0, Bewertungsmodelle.infoMedian(Bewertungsmodelle.werte(drei))!!, 1e-9)
        assertNull(Bewertungsmodelle.gesamt(listOf(erg(Modell.DCF, 100.0), erg(Modell.EPV, 200.0)), 150.0))
        assertNull(Bewertungsmodelle.gesamt(listOf(erg(Modell.DCF, 100.0)), 90.0))
    }

    @Test fun urteilNachFestenRegeln() {
        val l = listOf(erg(Modell.DCF, 100.0), erg(Modell.GRAHAM_ZAHL, 120.0), erg(Modell.EPV, 140.0), erg(Modell.GORDON, 160.0))
        fun g(kurs: Double) = Bewertungsmodelle.gesamt(l, kurs)!!
        // Median 130 ist das Kursziel
        assertEquals(130.0, g(100.0).kursziel, 1e-9)
        // Sicherheitsmarge 1 - 90 / 130 = 30,8 %: Kaufen, unterbewertet
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(90.0).einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, g(90.0).einordnung)
        // genau 25 %: Kaufen; knapp darunter Halten
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(97.5).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(100.0).einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, g(100.0).einordnung)
        // Symmetrisch: Kurs bis 25 % ueber dem Median (Marge -25 %, Kurs 162,5) ist Halten, darueber Verkaufen
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(130.0).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(150.0).einstufung)
        // Kurs 162,5 liegt genau an der Grenze, aber ueber allen vier Modellwerten (Maximum 160): dann gilt Verkaufen
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(162.5).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.stufeFuer(-25.0))
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(163.0).einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, g(163.0).einordnung)
        // ohne Kurs kein Urteil, das Kursziel bleibt
        val ohne = Bewertungsmodelle.gesamt(l, null)!!
        assertNull(ohne.einstufung)
        assertNull(ohne.einordnung)
        assertEquals(130.0, ohne.kursziel, 1e-9)
        // Schwellen als Konstanten
        assertEquals(25.0, Bewertungsmodelle.KAUFEN_AB, 0.0)
        assertEquals(-25.0, Bewertungsmodelle.VERKAUFEN_UNTER, 0.0)
        assertEquals(-Bewertungsmodelle.KAUFEN_AB, Bewertungsmodelle.VERKAUFEN_UNTER, 0.0)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.stufeFuer(-25.0))
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, Bewertungsmodelle.stufeFuer(-25.01))
    }

    @Test fun waageVerschiebtSchwellen() {
        val l = listOf(erg(Modell.DCF, 100.0), erg(Modell.GRAHAM_ZAHL, 120.0), erg(Modell.EPV, 140.0), erg(Modell.GORDON, 160.0))
        fun g(kurs: Double, w: Int?) = Bewertungsmodelle.gesamt(l, kurs, w)!!
        // Marge 1 - 104 / 130 = 20 %: ohne Waage Halten, Waage +100 senkt Kaufen auf 15 %: Kaufen
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(104.0, null).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(104.0, 100).einstufung)
        assertEquals(15.0, g(104.0, 100).herleitung!!.kaufenAb, 1e-9)
        // Waage +60: Kaufen ab 19 %, Waage +40: Kaufen ab 21 %
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(104.0, 60).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(104.0, 40).einstufung)
        // Die Einordnung folgt der Einstufung: kein „fair bewertet“ neben „Kaufen“
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, g(104.0, null).einordnung)
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, g(104.0, 100).einordnung)
        // Marge -30 % (Kurs 169): die Waage senkt die Verkaufen-Schwelle nie (Runde 22), auch +100 bleibt Verkaufen und ueberbewertet
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(169.0, null).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(169.0, 100).einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, g(169.0, 100).einordnung)
        // Marge -20 % (Kurs 156): Waage -100 hebt Verkaufen unter -15 %: Verkaufen
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(156.0, null).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(156.0, -100).einstufung)
        // Wertfalle: Marge 50 % (Kurs 65), Waage -50 gibt hoechstens Halten, -49 noch Kaufen
        val falle = g(65.0, -50)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, falle.einstufung)
        assertTrue(falle.herleitung!!.falle)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, falle.herleitung!!.basis)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(65.0, -49).einstufung)
        // Rechenweg als Text: Zeilen in beiden Sprachen, Ergebnis am Ende vor der Einordnung
        for (de in listOf(true, false)) {
            val z = BewertungsmodelleTexte.herleitung(de, falle, "130", "65", "x", { "$it" }, { "$it" }, { "$it" })
            assertTrue(z.size >= 6)
            assertTrue(z.none { it.isBlank() || it.contains('{') })
            assertEquals(10, BewertungsmodelleTexte.grenzen(de) { "$it" }.size)
        }
        assertEquals("−50", BewertungsmodelleTexte.waageZahl(-50))
        assertEquals("+12", BewertungsmodelleTexte.waageZahl(12))
    }

    @Test fun abstandZumKurs() {
        assertEquals(25.0, Bewertungsmodelle.abstand(125.0, 100.0)!!, 1e-9)
        assertEquals(-50.0, Bewertungsmodelle.abstand(50.0, 100.0)!!, 1e-9)
        assertNull(Bewertungsmodelle.abstand(50.0, null))
    }

    @Test fun pruefungLiefertDreiWerteOderNichts() {
        val p = Bewertungsmodelle.pruefung(jahreWachstum(), 5000.0, "Industrials", "Specialty Industrial Machinery")
        assertNotNull(p.piotroski)
        // Banken sind wie bei Piotroski, Altman und Beneish ausgenommen
        val bank = Bewertungsmodelle.pruefung(jahreWachstum(), 5000.0, "Financial Services", "Banks - Regional")
        assertNull(bank.piotroski)
        assertNull(bank.altman)
        assertNull(bank.beneish)
    }

    @Test fun texteInBeidenSprachen() {
        assertEquals(BewertungsmodelleTexte.schluessel(true), BewertungsmodelleTexte.schluessel(false))
        for (de in listOf(true, false)) {
            val k = BewertungsmodelleTexte.schluessel(de)
            Modell.entries.forEach { m ->
                assertTrue("m.${m.name}", "m.${m.name}" in k)
                assertTrue("e.${m.name}", "e.${m.name}" in k)
                assertTrue("r.${m.name}", "r.${m.name}" in k)
            }
            Bewertungsmodelle.Art.entries.forEach { assertTrue("a.${it.name}", "a.${it.name}" in k) }
            Grund.entries.forEach { assertTrue("g.${it.name}", "g.${it.name}" in k) }
            Bewertungsmodelle.Lage.entries.forEach { assertTrue("lage.${it.name}", "lage.${it.name}" in k) }
            Bewertungsmodelle.Einstufung.entries.forEach { assertTrue("stufe.${it.name}", "stufe.${it.name}" in k) }
            Bewertungsmodelle.Einordnung.entries.forEach { assertTrue("ein.${it.name}", "ein.${it.name}" in k) }
            assertTrue("keineBeratung" in k && "regel" in k && "kursziel" in k)
            Gattung.entries.filter { it != Gattung.NORMAL }.forEach { assertTrue("gattung.${it.name}", "gattung.${it.name}" in k) }
            // keine Gedankenstriche, keine Semikolons, kein Textpfeil
            k.forEach { key ->
                val t = BewertungsmodelleTexte.text(de, key)
                assertFalse(key, t.contains('—') || t.contains(';') || t.contains('▲') || t.contains('▼'))
            }
        }
    }
}
