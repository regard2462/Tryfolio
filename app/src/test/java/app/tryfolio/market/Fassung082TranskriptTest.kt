package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

// Version 0.82: transcript of the earnings call from the 8-K exhibit. Text samples are freely invented but in the layout of the
// usual exhibits (header line per speaker with role, section questions and answers, operator).
class Fassung082TranskriptTest {
    private val kopfZeilen = """
        Prepared Remarks
        Operator
        Good afternoon and welcome to the Example Corp third quarter earnings conference call. Today's call is being recorded.
        Jane Roe, Vice President, Investor Relations
        Thank you. With me today are John Doe, our CEO, and Mary Major, our CFO. Our remarks include forward-looking statements.
        John Doe - Chief Executive Officer
        Thanks, Jane. Revenue grew 12 percent to 4.1 billion dollars and we raised our outlook for the full year.
        We are pleased with demand across all regions.
        Mary Major (Chief Financial Officer)
        Gross margin was 61 percent. We expect fourth quarter revenue to be 4.3 billion dollars, plus or minus 2 percent.
        Operator
        We will now begin the question-and-answer session. Our first question comes from Alex Analyst with Big Bank.
        Question-and-Answer Session
        Alex Analyst - Big Bank
        Could you talk about the margin outlook for next year and what drives it?
        John Doe - Chief Executive Officer
        Sure. Mix and scale help, and we see no change in pricing.
    """.trimIndent()

    @Test
    fun speakerSectionsAndParagraphs() {
        val a = Transkripte.paragraphsOf(kopfZeilen)
        val sprecher = a.map { it.sprecher }
        assertEquals(listOf("Operator", "Jane Roe", "John Doe", "Mary Major", "Operator", "Alex Analyst", "John Doe"), sprecher)
        // Role from the header line, also from parentheses, and from an earlier mention
        assertEquals("Vice President, Investor Relations", a[1].rolle)
        assertEquals("Chief Executive Officer", a[2].rolle)
        assertEquals("Chief Financial Officer", a[3].rolle)
        assertEquals("Big Bank", a[5].rolle)
        // Several lines of one speaker remain one paragraph verbatim
        assertEquals(2, a[2].text.lines().size)
        assertTrue(a[2].text.startsWith("Thanks, Jane."))
        // Sections: prepared remarks up to the heading, then questions
        assertTrue(a.take(5).all { it.teil == Transkripte.Teil.VORBEREITET })
        assertTrue(a.drop(5).all { it.teil == Transkripte.Teil.FRAGEN })
    }

    @Test
    fun inlineSpeakerAndQandAWithoutHeading() {
        val text = """
            Operator: Welcome to the call. Please go ahead.
            John Doe: Thank you. We delivered a strong quarter.
            Operator: We will now take your questions. Our first question comes from Alex Analyst.
            Alex Analyst: How is demand trending?
            John Doe: Demand is solid.
        """.trimIndent()
        val a = Transkripte.paragraphsOf(text)
        assertEquals(listOf("Operator", "John Doe", "Operator", "Alex Analyst", "John Doe"), a.map { it.sprecher })
        assertEquals("Thank you. We delivered a strong quarter.", a[1].text)
        assertEquals(Transkripte.Teil.VORBEREITET, a[2].teil)
        assertEquals(Transkripte.Teil.FRAGEN, a[3].teil)
        assertEquals(Transkripte.Teil.FRAGEN, a[4].teil)
    }

    @Test
    fun linesWithoutSpeakerStayUnnamedParagraphs() {
        val a = Transkripte.paragraphsOf("Revenue grew twelve percent in the quarter.\nMargins improved on mix and scale.\nWe raised our outlook.")
        assertEquals(3, a.size)
        assertTrue(a.all { it.sprecher.isEmpty() })
    }

    @Test
    fun sentenceLinesAreNoSpeakers() {
        val a = Transkripte.paragraphsOf("John Doe - Chief Executive Officer\nNote: Results are unaudited.\nSafe Harbor: statements below are forward looking.")
        assertEquals(1, a.size)
        assertEquals("John Doe", a[0].sprecher)
        assertEquals(2, a[0].text.lines().size)
    }

    private fun html(text: String) = "<html><body>" + text.lines().joinToString("") { "<p>${it.replace("&", "&amp;")}</p>" } + "</body></html>"

    @Test
    fun exhibitWithPreparedRemarksIsRead() {
        val lang = kopfZeilen + "\n" + (1..10).joinToString("\n") { "Mary Major (Chief Financial Officer)\nAnswer $it: " + "We continue to invest in growth and returns. ".repeat(6) }
        val p = Transkripte.readFrom(html(lang), "2026-11-05")
        assertNotNull(p)
        assertEquals("2026-11-05", p!!.datum)
        assertEquals(Transkripte.QUELLE_SEC, p.quelle)
        assertTrue(p.hatFragen)
        assertTrue(p.absaetze.size >= 7)
    }

    @Test
    fun pressReleaseWithoutTranscriptDoesNotPass() {
        val pm = "Example Corp Reports Third Quarter Results\nRevenue was 4.1 billion dollars, up 12 percent. " + "The company will host a conference call today to discuss results. ".repeat(3) +
            "\nOutlook\nThe company expects revenue of 4.3 billion dollars.\n" + (1..40).joinToString("\n") { "Line $it of the financial tables with figures and notes for the quarter ended September." }
        assertNull(Transkripte.readFrom(html(pm), "2026-11-05"))
        assertNull(Transkripte.readFrom(html("Prepared Remarks\nShort."), "2026-11-05"))
    }

    @Test
    fun exhibitIsChosenByName() {
        fun directoryStub(vararg n: String) = """{"directory":{"item":[${n.joinToString(",") { "{\"name\":\"$it\"}" }}]}}"""
        assertEquals("ex992prepared-remarks.htm", Transkripte.findExhibitFile(directoryStub("ex991pressrelease.htm", "ex992prepared-remarks.htm", "abc-20261105.htm")))
        assertEquals("ex99-2.htm", Transkripte.findExhibitFile(directoryStub("index.html", "ex99-1.htm", "ex99-2.htm", "R1.htm")))
        // Press release alone and presentations do not count
        assertNull(Transkripte.findExhibitFile(directoryStub("ex99-1.htm", "abc-20261105.htm", "ex99-2-presentation.htm")))
        assertNull(Transkripte.findExhibitFile("kein json"))
    }

    @Test
    fun selectionPrefersPriorityThenSec() {
        val a = listOf(Transkripte.Absatz("A B", "", "Text", Transkripte.Teil.VORBEREITET))
        val sec = Transkripte.Protokoll("2026-11-05", a)
        val andere = Transkripte.Protokoll("2026-11-06", a, "datensatz")
        assertEquals("datensatz", Transkripte.pickFrom(listOf(andere), sec)!!.quelle)
        assertEquals(Transkripte.QUELLE_SEC, Transkripte.pickFrom(listOf(null), sec)!!.quelle)
        assertEquals(Transkripte.QUELLE_SEC, Transkripte.pickFrom(listOf(Transkripte.Protokoll("x", emptyList(), "datensatz")), sec)!!.quelle)
        assertNull(Transkripte.pickFrom(emptyList(), null))
    }

    @Test
    fun atMostFortyParagraphsVisible() {
        val a = (1..95).map { Transkripte.Absatz("S", "", "t$it", Transkripte.Teil.VORBEREITET) }
        assertEquals(40, Transkripte.isShown(a).size)
        assertEquals(80, Transkripte.isShown(a, 80).size)
        assertEquals(95, Transkripte.isShown(a, 200).size)
        assertFalse(Transkripte.isShown(emptyList()).isNotEmpty())
    }

    private class Netz : FirmenAbruf {
        var abrufe = 0
        override suspend fun sec(url: String): String? { abrufe++; return null }
        override suspend fun secStream(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? { abrufe++; return null }
        override suspend fun fetchGleif(url: String): String? = null
    }

    private class Platte : FirmenSpeicher {
        override fun readFrom(name: String): String? = null
        override fun writeOut(name: String, text: String) {}
    }

    @Test
    fun noFetchWithoutSecAccess() = runBlocking {
        val netz = Netz()
        val d = Firmenberichte(netz, Platte(), { 1_000_000_000_000L }, { })
        assertNull(d.earningsTranscript("NVDA", false))
        assertNull(d.earningsTranscript("NVDA", true))
        assertEquals(0, netz.abrufe)
    }
}
