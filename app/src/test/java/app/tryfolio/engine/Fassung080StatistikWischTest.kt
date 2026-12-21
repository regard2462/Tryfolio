package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung080StatistikWischTest {

    private fun nodeOf(vararg p: Pair<String, Double>) = p.map { Statistics.Node(it.first, it.second) }

    @Test fun version080SwitchAtTheEdges() {
        assertEquals(1, Statistics.changeOver(0, 1, 5))
        assertEquals(0, Statistics.changeOver(0, -1, 5))
        assertEquals(4, Statistics.changeOver(4, 1, 5))
        assertEquals(3, Statistics.changeOver(4, -1, 5))
        assertEquals(2, Statistics.changeOver(2, 0, 5))
        assertEquals(0, Statistics.changeOver(0, 1, 1))
        assertEquals(0, Statistics.changeOver(3, 1, 0))
        // several steps (0.84), capped at the edge
        assertEquals(4, Statistics.changeOver(2, 7, 5))
        assertEquals(3, Statistics.changeOver(1, 2, 5))
        assertEquals(0, Statistics.changeOver(2, -7, 5))
    }

    @Test fun version084DragSwitchesInTheMiddle() {
        // September (index 0 of 5): offset 1.4 goes to index 1 with remainder 0.4
        val a = Statistics.dragTarget(0, 1.4, 5)
        assertEquals(1, a.index); assertEquals(0.4, a.versatz, 1e-9)
        // long: across several periods, remainder stays
        val b = Statistics.dragTarget(0, 3.25, 5)
        assertEquals(3, b.index); assertEquals(0.25, b.versatz, 1e-9)
        // backwards
        val c = Statistics.dragTarget(3, -2.5, 5)
        assertEquals(1, c.index); assertEquals(-0.5, c.versatz, 1e-9)
        // exactly 1 moves on, offset 0
        val d = Statistics.dragTarget(1, 1.0, 5)
        assertEquals(2, d.index); assertEquals(0.0, d.versatz, 1e-9)
        // short: stays
        val e = Statistics.dragTarget(2, 0.6, 5)
        assertEquals(2, e.index); assertEquals(0.6, e.versatz, 1e-9)
        // edges: offset toward the edge stays zero
        val f = Statistics.dragTarget(3, 2.7, 5)
        assertEquals(4, f.index); assertEquals(0.0, f.versatz, 1e-9)
        val g = Statistics.dragTarget(1, -3.2, 5)
        assertEquals(0, g.index); assertEquals(0.0, g.versatz, 1e-9)
        val h = Statistics.dragTarget(4, 0.5, 5)
        assertEquals(4, h.index); assertEquals(0.0, h.versatz, 1e-9)
        // opposite direction at the edge remains possible
        val i = Statistics.dragTarget(4, -0.5, 5)
        assertEquals(4, i.index); assertEquals(-0.5, i.versatz, 1e-9)
        assertEquals(0, Statistics.dragTarget(3, 1.0, 0).index)
    }

    @Test fun version084SwipeStepsWithMomentum() {
        // as before: short = back, from 0.3 on one step
        assertEquals(0, Statistics.swipeSteps(0.2, 0.0, 2, 5))
        assertEquals(1, Statistics.swipeSteps(0.31, 0.0, 2, 5))
        assertEquals(-1, Statistics.swipeSteps(-0.31, 0.0, 2, 5))
        // momentum carries on: 0.5 + 10 * 0.12 = 1.7 gives two steps
        assertEquals(2, Statistics.swipeSteps(0.5, 10.0, 0, 5))
        assertEquals(-2, Statistics.swipeSteps(-0.5, -10.0, 4, 5))
        // momentum against the movement brings it back
        assertEquals(0, Statistics.swipeSteps(0.4, -3.0, 2, 5))
        // edges cap
        assertEquals(1, Statistics.swipeSteps(0.5, 40.0, 3, 5))
        assertEquals(0, Statistics.swipeSteps(0.9, 0.0, 4, 5))
        assertEquals(-2, Statistics.swipeSteps(-0.5, -40.0, 2, 5))
    }

    @Test fun version080MappingOfOldAndNewCircles() {
        val alt = Statistics.pack(nodeOf("A" to 100.0, "B" to 50.0, "C" to 20.0))
        val neu = Statistics.pack(nodeOf("A" to 80.0, "C" to 40.0, "D" to 10.0))
        val u = Statistics.isTickerTransition(alt, neu).associateBy { it.id }
        assertEquals(setOf("A", "B", "C", "D"), u.keys)
        // stays: glides
        assertNotNull(u["A"]!!.von); assertNotNull(u["A"]!!.nach)
        assertNotNull(u["C"]!!.von); assertNotNull(u["C"]!!.nach)
        // new: grows from 0
        assertNull(u["D"]!!.von); assertNotNull(u["D"]!!.nach)
        assertEquals(0.0, u["D"]!!.bei(0.0).r, 1e-12)
        assertEquals(u["D"]!!.nach!!.r, u["D"]!!.bei(1.0).r, 1e-12)
        // gone: shrinks to 0
        assertNotNull(u["B"]!!.von); assertNull(u["B"]!!.nach)
        assertEquals(u["B"]!!.von!!.r, u["B"]!!.bei(0.0).r, 1e-12)
        assertEquals(0.0, u["B"]!!.bei(1.0).r, 1e-12)
    }

    @Test fun version080TransitionStartsOld() {
        val alt = Statistics.pack(nodeOf("A" to 100.0, "B" to 50.0))
        val neu = Statistics.pack(nodeOf("A" to 30.0, "B" to 90.0))
        for (u in Statistics.isTickerTransition(alt, neu)) {
            val a = u.bei(0.0); val b = u.bei(1.0)
            assertEquals(u.von!!.x, a.x, 1e-12); assertEquals(u.von!!.r, a.r, 1e-12)
            assertEquals(u.nach!!.x, b.x, 1e-12); assertEquals(u.nach!!.r, b.r, 1e-12)
            val m = u.bei(0.5)
            assertEquals((u.von!!.r + u.nach!!.r) / 2, m.r, 1e-12)
        }
    }

    @Test fun version080RadiusNeverNegativeOnOvershoot() {
        val alt = Statistics.pack(nodeOf("A" to 100.0, "B" to 50.0))
        val neu = Statistics.pack(nodeOf("A" to 100.0))
        val b = Statistics.isTickerTransition(alt, neu).first { it.id == "B" }
        assertEquals(0.0, b.bei(1.05).r, 0.0)
    }

    @Test fun version080PackingStaysSimilarForSameIds() {
        val erste = Statistics.pack(nodeOf("INCOME" to 3000.0, "EXPENSES" to 1000.0, "INVESTMENTS" to 2000.0))
        // different order of amounts: without an anchor EXPENSES would sit in the middle
        val ohne = Statistics.pack(nodeOf("INCOME" to 500.0, "EXPENSES" to 4000.0, "INVESTMENTS" to 800.0))
        val mit = Statistics.pack(nodeOf("INCOME" to 500.0, "EXPENSES" to 4000.0, "INVESTMENTS" to 800.0), reihenfolge = erste.map { it.node.id })
        assertEquals("EXPENSES", ohne.first().node.id)
        assertEquals("INCOME", mit.first().node.id)
        // no overlap, all three present
        assertEquals(3, mit.size)
        for (i in mit.indices) for (j in i + 1 until mit.size) {
            assertTrue(Math.hypot(mit[i].x - mit[j].x, mit[i].y - mit[j].y) >= mit[i].r + mit[j].r - 1e-6)
        }
        // the largest amount still has radius 1
        assertEquals(1.0, mit.first { it.node.id == "EXPENSES" }.r, 1e-9)
    }

    @Test fun version080HullAndBlend() {
        val a = Statistics.bubbleBounds(Statistics.pack(nodeOf("A" to 100.0, "B" to 50.0)))!!
        val b = Statistics.bubbleBounds(Statistics.pack(nodeOf("A" to 100.0)))!!
        assertNull(Statistics.bubbleBounds(emptyList()))
        assertEquals(a.breite, Statistics.interpolateBounds(a, b, 0.0).breite, 1e-12)
        assertEquals(b.breite, Statistics.interpolateBounds(a, b, 1.0).breite, 1e-12)
        assertEquals(2.0, b.breite, 1e-9)
    }

    @Test fun version080PackingWithoutAnchorUnchanged() {
        val nodes = (1..7).map { Statistics.Node("n$it", it * 137.0 % 900 + 50) }
        assertEquals(Statistics.pack(nodes), Statistics.pack(nodes, reihenfolge = emptyList()))
        assertEquals(1.0, Statistics.pack(nodes).first().r, 1e-9)
    }
}
