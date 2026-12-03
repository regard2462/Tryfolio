package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

// Fassung 0.82: Protokoll der Telefonkonferenz aus der 8-K-Anlage. Textproben sind frei erfunden, aber im Aufbau der
// ueblichen Anlagen (Kopfzeile je Sprecher mit Rolle, Abschnitt Fragen und Antworten, Operator).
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
    fun sprecherAbschnitteUndAbsaetze() {
        val a = Transkripte.absaetze(kopfZeilen)
        val sprecher = a.map { it.sprecher }
        assertEquals(listOf("Operator", "Jane Roe", "John Doe", "Mary Major", "Operator", "Alex Analyst", "John Doe"), sprecher)
        // Rolle aus der Kopfzeile, auch aus Klammern, und aus frueherer Nennung
        assertEquals("Vice President, Investor Relations", a[1].rolle)
        assertEquals("Chief Executive Officer", a[2].rolle)
        assertEquals("Chief Financial Officer", a[3].rolle)
        assertEquals("Big Bank", a[5].rolle)
        // Mehrere Zeilen eines Sprechers bleiben ein Absatz im Wortlaut
        assertEquals(2, a[2].text.lines().size)
        assertTrue(a[2].text.startsWith("Thanks, Jane."))
        // Abschnitte: vorbereitete Aussagen bis zur Ueberschrift, danach Fragen
        assertTrue(a.take(5).all { it.teil == Transkripte.Teil.VORBEREITET })
        assertTrue(a.drop(5).all { it.teil == Transkripte.Teil.FRAGEN })
    }

    @Test
    fun sprecherInDerZeileUndFragerundeOhneUeberschrift() {
        val text = """
            Operator: Welcome to the call. Please go ahead.
            John Doe: Thank you. We delivered a strong quarter.
            Operator: We will now take your questions. Our first question comes from Alex Analyst.
            Alex Analyst: How is demand trending?
            John Doe: Demand is solid.
        """.trimIndent()
        val a = Transkripte.absaetze(text)
        assertEquals(listOf("Operator", "John Doe", "Operator", "Alex Analyst", "John Doe"), a.map { it.sprecher })
        assertEquals("Thank you. We delivered a strong quarter.", a[1].text)
        assertEquals(Transkripte.Teil.VORBEREITET, a[2].teil)
        assertEquals(Transkripte.Teil.FRAGEN, a[3].teil)
        assertEquals(Transkripte.Teil.FRAGEN, a[4].teil)
    }

    @Test
    fun zeilenOhneSprecherBleibenAbsaetzeOhneNamen() {
        val a = Transkripte.absaetze("Revenue grew twelve percent in the quarter.\nMargins improved on mix and scale.\nWe raised our outlook.")
        assertEquals(3, a.size)
        assertTrue(a.all { it.sprecher.isEmpty() })
    }

    @Test
    fun satzzeilenSindKeineSprecher() {
        val a = Transkripte.absaetze("John Doe - Chief Executive Officer\nNote: Results are unaudited.\nSafe Harbor: statements below are forward looking.")
        assertEquals(1, a.size)
        assertEquals("John Doe", a[0].sprecher)
        assertEquals(2, a[0].text.lines().size)
    }

    private fun html(text: String) = "<html><body>" + text.lines().joinToString("") { "<p>${it.replace("&", "&amp;")}</p>" } + "</body></html>"

    @Test
    fun anlageMitVorbereitetenAussagenWirdGelesen() {
        val lang = kopfZeilen + "\n" + (1..10).joinToString("\n") { "Mary Major (Chief Financial Officer)\nAnswer $it: " + "We continue to invest in growth and returns. ".repeat(6) }
        val p = Transkripte.lesen(html(lang), "2026-11-05")
        assertNotNull(p)
        assertEquals("2026-11-05", p!!.datum)
        assertEquals(Transkripte.QUELLE_SEC, p.quelle)
        assertTrue(p.hatFragen)
        assertTrue(p.absaetze.size >= 7)
    }

    @Test
    fun pressemitteilungOhneProtokollKommtNichtDurch() {
        val pm = "Example Corp Reports Third Quarter Results\nRevenue was 4.1 billion dollars, up 12 percent. " + "The company will host a conference call today to discuss results. ".repeat(3) +
            "\nOutlook\nThe company expects revenue of 4.3 billion dollars.\n" + (1..40).joinToString("\n") { "Line $it of the financial tables with figures and notes for the quarter ended September." }
        assertNull(Transkripte.lesen(html(pm), "2026-11-05"))
        assertNull(Transkripte.lesen(html("Prepared Remarks\nShort."), "2026-11-05"))
    }

    @Test
    fun anlageWirdNachDemNamenGewaehlt() {
        fun verz(vararg n: String) = """{"directory":{"item":[${n.joinToString(",") { "{\"name\":\"$it\"}" }}]}}"""
        assertEquals("ex992prepared-remarks.htm", Transkripte.anlage(verz("ex991pressrelease.htm", "ex992prepared-remarks.htm", "abc-20261105.htm")))
        assertEquals("ex99-2.htm", Transkripte.anlage(verz("index.html", "ex99-1.htm", "ex99-2.htm", "R1.htm")))
        // Pressemitteilung allein und Praesentationen zaehlen nicht
        assertNull(Transkripte.anlage(verz("ex99-1.htm", "abc-20261105.htm", "ex99-2-presentation.htm")))
        assertNull(Transkripte.anlage("kein json"))
    }

    @Test
    fun auswahlBevorzugtVorrangDannSec() {
        val a = listOf(Transkripte.Absatz("A B", "", "Text", Transkripte.Teil.VORBEREITET))
        val sec = Transkripte.Protokoll("2026-11-05", a)
        val andere = Transkripte.Protokoll("2026-11-06", a, "datensatz")
        assertEquals("datensatz", Transkripte.waehlen(listOf(andere), sec)!!.quelle)
        assertEquals(Transkripte.QUELLE_SEC, Transkripte.waehlen(listOf(null), sec)!!.quelle)
        assertEquals(Transkripte.QUELLE_SEC, Transkripte.waehlen(listOf(Transkripte.Protokoll("x", emptyList(), "datensatz")), sec)!!.quelle)
        assertNull(Transkripte.waehlen(emptyList(), null))
    }

    @Test
    fun hoechstensVierzigAbsaetzeSichtbar() {
        val a = (1..95).map { Transkripte.Absatz("S", "", "t$it", Transkripte.Teil.VORBEREITET) }
        assertEquals(40, Transkripte.sichtbar(a).size)
        assertEquals(80, Transkripte.sichtbar(a, 80).size)
        assertEquals(95, Transkripte.sichtbar(a, 200).size)
        assertFalse(Transkripte.sichtbar(emptyList()).isNotEmpty())
    }

    private class Netz : FirmenAbruf {
        var abrufe = 0
        override suspend fun sec(url: String): String? { abrufe++; return null }
        override suspend fun secStrom(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? { abrufe++; return null }
        override suspend fun gleif(url: String): String? = null
    }

    private class Platte : FirmenSpeicher {
        override fun lesen(name: String): String? = null
        override fun schreiben(name: String, text: String) {}
    }

    @Test
    fun ohneSecZugangKeinAbruf() = runBlocking {
        val netz = Netz()
        val d = Firmenberichte(netz, Platte(), { 1_000_000_000_000L }, { })
        assertNull(d.transkript("NVDA", false))
        assertNull(d.transkript("NVDA", true))
        assertEquals(0, netz.abrufe)
    }
}
