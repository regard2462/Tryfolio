package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.KonzernTexte
import app.tryfolio.i18n.S
import app.tryfolio.ui.ExportBauer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.86 Durchsicht 2 (Bewertung und Bericht): Seite, Blatt und Bericht rechnen mit denselben Modellen, Zahlen und Regeln.
// Alle Werte erfunden.
class Fassung0212BewertungKonsistenzTest {

    private fun ms(iso: String): Long = LocalDate.parse(iso).toEpochDay() * 86_400_000L
    private fun kerze(iso: String, close: Double) = Candle(ms(iso), close, close, close, close)

    private fun eingabe(kurs: Double): Bewertungsmodelle.Eingabe {
        val kurse = listOf(kerze("2022-12-31", 80.0), kerze("2023-12-31", 100.0), kerze("2024-12-31", 120.0))
        val jahre = listOf(
            Qualitaet.Jahr("2022-12-31", nettogewinn = 400.0, umsatz = 2000.0, ebit = 500.0, freierCashflow = 400.0, aktien = 100.0, gesamtschulden = 500.0, kasse = 1500.0, steuersatz = 0.2),
            Qualitaet.Jahr("2023-12-31", nettogewinn = 480.0, umsatz = 2400.0, ebit = 600.0, freierCashflow = 500.0, aktien = 100.0, gesamtschulden = 500.0, kasse = 1500.0, steuersatz = 0.2),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 576.0, umsatz = 2880.0, ebit = 720.0, freierCashflow = 625.0, aktien = 100.0, gesamtschulden = 500.0, kasse = 2500.0, steuersatz = 0.2),
        )
        return Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = kurs, kgv = 22.0, verlust = false,
            jahre = jahre, aktien = 100.0, kasse = 2500.0, schulden = 500.0, ekRendite = 25.0, buchwertJeAktie = null,
            dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 3.5,
            anleihezins = 4.0, lynch = null, kursHistorie = kurse,
            // [0.90, dritte Runde] Ein Urteil braucht vier Modelle: das KGV der Branche ist das vierte zaehlende Modell dieser Eingabe
            brancheKgv = 20.0,
        )
    }

    // ---- A1: eine Quelle fuer Modellmenge, Median und Urteil

    @Test fun modellmengeMedianUndUrteilKommenAusEinerAuswertung() {
        val a = Bewertungsmodelle085.auswerten(eingabe(130.0), null, false)
        val g = a.gesamt
        assertNotNull(g)
        // Basis- und Zusatzmodelle zaehlen zusammen: dieselbe Zahl in der Spanne, in der Liste und im Urteil
        val basisZaehlend = a.zaehlendeBasis.count { it.anwendbar && it.modell.gesamt && (it.wertJeAktie ?: 0.0) > 0.0 }
        assertEquals(basisZaehlend + a.zaehlendeErweiterung.size, a.werte.size)
        assertEquals(a.werte.size, g!!.anzahl)
        assertTrue("Zusatzmodelle zaehlen mit", a.zaehlendeErweiterung.isNotEmpty())
        // Der Median des Urteils ist der Median genau dieser Werte
        val w = a.werte
        val median = if (w.size % 2 == 1) w[w.size / 2] else (w[w.size / 2 - 1] + w[w.size / 2]) / 2.0
        assertEquals(median, g.median, 1e-9)
        // Nur Basismodelle ergaeben eine andere Menge als die Seite: das war der Fehler (13 gegen 9 Modelle). Basismodelle mit zu kurzer Reihe zaehlen nicht (zweite Runde)
        assertTrue(a.werte.size > Bewertungsmodelle.werte(a.zaehlendeBasis).size)
    }

    @Test fun uneinheitlichGiltFuerSeiteUndBerichtNachDerselbenRegel() {
        // Werte weit auseinander: hoechster durch niedrigsten = 10 (ueber 5)
        val weit = Bewertungsmodelle.gesamt(emptyList(), 100.0, null, false, listOf(10.0, 20.0, 60.0, 100.0))!!
        assertTrue(Bewertungsmodelle085.uneinheitlich(weit, Runde17x.streuung(listOf(10.0, 20.0, 60.0, 100.0))))
        // Nah beieinander: kein Vorbehalt
        val eng = Bewertungsmodelle.gesamt(emptyList(), 100.0, null, false, listOf(80.0, 90.0, 100.0, 110.0))!!
        assertFalse(Bewertungsmodelle085.uneinheitlich(eng, Runde17x.streuung(listOf(80.0, 90.0, 100.0, 110.0))))
        // Ohne Urteil (kein Kurs) steht nichts da
        val ohneKurs = Bewertungsmodelle.gesamt(emptyList(), null, null, false, listOf(10.0, 20.0, 60.0, 100.0))!!
        assertFalse(Bewertungsmodelle085.uneinheitlich(ohneKurs, 10.0))
        assertEquals(Bewertungsmodelle085.STREUUNG_UNEINHEITLICH, ExportBericht.STREUUNG_UNEINHEITLICH, 0.0)
    }

    // ---- A2: Urteil und Begruendung nennen dieselbe Regel

    @Test fun begruendungNenntDieRegel_diesDasUrteilAusgeloestHat() {
        // Marge -18,3 % mit Kurs ueber allen Modellwerten: Verkaufen/Ueberbewertet wegen der Spanne, nicht wegen -25 %
        val h = Bewertungsmodelle.herleitung(-18.3, null, false, seite = 1)
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, h.ergebnis)
        assertTrue(h.spanne > 0)
        val de = ExportBauer.grundSatz(h, 7, true)
        assertTrue(de, de.contains("über allen 7 Modellwerten"))
        assertTrue(de, de.contains("-18,3") || de.contains("−18,3"))
        assertFalse(de, de.contains("25"))
        val en = ExportBauer.grundSatz(h, 7, false)
        assertTrue(en, en.contains("above all 7 model values"))
        // Ohne Spanne gilt die Grundschwelle und der Satz nennt sie
        val ohne = Bewertungsmodelle.herleitung(-44.8, null, false, seite = 0)
        assertTrue(ExportBauer.grundSatz(ohne, 7, true).contains("25"))
        // Waage klar dagegen: Marge reicht fuer Kaufen, das Urteil ist Halten, der Satz sagt warum
        val falle = Bewertungsmodelle.herleitung(40.0, -60, false, seite = 0)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, falle.ergebnis)
        assertTrue(ExportBauer.grundSatz(falle, 7, true).contains("Waage"))
    }

    // ---- A6: eingepreistes und bisheriges Wachstum aus derselben Rechnung, mit Zeitraum

    private fun alleTexte(d: ExportDaten, de: Boolean = true) =
        ExportBericht.bericht(d, de).flatMap { it.befehle }.filterIsInstance<SeitenText>().map { it.text }

    @Test fun wachstumImBerichtFolgtDerRechnungDerSeite() {
        val jahre = listOf(
            Qualitaet.Jahr("2022-12-31", nettogewinn = 100.0, umsatz = 1000.0),
            Qualitaet.Jahr("2023-12-31", nettogewinn = 140.0, umsatz = 1100.0),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 215.0, umsatz = 1200.0),
            Qualitaet.Jahr("2025-12-31", nettogewinn = 220.0, umsatz = 1300.0),
        )
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0, jahre = jahre,
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 30.0, gewinnJeAktie = 3.33),
            wachstum = ExportDaten.Wachstum(ReverseDcf.Ergebnis(15.6, false), 15.0, 63.5, "2021", "2025", 12.0),
        )
        for (de in listOf(true, false)) {
            val t = alleTexte(d, de)
            // Zahlen und Zeitraum der Seite, nicht die aus den Jahresabschluessen (dort waeren es 30,1 % fuer 2022 bis 2025)
            assertTrue(t.any { it.contains(ExportFormat.prozent(15.6, 1, de)) })
            assertTrue(t.any { it.contains(ExportFormat.prozent(63.5, 1, de, true)) })
            assertTrue(t.any { it.contains("2021") && it.contains("2025") })
            assertFalse(t.any { it.contains(ExportFormat.prozent(30.1, 1, de, true)) })
        }
    }

    // ---- A7: ein Abstand zum Kursziel, Basis Kurs

    @Test fun kurszielAbstandHatImmerDieBasisKurs() {
        assertEquals(-1.2, Kennzahlvergleich.abstandKursziel(351.6, 347.36)!!, 0.05)
        assertEquals(10.0, Kennzahlvergleich.abstandKursziel(100.0, 110.0)!!, 1e-9)
    }

    // ---- F2: geschaetztes erwartetes KGV mit Kennzeichnung

    @Test fun geschaetztesErwartetesKgvStehtImBerichtMitKennzeichnung() {
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0,
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 12.0, kgvErwartet = 10.5, kgvErwartetGeschaetzt = true, gewinnJeAktie = 8.3),
        )
        for (de in listOf(true, false)) {
            val t = alleTexte(d, de)
            assertTrue(t.contains(ExportTexte.text(de, "bew.kgvErwGeschaetzt")))
            assertFalse(t.any { it.contains(ExportTexte.text(de, "bew.nichtDa", listOf(if (de) "KGV erwartet" else "forward P/E"))) })
        }
        val echt = d.let {
            ExportDaten(symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0, multiplikatoren = ExportDaten.Multiplikatoren(kgv = 12.0, kgvErwartet = 10.5, gewinnJeAktie = 8.3))
        }
        assertFalse(alleTexte(echt).contains(ExportTexte.text(true, "bew.kgvErwGeschaetzt")))
    }

    // ---- F3: Zinssatz nur bei plausiblem Wert

    @Test fun zinssatzNurBeiPlausiblemWert() {
        // 60,29 Mrd. Zinsaufwand gegen 43.205 Mrd. Schulden: 0,14 %, kein Satz einer echten Schuld
        assertFalse(ExportBericht.zinssatzPlausibel(60.29 / 43_205.0 * 100.0))
        assertTrue(ExportBericht.zinssatzPlausibel(3.9 / 100.0 * 100.0))
        assertFalse(ExportBericht.zinssatzPlausibel(45.0))
        assertFalse(ExportBericht.zinssatzPlausibel(Double.NaN))
    }

    // ---- B4: die Deckung der Faelligkeiten laesst sich nachrechnen

    @Test fun deckungZeigtBeideOperanden() {
        val f = Kapitalverwendung.Faelligkeit("2026-09-26", listOf(10.0e9, 9.0e9, 5.0e9, 5.0e9, 4.0e9), 50.0e9, 57.0e9, 136.0e9)
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0, jahreWaehrung = "USD",
            kapital = Kapitalverwendung.Ergebnis(emptyList(), null, f),
        )
        for (de in listOf(true, false)) {
            val t = alleTexte(d, de)
            val tx = { k: String -> app.tryfolio.i18n.Kapital083Texte.text(de, k) }
            assertTrue(t.any { it.startsWith(tx("p.faellig.mittel")) || it == tx("p.faellig.mittel") })
            assertTrue(t.contains(tx("p.faellig.zwei")))
            // (57 + 136) / 19 = 10,2: beide Zahlen stehen da
            assertTrue(t.any { it.contains("193") })
            assertTrue(t.any { it.contains("19,00") || it.contains("19.00") })
        }
    }

    // ---- B5: Meldungen verschiedener Tage stehen mit Zeitraum, nicht unter einem Datum

    @Test fun insiderZeileMitMehrerenTagenNenntDenZeitraum() {
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0,
            insider = listOf(
                ExportDaten.InsiderZeile("2026-04-02", "Erika Muster", "CEO", false, 16.5e6),
                ExportDaten.InsiderZeile("2026-10-02", "Erika Muster", "CEO", false, 63.8e6),
                ExportDaten.InsiderZeile("2026-09-01", "Max Beispiel", "CFO", false, 1.0e6),
            ),
        )
        for (de in listOf(true, false)) {
            val t = alleTexte(d, de)
            assertTrue(t.contains(ExportFormat.iso("2026-04-02", de)))
            assertTrue(t.contains(ExportTexte.text(de, "ins.bis", listOf(ExportFormat.iso("2026-10-02", de)))))
            // Die Einzelmeldung bleibt mit ihrem einen Datum
            assertTrue(t.contains(ExportFormat.iso("2026-09-01", de)))
        }
    }

    // ---- B6: Organigramm auf Deutsch

    @Test fun organeUndRegionenStehenAufDeutsch() {
        assertEquals("Verwaltungsrat", KonzernTexte.text(true, "org.board"))
        assertEquals("Geschäftsleitung", KonzernTexte.text(true, "org.officers"))
        assertEquals("Amerika", ExportBericht.regionName("Americas Segment", true))
        assertEquals("Übriges Asien-Pazifik", ExportBericht.regionName("Rest Of Asia Pacific Segment", true))
        assertEquals("Vorsitz mit operativer Rolle", RollenTitel.deutsch("Executive Chair"))
    }

    // ---- Sichtpruefung: Bericht mit erfundenen Werten als Text (und als PDF im Build-Ordner)

    @Test fun berichtUrteilBegruendungUndModellmengeSindStimmig() {
        val h = Bewertungsmodelle.herleitung(-18.3, null, false, seite = 1)
        val namen = listOf("DCF", "Graham-Zahl", "Lynch", "Ertragswert", "Gordon", "KGV Historie", "KGV Branche", "EV/FCF", "Entity-FCF", "EVA", "Dividenden-H")
        val werte = listOf(175.0, 190.0, 210.0, 240.0, 260.0, 280.0, 297.3, 300.0, 305.0, 308.1, 250.0)
        val zeilen = namen.indices.map { i -> ExportDaten.ModellZeile(namen[i], "${werte[i]} USD", "", "", werte[i]) }
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 351.6, stand = "01.12.2026 23:31",
            modelle = zeilen,
            urteil = ExportDaten.Urteil(
                einstufung = "Überbewertet", kursziel = 297.3, sicherheitsmarge = -0.183, einordnung = "Kurs über allen Modellwerten",
                methode = "Median", stufe = Bewertungsmodelle.Einstufung.VERKAUFEN, anzahl = zeilen.size,
                grund = ExportBauer.grundSatz(h, zeilen.size, true), waehrung = "USD",
            ),
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 39.4, gewinnJeAktie = 8.91),
            wachstum = ExportDaten.Wachstum(ReverseDcf.Ergebnis(15.6, false), 20.0, 14.2, "2022", "2025", 11.0),
        )
        val seiten = ExportBericht.bericht(d, true)
        val t = seiten.flatMap { it.befehle }.filterIsInstance<SeitenText>().map { it.text }
        assertTrue(t.any { it.contains("Warum ") && it.contains("über allen 11 Modellwerten") })
        assertFalse(t.any { it.contains("überbewertet gilt unter") })
        // Ausgabe fuer die Sichtpruefung im Build-Ordner (nicht im Repo)
        val dir = java.io.File("build/fix2").apply { mkdirs() }
        java.io.File(dir, "fix2-bew-bericht.pdf").writeBytes(ExportPdf.schreiben(seiten, "Testwerk"))
        java.io.File(dir, "fix2-bew-bericht.txt").writeText(t.joinToString("\n"))
    }

    // ---- C3: Marker Optionen, kein loses Zahlwort

    @Test fun markerOptionenNenntCallsUndPuts() {
        val wert = S.sgOptionenWert(1, 1, 0)
        assertFalse(wert, wert.startsWith("1  "))
        assertTrue(wert, wert.contains("Call") && wert.contains("0 Put"))
        assertTrue(S.sgOptionenWert(5, 3, 2).contains("3") && S.sgOptionenWert(5, 3, 2).contains("2"))
    }
}
