package app.tryfolio.engine

import app.tryfolio.i18n.LaenderIndizes084Texte
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Korruptionswahrnehmung (Transparency International, CC BY-ND 4.0) in den Ranglisten: Punkte und Rang genau wie veroeffentlicht.
class Fassung084TiKorruptionTest {
    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private fun repoDatei(name: String): File = listOf(File(name), File("../$name")).first { it.exists() }

    private fun laenderCodes(): Set<String> =
        Json.parseToJsonElement(asset("globus/laender.json").readText(Charsets.UTF_8)).jsonObject.getValue("c").jsonArray
            .map { ((it as JsonArray)[1] as JsonPrimitive).content }.toSet()

    private val hauptRang = """{"stand":"2026-11-12","i":{"hdi":{"AAA":[2023,0.9]}},"hdiAb":2021,"hdi":{}}"""

    @Test fun rangKommtAusDerDateiUndWirdNichtGezaehlt() {
        // Absichtlich ein Rang, den eine eigene Zaehlung nie ergeben haette: er muss unveraendert erscheinen
        val ti = """{"stand":"2026-02-10","i":{"korr":{"AAA":[2025,89,1],"BBB":[2025,40,7],"CCC":[2025,40,7],"DDD":[2025,8,181]}}}"""
        val d = Ranglisten.lesen(hauptRang, null, ti)!!
        val k = Ranglisten.Index.KORRUPTION
        assertEquals(1, Ranglisten.platz(d, k, "AAA")!!.rang)
        assertEquals(7, Ranglisten.platz(d, k, "BBB")!!.rang)
        assertEquals(7, Ranglisten.platz(d, k, "CCC")!!.rang)
        assertEquals(181, Ranglisten.platz(d, k, "DDD")!!.rang)
        assertEquals(4, Ranglisten.platz(d, k, "DDD")!!.von)
        assertEquals(40.0, Ranglisten.platz(d, k, "BBB")!!.wert.wert, 0.0)
        assertEquals(0, k.stellen)
        assertEquals(k, Ranglisten.Index.entries.last())
    }

    @Test fun ohneRangInDerDateiBleibtDieZaehlungDerAnderenIndizes() {
        val wipo = """{"i":{"innov":{"AAA":[2025,60.0],"BBB":[2025,45.5],"CCC":[2025,45.5]}}}"""
        val d = Ranglisten.lesen(hauptRang, wipo)!!
        assertNull(d.indizes.getValue(Ranglisten.Index.INNOVATION).getValue("AAA").rang)
        assertEquals(2, Ranglisten.platz(d, Ranglisten.Index.INNOVATION, "CCC")!!.rang)
    }

    @Test fun kaputterRangVerwirftNurDieZusatzdatei() {
        for (r in listOf("0", "-3", "\"x\"", "1.5", "null")) {
            val ti = """{"i":{"korr":{"AAA":[2025,89,$r]}}}"""
            val d = Ranglisten.lesen(hauptRang, ti)
            assertNotNull(r, d)
            assertNull(r, Ranglisten.platz(d!!, Ranglisten.Index.KORRUPTION, "AAA"))
            assertEquals(1, Ranglisten.platz(d, Ranglisten.Index.HDI, "AAA")!!.rang)
        }
    }

    private fun xlsx(vararg zeilen: List<String>): ByteArray {
        val strings = ArrayList<String>()
        fun si(t: String): Int = strings.indexOf(t).takeIf { it >= 0 } ?: run { strings += t; strings.size - 1 }
        val sheet = StringBuilder("<worksheet><sheetData>")
        zeilen.forEachIndexed { r, z ->
            sheet.append("<row r=\"${r + 1}\">")
            z.forEachIndexed { c, v ->
                val ref = "ABCDEFG"[c] + "${r + 1}"
                if (v.toDoubleOrNull() != null) sheet.append("<c r=\"$ref\"><v>$v</v></c>")
                else if (v.isNotEmpty()) sheet.append("<c r=\"$ref\" t=\"s\"><v>${si(v)}</v></c>")
            }
            sheet.append("</row>")
        }
        sheet.append("</sheetData></worksheet>")
        val dateien = linkedMapOf(
            "xl/workbook.xml" to "<workbook><sheets><sheet name=\"Info\" sheetId=\"1\" r:id=\"rId2\"/><sheet name=\"CPI2025\" sheetId=\"12\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id=\"rId1\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Target=\"worksheets/sheet2.xml\"/></Relationships>",
            "xl/sharedStrings.xml" to "<sst>" + strings.joinToString("") { "<si><t>$it</t></si>" } + "</sst>",
            "xl/worksheets/sheet1.xml" to sheet.toString(),
            "xl/worksheets/sheet2.xml" to "<worksheet><sheetData><row r=\"1\"><c r=\"B1\"><v>1</v></c></row></sheetData></worksheet>",
        )
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { z ->
            for ((n, t) in dateien) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
        }
        return out.toByteArray()
    }

    private val kopf = listOf("Country / Territory", "ISO3", "Region", "CPI 2025 score", "Rank")

    @Test fun laufzeitDateiUebernimmtPunkteUndRangUnveraendert() {
        val x = xlsx(
            listOf("Corruption Perceptions Index 2025: Global results"), listOf(), kopf,
            listOf("Denmark", "DNK", "WE/EU", "89", "1"), listOf("Finland", "FIN", "WE/EU", "88", "2"),
            listOf("Norway", "NOR", "WE/EU", "81", "4"), listOf("New Zealand", "NZL", "AP", "81", "4"),
            listOf("Somalia", "SOM", "SSA", "9", "181"), listOf("South Sudan", "SSD", "SSA", "9", "181"),
        )
        val text = app.tryfolio.market.TiKorruptionAbruf.ausXlsx(x, 2025, "2026-12-01", minLaender = 5)!!
        val d = Ranglisten.lesen(asset(Ranglisten.DATEI).readText(Charsets.UTF_8), null, text)!!
        val alle = d.indizes.getValue(Ranglisten.Index.KORRUPTION)
        assertEquals(6, alle.size)
        assertEquals(89.0, alle.getValue("DNK").wert, 0.0)
        assertEquals(1, Ranglisten.platz(d, Ranglisten.Index.KORRUPTION, "DNK")!!.rang)
        // gleiche Punkte, gleicher von der Quelle genannter Rang (kein eigenes Zaehlen)
        assertEquals(4, Ranglisten.platz(d, Ranglisten.Index.KORRUPTION, "NOR")!!.rang)
        assertEquals(4, Ranglisten.platz(d, Ranglisten.Index.KORRUPTION, "NZL")!!.rang)
        assertEquals(181, Ranglisten.platz(d, Ranglisten.Index.KORRUPTION, "SSD")!!.rang)
        assertTrue(alle.values.all { it.jahr == 2025 })
        assertTrue(text.contains("CC BY-ND 4.0"))
    }

    @Test fun laufzeitDateiVerwirftFalscheDateien() {
        val zuWenig = xlsx(kopf, listOf("Denmark", "DNK", "WE/EU", "89", "1"))
        assertNull(app.tryfolio.market.TiKorruptionAbruf.ausXlsx(zuWenig, 2025, "2026-12-01"))
        // anderes Jahr: Blatt CPI2026 fehlt
        assertNull(app.tryfolio.market.TiKorruptionAbruf.ausXlsx(zuWenig, 2026, "2026-12-01", minLaender = 1))
        // Punkte ausserhalb 0 bis 100 oder gebrochen und Rang 0 zaehlen nicht
        val schlecht = xlsx(kopf, listOf("A", "AAA", "X", "101", "1"), listOf("B", "BBB", "X", "50.5", "2"), listOf("C", "CCC", "X", "50", "0"))
        assertNull(app.tryfolio.market.TiKorruptionAbruf.ausXlsx(schlecht, 2025, "2026-12-01", minLaender = 1))
        assertNull(app.tryfolio.market.TiKorruptionAbruf.ausXlsx(byteArrayOf(1, 2, 3), 2025, "2026-12-01", minLaender = 1))
    }

    @Test fun adresseStehtAufDerSeiteDerAusgabe() {
        val html = """<a href="https://images.transparencycdn.org/images/CPI2025_Results.xlsx">XLSX</a> <a href="https://images.transparencycdn.org/images/CPI2024_Results.xlsx">alt</a>"""
        assertEquals("https://images.transparencycdn.org/images/CPI2025_Results.xlsx", app.tryfolio.market.TiKorruptionAbruf.adresse(html, 2025))
        assertNull(app.tryfolio.market.TiKorruptionAbruf.adresse(html, 2026))
    }

    @Test fun dateiWirdNichtMehrMitgeliefert() {
        val n = "globus/ranglisten-ti.json"
        assertFalse(n in Alter.dateien())
        assertFalse(Datenbuendel.SCHEMA.containsKey(n))
        assertFalse(File(asset("globus/laender.json").parentFile, "ranglisten-ti.json").exists())
        assertFalse(repoDatei("tools/daten/dateien.json").readText(Charsets.UTF_8).contains(n))
        assertEquals(listOf("globus/ranglisten-wipo.json"), Ranglisten.ZUSATZ)
    }

    @Test fun texteNennenQuelleUndLizenz() {
        for (deutsch in listOf(true, false)) {
            for (k in listOf("korr.name", "korr.kurz", "korr.info", "quelle.ti", "quelle.tiLizenz")) {
                val t = LaenderIndizes084Texte.text(deutsch, k, "2025")
                assertTrue(k, t.isNotBlank())
                assertFalse("Gedankenstrich in $k", t.contains('—') || t.contains('–'))
                assertFalse("Semikolon in $k", t.contains(';'))
                assertFalse("Fragezeichen in $k", t.contains('?'))
            }
            assertEquals("Transparency International, Corruption Perceptions Index 2025, CC BY-ND 4.0", LaenderIndizes084Texte.text(deutsch, "quelle.ti", "2025"))
            assertTrue(LaenderIndizes084Texte.text(deutsch, "korr.info").contains("creativecommons.org/licenses/by-nd/4.0"))
        }
    }

    @Test fun nennungInDerQuellenlisteUndImQuellenAnhang() {
        val notice = repoDatei("NOTICE").readText(Charsets.UTF_8).replace(Regex("\\s+"), " ")
        assertTrue(notice.contains("Transparency International, Corruption Perceptions Index (https://www.transparency.org/en/cpi/), licensed"))
        assertTrue(notice.contains("Creative Commons Attribution-NoDerivatives 4.0 International license (https://creativecommons.org/licenses/by-nd/4.0/)"))
        assertTrue(notice.contains("fetches at runtime"))
        assertFalse(notice.contains("globus/ranglisten-ti.json"))
        val ti = app.tryfolio.ui.WaehrungQuellen.ti(2025)
        assertEquals("https://www.transparency.org/en/cpi/2025", ti[0].url)
        assertEquals("https://creativecommons.org/licenses/by-nd/4.0/", ti[1].url)
    }
}
