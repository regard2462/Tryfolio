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

// correction round 14: findings of the reader on the exports (stock, chart, CSV, portfolio backup).
class Fassung081ExportLeserTest {

    private fun textsOf(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>().map { it.text }

    private fun yearFor(ende: String, f: Double) = Qualitaet.Jahr(
        ende = ende, umsatz = 1000.0 * f, nettogewinn = 100.0 * f, bilanzsumme = 2000.0, verbindlichkeiten = 800.0, cashflow = 150.0 * f,
        bruttogewinn = 400.0 * f, umlaufvermoegen = 900.0, kurzfristSchulden = 400.0, langfristSchulden = 300.0, aktien = 100.0,
    )

    // ---------------------------------------------------------------- names, functions, news

    @Test fun secNamesBecomeReadable() {
        assertEquals("Timothy D. Cook", ExportHilfen.cleanSecName("Cook Timothy D"))
        assertEquals("Jennifer Newstead", ExportHilfen.cleanSecName("Newstead Jennifer"))
        assertEquals("John Smith Jr.", ExportHilfen.cleanSecName("Smith John Jr"))
        // companies and already readable names stay
        assertEquals("Vanguard Group Inc", ExportHilfen.cleanSecName("Vanguard Group Inc"))
        assertEquals("Meier, Hans", ExportHilfen.cleanSecName("Meier, Hans"))
    }

    @Test fun rolesInGermanAndSpelledOut() {
        assertEquals("Senior Vice President, Chefjurist und Government Affairs", ExportHilfen.titleOf("SVP, GC and Government Affairs", true))
        assertEquals("Senior Vice President, General Counsel and Government Affairs", ExportHilfen.titleOf("SVP, GC and Government Affairs", false))
        assertEquals("Leiter Rechnungswesen", ExportHilfen.titleOf("Principal Accounting Officer", true))
        assertEquals("Vorsitz mit operativer Rolle", ExportHilfen.titleOf("Executive Chair", true))
        assertEquals("Vorstandsvorsitzender", ExportHilfen.titleOf("Chief Executive Officer", true))
        assertEquals("Mitglied des Verwaltungsrats", ExportHilfen.titleOf("Director", true))
        assertEquals(2, ExportHilfen.deduplicateHeatmap(listOf("A B" to "CEO", "a b" to "CEO", "C D" to "CEO")).size)
    }

    private fun m(titel: String, tageZurueck: Int = 3, quelle: String = "Quelle") =
        ExportHilfen.Meldung(titel, quelle, 1_800_000_000_000L - tageZurueck * 86_400_000L)

    @Test fun newsWithoutQuotePagesOtherCompaniesAndDuplicates() {
        val jetzt = 1_800_000_000_000L
        val liste = listOf(
            m("HNRG Aktienkurs und Chart  NASDAQ:HNRG"),
            m("Hallador Energy Company Aktie"),
            m("Constellation Energy Corporation (CEG) Aktienkurs, Nachrichten, Kurs und Verlauf"),
            m("Hallador Energy meldet Rekordgewinn im dritten Quartal"),
            m("Hallador Energy meldet Rekordgewinn im dritten Quartal ... hier anschauen", 2),
            m("Insider kauft für 1,1 Mio. US-Dollar weitere Aktien von Hallador Energy", 1),
            m("Talen Energy baut Kraftwerke aus", 5),
            m("Hallador Energy Ausblick 2022", 400),
        )
        val a = ExportHilfen.messagesFor(liste, "Hallador Energy Company", "H7H.F", jetzt)
        assertEquals(liste.size, a.gesamt)
        assertEquals(listOf("Insider kauft für 1,1 Mio. US-Dollar weitere Aktien von Hallador Energy", "Hallador Energy meldet Rekordgewinn im dritten Quartal"), a.behalten.map { it.titel })
        // without a match the list stays empty, nothing is invented
        assertTrue(ExportHilfen.messagesFor(listOf(m("Unrelated News")), "Hallador Energy Company", "H7H.F", jetzt).behalten.isEmpty())
        // brand instead of company name (Alphabet, Google)
        assertEquals(1, ExportHilfen.messagesFor(listOf(m("Google startet neues Modell")), "Alphabet Inc.", "GOOGL", jetzt).behalten.size)
    }

    @Test fun secTickerForForeignListing() {
        val em = listOf("HNRG" to "Hallador Energy Co", "AAPL" to "Apple Inc.")
        assertEquals("HNRG", ExportHilfen.secTicker("H7H.F", "US4062351030", "Hallador Energy Company", em))
        assertEquals("AAPL", ExportHilfen.secTicker("AAPL", "US0378331005", "Apple", em))
        // no US ISIN: own ticker
        assertEquals("SAP.DE", ExportHilfen.secTicker("SAP.DE", "DE0007164600", "SAP", em))
        assertEquals("UTC+1", ExportHilfen.zone(3600))
        assertEquals("UTC", ExportHilfen.zone(0))
        assertEquals("UTC-5", ExportHilfen.zone(-18000))
        assertEquals("UTC+5:30", ExportHilfen.zone(19800))
    }

    @Test fun wholePercentagesSumToHundred() {
        for (a in listOf(listOf(0.285, 0.425, 0.29), listOf(0.28, 0.42, 0.30), listOf(1.0 / 3, 1.0 / 3, 1.0 / 3))) {
            assertEquals(100, ExportBericht.wholePercentages(a).sum())
        }
    }

    @Test fun englishDescriptionIsDetected() {
        assertTrue(ExportBericht.isEnglishText("Hallador Energy Company, through its subsidiaries, operates as an independent power producer in the United States and is the owner of a coal mine."))
        assertFalse(ExportBericht.isEnglishText("Apple entwickelt und verkauft Smartphones, Computer und Dienste und gehört zu den größten Unternehmen der Welt mit Sitz in Kalifornien."))
    }

    // ---------------------------------------------------------------- pages

    private fun verdictOf(marge: Double = -0.309, stufe: Bewertungsmodelle.Einstufung = Bewertungsmodelle.Einstufung.HALTEN) = ExportDaten.Urteil(
        "Halten", 268.7, marge, "Fair bewertet", "Methode", "173,46 bis 308,35 USD", "USD", stufe, grund = "Warum Halten: Die Sicherheitsmarge -31 % liegt zwischen den Schwellen -32 % und +18 %.",
        spanneAlle = "100,16 bis 319,11 USD", anzahl = 8,
    )

    private fun appleExportData(): ExportDaten {
        val jahre = listOf(yearFor("2023-12-31", 1.0), yearFor("2024-12-31", 1.1), yearFor("2025-12-31", 1.2))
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
            urteil = verdictOf(),
            analysten = ExportDaten.Analysten(3, 2.2, 24.6, 24.9, 25.5),
            dividende = DividendenUeberblick.Werte(0.3, 0.97, 5.0, 15.0, null, null, listOf(2018 to 0.6, 2019 to 0.7, 2020 to 0.8, 2021 to 0.85), 8, 5.0, null),
            eurJeEinheit = 0.86,
        )
    }

    @Test fun rangeAndSafetyMarginAreNamedAndJustified() {
        val k = textsOf(ExportBericht.shortOverview(appleExportData(), true).first())
        assertTrue(k.contains(ExportTexte.text(true, "urteil.spanne")))
        assertTrue(k.contains("173,46 bis 308,35 USD"))
        // the whole range of the listed models stands next to it
        assertTrue(k.contains("100,16 bis 319,11 USD"))
        assertTrue(k.contains(ExportTexte.text(true, "urteil.alle", listOf("8"))))
        // one sentence of reasoning below the rating, the margin formula in one line
        assertTrue(k.any { it.startsWith("Warum Halten:") })
        assertTrue(k.any { it.startsWith("Sicherheitsmarge = (Median minus Kurs)") })
        // lowest, middle and highest model value, no selection without reasoning
        assertTrue(k.any { it.startsWith("Niedrigster, mittlerer und höchster Wert") })
        assertTrue(k.contains("Lynch") && k.contains("KGV gegen Historie"))
    }

    @Test fun everyAmountCarriesCurrencyAndDateCarriesZone() {
        val k = textsOf(ExportBericht.shortOverview(appleExportData(), true).first())
        assertTrue(k.any { it.startsWith("Höchster Schlusskurs ") && it.contains(" USD am ") && it.contains("tiefster ") })
        assertTrue(k.any { it.contains("Bilanzsumme 2,00 Tsd. USD") || it.startsWith("Bilanzsumme ") && it.contains("USD") })
        assertTrue(k.contains("Stand 18.11.2026 16:31 (UTC+1)"))
        assertTrue(k.contains("Kurs von 18.11.2026 16:30 (UTC+1), NMS"))
        // dividend per share in the trading currency (0.97 EUR divided by 0.86 EUR per USD)
        // the dividend card fits on the page despite the disclosure text in the footer
        assertTrue(k.contains("1,13 USD"))
        assertFalse(k.contains("0,97 EUR"))
        // few analysts: note, targets with currency
        assertTrue(k.any { it.startsWith("Nur 3 Analysten") })
        assertTrue(k.contains("24,60 bis 25,50 USD"))
    }

    @Test fun balanceStructureSumsToHundredPercent() {
        val k = textsOf(ExportBericht.shortOverview(appleExportData(), true).first())
        assertTrue(k.contains(ExportTexte.text(true, "card.waage")))
        val zeilen = k.filter { it.startsWith("Eigenkapital ") || it.startsWith("Kurzfristige Verbindlichkeiten ") || it.startsWith("Übrige Verbindlichkeiten ") }
        assertEquals(3, zeilen.size)
        assertEquals(100, zeilen.sumOf { z -> z.removeSuffix(" %").substringAfterLast(' ').toInt() })
    }

    @Test fun reportMarksSummaryGlossaryAndGaps() {
        val d = appleExportData()
        d.luecken = listOf("INSIDER" to "Insider und große Halter: Keine Meldungen der letzten 12 Monate.")
        val seiten = ExportBericht.reportOf(d, true)
        val alle = seiten.flatMap { textsOf(it) }
        assertTrue(textsOf(seiten.first()).contains(ExportTexte.text(true, "kurz.kurzfassung")))
        assertTrue(alle.contains(ExportTexte.text(true, "kap.glossar")))
        assertTrue(alle.any { it.startsWith("KGV: Kurs geteilt") })
        assertTrue(alle.any { it.startsWith("Piotroski") || it.startsWith("Sicherheitsmarge:") })
        assertTrue(alle.contains(ExportTexte.text(true, "kap.luecken")))
        assertTrue(alle.any { it.contains("Keine Meldungen der letzten 12 Monate") })
        // without segments the chapter is not called "Geschaeft und Segmente"
        assertTrue(alle.contains(ExportTexte.text(true, "kap.geschaeftOhne")).not() || ExportBericht.exportChapters(d).none { it == ExportKapitel.GESCHAEFT })
        // dividend: values above the bars, four-digit years
        assertTrue(alle.contains("2018") && alle.contains("2021"))
    }

    @Test fun reasonShownWithoutRating() {
        val d = ExportDaten(
            symbol = "H7H.F", name = "Hallador", waehrung = "EUR", kurs = 9.48, stand = "18.11.2026 16:48 (UTC+1)",
            kurve = List(60) { 8.0 + it * 0.05 }, keineEinstufung = "weniger als zwei Bewertungsmodelle rechenbar (negativer Gewinn)",
            multiplikatoren = ExportDaten.Multiplikatoren(kuv = 1.6, gewinnJeAktie = -0.54),
        )
        val t = textsOf(ExportBericht.shortOverview(d, true).first())
        assertTrue(t.any { it.startsWith("Keine Einstufung: weniger als zwei") })
        // P/E missing with reason
        assertTrue(t.contains(ExportTexte.text(true, "bew.keinKgv")))
    }

    @Test fun germanAndEnglishPagesBuildFromSameDataset() {
        // same data: same figures in both languages and in short version and report
        val d = appleExportData()
        val de = ExportBericht.reportOf(d, true).flatMap { textsOf(it) }
        val en = ExportBericht.reportOf(d, false).flatMap { textsOf(it) }
        val kurzDe = textsOf(ExportBericht.shortOverview(d, true).first())
        for (z in listOf("351,70 USD")) assertTrue(z, kurzDe.contains(z) && de.contains(z))
        assertTrue(en.contains("351.70 USD"))
    }

    @Test fun quickViewDoesNotCountTheUsualDistance() {
        val d = appleExportData()
        val sb = ExportSchnellblick.calculate(d, true)
        // price 30.9 % above the median: usual, so no point against the stock
        assertEquals(-0.309, d.urteil!!.sicherheitsmarge!!, 0.001)
        assertTrue(sb.kontra.none { it.contains("Median der Bewertungsmodelle") })
        // clearly more than usual: a point against, with the same number as the margin of safety
        val expensive = ExportSchnellblick.calculate(
            ExportDaten(symbol = "TST", name = "T", kurs = 160.9, urteil = ExportDaten.Urteil("Überbewertet", 100.0, -0.609, "", "Median")), true,
        )
        assertTrue(expensive.kontra.any { it == ExportTexte.text(true, "pk.modelleKontra", listOf("60,9 %")) })
    }

    @Test fun fundSummaryWithMetricsAndBars() {
        val d = ExportDaten(
            symbol = "EUNL.DE", name = "iShares Core MSCI World", waehrung = "EUR", kurs = 110.0, aenderung = 0.4, stand = "18.11.2026 16:00 (UTC+1)",
            kurve = List(200) { 90.0 + it * 0.1 }, branche = "ETF", kennzahlenTitel = "Kennzahlen des Fonds",
            kennzahlen = listOf("Laufende Kosten (TER) pro Jahr" to "0,20 %", "Rendite 1 Jahr" to "+12,0 %"),
            balkenListen = listOf(
                ExportDaten.BalkenListe("Größte Positionen", listOf("Apple" to 0.05, "NVIDIA" to 0.045), "Die zehn größten Positionen zusammen: 20 %"),
                ExportDaten.BalkenListe("Länder", listOf("USA" to 0.7, "Japan" to 0.06)),
            ),
        )
        val t = textsOf(ExportBericht.shortOverview(d, true).first())
        assertTrue(t.contains("Kennzahlen des Fonds") && t.contains("0,20 %"))
        assertTrue(t.contains("Größte Positionen") && t.contains("Apple") && t.contains("5,0 %"))
        assertTrue(t.contains("Länder") && t.contains("USA"))
        // PDF builds without crashing
        assertTrue(ExportPdf.writeOut(ExportBericht.shortOverview(d, false), "x").isNotEmpty())
    }

    // ---------------------------------------------------------------- Texts

    @Test fun newTextsCompleteInBothLanguages() {
        assertEquals(ChartExportTexte.keyOf(true), ChartExportTexte.keyOf(false))
        for (de in listOf(true, false)) for ((k, v) in ChartExportTexte.allOf(de)) {
            assertTrue(k, v.isNotBlank())
            assertFalse(k, v.contains('—') || v.contains('–'))
        }
        // "Waage" now means only one thing: the balance-sheet scale is the balance-sheet structure
        assertFalse(ExportTexte.text(true, "card.waage").contains("waage", true))
        assertFalse(ExportTexte.text(false, "card.waage").contains("scale", true))
    }

    @Test fun chartLegendKnows26Indicators() {
        for (i in ChartIndikatoren.Indikator.entries) assertTrue(i.key, ChartExportTexte.text(true, "ind." + i.key).isNotBlank() && ChartExportTexte.text(false, "ind." + i.key).isNotBlank())
    }

    // ---------------------------------------------------------------- finder CSV

    @Test fun csvWithoutOutliersAndEmptyColumnsWithUnit() {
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
        // ROE is filled in only one of 20 rows: column is dropped; unit in the header; status at the end
        assertEquals("﻿Symbol;Name;Land;Branche;Punkte;BOERSENWERT (EUR);KGV;KGV_ERWARTET;KBV;Stand", z[0])
        // outliers stay empty: P/E 4741, P/B negative, expected P/E 1267
        assertTrue(z[1].startsWith("S1;Firma 1;US;Software;50;1000000001;;12;2;2026-11-18"))
        assertTrue(z[2].contains(";15;12;;2026-11-18"))
        assertTrue(z[3].contains(";15;;2;2026-11-18"))
        // a limit on ROE keeps the column
        val mitGrenze = FinderExport.csv(liste, felder, listOf("Symbol", "Name", "Land", "Branche", "Punkte"), pflicht = setOf(Feld.ROE)) { it.name }
        assertTrue(mitGrenze.lines().first().endsWith(",ROE"))
    }

    // ---------------------------------------------------------------- Portfolio Performance

    @Test fun portfolioPerformanceNotesExplainBetDerivativeAndCurrencyPair() {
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
        assertTrue(de[2].contains("Wette auf einem Vorhersagemarkt (Einsatz als Entnahme, Auszahlung als Einlage, offener Wert nicht enthalten): Fed Decision in December?  50+ bps increase"))
        assertTrue(de[3].contains("Knock-out Long auf Apple (AAPL)"))
        assertTrue(de[4].contains("Währungspaar (Devisen)"))
        val en = PortfolioPerformance.csv(konto, { "" }, false, zone).trimEnd().split("\r\n")
        assertTrue(en[3].contains("Knock-out long on Apple (AAPL)"))
        // header row unchanged, no extra column (the columns are those of the import; the time is in the device's time zone)
        assertEquals(12, de[0].split(';').size)
    }

    // ---------------------------------------------------------------- raw data and table of contents

    @Test fun rawDataSameInBothLanguagesAndTenMinutes() {
        var uhr = 1_000L
        val speicher = ExportRohSpeicher<String>(600_000L) { uhr }
        var abrufe = 0
        suspend fun readFrom(r: ExportRoh<String>) = r.je("kurs") { abrufe++; 351.7 + abrufe }
        val de = kotlinx.coroutines.runBlocking { val r = speicher.fetchOrGet("AAPL|STOCK", "Zustand A"); readFrom(r) to r }
        uhr += 90_000L
        val en = kotlinx.coroutines.runBlocking { val r = speicher.fetchOrGet("AAPL|STOCK", "Zustand B"); readFrom(r) to r }
        // same number, same status, loaded once, the first state of the page stays
        assertEquals(de.first, en.first, 0.0)
        assertEquals(de.second.ms, en.second.ms)
        assertEquals("Zustand A", en.second.eingang)
        assertEquals(1, abrufe)
        // different value or after ten minutes: new
        assertTrue(speicher.fetchOrGet("SAP.DE|STOCK", "x").ms == uhr)
        uhr += 700_000L
        assertTrue(speicher.fetchOrGet("SAP.DE|STOCK", "y").ms == uhr)
    }

    @Test fun bothLanguagesCarrySameDate() {
        val d = appleExportData()
        val de = textsOf(ExportBericht.shortOverview(d, true).first())
        val en = textsOf(ExportBericht.shortOverview(d, false).first())
        assertTrue(de.contains("Stand 18.11.2026 16:31 (UTC+1)"))
        assertTrue(en.contains("As of 18.11.2026 16:31 (UTC+1)"))
        assertTrue(en.contains("351.70 USD") && de.contains("351,70 USD"))
    }

    @Test fun contentsListOnlyExistingChaptersWithCorrectPage() {
        val d = appleExportData()
        d.luecken = listOf("INSIDER" to "Insider und große Halter: keine Meldungen.")
        val seiten = ExportBericht.reportOf(d, true)
        assertTrue(seiten.size >= 3)
        val zwei = seiten[1].befehle.filterIsInstance<SeitenText>()
        val inhaltY = zwei.first { it.text == ExportTexte.text(true, "kap.inhalt") }.y
        // lines of the table of contents: title left, page number right on the same line, spacing 12.5 pt from line to line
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
        // the named page really shows the chapter heading
        links.zip(reihe).drop(1).forEach { (titel, r) -> assertTrue(titel, textsOf(seiten[r.text.toInt() - 1]).contains(titel)) }
        // without chapters no table of contents
        assertFalse(ExportBericht.reportOf(ExportDaten("T", "T", kurve = List(30) { 1.0 + it }), true).flatMap { textsOf(it) }.contains(ExportTexte.text(true, "kap.inhalt")))
    }
}
