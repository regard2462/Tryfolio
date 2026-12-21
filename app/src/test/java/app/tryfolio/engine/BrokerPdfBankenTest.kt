package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// 0.84: Erste Bank, DADAT, Commerzbank, Degiro, Peaks, Vanguard, apoBank, Targobank, Tradegate, Volksbanken as well as S Broker and
// 1822direkt in the DKB layout. All texts are self-written, the numbers invented; they only mimic the form of the receipts.
class BrokerPdfBankenTest {

    private fun lies(vararg zeilen: String) = BrokerPdfImport.parseText(zeilen.joinToString("\n"))
    private fun allOf(vararg zeilen: String) = BrokerPdfImport.parseAllStatements(zeilen.joinToString("\n"))

    // ------------------------------------------------------------------ Erste Bank

    private fun ersteConfirmation(art: String, kurswert: String, posten: String, gesamt: String) = arrayOf(
        "Wien, 23.09.2015", "WERTPAPIERBESTÄTIGUNG", "IHR $art", "Börse: Vienna Stock Exchange Kurswert: EUR $kurswert",
        "Wertpapier: BEISPIEL AG AKT. $posten", "WP-Kenn-Nr.: AT0000000101", "Stück: 100,00", "Gesamtbetrag: EUR $gesamt", "Preis: EUR 30,00",
        "Handelstag: 23.09.2015", "Ausführung:", "Ausführungsdatum: 23.09.2015 Ausführungszeit: 09:02:20", "ecetra Central European e-Finance AG",
    )

    @Test
    fun firstConfirmationBuyWithFee() {
        val a = lies(*ersteConfirmation("KAUF", "3.000,00", "Tradinggebühren: EUR 12,50", "3.012,50"))!!
        assertEquals(Broker.ERSTE, a.broker)
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals("AT0000000101", a.isin)
        assertEquals(100.0, a.stueck, 1e-9)
        assertEquals(12.5, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2015, 9, 23), a.datum)
    }

    @Test
    fun firstConfirmationSaleWithNegativeCommission() {
        val a = lies(*ersteConfirmation("VERKAUF", "3.000,00", "WP-Kommission: EUR 12,50-", "2.987,50"))!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(12.5, a.gebuehr, 1e-9)
    }

    @Test
    fun firstConfirmationWithWrongTotalIsRejected() {
        assertNull(lies(*ersteConfirmation("KAUF", "3.000,00", "Tradinggebühren: EUR 12,50", "3.020,00")))
    }

    @Test
    fun firstConfirmationWithFrontLoadInPrice() {
        val a = lies(
            "ecetra Central European e-Finance AG", "WERTPAPIERBESTÄTIGUNG", "IHR KAUF", "Ausserbörslich Kurswert: EUR 100,00",
            "Wertpapier: BEISPIEL FONDS", "WP-Kenn-Nr.: DE0000000102", "Stück: 2,000 Gesamtbetrag: EUR 100,00", "NAV: EUR 48,0000", "Preis: EUR 50,0000",
            "Handelstag: 20. Juli 2009", "Ausführungsdatum: 21. Juli 2009 Ausführungszeit: 18:00:00",
        )!!
        assertEquals(96.0, a.brutto!!, 1e-9)
        assertEquals(4.0, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2009, 7, 21), a.datum)
    }

    private fun sparkasseReceiptFixture(auftrag: String) = arrayOf(
        "Beispiel Sparkasse Aktiengesellschaft", "WERTPAPIER WERTPAPIERDEPOT", "Kauf Marktplatz 99999-000001", "WERTPAPIER", "Kauf Marktplatz",
        "Ihr Auftrag vom 14.09.2022, 14:10 Uhr Auftragsnummer $auftrag", "DE0000000103 BEISPIEL SE Kupon: 29", "NAMENS-AKTIEN O.N.",
        "Limit: Bestens beratungsfreies Geschäft", "Nominale/Stück Kurs Kurswert", "Marktplatz: XETRA FFT Ausführungszeit: 14:10:34 Schlusstag: 14.09.2022",
        "20,00 STK 120,00 EUR 2.400,00 EUR", "Einmalige Kosten 57,50 EUR", "Zu Lasten 99999-123456 16.09.2022 2.457,50 EUR", "Verrechnungskonto Valuta Endbetrag gesamt",
    )

    @Test
    fun firstSparkasseBuyWithOneOffCosts() {
        val a = lies(*sparkasseReceiptFixture("1000001"))!!
        assertEquals(Broker.ERSTE, a.broker)
        assertEquals(2400.0, a.brutto!!, 1e-9)
        assertEquals(57.5, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2022, 9, 14), a.datum)
    }

    @Test
    fun firstSparkasseTwoOrdersInOneTextNotParsed() {
        assertNull(lies(*sparkasseReceiptFixture("1000001"), *sparkasseReceiptFixture("1000002")))
    }

    // ------------------------------------------------------------------ DADAT Bank

    @Test
    fun dadatSettlementStatementBuy() {
        val a = lies(
            "Abrechnungsauskunft", "DADAT-Bank", "Wir haben für Sie am 17.2.2021 unten angeführtes Geschäft abgerechnet:", "Geschäftsart: Kauf",
            "Zugang: 2 Stk", "Titel: US0000000104 BEISPIEL INC.", "Shares Class A DL -,01", "Kurs: 450 EUR", "Handelsplatz: Außerbörslich",
            "Kurswert: -900,-- EUR", "Zu Lasten AT00 0000 0000 0000 0000 -900,-- EUR", "Valuta 19.2.2021", "Schlusstag: 17.2.2021",
        )!!
        assertEquals(Broker.DADAT, a.broker)
        assertEquals(2.0, a.stueck, 1e-9)
        assertEquals(900.0, a.brutto!!, 1e-9)
        assertEquals(LocalDate.of(2021, 2, 17), a.datum)
    }

    @Test
    fun dadatBookingConfirmationWithTradingCharges() {
        val a = lies(
            "Buchungsbestätigung", "Buchungsdatum: 02.01.2024", "Betrag in EUR -1.004,50 Effekten", "Verwendungszweck:", "Kauf Depot 111222333/20240102-11112222",
            "ISIN NL0000000105 BEISPIEL KON.EO-,01 25,00000 STK", "Kurs 40,000000 Kurswert -1.000,00 EUR", "DADAT Handelsspesen -4,50 EUR", "Schelhammer Capital Bank AG",
        )!!
        assertEquals(1000.0, a.brutto!!, 1e-9)
        assertEquals(4.5, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2024, 1, 2), a.datum)
    }

    @Test
    fun dadatAccountStatementIsNotParsed() {
        assertNull(lies("DADAT-Bank KONTOAUSZUG", "03.09 Verkauf Depot 5500000000/20210101-11110000 04.09 1.535,94", "ISIN US0000000106 BEISPIEL INC 7,00000 STK", "Kurs 282,74 KURSWERT 1.979,18 USD"))
    }

    // ------------------------------------------------------------------ Commerzbank (letters with spaces)

    // Like the bank's receipts, the test also puts spaces between the letters
    private fun spacedOutLetters(s: String) = s.toList().joinToString(" ")

    private fun commerz(art: String, kurswert: String, posten: List<String>, buchung: String, zeile: String = "St. 10 EUR 100,00", w: String = "EUR") = arrayOf(
        "COMMERZBANK", spacedOutLetters("GESCHÄFTSABRECHNUNG VOM 20.04.2017"), spacedOutLetters(art), spacedOutLetters("Geschäftstag: 18.04.2017 Ausführungsplatz: XETRA"),
        spacedOutLetters("Wertpapier-Bezeichnung Wertpapierkennnummer"), spacedOutLetters("Beispiel AG QRS456"), spacedOutLetters("Namens-Aktien o.N."), spacedOutLetters("Nennwert Zum Kurs von"),
        spacedOutLetters(zeile), spacedOutLetters("Kurswert: $w $kurswert"), *posten.map { spacedOutLetters(it) }.toTypedArray(),
        spacedOutLetters("IBAN Valuta Zu Ihren ${if (art == "Wertpapierkauf") "Lasten" else "Gunsten"} vor Steuern"),
        "DE00 0000 0000 0000 0000 00 $w 20.04.2017 $w $buchung",
    )

    @Test
    fun commerzbankBuyWithFeesAndWknAsId() {
        val a = lies(*commerz("Wertpapierkauf", "1.000,00", listOf("Eigene Entgelte", "0,25000% Provision: EUR 2,50", "Sockelbetrag: EUR 5,00", "Summe Entgelte: EUR 7,50"), "1.007,50"))!!
        assertEquals(Broker.COMMERZBANK, a.broker)
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals("QRS456", a.isin)
        assertEquals(10.0, a.stueck, 1e-9)
        assertEquals(1000.0, a.brutto!!, 1e-9)
        assertEquals(7.5, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2017, 4, 18), a.datum)
    }

    @Test
    fun commerzbankSaleWithTotalsForFeesAndCosts() {
        val a = lies(
            *commerz(
                "Wertpapierverkauf", "1.000,00",
                listOf("Eigene Entgelte", "0,25000% Provision: EUR 2,50-", "Sockelbetrag: EUR 5,00-", "Summe Entgelte: EUR 7,50-", "Fremde Kosten", "Xetra-Entgelt: EUR 1,00-", "Umschreibeentgelt: EUR 0,50-", "Summe Kosten: EUR 1,50-"),
                "991,00",
            ),
        )!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(9.0, a.gebuehr, 1e-9)
    }

    @Test
    fun commerzbankEachWordOnOwnLine() {
        // Other versions of the text deliver each word on its own line
        val worte = "Wertpapierkauf Geschäftstag: 18.04.2017 Abwicklung: Festpreis Wertpapier-Bezeichnung Wertpapierkennnummer Beispiel AG QRS456 Namens-Aktien o.N. Nennwert Zum Kurs von St. 10 EUR 100,00 Netto Kurswert: EUR 1.000,00 Eigene Entgelte Provision: EUR 2,50 IBAN Valuta Zu Ihren Lasten vor Steuern DE0000000000 EUR 20.04.2017 EUR 1.002,50 COMMERZBANK"
        val a = BrokerPdfImport.parseText(worte.split(' ').joinToString("\n"))!!
        assertEquals(Broker.COMMERZBANK, a.broker)
        assertEquals("QRS456", a.isin)
        assertEquals(2.5, a.gebuehr, 1e-9)
    }

    @Test
    fun commerzbankFrontLoadInFundMarketValue() {
        val a = lies(*commerz("Wertpapierkauf", "102,00", listOf("In dem Kurswert sind 2,00000 % Ausgabeaufschlag der Bank enthalten."), "102,00", "St. 1,02 EUR 100,00"))!!
        assertEquals(100.0, a.brutto!!, 0.011)
        assertEquals(2.0, a.gebuehr, 0.011)
    }

    @Test
    fun commerzbankTotalMustAddUp() {
        assertNull(lies(*commerz("Wertpapierkauf", "1.000,00", listOf("Summe Entgelte: EUR 7,50"), "1.020,00")))
    }

    @Test
    fun commerzbankForeignCurrencyStaysInDollars() {
        val a = lies(
            *commerz("Wertpapierkauf", "1.000,00", listOf("Eigene Entgelte", "Summe Entgelte: USD 5,00", "Fremde Spesen: USD 1,00"), "1.006,00", "St. 10 USD 100,00", "USD"),
        )!!
        assertEquals("USD", a.waehrung)
        assertEquals(6.0, a.gebuehrFremd["USD"]!!, 1e-9)
    }

    // ------------------------------------------------------------------ Degiro

    private val degiroKopf = arrayOf("DEGIRO B.V.", "Transaktionsübersicht von 26-04-2019 bis 01-05-2019", "Datum Uhrzeit Produkt ISIN Börse Anzahl Kurs Wert in Lokalwährung Wert Gebühr Gesamt")

    @Test
    fun degiroBuyAndSaleWithExchangeRate() {
        val r = allOf(
            *degiroKopf,
            "29-04-2019 16:11 BEISPIEL INC. - C US0000000201 NDQ -3 USD 100,00 USD 300,00 EUR 270,00 1,1111 EUR -0,60 EUR 269,40",
            "26-04-2019 20:23 BEISPIEL INC. - C US0000000201 NDQ 2 USD 50,00 USD -100,00 EUR -90,00 1,1111 EUR -0,50 EUR -90,50",
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf(Richtung.VERKAUF, Richtung.KAUF), r.abrechnungen.map { it.richtung })
        assertEquals(270.0, r.abrechnungen[0].brutto!!, 1e-9)
        assertEquals(0.6, r.abrechnungen[0].gebuehr, 1e-9)
        assertEquals(LocalDate.of(2019, 4, 29), r.abrechnungen[0].datum)
        assertEquals(Broker.DEGIRO, r.abrechnungen[1].broker)
    }

    @Test
    fun degiroSingleRowWithCurrencyAfterAmount() {
        val a = lies(*degiroKopf, "21-12-2020 10:33 BEISPIEL AG DE0000000202 XET XETA -8 55,00 EUR 440,00 EUR 440,00 EUR -1,50 EUR 438,50 EUR")!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(8.0, a.stueck, 1e-9)
        assertEquals(1.5, a.gebuehr, 1e-9)
    }

    @Test
    fun degiroRowsSpreadOverSeveralTextLines() {
        // Each field on its own line (different text extraction)
        val zeile = "21-12-2020 10:33 BEISPIEL AG DE0000000202 XET XETA -8 55,00 EUR 440,00 EUR 440,00 EUR -1,50 EUR 438,50 EUR"
        val a = BrokerPdfImport.parseText((degiroKopf.toList() + zeile.split(' ')).joinToString("\n"))!!
        assertEquals(438.5, a.brutto!! - a.gebuehr, 1e-9)
    }

    @Test
    fun degiroSwissAndEnglishNumbers() {
        val a = lies(*degiroKopf, "29-11-2021 16:45 BEISPIEL ETF LU0000000203 EPA XPAR 10 100.00 EUR -1'000.00 EUR -1'040.04 CHF 0.9615 -1.50 CHF -1'041.54 CHF")!!
        assertEquals("CHF", a.waehrung)
        assertEquals(1040.04, a.brutto!!, 1e-9)
        assertEquals(1.5, a.gebuehrFremd["CHF"]!!, 1e-9)
    }

    @Test
    fun degiroRowWithoutFeeColumnAndNewColumnsWithoutCurrency() {
        val a = lies(*degiroKopf, "04-10-2021 09:04 BEISPIEL ETF IE0000000204 XET XETA 4 50,00 EUR -200,00 EUR -200,00 EUR -200,00 EUR")!!
        assertEquals(200.0, a.brutto!!, 1e-9)
        assertEquals(0.0, a.gebuehr, 1e-9)
        val b = lies(*degiroKopf, "02-02-2026 10:32 BEISPIEL ETC JE0000000205 EAM XAMS 20 40,0000 EUR -800,00 EUR -800,00 0,00 -2,00 -802,00")!!
        assertEquals(2.0, b.gebuehr, 1e-9)
    }

    @Test
    fun degiroRowsThatDoNotAddUpAreNotParsed() {
        // Sum does not match, and an option (quantity times price does not give the value, contract size 100)
        val r = allOf(
            *degiroKopf,
            "29-04-2019 16:11 BEISPIEL INC. - C US0000000201 NDQ -3 USD 100,00 USD 300,00 EUR 270,00 1,1111 EUR -0,60 EUR 250,00",
            "29-04-2019 09:16 ODX9 P10000.00 01JAN30 DE000C00XXX1 ERX 1 EUR 40,00 EUR -4.000,00 EUR -4.000,00 EUR -0,90 EUR -4.000,90",
        )
        assertEquals(0, r.abrechnungen.size)
        assertEquals(2, r.nichtErkannt)
    }

    @Test
    fun degiroAccountStatementIsNotParsedAsTrade() {
        val r = allOf("DEGIRO B.V.", "Kontoauszug von 28-07-2017 bis 28-08-2017", "03-08-2017 15:32 BEISPIEL INC US0000000206 Währungswechsel USD 177,50 USD 0,00", "03-08-2017 15:32 BEISPIEL INC US0000000206 Einbuchung USD 177,50 USD 0,00")
        assertEquals(0, r.abrechnungen.size)
        assertEquals(0, r.nichtErkannt)
    }

    // ------------------------------------------------------------------ Peaks

    @Test
    fun peaksBuyAndSeveralSalesAgainstCosts() {
        val r = allOf(
            "Peaks 7. September 2020 Dein Wechselgeld 2,72 Datum Zeit Typ Fonds ISIN Nummer Börse % Anzahl Kurs (€) Betrag (€)",
            "09-09-2020 12:50 Kauf Beispiel World ETF IE0000000301 Euronext Amsterdam 20.00 0,02000000 50,00 1,00",
            "1. September 2020 Kosten für Peaks -1,00 Datum Zeit Typ Fonds ISIN Nummer Börse % Anzahl Kurs (€) Betrag (€)",
            "01-09-2020 12:36 Verkauf Beispiel Welt ETF LU0000000302 Euronext Amsterdam 49.59 0,01000000 100,00 -1,00",
            "01-09-2020 12:49 Verkauf Beispiel Welt ETF LU0000000303 Euronext Amsterdam 20.00 0,50000000 2,00 -1,00",
            "3. August 2020 Auszahlung Dividenden 0,27 Datum Zeit Typ Fonds ISIN Nummer Börse % Anzahl Kurs (€) Betrag (€)",
            "10-08-2020 12:04 Kauf Beispiel Welt ETF LU0000000302 Euronext Amsterdam 100.00 0,00500000 100,00 0,50",
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf(Richtung.KAUF, Richtung.VERKAUF, Richtung.VERKAUF, Richtung.KAUF), r.abrechnungen.map { it.richtung })
        // Fee only for the sells under "Kosten" (costs), both lines of the group
        assertEquals(listOf(0.0, 1.0, 1.0, 0.0), r.abrechnungen.map { it.gebuehr })
        assertEquals(1.0, r.abrechnungen[0].brutto!!, 1e-9)
        assertEquals(Broker.PEAKS, r.abrechnungen[0].broker)
    }

    @Test
    fun peaksAmountMustMatchQuantityTimesPrice() {
        val r = allOf(
            "Peaks Deine Transaktionen in dieser Periode ISIN Nummer",
            "09-09-2020 12:50 Kauf Beispiel World ETF IE0000000301 Euronext Amsterdam 20.00 0,02000000 50,00 5,00",
            "09-09-2020 12:55 Unbekannt Beispiel World ETF IE0000000301 Euronext Amsterdam 20.00 0,02000000 50,00 1,00",
        )
        assertEquals(0, r.abrechnungen.size)
        assertEquals(2, r.nichtErkannt)
    }

    @Test
    fun peaksWordAloneIsNotEnoughForDetection() {
        assertNull(BrokerPdfImport.detectBroker("Zusammenfassung der Peaks im Kursverlauf, Kauf 10 Stueck"))
    }

    // ------------------------------------------------------------------ Vanguard

    private fun vanguard(art: String, posten: List<String>, schluss: List<String>) = arrayOf(
        "Vanguard Group Europe GmbH", "Wertpapierabrechnung: $art", "Am 03.02.2023 haben wir für Sie folgende Transaktion ausgeführt:",
        "Wertpapierbezeichnung Beispiel Vanguard Welt UCITS ETF", "(EUR) Distributing", "ISIN IE0000000401", "Nominal / Stück 12,500000", "Währung EUR",
        "Kurs (Stückpreis) EUR 24,0000", "Ausführungstag / -zeit 03.02.2023 um 11:11:17 Uhr", "Kurswert EUR 300,00", *posten.toTypedArray(), *schluss.toTypedArray(),
        "Abrechnungskonto DE00000000000000000000",
    )

    @Test
    fun vanguardBuy() {
        val a = lies(*vanguard("Kauf", emptyList(), listOf("Abbuchungsbetrag EUR 300,00")))!!
        assertEquals(Broker.VANGUARD, a.broker)
        assertEquals(12.5, a.stueck, 1e-9)
        assertEquals(300.0, a.brutto!!, 1e-9)
        assertEquals(LocalDate.of(2023, 2, 3), a.datum)
    }

    @Test
    fun vanguardSaleWithTaxes() {
        val a = lies(*vanguard("Verkauf", listOf("Kapitalertragsteuer EUR 1,50", "Solidaritätszuschlag EUR 0,08"), listOf("EUR 298,42")))!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(1.58, a.steuer, 1e-9)
    }

    @Test
    fun vanguardAmountMustAddUp() {
        assertNull(lies(*vanguard("Kauf", emptyList(), listOf("Abbuchungsbetrag EUR 301,00"))))
    }

    // ------------------------------------------------------------------ apoBank, Targobank, Tradegate

    @Test
    fun apobankBuyAndSaleInDollars() {
        val kauf = lies(
            "apoBank", "Wertpapierabrechnung", "Transaktion: Kauf", "Schlusstag: 06.10.2022", "Wertpapierbezeichnung: Beispiel ETF Registered Shares o.N.", "ISIN: IE0000000501",
            "Nominal / Stück: 100", "Ausführungspreis: EUR 8,00", "Kurswert: EUR -800,00", "Ausmachender Betrag: EUR -800,00", "Belastung - EUR Konto 1234567 EUR -800,00",
        )!!
        assertEquals(Broker.APOBANK, kauf.broker)
        assertEquals(800.0, kauf.brutto!!, 1e-9)
        val verkauf = lies(
            "apoBank", "Wertpapierabrechnung", "Transaktion: Verkauf", "Schlusstag: 23.12.2025", "Wertpapierbezeichnung: Beispiel Corp. Class A", "ISIN: US0000000502",
            "Nominal / Stück: 2", "Ausführungspreis: USD 50,00", "Kurswert: USD 100,00", "Ausmachender Betrag: USD 100,00", "Devisenkurs: EUR/USD 1,25000",
            "Gutschrift - EUR Konto 1234567 EUR 80,00",
        )!!
        assertEquals(80.0, verkauf.brutto!!, 1e-9)
        assertEquals(Richtung.VERKAUF, verkauf.richtung)
    }

    @Test
    fun targobankBuyWithCommission() {
        val a = lies(
            "TARGOBANK AG", "Effektenabrechnung 04.01.2020", "Transaktionstyp Kauf", "Stück 100,000", "Wertpapier Beispiel Aktie AG", "WKN / ISIN QRS456 / DE0000000601",
            "Schlusstag / Handelszeit 02.01.2020 / 13:01:00", "Kurs 12,00 EUR", "Kurswert 1.200,00 EUR", "Provision 9,00 EUR",
            "Belastung Ihres Kontos mit Wertstellung zum 04. Januar 2020", "Konto-Nr. 0000000000 1.209,00 EUR",
        )!!
        assertEquals(Broker.TARGOBANK, a.broker)
        assertEquals(1200.0, a.brutto!!, 1e-9)
        assertEquals(9.0, a.gebuehr, 1e-9)
    }

    @Test
    fun tradegateSaleWithTaxes() {
        val a = lies(
            "Tradegate AGWertpapierhandelsbank", "Wertpapierabrechnung", "Orderart Verkauf Börsenplatz Tradegate Exchange", "ISIN IE0000000701", "Wertpapier Beispiel ETP Registered Shares 1C",
            "Verwahrart Wertpapierrechnung", "Stück ausgeführt 3", "Ausführungskurs 100,0000 EUR", "Handelstag/-zeit 05.06.2024 09:22:27", "Kurswert 300,00 EUR",
            "Orderprovision 0,00 EUR", "Fremde Gebühren und Spesen 0,00 EUR", "Abgeführte Kapitalertragsteuer -1,00 EUR", "Abgeführter Solidaritätszuschlag -0,05 EUR", "Ausmachender Betrag 298,95 EUR",
        )!!
        assertEquals(Broker.TRADEGATE, a.broker)
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(1.05, a.steuer, 1e-9)
    }

    @Test
    fun tradegateAsExchangeInOtherReceiptsIsNoTradegateReceipt() {
        assertNull(BrokerPdfImport.detectBroker("Ausführungsplatz gemäß Ausführungsgrundsätzen (Best Execution): Börse Tradegate"))
    }

    // ------------------------------------------------------------------ Volksbanken, S Broker and 1822direkt in the DKB layout

    private fun dkbLayout(kopf: String, posten: List<String>, endbetrag: String, kurswert: String = "45,00-") = arrayOf(
        kopf, "Wertpapier Abrechnung Kauf", "Nominale Wertpapierbezeichnung ISIN (WKN)", "Stück 0,5 BEISPIEL CO. SHARES US0000000107 (850000)",
        "Handels-/Ausführungsplatz Außerbörslich", "Schlusstag/-Zeit 05.09.2022 12:07:49", "Ausführungskurs 90,00 EUR", "Kurswert $kurswert EUR",
        *posten.toTypedArray(), "Ausmachender Betrag $endbetrag EUR",
    )

    @Test
    fun sbrokerCommissionWithPercentCountsOnlyAmount() {
        val a = lies(*dkbLayout("S Broker AG & Co. KG Postfach 90 01 50 39133 Magdeburg", listOf("Provision 2,0000 % vom Kurswert 0,90- EUR"), "45,90-"))!!
        assertEquals(Broker.SBROKER, a.broker)
        assertEquals(0.9, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2022, 9, 5), a.datum)
    }

    @Test
    fun direkt1822WithSeveralItemsInDkbLayout() {
        val a = lies(*dkbLayout("1822direkt Postfach 60255 Frankfurt am Main", listOf("Eigene Spesen 1,95- EUR", "Abwicklungskosten Börse 0,05- EUR", "Transaktionsentgelt Börse 1,60- EUR", "Maklercourtage 0,70- EUR"), "49,30-"))!!
        assertEquals(Broker.DIREKT1822, a.broker)
        assertEquals(4.3, a.gebuehr, 1e-9)
    }

    @Test
    fun volksbankWithNamesAndStrictCheck() {
        val a = lies(*dkbLayout("Beispiel Volksbank eG", listOf("Provision 0,50- EUR", "Fremde Spesen 0,25- EUR"), "45,75-"))!!
        assertEquals(Broker.VOLKSBANK, a.broker)
        assertEquals(0.75, a.gebuehr, 1e-9)
        // An item the text does not state is not filled in from the final amount
        assertNull(lies(*dkbLayout("Beispiel Volksbank eG", listOf("Provision 0,50- EUR"), "45,75-")))
    }

    @Test
    fun volksbankBonusReducesMarketValue() {
        val a = lies(*dkbLayout("Beispiel Raiffeisenbank eG", listOf("Kundenbonifikation 4,0 % vom Kurswert 1,80 EUR"), "43,20-"))!!
        assertEquals(43.2, a.brutto!!, 1e-9)
    }

    @Test
    fun layoutWithoutNameBelongsToVolksbankGroup() {
        val a = lies(*dkbLayout("Beispielstrasse 1 12345 Beispielstadt", listOf("Provision 0,50- EUR"), "45,50-"))!!
        assertEquals(Broker.VOLKSBANK, a.broker)
    }
}
