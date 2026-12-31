package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// [Party positions from the Global Party Survey 2019, one-party systems] Reader and spot checks on globus/parteien.json.
class Fassung080ParteienGpsTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val parteien by lazy { LaenderParteien.readFrom(asset("globus/parteien.json").readText(Charsets.UTF_8))!! }

    @Test
    fun parserReadsOnePartySystemAndGpsPosition() {
        val d = LaenderParteien.readFrom(
            """{"v":1,"stand":"2026-11-14","l":{
              "AAA":{"s":"ein","r":[{"n":"Partei A"}]},
              "BBB":{"r":[{"n":"Partei B","m":"B"}],"p":[{"n":"B","y":2019,"q":"gps","ec":7.5,"sv":8.0}]}}}""",
        )!!
        assertTrue(d.laender.getValue("AAA").einpartei)
        val b = d.laender.getValue("BBB")
        assertTrue(!b.einpartei)
        val p = LaenderParteien.position(b, b.regierung[0])!!
        assertEquals("gps", p.quelle)
        assertEquals(2019, p.jahr)
        assertEquals(7.5, p.wirtschaft!!, 0.0)
        assertNull(p.links)
        assertTrue("steuernSenken" in LaenderParteien.statementsOf(p))
    }

    @Test
    fun gpsSamples() {
        val us = parteien.laender.getValue("USA")
        val rep = us.positionen.first { it.name == "Republican Party" }
        val dem = us.positionen.first { it.name == "Democratic Party" }
        assertEquals("gps", rep.quelle)
        assertTrue(rep.wirtschaft!! > 7.0 && dem.wirtschaft!! < 4.5)
        val gps = parteien.laender.values.flatMap { it.positionen }.filter { it.quelle == "gps" }
        assertTrue(gps.size >= 150)
        assertTrue(gps.all { it.jahr == 2019 && (it.wirtschaft != null || it.steuern != null) })
        // More countries with at least one position than before the Global Party Survey (43)
        assertTrue(parteien.laender.values.count { it.positionen.isNotEmpty() } >= 100)
    }

    @Test
    fun onePartySystems() {
        val ein = parteien.laender.filterValues { it.einpartei }.keys
        assertEquals(setOf("CHN", "CUB", "ERI", "ESH", "LAO", "PRK", "VNM"), ein)
        assertTrue(parteien.laender.getValue("CUB").positionen.isEmpty())
    }
}
