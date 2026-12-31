package app.tryfolio.engine

import app.tryfolio.market.Ausblick
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecBericht
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 26: block "Was zuletzt passiert ist" (what happened recently) (quarter, outlook against expectation, price reaction, news), customer
// concentration, leadership change in headlines.
class Fassung081R26BerichtAktuellTest {

    private val tag = 86_400_000L

    private fun ms(iso: String) = ExportAktuell.epochDayFromIso(iso)!! * tag + 14 * 3_600_000L

    @Test fun dateAsDaySince1970() {
        assertEquals(0L, ExportAktuell.epochDayFromIso("1970-01-01"))
        assertEquals(1L, ExportAktuell.epochDayFromIso("1970-01-02"))
        assertEquals(11017L, ExportAktuell.epochDayFromIso("2000-03-01"))
        assertNull(ExportAktuell.epochDayFromIso("2026-13-01"))
        assertNull(ExportAktuell.epochDayFromIso("kein Datum"))
    }

    @Test fun revenueFromTheOutlookSentence() {
        assertEquals(130.0e9, ExportAktuell.outlookRevenue(listOf("Revenue is expected to be $130.0 billion, plus or minus 3%."))!!, 1.0)
        assertEquals(1.25e9, ExportAktuell.outlookRevenue(listOf("Net sales are expected to be $1,250 million for the quarter."))!!, 1.0)
        assertEquals(2.5e9, ExportAktuell.outlookRevenue(listOf("Gross margin is expected to be 74.8% and 75.0%.", "Total revenue is guided to $2.5 billion."))!!, 1.0)
        assertNull(ExportAktuell.outlookRevenue(listOf("Operating expenses are expected to be $5.0 billion.")))
        // full year does not count, the quarter after it does
        assertNull(ExportAktuell.outlookRevenue(listOf("Full-year revenue is expected to be $500.0 billion.")))
        assertEquals(130.0e9, ExportAktuell.outlookRevenue(listOf("For fiscal 2027, revenue is expected to be $500 billion.", "Fourth quarter revenue is expected to be $130.0 billion."))!!, 1.0)
        assertEquals(130.0e9, ExportAktuell.outlookRevenue(listOf("For the fourth quarter of fiscal 2027, revenue is expected to be $130.0 billion."))!!, 1.0)
        // range: the midpoint, even if the first unit is missing; ambiguous amounts do not count
        assertEquals(130.0e9, ExportAktuell.outlookRevenue(listOf("Revenue is expected to be between $128 billion and $132 billion."))!!, 1.0)
        assertEquals(130.0e9, ExportAktuell.outlookRevenue(listOf("Revenue is expected to be $128 to $132 billion."))!!, 1.0)
        assertNull(ExportAktuell.outlookRevenue(listOf("Revenue is expected to be $128 billion, $130 billion or $132 billion.")))
        assertNull(ExportAktuell.outlookRevenue(emptyList()))
    }

    @Test fun priceSinceReportUsesCloseBeforeReportDate() {
        val kurve = listOf(100.0, 100.0, 90.0, 80.0)
        val zeit = listOf(ms("2026-11-12"), ms("2026-11-14"), ms("2026-11-17"), ms("2026-11-18"))
        val r = ExportAktuell.priceSince(kurve, zeit, "2026-11-17")!!
        assertEquals(-0.2, r.aenderung, 1e-9)
        assertEquals(100.0, r.refKurs, 1e-9)
        assertEquals(ExportAktuell.epochDayFromIso("2026-11-14")!!, r.refTag)
        assertEquals(ExportAktuell.epochDayFromIso("2026-11-18")!!, r.letzterTag)
        // filing after the last price day, or no price day before it: no reaction
        assertNull(ExportAktuell.priceSince(kurve, zeit, "2026-11-20"))
        assertNull(ExportAktuell.priceSince(kurve, zeit, "2026-11-10"))
        assertNull(ExportAktuell.priceSince(kurve, zeit.dropLast(1), "2026-11-17"))
        assertNull(ExportAktuell.priceSince(kurve, zeit, "unlesbar"))
    }

    @Test fun topNewsByTopicWeightThenRecency() {
        val jetzt = ms("2026-11-22")
        fun m(titel: String, vor: Int) = ExportHilfen.Meldung(titel, "Quelle", jetzt - vor * tag)
        val liste = listOf(
            m("Analyst downgrades Acme stock", 2), m("Acme feiert Firmenjubilaeum", 1), m("SEC investigation into Acme accounting", 3),
            m("Acme issues profit warning", 40),
        )
        val w = ExportAktuell.mostImportant(liste, jetzt)
        assertEquals(listOf("Analyst downgrades Acme stock", "SEC investigation into Acme accounting"), w.map { it.titel })
        // without topics recency counts, items older than 30 days are out
        val neutral = listOf(m("Eins", 5), m("Zwei", 1), m("Drei", 31))
        assertEquals(listOf("Zwei", "Eins"), ExportAktuell.mostImportant(neutral, jetzt).map { it.titel })
        assertTrue(ExportAktuell.mostImportant(listOf(m("Alt", 90)), jetzt).isEmpty())
    }

    @Test fun quarterNameAndLatest() {
        assertEquals("3. Quartal 2025", ExportAktuell.quarterName("3Q2025", true))
        assertEquals("Q3 2025", ExportAktuell.quarterName("3Q2025", false))
        assertEquals("Quartal bis 30.09.2025", ExportAktuell.quarterName("2025-09-30", true))
        assertEquals("quarter ended 30 Sep 2025", ExportAktuell.quarterName("2025-09-30", false))
        val liste = listOf(MarketApi.FinPeriod("3Q2025", 0L, 57.0, 31.0), MarketApi.FinPeriod("2Q2025", 0L, 46.0, 26.0), MarketApi.FinPeriod("4Q2024", 0L, 39.0, 22.0))
        assertEquals("3Q2025", ExportAktuell.latestQuarter(liste)!!.label)
        assertNull(ExportAktuell.latestQuarter(listOf(MarketApi.FinPeriod("3Q2025", 0L, 0.0, 0.0))))
    }

    private fun inputFor(kurs: List<Double> = listOf(100.0, 100.0, 90.0, 80.0), erwartung: Double? = 125.0e9, news: List<ExportHilfen.Meldung> = emptyList()) = ExportAktuell.Eingabe(
        quartal = MarketApi.FinPeriod("3Q2026", 0L, 57.0e9, 31.9e9), umsatzWachstum = 62.0, gewinnWachstum = -4.0, waehrung = "USD",
        ausblick = Ausblick.Fund("2026-11-17", listOf("Revenue is expected to be $130.0 billion, plus or minus 3%.")), erwartung = erwartung,
        kurs = kurs, kursZeit = listOf(ms("2026-11-12"), ms("2026-11-14"), ms("2026-11-17"), ms("2026-11-18")).take(kurs.size), kursWaehrung = "USD",
        nachrichten = news, jetztMs = ms("2026-11-22"), abruf = "22.11.2026",
    )

    @Test fun blockWithQuarterOutlookAgainstExpectationAndPriceReaction() {
        val a = ExportAktuell.calculate(inputFor(), true)!!
        assertEquals("Umsatz, 3. Quartal 2026", a.zeilen[0].first)
        assertEquals("57,00 Mrd. USD, +62 % zum Vorjahresquartal", a.zeilen[0].second)
        assertEquals("Nettogewinn, 3. Quartal 2026", a.zeilen[1].first)
        assertEquals("31,90 Mrd. USD, -4 % zum Vorjahresquartal", a.zeilen[1].second)
        assertTrue(a.absaetze.any { it.contains("130,00 Mrd. USD") && it.contains("125,00 Mrd. USD") && it.contains("+4 %") })
        assertTrue(a.absaetze.any { it.contains("17.11.2026") && it.contains("-20 %") && it.contains("14.11.2026") })
        assertTrue(a.quellen.contains("Datenanbieter") && a.quellen.contains("17.11.2026"))
        val e = ExportAktuell.calculate(inputFor(), false)!!
        assertEquals("Revenue, Q3 2026", e.zeilen[0].first)
        assertTrue(e.zeilen[0].second.contains("vs same quarter a year earlier"))
        assertTrue(e.absaetze.any { it.contains("22 Nov") || it.contains("17 Nov 2026") })
    }

    @Test fun missingPartsDroppedWithoutExpectationPriceAndGrowth() {
        val ohneErw = ExportAktuell.calculate(inputFor(erwartung = null), true)!!
        assertFalse(ohneErw.absaetze.any { it.contains("Analystenerwartung") })
        // if outlook and expectation deviate by more than half, no comparison is shown
        assertFalse(ExportAktuell.calculate(inputFor(erwartung = 10.0e9), true)!!.absaetze.any { it.contains("Analystenerwartung") })
        assertFalse(ExportAktuell.calculate(inputFor(erwartung = 400.0e9), true)!!.absaetze.any { it.contains("Analystenerwartung") })
        val nurWachstum = ExportAktuell.calculate(
            ExportAktuell.Eingabe(null, 12.0, null, "USD", null, null, emptyList(), emptyList(), "USD", emptyList(), 0L, "22.11.2026"), true,
        )!!
        assertEquals(1, nurWachstum.zeilen.size)
        assertEquals("Umsatz im jüngsten Quartal", nurWachstum.zeilen[0].first)
        assertNull(ExportAktuell.calculate(ExportAktuell.Eingabe(null, null, null, "USD", null, null, emptyList(), emptyList(), "USD", emptyList(), 0L, "x"), true))
    }

    private fun studyAnalysis(vararg k: SecBericht.Posten) = SecBericht.Auswertung(form = "10-K", jahr = 2026, kunden = k.toList())

    @Test fun customerSentenceWithAndWithoutTenPercent() {
        val zwei = studyAnalysis(SecBericht.Posten("Customer B", 0.15, k = 1, nr = "B"), SecBericht.Posten("Customer A", 0.22, k = 1, nr = "A"))
        val de = ExportAktuell.customerSentence(zwei, true)!!
        assertTrue(de, de.contains("Jahresbericht 2026") && de.contains("2 Kunden mit mehr als 10 % des Umsatzes"))
        assertTrue(de, de.contains("Großkunde A 22 %, Großkunde B 15 %"))
        assertTrue(de, de.endsWith("Zusammen 37 % des Umsatzes."))
        val en = ExportAktuell.customerSentence(zwei, false)!!
        assertTrue(en, en.contains("2 customers with more than 10% of revenue") && en.contains("Customer A 22%, Customer B 15%"))
        // a share below 10 %: no "more than 10 %"
        val klein = ExportAktuell.customerSentence(studyAnalysis(SecBericht.Posten("Customer A", 0.08, k = 1, nr = "A")), true)!!
        assertFalse(klein, klein.contains("mehr als 10"))
        assertTrue(klein, klein.contains("8,0 %"))
        // group of customers, no sum
        val gruppe = ExportAktuell.customerSentence(studyAnalysis(SecBericht.Posten("Two Customers", 0.4, k = 2, nr = "2")), true)!!
        assertTrue(gruppe, gruppe.contains("Gruppe aus 2 Kunden 40 %") && !gruppe.contains("Zusammen"))
        // without data no sentence
        assertNull(ExportAktuell.customerSentence(studyAnalysis(), true))
        assertNull(ExportAktuell.customerSentence(studyAnalysis(SecBericht.Posten("Customer X", 0.0, k = 1, nr = "X")), true))
        assertNotNull(de)
    }

    @Test fun calculationOfTheEarningsValue() {
        val plus = ExportHilfen.earningsValueCalculation(3.78, 8.0, 49.72, "USD", true)!!
        assertEquals(
            "Ertragswert ohne Wachstum: Gewinn je Aktie 3,78 USD geteilt durch Kapitalkosten 8 % ergibt 47,25 USD. Dazu kommen Kasse minus Finanzschulden von 2,47 USD je Aktie, zusammen 49,72 USD.", plus,
        )
        val minus = ExportHilfen.earningsValueCalculation(3.78, 8.0, 40.0, "USD", false)!!
        assertTrue(minus, minus.contains("gives 47.25 USD") && minus.contains("Financial debt above cash takes off 7.25 USD per share, leaving 40.00 USD"))
        assertNull(ExportHilfen.earningsValueCalculation(3.78, 0.0, 49.72, "USD", true))
    }

    @Test fun leadershipChangeInHeadlines() {
        for (t in listOf(
            "Nvidia: Wie KI-Memes den Ex-Chef Jensen Huang zum Gespött machen", "Acme CEO steps down after ten years", "Acme names new CEO", "Rücktritt des Vorstandschefs bei Acme",
            "Former CEO of Acme sells shares", "Acme CFO resigns", "Acme: Neuer Vorstandschef steht fest", "Board names interim CEO at Acme",
        )) assertTrue(t, ExportHilfen.isLeadershipChange(t))
        for (t in listOf(
            "Acme announces layoffs of 500 workers", "Acme CEO says growth continues", "Stellenabbau bei Acme", "Acme beats earnings estimates", "Index-Chef lobt Acme-Zahlen",
            "Analyst downgrades Acme",
        )) assertFalse(t, ExportHilfen.isLeadershipChange(t))
    }
}
