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
import app.tryfolio.engine.ReportReading.Weight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReportReadingTest {
    private val today = LocalDate.parse("2026-12-22")
    private fun of(s: ReportReading.Sources) = ReportReading.findings(s, today)
    private fun keys(s: ReportReading.Sources) = of(s).map { it.key }
    private fun filing(art: AchtK.Art, day: String, role: AchtK.Rolle = AchtK.Rolle.KEINE) = AchtK.Warnzeichen(art, day, role, "a", "b")
    private fun year(y: Int, ceo: Double?, stock: Double?) = Verguetung.Jahr(y, ceo, null, null, stock)
    private fun customers(vararg p: SecBericht.Posten) = ReportReading.Sources(report = SecBericht.Auswertung(kunden = p.toList()))
    private fun risks(status: RisikoVergleich.Status, new: List<String> = emptyList()) = RisikoVergleich.Ergebnis(status.ordinal, neu = new)

    @Test fun withoutSourcesNothingIsClaimed() = assertEquals(emptyList<String>(), keys(ReportReading.Sources()))

    @Test fun onlyRecentChangesAtTheTopCount() {
        val f = AchtK.Art.FUEHRUNG
        assertEquals(listOf("leaves.CEO"), keys(ReportReading.Sources(filings = listOf(filing(f, "2026-03-01", AchtK.Rolle.CEO), filing(f, "2025-01-01", AchtK.Rolle.CFO)))))
        assertEquals(emptyList<String>(), keys(ReportReading.Sources(filings = listOf(filing(f, "2025-12-01", AchtK.Rolle.CEO), filing(f, "2026-12-01", AchtK.Rolle.UNBEKANNT)))))
        assertEquals(listOf("cancelled"), keys(ReportReading.Sources(filings = listOf(filing(AchtK.Art.KUENDIGUNG, "2026-06-01")))))
    }

    @Test fun payStandsOutOnlyAgainstAFallingStock() {
        fun key(before: Double?, now: Double, stock: Double?) = of(ReportReading.Sources(pay = Verguetung.Ergebnis(listOfNotNull(before?.let { year(2024, it, 5.0) }, year(2025, now, stock))))).single()
        assertEquals("pay.against" to Weight.ALERT, key(10e6, 13e6, -20.0).let { it.key to it.weight })
        assertEquals("pay.both" to Weight.NOTE, key(10e6, 13e6, 20.0).let { it.key to it.weight })
        assertEquals("pay.both", key(10e6, 11e6, -20.0).key)
        assertEquals("pay", key(null, 13e6, -20.0).key)
        // A gap in the years is not a previous year
        assertEquals("pay", of(ReportReading.Sources(pay = Verguetung.Ergebnis(listOf(year(2022, 5e6, 1.0), year(2025, 13e6, -20.0))))).single().key)
    }

    @Test fun oneCustomerCountsAGroupDoesNot() {
        val large = of(customers(SecBericht.Posten("Customer A", 0.31, k = 1, nr = "A"), SecBericht.Posten("Customer B", 0.12, k = 1, nr = "B"))).single()
        assertEquals(Weight.ALERT, large.weight)
        assertEquals(31.0, large.values.single() as Double, 1e-9)
        assertEquals(Weight.NOTE, of(customers(SecBericht.Posten("Customer A", 0.12, k = 1))).single().weight)
        assertEquals(emptyList<String>(), keys(customers(SecBericht.Posten("Five customers", 0.6, k = 2, nr = "5"), SecBericht.Posten("Customer A", 0.05, k = 1))))
    }

    @Test fun shrinkingBacklogStandsOut() {
        fun p(v: Double) = Auftragsbestand.Punkt("", "2026-09-30", v, "10-Q", "")
        fun weight(before: Double) = of(ReportReading.Sources(backlog = Auftragsbestand.Ergebnis(p(80.0), emptyList(), p(before), null, null))).single().weight
        assertEquals(Weight.ALERT, weight(100.0))
        assertEquals(Weight.NOTE, weight(75.0))
    }

    @Test fun risksComeFromTheComparisonOrFromTheReport() {
        val text = BerichtText.Firmentext("10-K", "2026-02-01", risiken = listOf("a", "b", "c", "d"))
        val new = of(ReportReading.Sources(text = text, risks = risks(RisikoVergleich.Status.OK, listOf("n1", "n2", "n3", "n4")))).single()
        assertEquals("new.n", new.key); assertEquals(4, new.values.single()); assertEquals(3, new.quotes.size)
        assertEquals(listOf("same", "first"), keys(ReportReading.Sources(text = text, risks = risks(RisikoVergleich.Status.OK))))
        assertEquals(listOf("new.1"), keys(ReportReading.Sources(risks = risks(RisikoVergleich.Status.OK, listOf("n1")))))
        assertEquals(listOf("new.all"), keys(ReportReading.Sources(risks = risks(RisikoVergleich.Status.OK, listOf("n1", "n2")))))
        // Without a reliable comparison nothing is said about last year
        assertEquals(listOf("first"), keys(ReportReading.Sources(text = text, risks = risks(RisikoVergleich.Status.NICHT_VERGLEICHBAR))))
        assertEquals(listOf("doubt", "weakness", "first"), keys(ReportReading.Sources(text = text, findings = Jahresbericht.Befund(zweifel = true, schwaeche = true))))
    }

    @Test fun whatStandsOutComesFirstWithinATopic() {
        val s = ReportReading.Sources(insiderShare = 4.0, filings = listOf(filing(AchtK.Art.FUEHRUNG, "2026-10-01", AchtK.Rolle.CEO)), text = BerichtText.Firmentext("10-K", "", geschaeft = listOf("We sell.")))
        assertEquals(listOf(Topic.PRODUCT to "business", Topic.MANAGEMENT to "leaves.CEO", Topic.MANAGEMENT to "stake"), of(s).map { it.topic to it.key })
    }

    @Test fun aNewReportOpensTheTopicsAgain() {
        val one = OwnChecks.toggle(emptyMap(), "NVDA", Topic.RISKS, true, "2026-05-01", "2026-02-20")
        assertEquals(setOf(Topic.RISKS), OwnChecks.valid(one["NVDA"].orEmpty(), "2026-02-20"))
        assertEquals(setOf(Topic.RISKS), OwnChecks.valid(one["NVDA"].orEmpty(), ""))
        assertEquals(emptySet<Topic>(), OwnChecks.valid(one["NVDA"].orEmpty(), "2027-02-20"))
        assertTrue(OwnChecks.toggle(one, "NVDA", Topic.RISKS, false, "2026-05-02", "").isEmpty())
        val later = OwnChecks.toggle(emptyMap(), "NVDA", Topic.RISKS, true, "2027-03-01", "2027-02-20")
        assertEquals("2027-03-01", OwnChecks.merge(one, later)["NVDA"]!!.single().day)
        assertEquals("2027-03-01", OwnChecks.merge(later, one)["NVDA"]!!.single().day)
    }

    @Test fun bothLanguagesHaveTheSameTexts() {
        assertEquals(ReportReadingTexts.keys(true), ReportReadingTexts.keys(false))
        for (g in listOf(true, false)) for (t in Topic.entries) for (p in listOf("t.", "q.")) assertTrue(ReportReadingTexts.text(g, p + t.name).isNotBlank())
        for (k in ReportReadingTexts.keys(true)) {
            fun marks(g: Boolean) = Regex("\\{\\d}").findAll(ReportReadingTexts.text(g, k)).map { it.value }.toSet()
            assertEquals(k, marks(true), marks(false))
        }
    }
}
