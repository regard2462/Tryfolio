package app.tryfolio.engine

import app.tryfolio.i18n.ReportReadingTexts
import app.tryfolio.market.AchtK
import app.tryfolio.market.Auftragsbestand
import app.tryfolio.market.BerichtText
import app.tryfolio.market.Jahresbericht
import app.tryfolio.market.RisikoVergleich
import app.tryfolio.market.SecBericht
import app.tryfolio.market.Verguetung
import app.tryfolio.engine.ReportReading.Topic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReportReadingTest {
    private val today = LocalDate.parse("2026-12-22")
    private val none = ReportReading.Profile()
    private fun of(s: ReportReading.Sources, p: ReportReading.Profile = none) = ReportReading.sections(s, p, today).flatMap { it.facts }
    private fun section(t: Topic, s: ReportReading.Sources, p: ReportReading.Profile = none) = ReportReading.sections(s, p, today).single { it.topic == t }
    private fun keys(s: ReportReading.Sources) = of(s).map { it.key }
    private fun filing(art: AchtK.Art, day: String, role: AchtK.Rolle = AchtK.Rolle.KEINE) = AchtK.Warnzeichen(art, day, role, "a", "b")
    private fun year(y: Int, ceo: Double?, stock: Double?) = Verguetung.Jahr(y, ceo, null, null, stock)
    private fun customers(vararg p: SecBericht.Posten) = ReportReading.Sources(report = SecBericht.Auswertung(kunden = p.toList()))
    private fun risks(status: RisikoVergleich.Status, new: List<String> = emptyList()) = RisikoVergleich.Ergebnis(status.ordinal, neu = new)

    @Test fun withoutSourcesNothingIsClaimed() = assertTrue(ReportReading.sections(ReportReading.Sources(), none, today).all { it.empty })

    @Test fun onlyRecentChangesAtTheTopCount() {
        val f = AchtK.Art.FUEHRUNG
        assertEquals(listOf("leaves.CEO"), keys(ReportReading.Sources(filings = listOf(filing(f, "2026-03-01", AchtK.Rolle.CEO), filing(f, "2025-01-01", AchtK.Rolle.CFO)))))
        assertEquals(emptyList<String>(), keys(ReportReading.Sources(filings = listOf(filing(f, "2025-12-01", AchtK.Rolle.CEO), filing(f, "2026-12-01", AchtK.Rolle.UNBEKANNT)))))
        assertEquals(listOf("cancelled"), keys(ReportReading.Sources(filings = listOf(filing(AchtK.Art.KUENDIGUNG, "2026-06-01")))))
    }

    @Test fun payStandsOutOnlyAgainstAFallingStock() {
        fun facts(before: Double?, now: Double, stock: Double?) = of(ReportReading.Sources(pay = Verguetung.Ergebnis(listOfNotNull(before?.let { year(2024, it, 5.0) }, year(2025, now, stock)))))
        val against = facts(10e6, 13e6, -20.0)
        assertEquals(listOf("pay" to false, "pay.stock" to true), against.map { it.key to it.alert })
        assertEquals(30.0, against[0].values[2] as Double, 1e-9)
        assertEquals(listOf("pay"), facts(10e6, 13e6, 20.0).map { it.key })
        assertEquals(listOf("pay"), facts(10e6, 11e6, -20.0).map { it.key })
        assertEquals(2, facts(null, 13e6, -20.0).single().values.size)
        // A gap in the years is not a previous year
        assertEquals(2, of(ReportReading.Sources(pay = Verguetung.Ergebnis(listOf(year(2022, 5e6, 1.0), year(2025, 13e6, -20.0))))).single().values.size)
    }

    @Test fun oneCustomerAndAGroupAreKeptApart() {
        val large = of(customers(SecBericht.Posten("Customer A", 0.31, k = 1, nr = "A"), SecBericht.Posten("Customer B", 0.12, k = 1, nr = "B"))).single()
        assertTrue(large.alert)
        assertEquals(31.0, large.values.single() as Double, 1e-9)
        assertFalse(of(customers(SecBericht.Posten("Customer A", 0.12, k = 1))).single().alert)
        // A group is named as a group and never as one customer
        assertEquals(listOf("customers"), keys(customers(SecBericht.Posten("Five customers", 0.6, k = 2, nr = "5"), SecBericht.Posten("Customer A", 0.05, k = 1))))
        val named = of(customers(SecBericht.Posten("Three Largest Customers", 0.43, k = 2, nr = "3"), SecBericht.Posten("Dell Inc", 0.19), SecBericht.Posten("HP Inc.", 0.12)))
        assertEquals(listOf("customer", "customers"), named.map { it.key })
        assertEquals("Dell Inc", named[0].values[1])
    }

    @Test fun aCustomerNamedOnlyInTheTextCounts() {
        assertEquals(22.0, of(ReportReading.Sources(findings = Jahresbericht.Befund(kunde = 22))).single().values.single() as Double, 1e-9)
        fun share(t: String) = Jahresbericht.largestCustomer(t, 2026)
        assertEquals(22, share("For fiscal year 2026, sales to one direct customer represented 22% of total revenue and sales to another direct customer represented 14% of total revenue, all of which were primarily attributable to the Compute & Networking segment."))
        // An old year, a group of customers, receivables and the revenue of one segment are not the answer
        assertEquals(0, share("For fiscal year 2024, sales to one direct customer represented 13% of total revenue."))
        assertEquals(0, share("In 2026, our ten largest customers accounted for 40% of total revenue in the year."))
        assertEquals(0, share("As of January 2026, one customer accounted for 25% of accounts receivable, a large balance."))
        assertEquals(0, share("In 2026, one customer accounted for 45% of revenues in our Defense segment, as in the year before."))
    }

    // Wording of a filing of December 2026: only pay is decided, the departure it mentions was reported in November
    @Test fun aFilingAboutPayIsNoDeparture() {
        val head = "Item 5.02. Departure of Directors or Certain Officers; Election of Directors; Compensatory Arrangements of Certain Officers. "
        val gone = "John Doe, the Company's President and Chief Executive Officer, resigned on November 11, 2026. "
        assertEquals(AchtK.Rolle.KEINE, AchtK.parseRole("<p>$head(e) On December 7, 2026, the Committee approved changes. $gone</p>"))
        assertEquals(AchtK.Rolle.CEO, AchtK.parseRole("<p>$head(b) $gone(e) He receives no severance.</p>"))
        assertEquals(AchtK.Rolle.CEO, AchtK.parseRole("<p>$head$gone</p>"))
    }

    @Test fun shrinkingBacklogStandsOut() {
        fun p(v: Double) = Auftragsbestand.Punkt("", "2026-09-30", v, "10-Q", "")
        fun alert(before: Double) = of(ReportReading.Sources(backlog = Auftragsbestand.Ergebnis(p(80.0), emptyList(), p(before), null, null))).single().alert
        assertTrue(alert(100.0))
        assertFalse(alert(75.0))
    }

    @Test fun risksComeFromTheComparisonOrFromTheReport() {
        val text = BerichtText.Firmentext("10-K", "2026-02-01", risiken = listOf("a", "b", "c", "d"))
        fun quotes(s: ReportReading.Sources) = section(Topic.RISKS, s).let { it.new to it.quotes.map { q -> q.text } }
        assertEquals(true to listOf("n1", "n2"), quotes(ReportReading.Sources(text = text, risks = risks(RisikoVergleich.Status.OK, listOf("n1", "n2")))))
        assertEquals(false to listOf("a", "b", "c", "d"), quotes(ReportReading.Sources(text = text, risks = risks(RisikoVergleich.Status.OK))))
        // Without a reliable comparison nothing is said about last year
        assertEquals(false, quotes(ReportReading.Sources(text = text, risks = risks(RisikoVergleich.Status.NICHT_VERGLEICHBAR, listOf("n1")))).first)
        // A report without recognized chapters: the risks found in the free text
        assertEquals(false to listOf("x"), quotes(ReportReading.Sources(findings = Jahresbericht.Befund(risiken = listOf("x")))))
        assertEquals(listOf("doubt", "weakness"), keys(ReportReading.Sources(text = text, findings = Jahresbericht.Befund(zweifel = true, schwaeche = true))))
    }

    @Test fun theProfileFillsOnlyWhatTheReportLeavesOpen() {
        val p = ReportReading.Profile("Test AG makes pumps for ships and factories. It was founded in 1901.", false, "Kim Doe", 4.0)
        assertEquals(listOf("Test AG makes pumps for ships and factories." to "from.profile"), section(Topic.PRODUCT, ReportReading.Sources(), p).quotes.map { it.text to it.origin })
        val own = ReportReading.Sources(text = BerichtText.Firmentext("10-K", "", geschaeft = listOf("We sell pumps.")), findings = Jahresbericht.Befund(wettbewerb = "We compete with many."))
        assertEquals(listOf("We sell pumps." to "", "We compete with many." to ""), section(Topic.PRODUCT, own, p).quotes.map { it.text to it.origin })
        val s = ReportReading.Sources(filings = listOf(filing(AchtK.Art.FUEHRUNG, "2026-10-01", AchtK.Rolle.CEO)))
        assertEquals(listOf("leaves.CEO", "chief", "stake"), section(Topic.MANAGEMENT, s, p).facts.map { it.key })
    }

    @Test fun bothLanguagesHaveTheSameTexts() {
        assertEquals(ReportReadingTexts.keys(true), ReportReadingTexts.keys(false))
        for (g in listOf(true, false)) for (t in Topic.entries) assertTrue(ReportReadingTexts.text(g, "t." + t.name).isNotBlank())
        for (k in ReportReadingTexts.keys(true)) {
            fun marks(g: Boolean) = Regex("\\{\\d}").findAll(ReportReadingTexts.text(g, k)).map { it.value }.toSet()
            assertEquals(k, marks(true), marks(false))
        }
    }
}
