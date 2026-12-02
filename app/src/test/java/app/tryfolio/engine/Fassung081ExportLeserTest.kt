package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.i18n.ChartExportTexte
import app.tryfolio.i18n.ExportTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

// Korrekturrunde 14: Befunde des Lesers zu den Exporten (Aktie, Chart, CSV, Depotsicherung).
class Fassung081ExportLeserTest {

    private fun texte(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>().map { it.text }

    private fun jahr(ende: String, f: Double) = Qualitaet.Jahr(
        ende = ende, umsatz = 1000.0 * f, nettogewinn = 100.0 * f, bilanzsumme = 2000.0, verbindlichkeiten = 800.0, cashflow = 150.0 * f,
        bruttogewinn = 400.0 * f, umlaufvermoegen = 900.0, kurzfristSchulden = 400.0, langfristSchulden = 300.0, aktien = 100.0,
    )

    // ---------------------------------------------------------------- Namen, Funktionen, Nachrichten

    @Test fun sekNamenWerdenLesbar() {
        assertEquals("Timothy D. Cook", ExportHilfen.sekName("Cook Timothy D"))
        assertEquals("Jennifer Newstead", ExportHilfen.sekName("Newstead Jennifer"))
        assertEquals("John Smith Jr.", ExportHilfen.sekName("Smith John Jr"))
        // Firmen und schon lesbare Namen bleiben
        assertEquals("Vanguard Group Inc", ExportHilfen.sekName("Vanguard Group Inc"))
        assertEquals("Meier, Hans", ExportHilfen.sekName("Meier, Hans"))
    }

    @Test fun funktionenAufDeutschUndAusgeschrieben() {
        assertEquals("Senior Vice President, Chefjurist und Government Affairs", ExportHilfen.titel("SVP, GC and Government Affairs", true))
        assertEquals("Senior Vice President, General Counsel and Government Affairs", ExportHilfen.titel("SVP, GC and Government Affairs", false))
        assertEquals("Leiter Rechnungswesen", ExportHilfen.titel("Principal Accounting Officer", true))
        assertEquals("Vorsitz mit operativer Rolle", ExportHilfen.titel("Executive Chair", true))
        assertEquals("Vorstandsvorsitzender", ExportHilfen.titel("Chief Executive Officer", true))
        assertEquals("Mitglied des Verwaltungsrats", ExportHilfen.titel("Director", true))
        assertEquals(2, ExportHilfen.ohneDoppelte(listOf("A B" to "CEO", "a b" to "CEO", "C D" to "CEO")).size)
    }

    private fun m(titel: String, tageZurueck: Int = 3, quelle: String = "Quelle") =
        ExportHilfen.Meldung(titel, quelle, 1_800_000_000_000L - tageZurueck * 86_400_000L)

    @Test fun nachrichtenOhneKursseitenFremdeFirmenUndDoppelte() {
        val jetzt = 1_800_000_000_000L
        val liste = listOf(
            m("HNRG Aktienkurs und Chart · NASDAQ:HNRG"),
            m("Hallador Energy Company Aktie"),
            m("Constellation Energy Corporation (CEG) Aktienkurs, Nachrichten, Kurs und Verlauf"),
            m("Hallador Energy meldet Rekordgewinn im dritten Quartal"),
            m("Hallador Energy meldet Rekordgewinn im dritten Quartal ... hier anschauen", 2),
            m("Insider kauft für 1,1 Mio. US-Dollar weitere Aktien von Hallador Energy", 1),
            m("Talen Energy baut Kraftwerke aus", 5),
            m("Hallador Energy Ausblick 2022", 400),
        )
        val a = ExportHilfen.nachrichten(liste, "Hallador Energy Company", "H7H.F", jetzt)
        assertEquals(liste.size, a.gesamt)
        assertEquals(listOf("Insider kauft für 1,1 Mio. US-Dollar weitere Aktien von Hallador Energy", "Hallador Energy meldet Rekordgewinn im dritten Quartal"), a.behalten.map { it.titel })
        // ohne Treffer bleibt die Liste leer, es gibt nichts Erfundenes
        assertTrue(ExportHilfen.nachrichten(listOf(m("Unrelated News")), "Hallador Energy Company", "H7H.F", jetzt).behalten.isEmpty())
        // Marke statt Firmenname (Alphabet, Google)
        assertEquals(1, ExportHilfen.nachrichten(listOf(m("Google startet neues Modell")), "Alphabet Inc.", "GOOGL", jetzt).behalten.size)
    }

    @Test fun sekKuerzelFuerAuslaendischeNotierung() {
        val em = listOf("HNRG" to "Hallador Energy Co", "AAPL" to "Apple Inc.")
        assertEquals("HNRG", ExportHilfen.sekKuerzel("H7H.F", "US4062351030", "Hallador Energy Company", em))
        assertEquals("AAPL", ExportHilfen.sekKuerzel("AAPL", "US0378331005", "Apple", em))
        // keine US-ISIN: eigenes Kuerzel
        assertEquals("SAP.DE", ExportHilfen.sekKuerzel("SAP.DE", "DE0007164600", "SAP", em))
        assertEquals("UTC+1", ExportHilfen.zone(3600))
        assertEquals("UTC", ExportHilfen.zone(0))
        assertEquals("UTC-5", ExportHilfen.zone(-18000))
        assertEquals("UTC+5:30", ExportHilfen.zone(19800))
    }

    @Test fun ganzeProzenteErgebenHundert() {
        for (a in listOf(listOf(0.285, 0.425, 0.29), listOf(0.28, 0.42, 0.30), listOf(1.0 / 3, 1.0 / 3, 1.0 / 3))) {
            assertEquals(100, ExportBericht.ganzeProzente(a).sum())
        }
    }

    @Test fun englischeBeschreibungWirdErkannt() {
        assertTrue(ExportBericht.istEnglisch("Hallador Energy Company, through its subsidiaries, operates as an independent power producer in the United States and is the owner of a coal mine."))
        assertFalse(ExportBericht.istEnglisch("Apple entwickelt und verkauft Smartphones, Computer und Dienste und gehört zu den größten Unternehmen der Welt mit Sitz in Kalifornien."))
    }

    // ---------------------------------------------------------------- Seiten

    private fun urteil(marge: Double = -0.309, stufe: Bewertungsmodelle.Einstufung = Bewertungsmodelle.Einstufung.HALTEN) = ExportDaten.Urteil(
        "Halten", 268.7, marge, "Fair bewertet", "Methode", "173,46 bis 308,35 USD", "USD", stufe, grund = "Warum Halten: Die Sicherheitsmarge -31 % liegt zwischen den Schwellen -32 % und +18 %.",
        spanneAlle = "100,16 bis 319,11 USD", anzahl = 8,
    )

    private fun apfel(): ExportDaten {
        val jahre = listOf(jahr("2023-12-31", 1.0), jahr("2024-12-31", 1.1), jahr("2025-12-31", 1.2))
        return ExportDaten(
            symbol = "AAPL", name = "Apple", waehrung = "USD", kurs = 351.7, aenderung = -0.06, stand = "18.11.2026 16:31 (UTC+1)", kursStand = "Kurs von 18.11.2026 16:30 (UTC+1), NMS",
            kurve = List(250) { 250.0 + it * 0.4 }, kurveZeit = List(250) { 1_760_000_000_000L + it * 86_400_000L }, kurveVon = "18.11.2025", kurveBis = "18.11.2026",
            jahre = jahre, jahreWaehrung = "USD",
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 34.3, kbv = 40.0, kuv = 9.0, evEbitda = 25.0, boersenwert = 5.12e12, gewinnJeAktie = 8.98),
            modelle = listOf(
                ExportDaten.ModellZeile("Ertragswert", "104,25 USD", "Gewinn je Aktie 8,55 USD", "-70 %", 104.25),
                ExportDaten.ModellZeile("DCF", "240,09 USD", "Gewinn je Aktie 8,96 USD", "-32 %", 240.09),
                ExportDaten.ModellZeile("Lynch", "100,16 USD", "Wachstum 25,0 %", "-72 %", 100.16),
                ExportDaten.ModellZeile("KGV gegen Branche", "307,38 USD", "KGV 34,3×", "-13 %", 307.38),
                ExportDaten.ModellZeile("KGV gegen Historie", "319,11 USD", "KGV 35,6×", "-9 %", 319.11),
            ),
            urteil = urteil(),
            analysten = ExportDaten.Analysten(3, 2.2, 24.6, 24.9, 25.5),
            dividende = DividendenUeberblick.Werte(0.3, 0.97, 5.0, 15.0, null, null, listOf(2018 to 0.6, 2019 to 0.7, 2020 to 0.8, 2021 to 0.85), 8, 5.0, null),
            eurJeEinheit = 0.86,
        )
    }

    @Test fun spanneUndSicherheitsmargeSindBenanntUndBegruendet() {
        val k = texte(ExportBericht.kurzuebersicht(apfel(), true).first())
        assertTrue(k.contains(ExportTexte.text(true, "urteil.spanne")))
        assertTrue(k.contains("173,46 bis 308,35 USD"))
        // die ganze Spanne der gelisteten Modelle steht daneben
        assertTrue(k.contains("100,16 bis 319,11 USD"))
        assertTrue(k.contains(ExportTexte.text(true, "urteil.alle", listOf("8"))))
        // ein Satz Begruendung unter der Einstufung, die Formel der Marge in einer Zeile
        assertTrue(k.any { it.startsWith("Warum Halten:") })
        assertTrue(k.any { it.startsWith("Sicherheitsmarge = (Median minus Kurs)") })
        // niedrigster, mittlerer und hoechster Modellwert, keine Auswahl ohne Begruendung
        assertTrue(k.any { it.startsWith("Niedrigster, mittlerer und höchster Wert") })
        assertTrue(k.contains("Lynch") && k.contains("KGV gegen Historie"))
    }

    @Test fun jedeGeldzahlTraegtDieWaehrungUndDerStandDieZone() {
        val k = texte(ExportBericht.kurzuebersicht(apfel(), true).first())
        assertTrue(k.any { it.startsWith("Höchster Schlusskurs ") && it.contains(" USD am ") && it.contains("tiefster ") })
        assertTrue(k.any { it.contains("Bilanzsumme 2,00 Tsd. USD") || it.startsWith("Bilanzsumme ") && it.contains("USD") })
        assertTrue(k.contains("Stand 18.11.2026 16:31 (UTC+1)"))
        assertTrue(k.contains("Kurs von 18.11.2026 16:30 (UTC+1), NMS"))
        // Dividende je Aktie in der Handelswaehrung (0,97 EUR geteilt durch 0,86 EUR je USD)
        // Die Dividendenkarte passt trotz Offenlegungstext im Fuss auf die Seite
        assertTrue(k.contains("1,13 USD"))
        assertFalse(k.contains("0,97 EUR"))
        // wenige Analysten: Hinweis, Ziele mit Waehrung
        assertTrue(k.any { it.startsWith("Nur 3 Analysten") })
        assertTrue(k.contains("24,60 bis 25,50 USD"))
    }

    @Test fun bilanzstrukturSummiertSichZuHundertProzent() {
        val k = texte(ExportBericht.kurzuebersicht(apfel(), true).first())
        assertTrue(k.contains(ExportTexte.text(true, "card.waage")))
        val zeilen = k.filter { it.startsWith("Eigenkapital ") || it.startsWith("Kurzfristige Verbindlichkeiten ") || it.startsWith("Übrige Verbindlichkeiten ") }
        assertEquals(3, zeilen.size)
        assertEquals(100, zeilen.sumOf { z -> z.removeSuffix(" %").substringAfterLast(' ').toInt() })
    }

    @Test fun berichtKennzeichnetKurzfassungGlossarUndLuecken() {
        val d = apfel()
        d.luecken = listOf("INSIDER" to "Insider und große Halter: Keine Meldungen der letzten 12 Monate.")
        val seiten = ExportBericht.bericht(d, true)
        val alle = seiten.flatMap { texte(it) }
        assertTrue(texte(seiten.first()).contains(ExportTexte.text(true, "kurz.kurzfassung")))
        assertTrue(alle.contains(ExportTexte.text(true, "kap.glossar")))
        assertTrue(alle.any { it.startsWith("KGV: Kurs geteilt") })
        assertTrue(alle.any { it.startsWith("Piotroski") || it.startsWith("Sicherheitsmarge:") })
        assertTrue(alle.contains(ExportTexte.text(true, "kap.luecken")))
        assertTrue(alle.any { it.contains("Keine Meldungen der letzten 12 Monate") })
        // ohne Segmente heisst das Kapitel nicht "Geschaeft und Segmente"
        assertTrue(alle.contains(ExportTexte.text(true, "kap.geschaeftOhne")).not() || ExportBericht.kapitel(d).none { it == ExportKapitel.GESCHAEFT })
        // Dividende: Werte ueber den Balken, vierstellige Jahre
        assertTrue(alle.contains("2018") && alle.contains("2021"))
    }

    @Test fun ohneEinstufungStehtDerGrund() {
        val d = ExportDaten(
            symbol = "H7H.F", name = "Hallador", waehrung = "EUR", kurs = 9.48, stand = "18.11.2026 16:48 (UTC+1)",
            kurve = List(60) { 8.0 + it * 0.05 }, keineEinstufung = "weniger als zwei Bewertungsmodelle rechenbar (negativer Gewinn)",
            multiplikatoren = ExportDaten.Multiplikatoren(kuv = 1.6, gewinnJeAktie = -0.54),
        )
        val t = texte(ExportBericht.kurzuebersicht(d, true).first())
        assertTrue(t.any { it.startsWith("Keine Einstufung: weniger als zwei") })
        // KGV fehlt mit Grund
        assertTrue(t.contains(ExportTexte.text(true, "bew.keinKgv")))
    }

    @Test fun deutscheUndEnglischeSeitenBauenAusDemselbenDatensatz() {
        // dieselben Daten: dieselben Zahlen in beiden Sprachen und in Kurzfassung und Bericht
        val d = apfel()
        val de = ExportBericht.bericht(d, true).flatMap { texte(it) }
        val en = ExportBericht.bericht(d, false).flatMap { texte(it) }
        val kurzDe = texte(ExportBericht.kurzuebersicht(d, true).first())
        for (z in listOf("351,70 USD")) assertTrue(z, kurzDe.contains(z) && de.contains(z))
        assertTrue(en.contains("351.70 USD"))
    }

    @Test fun schnellblickMargeUndWachstumNutzenEineBezugsgroesse() {
        val d = apfel()
        val sb = ExportSchnellblick.berechnen(d, true)
        // Kontra: "Kurs 31 % ueber dem Median", dieselbe Zahl wie die Sicherheitsmarge
        assertTrue(sb.kontra.any { it == ExportTexte.text(true, "pk.modelleKontra", listOf("30,9 %")) })
    }

    @Test fun fondsKurzuebersichtMitKennzahlenUndBalken() {
        val d = ExportDaten(
            symbol = "EUNL.DE", name = "iShares Core MSCI World", waehrung = "EUR", kurs = 110.0, aenderung = 0.4, stand = "18.11.2026 16:00 (UTC+1)",
            kurve = List(200) { 90.0 + it * 0.1 }, branche = "ETF", kennzahlenTitel = "Kennzahlen des Fonds",
            kennzahlen = listOf("Laufende Kosten (TER) pro Jahr" to "0,20 %", "Rendite 1 Jahr" to "+12,0 %"),
            balkenListen = listOf(
                ExportDaten.BalkenListe("Größte Positionen", listOf("Apple" to 0.05, "NVIDIA" to 0.045), "Die zehn größten Positionen zusammen: 20 %"),
                ExportDaten.BalkenListe("Länder", listOf("USA" to 0.7, "Japan" to 0.06)),
            ),
        )
        val t = texte(ExportBericht.kurzuebersicht(d, true).first())
        assertTrue(t.contains("Kennzahlen des Fonds") && t.contains("0,20 %"))
        assertTrue(t.contains("Größte Positionen") && t.contains("Apple") && t.contains("5,0 %"))
        assertTrue(t.contains("Länder") && t.contains("USA"))
        // PDF baut ohne Absturz
        assertTrue(ExportPdf.schreiben(ExportBericht.kurzuebersicht(d, false), "x").isNotEmpty())
    }

    // ---------------------------------------------------------------- Texte

    @Test fun neueTexteInBeidenSprachenVollstaendig() {
        assertEquals(ChartExportTexte.schluessel(true), ChartExportTexte.schluessel(false))
        for (de in listOf(true, false)) for ((k, v) in ChartExportTexte.alle(de)) {
            assertTrue(k, v.isNotBlank())
            assertFalse(k, v.contains('—') || v.contains('–'))
        }
        // Waage heisst nur noch ein Ding: die Bilanzwaage ist die Bilanzstruktur
        assertFalse(ExportTexte.text(true, "card.waage").contains("waage", true))
        assertFalse(ExportTexte.text(false, "card.waage").contains("scale", true))
    }

    @Test fun chartLegendeKennt26Indikatoren() {
        for (i in ChartIndikatoren.Indikator.entries) assertTrue(i.key, ChartExportTexte.text(true, "ind." + i.key).isNotBlank() && ChartExportTexte.text(false, "ind." + i.key).isNotBlank())
    }

    // ---------------------------------------------------------------- Finder-CSV

    @Test fun csvOhneAusreisserUndLeereSpaltenMitEinheit() {
        val liste = (1..20).map { i ->
            val d = Aktienfinder.Daten(
                "S$i", "Firma $i", "US", "Software", kgv = if (i == 1) 4741.0 else 15.0, kbv = if (i == 2) -47330.0 else 2.0,
                kgvErwartet = if (i == 3) 1267.0 else 12.0, boersenwert = 1e9 + i, eigenkapitalRendite = if (i == 1) 10.0 else null, mitDetails = true,
            )
            Aktienfinder.Ergebnis(d, 50.0, emptyMap(), Aktienfinder.Einordnung.FAIR, emptyList(), 1.0, emptyMap())
        }
        val felder = listOf(Feld.BOERSENWERT, Feld.KGV, Feld.KGV_ERWARTET, Feld.KBV, Feld.ROE)
        val csv = FinderExport.csv(
            liste, felder, listOf("Symbol", "Name", "Land", "Branche", "Punkte"), deutsch = true,
            einheit = { if (it == Feld.BOERSENWERT) "EUR" else "" }, pflicht = emptySet(), stand = "2026-11-18", standKopf = "Stand", bom = true,
        ) { it.name }
        val z = csv.trimEnd().split("\r\n")
        assertTrue(csv.startsWith("﻿"))
        // ROE ist nur in einer von 20 Zeilen gefuellt: Spalte entfaellt; Einheit im Kopf; Stand am Ende
        assertEquals("﻿Symbol;Name;Land;Branche;Punkte;BOERSENWERT (EUR);KGV;KGV_ERWARTET;KBV;Stand", z[0])
        // Ausreisser bleiben leer: KGV 4741, KBV negativ, KGV erwartet 1267
        assertTrue(z[1].startsWith("S1;Firma 1;US;Software;50;1000000001;;12;2;2026-11-18"))
        assertTrue(z[2].contains(";15;12;;2026-11-18"))
        assertTrue(z[3].contains(";15;;2;2026-11-18"))
        // eine Grenze auf ROE haelt die Spalte
        val mitGrenze = FinderExport.csv(liste, felder, listOf("Symbol", "Name", "Land", "Branche", "Punkte"), pflicht = setOf(Feld.ROE)) { it.name }
        assertTrue(mitGrenze.lines().first().endsWith(",ROE"))
    }

    // ---------------------------------------------------------------- Portfolio Performance

    @Test fun portfolioPerformanceNotizenErklaerenWetteDerivatUndWaehrungspaar() {
        val zone = ZoneOffset.UTC
        fun at(stunde: Int) = LocalDateTime.of(2026, 11, 18, stunde, 15).toInstant(zone).toEpochMilli()
        val derivat = Derivative("ko-1", "AAPL", "Apple", DerivativeKind.KO_LONG, strike = 236.08, ccy = "USD")
        val konto = Account(transactions = listOf(
            Transaction("d", at(15), TxType.DEPOSIT, "", amount = 1000.0, tag = "DEPOSIT"),
            Transaction("w", at(16), TxType.BET, "Fed Decision in December?", subtitle = "50+ bps increase", amount = -4.56),
            Transaction("k", at(17), TxType.BUY, "Long 236,08 $", amount = -54.78, qty = 10.0, price = 5.478, symbol = "AAPL", key = "ko-1", tag = "BUY", derivative = derivat),
            Transaction("f", at(18), TxType.BUY, "EUR/USD", amount = -10.12, qty = 10.0, price = 1.0, symbol = "EURUSD=X", key = "EURUSD=X", tag = "BUY"),
        ))
        val de = PortfolioPerformance.csv(konto, { "" }, true, zone).trimEnd().split("\r\n")
        assertTrue(de[2].contains("Wette auf einem Vorhersagemarkt (Einsatz als Entnahme, Auszahlung als Einlage, offener Wert nicht enthalten): Fed Decision in December? · 50+ bps increase"))
        assertTrue(de[3].contains("Knock-out Long auf Apple (AAPL)"))
        assertTrue(de[4].contains("Währungspaar (Devisen)"))
        val en = PortfolioPerformance.csv(konto, { "" }, false, zone).trimEnd().split("\r\n")
        assertTrue(en[3].contains("Knock-out long on Apple (AAPL)"))
        // Kopfzeile unveraendert, keine Zusatzspalte (die Spalten sind die des Imports; die Uhrzeit steht in der Zeitzone des Geraets)
        assertEquals(12, de[0].split(';').size)
    }

    // ---------------------------------------------------------------- Rohdaten und Inhaltsverzeichnis

    @Test fun rohdatenGleichInBeidenSprachenUndZehnMinuten() {
        var uhr = 1_000L
        val speicher = ExportRohSpeicher<String>(600_000L) { uhr }
        var abrufe = 0
        suspend fun lesen(r: ExportRoh<String>) = r.je("kurs") { abrufe++; 351.7 + abrufe }
        val de = kotlinx.coroutines.runBlocking { val r = speicher.holen("AAPL|STOCK", "Zustand A"); lesen(r) to r }
        uhr += 90_000L
        val en = kotlinx.coroutines.runBlocking { val r = speicher.holen("AAPL|STOCK", "Zustand B"); lesen(r) to r }
        // gleiche Zahl, gleicher Stand, einmal geladen, der erste Zustand der Seite bleibt
        assertEquals(de.first, en.first, 0.0)
        assertEquals(de.second.ms, en.second.ms)
        assertEquals("Zustand A", en.second.eingang)
        assertEquals(1, abrufe)
        // anderer Wert oder nach zehn Minuten: neu
        assertTrue(speicher.holen("SAP.DE|STOCK", "x").ms == uhr)
        uhr += 700_000L
        assertTrue(speicher.holen("SAP.DE|STOCK", "y").ms == uhr)
    }

    @Test fun beideSprachenTragenDenselbenStand() {
        val d = apfel()
        val de = texte(ExportBericht.kurzuebersicht(d, true).first())
        val en = texte(ExportBericht.kurzuebersicht(d, false).first())
        assertTrue(de.contains("Stand 18.11.2026 16:31 (UTC+1)"))
        assertTrue(en.contains("As of 18.11.2026 16:31 (UTC+1)"))
        assertTrue(en.contains("351.70 USD") && de.contains("351,70 USD"))
    }

    @Test fun inhaltsverzeichnisNenntNurVorhandeneKapitelMitRichtigerSeite() {
        val d = apfel()
        d.luecken = listOf("INSIDER" to "Insider und große Halter: keine Meldungen.")
        val seiten = ExportBericht.bericht(d, true)
        assertTrue(seiten.size >= 3)
        val zwei = seiten[1].befehle.filterIsInstance<SeitenText>()
        val inhaltY = zwei.first { it.text == ExportTexte.text(true, "kap.inhalt") }.y
        // Zeilen des Verzeichnisses: Titel links, Seitenzahl rechts auf derselben Zeile, Abstand 12,5 pt von Zeile zu Zeile
        val rechts = zwei.filter { it.aus == SeitenAusrichtung.RECHTS && it.fett && it.groesse == 8.6f && it.y > inhaltY && it.text.toIntOrNull() != null }.sortedBy { it.y }
        val reihe = ArrayList<SeitenText>()
        for (r in rechts) { if (reihe.isEmpty() || kotlin.math.abs(r.y - reihe.last().y - 12.5f) < 0.02f) reihe += r else break }
        assertTrue(reihe.size >= 3)
        val links = reihe.map { r -> zwei.first { it.aus == SeitenAusrichtung.LINKS && kotlin.math.abs(it.y - r.y) < 0.02f && it.groesse == 8.6f }.text }
        assertEquals(ExportTexte.text(true, "toc.kurz"), links.first())
        assertEquals(1, reihe.first().text.toInt())
        assertFalse(links.contains(ExportTexte.text(true, "kap.land")))
        assertTrue(links.contains(ExportTexte.text(true, "kap.bilanz")))
        assertTrue(links.contains(ExportTexte.text(true, "kap.luecken")))
        // die genannte Seite zeigt wirklich die Kapitelueberschrift
        links.zip(reihe).drop(1).forEach { (titel, r) -> assertTrue(titel, texte(seiten[r.text.toInt() - 1]).contains(titel)) }
        // ohne Kapitel kein Verzeichnis
        assertFalse(ExportBericht.bericht(ExportDaten("T", "T", kurve = List(30) { 1.0 + it }), true).flatMap { texte(it) }.contains(ExportTexte.text(true, "kap.inhalt")))
    }
}
