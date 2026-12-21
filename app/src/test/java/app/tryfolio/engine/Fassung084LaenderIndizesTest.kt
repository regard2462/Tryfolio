package app.tryfolio.engine

import app.tryfolio.i18n.LaenderIndizes084Texte
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import app.tryfolio.ui.requiredSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// new country rows from package 2: WIPO innovation index (rankings, CC BY 4.0), Damodaran country risk premium
// and the FATF grey and black list (CC BY 4.0), both in the risks of the country sheet. Parsers with sample data, the bundled files against known properties.
class Fassung084LaenderIndizesTest {
    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private fun repoFile(name: String): File = listOf(File(name), File("../$name")).first { it.exists() }

    private val hauptRang = """{"stand":"2026-11-12","i":{"hdi":{"AAA":[2023,0.9],"BBB":[2023,0.8]}},"hdiAb":2021,"hdi":{}}"""

    // ------------------------------------------------------------ rankings with additional file

    @Test fun extraFileBringsInnovationIndex() {
        val wipo = """{"stand":"2026-02-20","i":{"innov":{"AAA":[2025,60.0],"BBB":[2025,45.5],"CCC":[2025,45.5],"DDD":[2025,30.1]}}}"""
        val d = Ranglisten.readFrom(hauptRang, wipo)!!
        assertEquals(1, Ranglisten.placeFor(d, Ranglisten.Index.INNOVATION, "AAA")!!.rang)
        // Equal values share the rank
        assertEquals(2, Ranglisten.placeFor(d, Ranglisten.Index.INNOVATION, "BBB")!!.rang)
        assertEquals(2, Ranglisten.placeFor(d, Ranglisten.Index.INNOVATION, "CCC")!!.rang)
        assertEquals(4, Ranglisten.placeFor(d, Ranglisten.Index.INNOVATION, "DDD")!!.rang)
        assertEquals(4, Ranglisten.placeFor(d, Ranglisten.Index.INNOVATION, "DDD")!!.von)
        // order of the slots: the old indices first, innovation last (the three tiles at the top stay)
        assertEquals(listOf(Ranglisten.Index.HDI, Ranglisten.Index.INNOVATION), Ranglisten.indexPlacements(d, "AAA").map { it.index })
        assertEquals(Ranglisten.Index.HUMANKAPITAL.ordinal + 1, Ranglisten.Index.INNOVATION.ordinal)
    }

    @Test fun brokenOrMissingExtraFileOnlyDiscardsItself() {
        for (z in listOf(null, "", "kein json", """{"i":{"innov":{"AAA":[2025,"x"]}}}""", """{"i":{"innov":{"AAA":[2025]}}}""", """{"stand":"2026-02-20"}""")) {
            val d = Ranglisten.readFrom(hauptRang, z)
            assertNotNull(z, d)
            assertNull(Ranglisten.placeFor(d!!, Ranglisten.Index.INNOVATION, "AAA"))
            assertEquals(1, Ranglisten.placeFor(d, Ranglisten.Index.HDI, "AAA")!!.rang)
        }
        // the main file stays strict: an unreadable value there yields no file
        assertNull(Ranglisten.readFrom("""{"stand":"2026-11-12","i":{"hdi":{"AAA":[2023,"x"]}}}"""))
    }

    @Test fun extraDoesNotOverwriteMainFile() {
        val zusatz = """{"i":{"hdi":{"AAA":[2023,0.1]}}}"""
        val d = Ranglisten.readFrom(hauptRang, zusatz)!!
        assertEquals(0.9, d.indizes.getValue(Ranglisten.Index.HDI).getValue("AAA").wert, 1e-12)
    }

    @Test fun wipoFileCoversTheEconomies() {
        val text = asset("globus/ranglisten-wipo.json").readText(Charsets.UTF_8)
        val d = Ranglisten.readFrom(mainFileText(), text)!!
        val alle = d.indizes.getValue(Ranglisten.Index.INNOVATION)
        assertTrue(alle.size in 130..150)
        assertTrue(alle.values.all { it.jahr == 2025 && it.wert in 0.0..100.0 })
        // three decimals stored (with one decimal 20 ranks did not match the source), one is displayed
        assertEquals(1, Ranglisten.Index.INNOVATION.stellen)
        assertEquals(55.455, alle.getValue("DEU").wert, 1e-9)
        // known property of the source: Switzerland leads, Germany is in the upper quarter
        assertEquals(1, Ranglisten.placeFor(d, Ranglisten.Index.INNOVATION, "CHE")!!.rang)
        val de = Ranglisten.placeFor(d, Ranglisten.Index.INNOVATION, "DEU")!!
        assertTrue(de.rang in 5..25)
        assertEquals(alle.size, de.von)
        // every code exists as a country of the app
        assertTrue(alle.keys.all { it in countryCodes() })
    }

    private fun mainFileText() = asset(Ranglisten.DATEI).readText(Charsets.UTF_8)

    private fun countryCodes(): Set<String> =
        Json.parseToJsonElement(asset("globus/laender.json").readText(Charsets.UTF_8)).jsonObject.getValue("c").jsonArray
            .map { (it as JsonArray)[1].let { c -> (c as JsonPrimitive).content } }.toSet()

    // ------------------------------------------------------------ country premium

    private val praemieBeispiel = """{"stand":"2026-02-16","schema":1,"bezug":"2026-01","reife":4.23,"us":4.46,
        "l":{"DEU":[0.0,4.23,0.0,0],"BGR":[2.07,6.3,1.36,0],"RUS":[3.9,8.13,2.56,1]}}"""

    @Test fun premiumParserReadsValuesAndMarksEstimates() {
        val d = LaenderPraemie.readFrom(praemieBeispiel)!!
        assertEquals(4.23, d.reife, 1e-12)
        assertEquals(2026, LaenderPraemie.referenceYear(d))
        assertEquals(1, LaenderPraemie.referenceMonth(d))
        val bg = LaenderPraemie.forItem(d, "BGR")!!
        assertEquals(2.07, bg.laenderPraemie, 1e-12)
        assertEquals(6.3, bg.aktienPraemie, 1e-12)
        assertEquals(1.36, bg.ausfallAufschlag, 1e-12)
        assertFalse(bg.geschaetzt)
        assertTrue(LaenderPraemie.forItem(d, "RUS")!!.geschaetzt)
        assertEquals(0.0, LaenderPraemie.forItem(d, "DEU")!!.laenderPraemie, 0.0)
        assertNull(LaenderPraemie.forItem(d, "XXX"))
    }

    @Test fun premiumParserRejectsBrokenInput() {
        assertNull(LaenderPraemie.readFrom("kein json"))
        assertNull(LaenderPraemie.readFrom(praemieBeispiel.replace("2026-01", "2026-13")))
        assertNull(LaenderPraemie.readFrom(praemieBeispiel.replace("\"stand\":\"2026-02-16\"", "\"stand\":\"gestern\"")))
        assertNull(LaenderPraemie.readFrom(praemieBeispiel.replace("[2.07,6.3,1.36,0]", "[2.07,6.3]")))
        assertNull(LaenderPraemie.readFrom(praemieBeispiel.replace("[2.07,6.3,1.36,0]", "[-1.0,6.3,1.36,0]")))
        assertNull(LaenderPraemie.readFrom(praemieBeispiel.replace("\"l\":{\"DEU\":[0.0,4.23,0.0,0],\"BGR\":[2.07,6.3,1.36,0],\"RUS\":[3.9,8.13,2.56,1]}", "\"l\":{}")))
    }

    @Test fun premiumFileAgainstKnownProperties() {
        val d = LaenderPraemie.readFrom(asset(LaenderPraemie.DATEI).readText(Charsets.UTF_8))!!
        assertTrue(d.laender.size in 150..200)
        assertEquals(4.23, d.reife, 1e-9)
        // total equity risk premium = mature market + country premium (block with rating; rounding to two decimals)
        for ((a3, e) in d.laender) {
            if (!e.geschaetzt) assertEquals(a3, d.reife + e.laenderPraemie, e.aktienPraemie, 0.021)
            assertTrue(a3, e.laenderPraemie in 0.0..40.0)
        }
        // Germany and Switzerland carry no surcharge, a state in default a high one
        assertEquals(0.0, LaenderPraemie.forItem(d, "DEU")!!.laenderPraemie, 0.0)
        assertEquals(0.0, LaenderPraemie.forItem(d, "CHE")!!.laenderPraemie, 0.0)
        assertTrue(LaenderPraemie.forItem(d, "VEN")!!.laenderPraemie > 20.0)
        // Russia has no rating in the table: estimate
        assertTrue(LaenderPraemie.forItem(d, "RUS")!!.geschaetzt)
        assertFalse(LaenderPraemie.forItem(d, "BGR")!!.geschaetzt)
        assertTrue(d.laender.keys.all { it in countryCodes() })
    }

    // ------------------------------------------------------------ FATF

    private val fatfBeispiel = """{"stand":"2026-10-30","schema":1,"l":{"KEN":1,"MMR":2,"IRN":3}}"""

    @Test fun fatfParserReadsTheLevels() {
        val d = LaenderFatf.readFrom(fatfBeispiel)!!
        assertEquals(LaenderFatf.Stufe.GRAU, LaenderFatf.forItem(d, "KEN"))
        assertEquals(LaenderFatf.Stufe.SCHWARZ_SORGFALT, LaenderFatf.forItem(d, "MMR"))
        assertEquals(LaenderFatf.Stufe.SCHWARZ_GEGENMASSNAHMEN, LaenderFatf.forItem(d, "IRN"))
        // only listed countries have a level
        assertNull(LaenderFatf.forItem(d, "DEU"))
        assertEquals("2026-10-30", d.stand)
        // without address in the file the FATF start page applies, foreign addresses do not count
        assertEquals(LaenderFatf.SEITE, d.url)
        assertEquals(LaenderFatf.SEITE, LaenderFatf.readFrom(fatfBeispiel.replace("\"schema\":1", "\"url\":\"https://example.org/x\"" ))!!.url)
        assertEquals("https://www.fatf-gafi.org/en/x.html", LaenderFatf.readFrom(fatfBeispiel.replace("\"schema\":1", "\"url\":\"https://www.fatf-gafi.org/en/x.html\"" ))!!.url)
    }

    @Test fun fatfParserRejectsBrokenInput() {
        assertNull(LaenderFatf.readFrom("kein json"))
        assertNull(LaenderFatf.readFrom(fatfBeispiel.replace("\"KEN\":1", "\"KEN\":7")))
        assertNull(LaenderFatf.readFrom(fatfBeispiel.replace("2026-10-30", "gestern")))
        assertNull(LaenderFatf.readFrom("""{"stand":"2026-10-30","l":{}}"""))
    }

    @Test fun fatfFileAgainstPagesFromOctober2026() {
        val d = LaenderFatf.readFrom(asset(LaenderFatf.DATEI).readText(Charsets.UTF_8))!!
        assertEquals("2026-10-30", d.stand)
        assertTrue(d.url.startsWith("https://www.fatf-gafi.org/") && d.url.contains("october-2026"))
        // black list: North Korea and Iran with countermeasures, Myanmar with enhanced due diligence
        assertEquals(LaenderFatf.Stufe.SCHWARZ_GEGENMASSNAHMEN, LaenderFatf.forItem(d, "PRK"))
        assertEquals(LaenderFatf.Stufe.SCHWARZ_GEGENMASSNAHMEN, LaenderFatf.forItem(d, "IRN"))
        assertEquals(LaenderFatf.Stufe.SCHWARZ_SORGFALT, LaenderFatf.forItem(d, "MMR"))
        // grey list (October 2026): 18 countries, among them Kenya and Vietnam
        for (a in listOf("KEN", "VNM", "AGO", "BOL", "BIH", "CMR", "HTI", "IRQ", "KWT", "LAO", "LBN", "NPL", "PNG", "SSD", "SYR", "VEN", "VGB", "YEM"))
            assertEquals(a, LaenderFatf.Stufe.GRAU, LaenderFatf.forItem(d, a))
        assertEquals(18, d.laender.values.count { it == LaenderFatf.Stufe.GRAU })
        // removed in October 2026: Bulgaria, Ivory Coast, DR Congo, Monaco
        for (a in listOf("BGR", "CIV", "COD", "MCO")) assertNull(a, LaenderFatf.forItem(d, a))
        assertTrue(d.laender.keys.all { it in countryCodes() })
    }

    @Test fun fatfTextsAndSource() {
        for (s in LaenderFatf.Stufe.entries) {
            for (de in listOf(true, false)) assertTrue(LaenderIndizes084Texte.text(de, "fatf.${s.name}.info", "30.10.2026").contains("30.10.2026"))
        }
        val q = requiredSource(LaenderIndizes084Texte.t("quelle.fatf", "October 2026"), "https://www.fatf-gafi.org/en/publications/x.html")
        assertNotNull(q)
        // the FATF requires: FATF (month, year), title, address
        assertTrue(q!!.name.startsWith("FATF (October 2026), Jurisdictions under Increased Monitoring"))
        assertTrue(q.name.contains("CC BY 4.0"))
    }

    // ------------------------------------------------------------ texts, upkeep and attribution

    @Test fun textsMatchEachOther() {
        val de = LaenderIndizes084Texte.keyOf(true)
        val en = LaenderIndizes084Texte.keyOf(false)
        assertEquals(de, en)
        for (k in de) {
            val d = LaenderIndizes084Texte.text(true, k)
            val e = LaenderIndizes084Texte.text(false, k)
            assertTrue(k, d.isNotBlank() && e.isNotBlank())
            for (t in listOf(d, e)) {
                assertFalse("Gedankenstrich in $k", t.contains('—') || t.contains('–'))
                assertFalse("Semikolon in $k", t.contains(';'))
                assertFalse("Fragezeichen in $k", t.contains('?'))
            }
            assertEquals(k, Regex("\\{\\d}").findAll(d).map { it.value }.toSet(), Regex("\\{\\d}").findAll(e).map { it.value }.toSet())
        }
        assertTrue(LaenderIndizes084Texte.text(true, "praemie.geschaetzt", "3,90 %").contains("geschätzt"))
        assertTrue(LaenderIndizes084Texte.text(false, "praemie.geschaetzt", "3.90%").contains("estimated"))
    }

    @Test fun filesAreMaintainedAndRecognizedAsValid() {
        for (n in listOf("globus/ranglisten-wipo.json", LaenderPraemie.DATEI, LaenderFatf.DATEI)) {
            assertTrue(n in Alter.listedFiles())
            assertEquals(1, Datenbuendel.SCHEMA[n])
            assertTrue(asset(n).length() < 60_000)
            assertTrue(app.tryfolio.market.Daten.isValidDataFile(n, asset(n).readText(Charsets.UTF_8)))
            val liste = repoFile("tools/daten/dateien.json").readText(Charsets.UTF_8)
            assertTrue(liste.contains("\"name\": \"$n\"") || liste.contains("\"name\":\"$n\""))
        }
        assertEquals(Alter.STANDARD, Alter.ageProfileFor(LaenderPraemie.DATEI))
        assertEquals(Alter.STANDARD, Alter.ageProfileFor("globus/ranglisten-wipo.json"))
        assertEquals(Alter.HALBJAHR, Alter.ageProfileFor(LaenderFatf.DATEI))
        assertTrue("globus/ranglisten-wipo.json" in Ranglisten.ZUSATZ)
    }

    @Test fun damodaranIsInSourceAppendix() {
        val q = requiredSource(LaenderIndizes084Texte.t("quelle.damodaran"), LaenderPraemie.SEITE)
        assertNotNull(q)
        assertEquals("Aswath Damodaran, NYU Stern", q!!.name)
        assertEquals(LaenderPraemie.SEITE, q.url)
    }

    @Test fun mentionInSourceList() {
        val notice = repoFile("NOTICE").readText(Charsets.UTF_8).replace(Regex("\\s+"), " ")
        assertTrue(notice.contains("globus/ranglisten-wipo.json: WIPO, Global Innovation Index 2025"))
        assertTrue(notice.contains("Creative Commons Attribution 4.0 International license (https://creativecommons.org/licenses/by/4.0/)"))
        assertTrue(notice.contains("globus/laenderpraemie.json: Aswath Damodaran, NYU Stern"))
        assertTrue(notice.contains("globus/fatf.json: FATF (Financial Action Task Force)"))
        // note on adaptation required by the FATF license
        assertTrue(notice.contains("This is an adaptation of an original work by the Financial Action Task Force (FATF)."))
    }
}
