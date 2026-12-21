package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

// Arrangement of the nodes: no overlap (name never covered), fixed random seed (same input, same picture), known
// positions stay almost in place on expansion.
class Fassung079NetzLayoutTest {

    private fun boxRanges(n: Int) = (0 until n).map { NetzLayout.Kasten("k$it", 90f + (it * 37 % 70), 28f + (it * 13 % 30)) }

    private fun starGraph(n: Int) = (1 until n).map { "k0" to "k$it" }

    private fun chainWithCrossEdges(n: Int) = (1 until n).map { "k${it - 1}" to "k$it" } + (2 until n step 3).map { "k0" to "k$it" }

    private fun nothingOverlaps(k: List<NetzLayout.Kasten>, p: Map<String, NetzLayout.Punkt>, rand: Float = 0f): Boolean {
        for (i in k.indices) for (j in i + 1 until k.size) {
            val a = k[i]; val b = k[j]; val pa = p.getValue(a.id); val pb = p.getValue(b.id)
            val ox = (a.breite + b.breite) / 2f + rand - abs(pa.x - pb.x)
            val oy = (a.hoehe + b.hoehe) / 2f + rand - abs(pa.y - pb.y)
            if (ox > 0f && oy > 0f) return false
        }
        return true
    }

    @Test fun smallGraphsWithoutOverlap() {
        for (n in listOf(1, 2, 3, 5, 8, 12, 16)) {
            val k = boxRanges(n)
            val p = NetzLayout.calculate(k, starGraph(n), mitte = "k0")
            assertEquals(n, p.size)
            assertTrue("Stern $n", nothingOverlaps(k, p))
            val q = NetzLayout.calculate(k, chainWithCrossEdges(n))
            assertTrue("Kette $n", nothingOverlaps(k, q))
        }
    }

    @Test fun minimumGapIsKept() {
        val k = boxRanges(10)
        val p = NetzLayout.calculate(k, starGraph(10), mitte = "k0", abstand = 16f)
        assertTrue(nothingOverlaps(k, p, 15f))
    }

    @Test fun noOverlapEvenWithoutEdges() {
        val k = boxRanges(14)
        assertTrue(nothingOverlaps(k, NetzLayout.calculate(k, emptyList())))
    }

    @Test fun centerStaysAtOrigin() {
        val k = boxRanges(6)
        val p = NetzLayout.calculate(k, starGraph(6), mitte = "k0")
        assertEquals(0f, p.getValue("k0").x, 1e-3f)
        assertEquals(0f, p.getValue("k0").y, 1e-3f)
    }

    @Test fun sameInputSamePicture() {
        val k = boxRanges(9)
        val a = NetzLayout.calculate(k, chainWithCrossEdges(9), mitte = "k0")
        val b = NetzLayout.calculate(k, chainWithCrossEdges(9), mitte = "k0")
        for (id in a.keys) { assertEquals(a.getValue(id).x, b.getValue(id).x, 0f); assertEquals(a.getValue(id).y, b.getValue(id).y, 0f) }
        // Different seed, different picture (the numbers are not tied to a platform)
        val c = NetzLayout.calculate(k, chainWithCrossEdges(9), mitte = "k0", keim = 99)
        assertTrue(a.keys.any { abs(a.getValue(it).x - c.getValue(it).x) > 0.5f || abs(a.getValue(it).y - c.getValue(it).y) > 0.5f })
    }

    @Test fun knownNodesStayCloseWhenExpanding() {
        val k = boxRanges(6)
        val vorher = NetzLayout.calculate(k, starGraph(6), mitte = "k0")
        val mehr = boxRanges(10)
        val nachher = NetzLayout.calculate(mehr, starGraph(10), fest = vorher, mitte = "k0")
        assertTrue(nothingOverlaps(mehr, nachher))
        var summe = 0.0
        for (i in 0 until 6) {
            val a = vorher.getValue("k$i"); val b = nachher.getValue("k$i")
            summe += sqrt(((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y)).toDouble())
        }
        // On average moved by only a few box sizes
        assertTrue("mittlere Verschiebung ${summe / 6}", summe / 6 < 400.0)
    }

    @Test fun largeGraphStaysFreeOfOverlap() {
        val k = boxRanges(40)
        val p = NetzLayout.calculate(k, chainWithCrossEdges(40), mitte = "k0")
        assertTrue(nothingOverlaps(k, p))
    }

    // An edge between two outer nodes does not run straight through the box in the middle
    @Test fun edgeBetweenOuterNodesAvoidsTheCenter() {
        for (n in listOf(4, 5, 7)) {
            val k = boxRanges(n)
            val kanten = starGraph(n) + listOf("k1" to "k2")
            val p = NetzLayout.calculate(k, kanten, mitte = "k0")
            val a = p.getValue("k1"); val b = p.getValue("k2"); val m = p.getValue("k0")
            for (s in 0..100) {
                val t = s / 100f
                val px = a.x + (b.x - a.x) * t; val py = a.y + (b.y - a.y) * t
                val innen = abs(px - m.x) < k[0].breite / 2f && abs(py - m.y) < k[0].hoehe / 2f
                assertFalse("n=$n t=$t", innen)
            }
        }
    }

    @Test fun emptyAndSingle() {
        assertTrue(NetzLayout.calculate(emptyList(), emptyList()).isEmpty())
        val p = NetzLayout.calculate(listOf(NetzLayout.Kasten("a", 50f, 20f)), emptyList(), mitte = "a")
        assertEquals(1, p.size)
        assertFalse(NetzLayout.doBoxesOverlap(NetzLayout.Kasten("a", 50f, 20f), NetzLayout.Punkt(0f, 0f), NetzLayout.Kasten("b", 50f, 20f), NetzLayout.Punkt(60f, 0f)))
        assertTrue(NetzLayout.doBoxesOverlap(NetzLayout.Kasten("a", 50f, 20f), NetzLayout.Punkt(0f, 0f), NetzLayout.Kasten("b", 50f, 20f), NetzLayout.Punkt(40f, 10f)))
    }

    @Test fun bundleGraphNvidiaExcerptWithoutOverlap() {
        val g = NetzTestHilfe.buendel.graph
        val a = NetzAusschnitt.start(g, "NVDA", NetzAusschnitt.ALLE, NetzTestHilfe.HEUTE)
        val ids = a.sichtbar.toList()
        val k = ids.map { NetzLayout.Kasten(it, 60f + (g.knoten.getValue(it).name.length * 7), 30f) }
        val pairs = g.kanten.filter { it.von in a.sichtbar && it.nach in a.sichtbar }.map { it.von to it.nach }
        val p = NetzLayout.calculate(k, pairs, mitte = "NVDA")
        assertTrue(nothingOverlaps(k, p))
    }
}
