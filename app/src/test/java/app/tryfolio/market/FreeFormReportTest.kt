package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

// Wording and layout of real reports: form 20-F of SAP, Toyota and Novartis, 10-K of Intel without item headings
class FreeFormReportTest {
    private val filler = "This would have consequences for our business in many of the countries in which we operate, and the measures we have taken against it are described in the chapters that follow, in the order of their weight for the group as a whole."
    private fun risks(vararg lines: String) = FreeFormReport.read((listOf("Risk Factors") + lines.flatMap { listOf(it, filler) }).joinToString("\n")).risks
    private fun competition(s: String) = FreeFormReport.read(s).competition

    @Test fun headingsWithExplanationAreRisks() {
        val found = risks(
            "Our operations and financial results are subject to various risks and uncertainties, including those described below, that could adversely affect our business.",
            "We are in a highly competitive and rapidly changing industry.",
            "Changes in product demand and margins can adversely affect our financial results.",
            "We are subject to increasing and evolving cybersecurity threats and privacy risks.",
        )
        assertEquals(listOf("We are in a highly competitive and rapidly changing industry.", "Changes in product demand and margins can adversely affect our financial results.", "We are subject to increasing and evolving cybersecurity threats and privacy risks."), found)
    }

    @Test fun aTitleBeforeTheRiskIsDropped() {
        val found = risks(
            "Sales and Services: Sales and implementation of software and services are subject to several significant risks sometimes beyond our direct control.",
            "Partner Ecosystem: If we are unable to scale and maintain our partner network, demand for our products may not grow as expected.",
            "Data Protection: Non-compliance with complex and conflicting data protection laws could lead to fines and to the loss of customers.",
        )
        assertEquals(3, found.size)
        assertEquals("If we are unable to scale and maintain our partner network, demand for our products may not grow as expected.", found[1])
    }

    @Test fun labelledRiskDescriptionsCount() {
        val text = listOf("Pricing and reimbursement pressure, including access to healthcare", "Concentration among our key customers", "Challenges posed by evolving legal and regulatory requirements")
            .joinToString("\n", "3.D Risk factors\n") { "Risk description\n$it\nContext and potential impact\n$filler" }
        assertEquals(3, FreeFormReport.read(text).risks.size)
    }

    @Test fun withoutAChapterOrWithTooFewNothingIsClaimed() {
        assertEquals(emptyList<String>(), risks("Changes in product demand and margins can adversely affect our financial results."))
        assertEquals(emptyList<String>(), FreeFormReport.read("Changes in product demand can adversely affect our financial results.\n$filler").risks)
    }

    @Test fun competitionIsAboutCustomers() {
        assertEquals("We compete with other foundry service providers, as well as a number of integrated device manufacturers.", competition("The industry grew. We compete with other foundry service providers, as well as a number of integrated device manufacturers."))
        assertEquals("", competition("Externally there is intense competition for well-qualified individuals, as the supply of people with certain skills may be limited."))
        assertEquals("", competition("We face competition from other companies for acquisitions, which may raise the prices we have to pay for them."))
    }

    @Test fun brokenLinesAreJoined() =
        assertEquals("We compete with other global engine manufacturers in sales of commercial and defense engines.", competition("We compete with other global engine manufacturers in\nsales of commercial and defense engines."))

    @Test fun theChiefExecutiveComesFromTheOfficers() {
        fun chief(vararg p: Pair<String, String>) = MarketApi.chiefFrom(Json.parseToJsonElement(p.joinToString(",", "{\"companyOfficers\":[", "]}") { "{\"name\":\"${it.first}\",\"title\":\"${it.second}\"}" }).jsonObject)
        assertEquals("Christian Klein", chief("Mr. Dominik  Asam" to "CFO & Member of the Executive Board", "Mr. Christian  Klein" to "CEO & Member of Executive Board"))
        assertEquals("Roland Busch", chief("Dr. Roland  Busch" to "President, CEO & Chairman of the Managing Board"))
        assertEquals("", chief("Ms. A B" to "CEO of Mobility", "Mr. C D" to "Former Chief Executive Officer"))
        assertEquals("", MarketApi.chiefFrom(null))
    }
}
