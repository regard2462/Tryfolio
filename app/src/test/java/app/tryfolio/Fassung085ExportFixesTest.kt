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

// [0.85] Offline-Unit-Tests fuer alle Export-Bugfixes, Layout-Korrekturen und neuen 0.84-Bloecke (E-1..E-3, R-1, R-2, L-1..L-4, D-1, D-2, F-1).
class Fassung085ExportFixesTest {

    private fun texte(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>().map { it.text }

    // ---- E-1: EN-Waehrungskuerzel vor und hinter Zahlen

    @Test fun waehrungKuerzelErsetztSymboleVorUndHinterZahlen() {
        // Englisch: Symbol vor der Zahl
        assertEquals(
            "Analysts see upside: target USD 185.00 (+12%), 32 estimates",
            ExportBauer.waehrungKuerzel("Analysts see upside: target \$185.00 (+12%), 32 estimates", "USD"),
        )
        assertEquals("target EUR 243.54 (+33%)", ExportBauer.waehrungKuerzel("target €243.54 (+33%)", "EUR"))
        assertEquals("target GBP 95.20 (+10%)", ExportBauer.waehrungKuerzel("target £95.20 (+10%)", "GBP"))
        // Deutsch: Symbol hinter der Zahl
        assertEquals("Kursziel 185,00 USD (+12 %)", ExportBauer.waehrungKuerzel("Kursziel 185,00 \$ (+12 %)", "USD"))
        assertEquals("Kursziel 243,54 EUR (+33 %)", ExportBauer.waehrungKuerzel("Kursziel 243,54\u00A0€ (+33 %)", "EUR"))
        // Unbekannte/kleingeschriebene Waehrung bleibt unveraendert
        assertEquals("target 12 p", ExportBauer.waehrungKuerzel("target 12 p", "GBp"))
    }

    // ---- E-2: Waage-Wert nach gefilterten Insider-Punkten konsistent neu berechnen

    @Test fun waageNeuberechnungStimmtNachInsiderFilter() {
        val punkte = listOf(
            BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.WACHSTUM, werte = listOf(15.0)),
            BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.CASHFLOW_POSITIV, werte = listOf(10e9, 15.0)),
            BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.SCHULDEN, werte = listOf(2e9, 30.0)),
            BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.INSIDER_VERKAUFEN, werte = listOf(5.0)),
        )
        val w = BullBear.waage(punkte)!!
        // Mit Insider: plus = 3.0, minus = 2.0 -> (3-2)/5 * 100 = +20
        assertEquals(20, w.wert)
        val reihe = ExportSchluss.Reihe(emptyList(), false)
        val q = Quote(symbol = "TST", price = 100.0, nativePrice = 100.0, nativeCurrency = "USD")
        val gefiltert = ExportBauer.waageDaten(w, null, q, true, reihe, hatInsider = false)!!
        assertEquals(3, gefiltert.punkte.size)
        assertFalse(gefiltert.punkte.any { it.schluessel == "INSIDER_VERKAUFEN" })
        // Ohne Insider: plus = 3.0, minus = 1.5 -> (3.0 - 1.5) / 4.5 * 100 = +33
        assertEquals(33, gefiltert.wert)
        val erwartet = Math.round((gefiltert.dafuer - gefiltert.dagegen) / (gefiltert.dafuer + gefiltert.dagegen) * 100.0).toInt()
        assertEquals(erwartet, gefiltert.wert)

        // Wenn nur Insider-Punkte vorhanden sind und gefiltert werden, liefert waageDaten null
        val nurInsider = BullBear.waage(listOf(BullBear.Punkt(BullBear.Seite.BEAR, kennzahl = BullBear.Kennzahl.INSIDER_VERKAUFEN, werte = listOf(2.0))))!!
        assertNull(ExportBauer.waageDaten(nurInsider, null, q, true, reihe, hatInsider = false))
    }

    // ---- R-1: ~nahestehend Gruppierung ueber pk, EU-N-Rolle, BaFin-Rollen, kein haengendes Komma

    @Test fun nahestehendPersonenWerdenUeberPkGetrenntUndOhneFalscheRolleGezeigt() {
        val z1 = ExportDaten.InsiderZeile("2026-11-10", "Nahestehende Person", "", false, 200_000.0, "EUR", pk = "aaaa1111")
        val z2 = ExportDaten.InsiderZeile("2026-11-12", "Nahestehende Person", "", false, 350_000.0, "EUR", pk = "bbbb2222")
        val z3 = ExportDaten.InsiderZeile("2026-11-14", "Nahestehende Person", "", false, 100_000.0, "EUR", pk = "aaaa1111")
        val d = ExportDaten("TST.DE", "Test AG", waehrung = "EUR", insider = listOf(z1, z2, z3), insiderQuellen = listOf("bafin"))

        val zahlen = ExportBericht.insiderZahlen(d, true)
        // Zwei verschiedene Personen (pk aaaa1111 = 300 Tsd., pk bbbb2222 = 350 Tsd.), nicht eine Person mit 650 Tsd.
        assertEquals(3, zahlen.meldungenVerkauf)
        assertEquals(2, zahlen.personenVerkauf)
        assertEquals("350,0 Tsd. EUR", zahlen.groessterVerkauf)

        val alleTexte = ExportBericht.bericht(d, true).flatMap { texte(it) }
        // Zwei getrennte Zeilen fuer die beiden verschiedenen nahestehenden Personen, ohne haengendes Komma
        assertEquals(2, alleTexte.count { it == "Nahestehende Person" })
        assertFalse(alleTexte.any { it.startsWith("Nahestehende Person,") })
        assertTrue(alleTexte.any { it.contains("3 Meldungen") && it.contains("2 Personen") })

        // EU-Rolle N ist Nahestehende Person, nicht Grossaktionaer (SEC)
        assertEquals("Nahestehende Person", ExportBauer.euRolle("N", "", nahestehend = false, de = true))
        assertEquals("Closely associated person", ExportBauer.euRolle("N", "", nahestehend = false, de = false))
        assertEquals("", ExportBauer.euRolle("N", "", nahestehend = true, de = true))
        assertEquals("", ExportBauer.euRolle("N", "", nahestehend = true, de = false))

        // BaFin-Rollen lokalisiert (DE/EN) und bei nahestehend leer (keine Redundanz)
        assertEquals("Vorstand", ExportBauer.bafinRolle("Vorstand", nahestehend = false, de = true))
        assertEquals("Management board", ExportBauer.bafinRolle("Vorstand", nahestehend = false, de = false))
        assertEquals("Supervisory board", ExportBauer.bafinRolle("Aufsichtsrat", nahestehend = false, de = false))
        assertEquals("", ExportBauer.bafinRolle("in enger Beziehung", nahestehend = true, de = true))
        assertEquals("", ExportBauer.bafinRolle("in enger Beziehung", nahestehend = true, de = false))
    }

    // ---- R-2: Quellenverzeichnis ohne hartes Yahoo + Cboe/EZB/Damodaran/FDIC

    @Test fun quellenOhneHartesYahooUndMitCboeEzbDamodaranFdic() {
        val basis = ExportDaten(
            symbol = "JPM", name = "JPMorgan Chase", waehrung = "USD", kurs = 210.0, eurJeEinheit = 0.92,
            kurve = listOf(180.0, 210.0),
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 12.0, brancheKgv = 13.5, brancheDamodaran = true),
            markt = ExportDaten.MarktDaten("S&P 500", 0.15, 0.04, vix = 18.2, zins = 4.1, aktieRendite = 0.17),
            fdic = FdicApi.Kennzahlen("628", "JPMORGAN CHASE BANK", "COLUMBUS", "OH", "Q3 2026", 2.75, 0.62, 1_500_000.0, 0.45, 9.10, 3_500_000_000.0, 1.32),
            yahooGenutzt = false,
        )
        val idsOhneYahoo = ExportBericht.quellenIds(basis)
        assertFalse("yahoo darf ohne Opt-in nicht enthalten sein", "yahoo" in idsOhneYahoo)
        assertTrue("ezb muss bei EUR-Umrechnung enthalten sein", "ezb" in idsOhneYahoo)
        assertTrue("cboe muss bei VIX enthalten sein", "cboe" in idsOhneYahoo)
        assertTrue("damodaran muss bei Damodaran-Branchen-KGV enthalten sein", "damodaran" in idsOhneYahoo)
        assertTrue("fdic muss bei FDIC-Bankdaten enthalten sein", "fdic" in idsOhneYahoo)

        // Aufloesung pruefen (DE und EN)
        val qDe = ExportBauer.quellenFuer(listOf("cboe", "damodaran", "fdic"), true)
        assertTrue(qDe.any { it.first.contains("Cboe") && it.second.contains("VIX®") })
        assertTrue(qDe.any { it.first.contains("Damodaran") })
        assertTrue(qDe.any { it.first.contains("FDIC") })
        val qEn = ExportBauer.quellenFuer(listOf("cboe", "damodaran", "fdic"), false)
        assertTrue(qEn.any { it.first.contains("Cboe") && it.second.contains("registered trademark") })

        // Kurzuebersicht ruft quellenAufloeser ohne yahoo auf, wenn yahooGenutzt == false
        var angefordert: List<String> = emptyList()
        basis.quellenAufloeser = { ids -> angefordert = ids; ExportBauer.quellenFuer(ids, true) }
        ExportBericht.kurzuebersicht(basis, true)
        assertFalse("yahoo" in angefordert)
        assertTrue("ezb" in angefordert)
        assertTrue("damodaran" in angefordert)

        // Mit yahooGenutzt = true erscheint yahoo wieder
        val mitYahoo = ExportDaten(symbol = "AAPL", name = "Apple", kurve = listOf(100.0, 110.0), yahooGenutzt = true)
        assertEquals(listOf("yahoo"), ExportBericht.quellenIds(mitYahoo))
    }

    // ---- L-1: kurzSatz bricht lange englische SEC-Titel ohne Ueberlappung um

    @Test fun kurzSatzKollidiertNichtBeiLangenEnglischenTiteln() {
        val l = Leinwand()
        val b = 239.5f
        ExportBericht.kurzSatz(l, 0f, b, "Senior Vice President, General Counsel and Secretary", "Katherine Adams")
        val texte = l.befehle.filterIsInstance<SeitenText>()
        val links = texte.filter { it.aus == SeitenAusrichtung.LINKS }
        val rechts = texte.filter { it.aus == SeitenAusrichtung.RECHTS }
        assertTrue(links.size >= 2)
        assertTrue(rechts.isNotEmpty())
        // Keine Zeile links darf eine Zeile rechts auf derselben y-Hoehe beruehren
        for (a in links) {
            val aEnde = a.x + ExportSchrift.breite(a.text, a.groesse, a.fett)
            for (r in rechts) {
                if (kotlin.math.abs(a.y - r.y) < 5f) {
                    val rStart = r.x - ExportSchrift.breite(r.text, r.groesse, r.fett)
                    assertTrue("Ueberlappung: links endet bei $aEnde, rechts startet bei $rStart", aEnde + 4f <= rStart)
                }
            }
        }
    }

    // ---- L-2: Mehrzeiliges kurz.fehlt ragt nicht in die unterste Karte

    @Test fun mehrzeiligesKurzFehltRagtNichtInLetzteKarte() {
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
        d.quellenAufloeser = { ids -> ExportBauer.quellenFuer(ids, true) }
        val seite = ExportBericht.kurzuebersicht(d, true).first()
        val fehltTexte = seite.befehle.filterIsInstance<SeitenText>().filter { it.y > 680f && it.y < 792f && (it.text.startsWith("Nicht auf dieser Seite:") || it.text.endsWith("Mehr im Bericht.")) }
        assertTrue("Es sollte mindestens eine kurz.fehlt-Zeile geben", fehltTexte.isNotEmpty())
        val fehltOben = fehltTexte.minOf { it.y - it.groesse * 0.82f }
        // Alle 2-Spalten-Karten (Breite < 300 pt, Hintergrund KARTE) muessen ueber kurz.fehlt enden
        val kartenUnten = seite.befehle.filterIsInstance<SeitenRechteck>()
            .filter { it.fuell == ExportFarbe.KARTE && it.b < 300f }
            .maxOf { it.y + it.h }
        assertTrue("Letzte Karte endet bei $kartenUnten, kurz.fehlt beginnt bei $fehltOben", kartenUnten + 3f <= fehltOben)
    }

    // ---- L-3: Depot-Bildexport rechnet dynamische Zeilenhoehe fuer 3-zeilige Derivatnamen

    @Test fun depotBildexportLaesstMehrzeiligeDerivatnamenNichtInDenFussLaufen() {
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
        val seite = BildExporte.depot(bild, true)
        val fussGrenze = seite.hoehe - 40f
        val positionsTexte = seite.befehle.filterIsInstance<SeitenText>().filter { it.text.contains("Knock-out") || it.text.contains("weitere") || it.text.contains("GOOGL") }
        assertTrue(positionsTexte.isNotEmpty())
        val maxY = positionsTexte.maxOf { it.y }
        assertTrue("Positionstext bei y=$maxY ueberschreitet Fussgrenze $fussGrenze", maxY < fussGrenze)
    }

    // ---- E-3 & E-4: Zeitzone in ExportFormat.datum und EN-Ausblick-Datum

    @Test fun datumMitAnzeigeZoneUndEnglischesAusblickDatum() {
        // 2026-11-29 00:30 UTC = 2026-11-28 19:30 EST (America/New_York)
        val ms = Instant.parse("2026-11-29T00:30:00Z").toEpochMilli()
        assertEquals("29.11.2026", ExportFormat.datum(ms, true))
        assertEquals("28.11.2026", ExportFormat.datum(ms, true, ZoneId.of("America/New_York")))
        assertEquals("28 Nov 2026", ExportFormat.datum(ms, false, ZoneId.of("America/New_York")))

        // Ausblick-Datum im englischen Bericht als "30 Oct 2026", nicht ISO "2026-10-30"
        val d = ExportDaten(
            symbol = "AAPL", name = "Apple", sektor = "Technology",
            ausblick = Ausblick.Fund("2026-10-30", listOf("Revenue is expected to grow.")),
        )
        val enTexte = ExportBericht.bericht(d, false).flatMap { texte(it) }
        assertTrue(enTexte.any { it.contains("30 Oct 2026") })
        assertFalse(enTexte.any { it.contains("2026-10-30") })
    }

    // ---- D-2 & D-1: Vorjahres-Steuerbescheinigung ohne aktuelle Verlusttoepfe + verdeckt

    @Test fun vorjahresSteuerbescheinigungZeigtKeineAktuellenVerlusttoepfe() {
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

        // verdeckt maskiert Geldbetraege im Steuerbeleg
        val maskiert = Documents.verdeckt(aktuell, "€")
        val topfWert = maskiert.lines.first { it.first == S.docLossPotStocks }.second
        assertEquals("•••• €", topfWert)
    }

    // ---- CSV UTF-8-BOM auf Deutsch

    @Test fun csvExporteSetzenUtf8BomAufDeutsch() {
        val k = Account(transactions = listOf(Transaction("d1", 1_700_000_000_000L, TxType.DEPOSIT, "", amount = 500.0)))
        assertTrue(PortfolioPerformance.csv(k, { "" }, deutsch = true, zone = ZoneOffset.UTC).startsWith("\uFEFF"))
        assertFalse(PortfolioPerformance.csv(k, { "" }, deutsch = false, zone = ZoneOffset.UTC).startsWith("\uFEFF"))

        val kerzen = listOf(Candle(1_700_000_000_000L, 10.0, 11.0, 9.0, 10.5, 100.0))
        assertTrue(Historie078.ohlcvCsv(kerzen, deutsch = true).startsWith("\uFEFF"))
        assertFalse(Historie078.ohlcvCsv(kerzen, deutsch = false).startsWith("\uFEFF"))

        val fin = listOf(Historie078.FinZeile("Y", "2025-12-31", 100.0, 50.0, 30.0, 20.0))
        assertTrue(Historie078.finanzenCsv(fin, "EUR", deutsch = true).startsWith("\uFEFF"))
        assertFalse(Historie078.finanzenCsv(fin, "EUR", deutsch = false).startsWith("\uFEFF"))
    }

    // ---- F-1: DuPont-ROE-Zerlegung und FDIC-Bankqualitaet im PDF-Bericht

    @Test fun dupontUndFdicErscheinenImPdfBericht() {
        // Nettomarge = 20 / 100 = 20,0 %, Kapitalumschlag = 100 / 200 = 0,50x, Finanzhebel = 200 / 80 = 2,50x, ROE = 25,0 %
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
        assertTrue(ExportKapitel.BILANZ in ExportBericht.kapitel(bank))

        val deTexte = ExportBericht.bericht(bank, true).flatMap { texte(it) }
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

        val enTexte = ExportBericht.bericht(bank, false).flatMap { texte(it) }
        assertTrue("DuPont title missing (EN)", enTexte.any { it.contains("DuPont Decomposition (ROE)") })
        assertTrue("FDIC title missing (EN)", enTexte.any { it.contains("US bank quality (FDIC)") })
        assertTrue("FDIC NIM missing (EN)", enTexte.any { it == "2.85%" })

        // Auch ohne jahre reicht fdic fuer Kapitel BILANZ
        val nurFdic = ExportDaten("JPM", "JPMorgan Chase", fdic = fdic)
        assertTrue(ExportKapitel.BILANZ in ExportBericht.kapitel(nurFdic))
        assertNotNull(ExportBericht.bericht(nurFdic, true))
    }
}
