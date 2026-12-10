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

// Umrechnen der Excel-Datei der Jorda-Schularick-Taylor Macrohistory Database in den Aufbau von HistorieJst. Der Auszug ist
// synthetisch (JstXlsxBau aus den erfundenen Zeilen von JstTestdaten, Jahre 1915 bis 1935 fuer Deutschland, die USA und Kanada);
// die erwarteten Werte rechnen die Formeln von JstTestdaten unabhaengig nach.
class HistorieJstAbrufTest {

    private fun auszug(): ByteArray {
        val alle = JstTestdaten.zeilen()
        val kopf = alle.first()
        val zeilen = listOf(kopf) + alle.drop(1).filter { it[0] in setOf("DEU", "USA", "CAN") && it.getValue(1).toInt() in 1915..1935 }
        return JstXlsxBau.bauen(zeilen)
    }

    private fun runde(x: Double) = Math.rint(x * 10000.0) / 10000.0

    // Reale Rendite wie die Originalrechnung: nominal gegen die Preissteigerung des Jahres
    private fun real(nominal: Double, a3: String, j: Int): Double = runde((1.0 + nominal) / (JstTestdaten.preis(a3, j) / JstTestdaten.preis(a3, j - 1)) - 1.0)

    private fun jahre(l: HistorieJst.Land, a: Art): List<Pair<Int, Double>> =
        l.reihen.getValue(a).mapIndexedNotNull { i, x -> x?.let { (l.von + i) to it } }

    @Test fun auszugWirdWieDieOriginalrechnungUmgerechnet() {
        val text = HistorieJstAbruf.ausXlsx(auszug(), "2026-11-29", "R6", minLaender = 3, minJahre = 5)
        val d = HistorieJst.lesen(text!!)!!
        assertEquals("2026-11-29", d.stand)
        assertEquals(1935, d.ende)
        assertEquals(setOf("CAN", "DEU", "USA"), d.laender.keys)
        assertEquals(2, d.zitat.size)
        assertTrue(d.lizenz.contains("CC BY-NC-SA 4.0") && d.lizenz.contains("R6"))
        val deu = d.laender.getValue("DEU")
        assertEquals(1871, deu.von)
        assertEquals(1922 to 1924, deu.leer)
        // Jahre ohne Luecke und mit Vorjahrespreis: 1916 bis 1921 und 1925 bis 1935 (1922 bis 1924 sind ausgelassen)
        val jahreDeu = (1916..1921).toList() + (1925..1935).toList()
        assertEquals(jahreDeu, jahre(deu, Art.AKTIEN).map { it.first })
        for ((j, w) in jahre(deu, Art.AKTIEN)) assertEquals("Aktien $j", real(JstTestdaten.aktien("DEU", j), "DEU", j), w, 1e-9)
        // Preise: das Jahr nach der Luecke rechnet mit dem Preisindex des Vorjahrs
        for ((j, w) in jahre(deu, Art.INFLATION)) assertEquals("Preise $j", runde(JstTestdaten.preis("DEU", j) / JstTestdaten.preis("DEU", j - 1) - 1.0), w, 1e-9)
        assertEquals(jahreDeu, jahre(deu, Art.INFLATION).map { it.first })
        assertEquals(listOf(1915..1921, 1925..1935).flatMap { it.toList() }, deu.kredit.mapIndexedNotNull { i, x -> x?.let { deu.von + i } })
        val kr1915 = JstTestdaten.kredit("DEU", 1915).let { (k, b) -> k / b * 100.0 }
        assertEquals(kr1915, deu.kredit.mapIndexedNotNull { i, x -> x?.let { (deu.von + i) to it } }.first().second, 0.051)
        val usa = d.laender.getValue("USA")
        assertEquals((1916..1935).toList(), jahre(usa, Art.AKTIEN).map { it.first })
        for ((j, w) in jahre(usa, Art.AKTIEN)) assertEquals("USA $j", real(JstTestdaten.aktien("USA", j), "USA", j), w, 1e-9)
        assertEquals(JstTestdaten.krisen("USA").filter { it in 1915..1935 }, usa.krisen)
        val letzte = HistorieJst.letzterKredit(usa)!!
        assertEquals(1935, letzte.first)
        assertEquals(JstTestdaten.kredit("USA", 1935).let { (k, b) -> k / b * 100.0 }, letzte.second, 0.051)
        // Kanada: keine Renditespalten in der Quelle, nur Preise und Kredit
        val can = d.laender.getValue("CAN")
        assertNull(can.reihen[Art.AKTIEN])
        assertNull(can.reihen[Art.ANLEIHEN])
        assertEquals((1916..1935).toList(), jahre(can, Art.INFLATION).map { it.first })
        assertEquals(JstTestdaten.krisen("CAN").filter { it in 1915..1935 }, can.krisen)
    }

    @Test fun zuKleineTabelleOderFehlendeSpaltenGebenKeineDatei() {
        // Mit den Grenzen fuer die ganze Datenbank ist der Auszug zu klein
        assertNull(HistorieJstAbruf.ausXlsx(auszug(), "2026-11-29"))
        val zeilen = JstTestdaten.zeilen()
        assertNotNull(HistorieJstAbruf.umrechnen(zeilen, "2026-11-29"))
        // Eine Spalte fehlt
        val ohneCpi = zeilen.map { z -> z.filterKeys { it != 2 } }
        assertNull(HistorieJstAbruf.umrechnen(ohneCpi, "2026-11-29"))
        assertNull(HistorieJstAbruf.umrechnen(emptyList(), "2026-11-29"))
        // Zu wenige Laender
        assertNull(HistorieJstAbruf.umrechnen(zeilen.filter { it[0] == "iso" || it[0] in listOf("USA", "DEU") }, "2026-11-29"))
        // Kein Excel: andere Bytes und eine Pruefseite
        assertNull(HistorieJstAbruf.ausXlsx("kein zip".toByteArray(), "2026-11-29"))
        assertNull(HistorieJstAbruf.ausXlsx("<html><body>Bitte bestaetigen</body></html>".toByteArray(), "2026-11-29"))
    }

    @Test fun beispieltabelleErgibtDieDateiMitAllenLaendern() {
        val d = JstTestdaten.datei
        assertEquals(18, d.laender.size)
        assertEquals(2020, d.ende)
        // Australien: „NA“ bei den Aktien bis 1875, danach Werte
        val aus = d.laender.getValue("AUS").reihen.getValue(Art.AKTIEN)
        assertTrue((1871..1875).all { aus[it - 1871] == null })
        assertNotNull(aus[1876 - 1871])
        // Die Datei im Text laesst sich erneut lesen und bleibt gleich
        assertEquals(JstTestdaten.text, HistorieJstAbruf.umrechnen(JstTestdaten.zeilen(), "2026-11-29"))
    }

    @Test fun adresseDerNeuestenAusgabeStehtAufDerSeite() {
        val seite = """
            <a href="/app/download/9834512469/JSTdatasetR6.dta?t=1763503850">Stata</a>
            <a href="/app/download/9834512569/JSTdatasetR6.xlsx?t=1763503850">Excel</a>
            <a href="/app/download/111/JSTdatasetR5.xlsx?t=1">Excel R5</a>
            <a href="/app/download/9834516169/JST_documentationR6.pdf?t=1676279836">Dokumentation</a>
        """.trimIndent()
        assertEquals("https://www.macrohistory.net/app/download/9834512569/JSTdatasetR6.xlsx?t=1763503850" to "R6", HistorieJstAbruf.adresse(seite))
        // Die hoechste Nummer gewinnt, auch zweistellig
        val neu = seite + """<a href="https://www.macrohistory.net/app/download/222/JSTdatasetR10.xlsx">Excel R10</a>"""
        assertEquals("https://www.macrohistory.net/app/download/222/JSTdatasetR10.xlsx" to "R10", HistorieJstAbruf.adresse(neu))
        assertNull(HistorieJstAbruf.adresse("<html>nichts</html>"))
        assertNull(HistorieJstAbruf.adresse("""<a href="/app/download/9834512469/JSTdatasetR6.dta">Stata</a>"""))
    }

    @Test fun laderLiestDenGespeichertenStandUndFragtOhneNetzNichtNach() = runBlocking {
        val ordner = Files.createTempDirectory("jst").toFile()
        try {
            // Das Netz darf nicht angefragt werden: der Beschaffer wirft
            var angefragt = 0
            val lader = HistorieJstAbruf.Lader(ordner) { angefragt++; error("kein Netz") }
            assertNull(lader.laden(false))
            assertEquals(0, angefragt)
            // Ohne gespeicherten Stand und ohne Antwort bleibt das Ergebnis leer, der Fehlschlag haelt weitere Versuche zurueck
            assertNull(lader.laden(true))
            assertNull(lader.laden(true))
            assertEquals(1, angefragt)
            // Gespeicherter Stand
            SichereDatei(File(ordner, "jst.json")).schreiben(JstTestdaten.text.toByteArray(Charsets.UTF_8))
            val frisch = HistorieJstAbruf.Lader(File(ordner.path)) { error("kein Netz") }
            val d = frisch.laden(false)!!
            assertEquals(18, d.laender.size)
            assertEquals("2026-11-29", d.stand)
            // Ein beschaedigter Stand zaehlt nicht
            val kaputt = Files.createTempDirectory("jst").toFile()
            try {
                File(kaputt, "jst.json").writeText("{}")
                assertNull(HistorieJstAbruf.Lader(kaputt) { error("kein Netz") }.laden(false))
            } finally {
                kaputt.deleteRecursively()
            }
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun nennungInQuellenlisteUndQuellenAnhang() {
        val notice = listOf("NOTICE", "../NOTICE").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8).replace(Regex("\\s+"), " ")
        assertTrue(notice.contains("Jordà-Schularick-Taylor Macrohistory Database"))
        assertTrue(notice.contains("fetches the Excel file of the latest release from the site at run time"))
        assertTrue(notice.contains("CC BY-NC-SA 4.0"))
        assertTrue(notice.contains("Òscar Jordà, Moritz Schularick, and Alan M. Taylor. 2017."))
        val q = app.tryfolio.ui.pflichtQuelle("Jordà-Schularick-Taylor Macrohistory Database", HistorieJstAbruf.SEITE)!!
        assertEquals(HistorieJstAbruf.SEITE, q.url)
        assertTrue(q.name.contains("CC BY-NC-SA 4.0"))
        // Der Stand gilt ein Jahr als frisch
        assertEquals(365, HistorieJstAbruf.FRISCH_TAGE)
    }
}
