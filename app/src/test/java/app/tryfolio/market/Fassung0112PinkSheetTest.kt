package app.tryfolio.market

import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenrang.Datenart
import app.tryfolio.engine.Quellenrang.Klasse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Monthly averages from the World Bank's Pink Sheet: address from the page, read Excel file, convert units, monthly candles,
// cache and place in the ranking. The file is invented and built in the test, no network.
class Fassung0112PinkSheetTest {

    private val TAG = 86_400_000L

    // Shared strings of the file: 0 and 1 header, from 2 the months, then the signs for missing values
    private val TEXTE = listOf("Gold", "Copper", "Coffee, Arabica", "Crude oil, Brent", "Silver **", "Maize", "Sugar, world", "Cocoa", "Wheat, US SRW", "Platinum",
        "2026M08", "2026M09", "2026M10", "…", "World Bank Commodity Price Data (The Pink Sheet)")

    private fun cellOf(ref: String, s: Int) = "<c r=\"$ref\" t=\"s\"><v>$s</v></c>"
    private fun numberFrom(ref: String, v: Double) = "<c r=\"$ref\"><v>$v</v></c>"

    // Columns B to K: gold, copper, coffee, Brent, silver, maize, sugar, cocoa, wheat, platinum
    private fun sheetFor(): String {
        val sp = listOf("B", "C", "D", "E", "F", "G", "H", "I", "J", "K")
        // Order of the strings above: 0 Gold, 1 Copper, 2 Coffee, 3 Brent, 4 Silver **, 5 Maize, 6 Sugar, 7 Cocoa, 8 Wheat, 9 Platinum
        val kopf = "<row r=\"5\">" + sp.mapIndexed { i, c -> cellOf("${c}5", i) }.joinToString("") + "</row>"
        fun monthOf(r: Int, t: Int, werte: List<Double?>) = "<row r=\"$r\">" + cellOf("A$r", t) +
            sp.indices.joinToString("") { i -> werte[i]?.let { numberFrom("${sp[i]}$r", it) } ?: cellOf("${sp[i]}$r", 13) } + "</row>"
        return "<worksheet><sheetData><row r=\"1\">" + cellOf("A1", 14) + "</row>" + kopf +
            monthOf(7, 10, listOf(4000.0, 14000.0, 7.0, 120.0, 55.0, 220.0, 0.40, 5.0, 250.0, 1600.0)) +
            monthOf(8, 11, listOf(4100.0, 14500.0, 7.4, 125.0, 57.0, 226.5, 0.43, 5.75, 260.3, 1621.0)) +
            monthOf(9, 12, listOf(4105.0, null, 7.2, null, 58.0, 230.0, 0.44, 5.5, 262.0, 1630.0)) +
            "</sheetData></worksheet>"
    }

    private fun xlsx(sheetName: String = "Monthly Prices"): ByteArray {
        val aus = ByteArrayOutputStream()
        ZipOutputStream(aus).use { z ->
            fun fileOf(n: String, t: String) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
            fileOf("xl/workbook.xml", "<workbook xmlns:r=\"x\"><sheets><sheet name=\"Mismatch Details\" sheetId=\"22\" r:id=\"rId1\"/><sheet name=\"$sheetName\" sheetId=\"24\" r:id=\"rId2\"/></sheets></workbook>")
            fileOf("xl/_rels/workbook.xml.rels", "<Relationships><Relationship Id=\"rId1\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Target=\"worksheets/sheet2.xml\"/></Relationships>")
            fileOf("xl/worksheets/sheet1.xml", "<worksheet><sheetData></sheetData></worksheet>")
            fileOf("xl/worksheets/sheet2.xml", sheetFor())
            fileOf("xl/sharedStrings.xml", "<sst>" + TEXTE.joinToString("") { "<si><t>$it</t></si>" } + "</sst>")
        }
        return aus.toByteArray()
    }

    private fun dayOf(t: String) = LocalDate.parse(t).toEpochDay()

    // ------------------------------------------------------------ Address and mapping

    @Test fun urlFromThePage() {
        val seite = "<a href=\"https://thedocs.worldbank.org/en/doc/abc123-0050012026/related/CMO-Historical-Data-Monthly.xlsx\">Monthly</a>" +
            "<a href=\"https://thedocs.worldbank.org/en/doc/abc123-0050012026/related/CMO-Historical-Data-Annual.xlsx\">Annual</a>"
        assertEquals("https://thedocs.worldbank.org/en/doc/abc123-0050012026/related/CMO-Historical-Data-Monthly.xlsx", PinkSheetKurse.fileUrlFromPage(seite))
        assertNull(PinkSheetKurse.fileUrlFromPage("<html>nichts</html>"))
        assertNull(PinkSheetKurse.fileUrlFromPage("https://fremd.example/CMO-Historical-Data-Monthly.xlsx"))
    }

    @Test fun onlyTheMappedTickers() {
        for (s in listOf("GC=F", "SI=F", "PL=F", "HG=F", "KC=F", "SB=F", "CC=F", "ZC=F", "ZW=F")) assertNotNull(s, PinkSheetKurse.columnOf(s))
        // Crude oil and natural gas come from the EIA, palladium is not carried by the sheet
        for (s in listOf("CL=F", "BZ=F", "NG=F", "PA=F", "AAPL", "")) assertNull(s, PinkSheetKurse.columnOf(s))
    }

    // ------------------------------------------------------------ Reading the file

    @Test fun monthlySeriesFromFile() {
        val r = PinkSheetKurse.readFrom(xlsx())!!
        // Brent is not part of the mapping
        assertNull(r["Crude oil, Brent"])
        assertEquals(listOf(dayOf("2026-08-01") to 4000.0, dayOf("2026-09-01") to 4100.0, dayOf("2026-10-01") to 4105.0), r["Gold"])
        // Asterisks on the name are dropped, the sign for missing values is not a number
        assertEquals(3, r["Silver"]!!.size)
        assertEquals(2, r["Copper"]!!.size)
    }

    @Test fun differentLayoutGivesNull() {
        assertNull(PinkSheetKurse.readFrom(xlsx("Anderes Blatt")))
        assertNull(PinkSheetKurse.readFrom("<html>Fehler</html>".toByteArray()))
        assertNull(PinkSheetKurse.readFrom(ByteArray(0)))
    }

    @Test fun convertUnits() {
        val r = PinkSheetKurse.readFrom(xlsx())!!
        fun lastValueOf(s: String) = PinkSheetKurse.candlesFor(s, r).last().close
        // Troy ounce stays, copper from dollars per tonne to dollars per pound
        assertEquals(4105.0, lastValueOf("GC=F"), 1e-9)
        assertEquals(58.0, lastValueOf("SI=F"), 1e-9)
        assertEquals(14500.0 / 2204.62262, PinkSheetKurse.candlesFor("HG=F", r).last().close, 1e-6)
        // Coffee 7.2 dollars per kilogram are 326.6 US cents per pound, sugar 0.44 are 19.96
        assertEquals(326.59, lastValueOf("KC=F"), 0.01)
        assertEquals(19.96, lastValueOf("SB=F"), 0.01)
        // Cocoa 5.5 dollars per kilogram are 5,500 dollars per tonne
        assertEquals(5500.0, lastValueOf("CC=F"), 1e-9)
        // Maize 230 dollars per tonne are 584.2 US cents per bushel, wheat 262 are 713.0
        assertEquals(584.23, lastValueOf("ZC=F"), 0.01)
        assertEquals(713.04, lastValueOf("ZW=F"), 0.01)
        assertTrue(PinkSheetKurse.candlesFor("CL=F", r).isEmpty())
    }

    @Test fun candlesAreMonthlyOnTheFirst() {
        val k = PinkSheetKurse.candlesFor("GC=F", PinkSheetKurse.readFrom(xlsx())!!)
        assertEquals(listOf(dayOf("2026-08-01"), dayOf("2026-09-01"), dayOf("2026-10-01")), k.map { it.t / TAG })
        assertTrue(k.all { it.open == it.close && it.high == it.close && it.low == it.close })
    }

    // ------------------------------------------------------------ Source

    private class Netz(var seite: String?, var bytes: ByteArray?) {
        var seitenAbrufe = 0
        var dateiAbrufe = 0
        suspend fun pageFor(url: String): String? { seitenAbrufe++; return seite }
        suspend fun fileOf(url: String): ByteArray? { dateiAbrufe++; return bytes }
    }

    private val SEITE = "<a href=\"https://thedocs.worldbank.org/en/doc/x-1/related/CMO-Historical-Data-Monthly.xlsx\">x</a>"

    @Test fun sourceDeliversOnlyMonthlyCandles() = runBlocking {
        val n = Netz(SEITE, xlsx())
        val q = PinkSheetQuelle(n::pageFor, n::fileOf) { dayOf("2026-11-05") * TAG }
        assertEquals(3, q.candlesFor("GC=F", "max", "1mo").candles.size)
        assertEquals(2, q.candlesFor("GC=F", "1mo", "1mo").candles.size)
        // No current price, no daily and weekly candles, nothing for foreign tickers
        assertTrue(q.pricesOf(listOf("GC=F")).isEmpty())
        assertTrue(q.candlesFor("GC=F", "1y", "1d").candles.isEmpty())
        assertTrue(q.candlesFor("GC=F", "1y", "1wk").candles.isEmpty())
        assertTrue(q.candlesFor("CL=F", "max", "1mo").candles.isEmpty())
        val z = q.candlesInRange("GC=F", dayOf("2026-09-01") * TAG, dayOf("2026-10-31") * TAG, "1mo").candles
        assertEquals(listOf(4100.0, 4105.0), z.map { it.close })
        // One page and one file for everything
        assertEquals(1, n.seitenAbrufe)
        assertEquals(1, n.dateiAbrufe)
    }

    @Test fun fileStaysCachedForADay() = runBlocking {
        var jetzt = dayOf("2026-11-05") * TAG
        val n = Netz(SEITE, xlsx())
        val q = PinkSheetQuelle(n::pageFor, n::fileOf) { jetzt }
        q.candlesFor("GC=F", "max", "1mo")
        jetzt += 23 * 3_600_000L
        q.candlesFor("SI=F", "max", "1mo")
        assertEquals(1, n.dateiAbrufe)
        jetzt += 2 * 3_600_000L
        q.candlesFor("SI=F", "max", "1mo")
        assertEquals(2, n.dateiAbrufe)
    }

    @Test fun failureOrForeignPageGivesEmptyAndWaitsHalfHour() = runBlocking {
        var jetzt = dayOf("2026-11-05") * TAG
        val n = Netz("<html>keine Datei</html>", xlsx())
        val q = PinkSheetQuelle(n::pageFor, n::fileOf) { jetzt }
        assertTrue(q.candlesFor("GC=F", "max", "1mo").candles.isEmpty())
        assertTrue(q.candlesFor("GC=F", "max", "1mo").candles.isEmpty())
        assertEquals(1, n.seitenAbrufe)
        assertEquals(0, n.dateiAbrufe)
        jetzt += 31 * 60_000L
        n.seite = SEITE
        assertEquals(3, q.candlesFor("GC=F", "max", "1mo").candles.size)
        assertEquals(2, n.seitenAbrufe)
        // File not loadable
        val n2 = Netz(SEITE, null)
        assertTrue(PinkSheetQuelle(n2::pageFor, n2::fileOf) { jetzt }.candlesFor("GC=F", "max", "1mo").candles.isEmpty())
        // Not an Excel file
        val n3 = Netz(SEITE, "<html>Fehler</html>".toByteArray())
        assertTrue(PinkSheetQuelle(n3::pageFor, n3::fileOf) { jetzt }.candlesFor("GC=F", "max", "1mo").candles.isEmpty())
    }

    // ------------------------------------------------------------ Ranking

    @Test fun onlyInCommodityDailyBandBehindEia() {
        assertEquals(listOf("yahoo", "eia", "pinksheet", "eigene"), Quellenrang.sourcePriority(Datenart.HISTORIE_TAGE, Klasse.ROHSTOFF).map { it.quelle })
        for (art in Datenart.values()) for (k in Klasse.values()) {
            if (art == Datenart.HISTORIE_TAGE && k == Klasse.ROHSTOFF) continue
            assertTrue("$art $k", Quellenrang.sourcePriority(art, k).none { it.quelle == "pinksheet" })
        }
        val kette = Quellenrang.chainOf(Datenart.HISTORIE_TAGE, strikt = true)
        assertTrue(kette.indexOf("eia") < kette.indexOf("pinksheet") && kette.indexOf("pinksheet") < kette.indexOf("eigene"))
        assertEquals("pinksheet", Quellenrang.sourceByDisplayName(PinkSheetKurse.NAME)?.schluessel)
        assertEquals("thedocs.worldbank.org", Quellenrang.quelle("pinksheet")?.hosts?.single())
    }
}
