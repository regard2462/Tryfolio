package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Subject of the SEC proceedings: release number from the list, title and summary from the text of an order
// (self-worded sample texts following the layout of the SEC orders, without fetch).
class Fassung085SecGegenstandTest {

    private val kopf = listOf(
        "UNITED STATES OF AMERICA", "Before the", "SECURITIES AND EXCHANGE COMMISSION",
        "SECURITIES EXCHANGE ACT OF 1934", "Release No. 101165 / September 25, 2024",
        "ADMINISTRATIVE PROCEEDING", "File No. 3-22181", "In the Matter of", "EXAMPLE HOLDINGS INC.,", "Respondent.",
    )

    private val cd = listOf(
        "ORDER INSTITUTING CEASE-AND-DESIST PROCEEDINGS", "PURSUANT TO SECTION 21C OF THE SECURITIES EXCHANGE ACT OF 1934,",
        "MAKING FINDINGS, AND IMPOSING A CEASE-AND-DESIST ORDER",
        "I.", "The Securities and Exchange Commission (“Commission”) deems it appropriate that cease-and-desist proceedings be instituted.",
    )

    private val summe = listOf(
        "II.", "A. Summary", "1.", "This matter concerns Example Holdings Inc.’s failure to maintain accurate books and records, as required by Section 13(b)(2)(A) of the Exchange Act.",
        "From 2019 to 2021, the company recorded payments without support.",
    )

    @Test fun releaseNumberFromList() {
        val html = """<table><tbody>
            <tr><td><time datetime="2024-09-25T19:43:26Z">Sept. 25, 2024</time></td><td><div class='release-view__respondents'><a href='/files/litigation/admin/2024/34-101165.pdf'>Example Holdings Inc.</a></div>
            <div class="x">Release No. <span>34-101165</span></div><div>File Number: 3-22181</div></td></tr>
            <tr><td><time datetime="2023-05-01T10:00:00Z">May 1, 2023</time></td><td><div class='release-view__respondents'><a href='/x.pdf'>Example Holdings Inc.</a></div></td></tr>
            <tr><td><time datetime="2022-05-01T10:00:00Z">May 1, 2022</time></td><td><div class='release-view__respondents'><a href='/y.pdf'>Example Holdings Inc.</a></div><div>Release Nos. 33-11000; 34-95000</div></td></tr>
            </tbody></table>"""
        val z = Verfahren.parseSecRows(html)
        assertEquals(listOf("34-101165", "", "33-11000"), z.map { it.release })
        val e = Verfahren.secEntries(Verfahren.Art.SEC_VERFAHREN, "Example Holdings Inc.", z, 2016)
        assertEquals("Release 34-101165", e[0].zusatz)
        assertEquals("", e[1].zusatz)
        assertEquals("", e[0].gegenstand)
    }

    @Test fun titleIsFound() {
        val t = SecGegenstand.text(kopf + cd)
        assertEquals(
            "ORDER INSTITUTING CEASE-AND-DESIST PROCEEDINGS PURSUANT TO SECTION 21C OF THE SECURITIES EXCHANGE ACT OF 1934, " +
                "MAKING FINDINGS, AND IMPOSING A CEASE-AND-DESIST ORDER",
            SecGegenstand.titleOf(t),
        )
    }

    @Test fun titleShortForm() {
        assertEquals(
            "Order instituting cease-and-desist proceedings, making findings, and imposing a cease-and-desist order (Section 21C)",
            SecGegenstand.shortenTitle(SecGegenstand.titleOf(SecGegenstand.text(kopf + cd))),
        )
        assertEquals(
            "Order making findings and imposing remedial sanctions (Rule 102(e))",
            SecGegenstand.shortenTitle("ORDER MAKING FINDINGS AND IMPOSING REMEDIAL SANCTIONS PURSUANT TO RULE 102(e) OF THE COMMISSION'S RULES OF PRACTICE"),
        )
        assertEquals(
            "Order instituting administrative and cease-and-desist proceedings, making findings, and imposing remedial sanctions (Section 8A, Section 21C)",
            SecGegenstand.shortenTitle(
                "ORDER INSTITUTING ADMINISTRATIVE AND CEASE-AND-DESIST PROCEEDINGS PURSUANT TO SECTION 8A OF THE SECURITIES ACT OF 1933 AND SECTION 21C OF THE " +
                    "SECURITIES EXCHANGE ACT OF 1934, MAKING FINDINGS, AND IMPOSING REMEDIAL SANCTIONS",
            ),
        )
        assertEquals("Order instituting proceedings (Section 12(j))", SecGegenstand.shortenTitle("ORDER INSTITUTING PROCEEDINGS PURSUANT TO SECTION 12(j) OF THE SECURITIES EXCHANGE ACT OF 1934"))
    }

    @Test fun sectionWithLowercaseLetterStaysInTitle() {
        val t = SecGegenstand.text(listOf("ORDER INSTITUTING PROCEEDINGS PURSUANT TO SECTION 12(j) OF THE SECURITIES EXCHANGE ACT OF 1934 AND NOTICE OF HEARING", "I.", "Text"))
        assertTrue(SecGegenstand.titleOf(t).endsWith("AND NOTICE OF HEARING"))
        assertTrue(SecGegenstand.titleOf(t).contains("12(j)"))
    }

    @Test fun summaryFirstSentence() {
        val t = SecGegenstand.text(kopf + cd + summe)
        assertEquals(
            "This matter concerns Example Holdings Inc.’s failure to maintain accurate books and records, as required by Section 13(b)(2)(A) of the Exchange Act.",
            SecGegenstand.summaryOf(t),
        )
        // Abbreviation „Inc.“ does not end the sentence
        assertEquals("Example Holdings Inc. paid fines in the U.S. last year.", SecGegenstand.firstSentence("Example Holdings Inc. paid fines in the U.S. last year. Then more."))
        assertEquals("The company hired John Q. Smith in Sept. 2020 as chief officer.", SecGegenstand.firstSentence("The company hired John Q. Smith in Sept. 2020 as chief officer. Next."))
    }

    @Test fun orderWithSummaryTakesTheSentence() {
        val g = SecGegenstand.subjectFromOrder(kopf + cd + summe)
        assertTrue(g.startsWith("This matter concerns"))
    }

    @Test fun orderWithoutSummaryTakesTheTitle() {
        assertEquals(
            "Order instituting cease-and-desist proceedings, making findings, and imposing a cease-and-desist order (Section 21C)",
            SecGegenstand.subjectFromOrder(kopf + cd),
        )
    }

    @Test fun tooLongSentenceFallsBackToTitle() {
        val lang = "This matter concerns " + "a very long description ".repeat(15) + "of conduct."
        val g = SecGegenstand.subjectFromOrder(kopf + cd + listOf("A. Summary", "1.", lang))
        assertTrue(g.startsWith("Order instituting cease-and-desist"))
    }

    @Test fun staysEmptyWithoutText() {
        assertEquals("", SecGegenstand.subjectFromOrder(emptyList()))
        assertEquals("", SecGegenstand.subjectFromOrder(listOf("Nothing useful here", "just words")))
        assertEquals("", SecGegenstand.titleOf("DECISION"))
    }

    @Test fun pageHeading() {
        val html = """<html><head><title>SEC Charges Example Holdings Inc. with Recordkeeping Failures | SEC.gov</title></head><body><h1>Litigation Release No. 26055</h1></body></html>"""
        assertEquals("SEC Charges Example Holdings Inc. with Recordkeeping Failures", SecGegenstand.subjectFromPage(html))
        assertEquals("", SecGegenstand.subjectFromPage("<html><head><title>Litigation Release No. 26055 | SEC.gov</title></head></html>"))
    }
}
