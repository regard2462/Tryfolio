package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.ExportTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Export einer Aktie: Seitenaufbau je nach Daten, Hinweis "Keine Anlageberatung" auf jeder Seite und neben jedem Urteil, PDF.
class Fassung081ExportTest {

    private fun jahr(ende: String, f: Double) = Qualitaet.Jahr(
        ende = ende, umsatz = 1000.0 * f, nettogewinn = 100.0 * f, bilanzsumme = 2000.0, verbindlichkeiten = 800.0, cashflow = 150.0 * f,
        bruttogewinn = 400.0 * f, umlaufvermoegen = 900.0, kurzfristSchulden = 400.0, langfristSchulden = 300.0, aktien = 100.0,
    )

    private fun nurKurs() = ExportDaten(symbol = "TST", name = "Testfirma AG", waehrung = "USD", kurs = 123.45, aenderung = 1.2, stand = "14.11.2026 12:00")

    private fun kurve() = List(250) { 100.0 + it * 0.2 }

    private fun voll(urteil: Boolean = true): ExportDaten {
        val jahre = listOf(jahr("2023-12-31", 1.0), jahr("2024-12-31", 1.1), jahr("2025-12-31", 1.2))
        return ExportDaten(
            symbol = "TST", name = "Testfirma AG", waehrung = "USD", kurs = 123.45, aenderung = -0.8, stand = "14.11.2026 12:00",
            kurve = kurve(), kurveVon = "14.11.2025", kurveBis = "13.11.2026", sektor = "Technologie", branche = "Software", land = "USA",
            mitarbeiter = 1200, beschreibung = "Testfirma entwickelt Software. ".repeat(20), segmente = listOf(Konzern.Segment("Cloud", 0.6), Konzern.Segment("Lizenzen", 0.4)),
            jahre = jahre, jahreWaehrung = "USD", piotroski = Qualitaet.piotroski(jahre),
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 25.0, kbv = 6.0, kuv = 5.0, evEbitda = 18.0, boersenwert = 5e9, brancheKgv = 22.0),
            modelle = listOf(ExportDaten.ModellZeile("Ertragswert", "130 USD", "Rendite 8 %", "+5 %")),
            urteil = if (urteil) ExportDaten.Urteil("Halten", 130.0, 0.05, "Bewertung nahe am Modellwert", "Mittel aus drei Modellen", "110 bis 150 USD") else null,
            analysten = ExportDaten.Analysten(20, 2.1, 100.0, 135.0, 170.0),
            dividende = DividendenUeberblick.Werte(1.5, 1.2, 5.0, 30.0, null, null, listOf(2022 to 1.0, 2023 to 1.1, 2024 to 1.2), 2, 4.0, null),
            insider = listOf(ExportDaten.InsiderZeile("2026-10-01", "Max Muster", "CEO", true, 250_000.0), ExportDaten.InsiderZeile("2026-09-01", "Eva Beispiel", "CFO", false, 90_000.0)),
            insiderQuellen = listOf("sec", "bafin"),
            halter = listOf(ExportDaten.Halter("Beispiel Vermögensverwaltung GmbH", 5.2, "2026-08-01")),
            historie = listOf(ExportDaten.Historie("KGV", List(12) { 18.0 + it }, 22.0, 25.0), ExportDaten.Historie("KUV", List(12) { 3.0 + it * 0.1 }, 3.5, 4.0)),
            landRisiko = ExportDaten.LandDaten("USA", 62.0, listOf("BASIS" to 70.0, "STRUKTUR" to -3.0), listOf("Präsidialrepublik")),
            konzern = ExportDaten.KonzernDaten("Mutter Holding", listOf("Max Muster" to "CEO"), 12, 5, null),
            szenarien = ExportDaten.SzenarienDaten(
                listOf(ExportDaten.SzenarioZeile("Ölpreis +30 %", -0.08, -0.02), ExportDaten.SzenarioZeile("Zinsen steigen", null, null, 1)),
                listOf(ExportDaten.Krise("Zinswende 2022", "03.01.2022 bis 12.10.2022", -0.35, -0.25)), 1.2,
                listOf(ExportDaten.Ereignis("Taiwan", true, "Zulieferer in Taiwan"), ExportDaten.Ereignis("Hormus", false, "")),
            ),
            markt = ExportDaten.MarktDaten("S&P 500", 0.12, 0.05, 17.0, 4.2, 0.2, List(60) { 100.0 + it }, List(60) { 100.0 + it * 0.5 }),
            nachrichten = listOf(ExportDaten.Nachricht("Testfirma meldet Zahlen", "Beispielquelle", "13.11.2026")),
        )
    }

    private fun mitQuellen(d: ExportDaten): ExportDaten {
        d.quellen = listOf("Yahoo Finance" to "Nutzung nach Bedingungen des Anbieters", "SEC" to "Gemeinfrei", "Weltbank" to "CC BY 4.0", "Strom" to "")
        return d
    }

    private fun texte(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>().map { it.text }

    @Test fun kapitelNurMitDaten() {
        assertTrue(ExportBericht.kapitel(nurKurs()).isEmpty())
        assertEquals(listOf(ExportKapitel.QUELLEN), ExportBericht.kapitel(ExportDaten("TST", "T", kurve = kurve())))
        val k = ExportBericht.kapitel(voll())
        for (e in ExportKapitel.entries) if (e != ExportKapitel.QUELLEN) assertTrue(e.name, e in k)
        assertEquals(ExportKapitel.QUELLEN, k.last())
        // ohne Modelle und Urteil entfaellt das Kapitel
        val ohne = ExportDaten("TST", "T", jahre = listOf(jahr("2024-12-31", 1.0)))
        assertEquals(listOf(ExportKapitel.BILANZ, ExportKapitel.QUELLEN), ExportBericht.kapitel(ohne))
        assertFalse(ExportKapitel.MODELLE in ExportBericht.kapitel(voll().let { v -> ExportDaten(v.symbol, v.name, jahre = v.jahre) }))
    }

    @Test fun jedeSeiteTraegtDenHinweis() {
        for (de in listOf(true, false)) {
            val hinweis = ExportTexte.text(de, "fuss.keine")
            val kurz = ExportBericht.kurzuebersicht(voll(), de)
            assertEquals(1, kurz.size)
            val bericht = ExportBericht.bericht(voll(), de)
            assertTrue(bericht.size >= 3)
            for (s in kurz + bericht) assertTrue(texte(s).any { it == hinweis })
        }
        assertTrue(ExportTexte.text(true, "fuss.keine").contains("Keine Anlageberatung"))
        assertTrue(ExportTexte.text(false, "fuss.keine").contains("Not investment advice"))
    }

    @Test fun jedesUrteilTraegtDenHinweisDirektDaneben() {
        for (de in listOf(true, false)) {
            val hinweis = ExportTexte.text(de, "urteil.hinweis")
            assertTrue(hinweis.contains(if (de) "Keine Anlageberatung" else "Not investment advice"))
            val kurz = ExportBericht.kurzuebersicht(voll(), de).first()
            // Fusszeile und Urteilskasten: mindestens zwei Hinweise auf der Seite, einer direkt unter der Einstufung
            assertTrue(texte(kurz).count { it == hinweis } >= 1)
            val einstufung = kurz.befehle.filterIsInstance<SeitenText>().first { it.text == "Halten" }
            val dicht = kurz.befehle.filterIsInstance<SeitenText>().first { it.text == hinweis }
            assertTrue(dicht.y > einstufung.y && dicht.y - einstufung.y < 120f)
            val bericht = ExportBericht.bericht(voll(), de)
            // Kapitel Bewertungsmodelle: Urteil mit Hinweis auf derselben Seite
            val seite = bericht.drop(1).first { s -> texte(s).contains("Halten") }
            assertTrue(texte(seite).contains(hinweis))
        }
    }

    @Test fun ohneUrteilKeinKasten() {
        val k = ExportBericht.kurzuebersicht(voll(urteil = false), true).first()
        assertFalse(texte(k).contains(ExportTexte.text(true, "urteil.hinweis")))
    }

    @Test fun pdfIstEinGueltigesDokument() {
        val seiten = ExportBericht.bericht(voll(), true)
        val pdf = ExportPdf.schreiben(seiten, "Testfirma AG Bericht")
        val s = pdf.map { (it.toInt() and 255).toChar() }.joinToString("")
        assertTrue(s.startsWith("%PDF-1.4"))
        assertTrue(s.trimEnd().endsWith("%%EOF"))
        assertEquals(seiten.size, ExportPdf.seitenZahl(pdf))
        val start = s.substringAfter("startxref\n").substringBefore("\n").trim().toInt()
        assertTrue(s.startsWith("xref", start))
        // jeder Querverweis zeigt auf "<n> 0 obj"
        val eintraege = s.substring(start).lines().filter { it.endsWith(" 00000 n ") }
        eintraege.forEachIndexed { i, z -> assertTrue(s.startsWith("${i + 1} 0 obj", z.substring(0, 10).toInt())) }
        // Umlaute und Euro stehen als WinAnsi-Byte, nicht als Fragezeichen
        val u = ExportPdf.schreiben(listOf(ExportSeite(595f, 842f, listOf(SeitenText(10f, 20f, ExportSchrift.bereinigen("Größe 5 € – ok"), 9f, false, 0)))), "t")
        val us = u.map { (it.toInt() and 255).toChar() }.joinToString("")
        assertTrue(us.contains("Größe 5 \u0080 \u0096 ok"))
    }

    @Test fun kurzuebersichtOhneKartenDatenBleibtLeerOhneAbsturz() {
        val seiten = ExportBericht.kurzuebersicht(nurKurs(), false)
        assertEquals(1, seiten.size)
        assertEquals(1, ExportBericht.bericht(nurKurs(), false).size)
        assertNotNull(ExportPdf.schreiben(seiten, "x"))
    }

    @Test fun zahlenUndDatum() {
        assertEquals("1.234,50", ExportFormat.zahl(1234.5, 2, true))
        assertEquals("1,234.50", ExportFormat.zahl(1234.5, 2, false))
        assertEquals("-0,5", ExportFormat.zahl(-0.5, 1, true))
        assertEquals("0,0", ExportFormat.zahl(-0.001, 1, true))
        assertEquals("+12,0 %", ExportFormat.prozent(12.0, 1, true, true))
        assertEquals("2,50 Mrd.", ExportFormat.kompakt(2.5e9, true))
        assertEquals("2.50 B", ExportFormat.kompakt(2.5e9, false))
        assertEquals("14.11.2026", ExportFormat.iso("2026-11-14", true))
        assertEquals("14 Nov 2026", ExportFormat.iso("2026-11-14", false))
        assertEquals("01.01.1970", ExportFormat.datum(0L, true))
        assertEquals("14.11.2026", ExportFormat.tag(ExportRechnung.tage("2026-11-14")!!, true))
    }

    @Test fun namenWerdenNieGetrennt() {
        val z = ExportSchrift.umbrechen("Donaudampfschifffahrtsgesellschaftskapitaen Meier", 9f, true, 60f)
        assertEquals("Donaudampfschifffahrtsgesellschaftskapitaen", z.first())
        assertEquals(2, z.size)
        assertTrue(ExportSchrift.breite("Mmm", 10f) > ExportSchrift.breite("iii", 10f))
    }

    @Test fun krisenRueckgang() {
        val tag = 86_400_000L
        val start = ExportRechnung.tage("2020-02-19")!!
        val kerzen = (0..40).map { i -> Candle((start + i) * tag, 0.0, 0.0, 0.0, if (i < 20) 100.0 - i else 80.0 + (i - 20)) }
        assertEquals(-0.2, ExportRechnung.rueckgang(kerzen, "2020-02-19", "2020-03-30")!!, 1e-9)
        assertNull(ExportRechnung.rueckgang(kerzen, "2019-01-01", "2020-03-30"))
        assertNull(ExportRechnung.rueckgang(kerzen.take(5), "2020-02-19", "2020-03-30"))
    }

    @Test fun textsindInBeidenSprachenVollstaendig() {
        assertEquals(ExportTexte.schluessel(true), ExportTexte.schluessel(false))
        for (k in ExportTexte.schluessel(true)) {
            assertTrue(k, ExportTexte.text(true, k).isNotBlank())
            assertTrue(k, ExportTexte.text(false, k).isNotBlank())
        }
        // Platzhalter in beiden Sprachen gleich
        for (k in ExportTexte.schluessel(true)) {
            val a = Regex("\\{\\d\\}").findAll(ExportTexte.alle(true).getValue(k)).map { it.value }.toSet()
            val b = Regex("\\{\\d\\}").findAll(ExportTexte.alle(false).getValue(k)).map { it.value }.toSet()
            assertEquals(k, a, b)
        }
        // Texte ohne Gedankenstrich
        for (de in listOf(true, false)) for ((k, v) in ExportTexte.alle(de)) assertFalse(k, v.contains('—') || v.contains('–'))
    }

    @Test fun quellenKommenAusDerListeDerApp() {
        val d = mitQuellen(voll())
        val kurz = ExportBericht.kurzuebersicht(d, true).first()
        assertTrue(texte(kurz).any { it.startsWith("Quellen: Yahoo Finance (Nutzung nach Bedingungen des Anbieters), SEC (Gemeinfrei)") })
        val bericht = ExportBericht.bericht(d, true)
        val alle = bericht.flatMap { texte(it) }
        assertTrue(alle.contains("Weltbank") && alle.contains("CC BY 4.0 (mit Namensnennung)"))
        assertTrue(alle.contains("Strom"))
        // Ohne Quellen steht keine Quellenzeile am Fuss
        assertFalse(texte(ExportBericht.kurzuebersicht(voll(), true).first()).any { it.startsWith("Quellen:") })
        // Kennungen: Insiderquellen und Kapitel bestimmen die Liste; Yahoo nur bei aktiviertem Yahoo-Opt-in
        val ids = ExportBericht.quellenIds(voll())
        for (e in listOf("sec", "bafin", "gleif", "wikipedia", "land:worldbank", "news", "modelle", "cboe")) assertTrue(e, e in ids)
        assertFalse("yahoo", "yahoo" in ids)
        assertTrue(ExportBericht.quellenIds(ExportDaten("TST", "T", kurve = kurve())).isEmpty())
        assertEquals(listOf("yahoo"), ExportBericht.quellenIds(ExportDaten("TST", "T", kurve = kurve(), yahooGenutzt = true)))
    }

    @Test fun insiderOhneBetragUndGemischteWaehrungen() {
        val d = ExportDaten(
            "TST", "T", insider = listOf(
                ExportDaten.InsiderZeile("2026-10-01", "A", "CEO", true, null, "EUR"),
                ExportDaten.InsiderZeile("2026-10-02", "B", "CFO", false, 100.0, "USD"),
                ExportDaten.InsiderZeile("2026-10-03", "C", "CFO", true, 50.0, "EUR"),
            ),
        )
        assertEquals(listOf(ExportKapitel.INSIDER, ExportKapitel.QUELLEN), ExportBericht.kapitel(d))
        val seiten = ExportBericht.bericht(d, true)
        val alle = seiten.flatMap { texte(it) }
        // gemischte Waehrungen: kein Gesamtbetrag, die Zeile ohne Betrag steht mit Strich
        assertTrue(alle.count { it == "–" } >= 3)
        // nur grosse Halter reichen fuer das Kapitel
        assertEquals(ExportKapitel.INSIDER, ExportBericht.kapitel(ExportDaten("TST", "T", halter = listOf(ExportDaten.Halter("X", 3.0, "")))).first())
    }

    @Test fun historieEreignisseUndHalterErscheinen() {
        val alle = ExportBericht.bericht(voll(), true).flatMap { texte(it) }
        assertTrue(alle.contains(ExportTexte.text(true, "hist.titel")))
        assertTrue(alle.contains("Median 22,00×"))
        assertTrue(alle.contains(ExportTexte.text(true, "sz.ereignisse")))
        assertTrue(alle.contains(ExportTexte.text(true, "sz.betroffen")))
        assertTrue(alle.contains("5,2 %"))
        // Nur die Historie reicht fuer das Bewertungskapitel
        val k = ExportBericht.kapitel(ExportDaten("TST", "T", historie = listOf(ExportDaten.Historie("KGV", List(8) { 10.0 + it }, 12.0, 15.0))))
        assertTrue(ExportKapitel.BEWERTUNG in k)
    }

    @Test fun umschriftStattFragezeichen() {
        assertEquals("Gazprom", ExportSchrift.bereinigen("Газпром"))
        assertEquals("Ellada", ExportSchrift.bereinigen("Ελλάδα"))
        assertEquals("Sisecam", ExportSchrift.bereinigen("Şişecam"))
        assertEquals("Lódz", ExportSchrift.bereinigen("Łódź"))
        assertEquals("Skoda Hrdinu", ExportSchrift.bereinigen("Škoda Hrdinů").replace("ů", "u"))
        assertEquals("ABC", ExportSchrift.bereinigen("株式会社ABC"))
        assertFalse(ExportSchrift.bereinigen("Яндекс Łukasiewicz").contains('?'))
    }

    // ---------------------------------------------------------------- Auf einen Blick (Pro und Kontra)

    private fun pro(de: Boolean, key: String, vararg w: String) = ExportTexte.text(de, key, w.toList())

    @Test fun schnellblickNenntProUndKontraMitZahlen() {
        val gut = ExportDaten(
            symbol = "TST", name = "Testfirma AG", waehrung = "USD", kurs = 100.0, stand = "14.11.2026 12:00",
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 15.0, brancheKgv = 22.0),
            urteil = ExportDaten.Urteil("Kaufen", 130.0, 0.20, "Bewertung unter dem Modellwert", "Mittel aus drei Modellen"),
            analysten = ExportDaten.Analysten(20, 1.8, 100.0, 135.0, 170.0),
        )
        val s = ExportSchnellblick.berechnen(gut, true)
        assertTrue(s.kontra.isEmpty())
        // Hoechstens vier, jeder mit seiner Zahl
        assertEquals(ExportSchnellblick.MAX_PUNKTE, s.pro.size)
        assertTrue(s.pro.contains(pro(true, "pk.kgvPro", "15,0", "22,0")))
        assertTrue(s.pro.contains(pro(true, "pk.modellePro", "20 %")))
        assertTrue(s.pro.contains(pro(true, "pk.zielPro", "35 %")))
        // Englisch mit englischer Zahl
        assertTrue(ExportSchnellblick.berechnen(gut, false).pro.contains(pro(false, "pk.kgvPro", "15.0", "22.0")))
        // Insider und Dividende, mit mehr als vier Punkten zaehlen die staerksten
        val mehr = ExportDaten(
            symbol = "TST", name = "T", kurs = 100.0,
            insider = listOf(ExportDaten.InsiderZeile("2026-10-01", "A", "CEO", true, 1.0), ExportDaten.InsiderZeile("2026-10-02", "B", "CFO", true, 1.0)),
            dividende = DividendenUeberblick.Werte(4.0, 1.2, 5.0, 30.0, null, null, emptyList(), 0, 0.0, null),
        )
        val m = ExportSchnellblick.berechnen(mehr, true)
        assertEquals(listOf(pro(true, "pk.insiderPro", "2", "0"), pro(true, "pk.dividendePro", "4,0 %")), m.pro)
        val schlecht = ExportDaten(
            symbol = "TST", name = "T", waehrung = "USD", kurs = 100.0,
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 60.0),
            urteil = ExportDaten.Urteil("Verkaufen", 80.0, -0.20, "Bewertung ueber dem Modellwert", "Mittel"),
            landRisiko = ExportDaten.LandDaten("Land", 30.0),
            szenarien = ExportDaten.SzenarienDaten(emptyList(), listOf(ExportDaten.Krise("Krise", "2022", -0.5, -0.25)), null),
        )
        val k = ExportSchnellblick.berechnen(schlecht, true)
        assertTrue(k.pro.isEmpty())
        assertTrue(k.kontra.contains(pro(true, "pk.kgvHoch", "60,0")))
        assertTrue(k.kontra.contains(pro(true, "pk.modelleKontra", "20 %")))
        assertTrue(k.kontra.contains(pro(true, "pk.landKontra", "30")))
        assertTrue(k.kontra.contains(pro(true, "pk.krisenKontra", "50 %")))
        val verkaeufer = ExportDaten(symbol = "TST", name = "T", insider = List(4) { ExportDaten.InsiderZeile("2026-10-0" + (it + 1), "P" + it, "CEO", false, 1.0) })
        ExportSchnellblick.berechnen(verkaeufer, true).kontra.let { k -> assertEquals(1, k.size); assertTrue(k[0].startsWith("Insider verkaufen: 4 Meldungen, 1 Person, größter Verkäufer 4 USD")) }
        // Ohne Grundlage kein Punkt
        assertTrue(ExportSchnellblick.berechnen(nurKurs(), true).leer)
    }

    @Test fun schnellblickStehtObenMitHinweisDirektBeiDerEinstufung() {
        val d = ExportDaten(
            symbol = "TST", name = "Testfirma AG", waehrung = "USD", kurs = 100.0, stand = "14.11.2026 12:00",
            urteil = ExportDaten.Urteil("Kaufen", 130.0, 0.20, "Bewertung unter dem Modellwert", "Mittel", stufe = Bewertungsmodelle.Einstufung.KAUFEN),
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 15.0, brancheKgv = 22.0), kurve = kurve(),
        )
        for (de in listOf(true, false)) {
            val seite = ExportBericht.kurzuebersicht(d, de).first()
            val t = seite.befehle.filterIsInstance<SeitenText>()
            val titel = t.first { it.text == ExportTexte.text(de, "pk.titel") }
            val einstufung = t.first { it.text == "Kaufen" }
            val hinweis = t.first { it.text == ExportTexte.text(de, "urteil.hinweis") }
            // Der Kasten steht vor dem Chart, die Einstufung in seiner Kopfzeile, der Hinweis direkt darunter
            assertTrue(titel.y < t.first { it.text == ExportTexte.text(de, "kurz.chartSchluss") }.y)
            assertTrue(hinweis.y > einstufung.y && hinweis.y - einstufung.y < 30f)
            assertTrue(t.any { it.text == ExportTexte.text(de, "pk.pro") } && t.any { it.text == ExportTexte.text(de, "pk.kontra") })
            assertTrue(t.any { it.text == ExportTexte.text(de, "pk.keine") })
        }
        // Ohne Urteil und ohne Punkte kein Kasten
        val leer = ExportBericht.kurzuebersicht(nurKurs(), true).first().befehle.filterIsInstance<SeitenText>()
        assertFalse(leer.any { it.text == ExportTexte.text(true, "pk.titel") })
    }
}
