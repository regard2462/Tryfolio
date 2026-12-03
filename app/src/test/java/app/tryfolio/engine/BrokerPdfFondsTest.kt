package app.tryfolio.engine

import app.tryfolio.engine.BrokerPdfImport.Broker
import app.tryfolio.engine.BrokerPdfImport.Richtung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// 0.84: Fondsplattformen und Privatbanken (ebase, Quirin Bank, FFB, Fondsdepot Bank). Alle Texte sind selbst geschrieben, die Zahlen
// erfunden; sie bilden nur die Form der Belege nach.
class BrokerPdfFondsTest {

    private fun lies(vararg zeilen: String) = BrokerPdfImport.parseText(zeilen.joinToString("\n"))
    private fun alle(vararg zeilen: String) = BrokerPdfImport.lesenAlle(zeilen.joinToString("\n"))

    // ------------------------------------------------------------------ ebase

    private fun ebaseKauf(betrag: String, tag: String, buchung: String, anteile: String, kurs: String, kurswert: String, entgelt: String, zahlung: String) = arrayOf(
        "Kauf $betrag EUR mit Kursdatum $tag in Depotposition 11111111111.01", "Beispiel World UCITS ETF Acc EUR",
        "Ref. Nr. 0400000001/05032024, Buchungsdatum $buchung", "ISIN Anteile Abrechnungskurs Betrag",
        "IE0000000001 $anteile $kurs EUR $kurswert EUR", "Belastete Entgelte zzgl. Entgelte", "Summe $entgelt EUR",
        "Abwicklung über IBAN Institut Zahlungsbetrag", "DE00000000000000000000 Beispielbank $zahlung EUR",
        "Entgelte Betrag offene Forderung belasteter Betrag", "ETF-Transaktionsentgelt $entgelt EUR 0,00 EUR $entgelt EUR",
        "Summe der belasteten Entgelte $entgelt EUR",
    )

    private val ebaseKopf = arrayOf("European Bank for Financial Services GmbH, 80218 München", "Umsatzabrechnung-Nr. 1", "Umsatzabrechnung für Ihr ebase Depot")

    @Test
    fun ebaseKaufMitEntgelt() {
        val a = lies(*ebaseKopf, *ebaseKauf("1.000,00", "05.03.2024", "06.03.2024", "10,000000", "99,000000", "990,00", "10,00", "1.000,00"))!!
        assertEquals(Broker.EBASE, a.broker)
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals("IE0000000001", a.isin)
        assertEquals(10.0, a.stueck, 1e-9)
        assertEquals(990.0, a.brutto!!, 1e-9)
        assertEquals(10.0, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2024, 3, 6), a.datum)
    }

    @Test
    fun ebaseVerkaufMitSteuern() {
        val a = lies(
            *ebaseKopf,
            "Verkauf 5,000000 Anteile mit Kursdatum 10.03.2024 aus Depotposition 11111111111.01", "Beispiel Aktienfonds",
            "Ref. Nr. 0400000002/10032024, Buchungsdatum 11.03.2024", "ISIN Anteile Abrechnungskurs Betrag",
            "DE0000000002 -5,000000 100,000000 EUR 500,00 EUR",
            "Kapitalertragsteuer Solidaritätszuschlag Kirchensteuer abzgl. Steuern", "10,00 EUR 0,55 EUR 0,00 EUR 10,55 EUR",
            "Abwicklung über IBAN Institut Zahlungsbetrag", "DE00000000000000000000 Beispielbank 489,45 EUR",
        )!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(500.0, a.brutto!!, 1e-9)
        assertEquals(10.55, a.steuer, 1e-9)
        assertEquals(LocalDate.of(2024, 3, 11), a.datum)
    }

    @Test
    fun ebaseFremdwaehrungsfondsRechnetInEuro() {
        val a = lies(
            *ebaseKopf,
            "Kauf 50,00 EUR mit Kursdatum 05.03.2024 in Depotposition 11111111111.01", "Beispiel US Fund USD Acc",
            "Ref. Nr. 0400000003/05032024, Buchungsdatum 06.03.2024", "ISIN Anteile Abrechnungskurs Devisenkurs Betrag",
            "IE0000000003 0,500000 108,000000 USD 1,080000 49,95 EUR", "Belastete Entgelte zzgl. Entgelte", "Summe 0,05 EUR",
            "Abwicklung über IBAN Institut Zahlungsbetrag", "DE00000000000000000000 Beispielbank 50,00 EUR",
        )!!
        assertEquals("EUR", a.waehrung)
        assertEquals(50.0 - 0.05, a.brutto!!, 1e-9)
        assertEquals(0.05, a.gebuehr, 1e-9)
    }

    @Test
    fun ebaseBetragOhneAbgleichWirdNichtGelesen() {
        // Zahlungsbetrag passt nicht zu Kurswert und Entgelt
        assertNull(lies(*ebaseKopf, *ebaseKauf("1.000,00", "05.03.2024", "06.03.2024", "10,000000", "99,000000", "990,00", "10,00", "1.000,50")))
    }

    @Test
    fun ebaseMehrereUmsaetzeUndWiederanlage() {
        val r = alle(
            *ebaseKopf,
            *ebaseKauf("1.000,00", "05.03.2024", "06.03.2024", "10,000000", "99,000000", "990,00", "10,00", "1.000,00"),
            *ebaseKauf("500,00", "07.03.2024", "08.03.2024", "5,000000", "99,500000", "497,50", "2,50", "500,00"),
            "Fondsertrag (Ausschüttung) mit Bestandsdatum 21.04.2024 in Depotposition 11111111111.01", "Beispiel World UCITS ETF Acc EUR",
            "Ref. Nr. 0400000009/21042024, Buchungsdatum 22.04.2024", "ISIN Anteilsbestand Betrag je Anteil Betrag",
            "IE0000000001 15,000000 0,200000000 EUR 3,00 EUR", "Zahlungsbetrag 3,00 EUR",
            "Wiederanlage Fondsertrag 3,00 EUR mit Kursdatum 22.04.2024 in Depotposition 11111111111.01", "Beispiel World UCITS ETF Acc EUR",
            "Ref. Nr. 0400000010/22042024, Buchungsdatum 23.04.2024", "ISIN Anteile Abrechnungskurs Betrag",
            "IE0000000001 0,030000 100,000000 EUR 3,00 EUR", "Zahlungsbetrag 3,00 EUR",
        )
        assertEquals(0, r.nichtErkannt)
        assertEquals(listOf(10.0, 5.0, 0.03), r.abrechnungen.map { it.stueck })
        assertEquals(listOf(Richtung.KAUF, Richtung.KAUF, Richtung.KAUF), r.abrechnungen.map { it.richtung })
    }

    @Test
    fun ebaseUmsatzuebersichtOhneEntgelteWirdNichtGelesen() {
        assertNull(lies("ebase Depot flex standard 99100000001", "Umsätze", "Ansparplan", "Beispiel Fonds R", "DE0000000004", "02.10.2020", "0,315100", "158,68 EUR", "01.10.2020", "50,00 EUR"))
    }

    @Test
    fun ebaseWortInAnderenWoertern() {
        // "database" enthaelt "ebase", ist aber kein ebase-Beleg
        assertNull(BrokerPdfImport.erkenneBroker("Eine database wurde geprueft, Kauf 10 Stueck"))
    }

    // ------------------------------------------------------------------ Quirin Bank

    private fun quirinNeu(art: String, stueck: String, kurs: String, kurswert: String, posten: List<String>, ausm: String) = arrayOf(
        "Wertpapierabrechnung", art, "Referenz-Nr 91000001", "Datum 05.01.2017", "Depot 9900001100", "Seite 1 von 2",
        "Wertpapierbezeichnung Beispiel Welt ETF Inhaber-Anteile 1D EUR o.N.", "ISIN LU0000000005", "WKN QRS456",
        "Handelstag / Zeit 30.12.2016 12:46:28", "Nominal / Stück $stueck ST", "Kurs EUR $kurs", "Kurswert EUR $kurswert",
        *posten.toTypedArray(), "Ausmachender Betrag EUR $ausm", "Der Abrechnungsbetrag wird mit Valuta 03.01.2017 gebucht.",
        "quirin bank AG",
    )

    @Test
    fun quirinKaufNeuesLayout() {
        val a = lies(*quirinNeu("Kauf", "100,0000", "200,000", "- 20.000,00", listOf("Abwicklungsgebühren * EUR - 4,90", "Bank-Provision EUR 0,00", "Courtage * EUR 0,00", "Spesen * EUR 0,00"), "- 20.004,90"))!!
        assertEquals(Broker.QUIRION, a.broker)
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals(100.0, a.stueck, 1e-9)
        assertEquals(20000.0, a.brutto!!, 1e-9)
        assertEquals(4.9, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2016, 12, 30), a.datum)
    }

    @Test
    fun quirinVerkaufMitSteuernImNeuenLayout() {
        val a = lies(*quirinNeu("Verkauf", "100,0000", "200,000", "20.000,00", listOf("Spesen * EUR - 1,00", "Kapitalertragsteuer EUR - 500,00", "Solidaritätszuschlag EUR - 27,50"), "19.471,50"))!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(1.0, a.gebuehr, 1e-9)
        assertEquals(527.5, a.steuer, 1e-9)
    }

    @Test
    fun quirinAltesLayoutMitFremdwaehrung() {
        val a = lies(
            "Kauf", "Referenz O:000000001:1", "Herrn", "Nominal/Stück Beispiel Corp. Registered Shares DL -,01", "ST 100 ISIN US0000000006",
            "Abrechnungskonditionen: Abrechnungswerte:", "Kurs 40,00000 USD Kurswert -4.000,00 USD -3.200,00 EUR",
            "Ausführungsplatz New York Stock Exchange Courtage * 0,00 EUR", "Handelstag/-zeit 20.08.2010 15:46:50 Bank-Provision 0,00 EUR",
            "Verwahrart Wertpapierrechnung Abwickl.Gebühr * 0,00 EUR", "Lagerland USA Aktien/Renten Spesen * -20,00 USD -16,00 EUR",
            "Den Gesamtbetrag werden wir mit Valuta 25.08.2010 auf Ihrem Ausmachender Betrag -3.216,00 EUR", "Ausmachender Betrag -4.020,00 USD", "quirin bank AG Telefon +49 (0) 30 89 021-300",
        )!!
        assertEquals(3200.0, a.brutto!!, 1e-9)
        assertEquals(16.0, a.gebuehr, 1e-9)
        assertEquals("EUR", a.waehrung)
    }

    @Test
    fun quirinMehrwertsteuerZaehltAlsKosten() {
        val a = lies(*quirinNeu("Kauf", "100,0000", "200,000", "- 20.000,00", listOf("Spesen * EUR - 1,00", "Mehrwertsteuer (19%) EUR - 0,19"), "- 20.001,19"))!!
        assertEquals(1.19, a.gebuehr, 1e-9)
    }

    @Test
    fun quirinSummeMussAufgehen() {
        assertNull(lies(*quirinNeu("Kauf", "100,0000", "200,000", "- 20.000,00", listOf("Spesen * EUR - 4,90"), "- 20.010,00")))
    }

    // ------------------------------------------------------------------ FFB

    private val ffbKopf = arrayOf("FIL Fondsbank GmbH", "Fondsabrechnung", "FFB FondsdepotPlus Auszug 2 Blatt 1", "Transaktion Fondsname Betrag Preis Anteile")

    @Test
    fun ffbKaufInDollarMitEntgelten() {
        val a = lies(
            *ffbKopf,
            "Kauf Beispiel World ETF 174,93 EUR 70,5000 USD 2,757", "2000000001 QRS456 / LU0000000007 1,111111 USD 03.09.2019 12,361",
            "Beispiel S.A. 194,38 USD 0,0000 EUR 14,778", "Girosammelverwahrung, Luxemburg 70,5000 USD", "Abrechnungsbetrag 175,33 EUR",
            "Ausgabeaufschlag / Provision (0,00 %) 0,00 EUR", "ETF Transaktionskosten FFB 0,00 EUR", "Additional Trading Costs 0,40 EUR",
        )!!
        assertEquals(Broker.FFB, a.broker)
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals(2.757, a.stueck, 1e-9)
        assertEquals(174.93, a.brutto!!, 1e-9)
        assertEquals(0.4, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2019, 9, 3), a.datum)
    }

    @Test
    fun ffbVerkaufMitSteuern() {
        val a = lies(
            *ffbKopf,
            "Verkauf Beispiel Aktienfonds 500,00 EUR 100,0000 EUR -5,000", "2000000002 ABC124 / DE0000000008 10.10.2018 5,000",
            "Beispiel Asset Management 0,0000 EUR 0,000", "Girosammelverwahrung, Deutschland 100,0000 EUR", "Auszahlungsbetrag 479,00 EUR",
            "abgeführte Kapitalertragsteuer 18,00 EUR", "abgeführter Solidaritätszuschlag 1,00 EUR", "abgeführte Kirchensteuer 2,00 EUR",
        )!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(5.0, a.stueck, 1e-9)
        assertEquals(21.0, a.steuer, 1e-9)
    }

    @Test
    fun ffbSplitkaufMitAusgabeaufschlagImBetrag() {
        val a = lies(
            *ffbKopf,
            "Splittkauf Betrag Beispiel Fonds A 30,00 EUR 31,5000 USD 1,000", "2000000003 LU0000000009 / 986932 1,050000 USD 04.01.2016 6,463",
            "Beispiel Ltd. 31,50 USD 0,0000 EUR 7,489", "Wertpapierrechnung, Luxemburg 30,7000 USD", "Abrechnungsbetrag 30,00 EUR",
            "Ausgabeaufschlag / Provision (2,50 %) 0,75 EUR",
        )!!
        assertEquals(29.25, a.brutto!!, 1e-9)
        assertEquals(0.75, a.gebuehr, 1e-9)
    }

    @Test
    fun ffbEinzeltransaktionSteuerlicheInformation() {
        val a = lies(
            "FIL Fondsbank GmbH", "DepotReport 30. Mai 2024", "Steuerliche Informationen (Einzeltransaktion)", "FFB FondsdepotPlus Nr. 0000000000",
            "30.04.2024: Kauf aus VL-Sparplan", "Fondsname (WKN / ISIN) Beispiel World UCITS ETF 1C (QRS456 / IE0000000010)", "Anteile 0,500",
            "Abrechnungspreis 50,4000 USD", "Abrechnungsdatum 29.04.2024", "Abrechnungsbetrag 24,00 EUR (inkl. Kosten)", "25,20 USD",
            "Devisenkurs 1,050000", "Ausgabeaufschlag 0,20 %", "Ausgabeaufschlag in EUR 0,00 EUR (100,00 % Rabatt)", "Abgeführte Steuern gesamt 0,00 EUR",
        )!!
        assertEquals(Broker.FFB, a.broker)
        assertEquals(24.0, a.brutto!!, 1e-9)
        assertEquals(LocalDate.of(2024, 4, 30), a.datum)
    }

    @Test
    fun ffbEntgeltbelastungIstEinVerkaufGegenGebuehr() {
        val a = lies(
            *ffbKopf,
            "Entgeltbelastung Beispiel Fonds 20,00 EUR 40,0000 EUR -0,500", "2000000004 ABC125 / DE0000000014 02.01.2019 21,892",
            "Beispiel AG 0,0000 EUR 21,392", "Girosammelverwahrung, Deutschland 40,0000 EUR", "Auszahlungsbetrag 0,00 EUR",
            "abgeführte Kapitalertragsteuer 0,00 EUR", "Depotführungsentgelt 2018 20,00 EUR", "darin enthalten 19 % gesetzl. MwSt 3,19 EUR",
        )!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(20.0, a.gebuehr, 1e-9)
    }

    @Test
    fun ffbMehrereUmsaetzeUndFalschePreise() {
        val r = alle(
            *ffbKopf,
            "Kauf Beispiel A 100,00 EUR 10,0000 EUR 10,000", "2000000001 QRS456 / DE0000000011 02.01.2019 20,000", "Beispiel AG 0,0000 EUR 30,000",
            "Girosammelverwahrung, Deutschland 10,0000 EUR", "Abrechnungsbetrag 100,00 EUR", "Ausgabeaufschlag / Provision (0,00 %) 0,00 EUR",
            "Kauf Beispiel B 100,00 EUR 20,0000 EUR 5,000", "2000000002 ABC124 / DE0000000012 02.01.2019 20,000", "Beispiel AG 0,0000 EUR 25,000",
            "Girosammelverwahrung, Deutschland 20,0000 EUR", "Abrechnungsbetrag 100,00 EUR", "Ausgabeaufschlag / Provision (0,00 %) 0,00 EUR",
            // Anteile passen nicht zum Betrag: nicht gelesen
            "Kauf Beispiel C 100,00 EUR 20,0000 EUR 9,000", "2000000003 ABC125 / DE0000000013 02.01.2019 20,000", "Beispiel AG 0,0000 EUR 25,000",
            "Girosammelverwahrung, Deutschland 20,0000 EUR", "Abrechnungsbetrag 100,00 EUR", "Ausgabeaufschlag / Provision (0,00 %) 0,00 EUR",
        )
        assertEquals(2, r.abrechnungen.size)
        assertEquals(1, r.nichtErkannt)
        assertNotNull(r.abrechnungen.firstOrNull { it.isin == "DE0000000012" })
    }

    // ------------------------------------------------------------------ Fondsdepot Bank

    private fun fdKopf(isin: String) = arrayOf(
        "Fondsdepot Bank eine Marke der FNZ Bank SE", "Depotabrechnung Auszug Nr. 6 Seite 1/1", "Fondsbezeichnung: Beispiel Welt Fonds EUR",
        "ISIN/WKN: $isin/A0ABCD Ertragsverwendung: thesaurierend", "Transaktion Anlagebetrag Wertermittlungstag Preis je Anteil 1) Abgerechnete Anteile",
    )

    @Test
    fun fondsdepotSparplanMitAusgabeaufschlag() {
        val a = lies(*fdKopf("LU0000000014"), "Kauf 80,00 EUR 12.05.2025 200,0000 EUR +0,400", "0,00 EUR 3,81 EUR 0,000", "80,00 EUR 5 % 0,400")!!
        assertEquals(Broker.FONDSDEPOT, a.broker)
        assertEquals(Richtung.KAUF, a.richtung)
        assertEquals(0.4, a.stueck, 1e-9)
        assertEquals(76.19, a.brutto!!, 1e-9)
        assertEquals(3.81, a.gebuehr, 1e-9)
        assertEquals(LocalDate.of(2025, 5, 12), a.datum)
    }

    @Test
    fun fondsdepotTauschMitEntgeltUndDollarpreis() {
        val a = lies(*fdKopf("IE0000000015"), "Kauf 990,00 EUR 03.06.2025 150,0000 USD +7,500", "aus Tausch -4,00 EUR 1.125,00 USD 45,00 EUR 0,000", "994,00 EUR 1,136364 USD 7,500")!!
        assertEquals(945.0, a.brutto!!, 1e-9)
        assertEquals(49.0, a.gebuehr, 1e-9)
    }

    @Test
    fun fondsdepotVerkaufMitSteuernUndEntgelt() {
        val a = lies(
            *fdKopf("LU0000000016"), "Verkauf 2.000,00 EUR 04.06.2025 100,0000 EUR -20,000", "für Tausch 20,000", "0,000",
            "Abrechnungsbetrag 2.000,00 EUR", "Kapitalertragsteuer -50,00 EUR", "Solidaritätszuschlag -2,75 EUR", "Kirchensteuer 0,0000% -0,00 EUR",
            "Transaktionsentgelt inkl. gesetzl. USt -4,00 EUR", "Verbleibende Gutschrift 1.943,25 EUR",
        )!!
        assertEquals(Richtung.VERKAUF, a.richtung)
        assertEquals(52.75, a.steuer, 1e-9)
        assertEquals(4.0, a.gebuehr, 1e-9)
    }

    @Test
    fun fondsdepotGutschriftMussAufgehen() {
        assertNull(lies(*fdKopf("LU0000000016"), "Verkauf 100,00 EUR 02.09.2025 10,0000 EUR -10,000", "für Tausch 10,000", "0,000", "Abrechnungsbetrag 100,00 EUR", "Verbleibende Gutschrift 90,00 EUR"))
    }
}
