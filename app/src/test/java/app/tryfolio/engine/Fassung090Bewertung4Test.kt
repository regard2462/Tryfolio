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

// 0.90 Paket 4 und 5: SBC-Schalter, Forward-KGV, Total Payout, Weiss, NNWC, normalisierter Gewinn, 10-Cap, Payback, Lao Tang, Sticker Price, PR-Ratio,
// erwartete Rendite, Rule of X, Franchise Value, Perzentil heute und der Router. Jede Rechnung ist von Hand nachgerechnet, der Weg steht im KDoc der Funktion.
class Fassung090Bewertung4Test {

    private fun tag(iso: String) = Historie078.tagZuMs(Historie078.datum(iso)!!)

    private val zykliker = LynchTyp.Ergebnis(LynchTyp.Typ.ZYKLIKER, LynchTyp.Grund.BRANCHE, null, null, 0.0, null, null)

    // Eigenkapitalkosten: risikofrei 5 plus 5 mal Beta 1 gleich 10 Prozent
    private fun ein(
        jahre: List<Qualitaet.Jahr>, kurs: Double? = 20.0, kgv: Double? = 10.0, aktien: Double = 100.0, rf: Double = 5.0, beta: Double? = 1.0,
        gattung: Gattung = Gattung.NORMAL, sektor: String = "", branche: String = "", kurse: List<Candle> = emptyList(),
        ausschuettung: Double = 0.0, dividendenrendite: Double = 0.0, rendite5J: Double = 0.0, dividendeJeAktie: Double? = null, ekRendite: Double? = null,
        lynch: LynchTyp.Ergebnis? = null, kgvErwartet: Double? = null, wachstumErwartet: Double? = null, sbcModus: Int = Aktienverguetung.AUTO,
        dividendenJahre: Int? = null, basen: List<Historie078.Basis> = emptyList(), sec: Boolean = false, umsatzTtm: Double? = null,
        kasse: Double? = null, schulden: Double? = null,
    ) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = kurs, kgv = kgv, verlust = false, jahre = jahre, aktien = aktien, kasse = kasse, schulden = schulden, ekRendite = ekRendite,
        buchwertJeAktie = null, dividendenrendite = dividendenrendite, ausschuettung = ausschuettung, dividendenrendite5J = rendite5J, beta = beta, risikofrei = rf,
        anleihezins = null, lynch = lynch, kursHistorie = kurse, sektor = sektor, branche = branche, dividendeJeAktie = dividendeJeAktie, umsatzTtm = umsatzTtm,
        ebitdaBasen = basen, ebitdaBasenSec = sec, kgvErwartet = kgvErwartet, wachstumErwartet = wachstumErwartet, sbcModus = sbcModus, dividendenJahre = dividendenJahre,
    )

    // Vier Jahre mit Gewinn je Aktie 2 (200 bei 100 Aktien), der Kurs steht an jedem Stichtag beim 15-Fachen: Median des KGV 15
    private val enden4 = listOf("2022-12-31", "2023-12-31", "2024-12-31", "2025-12-31")
    private fun jahre4(extra: (Qualitaet.Jahr) -> Qualitaet.Jahr = { it }) = enden4.map { extra(Qualitaet.Jahr(it, nettogewinn = 200.0, aktien = 100.0, umsatz = 2000.0)) }
    private fun kurse15() = enden4.map { Candle(tag(it), 0.0, 0.0, 0.0, 30.0) }

    // ---------------------------------------------------------------- SBC

    @Test fun sbcAutomatikZiehtErstUeberFuenfProzentDesCashflowsAb() {
        fun j(sbc: Double?) = listOf(Qualitaet.Jahr("2025-12-31", cashflow = 1000.0, aktienVerguetung = sbc))
        // 80 von 1000 gleich 8 Prozent: an. 30 gleich 3 Prozent: aus. Ohne Angabe: aus
        assertTrue(Aktienverguetung.abziehen(j(80.0), Aktienverguetung.AUTO))
        assertFalse(Aktienverguetung.abziehen(j(30.0), Aktienverguetung.AUTO))
        assertFalse(Aktienverguetung.abziehen(j(null), Aktienverguetung.AUTO))
        // Immer und nie gelten, wenn die Angabe da ist
        assertTrue(Aktienverguetung.abziehen(j(30.0), Aktienverguetung.IMMER))
        assertFalse(Aktienverguetung.abziehen(j(80.0), Aktienverguetung.NIE))
        assertFalse(Aktienverguetung.abziehen(j(null), Aktienverguetung.IMMER))
        assertEquals(8.0, Aktienverguetung.anteilAmCashflow(j(80.0).first())!!, 1e-12)
    }

    @Test fun sbcSenktDenDcfUndDieAnnahmenzeileZeigtEs() {
        // Freier Cashflow 1000 bei 100 Aktien (10 je Aktie), SBC 100 (10 Prozent des Cashflows 1000): Basis 9 je Aktie statt 10
        val j = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
            Qualitaet.Jahr(it, nettogewinn = 800.0, freierCashflow = 1000.0, cashflow = 1000.0, aktien = 100.0, aktienVerguetung = 100.0)
        }
        val mit = Bewertungsmodelle.dcf(ein(j))
        val ohne = Bewertungsmodelle.dcf(ein(j, sbcModus = Aktienverguetung.NIE))
        assertEquals(9.0, mit.annahmen.first { it.art == Bewertungsmodelle.Art.CASHFLOW_JE_AKTIE }.wert, 1e-9)
        assertEquals(10.0, ohne.annahmen.first { it.art == Bewertungsmodelle.Art.CASHFLOW_JE_AKTIE }.wert, 1e-9)
        // Der Wert ist linear in der Basis: 90 Prozent
        assertEquals(0.9, mit.wertJeAktie!! / ohne.wertJeAktie!!, 1e-9)
        // Annahmenzeile: SBC 10 Prozent des Cashflows vor Abzug (100 von 1000)
        assertEquals(10.0, mit.annahmen.first { it.art == Bewertungsmodelle.Art.SBC_ABZUG }.wert, 1e-9)
        assertTrue(ohne.annahmen.none { it.art == Bewertungsmodelle.Art.SBC_ABZUG })
        // FCF-Rendite-Modell zieht ebenso ab
        val fy = Bewertungsmodelle085.fcfYieldBewertung(ein(j))
        assertNotNull(fy.annahmen.firstOrNull { it.art == Bewertungsmodelle085.Art.SBC_ABZUG })
        assertTrue(fy.wertJeAktie!! < Bewertungsmodelle085.fcfYieldBewertung(ein(j, sbcModus = Aktienverguetung.NIE)).wertJeAktie!!)
    }

    @Test fun yahooFelderSbcUndNettoRueckkaufWerdenGelesen() {
        fun reihe(typ: String, wert: Double) = """{"meta":{"type":["$typ"]},"$typ":[{"asOfDate":"2025-12-31","reportedValue":{"raw":$wert}}]}"""
        val text = """{"timeseries":{"result":[${reihe("annualStockBasedCompensation", 12863.0)},${reihe("annualNetCommonStockIssuance", -90711.0)},${reihe("annualNetIncome", 1000.0)}]}}"""
        val j = Qualitaet.lesen(text).single()
        assertEquals(12863.0, j.aktienVerguetung!!, 1e-9)
        // Netto-Ausgabe minus 90711 heisst Netto-Rueckkauf plus 90711
        assertEquals(90711.0, j.nettoRueckkauf!!, 1e-9)
        // Ohne NetCommonStockIssuance: Rueckkauf minus Ausgabe
        val t2 = """{"timeseries":{"result":[${reihe("annualRepurchaseOfCapitalStock", -1795.0)},${reihe("annualIssuanceOfCapitalStock", 747.0)}]}}"""
        assertEquals(1795.0 - 747.0, Qualitaet.lesen(t2).single().nettoRueckkauf!!, 1e-9)
        assertNull(Qualitaet.lesen("""{"timeseries":{"result":[${reihe("annualNetIncome", 5.0)}]}}""").single().aktienVerguetung)
    }

    // ---------------------------------------------------------------- Forward-KGV

    @Test fun forwardKgvHandrechnung() {
        // [0.90] Kurs 100, KGV heute 50 (Gewinn 2), erwartetes KGV 20 (Gewinn 5), Median-KGV 15: Vorwaerts-KGV 15 mal 2 durch 5 gleich 6, Wert 5 mal 6 gleich 30
        val e = ein(jahre4(), kurs = 100.0, kgv = 50.0, kurse = kurse15(), kgvErwartet = 20.0)
        val r = Bewertungsmodelle090Paket4.forwardKgv(e)
        assertTrue(r.anwendbar)
        assertEquals(30.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.zaehlt)
        // Ohne erwartetes KGV oder ohne Kursverlauf kein Wert
        assertEquals(Bewertungsmodelle085.Grund.KEIN_ERWARTETER_GEWINN, Bewertungsmodelle090Paket4.forwardKgv(ein(jahre4(), kurse = kurse15())).grund)
        assertFalse(Bewertungsmodelle090Paket4.forwardKgv(ein(jahre4(), kgvErwartet = 20.0)).anwendbar)
        // REIT: aus
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.forwardKgv(ein(jahre4(), gattung = Gattung.REIT, kurse = kurse15(), kgvErwartet = 20.0)).grund)
    }

    // ---------------------------------------------------------------- Total Payout

    private fun tpJahre(rueck: Double?) = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
        Qualitaet.Jahr(it, nettogewinn = 600.0, aktien = 100.0, nettoRueckkauf = rueck)
    }

    @Test fun totalPayoutHandrechnungUndErsetztGordon() {
        // Dividende 1,0, Netto-Rueckkauf 200 gleich 2,0 je Aktie, Gewinn 6 je Aktie (Quote 50 Prozent), Kosten 10 Prozent, g gleich 0: 3,0 mal 1 durch 0,10 gleich 30
        val e = ein(tpJahre(200.0), kurs = 60.0, kgv = 10.0, dividendeJeAktie = 1.0, dividendenrendite = 1.7, rendite5J = 1.7)
        val r = Bewertungsmodelle090Paket4.totalPayout(e)
        assertTrue(r.anwendbar)
        assertEquals(30.0, r.wertJeAktie!!, 1e-9)
        // Rueckkaeufe 2,0 uebersteigen die Dividende 1,0: zaehlt
        assertTrue(r.zaehlt)
        // In der Gesamtauswertung ersetzt es Gordon, das H-Modell wird Nebenwert
        val st = Bewertungsmodelle085.alle(e)
        assertTrue(st.modelle.first { it.modell == Bewertungsmodelle085.Modell.TOTAL_PAYOUT }.zaehlt)
        assertTrue(Bewertungsmodelle.Modell.GORDON in Bewertungsmodelle085.ersetzt(st, Gattung.NORMAL))
        st.modelle.firstOrNull { it.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL && it.anwendbar }?.let { assertTrue(it.nebenwert) }
        // Rueckkauf 50 gleich 0,5 je Aktie unter der Dividende: Nebenwert, Gordon bleibt
        val klein = Bewertungsmodelle090Paket4.totalPayout(ein(tpJahre(50.0), kurs = 60.0, kgv = 10.0, dividendeJeAktie = 1.0, dividendenrendite = 1.7, rendite5J = 1.7))
        assertEquals(1.5 / 0.10, klein.wertJeAktie!!, 1e-9)
        assertTrue(klein.nebenwert)
        assertFalse(klein.zaehlt)
        assertTrue(Bewertungsmodelle.Modell.GORDON !in Bewertungsmodelle085.ersetzt(Bewertungsmodelle085.alle(ein(tpJahre(50.0), kurs = 60.0, kgv = 10.0, dividendeJeAktie = 1.0, dividendenrendite = 1.7, rendite5J = 1.7)), Gattung.NORMAL))
        // Keine Netto-Rueckkaeufe oder keine Angabe: kein Wert
        assertEquals(Bewertungsmodelle085.Grund.KEINE_RUECKKAEUFE, Bewertungsmodelle090Paket4.totalPayout(ein(tpJahre(-20.0), dividendeJeAktie = 1.0)).grund)
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DATEN, Bewertungsmodelle090Paket4.totalPayout(ein(tpJahre(null), dividendeJeAktie = 1.0)).grund)
        // Ausschuettung ueber 120 Prozent des Gewinns: kein Wert (Gewinn 6, Ausschuettung 1 plus 7)
        assertEquals(Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB, Bewertungsmodelle090Paket4.totalPayout(ein(tpJahre(700.0), kurs = 60.0, kgv = 10.0, dividendeJeAktie = 1.0)).grund)
    }

    // ---------------------------------------------------------------- Weiss

    @Test fun weissHandrechnung() {
        // Dividende 3,0, mittlere Rendite 3 Prozent: 3,0 durch 0,03 gleich 100
        val e = ein(jahre4(), dividendeJeAktie = 3.0, dividendenrendite = 3.0, rendite5J = 3.0, dividendenJahre = 7, ausschuettung = 50.0)
        val r = Bewertungsmodelle090Paket4.weiss(e)
        assertEquals(100.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        assertFalse(r.zaehlt)
        // Weniger als fuenf Jahre in Folge, Ausschuettung ab 80 Prozent, keine Angabe zu den Jahren: kein Wert
        assertEquals(Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle090Paket4.weiss(ein(jahre4(), dividendeJeAktie = 3.0, rendite5J = 3.0, dividendenJahre = 4, ausschuettung = 50.0)).grund)
        assertEquals(Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB, Bewertungsmodelle090Paket4.weiss(ein(jahre4(), dividendeJeAktie = 3.0, rendite5J = 3.0, dividendenJahre = 9, ausschuettung = 85.0)).grund)
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DATEN, Bewertungsmodelle090Paket4.weiss(ein(jahre4(), dividendeJeAktie = 3.0, rendite5J = 3.0, ausschuettung = 50.0)).grund)
    }

    @Test fun dividendenjahreInFolge() {
        fun ms(iso: String) = java.time.LocalDate.parse(iso).toEpochDay() * 86_400_000L
        val jetzt = ms("2026-12-15")
        // Ex-Tage 2021, 2022, 2023, 2025, 2026: 2026 und 2025 zaehlen, 2024 fehlt
        assertEquals(2, Bewertungsmodelle090Paket4.jahreInFolge(listOf("2021-03-01", "2022-03-01", "2023-03-01", "2025-03-01", "2026-03-01").map { ms(it) }, jetzt))
        // Noch kein Ex-Tag im laufenden Jahr: die Zaehlung beginnt im Vorjahr
        assertEquals(3, Bewertungsmodelle090Paket4.jahreInFolge(listOf("2023-03-01", "2024-03-01", "2025-03-01").map { ms(it) }, jetzt))
        assertEquals(0, Bewertungsmodelle090Paket4.jahreInFolge(emptyList(), jetzt))
        assertEquals(0, Bewertungsmodelle090Paket4.jahreInFolge(listOf(ms("2020-03-01")), jetzt))
    }

    // ---------------------------------------------------------------- NNWC

    @Test fun nnwcHandrechnung() {
        // Kasse 100, Forderungen 200 (75 Prozent gleich 150), Vorraete 100 (50 Prozent gleich 50), Verbindlichkeiten 250: 50, bei 10 Aktien 5
        val j = listOf(Qualitaet.Jahr("2025-12-31", kasse = 100.0, forderungen = 200.0, vorraete = 100.0, verbindlichkeiten = 250.0, aktien = 10.0))
        val r = Bewertungsmodelle090Paket4.nnwc(ein(j, aktien = 10.0))
        assertEquals(5.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        // Ohne Vorraete (Dienstleister) zaehlen sie null: (100 plus 150 minus 250) durch 10 gleich 0, kein positiver Wert
        assertFalse(Bewertungsmodelle090Paket4.nnwc(ein(listOf(j.first().copy(vorraete = null)), aktien = 10.0)).anwendbar)
        // Ohne Forderungen kein Wert
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DATEN, Bewertungsmodelle090Paket4.nnwc(ein(listOf(j.first().copy(forderungen = null)), aktien = 10.0)).grund)
        // Bank: aus
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.nnwc(ein(j, aktien = 10.0, gattung = Gattung.BANK)).grund)
    }

    // ---------------------------------------------------------------- Normalisierter Gewinn

    // Sieben Stichtage im Abstand eines Jahres, Umsatz 1000, Nettomarge 2, 4, ... 14 Prozent bei 100 Aktien
    private fun secBasen(): List<Historie078.Basis> = (0 until 7).map { i ->
        val tag = Historie078.datum("2019-12-31")!! + i * 365L
        Historie078.Basis(tag, (2.0 + 2.0 * i) * 1000.0 / 100.0 / 100.0, 1000.0, 100.0, 250.0, 100.0, 500.0, 100.0)
    }

    @Test fun normalisierterGewinnHandrechnung() {
        // Median der Margen 8 Prozent, Umsatz 1000 bei 100 Aktien (10 je Aktie): Gewinn 0,8, mal Median-KGV 15 gleich 12
        val e = ein(jahre4(), kurs = 30.0, kgv = 15.0, kurse = kurse15(), lynch = zykliker, basen = secBasen(), sec = true, umsatzTtm = 1000.0)
        assertEquals(listOf(2.0, 4.0, 6.0, 8.0, 10.0, 12.0, 14.0).sorted(), Bewertungsmodelle090Paket4.nettomargen(e)!!.sorted().map { Math.round(it * 1e6) / 1e6 })
        val r = Bewertungsmodelle090Paket4.normalisierterGewinn(e)
        assertEquals(0.8 * 15.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        // Nur sechs Stichtage: kein Wert (nie null)
        val sechs = ein(jahre4(), kurs = 30.0, kgv = 15.0, kurse = kurse15(), lynch = zykliker, basen = secBasen().drop(1), sec = true, umsatzTtm = 1000.0)
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE_SIEBEN, Bewertungsmodelle090Paket4.normalisierterGewinn(sechs).grund)
        // Yahoo allein hat vier Jahre: kein Wert
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE_SIEBEN, Bewertungsmodelle090Paket4.normalisierterGewinn(ein(jahre4(), kurse = kurse15(), lynch = zykliker)).grund)
        // Reife Firmen und Banken rechnen es nicht
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.normalisierterGewinn(ein(jahre4(), basen = secBasen(), sec = true)).grund)
        // Sieben Jahresabschluesse (ohne SEC) reichen auch
        val sieben = (0 until 7).map { i -> Qualitaet.Jahr("${2019 + i}-12-31", nettogewinn = (20.0 + 20.0 * i), umsatz = 1000.0, aktien = 100.0) }
        val kurse = sieben.map { Candle(tag(it.ende), 0.0, 0.0, 0.0, 12.0 * it.nettogewinn!! / 100.0) }
        val ausJahren = Bewertungsmodelle090Paket4.normalisierterGewinn(ein(sieben, kurs = 30.0, kgv = 15.0, kurse = kurse, lynch = zykliker, umsatzTtm = 1000.0))
        assertEquals(0.8 * 12.0, ausJahren.wertJeAktie!!, 1e-9)
    }

    // ---------------------------------------------------------------- 10-Cap, Payback, Lao Tang

    @Test fun zehnCapHandrechnung() {
        // Umsatz 1000 auf 1100, Sachanlagen 500 auf 550 (Anteil 0,5): Wachstums-Capex 0,5 mal 100 gleich 50. Capex 60: Erhaltung 10. Gewinn 100, Abschreibung 40: Owner Earnings 130
        val j = listOf(
            Qualitaet.Jahr("2024-12-31", umsatz = 1000.0, sachanlagen = 500.0, aktien = 100.0),
            Qualitaet.Jahr("2025-12-31", umsatz = 1100.0, sachanlagen = 550.0, nettogewinn = 100.0, abschreibungen = 40.0, capex = -60.0, aktien = 100.0),
        )
        val r = Bewertungsmodelle090Paket4.zehnCap(ein(j))
        // 130 durch 100 Aktien gleich 1,3 je Aktie, durch 10 Prozent gleich 13
        assertEquals(13.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DATEN, Bewertungsmodelle090Paket4.zehnCap(ein(listOf(j.first()))).grund)
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.zehnCap(ein(j, gattung = Gattung.BANK)).grund)
    }

    private fun fcfJahre(fcf: Double = 1000.0, extra: (Qualitaet.Jahr) -> Qualitaet.Jahr = { it }) = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
        extra(Qualitaet.Jahr(it, nettogewinn = 500.0, freierCashflow = fcf, cashflow = fcf, aktien = 100.0, bilanzsumme = 1000.0))
    }

    @Test fun paybackAchtJahre() {
        // FCF 10 je Aktie ohne Wachstum: 8 mal 10 gleich 80
        val r = Bewertungsmodelle090Paket4.paybackZeit(ein(fcfJahre()))
        assertEquals(80.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        // Mit Wachstum 10 Prozent: 10 mal Summe 1,1^t fuer t gleich 1 bis 8 gleich 125,795
        val hand = 10.0 * (1..8).sumOf { 1.1.pow(it) }
        assertEquals(125.795, hand, 1e-3)
        // Negativer Cashflow: kein Wert
        assertEquals(Bewertungsmodelle085.Grund.KEIN_CASHFLOW, Bewertungsmodelle090Paket4.paybackZeit(ein(fcfJahre(-1000.0))).grund)
    }

    @Test fun laoTangHandrechnung() {
        // FCF 10 je Aktie, g gleich 0, sicherer Zins 4 Prozent: Zielwert 10 durch 0,04 gleich 250, Kauf 125. Gewinn 5 (Kurs 20 durch KGV 4): Verkauf min(375, 250) gleich 250
        val e = ein(fcfJahre(), rf = 4.0, kurs = 20.0, kgv = 4.0)
        val r = Bewertungsmodelle090Paket4.laoTang(e)
        assertEquals(250.0, r.wertJeAktie!!, 1e-9)
        assertEquals(125.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.KAUFGRENZE }.wert, 1e-9)
        assertEquals(250.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.VERKAUFSGRENZE }.wert, 1e-9)
        assertTrue(r.nebenwert)
        // Hohe Verschuldung (Finanzschulden 500 von Bilanzsumme 1000 gleich 50 Prozent): minus 30 Prozent gleich 175
        val schuldig = ein(fcfJahre(extra = { it.copy(gesamtschulden = 500.0) }), rf = 4.0, kurs = 20.0, kgv = 4.0)
        assertEquals(175.0, Bewertungsmodelle090Paket4.laoTang(schuldig).wertJeAktie!!, 1e-9)
        // Zins unter 1 Prozent: im Nenner mindestens 1 Prozent (10 durch 0,01 gleich 1000)
        assertEquals(1000.0, Bewertungsmodelle090Paket4.laoTang(ein(fcfJahre(), rf = 0.3, beta = 0.6, kurs = 20.0, kgv = 4.0)).annahmen.first { it.art == Bewertungsmodelle085.Art.KAUFGRENZE }.wert * 2.0, 1e-9)
    }

    // ---------------------------------------------------------------- Sticker Price, PR-Ratio

    @Test fun stickerPriceHandrechnung() {
        val hand = 2.0 * 1.1.pow(10) * 20.0 / 1.15.pow(10)
        assertEquals(25.645, hand, 0.001)
        // Eigenkapital waechst 10 Prozent im Jahr (Stichtage im Abstand von einem Jahr), Analysten erwarten 12: g ist das Kleinere, also das Eigenkapitalwachstum
        val j = enden4.mapIndexed { i, d -> Qualitaet.Jahr(d, nettogewinn = 200.0, aktien = 100.0, eigenkapitalStamm = 1000.0 * 1.1.pow(i)) }
        val e = ein(j, kurs = 40.0, kgv = 20.0, kurse = kurse15(), wachstumErwartet = 12.0)
        val r = Bewertungsmodelle090Paket4.stickerPreis(e)
        val g = r.annahmen.first { it.art == Bewertungsmodelle085.Art.WACHSTUM_KURZ }.wert
        assertEquals(10.0, g, 0.05)
        // Zukunfts-KGV: das Kleinere von 2 mal g gleich 20 und dem mittleren KGV 15
        assertEquals(minOf(2.0 * g, 15.0), r.annahmen.first { it.art == Bewertungsmodelle085.Art.KGV_ZUKUNFT }.wert, 1e-9)
        val erwartet = 2.0 * (1.0 + g / 100.0).pow(10) * minOf(2.0 * g, 15.0) / 1.15.pow(10)
        assertEquals(erwartet, r.wertJeAktie!!, 1e-9)
        assertEquals(erwartet / 2.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.KAUFGRENZE }.wert, 1e-9)
        assertTrue(r.nebenwert)
        // Schaetzung unter dem Eigenkapitalwachstum gewinnt: 6 Prozent
        assertEquals(6.0, Bewertungsmodelle090Paket4.stickerPreis(ein(j, kurs = 40.0, kgv = 20.0, kurse = kurse15(), wachstumErwartet = 6.0)).annahmen.first { it.art == Bewertungsmodelle085.Art.WACHSTUM_KURZ }.wert, 1e-9)
        // Ohne Eigenkapitalreihe kein Wert
        assertEquals(Bewertungsmodelle085.Grund.KEIN_WACHSTUM, Bewertungsmodelle090Paket4.stickerPreis(ein(jahre4(), kurs = 40.0, kgv = 20.0, kurse = kurse15(), wachstumErwartet = 6.0)).grund)
    }

    @Test fun prRatioHandrechnung() {
        fun pr(ausschuettung: Double) = Bewertungsmodelle090Paket4.prRatio(
            ein(jahre4(), kurs = 50.0, kgv = 10.0, ekRendite = 20.0, ausschuettung = ausschuettung, dividendenrendite = 3.0, rendite5J = 3.0),
        )
        // Gewinn 5, Rendite 20 Prozent, Ausschuettung 60 Prozent: N gleich 1, Wert 5 mal 100 mal 0,20 gleich 100
        assertEquals(100.0, pr(60.0).wertJeAktie!!, 1e-9)
        // 40 Prozent: N gleich 0,5 durch 0,4 gleich 1,25, Wert 80. 20 Prozent: N gleich 2, Wert 50
        assertEquals(80.0, pr(40.0).wertJeAktie!!, 1e-9)
        assertEquals(50.0, pr(20.0).wertJeAktie!!, 1e-9)
        assertEquals(1.0, Bewertungsmodelle090Paket4.prFaktorN(0.5), 1e-12)
        assertEquals(2.0, Bewertungsmodelle090Paket4.prFaktorN(0.25), 1e-12)
        assertTrue(pr(60.0).nebenwert)
        // Ausschuettung ueber 90 Prozent, keine Dividende, Zykliker: kein Wert
        assertEquals(Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB, pr(95.0).grund)
        assertEquals(Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle090Paket4.prRatio(ein(jahre4(), ekRendite = 20.0, ausschuettung = 60.0)).grund)
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090Paket4.prRatio(
            ein(jahre4(), lynch = zykliker, ekRendite = 20.0, ausschuettung = 60.0, dividendenrendite = 3.0, rendite5J = 3.0),
        ).grund)
    }

    // ---------------------------------------------------------------- Zeilen ohne Spannenwert

    @Test fun erwarteteRenditeNutztDieRechnungDesFairValueRechners() {
        // Gewinn 2 (Kurs 40 durch KGV 20), Wachstum 10 Prozent (Analysten), Verkauf zum Median-KGV 15 nach fuenf Jahren, keine Dividende:
        // Endkurs 2 mal 1,1^5 mal 15 gleich 48,3153, durch 40 gleich 1,20788, hoch 0,2 minus 1 gleich 3,849 Prozent
        val e = ein(jahre4(), kurs = 40.0, kgv = 20.0, kurse = kurse15(), wachstumErwartet = 10.0)
        val r = Bewertungsmodelle090Paket4.erwarteteRendite(e)!!
        assertEquals(((2.0 * 1.1.pow(5) * 15.0 / 40.0).pow(0.2) - 1.0) * 100.0, r.rendite, 1e-6)
        assertEquals(3.849, r.rendite, 0.001)
        assertTrue(r.analysten)
        assertEquals(10.0, r.wachstum, 1e-12)
        // Mit Dividende (2,5 Prozent) liegt die Rendite hoeher, ohne Kursverlauf gibt es nichts
        assertTrue(Bewertungsmodelle090Paket4.erwarteteRendite(ein(jahre4(), kurs = 40.0, kgv = 20.0, kurse = kurse15(), wachstumErwartet = 10.0, dividendenrendite = 2.5))!!.rendite > r.rendite)
        assertNull(Bewertungsmodelle090Paket4.erwarteteRendite(ein(jahre4(), kurs = 40.0, kgv = 20.0, wachstumErwartet = 10.0)))
        // REIT: keine Zeile
        assertNull(Bewertungsmodelle090Paket4.erwarteteRendite(ein(jahre4(), gattung = Gattung.REIT, kurse = kurse15(), wachstumErwartet = 10.0)))
    }

    @Test fun ruleOfXNurFuerSoftwareMitFreiemCashflow() {
        // Umsatz 100 auf 120 (Wachstum 20 Prozent), freier Cashflow 26,4 (Marge 22 Prozent): 2 mal 20 plus 22 gleich 62
        val j = listOf(
            Qualitaet.Jahr("2024-12-31", umsatz = 100.0, aktien = 10.0),
            Qualitaet.Jahr("2025-12-31", umsatz = 120.0, freierCashflow = 26.4, aktien = 10.0),
        )
        val x = Bewertungsmodelle090Paket4.ruleOfX(ein(j, sektor = "Technology", branche = "Software - Application"))!!
        assertEquals(62.0, x.punktzahl, 1e-9)
        assertEquals(2.0, x.multiplikator, 1e-12)
        // Der Rule of 40 steht daneben: 20 plus 22 gleich 42
        assertEquals(42.0, Bewertungsmodelle085.ruleOf40(ein(j, sektor = "Technology", branche = "Software - Application"))!!.punktzahl, 1e-9)
        // Kein Software: keine Zeile (Apple)
        assertNull(Bewertungsmodelle090Paket4.ruleOfX(ein(j, sektor = "Technology", branche = "Consumer Electronics")))
    }

    @Test fun franchiseValueIstEpvMinusGrobenArv() {
        val j = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
            Qualitaet.Jahr(it, umsatz = 1000.0, ebit = 150.0, steuersatz = 0.2, aktien = 100.0, sachBuchwert = 500.0, bilanzsumme = 800.0, verbindlichkeiten = 300.0)
        }
        val e = ein(j, kasse = 100.0, schulden = 0.0)
        val f = Bewertungsmodelle090Paket4.franchise(e)!!
        assertEquals(Bewertungsmodelle.ertragswert(e).wertJeAktie!!, f.epv, 1e-9)
        // ARV grob: Tangible Book Value 500 durch 100 Aktien
        assertEquals(5.0, f.arv, 1e-9)
        assertEquals(f.epv - 5.0, f.franchise, 1e-9)
        // Banken haben keinen Ertragswert und keine Zeile
        assertNull(Bewertungsmodelle090Paket4.franchise(ein(j, kasse = 100.0, gattung = Gattung.BANK)))
    }

    @Test fun perzentilHeuteErstAbAchtStichtagen() {
        // Zehn Stichtage 1 bis 10, heute 3,5: drei darunter, Rang 4 von 11, (4 minus 1) durch (11 minus 1) gleich 30 Prozent
        val p = Historie078.perzentilHeute((1..10).map { it.toDouble() }, 3.5)!!
        assertEquals(30.0, p.wert, 1e-9)
        assertEquals(10, p.n)
        // Heute unter allem: 0, ueber allem: 100
        assertEquals(0.0, Historie078.perzentilHeute((1..10).map { it.toDouble() }, 0.5)!!.wert, 1e-9)
        assertEquals(100.0, Historie078.perzentilHeute((1..10).map { it.toDouble() }, 11.0)!!.wert, 1e-9)
        // Sieben Stichtage: kein Wert (Yahoo mit vier erst recht nicht)
        assertNull(Historie078.perzentilHeute((1..7).map { it.toDouble() }, 3.5))
        assertNotNull(Historie078.perzentilHeute((1..8).map { it.toDouble() }, 3.5))
    }

    // ---------------------------------------------------------------- Router

    @Test fun routerKenntJedesModellUndStimmtMitDenEnumsUeberein() {
        val namen = Bewertungsrouter.NAMEN
        Bewertungsmodelle.Modell.entries.forEach { assertTrue("fehlt im Router: $it", it.name in namen) }
        Bewertungsmodelle085.Modell.entries.forEach { assertTrue("fehlt im Router: $it", it.name in namen) }
        // Ein Modell, das als Nebenwert gefuehrt wird (gesamt gleich false), ist in keiner Gattung ZAEHLT und umgekehrt
        Bewertungsrouter.Typ.entries.forEach { t ->
            Bewertungsmodelle.Modell.entries.forEach { m ->
                val r = Bewertungsrouter.rolle(t, m.name)
                if (r == Bewertungsrouter.Rolle.ZAEHLT) assertTrue("$m bei $t", m.gesamt)
                if (r == Bewertungsrouter.Rolle.NEBENWERT) assertFalse("$m bei $t", m.gesamt)
            }
            Bewertungsmodelle085.Modell.entries.forEach { m ->
                val r = Bewertungsrouter.rolle(t, m.name)
                if (r == Bewertungsrouter.Rolle.ZAEHLT) assertTrue("$m bei $t", m.gesamt)
                if (r == Bewertungsrouter.Rolle.NEBENWERT) assertFalse("$m bei $t", m.gesamt)
            }
        }
    }

    @Test fun routerBehaeltDieGattungsregelnDerBasismodelle() {
        // Bisher: Banken nur Gordon, Residual, Lynch, KGV-Historie. REITs nur DCF, Gordon, Residual. Alles andere normal.
        val bank = setOf(Bewertungsmodelle.Modell.GORDON, Bewertungsmodelle.Modell.RESIDUAL, Bewertungsmodelle.Modell.LYNCH, Bewertungsmodelle.Modell.KGV_HISTORIE)
        val reit = setOf(Bewertungsmodelle.Modell.DCF, Bewertungsmodelle.Modell.GORDON, Bewertungsmodelle.Modell.RESIDUAL)
        Bewertungsmodelle.Modell.entries.forEach { m ->
            assertEquals("Bank $m", m in bank, Bewertungsmodelle.passt(Gattung.BANK, m))
            assertEquals("REIT $m", m in reit, Bewertungsmodelle.passt(Gattung.REIT, m))
            assertTrue("Normal $m", Bewertungsmodelle.passt(Gattung.NORMAL, m))
            // Versicherer wie Bank
            assertEquals(Bewertungsrouter.rolle(Bewertungsrouter.Typ.BANK, m.name), Bewertungsrouter.rolle(Bewertungsrouter.Typ.VERSICHERER, m.name))
        }
        // Graham-Zahl, EV-Modelle und Net-Net nie bei Banken und Versicherern
        listOf(Bewertungsrouter.Typ.BANK, Bewertungsrouter.Typ.VERSICHERER).forEach { t ->
            listOf("GRAHAM_ZAHL", "GRAHAM_FORMEL", "NETNET", "NNWC", "EV_EBIT_HISTORIE", "EV_EBITDA_HISTORIE", "EV_FCF_HISTORIE", "EVA", "FCF_YIELD", "EPV", "ZEHN_CAP", "PAYBACK_ZEIT", "LAO_TANG").forEach {
                assertEquals("$it bei $t", Bewertungsrouter.Rolle.AUS, Bewertungsrouter.rolle(t, it))
            }
        }
        // Bisherige Rollen der Zusatzmodelle
        assertEquals(Bewertungsrouter.Rolle.ZAEHLT, Bewertungsrouter.rolle(Bewertungsrouter.Typ.BANK, "EXCESS_RETURN"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.rolle(Bewertungsrouter.Typ.REIFE, "EXCESS_RETURN"))
        assertEquals(Bewertungsrouter.Rolle.ZAEHLT, Bewertungsrouter.rolle(Bewertungsrouter.Typ.REIT, "REIT_AFFO"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.rolle(Bewertungsrouter.Typ.REIFE, "REIT_AFFO"))
        assertEquals(Bewertungsrouter.Rolle.NEBENWERT, Bewertungsrouter.rolle(Bewertungsrouter.Typ.SOFTWARE, "RULE_OF_40_EV_UMSATZ"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.rolle(Bewertungsrouter.Typ.REIFE, "RULE_OF_40_EV_UMSATZ"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.rolle(Bewertungsrouter.Typ.REIT, "RANKIA"))
        assertEquals(Bewertungsrouter.Rolle.NEBENWERT, Bewertungsrouter.rolle(Bewertungsrouter.Typ.REIT, "BAZIN"))
        assertEquals(Bewertungsrouter.Rolle.ZAEHLT, Bewertungsrouter.rolle(Bewertungsrouter.Typ.REIFE, "EV_EBITDA_HISTORIE"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.rolle(Bewertungsrouter.Typ.BANK, "EV_EBITDA_HISTORIE"))
        assertEquals(Bewertungsrouter.Rolle.AUS, Bewertungsrouter.rolle(Bewertungsrouter.Typ.REIFE, "GIBT_ES_NICHT"))
    }

    @Test fun routerErkenntDieTypen() {
        fun t(gattung: Gattung = Gattung.NORMAL, sektor: String = "", branche: String = "", lynch: LynchTyp.Ergebnis? = null) = Bewertungsrouter.typ(ein(jahre4(), gattung = gattung, sektor = sektor, branche = branche, lynch = lynch))
        assertEquals(Bewertungsrouter.Typ.BANK, t(Gattung.BANK, branche = "Banks - Diversified"))
        assertEquals(Bewertungsrouter.Typ.VERSICHERER, t(Gattung.BANK, branche = "Insurance - Property & Casualty"))
        assertEquals(Bewertungsrouter.Typ.REIT, t(Gattung.REIT))
        assertEquals(Bewertungsrouter.Typ.SOFTWARE, t(sektor = "Technology", branche = "Software - Infrastructure"))
        assertEquals(Bewertungsrouter.Typ.ZYKLIKER, t(lynch = zykliker))
        assertEquals(Bewertungsrouter.Typ.REIFE, t(sektor = "Consumer Defensive", branche = "Beverages - Non-Alcoholic"))
        // Software geht vor Zykliker
        assertEquals(Bewertungsrouter.Typ.SOFTWARE, t(sektor = "Technology", branche = "Software - Application", lynch = zykliker))
    }

    @Test fun jedeFunktionDerGesamtauswertungFolgtDemRouter() {
        // Bank: in der Gesamtauswertung zaehlen nur Gordon/Total Payout/Excess Return/Forward-KGV usw., nie EV- oder Graham-Modelle
        val bank = ein(
            listOf("2023-12-31", "2024-12-31", "2025-12-31").map { Qualitaet.Jahr(it, nettogewinn = 15.0, bilanzsumme = 1100.0, verbindlichkeiten = 1000.0, aktien = 1.0, kasse = 50.0, forderungen = 10.0) },
            gattung = Gattung.BANK, aktien = 1.0, kurs = 100.0, kgv = 10.0, branche = "Banks - Diversified",
        )
        val st = Bewertungsmodelle085.alle(bank)
        st.modelle.forEach { r ->
            if (Bewertungsrouter.rolle(bank, r.modell) == Bewertungsrouter.Rolle.AUS) {
                assertFalse("${r.modell} bei Bank", r.anwendbar)
                // Die Rule of 40 meldet wie bisher "nur fuer Software und SaaS"
                assertEquals(if (r.modell == Bewertungsmodelle085.Modell.RULE_OF_40_EV_UMSATZ) Bewertungsmodelle085.Grund.KEIN_SAAS else Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, r.grund)
            }
        }
        Bewertungsmodelle.alle(bank).forEach { r -> if (!Bewertungsrouter.passt(bank, r.modell)) assertFalse(r.anwendbar) }
    }

    @Test fun textsFuerAlleNeuenModelleArtenUndGruendeInBeidenSprachen() {
        val neu = listOf(
            Bewertungsmodelle085.Modell.FORWARD_KGV, Bewertungsmodelle085.Modell.TOTAL_PAYOUT, Bewertungsmodelle085.Modell.WEISS, Bewertungsmodelle085.Modell.NNWC,
            Bewertungsmodelle085.Modell.NORMALISIERTER_GEWINN, Bewertungsmodelle085.Modell.ZEHN_CAP, Bewertungsmodelle085.Modell.PAYBACK_ZEIT,
            Bewertungsmodelle085.Modell.LAO_TANG, Bewertungsmodelle085.Modell.STICKER_PREIS, Bewertungsmodelle085.Modell.PR_RATIO,
        )
        for (de in listOf(true, false)) {
            neu.forEach { m ->
                listOf("m.", "e.", "r.", "q.").forEach { p -> assertTrue("$p${m.name} $de", Bewertung090Texte.text(de, p + m.name).isNotBlank()) }
                if (!m.gesamt) assertTrue("ni.${m.name} $de", Bewertung090Texte.text(de, "ni." + m.name).isNotBlank() || m == Bewertungsmodelle085.Modell.TOTAL_PAYOUT)
            }
            listOf("SBC_ABZUG", "GEWINN_ERWARTET", "KGV_ERWARTET", "RUECKKAUF_JE_AKTIE", "RENDITE_5J", "AUSSCHUETTUNG", "MARGE_MEDIAN", "OWNER_EARNINGS_JE_AKTIE", "FCF_JE_AKTIE",
                "KAUFGRENZE", "VERKAUFSGRENZE", "ABSCHLAG_SCHULDEN", "KGV_ZUKUNFT", "FAKTOR_N", "NNWC_JE_AKTIE").forEach { assertTrue("a.$it $de", Bewertung090Texte.text(de, "a.$it").isNotBlank()) }
            listOf("KEIN_ERWARTETER_GEWINN", "KEINE_RUECKKAEUFE", "AUSSCHUETTUNG_AUSSERHALB", "KEIN_WACHSTUM", "ZU_WENIG_JAHRE_SIEBEN").forEach { assertTrue("g.$it $de", Bewertung090Texte.text(de, "g.$it").isNotBlank()) }
            listOf("re", "rx", "fv", "pz").forEach { p -> listOf("titel", "info").forEach { assertTrue("$p.$it $de", Bewertung090Texte.text(de, "$p.$it").isNotBlank()) } }
            assertTrue(Bewertung090Texte.text(de, "ersetzt.GORDON").isNotBlank())
        }
        // Beide Sprachen haben dieselben Schluessel
        assertEquals(Bewertung090Texte.schluessel(true), Bewertung090Texte.schluessel(false))
    }
}
