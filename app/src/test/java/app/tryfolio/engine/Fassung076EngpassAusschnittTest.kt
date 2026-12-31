package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

// 0.76 chokepoint excerpt: bounding box, radius, projection, anchors and placement of the names.
class Fassung076EngpassAusschnittTest {

    private val karte: GlobusKarte by lazy {
        val f = listOf("src/main/assets/globus/laender.json", "../app/src/main/assets/globus/laender.json").map { File(it) }.first { it.exists() }
        GlobusLesen.readFrom(f.readText())!!
    }

    private fun placeOf(id: String) = Engpaesse.placeOf(id)!!

    private fun gapOf(l0: Double, b0: Double, l1: Double, b1: Double): Double {
        val a = Math.toRadians(b0); val c = Math.toRadians(b1); val d = Math.toRadians(l1 - l0)
        return Math.toDegrees(acos((sin(a) * sin(c) + cos(a) * cos(c) * cos(d)).coerceIn(-1.0, 1.0)))
    }

    @Test
    fun radiusMakesHalfWidthReachExactly() {
        val s = placeOf("chokepoint6")
        val a = GlobusAnsicht()
        val rahmen = EngpassAusschnitt.viewFor(s, 600f, 400f, a)
        val aus = DoubleArray(2)
        assertEquals(EngpassAusschnitt.halfDegrees(s.id), marginAtEdge(a, 0f, 200f, aus, s), 1e-3)
        assertEquals(EngpassAusschnitt.halfDegrees(s.id), marginAtEdge(a, 600f, 200f, aus, s), 1e-3)
        assertTrue(rahmen.containsAny(s.lon, s.lat))
        assertEquals(s.lon, rahmen.lon, 1e-9)
    }

    private fun marginAtEdge(a: GlobusAnsicht, x: Float, y: Float, aus: DoubleArray, s: Engpaesse.Stelle): Double {
        assertTrue(a.unprojectFromScreen(x, y, aus))
        return gapOf(s.lon, s.lat, aus[0], aus[1])
    }

    @Test
    fun chokepointSitsInImageCenter() {
        for (s in Engpaesse.STELLEN) {
            val a = GlobusAnsicht()
            EngpassAusschnitt.viewFor(s, 600f, 400f, a)
            val p = FloatArray(2)
            assertTrue(s.id, a.projectToScreen(s.lon, s.lat, p))
            assertEquals(s.id, 300f, p[0], 0.5f)
            assertEquals(s.id, 200f, p[1], 0.5f)
        }
    }

    @Test
    fun heightFollowsAspectRatio() {
        val h = EngpassAusschnitt.halfHeightDegrees(6.0)
        assertEquals(6.0 / EngpassAusschnitt.SEITENVERHAELTNIS, h, 0.05)
        assertTrue(EngpassAusschnitt.halfHeightDegrees(6.0, 1f) > h)
    }

    @Test
    fun longitudeIsStretchedWithLatitude() {
        val aeq = EngpassAusschnitt.frameOf(placeOf("chokepoint15"))
        val hoch = EngpassAusschnitt.frameOf(placeOf("chokepoint26"))
        assertTrue(aeq.halbLon < hoch.halbLon)
        assertTrue(hoch.halbLon > EngpassAusschnitt.halfDegrees("chokepoint26"))
        // The edge of the image lies within the box
        val s = placeOf("chokepoint26")
        val a = GlobusAnsicht()
        val r = EngpassAusschnitt.viewFor(s, 600f, 400f, a)
        val aus = DoubleArray(2)
        for ((x, y) in listOf(0f to 200f, 600f to 200f, 300f to 0f, 300f to 400f)) {
            assertTrue(a.unprojectFromScreen(x, y, aus))
            // slightly inward from the edge, because of the rounding of the edge points
            val b = aus[1] + (if (y == 0f) -0.01 else if (y == 400f) 0.01 else 0.0)
            assertTrue("$x $y ${aus[0]} $b", r.containsAny(aus[0], b) || r.containsAny(aus[0] + 360.0, b) || r.containsAny(aus[0] - 360.0, b))
        }
    }

    @Test
    fun frameHandlesDateLineWrap() {
        val r = EngpassAusschnitt.frameOf(placeOf("chokepoint26"))
        // Bering Strait at -165.5 degrees: the box reaches beyond -180, Chukotka at +178 lies within it
        assertTrue(r.minLon < -180.0)
        assertTrue(r.containsAny(178.0, 66.0))
        assertFalse(r.containsAny(100.0, 66.0))
        assertFalse(r.containsAny(-165.0, 40.0))
    }

    @Test
    fun onlyNearbyCountriesTouchFrame() {
        val r = EngpassAusschnitt.frameOf(placeOf("chokepoint6"))
        assertTrue(EngpassAusschnitt.touchesFrame(karte.landByA3("IRN")!!, r))
        assertTrue(EngpassAusschnitt.touchesFrame(karte.landByA3("OMN")!!, r))
        assertFalse(EngpassAusschnitt.touchesFrame(karte.landByA3("BRA")!!, r))
        val b = EngpassAusschnitt.frameOf(placeOf("chokepoint26"))
        assertTrue(EngpassAusschnitt.touchesFrame(karte.landByA3("RUS")!!, b))
        assertTrue(EngpassAusschnitt.touchesFrame(karte.landByA3("USA")!!, b))
    }

    @Test
    fun anchorLiesOnLandInImage() {
        val s = placeOf("chokepoint6")
        val a = GlobusAnsicht()
        EngpassAusschnitt.viewFor(s, 600f, 400f, a)
        val iran = karte.landByA3("IRN")!!
        val an = EngpassAusschnitt.labelAnchor(iran, a, 600f, 400f)
        assertNotNull(an)
        assertTrue(an!![0] in 0f..600f && an[1] in 0f..400f)
        val aus = DoubleArray(2)
        assertTrue(a.unprojectFromScreen(an[0], an[1], aus))
        assertTrue(iran.containsAny(aus[0], aus[1]))
        // Iran is north of the strait, i.e. above the middle of the image
        assertTrue(an[1] < 200f)
        assertNull(EngpassAusschnitt.labelAnchor(karte.landByA3("BRA")!!, a, 600f, 400f))
    }

    @Test
    fun everyChokepointNamesAtLeastOneNeighbor() {
        for (s in Engpaesse.STELLEN) {
            val a = GlobusAnsicht()
            val r = EngpassAusschnitt.viewFor(s, 600f, 400f, a)
            val namen = EngpassAusschnitt.namesOf(karte, s, a, 600f, 400f, r)
            assertTrue(s.id, namen.any { it.vorrang })
            // Littoral states come before the others
            val erster = namen.indexOfFirst { !it.vorrang }
            if (erster >= 0) assertTrue(s.id, namen.drop(erster).none { it.vorrang })
        }
    }

    @Test
    fun placementMovesOrDropsNames() {
        val sperre = listOf(floatArrayOf(90f, 40f, 110f, 60f))
        val p = listOf(
            EngpassAusschnitt.Platz(100f, 50f, 60f, 14f, true),
            EngpassAusschnitt.Platz(100f, 50f, 60f, 14f, false),
            EngpassAusschnitt.Platz(5f, 5f, 60f, 14f, false),
            EngpassAusschnitt.Platz(100f, 50f, 400f, 14f, true),
        )
        val g = EngpassAusschnitt.placeAll(p, sperre, 200f, 100f, 3f)
        // With priority: evades the blocked area
        val e = g[0]!!
        assertFalse(e[0] - 3f < 110f && e[0] + 60f + 3f > 90f && e[1] - 3f < 60f && e[1] + 14f + 3f > 40f)
        // Without priority at the same spot: dropped
        assertNull(g[1])
        // At the edge: stays entirely in the image
        val r = g[2]!!
        assertTrue(r[0] >= 3f && r[1] >= 3f)
        // Wider than the image: dropped
        assertNull(g[3])
        // All placed texts stay in the image
        for (k in g.filterNotNull()) assertTrue(k[0] + 60f <= 200f && k[1] + 14f <= 100f)
    }
}
