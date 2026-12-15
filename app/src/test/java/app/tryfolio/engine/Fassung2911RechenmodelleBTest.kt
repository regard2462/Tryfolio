package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [29.11. RM-2, RM-3, RM-7, RM-8, RM-9, RM-17, RM-18, RM-21, RM-22, RM-25] Alle Sollwerte von Hand (Python) nachgerechnet.
class Fassung2911RechenmodelleBTest {

    // ------------------------------------------------------------ RM-2
    private fun gewinn(ende: String, netto: Double?) = Qualitaet.Jahr(ende = ende, nettogewinn = netto)

    @Test fun wachstumNutztDenKalenderabstand() {
        // 100, 110, (2019 fehlt), 133,1, 146,41 von Ende 2017 bis Ende 2021: genau 10 % in vier Jahren. Mit der Zahl der Werte
        // (Exponent 1/3) kaemen 13,5 % heraus.
        val luecke = listOf(
            gewinn("2017-12-31", 100.0), gewinn("2018-12-31", 110.0), gewinn("2019-12-31", null),
            gewinn("2020-12-31", 133.1), gewinn("2021-12-31", 146.41),
        )
        assertEquals(10.0, Bewertungsmodelle.wachstum(luecke)!!, 1e-6)
        // ohne Luecke wie bisher
        val voll = listOf(gewinn("2021-12-31", 100.0), gewinn("2022-12-31", 110.0), gewinn("2023-12-31", 121.0))
        assertEquals(10.0, Bewertungsmodelle.wachstum(voll)!!, 1e-6)
        // direkte Reihe: 100 auf 200 in zwei Jahren (Ende 2020 bis Ende 2022) sind 41,42 %
        assertEquals(41.4214, ReverseDcf.bisherMitStichtag(listOf("2020-12-31" to 100.0, "2022-12-31" to 200.0))!!, 1e-3)
        // unlesbarer Stichtag: Zahl der Eintraege wie bisher (100, 110, 121 gleich 10 %)
        assertEquals(10.0, ReverseDcf.bisherMitStichtag(listOf("a" to 100.0, "b" to 110.0, "c" to 121.0))!!, 1e-9)
        // Abstand unter einem halben Jahr oder nicht positiv: keine Angabe
        assertNull(ReverseDcf.bisherMitStichtag(listOf("2022-06-30" to 100.0, "2022-09-30" to 110.0)))
        assertNull(ReverseDcf.bisherMitStichtag(listOf("2020-12-31" to -5.0, "2022-12-31" to 10.0)))
    }

    // ------------------------------------------------------------ RM-3
    private fun jahr(ende: String, netto: Double, dividenden: Double? = null, rueckkauf: Double? = null) = Qualitaet.Jahr(
        ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, aktien = 100.0, dividenden = dividenden, rueckkauf = rueckkauf,
    )

    private fun eingabe(jahre: List<Qualitaet.Jahr>, ausschuettung: Double = 0.0) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = jahre, aktien = 100.0, kasse = null,
        schulden = null, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = ausschuettung, dividendenrendite5J = 0.0,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
    )

    // Eigenkapital 400, Gewinne 100, 110, 121: Eigenkapitalrendite im Mittel 27,5833 %, Kosten 7 %, Buchwert 4 je Aktie
    private fun jahre3(dividenden: Double? = null, rueckkauf: Double? = null) = listOf(
        jahr("2021-12-31", 100.0), jahr("2022-12-31", 110.0), jahr("2023-12-31", 121.0, dividenden, rueckkauf),
    )

    @Test fun residualMitThesaurierungFuerAlle() {
        fun wert(e: Bewertungsmodelle.Eingabe) = Bewertungsmodelle.residualeinkommen(e).wertJeAktie!!
        // keine Angabe: 50 % Ausschuettung gelten, Wert 14,2970 mit omega 0,9 (0.90; mit 0,7 waren es 10,4866)
        assertEquals(14.2970, wert(eingabe(jahre3())), 1e-3)
        // Quote des Anbieters 20 %: mehr Einbehalt, Wert 17,5169 (mit 0,7: 12,1043)
        assertEquals(17.5169, wert(eingabe(jahre3(), ausschuettung = 20.0)), 1e-3)
        // Dividende 10 plus Rueckkauf 30 bei Gewinn 121 sind 33,06 %: Wert 16,0160 (mit 0,7: 11,3562)
        assertEquals(16.0160, wert(eingabe(jahre3(dividenden = 10.0, rueckkauf = 30.0))), 1e-3)
        // die hoehere Quote gilt: Anbieter 20 % gegen 33,06 % aus dem Abschluss
        assertEquals(16.0160, wert(eingabe(jahre3(dividenden = 10.0, rueckkauf = 30.0), ausschuettung = 20.0)), 1e-3)
        // tiefer Verlust: Rendite nur bis minus 50 %, Wert minus 2,65, also kein Wert
        val tief = jahre3().map { it.copy(nettogewinn = -400.0) }
        assertEquals(Bewertungsmodelle.Grund.WERT_NEGATIV, Bewertungsmodelle.residualeinkommen(eingabe(tief)).grund)
    }

    // ------------------------------------------------------------ RM-7
    private fun pj(ende: String, lang: Double?, gesamt: Double? = null, kurzFinanz: Double? = null) = Qualitaet.Jahr(
        ende = ende, bilanzsumme = 1000.0, umsatz = 1000.0, nettogewinn = 50.0, langfristSchulden = lang, gesamtschulden = gesamt, kurzfristFinanzschulden = kurzFinanz,
    )

    private fun schuldenPunkt(j: Qualitaet.Jahr, v: Qualitaet.Jahr): Boolean? =
        Qualitaet.piotroski(listOf(v, j))!!.pruefungen.first { it.punkt == Qualitaet.Punkt.SCHULDEN_SINKEN }.erfuellt

    @Test fun piotroskiSchuldenOhneGratispunkt() {
        // beide Jahre mit Wert: 50 gegen 100 gesunken
        assertEquals(true, schuldenPunkt(pj("2023-12-31", 50.0), pj("2022-12-31", 100.0)))
        // Wert nur im Vorjahr, im Jahr keine Angabe zu Schulden: nicht pruefbar (frueher Gratispunkt)
        assertNull(schuldenPunkt(pj("2023-12-31", null), pj("2022-12-31", 100.0)))
        // Gesamtschulden 300 mit kurzfristigen Finanzschulden 100 ergeben 200 langfristig: gestiegen gegen 100, kein Punkt
        assertEquals(false, schuldenPunkt(pj("2023-12-31", null, gesamt = 300.0, kurzFinanz = 100.0), pj("2022-12-31", 100.0)))
        // Gesamtschulden 0 in beiden Jahren: schuldenfrei, Punkt erfuellt
        assertEquals(true, schuldenPunkt(pj("2023-12-31", null, gesamt = 0.0), pj("2022-12-31", null, gesamt = 0.0)))
    }

    // ------------------------------------------------------------ RM-8
    private fun kerzen(): List<Candle> {
        val start = LocalDate.parse("2021-06-01").toEpochDay()
        return (0 until 400).map { Candle((start + it) * 86_400_000L, 100.0, 100.0, 100.0, 100.0) }
    }

    private fun bandJahr(abschreibungen: Double?) = Qualitaet.Jahr(
        ende = "2020-12-31", umsatz = 1000.0, ebit = 100.0, bilanzsumme = 1000.0, verbindlichkeiten = 500.0, aktien = 10.0, nettogewinn = 80.0,
        abschreibungen = abschreibungen, gesamtschulden = 0.0, kasse = 0.0,
    )

    @Test fun evEbitdaBandOhneAbschreibungenFaelltAus() {
        val ohne = Historie078.basenAusJahren(listOf(bandJahr(null)))
        assertTrue(Historie078.raster(Historie078.Art.EV_EBITDA, ohne, kerzen(), 1.0).isEmpty())
        // KUV bleibt: Boersenwert 10 mal 100 = 1000 durch Umsatz 1000 = 1,0
        val kuv = Historie078.raster(Historie078.Art.KUV, ohne, kerzen(), 1.0)
        assertTrue(kuv.isNotEmpty())
        kuv.forEach { assertEquals(1.0, it.wert, 1e-9) }
        // mit Abschreibungen 20: EBITDA 120, EV 1000, also 8,3333
        val mit = Historie078.basenAusJahren(listOf(bandJahr(20.0)))
        val ev = Historie078.raster(Historie078.Art.EV_EBITDA, mit, kerzen(), 1.0)
        assertTrue(ev.isNotEmpty())
        ev.forEach { assertEquals(1000.0 / 120.0, it.wert, 1e-9) }
    }

    // ------------------------------------------------------------ RM-9
    private fun bJahr(ende: String, umlauf: Double, sach: Double) = Qualitaet.Jahr(
        ende = ende, umsatz = 1000.0, bilanzsumme = 1000.0, forderungen = 100.0, bruttogewinn = 400.0, umlaufvermoegen = umlauf, sachanlagen = sach,
        abschreibungen = 50.0, vertriebVerwaltung = 100.0, kurzfristSchulden = 200.0, langfristSchulden = 100.0, kasse = 50.0,
    )

    @Test fun beneishAqiMitMindestnenner() {
        // Rest im Vorjahr 1 - 999/1000 = 0,001, im Jahr 1 - 900/1000 = 0,1: Nenner zaehlt mindestens 0,05, AQI = 2,0 (statt 100)
        val k = Beneish.kennzahlen(bJahr("2023-12-31", 500.0, 400.0), bJahr("2022-12-31", 600.0, 399.0))!!
        assertEquals(2.0, k.getValue(Beneish.Kennzahl.AQI), 1e-9)
        // Rest im Vorjahr 0,2: keine Wirkung der Untergrenze, AQI = 0,1 / 0,2 = 0,5
        val k2 = Beneish.kennzahlen(bJahr("2023-12-31", 500.0, 400.0), bJahr("2022-12-31", 400.0, 400.0))!!
        assertEquals(0.5, k2.getValue(Beneish.Kennzahl.AQI), 1e-9)
    }

    // ------------------------------------------------------------ RM-17, RM-18
    private val jetzt = 1_800_000_000_000L

    private fun hat(f: BullBear.Fakten, k: BullBear.Kennzahl) = BullBear.auswerten(f, emptyList(), jetzt).any { it.kennzahl == k }

    @Test fun zyklischNurBeiFallendemGewinnOderUmsatz() {
        val fallend = BullBear.Fakten(branche = "Industrials", industrie = "Specialty Industrial Machinery", gewinnWachstum = -0.2)
        assertTrue(hat(fallend, BullBear.Kennzahl.ZYKLISCH))
        assertTrue(hat(fallend.copy(gewinnWachstum = 0.1, umsatzWachstum = -0.03), BullBear.Kennzahl.ZYKLISCH))
        // beides steigt: kein Malus
        assertFalse(hat(fallend.copy(gewinnWachstum = 0.1, umsatzWachstum = 0.05), BullBear.Kennzahl.ZYKLISCH))
        // ohne Angabe zum Wachstum: kein Malus
        assertFalse(hat(fallend.copy(gewinnWachstum = 0.0), BullBear.Kennzahl.ZYKLISCH))
        // Halbleiter sind ausgenommen, auch bei fallendem Umsatz
        assertFalse(hat(BullBear.Fakten(branche = "Technology", industrie = "Semiconductors", umsatzWachstum = -0.1), BullBear.Kennzahl.ZYKLISCH))
    }

    @Test fun hoheRenditeNichtBeiExtremerVerschuldung() {
        val f = BullBear.Fakten(branche = "Consumer Cyclical", industrie = "Restaurants", eigenkapitalRendite = 0.3, gewinnMarge = 0.2, marktwert = 1000.0)
        assertTrue(hat(f.copy(schulden = 100.0), BullBear.Kennzahl.RENDITE_HOCH))
        // Nettoschulden 900 ueber 50 % des Boersenwerts: kein Pluspunkt, dafuer zaehlt SCHULDEN
        val hebel = f.copy(schulden = 900.0)
        assertFalse(hat(hebel, BullBear.Kennzahl.RENDITE_HOCH))
        assertTrue(hat(hebel, BullBear.Kennzahl.SCHULDEN))
        // Kasse senkt die Nettoschulden unter die Grenze (900 minus 500 = 400): Pluspunkt bleibt
        assertTrue(hat(f.copy(schulden = 900.0, kasse = 500.0), BullBear.Kennzahl.RENDITE_HOCH))
    }

    // ------------------------------------------------------------ RM-21, RM-22
    private fun mm(symbol: String, branche: String) = Marktmacht.Eingabe(symbol, branche, null, emptyList(), listOf(10.0, 10.0, 10.0), listOf(5.0, 5.0, 5.0))

    @Test fun marktmachtOhneKapitalrenditeBeiBanken() {
        val bank = Marktmacht.auswerten(listOf("A", "B", "C", "D", "E").map { mm(it, "BANKEN") })
        // nur die Ruhe der Marge (Variationskoeffizient 0 gibt 100 Punkte)
        assertEquals(100.0, bank.getValue("A").teile.getValue(Marktmacht.Teil.BESTAENDIGKEIT), 1e-9)
        assertNull(bank.getValue("A").angaben.renditeMin)
        // Industrie: Mittel aus Kapitalrendite (niedrigste 5 % ergibt 25) und Ruhe 100 gleich 62,5
        val sonst = Marktmacht.auswerten(listOf("A", "B", "C", "D", "E").map { mm(it, "SOFTWARE") })
        assertEquals(62.5, sonst.getValue("A").teile.getValue(Marktmacht.Teil.BESTAENDIGKEIT), 1e-9)
    }

    @Test fun reitSchuldenSkalaFlacher() {
        assertEquals(0.0, Aktienfinder.schuldenPunkte(2.5), 1e-9)
        assertEquals(50.0, Aktienfinder.schuldenPunkte(1.25), 1e-9)
        // REIT: bei Schulden je Eigenkapital 2,5 noch 50 Punkte, null erst bei 5
        assertEquals(50.0, Aktienfinder.schuldenPunkte(2.5, reit = true), 1e-9)
        assertEquals(0.0, Aktienfinder.schuldenPunkte(5.0, reit = true), 1e-9)
    }

    // ------------------------------------------------------------ RM-25
    @Test fun registerAbzugNurMitSanktionsregime() {
        // 100 Treffer im Register, aber kein Regime (Schweiz, Vereinigtes Koenigreich, Zypern, USA): kein Abzug, 80 bleiben 80
        assertEquals(80.0, LandRisiko.punkte(LandRisiko.Fakten(wgi = 80.0, openSanctions = 100))!!, 1e-9)
        assertTrue(LandRisikoBausteine.zerlegen(LandRisiko.Fakten(wgi = 80.0, openSanctions = 100)).none { it.key == "REGISTER" })
        // mit Regime der EU: 80 minus 6 (Regime) minus 5 (ab 50 Treffern) gleich 69
        assertEquals(69.0, LandRisiko.punkte(LandRisiko.Fakten(wgi = 80.0, sanktionenEu = 1, openSanctions = 100))!!, 1e-9)
        // 5 bis 49 Treffer: minus 3 plus 6 fuer das Regime, also 71
        assertEquals(71.0, LandRisiko.punkte(LandRisiko.Fakten(wgi = 80.0, sanktionenUs = 1, openSanctions = 20))!!, 1e-9)
        assertEquals(-3.0, LandRisikoBausteine.zerlegen(LandRisiko.Fakten(wgi = 80.0, sanktionenUs = 1, openSanctions = 20)).first { it.key == "REGISTER" }.wert, 1e-9)
    }
}
