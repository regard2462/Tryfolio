package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Round 26: excerpt from the text of a 10-K (business model, segments, competitors, risk headings) with small text samples.
class Fassung081R26BerichtTextTest {

    private val fuell = "Widgets are sold through distributors and direct channels around the world. ".repeat(8)

    private fun p(text: String) = "<div>$text</div>"
    private fun boldText(text: String) = "<div><span style=\"font-weight:700\">$text</span></div>"
    private fun riskOf(titel: String) = "<div><span style=\"font-weight:700\">$titel</span><span> $fuell</span></div>"

    private fun reportOf(risiken: List<String>): String = buildString {
        append("<html><body><ix:header><div>Hidden Entity Text Item 1A. Risk Factors</div></ix:header>")
        append(p("Table of Contents"))
        append("<table><tr><td>Item 1.</td><td>Business</td><td>4</td></tr><tr><td>Item 1A.</td><td>Risk Factors</td><td>12</td></tr>")
        append("<tr><td>Item 1B.</td><td>Unresolved Staff Comments</td><td>20</td></tr></table>")
        append(boldText("Item 1. Business"))
        append(p("This Annual Report on Form 10-K contains forward-looking statements that involve risks and uncertainties, and our actual results could differ materially from those expectations."))
        append(boldText("Overview"))
        append(p("Acme designs and sells widgets to enterprises and consumers worldwide. The company was formed by Beta Inc. In 1999 it began selling widgets. Revenue comes from product sales, subscriptions and services. A fourth sentence follows here."))
        append(p(fuell))
        append(p("Our Compute &amp; Networking segment includes our data center platforms, networking products and software. Our Graphics segment includes gaming chips and design tools."))
        append(p(fuell))
        append(boldText("Competition"))
        append(p("The market for our products is intensely competitive. Our competitors include suppliers of hardware and software for chips, such as AMD, Broadcom, Intel, and Qualcomm; and large cloud services providers with internal design teams."))
        append(boldText("Intellectual Property"))
        append(p(fuell))
        append(boldText("Item 1A. Risk Factors"))
        append(boldText("Risks Related to Our Business"))
        for (r in risiken) append(riskOf(r))
        append(boldText("Item 1B. Unresolved Staff Comments"))
        append(p("None."))
        append("</body></html>")
    }

    private val drei = listOf(
        "Export controls could limit our sales to China and other markets.",
        "Our results depend on a small number of customers for most of our revenue.",
        "We rely on third parties for the supply and manufacturing of our products.",
    )

    @Test fun businessModelTakesDescriptiveParagraphWithoutCaveat() {
        val f = BerichtText.excerptOf(reportOf(drei), "10-K", "2026-02-26")
        assertNotNull(f)
        val g = f!!.geschaeft
        assertEquals(3, g.size)
        assertTrue(g[0].startsWith("Acme designs and sells widgets"))
        // A period after an abbreviation does not end a sentence
        assertTrue(g[1].contains("Beta Inc. In 1999"))
        assertFalse(g.joinToString(" ").contains("forward-looking"))
    }

    @Test fun tableOfContentsAndHiddenHeaderDoNotCount() {
        val z = BerichtText.linesFor(reportOf(drei)).map { BerichtText.Z(it) }
        assertFalse(z.any { it.klar.contains("Hidden Entity") })
        // The table of contents is in one line with page number
        assertTrue(z.any { it.klar == "Item 1. Business 4" })
        assertTrue(z.any { it.klar == "Item 1. Business" })
    }

    @Test fun segmentsMatchNamesFromReport() {
        val f = BerichtText.excerptOf(reportOf(drei), "10-K", "2026-02-26", listOf("Compute And Networking", "Graphics", "Unbekannt"))!!
        assertEquals(listOf("Compute And Networking", "Graphics"), f.segmente.map { it.first })
        assertTrue(f.segmente[0].second.startsWith("Our Compute & Networking segment includes our data center platforms"))
        assertTrue(f.segmente[1].second.endsWith("design tools."))
    }

    @Test fun competitorsOnlyWithSurelyRecognizedNames() {
        val f = BerichtText.excerptOf(reportOf(drei), "10-K", "2026-02-26")!!
        assertEquals(listOf("AMD", "Broadcom", "Intel", "Qualcomm"), f.wettbewerber)
        assertEquals("", f.wettbewerbSatz)
        // Without names the sentence is verbatim
        val ohne = reportOf(drei).replace("such as AMD, Broadcom, Intel, and Qualcomm", "such as other chip makers and software firms")
        val g = BerichtText.excerptOf(ohne, "10-K", "2026-02-26")!!
        assertTrue(g.wettbewerber.isEmpty())
        assertTrue(g.wettbewerbSatz.startsWith("The market for our products is intensely competitive."))
    }

    @Test fun parserNeedsTextAfterTheHit() {
        // A hit at the very end of the piece read (here almost at the end) does not end reading early
        // The heading ends about 120 bytes before the first checkpoint (196 608 bytes): behind it there is hardly any text there yet
        val kopf = "<div>x</div>".repeat(16_371) + "<div>Item 1A. Risk Factors</div>"
        val roh = (kopf + "<div>y</div>".repeat(40_000)).toByteArray()
        val text = BerichtText.readReportStream(java.io.ByteArrayInputStream(roh), max = roh.size.toLong() * 2, nachRisiko = 30_000)
        assertTrue(text.length.toString(), text.length > 300_000)
    }

    @Test fun enumerationWithoutNamesDoesNotCount() {
        assertEquals(emptyList<String>(), BerichtText.competitorEdges("Competitors include cloud providers, large suppliers and many others.").namen)
        assertEquals(listOf("Amazon AWS", "Google Cloud"), BerichtText.competitorEdges("Competitors such as Amazon AWS, Google Cloud or smaller firms. Later text.").namen)
        assertEquals(emptyList<String>(), BerichtText.competitorEdges("Competitors, including Linux. That is one name only.").namen)
        // Only sentences that speak of competition
        assertEquals(emptyList<String>(), BerichtText.competitorEdges("We buy parts from suppliers such as Foo, Bar and Baz.").namen)
    }

    @Test fun legalFormsDoNotEndEnumeration() {
        val n = BerichtText.competitorEdges("Our competitors include firms such as Foo, Inc., Bar Corp., and Baz Ltd. Other text follows here.")
        assertEquals(listOf("Foo", "Bar", "Baz"), n.namen)
        assertFalse(n.auffaellig)
        assertEquals(listOf("Alphabet", "Google"), BerichtText.competitorEdges("Competitors such as Alphabet Inc., or Google, are strong.").namen.take(2))
    }

    @Test fun tooLongNameLeadsToVerbatimSentence() {
        val lang = "Competitors such as Foo, Bar, and Taiwan Semiconductor Manufacturing Company Limited Group Holdings Worldwide are strong."
        assertTrue(BerichtText.competitorEdges(lang).auffaellig)
        val html = reportOf(drei).replace("such as AMD, Broadcom, Intel, and Qualcomm", "such as Foo, Bar, and Taiwan Semiconductor Manufacturing Company Limited Group Holdings Worldwide")
        val f = BerichtText.excerptOf(html, "10-K", "2026-02-26")!!
        assertTrue(f.wettbewerber.isEmpty())
        assertTrue(f.wettbewerbSatz.startsWith("The market for our products is intensely competitive."))
    }

    @Test fun riskHeadingsFromBoldSentenceAtStart() {
        val f = BerichtText.excerptOf(reportOf(drei), "10-K", "2026-02-26")!!
        assertEquals(drei, f.risiken)
        // Category headings without sentence end and cross-references do not count
        assertFalse(f.risiken.any { it.startsWith("Risks Related") || it.startsWith("Item 1A") })
    }

    @Test fun atMostFiveRisksWithKeywords() {
        val viele = (1..7).map { "Customer concentration number $it could harm our business and our results." }
        val f = BerichtText.excerptOf(reportOf(viele), "10-K", "2026-02-26")!!
        assertEquals(viele.take(5), f.risiken)
        // Without keyword the first three
        val neutral = (1..6).map { "Something unrelated happens in scenario number $it of the report." }
        val g = BerichtText.excerptOf(reportOf(neutral), "10-K", "2026-02-26")!!
        assertEquals(neutral.take(3), g.risiken)
    }

    @Test fun tooFewHeadingsGiveNoRisks() {
        val f = BerichtText.excerptOf(reportOf(drei.take(1)), "10-K", "2026-02-26")!!
        assertTrue(f.risiken.isEmpty())
        assertTrue(f.geschaeft.isNotEmpty())
    }

    @Test fun formsOtherThanTenKStayEmpty() {
        assertNull(BerichtText.excerptOf(reportOf(drei), "20-F", "2026-02-26"))
        assertNull(BerichtText.excerptOf("<html><body><div>Kein Bericht</div></body></html>", "10-K", "2026-02-26"))
    }

    @Test fun sentencesDoNotSplitAfterAbbreviations() {
        val s = BerichtText.sentencesOf("We sell in the U.S. Our partner Gamma Corp. Sells parts. Next one starts here.")
        assertEquals(listOf("We sell in the U.S. Our partner Gamma Corp. Sells parts.", "Next one starts here."), s)
    }

    @Test fun parserStopsAfterRiskFactorsStart() {
        val html = reportOf(drei)
        val gross = html.replace(fuell, fuell.repeat(300))
        val roh = gross.toByteArray()
        val text = BerichtText.readReportStream(java.io.ByteArrayInputStream(roh), max = roh.size.toLong() * 2, nachRisiko = 50_000)
        assertTrue(text.length < roh.size)
        assertTrue(text.contains("Item 1A. Risk Factors"))
        // Without risk section reading goes up to the limit
        val ohne = BerichtText.readReportStream(java.io.ByteArrayInputStream("<p>x</p>".repeat(1000).toByteArray()), max = 2_000)
        assertEquals(2_000, ohne.length)
    }
}
