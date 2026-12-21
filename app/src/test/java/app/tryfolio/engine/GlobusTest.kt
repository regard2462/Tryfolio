package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Globe 0.69: projection, inverse projection, hit test, drawing and reading the country file.
class GlobusTest {

    private fun cardOf(): GlobusKarte {
        val f = listOf("src/main/assets/globus/laender.json", "../app/src/main/assets/globus/laender.json").map { File(it) }.first { it.exists() }
        return GlobusLesen.readFrom(f.readText())!!
    }

    private class Zaehler : GlobusPfad {
        var punkte = 0
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        override fun nach(x: Float, y: Float) = captureGlobeInput(x)
        override fun lineFor(x: Float, y: Float) = captureGlobeInput(x)
        override fun closeIt() {}
        private fun captureGlobeInput(x: Float) {
            punkte++
            if (x < minX) minX = x
            if (x > maxX) maxX = x
        }
    }

    @Test
    fun viewCenterIsInImageCenter() {
        val a = GlobusAnsicht()
        a.setValueOf(10.0, 50.0, 200f, 200f, 100f)
        val aus = DoubleArray(2)
        assertTrue(a.unprojectFromScreen(200f, 200f, aus))
        assertEquals(10.0, aus[0], 1e-3)
        assertEquals(50.0, aus[1], 1e-3)
        assertFalse(a.unprojectFromScreen(0f, 0f, aus))
    }

    @Test
    fun backProjectionInvertsProjection() {
        val a = GlobusAnsicht()
        a.setValueOf(-70.0, 20.0, 300f, 250f, 180f)
        val lon = Math.toRadians(-60.0)
        val lat = Math.toRadians(35.0)
        val x = (Math.cos(lat) * Math.cos(lon)).toFloat()
        val y = (Math.cos(lat) * Math.sin(lon)).toFloat()
        val z = Math.sin(lat).toFloat()
        assertTrue(a.projectedDepth(x, y, z) > 0f)
        val aus = DoubleArray(2)
        assertTrue(a.unprojectFromScreen(a.px(x, y, z), a.py(x, y, z), aus))
        assertEquals(-60.0, aus[0], 0.02)
        assertEquals(35.0, aus[1], 0.02)
        // East is on the right, north on top
        a.setValueOf(0.0, 0.0, 0f, 0f, 100f)
        assertTrue(a.px(0f, 1f, 0f) > 50f)
        assertTrue(a.py(0f, 0f, 1f) < -50f)
    }

    @Test
    fun hitTestFindsCountries() {
        val k = cardOf()
        assertEquals("DE", k.landAt(10.4, 51.0)?.a2)
        assertEquals("US", k.landAt(-98.0, 39.0)?.a2)
        assertEquals("JP", k.landAt(138.5, 36.0)?.a2)
        assertEquals("BR", k.landAt(-52.0, -10.0)?.a2)
        assertNull(k.landAt(-30.0, 0.0))
        // small state by tolerance: Singapore
        assertEquals("SG", k.landAt(103.9, 1.35, 1.0)?.a2)
    }

    @Test
    fun importAndAssignment() {
        val k = cardOf()
        assertTrue(k.laender.size > 200)
        assertNotNull(k.landByA3("DEU"))
        assertEquals("Deutschland", k.landByA2("DE")!!.de)
        assertEquals("Germany", k.landByA2("DE")!!.en)
        assertTrue(k.linien.isNotEmpty())
        assertNull(GlobusLesen.readFrom("{\"v\":2}"))
        assertNull(GlobusLesen.readFrom("kein json"))
    }

    @Test
    fun drawsOnlyVisibleHemisphere() {
        val k = cardOf()
        val a = GlobusAnsicht()
        a.setValueOf(10.0, 50.0, 200f, 200f, 150f)
        val de = Zaehler()
        assertTrue(GlobusZeichner.areaOf(k.landByA3("DEU")!!, a, de, 0.5f))
        assertTrue(de.punkte > 10)
        assertTrue(de.minX > 200f - 150f && de.maxX < 200f + 150f)
        // Australia is on the back side
        assertFalse(GlobusZeichner.areaOf(k.landByA3("AUS")!!, a, Zaehler(), 0.5f))
        val z = Zaehler()
        GlobusZeichner.lineSet(k.linien, a, z, 0.5f)
        assertTrue(z.punkte > 100)
        assertTrue(z.minX >= 200f - 150.5f && z.maxX <= 200f + 150.5f)
    }

    @Test
    fun colorsByValue() {
        val up = 0xFF00FF00.toInt()
        val down = 0xFFFF0000.toInt()
        val n = 0xFFCC9900.toInt()
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusFarbe.colorFor(GlobusModus.BOERSE, null, up, down, n))
        assertEquals(up, GlobusFarbe.colorFor(GlobusModus.BOERSE, 3.0, up, down, n))
        assertEquals(down, GlobusFarbe.colorFor(GlobusModus.BOERSE, -3.0, up, down, n))
        val klein = GlobusFarbe.colorFor(GlobusModus.BOERSE, 0.3, up, down, n)
        assertTrue(((klein ushr 8) and 0xFF) > ((klein ushr 16) and 0xFF))
        assertEquals(n, GlobusFarbe.colorFor(GlobusModus.INFLATION, 40.0, up, down, n))
    }
}
