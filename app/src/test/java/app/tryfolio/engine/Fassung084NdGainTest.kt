package app.tryfolio.engine

import app.tryfolio.i18n.LaenderIndizes084Texte
import app.tryfolio.market.NdGainAbruf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// ND-GAIN (University of Notre Dame) in the climate sheet: parser with sample data, evaluation of the source files (CSV in ZIP) with
// invented examples, texts and attribution of the source.
class Fassung084NdGainTest {
    private fun repoFile(name: String): File = listOf(File(name), File("../$name")).first { it.exists() }

    private val ndBeispiel = """{"stand":"2026-08-18","schema":1,"jahr":2024,"vor":2014,
        "l":{"AAA":[70.0,30.0,80.0,66.5],"BBB":[50.0,45.0,45.0,null],"CCC":[50.0,50.0,40.0,52.0]}}"""

    @Test fun parserComputesRankAndChange() {
        val d = LaenderNdGain.readFrom(ndBeispiel)!!
        assertEquals(2024, d.jahr)
        assertEquals(2014, d.vor)
        val a = LaenderNdGain.forItem(d, "AAA")!!
        assertEquals(30.0, a.verwundbarkeit, 0.0)
        assertEquals(80.0, a.bereitschaft, 0.0)
        assertEquals(3.5, LaenderNdGain.changeOf(a)!!, 1e-9)
        assertNull(LaenderNdGain.changeOf(LaenderNdGain.forItem(d, "BBB")!!))
        assertEquals(-2.0, LaenderNdGain.changeOf(LaenderNdGain.forItem(d, "CCC")!!)!!, 1e-9)
        assertEquals(1, LaenderNdGain.placeFor(d, "AAA")!!.rang)
        // Equal values share the rank
        assertEquals(2, LaenderNdGain.placeFor(d, "BBB")!!.rang)
        assertEquals(2, LaenderNdGain.placeFor(d, "CCC")!!.rang)
        assertEquals(3, LaenderNdGain.placeFor(d, "CCC")!!.von)
        assertNull(LaenderNdGain.placeFor(d, "XXX"))
    }

    @Test fun parserRejectsBrokenInput() {
        assertNull(LaenderNdGain.readFrom("kein json"))
        assertNull(LaenderNdGain.readFrom(ndBeispiel.replace("70.0", "170.0")))
        assertNull(LaenderNdGain.readFrom(ndBeispiel.replace("[70.0,30.0,80.0,66.5]", "[70.0,30.0]")))
        assertNull(LaenderNdGain.readFrom(ndBeispiel.replace("2026-08-18", "gestern")))
    }

    @Test fun savedFileCanBeReadAgain() {
        val d = LaenderNdGain.readFrom(ndBeispiel)!!
        val z = LaenderNdGain.readFrom(LaenderNdGain.writeOut(d))!!
        assertEquals(d.stand, z.stand)
        assertEquals(d.jahr, z.jahr)
        assertEquals(d.vor, z.vor)
        assertEquals(d.laender.keys, z.laender.keys)
        assertEquals(66.5, z.laender.getValue("AAA").gesamtVor!!, 0.0)
        assertNull(z.laender.getValue("BBB").gesamtVor)
    }

    // ------------------------------------------------------------ source files

    // table as in the source: ISO3, name (partly with comma in quotation marks), columns per year
    private fun csv(vararg zeilen: String) = ("ISO3,Name,2013,2014,2023,2024\n" + zeilen.joinToString("\n")).toByteArray(Charsets.UTF_8)

    private fun zip(dateien: Map<String, ByteArray>): ByteArray {
        val aus = ByteArrayOutputStream()
        ZipOutputStream(aus).use { z -> for ((n, b) in dateien) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return aus.toByteArray()
    }

    // 180 countries with total value 60, vulnerability 0.4 and readiness 0.5 (sub-indices in the source from 0 to 1)
    private fun countriesOf(): List<String> = (0 until 180).map { i -> "" + ('A' + i / 26 / 26 % 26) + ('A' + i / 26 % 26) + ('A' + i % 26) }

    private fun quelle(gesamt24: String = "60.04"): ByteArray = zip(
        mapOf(
            "__MACOSX/resources 2/gain/._gain.csv" to "x".toByteArray(),
            "resources 2/gain/gain.csv" to csv(*countriesOf().map { "$it,\"Land, $it\",55.0,56.0,59.0,$gesamt24" }.toTypedArray()),
            "resources 2/vulnerability/vulnerability.csv" to csv(*countriesOf().map { "$it,\"Land, $it\",0.41,0.41,0.4,0.4" }.toTypedArray()),
            "resources 2/readiness/readiness.csv" to csv(*countriesOf().map { "$it,\"Land, $it\",0.3,0.3,0.5,0.5" }.toTypedArray()),
        ),
    )

    @Test fun csvRowsWithCommaInName() {
        assertEquals(listOf("DEU", "Korea, Republic of", "1.5"), NdGainAbruf.fieldsOf("DEU,\"Korea, Republic of\",1.5"))
        assertEquals(listOf("A", "Sagte \"hallo\"", ""), NdGainAbruf.fieldsOf("A,\"Sagte \"\"hallo\"\"\","))
        val t = NdGainAbruf.tableOf(String(csv("DEU,\"Land, X\",1,2,3,4", "ZZ,Kurz,1,2,3,4", "FRA,Frankreich,,,5,6"), Charsets.UTF_8))!!
        // entries without ISO3 with three capital letters are missing
        assertEquals(setOf("DEU", "FRA"), t.keys)
        assertEquals(4.0, t.getValue("DEU").getValue(2024), 0.0)
        assertNull(t.getValue("FRA")[2014])
        assertEquals(6.0, t.getValue("FRA").getValue(2024), 0.0)
        // wrong header row
        assertNull(NdGainAbruf.tableOf("Code,Name,2020\nDEU,X,1"))
    }

    @Test fun fileFromZipWithSubindicesZeroToHundred() {
        val d = NdGainAbruf.statementsFromZip(quelle(), "2026-11-29")!!
        assertEquals("2026-11-29", d.stand)
        assertEquals(2024, d.jahr)
        assertEquals(2014, d.vor)
        assertEquals(180, d.laender.size)
        val e = d.laender.getValue("AAA")
        assertEquals(60.0, e.gesamt, 0.0)
        assertEquals(40.0, e.verwundbarkeit, 1e-9)
        assertEquals(50.0, e.bereitschaft, 1e-9)
        assertEquals(56.0, e.gesamtVor!!, 0.0)
        // the result fulfills the interface of the display
        assertNotNull(LaenderNdGain.readFrom(LaenderNdGain.writeOut(d)))
        assertEquals(1, LaenderNdGain.placeFor(d, "AAA")!!.rang)
    }

    @Test fun tooFewCountriesOrBadValuesGiveNoFile() {
        // too few countries
        val wenige = zip(mapOf(
            "gain/gain.csv" to csv("AAA,A,1,2,3,40"), "vulnerability/vulnerability.csv" to csv("AAA,A,1,2,3,0.4"),
            "readiness/readiness.csv" to csv("AAA,A,1,2,3,0.5"),
        ))
        assertNull(NdGainAbruf.statementsFromZip(wenige, "2026-11-29"))
        // total value outside 0 to 100
        assertNull(NdGainAbruf.statementsFromZip(quelle("160.0"), "2026-11-29"))
        // a part is missing, no ZIP
        assertNull(NdGainAbruf.statementsFromZip(zip(mapOf("gain/gain.csv" to csv("AAA,A,1,2,3,40"))), "2026-11-29"))
        assertNull(NdGainAbruf.statementsFromZip("kein zip".toByteArray(), "2026-11-29"))
    }

    @Test fun zipUrlIsOnDownloadPage() {
        val seite = """<a href="/assets/647440/ndgain_countryindex_2026.zip">Download</a> <a href="https://gain.nd.edu/assets/111/ndgain_countryindex_2025.zip">alt</a>"""
        assertEquals("https://gain.nd.edu/assets/647440/ndgain_countryindex_2026.zip", NdGainAbruf.zipUrl(seite))
        assertNull(NdGainAbruf.zipUrl("<html>nichts</html>"))
    }

    @Test fun textsAreBilingualWithoutForbiddenCharacter() {
        for (k in listOf("ndgain.kopf", "ndgain.gesamt", "ndgain.rang", "ndgain.rangWert", "ndgain.verwundbarkeit", "ndgain.bereitschaft", "ndgain.aenderung", "ndgain.hinweis", "quelle.ndgain")) {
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
        assertEquals("Platz 3 von 187", LaenderIndizes084Texte.text(true, "ndgain.rangWert", "3", "187"))
    }

    @Test fun mentionInSourceListAndAppendix() {
        val notice = repoFile("NOTICE").readText(Charsets.UTF_8).replace(Regex("\\s+"), " ")
        assertTrue(notice.contains("ND-GAIN Country Index, University of Notre Dame"))
        assertEquals("ND-GAIN Country Index, University of Notre Dame", LaenderIndizes084Texte.text(true, "quelle.ndgain"))
        val q = app.tryfolio.ui.requiredSource(LaenderIndizes084Texte.t("quelle.ndgain"), LaenderNdGain.SEITE)
        assertEquals(LaenderNdGain.SEITE, q!!.url)
    }
}
