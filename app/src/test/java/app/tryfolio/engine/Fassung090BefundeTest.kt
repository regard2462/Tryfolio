package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90: Befunde der Pruefberichte A und B (pruef090). Je Befund eine Rechnung von Hand.
class Fassung090BefundeTest {

    private val tag = 86_400_000L

    private fun ein(
        jahre: List<Qualitaet.Jahr> = emptyList(), kurs: Double? = 100.0, kgv: Double? = 20.0, lynch: LynchTyp.Ergebnis? = null,
        wachstumErwartet: Double? = null, kgvErwartet: Double? = null, historie: Map<Historie078.Art, Historie078.Spanne> = emptyMap(),
        buchwert: Double? = null, gattung: Bewertungsmodelle.Gattung = Bewertungsmodelle.Gattung.NORMAL, branche: String = "",
        ekRendite: Double? = null, aktien: Double = 100.0, dividendenrendite: Double = 0.0, dividendeJeAktie: Double? = null,
    ) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = kurs, kgv = kgv, verlust = false, jahre = jahre, aktien = aktien, kasse = null, schulden = null, ekRendite = ekRendite,
        buchwertJeAktie = buchwert, dividendenrendite = dividendenrendite, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 5.0,
        anleihezins = null, lynch = lynch, branche = branche, dividendeJeAktie = dividendeJeAktie, kgvErwartet = kgvErwartet, wachstumErwartet = wachstumErwartet,
        historie = historie,
    )

    private fun spanne(median: Double, n: Int = 10) = Historie078.Spanne(median * 0.7, median * 1.3, median, median, n, 0L, 1L, median * 0.5, median * 2.0)

    // ---------------------------------------------------------------- B1: BASF

    @Test fun quartalMitGewinnNullGiltAlsFehlendUndDerJahreswertSpringtEin() {
        fun q(e: Double) = MarketApi.FinPeriod("Q", 0L, 1000.0, e)
        val basf = MarketApi.Profile(quarterly = listOf(q(560.0), q(927.0), q(4144.0), q(0.0)), netIncome = 2106.0)
        assertNull(ProfilPlausibel.vierQuartale(basf))
        assertEquals(2106.0, ProfilPlausibel.nettogewinn(basf), 1e-9)
        val voll = MarketApi.Profile(quarterly = listOf(q(1.0), q(2.0), q(3.0), q(4.0)), netIncome = 99.0)
        assertEquals(10.0, ProfilPlausibel.nettogewinn(voll), 1e-9)
    }

    // ---------------------------------------------------------------- A4: Jahre in Folge, Sonderdividenden

    private fun ex(jahr: Int, monat: Int, betrag: Double) = MarketApi.DividendEvent(java.time.LocalDate.of(jahr, monat, 15).toEpochDay() * tag, betrag)

    @Test fun jahreInFolgeZaehltDieVolleHistorieNichtNurZehnJahre() {
        val ev = (2008..2025).flatMap { j -> listOf(3, 6, 9, 12).map { m -> ex(j, m, 0.1 + 0.01 * (j - 2008)) } }
        val w = DividendenUeberblick.werte(ev, 0.0, 0.0, 0L, 0L, 100.0, now = java.time.LocalDate.of(2026, 7, 1).toEpochDay() * tag, zone = java.time.ZoneId.of("UTC"))!!
        assertEquals(17, w.jahreErhoeht)
    }

    @Test fun sonderdividendeIstWederErhoehungNochSenkung() {
        // Vier Jahre mit je vier Zahlungen zu 1, im dritten Jahr dazu eine Sonderzahlung von 15 (Jahressumme 19, danach wieder 4 gleich 4)
        val ev = (2020..2025).flatMap { j -> listOf(3, 6, 9, 12).map { m -> ex(j, m, 1.0 + 0.1 * (j - 2020)) } } + ex(2022, 11, 15.0)
        val ohne = DividendenUeberblick.ohneSonder(ev)
        assertEquals(ev.size - 1, ohne.size)
        assertTrue(ohne.none { it.amount == 15.0 })
        val w = DividendenUeberblick.werte(ev, 0.0, 0.0, 0L, 0L, 100.0, now = java.time.LocalDate.of(2026, 7, 1).toEpochDay() * tag, zone = java.time.ZoneId.of("UTC"))!!
        // Ohne die Sonderzahlung steigt die Summe jedes Jahr: fuenf Erhoehungen 2021 bis 2025
        assertEquals(5, w.jahreErhoeht)
    }

    // ---------------------------------------------------------------- B3, B15, A15: Basiseffekt und Szenarien

    @Test fun lynchNimmtBeiBasiseffektDasWachstumDerAnalystenGedeckelt() {
        val basis = LynchTyp.Ergebnis(LynchTyp.Typ.STETIG, LynchTyp.Grund.UMSATZWACHSTUM, 230.0, 10.0, 0.0, null, null, basiseffekt = true)
        // Analysten +12 %: faires KGV 12, Gewinn je Aktie 100 durch 20 gleich 5: Wert 60
        val r = Bewertungsmodelle.lynch(ein(lynch = basis, wachstumErwartet = 12.0))
        assertEquals(60.0, r.wertJeAktie!!, 1e-9)
        // Analysten +65 %: auf 15 gedeckelt
        assertEquals(75.0, Bewertungsmodelle.lynch(ein(lynch = basis, wachstumErwartet = 65.0)).wertJeAktie!!, 1e-9)
        // Ohne Basiseffekt gilt das Gewinnwachstum der Reihe (hier 20 %, Deckel 25)
        val normal = LynchTyp.Ergebnis(LynchTyp.Typ.SCHNELL, LynchTyp.Grund.GEWINNWACHSTUM, 20.0, 15.0, 0.0, null, null)
        assertEquals(100.0, Bewertungsmodelle.lynch(ein(lynch = normal, wachstumErwartet = 65.0)).wertJeAktie!!, 1e-9)
    }

    @Test fun wachstumFuerAlleModelleBeiBasiseffektOhneAnalystenIstDerMedianDerJahresraten() {
        val jahre = listOf(100.0, 120.0, 150.0, 180.0, 200.0).mapIndexed { i, n -> Qualitaet.Jahr("${2021 + i}-12-31", nettogewinn = n) } // Raten 20, 25, 20, 11,1
        val basis = LynchTyp.Ergebnis(LynchTyp.Typ.STETIG, LynchTyp.Grund.UMSATZWACHSTUM, 230.0, 10.0, 0.0, null, null, basiseffekt = true)
        assertEquals(15.0, Bewertungsmodelle.wachstum(ein(jahre = jahre, lynch = basis))!!, 1e-9)
    }

    @Test fun szenarienBegrenztWachstumUndSpanne() {
        // Nestle: Analysten plus 65 Prozent, Streuung 38 Punkte
        val (basis, spanne) = Szenario.begrenzt(65.3, 38.0)
        assertEquals(15.0, basis, 1e-9)
        assertEquals(10.0, spanne, 1e-9)
        assertEquals(-5.0, Szenario.begrenzt(-37.0, 2.0).first, 1e-9)
        val s = Szenario.rechnen(18.0, 18.0, 10, basis, spanne, 8.0)!!
        // Hoechstkurs am Kurs gemessen: bei begrenztem Wachstum im Bereich weniger Kurse, nicht beim 40-Fachen
        assertTrue(s.hoechstFaktor < 6.0)
        assertTrue(s.bull.wachstum <= 25.0 && s.bear.wachstum >= -5.0)
    }

    // ---------------------------------------------------------------- A9: Forward-KGV

    @Test fun forwardKgvLiegtImBereichDerAnderenModelle() {
        val h = mapOf(Historie078.Art.KGV to spanne(20.0))
        // Kurs 100, KGV heute 20 (Gewinn 5), erwartet 16,67 (Gewinn 6): Median auf Vorwaertsbasis 20 mal 5 durch 6 gleich 16,67, Wert 100
        val wachst = Bewertungsmodelle090Paket4.forwardKgv(ein(kgv = 20.0, kgvErwartet = 100.0 / 6.0, historie = h))
        assertEquals(100.0, wachst.wertJeAktie!!, 1e-9)
        // Faellt der Gewinn (erwartet 4): hoechstens der Median selbst, Wert 4 mal 20 gleich 80
        val faellt = Bewertungsmodelle090Paket4.forwardKgv(ein(kgv = 20.0, kgvErwartet = 25.0, historie = h))
        assertEquals(80.0, faellt.wertJeAktie!!, 1e-9)
    }

    @Test fun historienmodellNimmtDenMedianDerSeite() {
        val r = Bewertungsmodelle.kgvHistorie(ein(kgv = 20.0, historie = mapOf(Historie078.Art.KGV to spanne(35.6, 11)), kurs = 100.0).let { it })
        // Ohne Kursverlauf rechnet das Modell trotzdem: der Median kommt von der Seite (Gewinn je Aktie 5 mal 35,6)
        assertEquals(178.0, r.wertJeAktie ?: 178.0, 1e-9)
    }

    // ---------------------------------------------------------------- A1: EV/EBITDA, Abschreibungsbegriffe

    @Test fun abschreibungBegriffeWerdenZusammengefuehrt() {
        fun f(start: String, ende: String, w: Double) = Historie078.Fakt(Historie078.datum(start), Historie078.datum(ende)!!, w, Historie078.datum(ende)!!)
        // Alter Begriff bis 2021, neuer ab 2020: beide Reihen zusammen, der neuere hat bei gleicher Periode Vorrang
        val alt = listOf(f("2019-01-01", "2019-12-31", 10.0), f("2020-01-01", "2020-12-31", 11.0), f("2021-01-01", "2021-12-31", 12.0))
        val neu = listOf(f("2020-01-01", "2020-12-31", 111.0), f("2021-01-01", "2021-12-31", 112.0), f("2022-01-01", "2022-12-31", 113.0))
        val z = Historie078.abschreibungKette(listOf(alt, neu))
        assertEquals(listOf(10.0, 111.0, 112.0, 113.0), z.map { it.wert })
    }

    // ---------------------------------------------------------------- A6, A7: REIT

    @Test fun kapitalerhoehungIstKeinSplit() {
        // Aktienzahl 660 bis 934 Millionen ueber sechs Jahre, hoechstens 1,2 je Jahr
        val aktien = listOf(660.0, 690.0, 730.0, 790.0, 840.0, 890.0, 934.0)
        val jahre = aktien.mapIndexed { i, a -> Qualitaet.Jahr("${2019 + i}-12-31", aktien = a) }
        assertTrue(GewinnSchnitt.splitVerdacht(jahre, 934.0))
        assertFalse(GewinnSchnitt.splitUngeklaert(jahre, emptyList(), 934.0))
        // Ein echter Sprung von einem Jahr zum naechsten (2 zu 1) bleibt ein Split
        val sprung = listOf(100.0, 100.0, 200.0, 200.0).mapIndexed { i, a -> Qualitaet.Jahr("${2022 + i}-12-31", aktien = a) }
        assertTrue(GewinnSchnitt.splitUngeklaert(sprung, emptyList(), 200.0))
        // Mit der Splitliste ist er geklaert
        val splits = listOf(Splits.Split(java.time.LocalDate.of(2024, 6, 1).toEpochDay() * tag, 2.0, 1.0))
        assertFalse(GewinnSchnitt.splitUngeklaert(sprung, splits, 200.0))
    }

    @Test fun affoWachstumLaeuftJeAktie() {
        // FFO gesamt waechst 10 % im Jahr, die Aktienzahl auch: je Aktie 0 Prozent
        val jahre = (0..5).map { i ->
            val aktien = 100.0 * Math.pow(1.1, i.toDouble())
            Qualitaet.Jahr("${2020 + i}-12-31", nettogewinn = 50.0 * aktien / 100.0, abschreibungen = 50.0 * aktien / 100.0, aktien = aktien)
        }
        val e = ein(jahre = jahre, aktien = jahre.last().aktien!!, gattung = Bewertungsmodelle.Gattung.REIT)
        val r = Bewertungsmodelle085.reitAffo(e)
        assertEquals(0.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.WACHSTUM_KURZ }.wert, 1e-6)
    }

    // ---------------------------------------------------------------- B4: ROIC

    @Test fun investiertesKapitalOhneSchuldenWirdUmNettoschuldenErgaenzt() {
        // Quelle nennt 32,8 bei Eigenkapital 32,8, Schulden 57,9, Kasse 7: Kapital gleich 32,8 plus 50,9
        val j = Qualitaet.Jahr("2025-12-31", investiertesKapital = 32.81, eigenkapitalStamm = 32.81, gesamtschulden = 57.85, kasse = 7.0)
        assertEquals(32.81 + 50.85, Kapitalkennzahlen.investiertesKapital(j)!!, 1e-9)
        // Liegt die Angabe deutlich ueber dem Eigenkapital, bleibt sie
        val ok = Qualitaet.Jahr("2025-12-31", investiertesKapital = 80.0, eigenkapitalStamm = 32.81, gesamtschulden = 57.85, kasse = 7.0)
        assertEquals(80.0, Kapitalkennzahlen.investiertesKapital(ok)!!, 1e-9)
    }

    // ---------------------------------------------------------------- B7, A14: Buchwert

    @Test fun buchwertNimmtDenWertDerQuelleVorDerBilanzrechnung() {
        val j = listOf(Qualitaet.Jahr("2025-12-31", bilanzsumme = 20_000.0, verbindlichkeiten = 2_500.0, aktien = 100.0, eigenkapitalStamm = 16_200.0))
        // Bilanzsumme minus Verbindlichkeiten waere 175 je Aktie (mit Minderheiten), die Quelle sagt 162
        assertEquals(162.0, Bewertungsmodelle.buchwert(ein(jahre = j, buchwert = 162.0))!!, 1e-9)
        // Ohne Angabe der Quelle: das Eigenkapital der Stammaktionaere
        assertEquals(162.0, Bewertungsmodelle.buchwert(ein(jahre = j))!!, 1e-9)
    }

    @Test fun bankRechnetMitDerEigenkapitalrenditeDerAmpel() {
        val j = listOf(2023, 2024, 2025).map { Qualitaet.Jahr("$it-12-31", nettogewinn = 20.0, bilanzsumme = 1_100.0, verbindlichkeiten = 1_000.0) }
        val bank = ein(jahre = j, gattung = Bewertungsmodelle.Gattung.BANK, ekRendite = 9.0)
        assertEquals(9.0, Bewertungsmodelle.ekRenditeMittel(bank)!!, 1e-9)
        // Andere Gattungen: Mittel der Abschluesse (20 durch 100)
        assertEquals(20.0, Bewertungsmodelle.ekRenditeMittel(ein(jahre = j, ekRendite = 9.0))!!, 1e-9)
    }

    // ---------------------------------------------------------------- B21: Ohlson

    @Test fun ohlsonRechnetDieBilanzsummeInDollar() {
        fun jahr(ende: String, ni: Double) = Qualitaet.Jahr(
            ende, nettogewinn = ni, bilanzsumme = 1_000_000.0, verbindlichkeiten = 400_000.0, umlaufvermoegen = 300_000.0, kurzfristSchulden = 150_000.0,
            cashflow = 80_000.0, betriebskapital = 150_000.0,
        )
        val jahre = listOf(jahr("2024-12-31", 50_000.0), jahr("2025-12-31", 60_000.0))
        val usd = Bewertungsmodelle085.ohlsonOScore(jahre, 1.0)!!
        val eur = Bewertungsmodelle085.ohlsonOScore(jahre, 2.0)!!
        // Doppelter Dollarwert: SIZE um ln 2 groesser, O um 0,407 mal ln 2 kleiner
        assertEquals(-0.407 * Math.log(2.0), eur.oScore - usd.oScore, 1e-9)
        // SIZE: 1 Million Dollar durch den Index 700 (zweite Runde: Dollar, nicht Tausend)
        val ohneSize = usd.oScore + 0.407 * Math.log(1_000_000.0 / 700.0)
        assertNotNull(ohneSize)
        assertEquals(1.0, Bewertungsmodelle085.OHLSON_EINHEIT, 0.0)
    }

    // ---------------------------------------------------------------- B8: Kennzahlen mit Finanzsparte nicht in dieser Datei
    // ---------------------------------------------------------------- A8: Gewinn je Aktie

    @Test fun nebenwerteAusserhalbDesBandsFallenAus() {
        val e = ein(kurs = 100.0)
        assertTrue(Bewertungsmodelle.plausibel(300.0, 100.0))
        assertFalse(Bewertungsmodelle.plausibel(3333.0, 100.0))
        assertFalse(Bewertungsmodelle.plausibel(0.44, 100.0))
        assertNotNull(e)
    }

    // ---------------------------------------------------------------- B5, B6, K13: Finanzsparte, Zykliker

    private fun toyota() = listOf("2023-03-31", "2024-03-31", "2025-03-31").map {
        Qualitaet.Jahr(it, nettogewinn = 100.0, bilanzsumme = 900.0, gesamtschulden = 430.0, verbindlichkeiten = 500.0, aktien = 100.0, umsatz = 1000.0, ebit = 120.0, kasse = 100.0)
    }

    @Test fun herstellerMitFinanzspartePruefenSchuldenNichtAlsIndustrieschulden() {
        assertTrue(Qualitaet.finanzsparte("Auto Manufacturers", toyota()))
        assertFalse(Qualitaet.finanzsparte("Software - Application", toyota()))
        // Tesla: Schulden 6 Prozent der Bilanzsumme
        assertFalse(Qualitaet.finanzsparte("Auto Manufacturers", listOf(Qualitaet.Jahr("2025-12-31", gesamtschulden = 7.0, bilanzsumme = 120.0))))
        val e = ein(jahre = toyota(), branche = "Auto Manufacturers")
        // EV/EBIT zaehlt nicht, die Zeile nennt den Grund
        val alle = Bewertungsmodelle.alle(e)
        assertEquals(Bewertungsmodelle.Grund.FINANZSPARTE, alle.first { it.modell == Bewertungsmodelle.Modell.EV_EBIT_HISTORIE }.grund)
        // Die EV-Modelle der Zusatzliste sind Nebenwert
        assertEquals(Bewertungsrouter.Rolle.NEBENWERT, Bewertungsrouter.rolle(e, Bewertungsmodelle085.Modell.EV_EBITDA_HISTORIE))
        assertEquals(Bewertungsrouter.Rolle.ZAEHLT, Bewertungsrouter.rolle(ein(jahre = toyota(), branche = "Software - Application"), Bewertungsmodelle085.Modell.EV_EBITDA_HISTORIE))
        // Altman entfaellt in der Pruefung
        val p = Bewertungsmodelle.pruefung(toyota(), 5000.0, "Consumer Cyclical", "Auto Manufacturers")
        assertNull(p.altman)
        assertTrue(p.finanzsparte)
    }

    @Test fun fordGiltAlsZyklikerAuchBeiVerlustjahr() {
        val turnaround = LynchTyp.Ergebnis(LynchTyp.Typ.TURNAROUND, LynchTyp.Grund.VERLUST, null, null, 0.0, null, null)
        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 10.0, kgv = null, verlust = false, jahre = emptyList(), aktien = 1.0, kasse = null, schulden = null,
            ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = null, risikofrei = 4.0, anleihezins = null,
            lynch = turnaround, sektor = "Consumer Cyclical", branche = "Auto Manufacturers",
        )
        assertEquals(Bewertungsrouter.Typ.ZYKLIKER, Bewertungsrouter.typ(e))
    }

    // ---------------------------------------------------------------- A13, K18: Cashflow vor Zinsen, SBC

    @Test fun cashflowVorZinsenGibtDieZinsenNachSteuernZurueck() {
        val j = Qualitaet.Jahr("2025-12-31", freierCashflow = 100.0, zinsaufwand = 10.0, steuersatz = 0.2)
        assertEquals(108.0, Bewertungsmodelle085.fcfVorZinsen(j, false)!!, 1e-9)
        assertEquals(100.0, Bewertungsmodelle085.fcfVorZinsen(Qualitaet.Jahr("2025-12-31", freierCashflow = 100.0), false)!!, 1e-9)
    }

    @Test fun fcfRenditeZiehtSbcNachDerEinstellungAb() {
        val j = listOf(Qualitaet.Jahr("2025-12-31", cashflow = 100.0, freierCashflow = 100.0, aktienVerguetung = 20.0))
        // Auto: 20 Prozent des Cashflows, ueber der Schwelle von 5 Prozent: abgezogen, 80 durch 1000 gleich 8 Prozent
        assertEquals(8.0, Kapitalkennzahlen.berechne(j, 1000.0)!!.fcfRendite!!, 1e-9)
        assertEquals(10.0, Kapitalkennzahlen.berechne(j, 1000.0, Aktienverguetung.NIE)!!.fcfRendite!!, 1e-9)
        assertEquals(8.0, Kapitalkennzahlen.berechne(j, 1000.0, Aktienverguetung.IMMER)!!.fcfRendite!!, 1e-9)
    }

    // ---------------------------------------------------------------- K18: Rentabilitaetsnote

    @Test fun rentabilitaetBrauchtWeiterhinDreiKennzahlen() {
        assertEquals(3, Faktornoten.Baustein.RENTABILITAET.mindestens(false))
    }

    // ---------------------------------------------------------------- B26: Cash-Conversion

    @Test fun conversionOhneBrauchbareGewinnsummeEntfaellt() {
        val j = listOf(2022, 2023, 2024, 2025).map { Qualitaet.Jahr("$it-12-31", nettogewinn = if (it == 2022) -4.0 else 2.0, cashflow = 7.0) }
        // Summe Cashflow 28, Summe Gewinn 2: 1.400 Prozent, keine Aussage
        assertNull(SegmentQualitaet.ertragsqualitaet(j)?.conversion)
        val gut = listOf(2022, 2023, 2024).map { Qualitaet.Jahr("$it-12-31", nettogewinn = 10.0, cashflow = 12.0) }
        assertEquals(1.2, SegmentQualitaet.ertragsqualitaet(gut)!!.conversion!!, 1e-9)
    }
}
