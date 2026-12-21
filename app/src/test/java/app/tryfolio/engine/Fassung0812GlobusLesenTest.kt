package app.tryfolio.engine

import java.io.File
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// reading the country map without intermediate objects (08.12.2026): arcs as integers, condensing in an array instead of a list of Float
// objects. The result stays the same, the map has 250 areas.
class Fassung0812GlobusLesenTest {

    private fun datei(): File =
        listOf("src/main/assets/globus/laender.json", "../app/src/main/assets/globus/laender.json").map { File(it) }.first { it.exists() }

    @Test fun verdichtenTeiltLangeKantenUndZaehltRichtig() {
        // open line from 0 to 3 degrees: two segments of 1.5 degrees and the end point
        assertEquals(3 * 3, GlobusLesen.verdichten(floatArrayOf(0f, 0f, 3f, 0f), false).size)
        // closed ring of three close points: one segment per edge
        val ring = GlobusLesen.verdichten(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), true)
        assertEquals(3 * 3, ring.size)
        for (i in ring.indices step 3) {
            val l = sqrt((ring[i] * ring[i] + ring[i + 1] * ring[i + 1] + ring[i + 2] * ring[i + 2]).toDouble())
            assertEquals(1.0, l, 1e-5)
        }
        // across the date line: from 179 to -179 it is two degrees, not 358
        assertEquals(3 * 3, GlobusLesen.verdichten(floatArrayOf(179f, 0f, -179f, 0f), false).size)
        assertEquals(0, GlobusLesen.verdichten(FloatArray(0), true).size)
    }

    @Test fun karteWirdGelesen() {
        val k = GlobusLesen.lesen(datei().readText())
        assertNotNull(k)
        assertEquals(250, k!!.laender.size)
        assertEquals(1636, k.linien.size)
        assertEquals("DEU", k.nachA2("DE")?.a3)
        assertTrue(k.laender.all { it.ringe.isNotEmpty() && it.a3.length == 3 })
        // Germany lies at 10 degrees east, 51 degrees north
        assertEquals("DEU", k.landBei(10.0, 51.0)?.a3)
    }

    @Test fun fremdesFormatGibtNull() {
        assertNull(GlobusLesen.lesen("{\"v\":2,\"q\":50,\"arcs\":[],\"c\":[]}"))
        assertNull(GlobusLesen.lesen("{\"v\":1,\"q\":0,\"arcs\":[],\"c\":[]}"))
        assertNull(GlobusLesen.lesen("kein json"))
    }
}
