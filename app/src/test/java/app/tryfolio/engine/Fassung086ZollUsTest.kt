package app.tryfolio.engine

import app.tryfolio.i18n.LaenderIndizes084Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Row "US-Zoll auf Einfuhren" (US tariff on imports) in the country sheet: read the file, checks, texts in both languages
class Fassung086ZollUsTest {
    private fun fileOf(): String {
        val wurzel = listOf("src/main/assets", "../app/src/main/assets").map { File(it) }.first { it.isDirectory }
        return File(wurzel, ZollUs.DATEI).readText()
    }

    @Test fun bundledFileIsReadable() {
        val d = ZollUs.readFrom(fileOf())!!
        assertEquals(2026, ZollUs.referenceYear(d))
        assertTrue(d.laender.size >= 50)
        // Rate in percent, the average of all countries lies between 0 and 100
        assertTrue(d.alle.jetzt in 0.0..100.0)
        assertTrue(d.laender.values.all { it.jetzt in 0.0..200.0 && it.davor in 0.0..200.0 })
        assertNotNull(ZollUs.forItem(d, "DEU"))
        assertNull(ZollUs.forItem(d, "XXX"))
    }

    @Test fun smallFile() {
        val d = ZollUs.readFrom("""{"stand":"2026-08-24","bezug":"2026-06","us":[7.14,8.89],"l":{"CHN":[23.86,44.6],"DEU":[9.85,10.36]}}""")!!
        assertEquals(23.86, ZollUs.forItem(d, "CHN")!!.jetzt, 1e-9)
        assertEquals(44.6, ZollUs.forItem(d, "CHN")!!.davor, 1e-9)
        assertEquals(7.14, d.alle.jetzt, 1e-9)
        assertEquals(6, ZollUs.referenceMonth(d))
    }

    @Test fun brokenFilesGiveNull() {
        assertNull(ZollUs.readFrom("kein json"))
        assertNull(ZollUs.readFrom("""{"stand":"2026-08-24","bezug":"2026-13","us":[1,1],"l":{"CHN":[1,1]}}"""))
        assertNull(ZollUs.readFrom("""{"stand":"2026-08-24","bezug":"2026-06","us":[1,1],"l":{}}"""))
        assertNull(ZollUs.readFrom("""{"stand":"2026-08-24","bezug":"2026-06","us":[1,1],"l":{"CHN":[-1,1]}}"""))
        assertNull(ZollUs.readFrom("""{"stand":"2026-08-24","bezug":"2026-06","us":[1],"l":{"CHN":[1,1]}}"""))
    }

    @Test fun textsHaveBothLanguagesAndPlaceholders() {
        for (de in listOf(true, false)) {
            assertTrue(LaenderIndizes084Texte.text(de, "zoll.label").isNotBlank())
            assertTrue(LaenderIndizes084Texte.text(de, "quelle.etrx").contains("CC BY 4.0"))
            val info = LaenderIndizes084Texte.text(de, "zoll.info", "Apr 2026", "Jun 2026", "4,5 %", "7,1 %")
            assertTrue(info.contains("Apr 2026") && info.contains("Jun 2026") && info.contains("4,5 %") && info.contains("7,1 %"))
            assertTrue(!info.contains("{"))
        }
    }
}
