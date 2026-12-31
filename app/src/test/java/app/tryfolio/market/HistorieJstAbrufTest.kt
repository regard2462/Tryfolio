package app.tryfolio.market

import app.tryfolio.engine.HistorieJst
import app.tryfolio.engine.HistorieJst.Art
import app.tryfolio.engine.JstTestdaten
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

// Converting the Excel file of the Jorda-Schularick-Taylor Macrohistory Database into the layout of HistorieJst. The excerpt is
// synthetic (JstXlsxBau from the invented rows of JstTestdaten, years 1915 to 1935 for Germany, the USA and Canada);
// the expected values are recomputed independently by the formulas of JstTestdaten.
class HistorieJstAbrufTest {

    private fun excerptOf(): ByteArray {
        val alle = JstTestdaten.linesFor()
        val kopf = alle.first()
        val zeilen = listOf(kopf) + alle.drop(1).filter { it[0] in setOf("DEU", "USA", "CAN") && it.getValue(1).toInt() in 1915..1935 }
        return JstXlsxBau.buildFrom(zeilen)
    }

    private fun roundToCents(x: Double) = Math.rint(x * 10000.0) / 10000.0

    // Real return like the original calculation: nominal against the price increase of the year
    private fun realValue(nominal: Double, a3: String, j: Int): Double = roundToCents((1.0 + nominal) / (JstTestdaten.priceFor(a3, j) / JstTestdaten.priceFor(a3, j - 1)) - 1.0)

    private fun yearsOf(l: HistorieJst.Land, a: Art): List<Pair<Int, Double>> =
        l.reihen.getValue(a).mapIndexedNotNull { i, x -> x?.let { (l.von + i) to it } }

    @Test fun extractIsConvertedLikeOriginalCalculation() {
        val text = HistorieJstAbruf.convertXlsx(excerptOf(), "2026-11-29", "R6", minLaender = 3, minJahre = 5)
        val d = HistorieJst.readFrom(text!!)!!
        assertEquals("2026-11-29", d.stand)
        assertEquals(1935, d.ende)
        assertEquals(setOf("CAN", "DEU", "USA"), d.laender.keys)
        assertEquals(2, d.zitat.size)
        assertTrue(d.lizenz.contains("CC BY-NC-SA 4.0") && d.lizenz.contains("R6"))
        val deu = d.laender.getValue("DEU")
        assertEquals(1871, deu.von)
        assertEquals(1922 to 1924, deu.leer)
        // Years without gap and with previous-year price: 1916 to 1921 and 1925 to 1935 (1922 to 1924 are omitted)
        val jahreDeu = (1916..1921).toList() + (1925..1935).toList()
        assertEquals(jahreDeu, yearsOf(deu, Art.AKTIEN).map { it.first })
        for ((j, w) in yearsOf(deu, Art.AKTIEN)) assertEquals("Aktien $j", realValue(JstTestdaten.stocksOf("DEU", j), "DEU", j), w, 1e-9)
        // Prices: the year after the gap calculates with the price index of the previous year
        for ((j, w) in yearsOf(deu, Art.INFLATION)) assertEquals("Preise $j", roundToCents(JstTestdaten.priceFor("DEU", j) / JstTestdaten.priceFor("DEU", j - 1) - 1.0), w, 1e-9)
        assertEquals(jahreDeu, yearsOf(deu, Art.INFLATION).map { it.first })
        assertEquals(listOf(1915..1921, 1925..1935).flatMap { it.toList() }, deu.kredit.mapIndexedNotNull { i, x -> x?.let { deu.von + i } })
        val kr1915 = JstTestdaten.creditText("DEU", 1915).let { (k, b) -> k / b * 100.0 }
        assertEquals(kr1915, deu.kredit.mapIndexedNotNull { i, x -> x?.let { (deu.von + i) to it } }.first().second, 0.051)
        val usa = d.laender.getValue("USA")
        assertEquals((1916..1935).toList(), yearsOf(usa, Art.AKTIEN).map { it.first })
        for ((j, w) in yearsOf(usa, Art.AKTIEN)) assertEquals("USA $j", realValue(JstTestdaten.stocksOf("USA", j), "USA", j), w, 1e-9)
        assertEquals(JstTestdaten.crisisPeriods("USA").filter { it in 1915..1935 }, usa.krisen)
        val letzte = HistorieJst.latestCredit(usa)!!
        assertEquals(1935, letzte.first)
        assertEquals(JstTestdaten.creditText("USA", 1935).let { (k, b) -> k / b * 100.0 }, letzte.second, 0.051)
        // Canada: no return columns in the source, only prices and credit
        val can = d.laender.getValue("CAN")
        assertNull(can.reihen[Art.AKTIEN])
        assertNull(can.reihen[Art.ANLEIHEN])
        assertEquals((1916..1935).toList(), yearsOf(can, Art.INFLATION).map { it.first })
        assertEquals(JstTestdaten.crisisPeriods("CAN").filter { it in 1915..1935 }, can.krisen)
    }

    @Test fun tooSmallTableOrMissingColumnsGiveNoFile() {
        // With the limits for the whole database the excerpt is too small
        assertNull(HistorieJstAbruf.convertXlsx(excerptOf(), "2026-11-29"))
        val zeilen = JstTestdaten.linesFor()
        assertNotNull(HistorieJstAbruf.convertAmount(zeilen, "2026-11-29"))
        // A column is missing
        val ohneCpi = zeilen.map { z -> z.filterKeys { it != 2 } }
        assertNull(HistorieJstAbruf.convertAmount(ohneCpi, "2026-11-29"))
        assertNull(HistorieJstAbruf.convertAmount(emptyList(), "2026-11-29"))
        // too few countries
        assertNull(HistorieJstAbruf.convertAmount(zeilen.filter { it[0] == "iso" || it[0] in listOf("USA", "DEU") }, "2026-11-29"))
        // Not Excel: other bytes and a check page
        assertNull(HistorieJstAbruf.convertXlsx("kein zip".toByteArray(), "2026-11-29"))
        assertNull(HistorieJstAbruf.convertXlsx("<html><body>Bitte bestaetigen</body></html>".toByteArray(), "2026-11-29"))
    }

    @Test fun sampleTableGivesFileWithAllCountries() {
        val d = JstTestdaten.datei
        assertEquals(18, d.laender.size)
        assertEquals(2020, d.ende)
        // Australia: „NA“ for stocks up to 1875, values afterwards
        val aus = d.laender.getValue("AUS").reihen.getValue(Art.AKTIEN)
        assertTrue((1871..1875).all { aus[it - 1871] == null })
        assertNotNull(aus[1876 - 1871])
        // The file in text can be read again and stays the same
        assertEquals(JstTestdaten.text, HistorieJstAbruf.convertAmount(JstTestdaten.linesFor(), "2026-11-29"))
    }

    @Test fun urlOfLatestEditionIsOnPage() {
        val seite = """
            <a href="/app/download/9834512469/JSTdatasetR6.dta?t=1763503850">Stata</a>
            <a href="/app/download/9834512569/JSTdatasetR6.xlsx?t=1763503850">Excel</a>
            <a href="/app/download/111/JSTdatasetR5.xlsx?t=1">Excel R5</a>
            <a href="/app/download/9834516169/JST_documentationR6.pdf?t=1676279836">Dokumentation</a>
        """.trimIndent()
        assertEquals("https://www.macrohistory.net/app/download/9834512569/JSTdatasetR6.xlsx?t=1763503850" to "R6", HistorieJstAbruf.addressFrom(seite))
        // The highest number wins, also two-digit
        val neu = seite + """<a href="https://www.macrohistory.net/app/download/222/JSTdatasetR10.xlsx">Excel R10</a>"""
        assertEquals("https://www.macrohistory.net/app/download/222/JSTdatasetR10.xlsx" to "R10", HistorieJstAbruf.addressFrom(neu))
        assertNull(HistorieJstAbruf.addressFrom("<html>nichts</html>"))
        assertNull(HistorieJstAbruf.addressFrom("""<a href="/app/download/9834512469/JSTdatasetR6.dta">Stata</a>"""))
    }

    @Test fun loaderReadsStoredStateAndDoesNotAskOffline() = runBlocking {
        val ordner = Files.createTempDirectory("jst").toFile()
        try {
            // The network must not be queried: the supplier throws
            var angefragt = 0
            val lader = HistorieJstAbruf.Lader(ordner) { angefragt++; error("kein Netz") }
            assertNull(lader.loadFrom(false))
            assertEquals(0, angefragt)
            // Without stored state and without response the result stays empty, the failure holds back further attempts
            assertNull(lader.loadFrom(true))
            assertNull(lader.loadFrom(true))
            assertEquals(1, angefragt)
            // Stored state
            SichereDatei(File(ordner, "jst.json")).writeOut(JstTestdaten.text.toByteArray(Charsets.UTF_8))
            val frisch = HistorieJstAbruf.Lader(File(ordner.path)) { error("kein Netz") }
            val d = frisch.loadFrom(false)!!
            assertEquals(18, d.laender.size)
            assertEquals("2026-11-29", d.stand)
            // A damaged state does not count
            val kaputt = Files.createTempDirectory("jst").toFile()
            try {
                File(kaputt, "jst.json").writeText("{}")
                assertNull(HistorieJstAbruf.Lader(kaputt) { error("kein Netz") }.loadFrom(false))
            } finally {
                kaputt.deleteRecursively()
            }
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun mentionInSourceListAndAppendix() {
        val notice = listOf("NOTICE", "../NOTICE").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8).replace(Regex("\\s+"), " ")
        assertTrue(notice.contains("Jordà-Schularick-Taylor Macrohistory Database"))
        assertTrue(notice.contains("fetches the Excel file of the latest release from the site at run time"))
        assertTrue(notice.contains("CC BY-NC-SA 4.0"))
        assertTrue(notice.contains("Òscar Jordà, Moritz Schularick, and Alan M. Taylor. 2017."))
        val q = app.tryfolio.ui.requiredSource("Jordà-Schularick-Taylor Macrohistory Database", HistorieJstAbruf.SEITE)!!
        assertEquals(HistorieJstAbruf.SEITE, q.url)
        assertTrue(q.name.contains("CC BY-NC-SA 4.0"))
        // The state counts as fresh for one year
        assertEquals(365, HistorieJstAbruf.FRISCH_TAGE)
    }
}
