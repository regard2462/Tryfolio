package app.tryfolio.engine

import app.tryfolio.market.Gesamt13f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Version 0.77: 13F overall picture. Reading the bundle file, net buyers, rankings without special cases and small values,
// search by ticker with share class, plus the shipped file itself.
class Fassung077Gesamt13fTest {

    private fun w(h: Int, neu: Int, weg: Int, auf: Int, ab: Int, f: Long, x: Int = 0, sv: Long = 1000, sg: Long = 1100) =
        """{"h":$h,"hv":$h,"neu":$neu,"weg":$weg,"auf":$auf,"ab":$ab,"w":5000000,"s":2000,"sg":$sg,"sv":$sv,"f":$f,"n":"Wert","t":[["Beispiel Fonds",900,4000,2.5],["Neuer Fonds",100,500,null]]""" +
            (if (x == 1) ""","x":1""" else "") + "}"

    private val text = """
        {"stichtag":"2026-06-30","vorher":"2026-03-31","bis":"2026-08-31","melder":8827,"melderVorher":8839,"gruppe":8696,
         "aktien":{
          "AAA":${w(500, 10, 5, 100, 50, 300)},
          "BBB":${w(400, 2, 30, 20, 120, -700)},
          "CCC":${w(300, 200, 0, 0, 0, 900, x = 1)},
          "DDD":${w(20, 15, 0, 3, 0, 100)},
          "BRK-B":${w(100, 1, 1, 10, 5, 50)}
         }}
    """.trimIndent()

    @Test fun parsingAndNet() {
        val d = Gesamt13f.readFrom(text)!!
        assertEquals("2026-06-30", d.stichtag)
        assertEquals(8827, d.melder)
        assertEquals(5, d.werte.size)
        val a = d.werte.getValue("AAA")
        assertEquals(500, a.halter)
        // 100 increasers + 10 new - 50 reducers - 5 exited
        assertEquals(55, a.netto)
        assertEquals(10.0, a.aenderung!!, 1e-9)
        assertEquals(2, a.top.size)
        assertEquals(2.5, a.top[0].aenderung!!, 1e-9)
        assertNull(a.top[1].aenderung)
        assertEquals(-128, d.werte.getValue("BBB").netto)
    }

    @Test fun rankingsWithoutSpecialCasesAndSmallValues() {
        val d = Gesamt13f.readFrom(text)!!
        // CCC is a special case, DDD has too few holders, BBB sold
        assertEquals(listOf("AAA", "BRK-B").sortedBy { -d.werte.getValue(it).netto }, Gesamt13f.mostBoughtCard(d).map { it.kuerzel })
        assertEquals(listOf("BBB"), Gesamt13f.mostSold(d).map { it.kuerzel })
        assertEquals(1, Gesamt13f.mostBoughtCard(d, 1).size)
    }

    @Test fun tickerWithShareClass() {
        val d = Gesamt13f.readFrom(text)
        assertNotNull(Gesamt13f.forItem(d, "BRK.B"))
        assertNotNull(Gesamt13f.forItem(d, "BRK-B"))
        assertNull(Gesamt13f.forItem(d, "ZZZ"))
        assertNull(Gesamt13f.forItem(null, "AAA"))
    }

    @Test fun brokenJsonGivesNull() {
        assertNull(Gesamt13f.readFrom("kein json"))
        assertNull(Gesamt13f.readFrom("""{"aktien":{}}"""))
        assertNull(Gesamt13f.readFrom("""{"stichtag":"x"}"""))
    }

    @Test fun bundledFileIsReadableAndSmall() {
        val f = listOf("src/main/assets/copytrading/gesamt13f.json", "../app/src/main/assets/copytrading/gesamt13f.json").map { File(it) }.first { it.exists() }
        assertTrue("unter 1 MB", f.length() < 1_000_000)
        val d = Gesamt13f.readFrom(f.readText(Charsets.UTF_8))!!
        assertTrue(d.werte.size > 500)
        assertTrue(d.melder > 5000)
        val apple = Gesamt13f.forItem(d, "AAPL")!!
        assertTrue(apple.halter > 3000)
        assertEquals(5, apple.top.size)
        assertTrue(Gesamt13f.mostBoughtCard(d).size >= 5)
        assertTrue(Gesamt13f.mostSold(d).size >= 5)
        // Rank by number of funds, but only with money flow in the same direction
        assertTrue(Gesamt13f.mostBoughtCard(d).all { it.netto > 0 && it.fluss > 0 })
        assertTrue(Gesamt13f.mostSold(d).all { it.netto < 0 && it.fluss < 0 })
        // Archive copy is the same file
        val im = listOf(File("../daten/copytrading/gesamt13f.json"), File("daten/copytrading/gesamt13f.json")).first { it.exists() }
        assertTrue(f.readBytes().contentEquals(im.readBytes()))
    }

    @Test
    fun cusipMapping() {
        val d = Gesamt13f.readFrom("""{"stichtag":"2026-06-30","aktien":{"AAPL":{"h":3,"n":"Apple"}},"cusip":{"037833100":"AAPL","X":5}}""")!!
        assertEquals(mapOf("037833100" to "AAPL"), d.cusip)
        assertEquals(emptyMap<String, String>(), Gesamt13f.readFrom("""{"stichtag":"2026-06-30","aktien":{"AAPL":{"h":3}}}""")!!.cusip)
    }
}
