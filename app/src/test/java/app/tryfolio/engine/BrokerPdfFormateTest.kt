package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// 0.84: Regressionstests fuer die festen Layouts der PDF-Abrechnungen. Alle Texte sind selbst geschrieben und kurz,
// sie bilden nur die Form der Abrechnungen nach (Zeilen wie die Textextraktion sie liefert).
class BrokerPdfFormateTest {

    private fun lies(vararg zeilen: String) = BrokerPdfImport.parseText(zeilen.joinToString("\n"))

    // ------------------------------------------------------------------ Trade Republic

    private val trKopf = arrayOf("TRADE REPUBLIC BANK GMBH", "WERTPAPIERABRECHNUNG", "ÜBERSICHT")

    @Test
    fun tradeRepublicKaufMitFremdkostenzuschlag() {
        val a = lies(
            *trKopf, "Market-Order Kauf am 12.03.2024, um 10:15 Uhr an der Lang & Schwarz Exchange.",
            "POSITION ANZAHL KURS BETRAG", "Beispiel AG 12 Stk. 50,25 EUR 603,00 EUR", "Registered Shares o.N.", "ISIN: DE0001234567",
            "GESAMT 603,00 EUR", "ABRECHNUNG", "POSITION BETRAG", "Fremdkostenzuschlag -1,00 EUR", "GESAMT -604,00 EUR", "BUCHUNG",
        )!!
        assertEquals(Broker.TRADE_REPUBLIC, a.broker)
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals("DE0001234567", a.isin)
        assertEquals(12.0, a.stueck, 1e-9)
        assertEquals(603.0, a.brutto!!, 1e-9)
        assertEquals(1.0, a.gebuehr, 1e-9)
        assertEquals(0.0, a.steuer, 1e-9)
        assertEquals(LocalDate.of(2024, 3, 12), a.datum)
    }

    @Test
    fun tradeRepublicVerkaufMitSteuernWirdAlsSteuerGelesen() {
        val a = lies(
            *trKopf, "Limit-Order Verkauf am 02.04.2024, um 09:00 Uhr an der Lang & Schwarz Exchange.",
            "POSITION ANZAHL KURS BETRAG", "Beispiel AG 10 Stk. 100,00 EUR 1.000,00 EUR", "ISIN: DE0001234567",
            "GESAMT 1.000,00 EUR", "ABRECHNUNG", "POSITION BETRAG", "Fremdkostenzuschlag -1,00 EUR",
            "Kapitalertragsteuer -12,50 EUR", "Solidaritätszuschlag -0,69 EUR", "GESAMT 985,81 EUR", "BUCHUNG",
        )!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(1.0, a.gebuehr, 1e-9)
        assertEquals(13.19, a.steuer, 1e-9)
        val z = BrokerPdfImport.zuZeile(a)
        assertEquals(1000.0, z.betrag, 1e-9)
        assertEquals(-13.19, z.steuer, 1e-9)
        assertEquals(-1.0, z.gebuehr, 1e-9)
    }

    @Test
    fun tradeRepublicSparplanMitPunktAlsKomma() {
        // Englische Zahlenschreibweise (1,234.56) bei englischen oder neueren Belegen
        val a = lies(
            "TRADE REPUBLIC BANK GMBH", "SECURITIES SETTLEMENT SAVINGS PLAN", "OVERVIEW",
            "Savings plan execution on 02.06.2024 on the Lang & Schwarz Exchange.",
            "POSITION QUANTITY AVERAGE RATE AMOUNT", "Beispiel ETF 0.5 Pcs. 100.00 EUR 50.00 EUR", "ISIN: IE0000000001",
            "TOTAL 50.00 EUR", "BOOKING",
        )!!
        assertEquals(0.5, a.stueck, 1e-9)
        assertEquals(50.0, a.brutto!!, 1e-9)
        assertEquals(Richtung.KAUF, a.richtung)
    }

    @Test
    fun tradeRepublicAnleiheOhneStueckzinsenAlsGebuehr() {
        val a = lies(
            *trKopf, "Limit-Order Kauf am 11.08.2025, um 12:06 Uhr (Europe/Berlin) an der Lang und Schwarz Exchange.",
            "POSITION NOMINALE PREIS BETRAG", "Anleihe 2030 1.000,00 EUR 98,00 % 980,00 EUR", "ISIN: XS0000000001",
            "GESAMT 980,00 EUR", "ABRECHNUNG", "POSITION BETRAG", "Fremdkostenzuschlag -1,00 EUR", "Stückzinsen -5,00 EUR",
            "GESAMT -986,00 EUR", "BUCHUNG",
        )!!
        assertEquals(1000.0, a.stueck, 1e-9)
        assertEquals(0.98, a.kurs, 1e-9)
        assertEquals(1.0, a.gebuehr, 1e-9)
    }

    @Test
    fun tradeRepublicLeerePositionenOderZweiPapiereLiefernNichts() {
        // Zwei Positionsblocke in einer Datei: nicht eindeutig
        val zwei = arrayOf(
            *trKopf, "Market-Order Kauf am 12.03.2024, um 10:15 Uhr.", "POSITION ANZAHL KURS BETRAG",
            "A AG 1 Stk. 10,00 EUR 10,00 EUR", "ISIN: DE0001234567", "GESAMT 10,00 EUR",
            *trKopf, "Market-Order Kauf am 12.03.2024, um 10:16 Uhr.", "POSITION ANZAHL KURS BETRAG",
            "B AG 1 Stk. 20,00 EUR 20,00 EUR", "ISIN: DE0007654321", "GESAMT 20,00 EUR",
        )
        assertNull(lies(*zwei))
    }

    @Test
    fun tradeRepublicDividendeUndKorrekturBelegSindKeinGeschaeft() {
        assertNull(
            lies(
                "TRADE REPUBLIC BANK GMBH", "DIVIDENDE", "POSITION ANZAHL ERTRAG BETRAG", "Beispiel AG 12 Stk. 0,50 EUR 6,00 EUR",
                "ISIN: DE0001234567", "GESAMT 6,00 EUR",
            ),
        )
        assertNull(
            lies(
                *trKopf, "Korrektur des Belegs 8ac7-2fd8 vom 17.01.2025", "Limit-Order Verkauf am 17.01.2025, um 16:05 Uhr.",
                "POSITION ANZAHL PREIS", "Beispiel ETF 200 Stk. 26 EUR", "ISIN: FR0010755611", "STEUERKORREKTUREN",
            ),
        )
    }

    // ------------------------------------------------------------------ Scalable Capital

    @Test
    fun scalableKaufMitTransaktionssteuerUndOrdergebuehr() {
        val a = lies(
            "Scalable Capital GmbH", "Wertpapierabrechnung", "für Kundenauftrag", "Ausführung 05.02.2025 10:00:00 Geschäft 123",
            "Typ Wertpapier Anzahl Kurs Betrag", "Kauf Beispiel World ETF 10,00 Stk. 20,50 EUR 205,00 EUR", "IE00B4L5Y983",
            "Finanztransaktionssteuer +0,82 EUR", "Ordergebühren +0,99 EUR", "Total 206,81 EUR",
            "Der Betrag wird mit dem Verrechnungskonto DE00 (Valuta: 07.02.2025) verrechnet.",
        )!!
        assertEquals(Broker.SCALABLE, a.broker)
        assertEquals(10.0, a.stueck, 1e-9)
        assertEquals(0.99, a.gebuehr, 1e-9)
        assertEquals(0.82, a.steuer, 1e-9)
        assertEquals(LocalDate.of(2025, 2, 5), a.datum)
    }

    @Test
    fun scalableGebuehrStehtVorDemEtikett() {
        val a = lies(
            "Scalable Capital Bank GmbH", "Wertpapierabrechnung", "Ausführung 05.09.2025 09:08:10 Geschäft 1",
            "Typ Wertpapier Anzahl Kurs Betrag", "Kauf Kleine Aktie 23,00 Stk. 0,0485 EUR 1,12 EUR", "CA25039N4084",
            "+0,99", "Ordergebühren", "EUR", "Belastung 2,11 EUR", "Der Betrag wird mit dem Verrechnungskonto X verrechnet.",
        )!!
        assertEquals(0.99, a.gebuehr, 1e-9)
    }

    @Test
    fun scalableLaufzeitendeIstKeinVerkauf() {
        assertNull(
            lies(
                "Scalable Capital GmbH", "Laufzeitende", "Berechtigtes Wertpapier Beispiel Anleihe", "ISIN IE000GUOATN7",
                "Berechtigte Anzahl 53,928", "Buchung Wertstellung Typ Betrag / Stk.", "07.01.2026 08.01.2026 Gutschrift 5,42 EUR 53,928 292,17 EUR",
            ),
        )
    }

    // ------------------------------------------------------------------ ING

    @Test
    fun ingVerkaufMitSteuernUndEndbetrag() {
        val a = lies(
            "ING-DiBa AG", "Wertpapierabrechnung Verkauf", "ISIN (WKN) DE0001234567 (123456)", "Wertpapierbezeichnung Beispiel AG Inhaber-Aktien o.N.",
            "Nominale Stück 20,00", "Kurs EUR 50,00", "Ausführungstag / -zeit 12.03.2024 um 11:43:33 Uhr", "Kurswert EUR 1.000,00",
            "Kapitalertragsteuer 25,00 % EUR 20,00", "Solidaritätszuschlag 5,50 % EUR 1,10", "Provision EUR 10,00",
            "Endbetrag zu Ihren Gunsten EUR 968,90", "Abrechnungs-IBAN DE00",
        )!!
        assertEquals(Broker.ING, a.broker)
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(10.0, a.gebuehr, 1e-9)
        assertEquals(21.10, a.steuer, 1e-9)
        assertEquals(LocalDate.of(2024, 3, 12), a.datum)
    }

    @Test
    fun ingSparplanRabattMindertDenKurswert() {
        val a = lies(
            "ING-DiBa AG", "Wertpapierabrechnung Kauf aus Sparplan", "ISIN (WKN) GB0002771383 (987665)", "Wertpapierbezeichnung Beispiel Fonds",
            "Nominale Stück 10,00", "Kurs EUR 10,00", "Ausführungstag 15.12.2015", "Kurswert EUR 100,00", "Rabatt EUR - 5,00",
            "Zwischensumme EUR 95,00", "Endbetrag zu Ihren Lasten EUR 95,00", "Abrechnungs-IBAN DE00",
        )!!
        assertEquals(95.0, a.brutto!!, 1e-9)
        assertEquals(9.5, a.kurs, 1e-9)
        assertEquals(0.0, a.gebuehr, 1e-9)
    }

    @Test
    fun ingStornoUndRueckzahlungSindKeinGeschaeft() {
        assertNull(lies("ING-DiBa AG", "Storno zur Wertpapierabrechnung vom 05.01.2021", "Wertpapierabrechnung Verkauf", "ISIN (WKN) DE0001234567 (123456)"))
        assertNull(lies("ING-DiBa AG", "Wertpapierabrechnung Rückzahlung", "ISIN (WKN) DE0001234567 (123456)", "Nominale Stück 10,00", "Kurs EUR 100,00"))
    }

    // ------------------------------------------------------------------ DKB

    @Test
    fun dkbVerkaufMitProvision() {
        val a = lies(
            "Deutsche Kreditbank AG", "Wertpapier Abrechnung Verkauf", "Auftrag vom 10.03.2024 10:00:00 Uhr",
            "Nominale Wertpapierbezeichnung ISIN (WKN)", "Stück 20 BEISPIEL AG DE0001234567 (123456)",
            "Schlusstag/-Zeit 12.03.2024 09:04:03", "Ausführungskurs 50,00 EUR Auftraggeber Max", "Kurswert 1.000,00 EUR",
            "Provision 10,00- EUR", "Ausmachender Betrag 990,00 EUR", "Den Gegenwert buchen wir mit Valuta 14.03.2024",
        )!!
        assertEquals(Broker.DKB, a.broker)
        assertEquals(20.0, a.stueck, 1e-9)
        assertEquals(10.0, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2024, 3, 12), a.datum)
    }

    @Test
    fun dkbFondsKaufUndStornoBeleg() {
        val a = lies(
            "Deutsche Kreditbank AG", "Wertpapier Abrechnung Ausgabe Investmentfonds", "Nominale Wertpapierbezeichnung ISIN (WKN)",
            "Stück 29,2893 BEISPIEL FONDS LU0000000001 (ABC123)", "Schlusstag 06.03.2017 Auftraggeber Max", "Ausführungskurs 47,799 EUR",
            "Kurswert 1.400,00- EUR", "Provision 10,00- EUR", "Ausmachender Betrag 1.410,00- EUR",
        )!!
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals(1400.0, a.brutto!!, 1e-9)
        assertNull(lies("Deutsche Kreditbank AG", "Storno zur Wertpapier Abrechnung vom 05.01.2021", "Wertpapier Abrechnung Verkauf"))
    }

    // ------------------------------------------------------------------ Comdirect

    @Test
    fun comdirectTeilausfuehrungenWerdenSummiert() {
        val a = lies(
            "comdirect bank AG", "GESCHÄFTSABRECHNUNG VOM 15.03.2024", "Wertpapierkauf", "Geschäftstag : 14.03.2024 Ausführungsplatz : XETRA",
            "Wertpapier-Bezeichnung WPKNR/ISIN", "Beispiel AG A12345", "Inhaber-Aktien o.N. DE0001234567",
            "Handelszeit Nennwert Zum Kurs von Kurswert", "11:03 St. 60 EUR 10,00 EUR 600,00", "11:03 St. 40 EUR 10,10 EUR 404,00",
            "Summe St. 100 EUR 10,04 EUR 1.004,00", "Eigene Entgelte", "Gesamtprovision : EUR 9,90", "Summe Entgelte : EUR 9,90",
            "IBAN Valuta Zu Ihren Lasten vor Steuern", "DE00 EUR 18.03.2024 EUR 1.013,90", "Verwahrungs-Art: GIROSAMMELDEPOT",
        )!!
        assertEquals(Broker.COMDIRECT, a.broker)
        assertEquals(100.0, a.stueck, 1e-9)
        assertEquals(1004.0, a.brutto!!, 1e-9)
        assertEquals(9.9, a.gebuehr, 1e-9)
    }

    @Test
    fun comdirectUmtauschIstKeinKauf() {
        assertNull(
            lies(
                "comdirect bank AG", "ABRECHNUNG VOM 07.06.2005", "Wertpapierumtausch", "Geschäftstag : 06.06.2005",
                "Wertpapier-Bezeichnung WPKNR/ISIN", "Beispiel AG A0ET5J", "Registered Shares US00845V3087", "St. 0,10 EUR 8,79845",
            ),
        )
    }

    // ------------------------------------------------------------------ Consorsbank

    @Test
    fun consorsbankKaufMitProvision() {
        val a = lies(
            "Consorsbank", "WERTPAPIERABRECHNUNG", "KAUF AM 10.04.2024 UM 10:00:00 TRADEGATE NR. 1.001",
            "Wertpapier WKN ISIN", "BEISPIEL AG A12345 DE0001234567", "Einheit Umsatz", "ST 10,00000",
            "Kurs 20,500000 EUR P.ST. NETTO", "Kurswert EUR 205,00", "Provision EUR 4,95", "Wert 12.04.2024 EUR 209,95",
        )!!
        assertEquals(Broker.CONSORS, a.broker)
        assertEquals(10.0, a.stueck, 1e-9)
        assertEquals(4.95, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2024, 4, 10), a.datum)
    }

    @Test
    fun consorsbankAnleiheInProzent() {
        val a = lies(
            "Consorsbank", "ORDERABRECHNUNG", "KAUF AM 07.07.2023 UM 13:38:16 TRADEGATE EXCHANGE NR. 2.001",
            "Bezeichnung WKN ISIN", "0,375 % BEISPIEL ANLEIHE A2YN0C XS0000000002", "Einheit Umsatz Fälligkeit",
            "EUR 7.000,00000 Letzte Fälligkeit 20.07.2026", "Preis pro Anteil 88,789000 %", "Kurswert 6.215,23 EUR",
            "Grundgebühr 3,95 EUR", "zulasten Konto-Nr. 123 6.219,18 EUR",
        )!!
        assertEquals(7000.0, a.stueck, 1e-9)
        assertEquals(6215.23, a.brutto!!, 1e-9)
        assertEquals(3.95, a.gebuehr, 1e-9)
    }

    // ------------------------------------------------------------------ Flatex

    @Test
    fun flatexKaufMitSpesen() {
        val a = lies(
            "flatex Bank AG", "Wertpapierabrechnung Kauf Fonds/Zertifikate", "Nr.1234/1 Kauf BEISPIEL AG (DE0001234567/A12345)",
            "Ausgeführt : 10,00 St. Kurswert : 205,00 EUR", "Kurs : 20,500000 EUR Provision : 5,90 EUR",
            "Devisenkurs : 1,000000 Eigene Spesen : 0,00 EUR", "*Fremde Spesen : 0,50 EUR", "Schlusstag : 10.04.2024, 10:00 Uhr",
            "Endbetrag : -211,40 EUR", "* Enthalten sind folgende Gebühren Courtage : 0,00 EUR",
        )!!
        assertEquals(Broker.FLATEX, a.broker)
        assertEquals(10.0, a.stueck, 1e-9)
        assertEquals(6.4, a.gebuehr, 1e-9)
    }

    @Test
    fun flatexSammelabrechnungMitZweiPapierenWirdNichtGelesen() {
        assertNull(
            lies(
                "flatex Bank AG", "Sammelabrechnung (Wertpapierkauf/-verkauf)",
                "Nr.1/1 Kauf A AG (DE0001234567/A1)", "Ausgeführt : 1,00 St. Kurswert : 10,00 EUR", "Schlusstag : 10.04.2024",
                "Nr.2/1 Kauf B AG (DE0007654321/B1)", "Ausgeführt : 1,00 St. Kurswert : 20,00 EUR", "Schlusstag : 10.04.2024",
            ),
        )
    }

    // ------------------------------------------------------------------ DAB, onvista, Smartbroker, sBroker

    private val gattungKauf = arrayOf(
        "Wertpapierabrechnung Kauf Kommissionsgeschäft", "Wir haben für Sie gekauft", "Gattungsbezeichnung ISIN",
        "Beispiel Fonds Inhaber-Anteile LU0000000001", "Nominal Kurs", "STK 2,0000 EUR 30,0000",
        "Handelstag 04.05.2024 Kurswert EUR 60,00-", "Handelszeit 09:15* Provision EUR 4,95-",
        "Wert Konto-Nr. Betrag zu Ihren Lasten", "06.05.2024 123456 EUR 60,00",
    )

    @Test
    fun dabGebuehrImKurswertEnthalten() {
        val a = lies("DAB Bank", *gattungKauf)!!
        assertEquals(Broker.DAB, a.broker)
        // Betrag zu Lasten gleich Kurswert: die Gebuehr steckt schon darin
        assertEquals(55.05, a.brutto!!, 1e-9)
        assertEquals(4.95, a.gebuehr, 1e-9)
    }

    @Test
    fun onvistaUndSbrokerTragenIhrenNamen() {
        assertEquals(Broker.ONVISTA, lies("onvista bank", *gattungKauf)!!.broker)
        assertEquals(Broker.SBROKER, lies("S Broker AG & Co. KG", *gattungKauf)!!.broker)
        assertEquals(Broker.SMARTBROKER, lies("Smartbroker", *gattungKauf)!!.broker)
        // ohne Markennamen, aber im Layout der DAB-Gruppe
        assertEquals(Broker.DAB, lies("BELEGDRUCK=J", *gattungKauf)!!.broker)
    }

    @Test
    fun gattungVerkaufInFremdwaehrungBleibtInDerWaehrung() {
        val a = lies(
            "DAB Bank", "Wertpapierabrechnung Verkauf", "Wir haben für Sie verkauft", "Gattungsbezeichnung ISIN",
            "Beispiel Inc. Registered Shares US0000000003", "Nominal Kurs", "STK 100,000 USD 52,0800",
            "Handelstag 24.08.2015 Kurswert USD 5.208,00", "Handelszeit 16:38* Provision USD 18,78-",
        )!!
        assertEquals("USD", a.waehrung)
        assertEquals(5208.0, a.brutto!!, 1e-9)
        assertEquals(18.78, a.gebuehrFremd["USD"]!!, 1e-9)
    }

    @Test
    fun zweiBelegeInEinerDateiWerdenNichtGelesen() {
        assertNull(lies("DAB Bank", *gattungKauf, *gattungKauf))
    }

    // ------------------------------------------------------------------ Baader Bank

    @Test
    fun baaderBankKauf() {
        val a = lies(
            "Baader Bank AG", "Wertpapierabrechnung: Kauf", "Nominale ISIN: IE0000000002 WKN: A1B2C3 Kurs",
            "STK 2 Beispiel ETF EUR 104,37", "Kurswert EUR 208,74", "Provision EUR 0,21",
            "Zu Lasten Konto 123 Valuta: 22.03.2024 EUR 208,95", "Details zur Ausführung:", "Handelsdatum Handelsuhrzeit", "20.03.2024 15:31:10:00",
        )!!
        assertEquals(Broker.BAADER, a.broker)
        assertEquals(2.0, a.stueck, 1e-9)
        assertEquals(104.37, a.kurs, 1e-9)
        assertEquals(0.21, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2024, 3, 20), a.datum)
    }

    // ------------------------------------------------------------------ Absicherung

    @Test
    fun unbekannterTextUndMuellLiefernNullOhneAusnahme() {
        assertNull(lies())
        assertNull(lies("Nichts Brauchbares", "123", "ISIN"))
        for (b in listOf("Trade Republic", "Scalable Capital", "ING-DiBa AG", "Deutsche Kreditbank AG", "comdirect", "Consorsbank", "flatex", "onvista", "DAB Bank", "Baader Bank", "S Broker AG")) {
            assertNull(lies(b))
            assertNull(lies(b, "Wertpapierabrechnung Kauf", "ISIN: DE0001234567", "Stk.", "EUR"))
            assertNull(lies(b, "Kontoauszug", "Dividende", "Stk. 12 EUR 3,00"))
        }
    }

    @Test
    fun zuZeileNutztKurswertUndSteuer() {
        val a = lies(
            *trKopf, "Limit-Order Verkauf am 02.04.2024, um 09:00 Uhr.", "POSITION ANZAHL KURS BETRAG", "Beispiel AG 3 Stk. 33,33 EUR 99,99 EUR",
            "ISIN: DE0001234567", "GESAMT 99,99 EUR", "ABRECHNUNG", "POSITION BETRAG", "Kapitalertragsteuer -1,00 EUR", "GESAMT 98,99 EUR", "BUCHUNG",
        )
        assertNotNull(a)
        val z = BrokerPdfImport.zuZeile(a!!)
        assertEquals(-3.0, z.stueck!!, 1e-9)
        assertEquals(99.99, z.betrag, 1e-9)
        assertEquals(-1.0, z.steuer, 1e-9)
    }
}
