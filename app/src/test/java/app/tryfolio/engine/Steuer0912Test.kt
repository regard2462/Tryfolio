package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.i18n.Steuer0912Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

// Advance lump-sum tax (Vorabpauschale, § 18 InvStG), foreign withholding tax per the BZSt overview and CSV of bookings with tax.
class Steuer0912Test {

    private val SATZ = 0.26375

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
    private fun fundsOf(posten: List<Vorabpauschale.Posten>, p0: Double, p1: Double, a: Double = 0.0, tf: Double = 0.30, bz: Double = 3.20) =
        Vorabpauschale.fundsOf("X", "Fonds", posten, p0, p1, a, bz, tf)

    private val voll = listOf(Vorabpauschale.Posten(100.0))

    // ------------------------------------------------------------ Vorabpauschale

    @Test fun exampleTenThousandEurosWithPartialExemption() {
        val f = fundsOf(voll, 100.0, 110.0)
        assertEquals(10_000.0, f.wertAnfang, 1e-9)
        assertEquals(2.24, f.basisertragJeStueck, 1e-9)
        assertEquals(224.0, f.vorab, 1e-9)
        assertFalse(f.gedeckelt)
        assertEquals(156.80, f.steuerpflichtig, 1e-9)
        val g = Vorabpauschale.overallOf(listOf(f), SATZ, 0.0, 0.0, 1_000.0)
        assertEquals(156.80 * SATZ, g.steuer, 1e-9)
        assertTrue(g.reicht)
    }

    @Test fun appreciationCapsBaseYield() {
        // Increase of 0.50 per share is below the base return of 2.24
        val f = fundsOf(voll, 100.0, 100.5)
        assertTrue(f.gedeckelt)
        assertEquals(50.0, f.vorab, 1e-9)
        // Price fell: nothing
        assertEquals(0.0, fundsOf(voll, 100.0, 90.0).vorab, 1e-9)
    }

    @Test fun distributionsReduceAndRaiseTheCap() {
        // 1.00 distributed: cap 11, base return 2.24, Vorabpauschale 1.24
        assertEquals(124.0, fundsOf(voll, 100.0, 110.0, a = 1.0).vorab, 1e-9)
        // Distribution above the base return: no Vorabpauschale
        assertEquals(0.0, fundsOf(voll, 100.0, 110.0, a = 3.0).vorab, 1e-9)
        // Cap with distribution: price unchanged, 1.00 distributed, base return capped at 1.00, Vorabpauschale 0
        assertEquals(0.0, fundsOf(voll, 100.0, 100.0, a = 1.0).vorab, 1e-9)
    }

    @Test fun purchaseDuringYearTwelfthPerMonth() {
        assertEquals(1.0, Vorabpauschale.monthFraction(0), 1e-9)
        assertEquals(1.0, Vorabpauschale.monthFraction(1), 1e-9)
        assertEquals(9.0 / 12.0, Vorabpauschale.monthFraction(4), 1e-9)
        assertEquals(1.0 / 12.0, Vorabpauschale.monthFraction(12), 1e-9)
        val f = fundsOf(listOf(Vorabpauschale.Posten(100.0, 4)), 100.0, 110.0)
        assertTrue(f.unterjaehrig)
        assertEquals(168.0, f.vorab, 1e-9)
        // Old lot and new lot together
        val g = fundsOf(listOf(Vorabpauschale.Posten(50.0, 0), Vorabpauschale.Posten(50.0, 7)), 100.0, 110.0)
        assertEquals(50 * 2.24 + 50 * 2.24 * 6.0 / 12.0, g.vorab, 1e-9)
    }

    @Test fun partialExemptionAllowanceAndLossPot() {
        val ohne = fundsOf(voll, 100.0, 110.0, tf = 0.0)
        assertEquals(224.0, ohne.steuerpflichtig, 1e-9)
        val misch = fundsOf(voll, 100.0, 110.0, tf = 0.15)
        assertEquals(224.0 * 0.85, misch.steuerpflichtig, 1e-9)
        val f = fundsOf(voll, 100.0, 110.0)
        // Allowance 100: 56.80 remain taxable
        val g = Vorabpauschale.overallOf(listOf(f), SATZ, 0.0, 100.0, 5.0)
        assertEquals(56.80, g.nachAbzug, 1e-9)
        assertEquals(56.80 * SATZ, g.steuer, 1e-9)
        assertFalse(g.reicht)
        // Loss pot 50 first, then allowance
        val h = Vorabpauschale.overallOf(listOf(f), SATZ, 50.0, 100.0, 100.0)
        assertEquals(6.80, h.nachAbzug, 1e-9)
        // Allowance covers everything
        assertEquals(0.0, Vorabpauschale.overallOf(listOf(f), SATZ, 0.0, 1_000.0, 0.0).steuer, 1e-9)
    }

    @Test fun itemsFromBuyLotsAndHoldings() {
        val b = ZoneId.of("Europe/Berlin")
        val lots = listOf(Lot(10.0, 50.0, ms("2025-03-10T10:00:00Z")), Lot(5.0, 60.0, ms("2026-04-20T10:00:00Z")))
        val p = Vorabpauschale.itemOf(lots, 15.0, 0L, 2026, b)
        assertEquals(2, p.size)
        assertEquals(0, p[0].monat)
        assertEquals(4, p[1].monat)
        assertEquals(15.0, p.sumOf { it.stueck }, 1e-9)
        // After partial sale: holding smaller than the sum of the lots, scaled down proportionally
        val q = Vorabpauschale.itemOf(lots, 7.5, 0L, 2026, b)
        assertEquals(7.5, q.sumOf { it.stueck }, 1e-9)
        // Without lots: one buy at time openedAt
        val r = Vorabpauschale.itemOf(emptyList(), 3.0, ms("2026-12-05T10:00:00Z"), 2026, b)
        assertEquals(12, r.single().monat)
        assertTrue(Vorabpauschale.itemOf(emptyList(), 0.0, 0L, 2026, b).isEmpty())
    }

    @Test fun yearStartPriceFromCandles() {
        val beginn = Vorabpauschale.yearStartMillis(2026)
        val k = listOf(
            Candle(beginn - 3 * 86_400_000L, 98.0, 99.0, 97.0, 98.5),
            Candle(beginn + 86_400_000L, 100.0, 101.0, 99.0, 100.5),
            Candle(beginn + 5 * 86_400_000L, 105.0, 111.0, 104.0, 110.0),
        )
        assertEquals(100.0 / 110.0, Vorabpauschale.yearStartRatio(k, beginn)!!, 1e-9)
        // No candle in the year yet: close before
        assertEquals(1.0, Vorabpauschale.yearStartRatio(k.take(1), beginn)!!, 1e-9)
        assertNull(Vorabpauschale.yearStartRatio(emptyList(), beginn))
    }

    @Test fun yearDistributionsPerShare() {
        val tx = listOf(
            Transaction("1", ms("2026-03-01T10:00:00Z"), TxType.DIVIDEND, "D", amount = 8.0, tax = 2.0, symbol = "AAA", key = "AAA"),
            Transaction("2", ms("2025-03-01T10:00:00Z"), TxType.DIVIDEND, "D", amount = 50.0, symbol = "AAA", key = "AAA"),
            Transaction("3", ms("2026-03-01T10:00:00Z"), TxType.DIVIDEND, "D", amount = 40.0, symbol = "BBB", key = "BBB"),
        )
        assertEquals(1.0, Vorabpauschale.distributionPerShare(tx, "AAA", 10.0, 2026), 1e-9)
        assertEquals(0.0, Vorabpauschale.distributionPerShare(tx, "AAA", 0.0, 2026), 1e-9)
    }

    @Test fun baseRateFromTaxValues() {
        // 2026: 3,20 %, 2025: 2,53 %
        assertEquals(3.20, Steuerwerte.EINGEBAUT.jahre.getValue("2026").basiszins!!, 1e-9)
        assertEquals(2.53, Steuerwerte.EINGEBAUT.jahre.getValue("2025").basiszins!!, 1e-9)
    }

    // ------------------------------------------------------------ Foreign withholding tax

    private val datei = Quellensteuer.readFrom(asset(Quellensteuer.DATEI))!!

    @Test fun fileHasCommonCountriesWithSource() {
        val codes = listOf("US", "CH", "FR", "NL", "GB", "IE", "DK", "SE", "NO", "FI", "ES", "IT", "AT", "BE", "CA", "JP", "AU", "LU", "PT")
        for (c in codes) {
            val l = datei.laender[c]
            assertNotNull(c, l)
            assertTrue(c, l!!.seite in 1..29 && l.name(true).isNotBlank() && l.name(false).isNotBlank() && l.gesetzlichRoh.isNotBlank())
        }
        assertEquals("2026-01-01", datei.stand)
        assertTrue(datei.quelle.adresse.startsWith("https://www.bzst.de/"))
        assertEquals(datei, Quellensteuer.readFrom(asset(Quellensteuer.DATEI)))
        // Copy in daten/ is identical once the manifest is built
        val kopie = listOf("daten/quellensteuer.json", "../daten/quellensteuer.json").map { File(it) }.firstOrNull { it.exists() }
        if (kopie != null) assertEquals(asset(Quellensteuer.DATEI), kopie.readText(Charsets.UTF_8))
        val liste = listOf("tools/daten/dateien.json", "../tools/daten/dateien.json").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(liste.contains("\"quellensteuer.json\""))
    }

    @Test fun everyNoteHasSourceAndUrl() {
        val mit = datei.laender.filter { it.value.hinweis.isNotBlank() || it.value.hinweisEn.isNotBlank() }
        assertTrue(mit.isNotEmpty())
        for ((c, l) in mit) {
            assertTrue(c, l.hinweis.isNotBlank() && l.hinweisEn.isNotBlank() && l.hinweisQuelle.isNotBlank() && l.hinweisAdresse.startsWith("https://"))
            assertTrue(c, l.hinweisAdresse.startsWith("https://www.bzst.de/") || l.hinweisAdresse.startsWith("https://www.estv.admin.ch/"))
        }
    }

    @Test fun calculationCreditableAndReclaimable() {
        val us = Quellensteuer.calculateIt("US", 1_000.0, datei)
        assertEquals(300.0, us.einbehalten, 1e-9)
        assertEquals(150.0, us.angerechnet, 1e-9)
        assertEquals(150.0, us.rueckforderbar, 1e-9)
        val ch = Quellensteuer.calculateIt("CH", 1_000.0, datei)
        assertEquals(350.0, ch.einbehalten, 1e-9)
        assertEquals(150.0, ch.angerechnet, 1e-9)
        assertEquals(200.0, ch.rueckforderbar, 1e-9)
        // France: statutory rate equals the creditable one, nothing to reclaim
        val fr = Quellensteuer.calculateIt("FR", 1_000.0, datei)
        assertEquals(128.0, fr.einbehalten, 1e-9)
        assertEquals(128.0, fr.angerechnet, 1e-9)
        assertEquals(0.0, fr.rueckforderbar, 1e-9)
        // Norway: BZSt credits nothing, the refund applies fully or partly
        val no = Quellensteuer.calculateIt("NO", 1_000.0, datei)
        assertEquals(0.0, no.angerechnet, 1e-9)
        assertEquals(250.0, no.rueckforderbar, 1e-9)
        assertTrue(datei.laender.getValue("NO").teilweise)
        // United Kingdom: no withholding tax
        assertEquals(0.0, Quellensteuer.calculateIt("GB", 1_000.0, datei).einbehalten, 1e-9)
        // Country without entry and negative dividend
        assertNull(Quellensteuer.calculateIt("BR", 1_000.0, datei).land)
        assertEquals(0.0, Quellensteuer.calculateIt("US", -5.0, datei).einbehalten, 1e-9)
        // Lower case
        assertNotNull(Quellensteuer.countryOf("us", datei))
        // Never more reclaimable than withheld
        for ((c, l) in datei.laender) assertTrue(c, l.rueckforderbar <= l.gesetzlich + 1e-9 && l.angerechnet <= l.gesetzlich + 1e-9)
    }

    @Test fun countryFromCatalogOrIsin() {
        assertEquals("US", Quellensteuer.sourceCountry("us", ""))
        assertEquals("CH", Quellensteuer.sourceCountry("", "CH0012005267"))
        assertEquals("", Quellensteuer.sourceCountry("", ""))
        assertEquals("", Quellensteuer.sourceCountry("", "12345"))
    }

    @Test fun brokenFileIsRejected() {
        assertNull(Quellensteuer.readFrom("kaputt"))
        assertNull(Quellensteuer.readFrom("""{"laender":{"US":{"gesetzlich":300}}}"""))
        assertNull(Quellensteuer.readFrom("""{"laender":{}}"""))
    }

    // ------------------------------------------------------------ CSV

    @Test fun germanCsvWithBomSemicolonAndWithholdingTax() {
        val zone = ZoneId.of("Europe/Berlin")
        val konto = Account(
            transactions = listOf(
                Transaction("a", ms("2026-02-01T10:00:00Z"), TxType.BUY, "Apple", amount = -1_005.5, qty = 10.0, price = 100.5, symbol = "AAPL", key = "AAPL", fee = 1.0),
                Transaction("b", ms("2026-03-01T10:00:00Z"), TxType.DIVIDEND, "Apple", amount = 8.5, tax = 1.5, symbol = "AAPL", key = "AAPL", via = "IMPORT"),
                Transaction("c", ms("2026-03-02T10:00:00Z"), TxType.DIVIDEND, "SAP; Dividende", amount = 20.0, tax = 5.0, symbol = "SAP.DE", key = "SAP.DE", via = "IMPORT"),
                Transaction("d", ms("2026-03-03T10:00:00Z"), TxType.ALERT, "Alarm", symbol = "AAPL"),
                Transaction("e", ms("2026-03-04T10:00:00Z"), TxType.TAX, "Steuer", amount = -3.0, symbol = ""),
            ),
        )
        assertEquals(4, BuchungenCsv.countOf(konto))
        val isin = { s: String -> when (s) { "AAPL" -> "US0378331005"; "SAP.DE" -> "DE0007164600"; else -> "" } }
        val csv = BuchungenCsv.csv(konto, isin, deutsch = true, zone = zone)
        assertTrue(csv.startsWith("﻿Datum;Art;Wert;ISIN;Bezeichnung;Stück;Kurs;Betrag;Gebühr;Steuer;Quellensteuer;Währung\r\n"))
        val z = csv.split("\r\n").filter { it.isNotBlank() }
        assertEquals(5, z.size)
        assertEquals("2026-02-01;Kauf;AAPL;US0378331005;Apple;10;100,5;-1005,5;1;;;EUR", z[1])
        // Foreign dividend from the takeover: tax is withholding tax
        assertEquals("2026-03-01;Dividende;AAPL;US0378331005;Apple;;;8,5;;1,5;1,5;EUR", z[2])
        // German ISIN: no withholding tax, field with semicolon in quotes
        assertEquals("2026-03-02;Dividende;SAP.DE;DE0007164600;\"SAP; Dividende\";;;20;;5;;EUR", z[3])
        assertEquals("2026-03-04;Steuer;;;Steuer;;;-3;;3;;EUR", z[4])
        // English: comma, point, without BOM
        val en = BuchungenCsv.csv(konto, isin, deutsch = false, zone = zone)
        assertTrue(en.startsWith("Date,Type,Symbol,ISIN,Description,Shares,Price,Amount,Fee,Tax,Withholding tax,Currency\r\n"))
        assertTrue(en.contains("2026-02-01,Buy,AAPL,US0378331005,Apple,10,100.5,-1005.5,1,,,EUR"))
    }

    @Test fun withholdingTaxOnlyForImportedForeignDividend() {
        val d = Transaction("x", 0L, TxType.DIVIDEND, "D", amount = 9.0, tax = 1.0, via = "IMPORT")
        assertEquals(1.0, BuchungenCsv.withholdingTax(d, "FR0000120271")!!, 1e-9)
        assertNull(BuchungenCsv.withholdingTax(d, "DE0007164600"))
        assertNull(BuchungenCsv.withholdingTax(d, ""))
        assertNull(BuchungenCsv.withholdingTax(d.copy(via = ""), "FR0000120271"))
        assertNull(BuchungenCsv.withholdingTax(d.copy(tax = 0.0), "FR0000120271"))
        assertNull(BuchungenCsv.withholdingTax(d.copy(type = TxType.BUY), "FR0000120271"))
    }

    // ------------------------------------------------------------ Texts

    @Test fun textsMatchInBothLanguagesAndClean() {
        assertEquals(Steuer0912Texte.keyOf(true), Steuer0912Texte.keyOf(false))
        for (k in Steuer0912Texte.keyOf(true)) {
            val de = Steuer0912Texte.text(true, k)!!
            val en = Steuer0912Texte.text(false, k)!!
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            assertFalse(k, listOf(de, en).any { ";" in it || "—" in it || "–" in it || "·" in it || "Einstand" in it })
        }
    }
}
