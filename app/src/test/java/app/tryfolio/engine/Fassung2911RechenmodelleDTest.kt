package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsmodelle.Grund
import app.tryfolio.engine.Bewertungsmodelle.Modell
import app.tryfolio.ui.bbPunktText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [29.11. RM-11, RM-12, RM-16, RM-18 (ROA), RM-19, RM-20, RM-23, RM-24, RM-26] Alle Sollwerte sind von Hand nachgerechnet.
class Fassung2911RechenmodelleDTest {

    // ------------------------------------------------------------ RM-11
    private fun erg(m: Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)
    private fun aus(m: Modell, g: Grund) = Bewertungsmodelle.Ergebnis(m, null, emptyList(), false, g)

    private fun bankErgebnisse(mitResidual: Boolean) = listOf(
        // [0.90, dritte Runde] vier zaehlende Modelle auch ohne Residualeinkommen (Mindestzahl fuer ein Urteil)
        erg(Modell.GORDON, 100.0), erg(Modell.LYNCH, 100.0), erg(Modell.KGV_HISTORIE, 100.0), erg(Modell.KUV_HISTORIE, 100.0),
        if (mitResidual) erg(Modell.RESIDUAL, 100.0) else aus(Modell.RESIDUAL, Grund.KEIN_BUCHWERT),
        aus(Modell.DCF, Grund.BANK), aus(Modell.GRAHAM_ZAHL, Grund.BANK),
    )

    @Test fun bankOhneBuchwertmodellKeinUnterbewertet() {
        // Kurs 60 gegen Median 100: Sicherheitsmarge 40 %, ueber der Schwelle 25 %
        val ohne = Bewertungsmodelle.gesamt(bankErgebnisse(false), 60.0)!!
        assertEquals(40.0, ohne.sicherheitsmarge!!, 1e-9)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, ohne.herleitung!!.basis)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, ohne.einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, ohne.einordnung)
        assertTrue(ohne.herleitung!!.bankFalle)
        // Mit Residualeinkommen (bilanzbasiert) bleibt es bei Unterbewertet
        val mit = Bewertungsmodelle.gesamt(bankErgebnisse(true), 60.0)!!
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, mit.einstufung)
        assertFalse(mit.herleitung!!.bankFalle)
        // Residualeinkommen unter dem Kurs (50 gegen 60): die Bilanz widerspricht, kein Unterbewertet
        val schwach = bankErgebnisse(true).map { if (it.modell == Modell.RESIDUAL) erg(Modell.RESIDUAL, 50.0) else it }
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.gesamt(schwach, 60.0)!!.einstufung)
        // Ohne Bank (kein Grund BANK) wie bisher
        val industrie = Bewertungsmodelle.gesamt(bankErgebnisse(false).filter { it.grund != Grund.BANK }, 60.0)!!
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, industrie.einstufung)
        // Teuer bleibt teuer: Kurs 140 gegen Median 100 (Marge minus 40 Prozent) bleibt Ueberbewertet
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, Bewertungsmodelle.gesamt(bankErgebnisse(false), 140.0)!!.einstufung)
        // Der Satz der Herleitung steht in beiden Sprachen da
        for (de in listOf(true, false)) {
            val z = app.tryfolio.i18n.BewertungsmodelleTexte.herleitung(de, ohne, "100", "60", null, { "$it" }, { "$it" }, { "$it" })
            assertTrue(z.any { it.contains(if (de) "Buchwert-Basis" else "book-value") })
        }
    }

    // ------------------------------------------------------------ RM-12
    private fun jahr(ende: String, umsatz: Double? = null, ebit: Double? = null, schulden: Double? = null, kasse: Double? = null) = Qualitaet.Jahr(
        ende = ende, aktien = 100.0, umsatz = umsatz, ebit = ebit, gesamtschulden = schulden, kasse = kasse,
    )

    private fun kerze(tag: String, close: Double) = Candle(LocalDate.parse(tag).toEpochDay() * 86_400_000L, close, close, close, close)

    private val kurse = listOf(kerze("2021-12-31", 40.0), kerze("2022-12-31", 75.0), kerze("2023-12-31", 90.0))

    private fun eingabe(
        j: List<Qualitaet.Jahr>, kasse: Double? = null, schulden: Double? = null, umsatzTtm: Double? = null, ebitTtm: Double? = null,
    ) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = kasse,
        schulden = schulden, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null, kursHistorie = kurse, umsatzTtm = umsatzTtm, ebitTtm = ebitTtm,
    )

    @Test fun evEbitUndKuvMitLetztenZwoelfMonaten() {
        val ev = (2021..2023).map { jahr("$it-12-31", ebit = 500.0, schulden = 200.0, kasse = 100.0) }
        // Median der Jahre: (Boersenwert + 200 - 100) / 500 = 8,2, 15,2, 18,2 gibt 15,2. Ohne Angaben der letzte Abschluss: 75
        assertEquals(75.0, Bewertungsmodelle.evEbitHistorie(eingabe(ev)).wertJeAktie!!, 1e-9)
        // EBIT 600, Kasse 300, Schulden 100 heute: (15,2 * 600 - 100 + 300) / 100 = 93,2
        assertEquals(93.2, Bewertungsmodelle.evEbitHistorie(eingabe(ev, kasse = 300.0, schulden = 100.0, ebitTtm = 600.0)).wertJeAktie!!, 1e-9)
        // Nur EBIT der letzten zwoelf Monate, Bilanz vom Abschluss: (15,2 * 600 - 200 + 100) / 100 = 90,2
        assertEquals(90.2, Bewertungsmodelle.evEbitHistorie(eingabe(ev, ebitTtm = 600.0)).wertJeAktie!!, 1e-9)
        // Nur die Bilanz von heute: (15,2 * 500 - 100 + 300) / 100 = 78,0
        assertEquals(78.0, Bewertungsmodelle.evEbitHistorie(eingabe(ev, kasse = 300.0, schulden = 100.0)).wertJeAktie!!, 1e-9)
        // Verlust in den letzten zwoelf Monaten
        assertEquals(Grund.VERLUST, Bewertungsmodelle.evEbitHistorie(eingabe(ev, ebitTtm = -10.0)).grund)
        // KUV: Median 7,5 mal Umsatz / 100 Aktien: Abschluss 1000 gibt 75, letzte zwoelf Monate 1200 geben 90
        val kuv = (2021..2023).map { jahr("$it-12-31", umsatz = 1000.0) }
        assertEquals(75.0, Bewertungsmodelle.kuvHistorie(eingabe(kuv)).wertJeAktie!!, 1e-9)
        assertEquals(90.0, Bewertungsmodelle.kuvHistorie(eingabe(kuv, umsatzTtm = 1200.0)).wertJeAktie!!, 1e-9)
    }

    // ------------------------------------------------------------ RM-16 und RM-18
    private fun kennzahlen(f: BullBear.Fakten) = BullBear.auswerten(f, emptyList(), 0L).mapNotNull { it.kennzahl }
    private fun punkt(f: BullBear.Fakten, k: BullBear.Kennzahl) = BullBear.auswerten(f, emptyList(), 0L).firstOrNull { it.kennzahl == k }

    @Test fun aktionaersrenditeMitRueckkaeufen() {
        val basis = BullBear.Fakten(kurs = 100.0, marktwert = 1000.0, dividendenRendite = 0.01, ausschuettung = 0.2, rueckkaufRendite = 0.03, freierCashflow = 80.0, gewinnMarge = 0.1)
        // 1 % Dividende plus 3 % Rueckkaeufe = 4 % (40 bei Boersenwert 1000), Cashflow 80 deckt es
        val p = punkt(basis, BullBear.Kennzahl.DIVIDENDE_SOLIDE)!!
        assertEquals(listOf(1.0, 20.0, 3.0), p.werte.map { Math.round(it * 1e9) / 1e9 })
        // Cashflow 30 deckt 40 nicht
        assertNull(punkt(basis.copy(freierCashflow = 30.0), BullBear.Kennzahl.DIVIDENDE_SOLIDE))
        // Ohne Rueckkaeufe zaehlt 1 % Dividende nicht
        assertNull(punkt(basis.copy(rueckkaufRendite = 0.0), BullBear.Kennzahl.DIVIDENDE_SOLIDE))
        // Zusammen unter 3 %: kein Punkt
        assertNull(punkt(basis.copy(rueckkaufRendite = 0.015), BullBear.Kennzahl.DIVIDENDE_SOLIDE))
        // Dividende traegt den Punkt, der Cashflow deckt die Rueckkaeufe nicht: der Rueckkaufanteil steht nicht im Satz
        val ungedeckt = punkt(BullBear.Fakten(dividendenRendite = 0.035, ausschuettung = 0.5, rueckkaufRendite = 0.01, marktwert = 1000.0, freierCashflow = 30.0), BullBear.Kennzahl.DIVIDENDE_SOLIDE)!!
        assertEquals(0.0, ungedeckt.werte[2], 1e-12)
        assertTrue(bbPunktText(ungedeckt, "USD", app.tryfolio.i18n.De) { "$it" }.startsWith("Dividendenrendite"))
        // Die Dividende allein bleibt wie bisher: 3,5 % bei Ausschuettung 50 %
        val allein = punkt(BullBear.Fakten(dividendenRendite = 0.035, ausschuettung = 0.5), BullBear.Kennzahl.DIVIDENDE_SOLIDE)!!
        assertEquals(0.0, allein.werte[2], 1e-12)
        // Ungedeckte Dividende (Quote 90 %) blockiert auch die Rueckkaeufe
        assertNull(punkt(basis.copy(ausschuettung = 0.9), BullBear.Kennzahl.DIVIDENDE_SOLIDE))
        // Texte in beiden Sprachen
        val de = bbPunktText(p, "USD", app.tryfolio.i18n.De) { "$it" }
        val en = bbPunktText(p, "USD", app.tryfolio.i18n.En) { "$it" }
        assertTrue(de, de.startsWith("Aktionärsrendite") && de.contains("Rückkäufe"))
        assertTrue(en, en.startsWith("Shareholder yield") && en.contains("buybacks"))
        val ohneRk = bbPunktText(allein, "USD", app.tryfolio.i18n.De) { "$it" }
        assertTrue(ohneRk, ohneRk.startsWith("Dividendenrendite"))
    }

    @Test fun hoheEigenkapitalrenditeMitGesamtkapitalrendite() {
        // Schulden 800 bei Boersenwert 1000 und Kasse 0: ueber der Grenze 0,5 (hohe Verschuldung)
        val hebel = BullBear.Fakten(eigenkapitalRendite = 0.25, gewinnMarge = 0.1, schulden = 800.0, marktwert = 1000.0)
        assertFalse(BullBear.Kennzahl.RENDITE_HOCH in kennzahlen(hebel))
        assertFalse(BullBear.Kennzahl.RENDITE_HOCH in kennzahlen(hebel.copy(roa = 0.05)))
        assertTrue(BullBear.Kennzahl.RENDITE_HOCH in kennzahlen(hebel.copy(roa = 0.08)))
        assertTrue(BullBear.Kennzahl.RENDITE_HOCH in kennzahlen(hebel.copy(roa = 0.07)))
        // Ohne hohe Verschuldung wie bisher
        assertTrue(BullBear.Kennzahl.RENDITE_HOCH in kennzahlen(hebel.copy(schulden = 100.0)))
    }

    // ------------------------------------------------------------ RM-19
    @Test fun finderWaageMitBilanzsignalenUndHinweis() {
        val d = Aktienfinder.Daten(symbol = "X", name = "X", kgv = 20.0, mitDetails = true, fScore = 2.0, zone = Qualitaet.Zone.GEFAEHRDET)
        val w = BullBear.ausFinderDaten(d, 0L)!!
        val k = w.punkte.mapNotNull { it.kennzahl }
        assertTrue(BullBear.Kennzahl.PIOTROSKI_SCHWACH in k)
        assertTrue(BullBear.Kennzahl.BILANZ_GEFAEHRDET in k)
        assertTrue(w.eingeschraenkt)
        // Piotroski 2 (1,0) und Altman (1,5) zaehlen als Bilanz-Cluster hoechstens 2,5: Waage minus 100
        assertEquals(-100, w.wert)
        // Gute Bilanz: keine der beiden Punkte
        val gut = BullBear.ausFinderDaten(d.copy(fScore = 8.0, zone = Qualitaet.Zone.SICHER, marge = 25.0), 0L)
        assertFalse(gut?.punkte.orEmpty().any { it.kennzahl == BullBear.Kennzahl.PIOTROSKI_SCHWACH || it.kennzahl == BullBear.Kennzahl.BILANZ_GEFAEHRDET })
        // Die Waage der Wertpapierseite ist nicht eingeschraenkt
        assertFalse(BullBear.waage(listOf(BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.MARGE_HOCH)))!!.eingeschraenkt)
        // Rueckkaeufe und Gesamtkapitalrendite aus den Feldern des Finders
        val feld = Aktienfinder.Daten(
            symbol = "X", name = "X", kgv = 20.0, mitDetails = true, dividende = 1.0, boersenwert = 1000.0, freierCashflow = 80.0,
            werte = mapOf(FinderVorlagen.Feld.RUECKKAUF_RENDITE to 3.0, FinderVorlagen.Feld.AUSSCHUETTUNG to 20.0),
        )
        assertTrue(BullBear.Kennzahl.DIVIDENDE_SOLIDE in BullBear.ausFinderDaten(feld, 0L)!!.punkte.mapNotNull { it.kennzahl })
        assertFalse(BullBear.Kennzahl.DIVIDENDE_SOLIDE in BullBear.ausFinderDaten(feld.copy(werte = feld.werte - FinderVorlagen.Feld.RUECKKAUF_RENDITE), 0L)!!.punkte.mapNotNull { it.kennzahl })
        val hebel = Aktienfinder.Daten(symbol = "X", name = "X", kgv = 20.0, mitDetails = true, eigenkapitalRendite = 25.0, marge = 10.0, schulden = 800.0, kasse = 0.0, boersenwert = 1000.0)
        assertFalse(BullBear.Kennzahl.RENDITE_HOCH in BullBear.ausFinderDaten(hebel, 0L)!!.punkte.mapNotNull { it.kennzahl })
        assertTrue(BullBear.Kennzahl.RENDITE_HOCH in BullBear.ausFinderDaten(hebel.copy(werte = mapOf(FinderVorlagen.Feld.ROA to 8.0)), 0L)!!.punkte.mapNotNull { it.kennzahl })
    }

    // ------------------------------------------------------------ RM-20, RM-23, RM-24
    @Test fun imKursErwartungMischtMehrjahreswachstum() {
        // Sprung 40 % wird auf 25 gedeckelt, Fuenfjahreswert 10: Mittel 17,5
        assertEquals(17.5, Aktienfinder.imKursErwartung(40.0, 10.0)!!, 1e-9)
        assertEquals(12.0, Aktienfinder.imKursErwartung(null, 12.0)!!, 1e-9)
        assertEquals(10.0, Aktienfinder.imKursErwartung(10.0, null)!!, 1e-9)
        assertEquals(25.0, Aktienfinder.imKursErwartung(40.0, null)!!, 1e-9)
        assertEquals(25.0, Aktienfinder.imKursErwartung(null, 80.0)!!, 1e-9)
        assertNull(Aktienfinder.imKursErwartung(null, null))
        // Dellenjahr: Gewinn faellt heuer 80 % und springt 100 % zurueck, Fuenfjahreswert 5 gibt (25 + 5) / 2 = 15 statt 25
        assertEquals(15.0, Aktienfinder.imKursErwartung(100.0, 5.0)!!, 1e-9)
    }

    @Test fun marginMedianMitVerlustfirmen() {
        // Sechs Firmen einer Branche: Marge -10, -5, 0, 10, 20, 30: Median mit Verlusten (0 + 10) / 2 = 5, nur Gewinner waere 20
        val margen = listOf(-10.0, -5.0, 0.0, 10.0, 20.0, 30.0)
        assertEquals(5.0, Aktienfinder.medianMitVerlusten(margen)!!, 1e-9)
        assertNull(Aktienfinder.medianMitVerlusten(margen.take(4)))
        val liste = margen.mapIndexed { i, m -> Aktienfinder.Daten(symbol = "S$i", name = "S$i", branche = "X", marge = m) }
        val e = Aktienfinder.bewerten(liste).first { it.symbol == "S3" }
        // Marge 10 bei Median 5: absolut 30 + 28 = 58, relativ 50 + 12,5 = 62,5, Mittel 60,25
        assertEquals(60.25, e.kennzahlen[Aktienfinder.Kennzahl.MARGE]!!, 1e-9)
    }

    @Test fun margeGegenBranchenmedian() {
        // 20 % bei Median 10 %: absolut 30 + 56 = 86, relativ 50 + 25 = 75, Mittel 80,5
        assertEquals(80.5, Aktienfinder.margeRelativPunkte(20.0, 10.0), 1e-9)
        assertEquals(86.0, Aktienfinder.margeRelativPunkte(20.0, null), 1e-9)
        // 5 % bei Median 25 %: absolut 44, relativ 0, Mittel 22
        assertEquals(22.0, Aktienfinder.margeRelativPunkte(5.0, 25.0), 1e-9)
        // Gleich dem Median: relativ 50
        assertEquals((Aktienfinder.margePunkte(8.0) + 50.0) / 2.0, Aktienfinder.margeRelativPunkte(8.0, 8.0), 1e-9)
    }

    @Test fun gesamtpunktzahlOhneNeutralfuellung() {
        val g = Aktienfinder.Bereich.entries.associateWith { it.gewicht.toDouble() }
        // Nur Bewertung (25) und Qualitaet (15) haben Daten: Schnitt (25 * 80 + 15 * 60) / 40 = 72,5, Abdeckung 40 %,
        // Faktor 0,5 + 0,5 * 0,4 = 0,7: 50 + 22,5 * 0,7 = 65,75 (vorher mit Fuellwert 50: 50 + 22,5 * 0,4 = 59)
        val teil = mapOf<Aktienfinder.Bereich, Double?>(Aktienfinder.Bereich.BEWERTUNG to 80.0, Aktienfinder.Bereich.QUALITAET to 60.0)
        assertEquals(65.75, Aktienfinder.gesamt(teil, g), 1e-9)
        // Volle Abdeckung: unveraendert der Gewichtsschnitt
        val voll = Aktienfinder.Bereich.entries.associateWith<Aktienfinder.Bereich, Double?> { 80.0 }
        assertEquals(80.0, Aktienfinder.gesamt(voll, g), 1e-9)
        // Keine Daten: 50
        assertEquals(50.0, Aktienfinder.gesamt(emptyMap(), g), 1e-9)
        // Alle Bereiche bei 50 bleiben 50, egal wie viele fehlen
        assertEquals(50.0, Aktienfinder.gesamt(mapOf<Aktienfinder.Bereich, Double?>(Aktienfinder.Bereich.BEWERTUNG to 50.0), g), 1e-9)
    }

    // ------------------------------------------------------------ RM-26
    private fun satz(code: String, kopf: Double? = null, wachstum: Double? = null, inflation: Double? = null, schulden: Double? = null, leistung: Double? = null): Imf.Datensatz {
        val werte = HashMap<String, HashMap<String, Map<Int, Double>>>()
        fun einzeln(kennung: String, v: Double?) { if (v != null) werte.getOrPut(kennung) { HashMap() }[code] = mapOf(2026 to v) }
        einzeln(Imf.BIP_KOPF_KKP, kopf); einzeln(Imf.INFLATION, inflation); einzeln(Imf.SCHULDEN, schulden); einzeln(Imf.LEISTUNG, leistung)
        wachstum?.let { w -> werte.getOrPut(Imf.WACHSTUM) { HashMap() }[code] = (2024..2028).associateWith { w } }
        return Imf.Datensatz(0L, werte, 3)
    }

    private fun punkte(d: Imf.Datensatz, code: String, b: GlobusGesamt.Bereich) = GlobusGesamt.bereiche(d, code, 2026, null).first { it.bereich == b }.punkte

    @Test fun wachstumsskalaFolgtDemEinkommen() {
        assertEquals(7.0, GlobusGesamt.wachstumObergrenze(null), 1e-9)
        assertEquals(7.0, GlobusGesamt.wachstumObergrenze(4_000.0), 1e-9)
        assertEquals(7.0, GlobusGesamt.wachstumObergrenze(1_000.0), 1e-9)
        assertEquals(4.0, GlobusGesamt.wachstumObergrenze(40_000.0), 1e-9)
        assertEquals(4.0, GlobusGesamt.wachstumObergrenze(120_000.0), 1e-9)
        // Mitte im Logarithmus: 4000 * Wurzel(10) = 12649,11 gibt 5,5
        assertEquals(5.5, GlobusGesamt.wachstumObergrenze(4_000.0 * Math.sqrt(10.0)), 1e-9)
        // 4 % Wachstum: reiches Land (40.000) 100 Punkte, armes (4.000) (4 + 2) / (7 + 2) = 66,67
        assertEquals(100.0, punkte(satz("X", kopf = 40_000.0, wachstum = 4.0), "X", GlobusGesamt.Bereich.WACHSTUM), 1e-9)
        assertEquals(200.0 / 3.0, punkte(satz("X", kopf = 4_000.0, wachstum = 4.0), "X", GlobusGesamt.Bereich.WACHSTUM), 1e-9)
        // Ohne Einkommen die alte Skala
        assertEquals(200.0 / 3.0, punkte(satz("X", wachstum = 4.0), "X", GlobusGesamt.Bereich.WACHSTUM), 1e-9)
    }

    @Test fun reservewaehrungMitWeiterenGrenzen() {
        // Schulden 150 %, Inflation 2 % (100 Punkte): Reserve (150 - 250) / (30 - 250) = 45,4545, Mittel 72,7273; sonst 0, Mittel 50
        assertEquals((100.0 / 2.2 + 100.0) / 2.0, punkte(satz("USA", schulden = 150.0, inflation = 2.0), "USA", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        assertEquals(50.0, punkte(satz("DEU", schulden = 150.0, inflation = 2.0), "DEU", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        // Leistungsbilanz minus 10 %: Reserve (-10 + 15) / 15 = 33,33, sonst 0
        assertEquals((100.0 / 3.0 + 100.0) / 2.0, punkte(satz("JPN", leistung = -10.0, inflation = 2.0), "JPN", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        assertEquals(50.0, punkte(satz("FRA", leistung = -10.0, inflation = 2.0), "FRA", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        // Schulden unter 30 % bleiben bei 100 in beiden Faellen
        assertEquals(100.0, punkte(satz("CHE", schulden = 20.0, inflation = 2.0), "CHE", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        assertTrue("USA" in GlobusGesamt.RESERVEWAEHRUNG && "DEU" !in GlobusGesamt.RESERVEWAEHRUNG)
    }
}
