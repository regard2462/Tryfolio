package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.CompanyInfo
import app.tryfolio.data.DepotVerwaltung085
import app.tryfolio.data.Lot
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.Position
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.TaxState
import app.tryfolio.data.ValuedPosition
import app.tryfolio.i18n.Ausbau085Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId

// Unit-Tests fuer alle neuen 0.85-Ausbaufunktionen (Depot-Durchschau, Freibetrag-Simulator,
// Mehrere Depots, Depot-Wochenuebersicht, Speicher-/Cache-Verwaltung, neue Broker-PDFs, i18n).
class Fassung085AusbauTest {

    // ------------------------------------------------------------ 1. Depot-Durchschau (X-Ray)

    @Test
    fun durchschauFasstDirektUndEtfZusammenUndErkenntKlumpen() {
        val pos = listOf(
            ValuedPosition(Position(key = "AAPL", name = "Apple", symbol = "AAPL", qty = 10.0, avgPrice = 100.0, openedAt = 1L), price = 200.0, prevPrice = 200.0),
            ValuedPosition(Position(key = "IWDA.AS", name = "iShares Core MSCI World", symbol = "IWDA.AS", qty = 50.0, avgPrice = 80.0, openedAt = 1L), price = 100.0, prevPrice = 100.0),
            ValuedPosition(Position(key = "CSPX.L", name = "iShares Core S&P 500", symbol = "CSPX.L", qty = 6.0, avgPrice = 400.0, openedAt = 1L), price = 500.0, prevPrice = 500.0),
        )
        val etfBestaende = mapOf(
            "IWDA.AS" to listOf(
                NportBestand.Position("Apple Inc", "", "US0378331005", "", 6.0, "EC", 0.0),
                NportBestand.Position("Microsoft Corp", "", "US5949181045", "", 5.0, "EC", 0.0),
                NportBestand.Position("Rest World", "", "US0000000001", "", 89.0, "EC", 0.0),
            ),
            "CSPX.L" to listOf(
                NportBestand.Position("Apple Inc", "", "US0378331005", "", 8.0, "EC", 0.0),
                NportBestand.Position("Microsoft Corp", "", "US5949181045", "", 7.0, "EC", 0.0),
                NportBestand.Position("Rest US", "", "US0000000002", "", 85.0, "EC", 0.0),
            ),
        )
        val stammSym = mapOf("AAPL" to DepotDurchschau085.Stamm("AAPL", "Apple", "US0378331005", "USA", "Technologie"))
        val stammIsin = mapOf(
            "US0378331005" to DepotDurchschau085.Stamm("AAPL", "Apple", "US0378331005", "USA", "Technologie"),
            "US5949181045" to DepotDurchschau085.Stamm("MSFT", "Microsoft", "US5949181045", "USA", "Technologie"),
        )

        val erg = DepotDurchschau085.berechnen(pos, etfBestaende, stammSym, stammIsin)
        assertEquals(10_000.0, erg.wertGesamtEur, 1e-6)
        assertEquals(2, erg.etfGesamt)
        assertEquals(2, erg.etfAufgeloest)
        assertEquals(100.0, erg.abdeckungPct, 0.1)

        // Apple: 2000 direkt (20 %) + 5000*6% (300 = 3 %) + 3000*8% (240 = 2,4 %) = 2540 EUR = 25,4 %
        val apple = erg.positionen.first { it.isin == "US0378331005" }
        assertEquals(20.0, apple.direktPct, 0.01)
        assertEquals(5.4, apple.etfPct, 0.01)
        assertEquals(25.4, apple.gesamtPct, 0.01)
        assertEquals(3, apple.quellen.size)
        assertTrue(apple.ueberschneidung)
        assertNotNull(erg.klumpenWarnung)
        assertEquals("US0378331005", erg.klumpenWarnung!!.isin)
    }

    // ------------------------------------------------------------ 2. Freibetrag-Simulator

    @Test
    fun steuerOptimiererBerechnetExakteStueckzahlMitEtfTeilfreistellungUndAktientopf() {
        // ETF im Plus: 100 Stueck zu 100 EUR gekauft, aktueller Kurs 150 EUR (50 EUR Rohgewinn/Stueck,
        // mit 30 % ETF-Teilfreistellung = 35 EUR steuerpflichtiger Gewinn je Stueck).
        // Offener Freibetrag = 700 EUR -> exakt 20 Stueck steuerfrei verkaufbar (20 * 35 = 700 EUR).
        val etfPos = ValuedPosition(
            Position(key = "IWDA.AS", name = "MSCI World ETF", symbol = "IWDA.AS", qty = 100.0, avgPrice = 100.0, openedAt = 1L, lots = listOf(Lot(100.0, 100.0, 1L)), art = AssetType.ETF.name),
            price = 150.0, prevPrice = 150.0,
        )
        val verlustAktie = ValuedPosition(
            Position(key = "SAP.DE", name = "SAP SE", symbol = "SAP.DE", qty = 10.0, avgPrice = 200.0, openedAt = 1L, lots = listOf(Lot(10.0, 200.0, 1L)), art = AssetType.STOCK.name),
            price = 160.0, prevPrice = 160.0,
        )
        val konto = Account(
            tax = TaxState(year = 2026, allowanceUsed = 300.0, lossPotStocks = 500.0, lossPotGeneral = 0.0),
        )
        val erg = SteuerOptimierer085.berechnen(
            account = konto,
            positionen = listOf(etfPos, verlustAktie),
            freibetragGesamt = 1000.0,
            methode = KostenbasisMethode.FIFO,
            now = LocalDate.of(2026, 11, 29).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli(),
        )
        assertEquals(700.0, erg.offenerFreibetrag, 0.01)
        assertEquals(500.0, erg.offenerAktientopf, 0.01)
        // Aktientopf darf NICHT fuer den ETF verwendet werden -> Warnung aktiv
        assertTrue(erg.aktientopfOhneAktienWarnung)
        assertEquals(1, erg.vorschlaege.size)
        val v = erg.vorschlaege.first()
        assertEquals("IWDA.AS", v.symbol)
        assertTrue(v.teilfreistellungAktiv)
        assertFalse(v.nutztAktientopf)
        assertEquals(20.0, v.stueckVerkaufen, 0.05)
        assertEquals(700.0, v.steuerpflichtigerGewinnEur, 2.0)

        assertEquals(1, erg.verlustKandidaten.size)
        assertEquals("SAP.DE", erg.verlustKandidaten.first().symbol)
        assertTrue(erg.verlustKandidaten.first().inAktientopf)
        assertEquals(400.0, erg.verlustKandidaten.first().verlustEur, 0.01)
    }

    @Test
    fun steuerOptimiererUnterscheidetFifoUndLifoBeiMehrerenKaufposten() {
        // Posten 1 (alt): 10 Stueck zu 100 EUR (Gewinn 100 EUR/Stk)
        // Posten 2 (neu): 10 Stueck zu 180 EUR (Gewinn 20 EUR/Stk)
        val aktie = ValuedPosition(
            Position(
                key = "AAPL", name = "Apple", symbol = "AAPL", qty = 20.0, avgPrice = 140.0, openedAt = 1000L,
                lots = listOf(Lot(10.0, 100.0, 1000L), Lot(10.0, 180.0, 2000L)),
            ),
            price = 200.0, prevPrice = 200.0,
        )
        val konto = Account(tax = TaxState(year = 2026))
        val now = LocalDate.of(2026, 11, 29).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()

        val fifo = SteuerOptimierer085.berechnen(konto, listOf(aktie), 200.0, KostenbasisMethode.FIFO, now)
        val lifo = SteuerOptimierer085.berechnen(konto, listOf(aktie), 200.0, KostenbasisMethode.LIFO, now)

        // FIFO: 200 EUR Gewinn = 2 Stueck aus Posten 1 (je 100 EUR Gewinn)
        assertEquals(2.0, fifo.vorschlaege.first().stueckVerkaufen, 0.05)
        // LIFO: 200 EUR Gewinn = 10 Stueck aus Posten 2 (je 20 EUR Gewinn)
        assertEquals(10.0, lifo.vorschlaege.first().stueckVerkaufen, 0.05)
    }

    // ------------------------------------------------------------ 3. Mehrere Depots

    @Test
    fun depotVerwaltungAnlegenUmbenennenLoeschenUndPersistenz() {
        val dir = Files.createTempDirectory("tryfolio-depots").toFile()
        try {
            val start = DepotVerwaltung085.laden(dir)
            assertEquals(DepotVerwaltung085.HAUPT_ID, start.aktiv)
            assertEquals(File(dir, "account.json"), DepotVerwaltung085.dateiFuer(dir, DepotVerwaltung085.HAUPT_ID))

            val (v2, neu) = DepotVerwaltung085.anlegen(start, "Echtes Depot", 123L)!!
            assertEquals(2, v2.eintraege.size)
            assertTrue(DepotVerwaltung085.dateiFuer(dir, neu.id).path.contains("depots"))

            val v3 = DepotVerwaltung085.umbenennen(v2, neu.id, "Altersvorsorge")!!
            assertEquals("Altersvorsorge", v3.eintraege.first { it.id == neu.id }.name)

            DepotVerwaltung085.speichern(dir, v3.copy(aktiv = neu.id))
            val geladen = DepotVerwaltung085.laden(dir)
            assertEquals(neu.id, geladen.aktiv)
            assertEquals(2, geladen.eintraege.size)

            // Hauptdepot kann nicht geloescht werden
            assertNull(DepotVerwaltung085.loeschen(geladen, DepotVerwaltung085.HAUPT_ID))
            // Zweitdepot loeschen schaltet zurueck auf Hauptdepot
            val v4 = DepotVerwaltung085.loeschen(geladen, neu.id)!!
            assertEquals(DepotVerwaltung085.HAUPT_ID, v4.aktiv)
            assertEquals(1, v4.eintraege.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ------------------------------------------------------------ 5. Speicher- und Cache-Verwaltung

    @Test
    fun speicherVerwaltungLoeschtNurBekannteCachesUndLaesstAllesAndereStehen() {
        val dir = Files.createTempDirectory("tryfolio-cache").toFile()
        try {
            // Nutzerdaten und Zustand: nie angefasst
            val nieLoeschen = listOf(
                "account.json", "account.bak.json", "depots.json", "companies.json", "sperre.json", "kennung.salz", "rueckblicke.json",
                "finder-alarme.json", "investoren-selbst.json", "melder13f.json", "pflege13f.txt", "ter-verlauf.json", "news-gemeldet.txt",
                "abrufsperren.txt", "abrufsperren.kennung", "trends.json", "welt-mitteilung.json", "finder-wahl.txt",
                "unbekannt.dat", "account.unlesbar-1.json",
            )
            for (n in nieLoeschen) File(dir, n).writeText("x")
            for (o in listOf("kursdateien", "importe", "depots", "tresor", "datastore")) File(dir, o).apply { mkdirs(); File(this, "a.json").writeText("x") }
            File(dir, "depots/rueckblicke_zweit.json").writeText("x")
            // Caches der Positivliste
            File(dir, "etf-anbieter").apply { mkdirs(); File(this, "ishares-uk.txt").writeBytes(ByteArray(4096)) }
            File(dir, "jodi.json").writeBytes(ByteArray(2048))
            File(dir, "stand").apply { mkdirs(); File(this, "kurse.txt").writeBytes(ByteArray(1000)) }
            File(dir, "insider_de.json").writeBytes(ByteArray(500))
            File(dir, "globus").apply { mkdirs(); File(this, "moex.txt").writeBytes(ByteArray(300)); File(this, "selbst_xx.txt").writeText("von Hand geholt") }

            val vor = SpeicherVerwaltung085.messen(dir)
            assertEquals(4096L, vor.first { it.kategorie == SpeicherVerwaltung085.Kategorie.ETF }.bytes)
            assertEquals(2048L + 300L, vor.first { it.kategorie == SpeicherVerwaltung085.Kategorie.LAENDER }.bytes)
            assertEquals(1000L, vor.first { it.kategorie == SpeicherVerwaltung085.Kategorie.SONSTIGE }.bytes)
            assertEquals(500L, vor.first { it.kategorie == SpeicherVerwaltung085.Kategorie.INSIDER }.bytes)

            assertEquals(4096L, SpeicherVerwaltung085.leeren(dir, SpeicherVerwaltung085.Kategorie.ETF))
            assertTrue(File(dir, "jodi.json").exists())
            SpeicherVerwaltung085.leeren(dir, null)
            assertFalse(File(dir, "jodi.json").exists())
            assertFalse(File(dir, "stand/kurse.txt").exists())
            assertFalse(File(dir, "insider_de.json").exists())
            assertFalse(File(dir, "globus/moex.txt").exists())
            // Vom Nutzer geholte Seite im Cache-Ordner bleibt
            assertTrue(File(dir, "globus/selbst_xx.txt").exists())
            for (n in nieLoeschen) assertTrue("$n muss bleiben", File(dir, n).exists())
            for (o in listOf("kursdateien", "importe", "depots", "tresor", "datastore")) assertTrue("$o muss bleiben", File(dir, "$o/a.json").exists())
            assertTrue(File(dir, "depots/rueckblicke_zweit.json").exists())
            assertEquals("1,5 MB", SpeicherVerwaltung085.formatGroesse((1.5 * 1024 * 1024).toLong(), true))
            assertEquals("1.5 MB", SpeicherVerwaltung085.formatGroesse((1.5 * 1024 * 1024).toLong(), false))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ------------------------------------------------------------ 6. Neue Broker-PDF-Formate

    @Test
    fun brokerPdf085LiestFinanzenZeroSmartbrokerPlusTradersPlaceUndIbkr() {
        val zeroText = """
            finanzen.net zero
            Baader Bank AG
            Wertpapierabrechnung: Kauf
            Wertpapierbezeichnung
            iShares Core MSCI World UCITS ETF
            ISIN: IE00B4L5Y983
            Nominale Stk. 10,0000
            Kurs EUR 95,50
            Kurswert EUR 955,00
            Mindermengenzuschlag EUR 1,00
            Handelsdatum: 18.11.2026
            Zu Ihren Lasten EUR 956,00
        """.trimIndent()
        val zero = BrokerPdfImport.parseText(zeroText)!!
        assertEquals(BrokerPdfImport.Broker.FINANZEN_ZERO, zero.broker)
        assertEquals(BrokerPdfImport.Richtung.KAUF, zero.richtung)
        assertEquals("IE00B4L5Y983", zero.isin)
        assertEquals(10.0, zero.stueck, 1e-6)
        assertEquals(95.5, zero.kurs, 1e-6)
        assertEquals(1.0, zero.gebuehr, 1e-6)
        assertEquals(LocalDate.of(2026, 11, 18), zero.datum)

        val sbPlus = BrokerPdfImport.parseText(zeroText.replace("finanzen.net zero", "Smartbroker+"))!!
        assertEquals(BrokerPdfImport.Broker.SMARTBROKER_PLUS, sbPlus.broker)

        val tradersPlace = BrokerPdfImport.parseText(zeroText.replace("finanzen.net zero", "Traders Place"))!!
        assertEquals(BrokerPdfImport.Broker.TRADERS_PLACE, tradersPlace.broker)

        val ibkrText = """
            Interactive Brokers
            Activity Statement
            Trades
            Stocks
            Symbol Date/Time Quantity T. Price C. Price Proceeds Comm/Fee Basis Realized P/L MTM P/L Code
            USD
            AAPL 2026-11-18, 15:32:10 5 225.40 226.10 -1,127.00 -1.05 1,128.05 0.00 3.50 O
            MSFT 2026-11-19, 10:01:45 -2 410.00 408.00 820.00 -1.00 -700.00 120.00 -4.00 C
            Total in USD 1,000.00 -2.05
            Forex
            Symbol Date/Time Quantity T. Price Proceeds Comm/Fee
            EUR.USD 2026-11-20, 09:00:00 1,000 1.08 -1,080.00 -2.00
            Financial Instrument Information
            Symbol Description Conid Security ID Listing Exch Multiplier Type
            AAPL APPLE INC 265598 US0378331005 NASDAQ 1 COMMON
            MSFT MICROSOFT CORP 272093 US5949181045 NASDAQ 1 COMMON
        """.trimIndent()
        val g = BrokerPdfImport.lesenAlle(ibkrText)
        assertEquals(0, g.nichtErkannt)
        assertEquals(2, g.abrechnungen.size)
        val kauf = g.abrechnungen[0]
        assertEquals(BrokerPdfImport.Broker.INTERACTIVE_BROKERS, kauf.broker)
        assertEquals(BrokerPdfImport.Richtung.KAUF, kauf.richtung)
        assertEquals("US0378331005", kauf.isin)
        assertEquals(5.0, kauf.stueck, 1e-6)
        assertEquals(225.40, kauf.kurs, 1e-6)
        assertEquals("USD", kauf.waehrung)
        assertEquals(1.05, kauf.gebuehrFremd["USD"] ?: 0.0, 1e-6)
        assertEquals(LocalDate.of(2026, 11, 18), kauf.datum)
        val verkauf = g.abrechnungen[1]
        assertEquals(BrokerPdfImport.Richtung.VERKAUF, verkauf.richtung)
        assertEquals(2.0, verkauf.stueck, 1e-6)
        assertEquals("US5949181045", verkauf.isin)
        // Ohne den Abschnitt mit den ISINs gilt das Symbol; Devisen werden nicht gelesen
        val ohneIsin = BrokerPdfImport.lesenAlle(ibkrText.substringBefore("Financial Instrument Information"))
        assertEquals("AAPL", ohneIsin.abrechnungen[0].isin)
        assertEquals(2, ohneIsin.abrechnungen.size)
        // Mehrere Trades sind als Einzelbeleg nicht eindeutig
        assertNull(BrokerPdfImport.parseText(ibkrText))
    }

    @Test
    fun brokerPdf085VerkaufMitLastenZeileBleibtVerkaufUndDruckdatumZaehltNicht() {
        val text = """
            finanzen.net zero
            Erstellt am 01.12.2026
            Wertpapierabrechnung: Verkauf
            Wertpapierbezeichnung
            iShares Core MSCI World UCITS ETF
            ISIN: IE00B4L5Y983
            Nominale Stk. 10,0000
            Kurs EUR 100,00
            Kurswert EUR 1.000,00
            Provision EUR 1,00
            Zu Ihren Lasten EUR 1,00
            Zu Ihren Gunsten EUR 999,00
        """.trimIndent()
        // Ohne beschriftetes Handelsdatum wird nicht geraten
        assertNull(BrokerPdfImport.parseText(text))
        val mit = BrokerPdfImport.parseText(text.replace("Provision", "Handelsdatum: 25.11.2026\nProvision"))!!
        assertEquals(BrokerPdfImport.Richtung.VERKAUF, mit.richtung)
        assertEquals(LocalDate.of(2026, 11, 25), mit.datum)
    }

    // ------------------------------------------------------------ 7. i18n Dauerregeln

    @Test
    fun ausbau085TexteVollstaendigUndOhneVerbotszeichen() {
        assertEquals(Ausbau085Texte.schluessel(true), Ausbau085Texte.schluessel(false))
        for (lang in listOf(app.tryfolio.data.Lang.DE, app.tryfolio.data.Lang.EN)) {
            app.tryfolio.i18n.I18n.lang = lang
            for (k in Ausbau085Texte.schluessel(lang == app.tryfolio.data.Lang.DE)) {
                val txt = Ausbau085Texte.t(k)
                assertFalse("Semikolon in $k ($lang): $txt", txt.contains(';'))
                assertFalse("Geviertstrich in $k ($lang): $txt", txt.contains('—'))
                assertFalse("Gedankenstrich in $k ($lang): $txt", txt.contains(" – "))
                assertFalse("ASCII-Punkte in $k ($lang): $txt", txt.contains("..."))
            }
        }
    }
}
