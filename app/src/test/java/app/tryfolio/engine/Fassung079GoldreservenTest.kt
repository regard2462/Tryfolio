package app.tryfolio.engine

import app.tryfolio.i18n.GoldReservenTexte
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Central bank gold reserves per country (IMF IRFCL): read the file, ranking, conversion to tonnes, buyers and sellers,
// texts, bundled file including copy, registration.
class Fassung079GoldreservenTest {

    private fun fileOf(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }
    private fun repoFile(name: String) = listOf(name, "../$name").map { File(it) }.first { it.exists() }

    // AAA 1000 t (12 months ago 900 t), BBB 500 t (550 t), CCC 100 t (without a previous value), DDD 10 t (unchanged)
    private val text = """
        {"stand":"2026-11-14","quelle":"Test","laender":[
          {"c":"AAA","en":"Alpha","de":"Alpha-Land","m":"2026-09","u":32150746.6,"u12":28935671.94},
          {"c":"BBB","en":"Beta","m":"2026-09","u":16075373.3,"u12":17682910.63},
          {"c":"CCC","en":"Gamma","m":"2026-08","u":3215074.66},
          {"c":"DDD","en":"Delta","m":"2026-09","u":321507.466,"u12":321507.466}]}
    """.trimIndent()

    @Test fun fileIsRead() {
        val d = GoldReserven.readFrom(text)!!
        assertEquals(4, d.laender.size)
        assertEquals("2026-09", d.laender[0].m)
        assertEquals("Alpha-Land", d.laender[0].name(true))
        assertEquals("Alpha", d.laender[0].name(false))
        // without a German name the English one is shown
        assertEquals("Beta", d.laender[1].name(true))
        assertNull(d.laender[2].u12)
    }

    @Test fun brokenFilesAreRejected() {
        assertNull(GoldReserven.readFrom("kaputt"))
        assertNull(GoldReserven.readFrom(text.replace("\"stand\":\"2026-11-14\"", "\"stand\":\"gestern\"")))
        // Holding of 0
        assertNull(GoldReserven.readFrom(text.replace("\"u\":321507.466,", "\"u\":0,")))
        // Month missing or nonsensical
        assertNull(GoldReserven.readFrom(text.replace("\"m\":\"2026-08\",", "")))
        assertNull(GoldReserven.readFrom(text.replace("\"m\":\"2026-08\"", "\"m\":\"2026-13\"")))
        // Value 12 months ago of 0
        assertNull(GoldReserven.readFrom(text.replace("\"u12\":17682910.63", "\"u12\":0")))
    }

    @Test fun fileWithoutCountriesIsValidAndShowsNothing() {
        val d = GoldReserven.readFrom("{\"stand\":\"2026-11-14\",\"quelle\":\"x\"}")!!
        assertFalse(GoldReserven.hasEntry(d))
        assertNull(GoldReserven.rankOf(d))
        assertNull(GoldReserven.mostCommonMonth(d))
        assertFalse(GoldReserven.hasEntry(null))
        assertTrue(GoldReserven.hasEntry(GoldReserven.readFrom(text)))
    }

    @Test fun tonnesFromTroyOunces() {
        assertEquals(32150.7466, GoldReserven.UNZEN_JE_TONNE, 1e-9)
        val d = GoldReserven.readFrom(text)!!
        assertEquals(1000.0, d.laender[0].tonnen, 1e-6)
        assertEquals(900.0, d.laender[0].tonnenVor!!, 1e-6)
        assertEquals(10.0, d.laender[3].tonnen, 1e-6)
        // The USA report about 261.5 million ounces, which is about 8133 tonnes
        assertEquals(8133.5, 261_499_000.0 / GoldReserven.UNZEN_JE_TONNE, 0.1)
    }

    @Test fun rankingWithShares() {
        val r = GoldReserven.rankOf(GoldReserven.readFrom(text)!!)!!
        assertEquals(1610.0, r.summe, 1e-6)
        assertEquals(listOf("AAA", "BBB", "CCC", "DDD"), r.eintraege.map { it.land.c })
        assertEquals(1000.0 / 1610 * 100, r.eintraege[0].anteil, 1e-6)
        assertEquals(1500.0 / 1610 * 100, r.topOf(2), 1e-6)
        assertEquals(1500.0, r.topTonnes(2), 1e-6)
        assertEquals(100.0, r.eintraege.sumOf { it.anteil }, 1e-9)
        // The order of the file does not matter
        val umgekehrt = GoldReserven.readFrom(text)!!.let { GoldReserven.Datei(it.stand, it.quelle, it.laender.reversed()) }
        assertEquals(listOf("AAA", "BBB", "CCC", "DDD"), GoldReserven.rankOf(umgekehrt)!!.eintraege.map { it.land.c })
    }

    @Test fun buyersAndSellers() {
        val a = GoldReserven.changesOf(GoldReserven.readFrom(text)!!)
        // CCC has no value from 12 months ago
        assertEquals(listOf("AAA", "BBB", "DDD"), a.map { it.land.c })
        assertEquals(100.0, a[0].tonnen, 1e-6)
        assertEquals(-50.0, a[1].tonnen, 1e-6)
        assertEquals(listOf("AAA"), GoldReserven.topBuyers(a, 5).map { it.land.c })
        assertEquals(listOf("BBB"), GoldReserven.topSellers(a, 5).map { it.land.c })
        // unchanged holdings are neither buyers nor sellers
        assertFalse(GoldReserven.topBuyers(a, 5).any { it.land.c == "DDD" })
        assertFalse(GoldReserven.topSellers(a, 5).any { it.land.c == "DDD" })
        // Limit to n, largest first
        val viele = (1..8).joinToString(",") { i ->
            """{"c":"L$i","en":"Land $i","m":"2026-09","u":${(1000 + i * 100) * 32150.7466},"u12":${1000 * 32150.7466}}"""
        }
        val d = GoldReserven.readFrom("""{"stand":"2026-11-14","laender":[$viele]}""")!!
        val k = GoldReserven.topBuyers(GoldReserven.changesOf(d), 5)
        assertEquals(listOf("L8", "L7", "L6", "L5", "L4"), k.map { it.land.c })
    }

    @Test fun mostCommonMonth() {
        val d = GoldReserven.readFrom(text)!!
        assertEquals("2026-09", GoldReserven.mostCommonMonth(d))
        // Tie: the newer month
        val zwei = GoldReserven.Datei(d.stand, d.quelle, d.laender.take(3).filter { it.c != "BBB" })
        assertEquals("2026-09", GoldReserven.mostCommonMonth(zwei))
    }

    @Test fun textsAreConsistent() {
        assertEquals(GoldReservenTexte.keyOf(true), GoldReservenTexte.keyOf(false))
        val k = GoldReservenTexte.keyOf(true)
        listOf("titel", "kern", "rang", "alle", "weitere", "netto.titel", "netto.unter", "netto.kauf", "netto.verkauf", "info").forEach { assertTrue(it, it in k) }
        listOf(true, false).forEach { de ->
            k.forEach { key ->
                val t = GoldReservenTexte.text(de, key)
                assertTrue(key, t.isNotEmpty())
                assertFalse(key, t.contains("—") || t.contains(" – ") || t.contains(";") || t.contains("?"))
            }
        }
        assertEquals("Goldreserven der Zentralbanken", GoldReservenTexte.text(true, "titel"))
        assertEquals("Central bank gold reserves", GoldReservenTexte.text(false, "titel"))
        assertEquals("Käufe und Verkäufe in 12 Monaten", GoldReservenTexte.text(true, "netto.titel"))
        assertEquals("Alle Länder (73)", GoldReservenTexte.text(true, "alle", listOf("73")))
        assertEquals("USA hält am meisten Gold: 8.133 t (22 % der gemeldeten Bestände). Die zehn größten Halter besitzen zusammen 30.000 t (80 %).",
            GoldReservenTexte.text(true, "kern", listOf("USA", "8.133", "22 %", "30.000", "80 %")))
        assertTrue(GoldReservenTexte.text(false, "info", listOf("September 2026", "73")).contains("September 2026"))
    }

    @Test fun bundledFileAndCopy() {
        val a = fileOf("welt/gold.json")
        val s = a.readText()
        val d = GoldReserven.readFrom(s)
        assertNotNull(d)
        assertTrue(d!!.laender.size > 40)
        // The copy under daten/ is byte-for-byte identical, without carriage returns
        assertArrayEquals(a.readBytes(), repoFile("daten/welt/gold.json").readBytes())
        assertFalse(s.contains("\r"))
        // no duplicates, no non-countries, no implausible values
        assertEquals(d.laender.size, d.laender.map { it.c }.toSet().size)
        assertTrue(d.laender.all { it.c.length == 3 && it.c.all { ch -> ch in 'A'..'Z' } })
        assertTrue(d.laender.none { it.c in setOf("EZB", "ECB", "WBG", "G163") })
        val r = GoldReserven.rankOf(d)!!
        assertEquals("USA", r.eintraege.first().land.c)
        assertTrue(r.eintraege.first().tonnen in 7000.0..9000.0)
        assertTrue(r.eintraege.all { it.tonnen <= r.eintraege.first().tonnen })
        assertTrue(GoldReserven.topBuyers(GoldReserven.changesOf(d), 5).isNotEmpty())
        assertNotNull(GoldReserven.mostCommonMonth(d))
    }

    @Test fun sourceRegistration() {
        val s = fileOf("welt/gold.json").readText()
        assertEquals(1, Datenbuendel.SCHEMA["welt/gold.json"])
        assertTrue(app.tryfolio.market.Daten.isValidDataFile("welt/gold.json", s))
        assertFalse(app.tryfolio.market.Daten.isValidDataFile("welt/gold.json", "{\"stand\":\"x\"}"))
        assertEquals(Alter.MONATLICH, Alter.ageProfileFor("welt/gold.json"))
        val liste = repoFile("tools/daten/dateien.json").readText()
        assertTrue(liste.contains("\"welt/gold.json\""))
        assertTrue(repoFile("tools/daten/goldreserven.py").exists())
    }
}
