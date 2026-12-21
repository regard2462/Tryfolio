package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Lot
import app.tryfolio.data.Position
import app.tryfolio.data.TxType
import app.tryfolio.ui.AktienfinderQuadrant
import app.tryfolio.ui.QuadrantAchse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.Deflater

class Fassung084UxF9Test {

    // ------------------------------------------------------------ 1. cost basis (FIFO / LIFO / HIFO / average)

    private val identischeTranchen = listOf(
        Lot(qty = 10.0, price = 100.0, ts = 1_700_000_000_000L, fee = 2.0),
        Lot(qty = 10.0, price = 150.0, ts = 1_705_000_000_000L, fee = 3.0),
        Lot(qty = 10.0, price = 120.0, ts = 1_710_000_000_000L, fee = 1.0),
    )

    @Test
    fun cost_basis_fifo_lifo_hifo_average_identical_tranches() {
        val fifo = Posten.lotRemoval(identischeTranchen, 15.0, KostenbasisMethode.FIFO)
        val lifo = Posten.lotRemoval(identischeTranchen, 15.0, KostenbasisMethode.LIFO)
        val hifo = Posten.lotRemoval(identischeTranchen, 15.0, KostenbasisMethode.HIFO)
        val avg = Posten.lotRemoval(identischeTranchen, 15.0, KostenbasisMethode.DURCHSCHNITT)

        // FIFO: 10*100 + 5*150 = 1750, fees: 2 + 1.5 = 3.5, remaining average: (5*150 + 10*120)/15 = 130
        assertEquals(1750.0, fifo.kosten, 1e-6)
        assertEquals(3.5, fifo.gebuehren, 1e-6)
        assertEquals(130.0, Posten.lotCostBasis(fifo.rest), 1e-6)
        assertEquals(15.0, fifo.rest.sumOf { it.qty }, 1e-6)

        // LIFO: 10*120 + 5*150 = 1950, fees: 1 + 1.5 = 2.5, remaining average: (10*100 + 5*150)/15 = 116.6667
        assertEquals(1950.0, lifo.kosten, 1e-6)
        assertEquals(2.5, lifo.gebuehren, 1e-6)
        assertEquals(1750.0 / 15.0, Posten.lotCostBasis(lifo.rest), 1e-6)
        assertEquals(15.0, lifo.rest.sumOf { it.qty }, 1e-6)

        // HIFO: 10*150 + 5*120 = 2100, fees: 3 + 0.5 = 3.5, remaining average: (10*100 + 5*120)/15 = 106.6667
        assertEquals(2100.0, hifo.kosten, 1e-6)
        assertEquals(3.5, hifo.gebuehren, 1e-6)
        assertEquals(1600.0 / 15.0, Posten.lotCostBasis(hifo.rest), 1e-6)
        assertEquals(15.0, hifo.rest.sumOf { it.qty }, 1e-6)

        // average: mean = (1000+1500+1200)/30 = 123.3333, cost = 15 * 123.3333 = 1850, fee = 3.0
        assertEquals(1850.0, avg.kosten, 1e-6)
        assertEquals(3.0, avg.gebuehren, 1e-6)
        assertEquals(3700.0 / 30.0, Posten.lotCostBasis(avg.rest), 1e-6)
        assertEquals(15.0, avg.rest.sumOf { it.qty }, 1e-6)
    }

    @Test
    fun trading_sell_uses_cost_basis_and_default_is_fifo() {
        val pos = Position(
            key = "AAPL",
            symbol = "AAPL",
            name = "Apple",
            qty = 30.0,
            avgPrice = 3700.0 / 30.0,
            openedAt = identischeTranchen.first().ts,
            lots = identischeTranchen,
        )
        val konto = Account(cash = 1000.0, positions = listOf(pos))
        val now = 1_720_000_000_000L

        val defaultSell = Trading.sell(konto, "AAPL", 15.0, 160.0, now = now, fee = 1.0)
        val fifoSell = Trading.sell(konto, "AAPL", 15.0, 160.0, now = now, fee = 1.0, kostenbasis = KostenbasisMethode.FIFO)
        val lifoSell = Trading.sell(konto, "AAPL", 15.0, 160.0, now = now, fee = 1.0, kostenbasis = KostenbasisMethode.LIFO)
        val hifoSell = Trading.sell(konto, "AAPL", 15.0, 160.0, now = now, fee = 1.0, kostenbasis = KostenbasisMethode.HIFO)
        val avgSell = Trading.sell(konto, "AAPL", 15.0, 160.0, now = now, fee = 1.0, kostenbasis = KostenbasisMethode.DURCHSCHNITT)

        assertTrue(defaultSell.ok && fifoSell.ok && lifoSell.ok && hifoSell.ok && avgSell.ok)
        val txDefault = defaultSell.account.transactions.first { it.type == TxType.SELL }
        val txFifo = fifoSell.account.transactions.first { it.type == TxType.SELL }
        val txLifo = lifoSell.account.transactions.first { it.type == TxType.SELL }
        val txHifo = hifoSell.account.transactions.first { it.type == TxType.SELL }
        val txAvg = avgSell.account.transactions.first { it.type == TxType.SELL }

        // default == FIFO
        assertEquals(txFifo.realized, txDefault.realized, 1e-6)
        assertEquals(txFifo.tax, txDefault.tax, 1e-6)

        // realized gains: proceeds 2400 minus cost (1750 / 1950 / 2100 / 1850)
        assertEquals(650.0, txFifo.realized, 1e-6)
        assertEquals(450.0, txLifo.realized, 1e-6)
        assertEquals(300.0, txHifo.realized, 1e-6)
        assertEquals(550.0, txAvg.realized, 1e-6)

        // HIFO has the lowest taxable gain -> lowest tax
        assertTrue(txHifo.tax < txLifo.tax)
        assertTrue(txLifo.tax < txAvg.tax)
        assertTrue(txAvg.tax < txFifo.tax)
    }

    // ------------------------------------------------------------ 2. local PDF import (5 German brokers)

    private fun buildTestPdf(zeilen: List<String>, komprimiert: Boolean = true): ByteArray {
        val streamText = buildString {
            append("BT\n/F1 10 Tf\n")
            for (z in zeilen) {
                val escaped = z.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
                append("(").append(escaped).append(") Tj T*\n")
            }
            append("ET\n")
        }
        val rawBytes = streamText.toByteArray(Charsets.ISO_8859_1)
        val payload = if (komprimiert) {
            val deflater = Deflater()
            deflater.setInput(rawBytes)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                out.write(buf, 0, n)
            }
            deflater.end()
            out.toByteArray()
        } else {
            rawBytes
        }

        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n1 0 obj\n<< /Length ${payload.size}".toByteArray(Charsets.ISO_8859_1))
        if (komprimiert) out.write(" /Filter /FlateDecode".toByteArray(Charsets.ISO_8859_1))
        out.write(" >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        out.write("\nendstream\nendobj\n%%EOF\n".toByteArray(Charsets.ISO_8859_1))
        return out.toByteArray()
    }

    @Test
    fun pdf_extraction_flatedecode_and_uncompressed() {
        val zeilen = listOf("Trade Republic Bank GmbH", "Wertpapierabrechnung Kauf", "ISIN: US0378331005 (Apple Inc.)")
        val flatePdf = buildTestPdf(zeilen, komprimiert = true)
        val plainPdf = buildTestPdf(zeilen, komprimiert = false)

        val textFlate = BrokerPdfImport.extractPdfText(flatePdf)
        val textPlain = BrokerPdfImport.extractPdfText(plainPdf)

        assertTrue(textFlate.contains("Trade Republic Bank GmbH"))
        assertTrue(textFlate.contains("US0378331005 (Apple Inc.)"))
        assertTrue(textPlain.contains("Wertpapierabrechnung Kauf"))
    }

    @Test
    fun pdf_parser_trade_republic() {
        val pdf = buildTestPdf(
            listOf(
                "Trade Republic Bank GmbH",
                "Wertpapierabrechnung Kauf",
                "Datum: 14.03.2026",
                "Wertpapierbezeichnung: Apple Inc.",
                "ISIN: US0378331005",
                "Stueck: 12,5",
                "Ausfuehrungskurs: 185,40 EUR",
                "Fremdkostenzuschlag: 1,00 EUR",
            ),
            komprimiert = true,
        )
        val a = BrokerPdfImport.parsePdf(pdf)
        assertNotNull(a)
        assertEquals(BrokerPdfImport.Broker.TRADE_REPUBLIC, a!!.broker)
        assertEquals(BrokerPdfImport.Richtung.KAUF, a.richtung)
        assertEquals("US0378331005", a.isin)
        assertEquals("Apple Inc.", a.name)
        assertEquals(12.5, a.stueck, 1e-6)
        assertEquals(185.40, a.kurs, 1e-6)
        assertEquals(1.0, a.gebuehr, 1e-6)
        assertEquals(LocalDate.of(2026, 3, 14), a.datum)
        assertEquals("EUR", a.waehrung)

        val zeile = BrokerPdfImport.toImportRow(a)
        assertEquals("BUY", zeile.typ)
        assertEquals(12.5, zeile.stueck!!, 1e-6)
        assertEquals(-1.0, zeile.gebuehr, 1e-6)
    }

    @Test
    fun pdf_parser_scalable_capital() {
        val pdf = buildTestPdf(
            listOf(
                "Scalable Capital Vermoegensverwaltung GmbH",
                "Baader Bank AG",
                "Wertpapierabrechnung Verkauf",
                "Handelstag: 02.04.2026",
                "Bezeichnung: iShares Core MSCI World",
                "ISIN: IE00B4L5Y983",
                "Anzahl: 25,00 Stk.",
                "Kurs: 92,15 EUR",
                "Ordergebuehr: 0,99 EUR",
            ),
            komprimiert = true,
        )
        val a = BrokerPdfImport.parsePdf(pdf)
        assertNotNull(a)
        assertEquals(BrokerPdfImport.Broker.SCALABLE, a!!.broker)
        assertEquals(BrokerPdfImport.Richtung.VERKAUF, a.richtung)
        assertEquals("IE00B4L5Y983", a.isin)
        assertEquals(25.0, a.stueck, 1e-6)
        assertEquals(92.15, a.kurs, 1e-6)
        assertEquals(0.99, a.gebuehr, 1e-6)
        assertEquals(LocalDate.of(2026, 4, 2), a.datum)

        val zeile = BrokerPdfImport.toImportRow(a)
        assertEquals("SELL", zeile.typ)
        assertEquals(-25.0, zeile.stueck!!, 1e-6)
    }

    @Test
    fun pdf_parser_ing() {
        val pdf = buildTestPdf(
            listOf(
                "ING-DiBa AG",
                "Wertpapierabrechnung Kauf",
                "Schlusstag: 19.01.2026",
                "Wertpapierbezeichnung: SAP SE",
                "ISIN: DE0007164600",
                "Nominale: 8 Stueck",
                "Kurs: 210,50 EUR",
                "Provision: 4,90 EUR",
            ),
            komprimiert = false,
        )
        val a = BrokerPdfImport.parsePdf(pdf)
        assertNotNull(a)
        assertEquals(BrokerPdfImport.Broker.ING, a!!.broker)
        assertEquals(BrokerPdfImport.Richtung.KAUF, a.richtung)
        assertEquals("DE0007164600", a.isin)
        assertEquals(8.0, a.stueck, 1e-6)
        assertEquals(210.50, a.kurs, 1e-6)
        assertEquals(4.90, a.gebuehr, 1e-6)
        assertEquals(LocalDate.of(2026, 1, 19), a.datum)
    }

    @Test
    fun pdf_parser_dkb() {
        val pdf = buildTestPdf(
            listOf(
                "Deutsche Kreditbank AG",
                "Wertpapierabrechnung Verkauf",
                "Ausfuehrungstag: 07.05.2026",
                "Wertpapierbezeichnung: Microsoft Corp.",
                "ISIN: US5949181045",
                "Stueck: 5",
                "Ausfuehrungskurs: USD 420,00",
                "Entgelt: 10,00 EUR",
            ),
            komprimiert = true,
        )
        val a = BrokerPdfImport.parsePdf(pdf)
        assertNotNull(a)
        assertEquals(BrokerPdfImport.Broker.DKB, a!!.broker)
        assertEquals(BrokerPdfImport.Richtung.VERKAUF, a.richtung)
        assertEquals("US5949181045", a.isin)
        assertEquals(5.0, a.stueck, 1e-6)
        assertEquals(420.0, a.kurs, 1e-6)
        assertEquals(10.0, a.gebuehr, 1e-6)
        assertEquals("USD", a.waehrung)
        assertEquals(LocalDate.of(2026, 5, 7), a.datum)
    }

    @Test
    fun pdf_parser_comdirect() {
        val pdf = buildTestPdf(
            listOf(
                "comdirect bank AG",
                "Wertpapierabrechnung Kauf",
                "Valuta: 22.02.2026",
                "Wertpapierbezeichnung: Allianz SE",
                "ISIN: DE0008404005",
                "15,00 Stueck",
                "Kurs: 280,25 EUR",
                "Orderprovision: 9,90 EUR",
                "Handelsplatzgebuehr: 2,50 EUR",
            ),
            komprimiert = true,
        )
        val a = BrokerPdfImport.parsePdf(pdf)
        assertNotNull(a)
        assertEquals(BrokerPdfImport.Broker.COMDIRECT, a!!.broker)
        assertEquals(BrokerPdfImport.Richtung.KAUF, a.richtung)
        assertEquals("DE0008404005", a.isin)
        assertEquals(15.0, a.stueck, 1e-6)
        assertEquals(280.25, a.kurs, 1e-6)
        assertEquals(12.40, a.gebuehr, 1e-6)
        assertEquals(LocalDate.of(2026, 2, 22), a.datum)
    }

    @Test
    fun pdf_parser_unknown_content_yields_null() {
        val pdf = buildTestPdf(listOf("Rechnung Stromanbieter", "Betrag 45,00 EUR"))
        assertNull(BrokerPdfImport.parsePdf(pdf))
    }

    // ------------------------------------------------------------ 3. stock finder quadrant

    private fun fakeTestResult(
        symbol: String,
        gesamt: Double,
        kgv: Double? = null,
        marge: Double? = null,
        roe: Double? = null,
        dividende: Double? = null,
        umsatzWachstum: Double? = null,
        jahr: Double? = null,
    ): Aktienfinder.Ergebnis {
        val werte = buildMap {
            if (umsatzWachstum != null) put(FinderVorlagen.Feld.UMSATZ_QUARTAL, umsatzWachstum)
        }
        return Aktienfinder.Ergebnis(
            daten = Aktienfinder.Daten(
                symbol = symbol,
                name = "Firma $symbol",
                kgv = kgv,
                marge = marge,
                eigenkapitalRendite = roe,
                dividende = dividende,
                jahr = jahr,
                werte = werte,
            ),
            gesamt = gesamt,
            bereiche = emptyMap(),
            einordnung = Aktienfinder.Einordnung.FAIR,
            gruende = emptyList(),
            abdeckung = 1.0,
            kennzahlen = emptyMap(),
        )
    }

    @Test
    fun quadrant_median_and_axes_calculation() {
        assertEquals(0.0, AktienfinderQuadrant.median(emptyList()), 1e-6)
        assertEquals(42.0, AktienfinderQuadrant.median(listOf(42.0)), 1e-6)
        assertEquals(20.0, AktienfinderQuadrant.median(listOf(30.0, 10.0, 20.0)), 1e-6)
        assertEquals(25.0, AktienfinderQuadrant.median(listOf(40.0, 10.0, 30.0, 20.0)), 1e-6)

        val liste = listOf(
            fakeTestResult("AAA", gesamt = 80.0, kgv = 12.0, marge = 22.0, roe = 18.0, dividende = 3.2, umsatzWachstum = 14.0, jahr = 25.0),
            fakeTestResult("BBB", gesamt = 60.0, kgv = 20.0, marge = 15.0, roe = 12.0, dividende = 1.5, umsatzWachstum = 8.0, jahr = 10.0),
            fakeTestResult("CCC", gesamt = 40.0, kgv = 35.0, marge = 10.0, roe = 9.0, dividende = 0.0, umsatzWachstum = 4.0, jahr = -5.0),
            // negative P/E is filtered out in the P/E axis plot
            fakeTestResult("NEG", gesamt = 50.0, kgv = -5.0, marge = 5.0),
        )

        val dKgv = AktienfinderQuadrant.prepareSparkline(liste, QuadrantAchse.KGV, QuadrantAchse.PUNKTE)
        assertEquals(3, dKgv.punkte.size)
        assertEquals(20.0, dKgv.medianX, 1e-6)
        assertEquals(60.0, dKgv.medianY, 1e-6)
        assertTrue(dKgv.minX < 12.0 && dKgv.maxX > 35.0)
        assertTrue(dKgv.minY < 40.0 && dKgv.maxY > 80.0)

        val dWachstum = AktienfinderQuadrant.prepareSparkline(liste, QuadrantAchse.UMSATZWACHSTUM, QuadrantAchse.MARGE)
        assertEquals(3, dWachstum.punkte.size)
        assertEquals(8.0, dWachstum.medianX, 1e-6)
        assertEquals(15.0, dWachstum.medianY, 1e-6)

        // bilingual axis labels without dashes and without semicolons
        for (a in QuadrantAchse.entries) {
            val de = AktienfinderQuadrant.axisName(a, deutsch = true)
            val en = AktienfinderQuadrant.axisName(a, deutsch = false)
            assertTrue(de.isNotBlank() && en.isNotBlank())
            assertFalse("—" in de || "–" in de || ";" in de)
            assertFalse("—" in en || "–" in en || ";" in en)
        }
    }
}
