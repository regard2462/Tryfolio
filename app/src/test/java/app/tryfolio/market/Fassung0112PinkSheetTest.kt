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

// Monatsmittel aus dem Pink Sheet der Weltbank: Adresse aus der Seite, Excel-Datei lesen, Einheiten umrechnen, Monatskerzen,
// Zwischenspeicher und Platz in der Rangfolge. Die Datei ist erfunden und im Test aufgebaut, kein Netz.
class Fassung0112PinkSheetTest {

    private val TAG = 86_400_000L

    // Gemeinsame Texte der Datei: 0 und 1 Kopf, ab 2 die Monate, danach Zeichen fuer fehlende Werte
    private val TEXTE = listOf("Gold", "Copper", "Coffee, Arabica", "Crude oil, Brent", "Silver **", "Maize", "Sugar, world", "Cocoa", "Wheat, US SRW", "Platinum",
        "2026M08", "2026M09", "2026M10", "…", "World Bank Commodity Price Data (The Pink Sheet)")

    private fun zelle(ref: String, s: Int) = "<c r=\"$ref\" t=\"s\"><v>$s</v></c>"
    private fun zahl(ref: String, v: Double) = "<c r=\"$ref\"><v>$v</v></c>"

    // Spalten B bis K: Gold, Kupfer, Kaffee, Brent, Silber, Mais, Zucker, Kakao, Weizen, Platin
    private fun blatt(): String {
        val sp = listOf("B", "C", "D", "E", "F", "G", "H", "I", "J", "K")
        // Reihenfolge der Texte oben: 0 Gold, 1 Copper, 2 Coffee, 3 Brent, 4 Silver **, 5 Maize, 6 Sugar, 7 Cocoa, 8 Wheat, 9 Platinum
        val kopf = "<row r=\"5\">" + sp.mapIndexed { i, c -> zelle("${c}5", i) }.joinToString("") + "</row>"
        fun monat(r: Int, t: Int, werte: List<Double?>) = "<row r=\"$r\">" + zelle("A$r", t) +
            sp.indices.joinToString("") { i -> werte[i]?.let { zahl("${sp[i]}$r", it) } ?: zelle("${sp[i]}$r", 13) } + "</row>"
        return "<worksheet><sheetData><row r=\"1\">" + zelle("A1", 14) + "</row>" + kopf +
            monat(7, 10, listOf(4000.0, 14000.0, 7.0, 120.0, 55.0, 220.0, 0.40, 5.0, 250.0, 1600.0)) +
            monat(8, 11, listOf(4100.0, 14500.0, 7.4, 125.0, 57.0, 226.5, 0.43, 5.75, 260.3, 1621.0)) +
            monat(9, 12, listOf(4105.0, null, 7.2, null, 58.0, 230.0, 0.44, 5.5, 262.0, 1630.0)) +
            "</sheetData></worksheet>"
    }

    private fun xlsx(sheetName: String = "Monthly Prices"): ByteArray {
        val aus = ByteArrayOutputStream()
        ZipOutputStream(aus).use { z ->
            fun datei(n: String, t: String) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
            datei("xl/workbook.xml", "<workbook xmlns:r=\"x\"><sheets><sheet name=\"Mismatch Details\" sheetId=\"22\" r:id=\"rId1\"/><sheet name=\"$sheetName\" sheetId=\"24\" r:id=\"rId2\"/></sheets></workbook>")
            datei("xl/_rels/workbook.xml.rels", "<Relationships><Relationship Id=\"rId1\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Target=\"worksheets/sheet2.xml\"/></Relationships>")
            datei("xl/worksheets/sheet1.xml", "<worksheet><sheetData></sheetData></worksheet>")
            datei("xl/worksheets/sheet2.xml", blatt())
            datei("xl/sharedStrings.xml", "<sst>" + TEXTE.joinToString("") { "<si><t>$it</t></si>" } + "</sst>")
        }
        return aus.toByteArray()
    }

    private fun tag(t: String) = LocalDate.parse(t).toEpochDay()

    // ------------------------------------------------------------ Adresse und Zuordnung

    @Test fun adresseAusDerSeite() {
        val seite = "<a href=\"https://thedocs.worldbank.org/en/doc/abc123-0050012026/related/CMO-Historical-Data-Monthly.xlsx\">Monthly</a>" +
            "<a href=\"https://thedocs.worldbank.org/en/doc/abc123-0050012026/related/CMO-Historical-Data-Annual.xlsx\">Annual</a>"
        assertEquals("https://thedocs.worldbank.org/en/doc/abc123-0050012026/related/CMO-Historical-Data-Monthly.xlsx", PinkSheetKurse.dateiAdresse(seite))
        assertNull(PinkSheetKurse.dateiAdresse("<html>nichts</html>"))
        assertNull(PinkSheetKurse.dateiAdresse("https://fremd.example/CMO-Historical-Data-Monthly.xlsx"))
    }

    @Test fun nurDieZugeordnetenKuerzel() {
        for (s in listOf("GC=F", "SI=F", "PL=F", "HG=F", "KC=F", "SB=F", "CC=F", "ZC=F", "ZW=F")) assertNotNull(s, PinkSheetKurse.spalte(s))
        // Erdoel und Erdgas hat die EIA, Palladium fuehrt das Blatt nicht
        for (s in listOf("CL=F", "BZ=F", "NG=F", "PA=F", "AAPL", "")) assertNull(s, PinkSheetKurse.spalte(s))
    }

    // ------------------------------------------------------------ Datei lesen

    @Test fun monatsreiheAusDerDatei() {
        val r = PinkSheetKurse.lesen(xlsx())!!
        // Brent gehoert nicht zur Zuordnung
        assertNull(r["Crude oil, Brent"])
        assertEquals(listOf(tag("2026-08-01") to 4000.0, tag("2026-09-01") to 4100.0, tag("2026-10-01") to 4105.0), r["Gold"])
        // Sternchen am Namen fallen weg, das Zeichen fuer fehlende Werte ist keine Zahl
        assertEquals(3, r["Silver"]!!.size)
        assertEquals(2, r["Copper"]!!.size)
    }

    @Test fun andererAufbauGibtNull() {
        assertNull(PinkSheetKurse.lesen(xlsx("Anderes Blatt")))
        assertNull(PinkSheetKurse.lesen("<html>Fehler</html>".toByteArray()))
        assertNull(PinkSheetKurse.lesen(ByteArray(0)))
    }

    @Test fun einheitenUmrechnen() {
        val r = PinkSheetKurse.lesen(xlsx())!!
        fun letzter(s: String) = PinkSheetKurse.kerzen(s, r).last().close
        // Feinunze bleibt, Kupfer von Dollar je Tonne auf Dollar je Pfund
        assertEquals(4105.0, letzter("GC=F"), 1e-9)
        assertEquals(58.0, letzter("SI=F"), 1e-9)
        assertEquals(14500.0 / 2204.62262, PinkSheetKurse.kerzen("HG=F", r).last().close, 1e-6)
        // Kaffee 7,2 Dollar je Kilogramm sind 326,6 US-Cent je Pfund, Zucker 0,44 sind 19,96
        assertEquals(326.59, letzter("KC=F"), 0.01)
        assertEquals(19.96, letzter("SB=F"), 0.01)
        // Kakao 5,5 Dollar je Kilogramm sind 5.500 Dollar je Tonne
        assertEquals(5500.0, letzter("CC=F"), 1e-9)
        // Mais 230 Dollar je Tonne sind 584,2 US-Cent je Bushel, Weizen 262 sind 713,0
        assertEquals(584.23, letzter("ZC=F"), 0.01)
        assertEquals(713.04, letzter("ZW=F"), 0.01)
        assertTrue(PinkSheetKurse.kerzen("CL=F", r).isEmpty())
    }

    @Test fun kerzenSindMonatskerzenAmErsten() {
        val k = PinkSheetKurse.kerzen("GC=F", PinkSheetKurse.lesen(xlsx())!!)
        assertEquals(listOf(tag("2026-08-01"), tag("2026-09-01"), tag("2026-10-01")), k.map { it.t / TAG })
        assertTrue(k.all { it.open == it.close && it.high == it.close && it.low == it.close })
    }

    // ------------------------------------------------------------ Quelle

    private class Netz(var seite: String?, var bytes: ByteArray?) {
        var seitenAbrufe = 0
        var dateiAbrufe = 0
        suspend fun seite(url: String): String? { seitenAbrufe++; return seite }
        suspend fun datei(url: String): ByteArray? { dateiAbrufe++; return bytes }
    }

    private val SEITE = "<a href=\"https://thedocs.worldbank.org/en/doc/x-1/related/CMO-Historical-Data-Monthly.xlsx\">x</a>"

    @Test fun quelleLiefertNurMonatskerzen() = runBlocking {
        val n = Netz(SEITE, xlsx())
        val q = PinkSheetQuelle(n::seite, n::datei) { tag("2026-11-05") * TAG }
        assertEquals(3, q.kerzen("GC=F", "max", "1mo").candles.size)
        assertEquals(2, q.kerzen("GC=F", "1mo", "1mo").candles.size)
        // Kein laufender Kurs, keine Tages- und Wochenkerzen, nichts fuer fremde Kuerzel
        assertTrue(q.kurse(listOf("GC=F")).isEmpty())
        assertTrue(q.kerzen("GC=F", "1y", "1d").candles.isEmpty())
        assertTrue(q.kerzen("GC=F", "1y", "1wk").candles.isEmpty())
        assertTrue(q.kerzen("CL=F", "max", "1mo").candles.isEmpty())
        val z = q.kerzenZwischen("GC=F", tag("2026-09-01") * TAG, tag("2026-10-31") * TAG, "1mo").candles
        assertEquals(listOf(4100.0, 4105.0), z.map { it.close })
        // Eine Seite und eine Datei fuer alles
        assertEquals(1, n.seitenAbrufe)
        assertEquals(1, n.dateiAbrufe)
    }

    @Test fun dateiBleibtEinenTagImSpeicher() = runBlocking {
        var jetzt = tag("2026-11-05") * TAG
        val n = Netz(SEITE, xlsx())
        val q = PinkSheetQuelle(n::seite, n::datei) { jetzt }
        q.kerzen("GC=F", "max", "1mo")
        jetzt += 23 * 3_600_000L
        q.kerzen("SI=F", "max", "1mo")
        assertEquals(1, n.dateiAbrufe)
        jetzt += 2 * 3_600_000L
        q.kerzen("SI=F", "max", "1mo")
        assertEquals(2, n.dateiAbrufe)
    }

    @Test fun fehlschlagOderFremdeSeiteGibtLeerUndWartetEineHalbeStunde() = runBlocking {
        var jetzt = tag("2026-11-05") * TAG
        val n = Netz("<html>keine Datei</html>", xlsx())
        val q = PinkSheetQuelle(n::seite, n::datei) { jetzt }
        assertTrue(q.kerzen("GC=F", "max", "1mo").candles.isEmpty())
        assertTrue(q.kerzen("GC=F", "max", "1mo").candles.isEmpty())
        assertEquals(1, n.seitenAbrufe)
        assertEquals(0, n.dateiAbrufe)
        jetzt += 31 * 60_000L
        n.seite = SEITE
        assertEquals(3, q.kerzen("GC=F", "max", "1mo").candles.size)
        assertEquals(2, n.seitenAbrufe)
        // Datei nicht ladbar
        val n2 = Netz(SEITE, null)
        assertTrue(PinkSheetQuelle(n2::seite, n2::datei) { jetzt }.kerzen("GC=F", "max", "1mo").candles.isEmpty())
        // Keine Excel-Datei
        val n3 = Netz(SEITE, "<html>Fehler</html>".toByteArray())
        assertTrue(PinkSheetQuelle(n3::seite, n3::datei) { jetzt }.kerzen("GC=F", "max", "1mo").candles.isEmpty())
    }

    // ------------------------------------------------------------ Rangfolge

    @Test fun nurImTagesbandDerRohstoffeHinterDerEia() {
        assertEquals(listOf("yahoo", "eia", "pinksheet", "eigene"), Quellenrang.rangfolge(Datenart.HISTORIE_TAGE, Klasse.ROHSTOFF).map { it.quelle })
        for (art in Datenart.values()) for (k in Klasse.values()) {
            if (art == Datenart.HISTORIE_TAGE && k == Klasse.ROHSTOFF) continue
            assertTrue("$art $k", Quellenrang.rangfolge(art, k).none { it.quelle == "pinksheet" })
        }
        val kette = Quellenrang.kette(Datenart.HISTORIE_TAGE, strikt = true)
        assertTrue(kette.indexOf("eia") < kette.indexOf("pinksheet") && kette.indexOf("pinksheet") < kette.indexOf("eigene"))
        assertEquals("pinksheet", Quellenrang.quelleZuAnzeige(PinkSheetKurse.NAME)?.schluessel)
        assertEquals("thedocs.worldbank.org", Quellenrang.quelle("pinksheet")?.hosts?.single())
    }
}
