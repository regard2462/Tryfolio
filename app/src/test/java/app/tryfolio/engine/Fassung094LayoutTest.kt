package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

// Layout: two edges of a company never run in exactly opposite directions (otherwise it looks like a line through the
// company), and the small view puts the company in the middle, edges to the company left, edges away from it right, without overlap.
class Fassung094LayoutTest {

    private fun testBox(id: String, b: Float = 100f, h: Float = 30f) = NetzLayout.Kasten(id, b, h)

    // Angle in degrees between the edges from c to a and from c to b
    private fun nodeAngle(p: Map<String, NetzLayout.Punkt>, c: String, a: String, b: String): Double {
        val ax = (p.getValue(a).x - p.getValue(c).x).toDouble(); val ay = (p.getValue(a).y - p.getValue(c).y).toDouble()
        val bx = (p.getValue(b).x - p.getValue(c).x).toDouble(); val bq = (p.getValue(b).y - p.getValue(c).y).toDouble()
        val k = (ax * bx + ay * bq) / (sqrt(ax * ax + ay * ay) * sqrt(bx * bx + bq * bq))
        return Math.toDegrees(acos(k.coerceIn(-1.0, 1.0)))
    }

    private fun rectanglesOverlap(k: List<NetzLayout.Kasten>, p: Map<String, NetzLayout.Punkt>): Boolean {
        for (i in k.indices) for (j in i + 1 until k.size) {
            val a = k[i]; val b = k[j]
            if (abs(p.getValue(a.id).x - p.getValue(b.id).x) < (a.breite + b.breite) / 2f &&
                abs(p.getValue(a.id).y - p.getValue(b.id).y) < (a.hoehe + b.hoehe) / 2f) return true
        }
        return false
    }

    @Test fun twoNeighborsAreNeverExactlyOpposite() {
        val k = listOf(testBox("firma"), testBox("oben"), testBox("unten"))
        val p = NetzLayout.calculate(k, listOf("oben" to "firma", "firma" to "unten"), mitte = "firma")
        assertTrue("Winkel ${nodeAngle(p, "firma", "oben", "unten")}", nodeAngle(p, "firma", "oben", "unten") < 165.0)
        assertTrue(!rectanglesOverlap(k, p))
    }

    @Test fun evenWithoutCenterAndWithForeignNodes() {
        val k = listOf(testBox("a"), testBox("b"), testBox("c"), testBox("d", 120f, 44f))
        val kanten = listOf("a" to "b", "b" to "c", "c" to "d")
        val p = NetzLayout.calculate(k, kanten)
        assertTrue(nodeAngle(p, "b", "a", "c") < 165.0)
        assertTrue(nodeAngle(p, "c", "b", "d") < 165.0)
        assertTrue(!rectanglesOverlap(k, p))
    }

    @Test fun threeNeighborsNoPairStraight() {
        val k = listOf(testBox("m"), testBox("a"), testBox("b"), testBox("c"))
        val p = NetzLayout.calculate(k, listOf("a" to "m", "m" to "b", "m" to "c"), mitte = "m")
        for ((x, y) in listOf("a" to "b", "a" to "c", "b" to "c")) assertTrue("$x$y ${nodeAngle(p, "m", x, y)}", nodeAngle(p, "m", x, y) < 170.0)
    }

    @Test fun sameInputSamePictureEvenWithCorrection() {
        val k = listOf(testBox("firma"), testBox("oben"), testBox("unten"))
        val kanten = listOf("oben" to "firma", "firma" to "unten")
        val a = NetzLayout.calculate(k, kanten, mitte = "firma")
        val b = NetzLayout.calculate(k, kanten, mitte = "firma")
        for (id in a.keys) { assertEquals(a.getValue(id).x, b.getValue(id).x, 0f); assertEquals(a.getValue(id).y, b.getValue(id).y, 0f) }
    }

    // ------------------------------------------------------------ small view

    @Test fun fanPutsIncomingLeftAndOutgoingRight() {
        val k = listOf(testBox("firma", 80f, 30f), testBox("z1", 120f, 40f), testBox("z2", 120f, 60f), testBox("a1", 120f, 40f), testBox("w", 90f, 30f))
        val kanten = listOf("z1" to "firma", "z2" to "firma", "firma" to "a1", "firma" to "w")
        val p = NetzLayout.fanLayout(k, kanten, "firma", luecke = 26f, abstand = 10f)
        assertEquals(5, p.size)
        assertEquals(0f, p.getValue("firma").x, 0f)
        assertEquals(0f, p.getValue("firma").y, 0f)
        assertTrue(p.getValue("z1").x < 0f && p.getValue("z2").x < 0f)
        assertTrue(p.getValue("a1").x > 0f && p.getValue("w").x > 0f)
        // Room for the lines between column and company
        assertTrue(p.getValue("z1").x + 120f / 2f <= -40f - 26f + 0.01f)
        assertTrue(p.getValue("a1").x - 120f / 2f >= 40f + 26f - 0.01f)
        assertTrue(!rectanglesOverlap(k, p))
        // Columns are stacked without touching each other
        assertTrue(abs(p.getValue("z1").y - p.getValue("z2").y) >= (40f + 60f) / 2f + 10f - 0.01f)
    }

    @Test fun fanBalancesSkew() {
        val k = listOf(testBox("firma")) + (1..6).map { testBox("z$it") }
        val kanten = (1..6).map { "z$it" to "firma" }
        val p = NetzLayout.fanLayout(k, kanten, "firma", luecke = 20f)
        val links = (1..6).count { p.getValue("z$it").x < 0f }
        val rechts = 6 - links
        assertEquals(3, links)
        assertEquals(3, rechts)
        assertTrue(!rectanglesOverlap(k, p))
    }

    @Test fun fanWithoutNeighborsAndWithoutCompany() {
        assertEquals(1, NetzLayout.fanLayout(listOf(testBox("firma")), emptyList(), "firma", 20f).size)
        assertTrue(NetzLayout.fanLayout(listOf(testBox("x")), emptyList(), "firma", 20f).isEmpty())
    }

    @Test fun fanColumnsLieFullyBesideTheCompany() {
        val k = listOf(testBox("firma", 80f, 30f)) + (1..8).map { testBox("n$it", 110f, 36f + it) }
        val kanten = (1..4).map { "n$it" to "firma" } + (5..8).map { "firma" to "n$it" }
        val p = NetzLayout.fanLayout(k, kanten, "firma", luecke = 26f)
        for (i in 1..4) assertTrue(p.getValue("n$i").x + 55f <= -40f - 26f + 0.01f)
        for (i in 5..8) assertTrue(p.getValue("n$i").x - 55f >= 40f + 26f - 0.01f)
        assertTrue(!rectanglesOverlap(k, p))
        // The columns are centered around the company
        val oben = (1..4).minOf { p.getValue("n$it").y - (36f + it) / 2f }
        val unten = (1..4).maxOf { p.getValue("n$it").y + (36f + it) / 2f }
        assertEquals(0f, oben + unten, 0.01f)
    }
}
