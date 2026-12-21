package app.tryfolio

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.docs.Documents
import app.tryfolio.engine.BildExporte
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.DividendenUeberblick
import app.tryfolio.engine.ExportBericht
import app.tryfolio.engine.ExportDaten
import app.tryfolio.engine.ExportFarbe
import app.tryfolio.engine.ExportFormat
import app.tryfolio.engine.ExportKapitel
import app.tryfolio.engine.ExportSchluss
import app.tryfolio.engine.ExportSchrift
import app.tryfolio.engine.ExportSeite
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Konzern
import app.tryfolio.engine.Leinwand
import app.tryfolio.engine.PortfolioPerformance
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.SeitenAusrichtung
import app.tryfolio.engine.SeitenRechteck
import app.tryfolio.engine.SeitenText
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Ausblick
import app.tryfolio.market.FdicApi
import app.tryfolio.ui.ExportBauer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

// [0.85] Offline unit tests for all export bug fixes, layout corrections and new 0.84 blocks (E-1..E-3, R-1, R-2, L-1..L-4, D-1, D-2, F-1).
class Fassung085ExportFixesTest {

    private fun textsOf(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>().map { it.text }

    // ---- E-1: EN currency codes before and after numbers

    @Test fun currencyCodeReplacesSymbolsBeforeAndAfterNumbers() {
        // English: symbol before the number
        assertEquals(
            "Analysts see upside: target USD 185.00 (+12%), 32 estimates",
            ExportBauer.appendCurrencyCode("Analysts see upside: target \$185.00 (+12%), 32 estimates", "USD"),
        )
        assertEquals("target EUR 243.54 (+33%)", ExportBauer.appendCurrencyCode("target €243.54 (+33%)", "EUR"))
        assertEquals("target GBP 95.20 (+10%)", ExportBauer.appendCurrencyCode("target £95.20 (+10%)", "GBP"))
        // German: symbol after the number
        assertEquals("Kursziel 185,00 USD (+12 %)", ExportBauer.appendCurrencyCode("Kursziel 185,00 \$ (+12 %)", "USD"))
        assertEquals("Kursziel 243,54 EUR (+33 %)", ExportBauer.appendCurrencyCode("Kursziel 243,54\u00A0€ (+33 %)", "EUR"))
        // Unknown/lowercase currency stays unchanged
        assertEquals("target 12 p", ExportBauer.appendCurrencyCode("target 12 p", "GBp"))
    }

    // ---- E-2: consistently recompute the scale value after filtered insider points

    @Test fun balanceRecalculationIsCorrectAfterInsiderFilter() {
        val punkte = listOf(
            BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.WACHSTUM, werte = listOf(15.0)),
            BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.CASHFLOW_POSITIV, werte = listOf(10e9, 15.0)),
            BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.SCHULDEN, werte = listOf(2e9, 30.0)),
            BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.INSIDER_VERKAUFEN, werte = listOf(5.0)),
        )
        val w = BullBear.balanceScale(punkte)!!
        // With insider: plus = 3.0, minus = 2.0 -> (3-2)/5 * 100 = +20
        assertEquals(20, w.wert)
        val reihe = ExportSchluss.Reihe(emptyList(), false)
        val q = Quote(symbol = "TST", price = 100.0, nativePrice = 100.0, nativeCurrency = "USD")
        val gefiltert = ExportBauer.scaleExportData(w, null, q, true, reihe, hatInsider = false)!!
        assertEquals(3, gefiltert.punkte.size)
        assertFalse(gefiltert.punkte.any { it.schluessel == "INSIDER_VERKAUFEN" })
        // Without insider: plus = 3.0, minus = 1.5 -> (3.0 - 1.5) / 4.5 * 100 = +33
        assertEquals(33, gefiltert.wert)
        val erwartet = Math.round((gefiltert.dafuer - gefiltert.dagegen) / (gefiltert.dafuer + gefiltert.dagegen) * 100.0).toInt()
        assertEquals(erwartet, gefiltert.wert)

        // If there are only insider points and they are filtered, waageDaten returns null
        val nurInsider = BullBear.balanceScale(listOf(BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.INSIDER_VERKAUFEN, werte = listOf(2.0))))!!
        assertNull(ExportBauer.scaleExportData(nurInsider, null, q, true, reihe, hatInsider = false))
    }

    // ---- R-1: ~nahestehend grouping via pk, EU N role, BaFin roles, no dangling comma

    @Test fun relatedPersonsAreSeparatedByPkAndShownWithoutWrongRole() {
        val z1 = ExportDaten.InsiderZeile("2026-11-10", "Nahestehende Person", "", false, 200_000.0, "EUR", pk = "aaaa1111")
        val z2 = ExportDaten.InsiderZeile("2026-11-12", "Nahestehende Person", "", false, 350_000.0, "EUR", pk = "bbbb2222")
        val z3 = ExportDaten.InsiderZeile("2026-11-14", "Nahestehende Person", "", false, 100_000.0, "EUR", pk = "aaaa1111")
        val d = ExportDaten("TST.DE", "Test AG", waehrung = "EUR", insider = listOf(z1, z2, z3), insiderQuellen = listOf("bafin"))

        val zahlen = ExportBericht.insiderCounts(d, true)
        // Two different people (pk aaaa1111 = 300 thousand, pk bbbb2222 = 350 thousand), not one person with 650 thousand
        assertEquals(3, zahlen.meldungenVerkauf)
        assertEquals(2, zahlen.personenVerkauf)
        assertEquals("350,0 Tsd. EUR", zahlen.groessterVerkauf)

        val alleTexte = ExportBericht.reportOf(d, true).flatMap { textsOf(it) }
        // Two separate lines for the two different related persons, without a dangling comma
        assertEquals(2, alleTexte.count { it == "Nahestehende Person" })
        assertFalse(alleTexte.any { it.startsWith("Nahestehende Person,") })
        assertTrue(alleTexte.any { it.contains("3 Meldungen") && it.contains("2 Personen") })

        // EU role N is related person, not major shareholder (SEC)
        assertEquals("Nahestehende Person", ExportBauer.euRole("N", "", nahestehend = false, de = true))
        assertEquals("Closely associated person", ExportBauer.euRole("N", "", nahestehend = false, de = false))
        assertEquals("", ExportBauer.euRole("N", "", nahestehend = true, de = true))
        assertEquals("", ExportBauer.euRole("N", "", nahestehend = true, de = false))

        // BaFin roles localized (DE/EN) and empty for related persons (no redundancy)
        assertEquals("Vorstand", ExportBauer.bafinRoleName("Vorstand", nahestehend = false, de = true))
        assertEquals("Management board", ExportBauer.bafinRoleName("Vorstand", nahestehend = false, de = false))
        assertEquals("Supervisory board", ExportBauer.bafinRoleName("Aufsichtsrat", nahestehend = false, de = false))
        assertEquals("", ExportBauer.bafinRoleName("in enger Beziehung", nahestehend = true, de = true))
        assertEquals("", ExportBauer.bafinRoleName("in enger Beziehung", nahestehend = true, de = false))
    }

    // ---- R-2: source list without hard-coded Yahoo + Cboe/ECB/Damodaran/FDIC

    @Test fun sourcesWithoutHardcodedYahooAndWithCboeEcbDamodaranFdic() {
        val basis = ExportDaten(
            symbol = "JPM", name = "JPMorgan Chase", waehrung = "USD", kurs = 210.0, eurJeEinheit = 0.92,
            kurve = listOf(180.0, 210.0),
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 12.0, brancheKgv = 13.5, brancheDamodaran = true),
            markt = ExportDaten.MarktDaten("S&P 500", 0.15, 0.04, vix = 18.2, zins = 4.1, aktieRendite = 0.17),
            fdic = FdicApi.Kennzahlen("628", "JPMORGAN CHASE BANK", "COLUMBUS", "OH", "Q3 2026", 2.75, 0.62, 1_500_000.0, 0.45, 9.10, 3_500_000_000.0, 1.32),
            yahooGenutzt = false,
        )
        val idsOhneYahoo = ExportBericht.sourceIds(basis)
        assertFalse("yahoo darf ohne Opt-in nicht enthalten sein", "yahoo" in idsOhneYahoo)
        assertTrue("ezb muss bei EUR-Umrechnung enthalten sein", "ezb" in idsOhneYahoo)
        assertTrue("cboe muss bei VIX enthalten sein", "cboe" in idsOhneYahoo)
        assertTrue("damodaran muss bei Damodaran-Branchen-KGV enthalten sein", "damodaran" in idsOhneYahoo)
        assertTrue("fdic muss bei FDIC-Bankdaten enthalten sein", "fdic" in idsOhneYahoo)

        // Check resolution (DE and EN)
        val qDe = ExportBauer.sourcesBelongingTo(listOf("cboe", "damodaran", "fdic"), true)
        assertTrue(qDe.any { it.first.contains("Cboe") && it.second.contains("VIX®") })
        assertTrue(qDe.any { it.first.contains("Damodaran") })
        assertTrue(qDe.any { it.first.contains("FDIC") })
        val qEn = ExportBauer.sourcesBelongingTo(listOf("cboe", "damodaran", "fdic"), false)
        assertTrue(qEn.any { it.first.contains("Cboe") && it.second.contains("registered trademark") })

        // Short overview calls quellenAufloeser without yahoo when yahooGenutzt == false
        var angefordert: List<String> = emptyList()
        basis.quellenAufloeser = { ids -> angefordert = ids; ExportBauer.sourcesBelongingTo(ids, true) }
        ExportBericht.shortOverview(basis, true)
        assertFalse("yahoo" in angefordert)
        assertTrue("ezb" in angefordert)
        assertTrue("damodaran" in angefordert)

        // With yahooGenutzt = true yahoo appears again
        val mitYahoo = ExportDaten(symbol = "AAPL", name = "Apple", kurve = listOf(100.0, 110.0), yahooGenutzt = true)
        assertEquals(listOf("yahoo"), ExportBericht.sourceIds(mitYahoo))
    }

    // ---- L-1: drawShortLine wraps long English SEC titles without overlap

    @Test fun shortSentenceDoesNotCollideWithLongEnglishTitles() {
        val l = Leinwand()
        val b = 239.5f
        ExportBericht.drawShortLine(l, 0f, b, "Senior Vice President, General Counsel and Secretary", "Katherine Adams")
        val texte = l.befehle.filterIsInstance<SeitenText>()
        val links = texte.filter { it.aus == SeitenAusrichtung.LINKS }
        val rechts = texte.filter { it.aus == SeitenAusrichtung.RECHTS }
        assertTrue(links.size >= 2)
        assertTrue(rechts.isNotEmpty())
        // No line on the left may touch a line on the right at the same y height
        for (a in links) {
            val aEnde = a.x + ExportSchrift.breadthOf(a.text, a.groesse, a.fett)
            for (r in rechts) {
                if (kotlin.math.abs(a.y - r.y) < 5f) {
                    val rStart = r.x - ExportSchrift.breadthOf(r.text, r.groesse, r.fett)
                    assertTrue("Ueberlappung: links endet bei $aEnde, rechts startet bei $rStart", aEnde + 4f <= rStart)
                }
            }
        }
    }

    // ---- L-2: multi-line kurz.fehlt does not reach into the bottom card

    @Test fun multiLineMissingNoteDoesNotOverlapLastCard() {
        val jahre = listOf(
            Qualitaet.Jahr("2023-12-31", "USD", umsatz = 100e9, nettogewinn = 20e9, bilanzsumme = 200e9, verbindlichkeiten = 120e9, cashflow = 25e9, freierCashflow = 18e9),
            Qualitaet.Jahr("2024-12-31", "USD", umsatz = 115e9, nettogewinn = 24e9, bilanzsumme = 215e9, verbindlichkeiten = 125e9, cashflow = 29e9, freierCashflow = 21e9),
        )
        val d = ExportDaten(
            symbol = "MEGA", name = "Mega Example Holdings Corporation", waehrung = "USD", kurs = 215.50, aenderung = 1.45,
            stand = "28.11.2026 19:30 (UTC-5), 29.11.2026 00:30 UTC", kursStand = "Kurs von 28.11.2026 19:30 (UTC-5), NASDAQ",
            kurve = List(60) { 180.0 + it * 0.5 }, kurveVon = "28.11.2025", kurveBis = "28.11.2026",
            jahre = jahre, jahreWaehrung = "USD", eurJeEinheit = 0.92,
            piotroski = Qualitaet.piotroski(jahre),
            altman = Qualitaet.Altman(3.8, Qualitaet.Zone.SICHER, 0.2, 0.4, 0.15, 2.5, 0.6, Qualitaet.Fassung.HERSTELLER),
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 24.0, kgvErwartet = 21.0, kbv = 8.0, kuv = 5.5, evEbitda = 16.0, boersenwert = 600e9, brancheKgv = 22.0, brancheDamodaran = true),
            modelle = listOf(
                ExportDaten.ModellZeile("DCF", "240,00 USD", "Wachstum 10 %", "+11 %", 240.0),
                ExportDaten.ModellZeile("Ertragswert", "190,00 USD", "Kapitalkosten 8 %", "-13 %", 190.0),
                ExportDaten.ModellZeile("Graham-Zahl", "170,00 USD", "Buchwert", "-26 %", 170.0),
            ),
            urteil = ExportDaten.Urteil("Fair bewertet", 200.0, -0.07, "Im Rahmen", "Mittel aus 3 Modellen", "170 bis 240 USD", "USD"),
            analysten = ExportDaten.Analysten(35, 1.9, 180.0, 245.0, 280.0),
            dividende = DividendenUeberblick.Werte(1.8, 3.6, 8.0, 25.0, null, null, listOf(2020 to 2.5, 2021 to 2.8, 2022 to 3.0, 2023 to 3.3, 2024 to 3.6), 5, 6.0, null),
            insider = listOf(ExportDaten.InsiderZeile("2026-10-01", "Alice Example", "CEO", false, 2_000_000.0, "USD")),
            insiderQuellen = listOf("sec"),
            landRisiko = ExportDaten.LandDaten("USA", 68.0, listOf("BASIS" to 74.0, "STRUKTUR" to -6.0)),
            konzern = ExportDaten.KonzernDaten("Mega Parent", listOf("Alice Example" to "CEO", "Bob Example" to "CFO"), 42, 12, null),
            waage = ExportDaten.WaageDaten(33, listOf(
                ExportDaten.WaagePunkt(true, 1.5, "Starkes Umsatzwachstum"),
                ExportDaten.WaagePunkt(true, 1.5, "Hoher freier Cashflow"),
                ExportDaten.WaagePunkt(false, 1.5, "Bewertung ueber dem Schnitt"),
            )),
            yahooGenutzt = true,
        )
        d.quellenAufloeser = { ids -> ExportBauer.sourcesBelongingTo(ids, true) }
        val seite = ExportBericht.shortOverview(d, true).first()
        val fehltTexte = seite.befehle.filterIsInstance<SeitenText>().filter { it.y > 680f && it.y < 792f && (it.text.startsWith("Nicht auf dieser Seite:") || it.text.endsWith("Mehr im Bericht.")) }
        assertTrue("Es sollte mindestens eine kurz.fehlt-Zeile geben", fehltTexte.isNotEmpty())
        val fehltOben = fehltTexte.minOf { it.y - it.groesse * 0.82f }
        // All 2-column cards (width < 300 pt, background KARTE) must end above kurz.fehlt
        val kartenUnten = seite.befehle.filterIsInstance<SeitenRechteck>()
            .filter { it.fuell == ExportFarbe.KARTE && it.b < 300f }
            .maxOf { it.y + it.h }
        assertTrue("Letzte Karte endet bei $kartenUnten, kurz.fehlt beginnt bei $fehltOben", kartenUnten + 3f <= fehltOben)
    }

    // ---- L-3: portfolio image export computes dynamic row height for 3-line derivative names

    @Test fun portfolioImageExportKeepsLongDerivativeNamesOutOfFooter() {
        val pos = (1..6).map { i ->
            BildExporte.DepotZeile(
                name = "Knock-out Long auf Alphabet Class A Zertifikat Serie 2026-$i (GOOGL)",
                wert = 2000.0 - i * 100.0,
                anteil = 15.0,
                aenderungProzent = 1.5,
            )
        } + BildExporte.DepotZeile("Weitere Position", 50.0, 1.0, 0.2)
        val bild = BildExporte.DepotBild(
            titel = "Übungsdepot", zeitraum = "1 Monat", datum = "28.11.2026",
            gesamt = 10_000.0, waehrung = "EUR", tagBetrag = 120.0, tagProzent = 1.2,
            kurve = listOf(9800.0, 9900.0, 10_000.0), kurveVon = "28.10.2026", kurveBis = "28.11.2026",
            positionen = pos, verbergen = false,
        )
        val seite = BildExporte.portfolioOf(bild, true)
        val fussGrenze = seite.hoehe - 40f
        val positionsTexte = seite.befehle.filterIsInstance<SeitenText>().filter { it.text.contains("Knock-out") || it.text.contains("weitere") || it.text.contains("GOOGL") }
        assertTrue(positionsTexte.isNotEmpty())
        val maxY = positionsTexte.maxOf { it.y }
        assertTrue("Positionstext bei y=$maxY ueberschreitet Fussgrenze $fussGrenze", maxY < fussGrenze)
    }

    // ---- E-3 & E-4: time zone in ExportFormat.datum and EN outlook date

    @Test fun dateWithDisplayZoneAndEnglishOutlookDate() {
        // 2026-11-29 00:30 UTC = 2026-11-28 19:30 EST (America/New_York)
        val ms = Instant.parse("2026-11-29T00:30:00Z").toEpochMilli()
        assertEquals("29.11.2026", ExportFormat.dateOf(ms, true))
        assertEquals("28.11.2026", ExportFormat.dateOf(ms, true, ZoneId.of("America/New_York")))
        assertEquals("28 Nov 2026", ExportFormat.dateOf(ms, false, ZoneId.of("America/New_York")))

        // Outlook date in the English report as "30 Oct 2026", not ISO "2026-10-30"
        val d = ExportDaten(
            symbol = "AAPL", name = "Apple", sektor = "Technology",
            ausblick = Ausblick.Fund("2026-10-30", listOf("Revenue is expected to grow.")),
        )
        val enTexte = ExportBericht.reportOf(d, false).flatMap { textsOf(it) }
        assertTrue(enTexte.any { it.contains("30 Oct 2026") })
        assertFalse(enTexte.any { it.contains("2026-10-30") })
    }

    // ---- D-2 & D-1: previous year's tax certificate without current loss pots + hidden

    @Test fun priorYearTaxCertificateShowsNoCurrentLossPools() {
        val ts2025 = LocalDateTime.of(2025, 6, 15, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val account = Account(
            transactions = listOf(Transaction("tx1", ts2025, TxType.DIVIDEND, "Muster AG", amount = 100.0, tax = 26.38, tag = "DIVIDEND")),
            tax = TaxState(year = 2026, allowanceUsed = 500.0, lossPotStocks = 1234.56, lossPotGeneral = 789.10),
        )
        val vorjahr = Documents.taxCertificate(account, 2025, 1000.0, "Max Muster")
        assertFalse(vorjahr.lines.any { it.first == S.docLossPotStocks })
        assertFalse(vorjahr.lines.any { it.first == S.docLossPotGeneral })

        val aktuell = Documents.taxCertificate(account, 2026, 1000.0, "Max Muster")
        assertTrue(aktuell.lines.any { it.first == S.docLossPotStocks })
        assertTrue(aktuell.lines.any { it.first == S.docLossPotGeneral })

        // hidden masks money amounts in the tax receipt
        val maskiert = Documents.maskedDocument(aktuell, "€")
        val topfWert = maskiert.lines.first { it.first == S.docLossPotStocks }.second
        assertEquals("•••• €", topfWert)
    }

    // ---- CSV UTF-8 BOM in German

    @Test fun germanCsvExportsSetUtf8Bom() {
        val k = Account(transactions = listOf(Transaction("d1", 1_700_000_000_000L, TxType.DEPOSIT, "", amount = 500.0)))
        assertTrue(PortfolioPerformance.csv(k, { "" }, deutsch = true, zone = ZoneOffset.UTC).startsWith("\uFEFF"))
        assertFalse(PortfolioPerformance.csv(k, { "" }, deutsch = false, zone = ZoneOffset.UTC).startsWith("\uFEFF"))

        val kerzen = listOf(Candle(1_700_000_000_000L, 10.0, 11.0, 9.0, 10.5, 100.0))
        assertTrue(Historie078.ohlcvCsv(kerzen, deutsch = true).startsWith("\uFEFF"))
        assertFalse(Historie078.ohlcvCsv(kerzen, deutsch = false).startsWith("\uFEFF"))

        val fin = listOf(Historie078.FinZeile("Y", "2025-12-31", 100.0, 50.0, 30.0, 20.0))
        assertTrue(Historie078.financialsCsv(fin, "EUR", deutsch = true).startsWith("\uFEFF"))
        assertFalse(Historie078.financialsCsv(fin, "EUR", deutsch = false).startsWith("\uFEFF"))
    }

    // ---- F-1: DuPont ROE decomposition and FDIC bank quality in the PDF report

    @Test fun dupontAndFdicAppearInPdfReport() {
        // Net margin = 20 / 100 = 20.0 %, asset turnover = 100 / 200 = 0.50x, financial leverage = 200 / 80 = 2.50x, ROE = 25.0 %
        val jahre = listOf(
            Qualitaet.Jahr("2024-12-31", "USD", umsatz = 100.0, nettogewinn = 20.0, bilanzsumme = 200.0, verbindlichkeiten = 120.0),
            Qualitaet.Jahr("2025-12-31", "USD", umsatz = 120.0, nettogewinn = 24.0, bilanzsumme = 200.0, verbindlichkeiten = 120.0),
        )
        val fdic = FdicApi.Kennzahlen(
            cert = "628", name = "JPMORGAN CHASE BANK", ort = "COLUMBUS", staat = "OH", berichtQuartal = "Q3 2026",
            nimPct = 2.85, nplPct = 0.65, nettoAbschreibungenTsd = 1_200_000.0, abschreibungsQuotePct = 0.42,
            tier1LeveragePct = 9.15, bilanzsummeTsd = 3_400_000_000.0, roaPct = 1.35,
        )
        val bank = ExportDaten(
            symbol = "JPM", name = "JPMorgan Chase", waehrung = "USD",
            sektor = "Financial Services", branche = "Banks - Diversified",
            jahre = jahre, jahreWaehrung = "USD", fdic = fdic,
        )
        assertTrue(ExportKapitel.BILANZ in ExportBericht.exportChapters(bank))

        val deTexte = ExportBericht.reportOf(bank, true).flatMap { textsOf(it) }
        assertTrue("DuPont-Titel fehlt (DE)", deTexte.any { it.contains("DuPont-Zerlegung (ROE)") })
        assertTrue("DuPont-Nettomarge fehlt (DE)", deTexte.any { it == "20,0 %" })
        assertTrue("DuPont-Kapitalumschlag fehlt (DE)", deTexte.any { it == "0,50×" })
        assertTrue("DuPont-Hebel fehlt (DE)", deTexte.any { it == "2,50×" })
        assertTrue("DuPont-ROE fehlt (DE)", deTexte.any { it == "25,0 %" })
        assertTrue("FDIC-Titel fehlt (DE)", deTexte.any { it.contains("US-Bankqualität (FDIC)") })
        assertTrue("FDIC-NIM fehlt (DE)", deTexte.any { it == "2,85 %" })
        assertTrue("FDIC-NPL fehlt (DE)", deTexte.any { it == "0,65 %" })
        assertTrue("FDIC-Tier1 fehlt (DE)", deTexte.any { it == "9,15 %" })
        assertTrue("FDIC-ROA fehlt (DE)", deTexte.any { it == "1,35 %" })

        val enTexte = ExportBericht.reportOf(bank, false).flatMap { textsOf(it) }
        assertTrue("DuPont title missing (EN)", enTexte.any { it.contains("DuPont Decomposition (ROE)") })
        assertTrue("FDIC title missing (EN)", enTexte.any { it.contains("US bank quality (FDIC)") })
        assertTrue("FDIC NIM missing (EN)", enTexte.any { it == "2.85%" })

        // Even without jahre, fdic is enough for chapter BILANZ
        val nurFdic = ExportDaten("JPM", "JPMorgan Chase", fdic = fdic)
        assertTrue(ExportKapitel.BILANZ in ExportBericht.exportChapters(nurFdic))
        assertNotNull(ExportBericht.reportOf(nurFdic, true))
    }
}
