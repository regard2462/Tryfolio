package app.tryfolio.engine

import app.tryfolio.engine.QuellenAbweichung.SecWert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 07.12.2026: deviation mark when an import from FMP or EODHD deviates from the SEC value of the same period. Without network with invented figures.
class Fassung0712AbweichungTest {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    private fun sampleDeviation(vararg p: ImportFundamental.Periode, waehrung: String = "USD", quelle: String = "Financial Modeling Prep") =
        ImportFundamental.Fund("ABC", waehrung, quelle, p.toList())

    private fun yearFor(ende: String, vararg w: Pair<String, Double>) = ImportFundamental.Periode(dayOf(ende), true, w.toMap())
    private fun quarterOf(ende: String, vararg w: Pair<String, Double>) = ImportFundamental.Periode(dayOf(ende), false, w.toMap())

    private fun flowOf(feld: String, wert: Double, von: String, bis: String, eingereicht: String, form: String = "10-K", accn: String = "0000000000-24-000001") =
        SecWert(feld, wert, "USD", FaktQuelle(form, dayOf(von), dayOf(bis), dayOf(eingereicht), accn))

    private fun holdingOf(feld: String, wert: Double, stichtag: String, eingereicht: String, form: String = "10-K") =
        SecWert(feld, wert, "USD", FaktQuelle(form, null, dayOf(stichtag), dayOf(eingereicht), "0000000000-24-000002"))

    private val secJahr = flowOf("umsatz", 100.0, "2023-01-01", "2023-12-31", "2024-02-10")

    @Test fun thresholdFivePercent() {
        // Deviating by exactly 5 %: no mark; from 5.1 % yes, in both directions
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 105.0)), listOf(secJahr)).isEmpty())
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 95.0)), listOf(secJahr)).isEmpty())
        val hoch = QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 105.1)), listOf(secJahr)).single()
        assertEquals(5.1, hoch.prozent, 1e-9)
        assertEquals(100.0, hoch.sec, 0.0)
        assertEquals(105.1, hoch.eigen, 0.0)
        assertTrue(hoch.jahr)
        assertEquals(dayOf("2023-12-31"), hoch.ende)
        val tief = QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 94.0)), listOf(secJahr)).single()
        assertEquals(-6.0, tief.prozent, 1e-9)
    }

    @Test fun signsAndZero() {
        val dreh = QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to -50.0)), listOf(secJahr)).single()
        assertEquals(-150.0, dreh.prozent, 1e-9)
        // SEC value 0: no ratio, no mark
        val null0 = flowOf("umsatz", 0.0, "2023-01-01", "2023-12-31", "2024-02-10")
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 10.0)), listOf(null0)).isEmpty())
        // Loss against loss: percent refers to the absolute value
        val verlust = flowOf("gewinn", -200.0, "2023-01-01", "2023-12-31", "2024-02-10")
        val v = QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "gewinn" to -150.0)), listOf(verlust)).single()
        assertEquals(25.0, v.prozent, 1e-9)
    }

    @Test fun quarterVersusYearToDatePeriod() {
        // The SEC reports only 181 days (half year) for 30.06.: no partner for a quarter, no mark
        val halbjahr = flowOf("umsatz", 250.0, "2024-01-01", "2024-06-30", "2024-08-01", "10-Q")
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(quarterOf("2024-06-30", "umsatz" to 100.0)), listOf(halbjahr)).isEmpty())
        // With the quarter (91 days) alongside, the latter applies
        val q2 = flowOf("umsatz", 120.0, "2024-04-01", "2024-06-30", "2024-08-01", "10-Q")
        val a = QuellenAbweichung.compareWith(sampleDeviation(quarterOf("2024-06-30", "umsatz" to 100.0)), listOf(halbjahr, q2)).single()
        assertFalse(a.jahr)
        assertEquals(120.0, a.sec, 0.0)
        assertEquals(-100.0 / 6, a.prozent, 1e-9)
        // An annual import finds no partner in a quarter
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(yearFor("2024-06-30", "umsatz" to 100.0)), listOf(q2)).isEmpty())
    }

    @Test fun unitMustBeEqual() {
        val abw = yearFor("2023-12-31", "umsatz" to 150.0)
        assertEquals(1, QuellenAbweichung.compareWith(sampleDeviation(abw), listOf(secJahr)).size)
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(abw, waehrung = "EUR"), listOf(secJahr)).isEmpty())
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(abw, waehrung = ""), listOf(secJahr)).isEmpty())
        // SEC value in another unit does not count
        val euro = SecWert("umsatz", 100.0, "EUR", secJahr.q)
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(abw), listOf(euro)).isEmpty())
        assertEquals(1, QuellenAbweichung.compareWith(sampleDeviation(abw, waehrung = "usd"), listOf(secJahr)).size)
    }

    @Test fun onlyProvidersWithKey() {
        val abw = yearFor("2023-12-31", "umsatz" to 150.0)
        for (n in listOf("Financial Modeling Prep", "FMP", "EODHD")) assertEquals(n, 1, QuellenAbweichung.compareWith(sampleDeviation(abw, quelle = n), listOf(secJahr)).size)
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(abw, quelle = "Datei"), listOf(secJahr)).isEmpty())
        assertEquals("EODHD", QuellenAbweichung.compareWith(sampleDeviation(abw, quelle = "EODHD"), listOf(secJahr)).single().anbieter)
    }

    @Test fun restatementOfPeriod() {
        // First 100 reported, one year later 110 as comparative value (restatement). The import matches the new version: no mark
        val neu = flowOf("umsatz", 110.0, "2023-01-01", "2023-12-31", "2025-02-12", accn = "0000000000-25-000001")
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 110.0)), listOf(secJahr, neu)).isEmpty())
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 100.0)), listOf(neu, secJahr)).isEmpty())
        // The import matches neither: compared with the version filed first, the note on the restatement is included
        val a = QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 130.0)), listOf(neu, secJahr)).single()
        assertEquals(100.0, a.sec, 0.0)
        assertTrue(a.neugefasst)
        assertEquals("0000000000-24-000001", a.q.accn)
        assertEquals(QuellenAbweichung.FASSUNG, XbrlFassung.Regel.ZUERST)
        // Without a restatement no note
        assertFalse(QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 130.0)), listOf(secJahr)).single().neugefasst)
    }

    @Test fun missingPeriodWithoutMark() {
        val a = yearFor("2023-12-31", "umsatz" to 150.0)
        // No SEC figure for this field or this period
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(a), emptyList()).isEmpty())
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(a), listOf(flowOf("umsatz", 100.0, "2022-01-01", "2022-12-31", "2023-02-10"))).isEmpty())
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(a), listOf(flowOf("gewinn", 100.0, "2023-01-01", "2023-12-31", "2024-02-10"))).isEmpty())
        // Report date up to five days beside the end of the SEC period counts (EODHD names the last of the month), six does not
        val sep = flowOf("umsatz", 100.0, "2023-09-24", "2024-09-28", "2024-11-01")
        assertEquals(1, QuellenAbweichung.compareWith(sampleDeviation(yearFor("2024-09-30", "umsatz" to 150.0)), listOf(sep)).size)
        assertEquals(1, QuellenAbweichung.compareWith(sampleDeviation(yearFor("2024-10-03", "umsatz" to 150.0)), listOf(sep)).size)
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(yearFor("2024-10-04", "umsatz" to 150.0)), listOf(sep)).isEmpty())
    }

    @Test fun latestPeriodWithPartnerDecides() {
        // The newest period of the import has no partner (not yet at the SEC): the one before is compared
        val f = sampleDeviation(yearFor("2024-12-31", "umsatz" to 500.0), yearFor("2023-12-31", "umsatz" to 150.0))
        val a = QuellenAbweichung.compareWith(f, listOf(secJahr)).single()
        assertEquals(dayOf("2023-12-31"), a.ende)
        // If the latest period with a partner is fine, there is no mark, even if an older one deviated
        val sec24 = flowOf("umsatz", 500.0, "2024-01-01", "2024-12-31", "2025-02-10")
        assertTrue(QuellenAbweichung.compareWith(f, listOf(secJahr, sec24)).isEmpty())
    }

    @Test fun holdingOnReferenceDate() {
        val f = sampleDeviation(yearFor("2023-12-31", "aktiva" to 1_300.0), quarterOf("2024-03-31", "kasse" to 40.0))
        val sec = listOf(holdingOf("aktiva", 1_000.0, "2023-12-31", "2024-02-10"), holdingOf("kasse", 40.5, "2024-03-31", "2024-05-02", "10-Q"))
        val a = QuellenAbweichung.compareWith(f, sec)
        assertEquals(1, a.size)
        assertEquals("aktiva", a.single().feld)
        assertEquals(30.0, a.single().prozent, 1e-9)
        // A flow without a start day is no good for a balance item and a balance item not for a flow
        assertTrue(QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 150.0)), listOf(holdingOf("umsatz", 100.0, "2023-12-31", "2024-02-10"))).isEmpty())
    }

    @Test fun fieldsWithoutUniqueConceptAreLeftOut() {
        // EBITDA, debt and free cash flow are not in the list
        val schluessel = QuellenAbweichung.FELDER.map { it.schluessel }
        for (x in listOf("ebitda", "schulden", "fcf", "eps")) assertFalse(x, x in schluessel)
        assertTrue(schluessel.all { it in ImportFundamental.FELDER })
        val f = sampleDeviation(yearFor("2023-12-31", "ebitda" to 150.0, "eps" to 9.0))
        assertTrue(QuellenAbweichung.compareWith(f, listOf(flowOf("ebitda", 100.0, "2023-01-01", "2023-12-31", "2024-02-10"))).isEmpty())
    }

    // ------------------------------------------------------------ Reading companyfacts

    private val facts = """
        {"cik":1,"facts":{"us-gaap":{
          "Revenues":{"units":{"USD":[
            {"start":"2023-01-01","end":"2023-12-31","val":100,"accn":"0000000001-24-000001","form":"10-K","filed":"2024-02-10"},
            {"start":"2023-10-01","end":"2023-12-31","val":28,"accn":"0000000001-24-000001","form":"8-K","filed":"2024-02-10"}
          ]}},
          "RevenueFromContractWithCustomerExcludingAssessedTax":{"units":{"USD":[
            {"start":"2023-01-01","end":"2023-12-31","val":999,"accn":"0000000001-24-000001","form":"10-K","filed":"2024-02-10"},
            {"start":"2022-01-01","end":"2022-12-31","val":80,"accn":"0000000001-23-000001","form":"10-K","filed":"2023-02-10"},
            {"start":"2024-04-01","end":"2024-06-30","val":27,"accn":"0000000001-24-000009","form":"10-Q","filed":"2024-08-01"}
          ]}},
          "Assets":{"units":{"USD":[{"end":"2023-12-31","val":500,"accn":"0000000001-24-000001","form":"10-K","filed":"2024-02-10"}]}},
          "StockholdersEquity":{"units":{"EUR":[{"end":"2023-12-31","val":5,"accn":"x","form":"10-K","filed":"2024-02-10"}]}}
        }}}
    """.trimIndent()

    @Test fun secParsingTakesReportsAndConceptPriority() {
        val l = QuellenAbweichung.parseSecValues(facts)
        val umsatz = l.filter { it.feld == "umsatz" }
        // 8-K does not count; the second concept only delivers periods the first does not know (not the 999 for 2023)
        assertEquals(setOf(100.0, 80.0, 27.0), umsatz.map { it.wert }.toSet())
        assertEquals(3, umsatz.size)
        assertEquals("10-Q", umsatz.single { it.wert == 27.0 }.q.form)
        assertEquals(1, l.count { it.feld == "aktiva" })
        assertNull(l.firstOrNull { it.feld == "aktiva" }?.q?.beginn)
        // Unit EUR is not read
        assertEquals(0, l.count { it.feld == "eigenkapital" })
        assertTrue(QuellenAbweichung.parseSecValues("kein json").isEmpty())
        assertTrue(QuellenAbweichung.parseSecValues("{\"facts\":{}}").isEmpty())
    }

    @Test fun fromFileToMark() {
        val sec = QuellenAbweichung.parseSecValues(facts)
        val a = QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 120.0, "aktiva" to 505.0)), sec)
        assertEquals(1, a.size)
        val x = a.single()
        assertEquals("umsatz", x.feld)
        assertEquals(100.0, x.sec, 0.0)
        assertEquals(20.0, x.prozent, 1e-9)
        assertNotNull(x.q.addressFrom("1"))
        assertEquals("10-K", x.q.form)
    }

    @Test fun providerDetection() {
        assertTrue(QuellenAbweichung.needsProviderKey("Financial Modeling Prep"))
        assertTrue(QuellenAbweichung.needsProviderKey("EODHD"))
        assertTrue(QuellenAbweichung.needsProviderKey("FMP"))
        assertFalse(QuellenAbweichung.needsProviderKey("Datei"))
        assertFalse(QuellenAbweichung.needsProviderKey(""))
    }

    @Test fun markOnlyOnRowWithImportedValue() {
        val sec = QuellenAbweichung.parseSecValues(facts)
        val liste = QuellenAbweichung.compareWith(sampleDeviation(yearFor("2023-12-31", "umsatz" to 120.0)), sec)
        val ende = dayOf("2023-12-31")
        // Line shows the value of the import, annual page, correct report date: mark
        assertNotNull(QuellenAbweichung.rowsForDisplay(liste, "umsatz", true, ende, 120.0))
        assertNotNull(QuellenAbweichung.rowsForDisplay(liste, "umsatz", true, ende + 3, 120.4))
        // The page reconciled the value with the annual statement and shows a different figure: no mark
        assertNull(QuellenAbweichung.rowsForDisplay(liste, "umsatz", true, ende, 101.0))
        // Quarterly page, other field, other report date: no mark
        assertNull(QuellenAbweichung.rowsForDisplay(liste, "umsatz", false, ende, 120.0))
        assertNull(QuellenAbweichung.rowsForDisplay(liste, "gewinn", true, ende, 120.0))
        assertNull(QuellenAbweichung.rowsForDisplay(liste, "umsatz", true, ende - 40, 120.0))
    }
}
