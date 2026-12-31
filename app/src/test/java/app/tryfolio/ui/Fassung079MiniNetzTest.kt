package app.tryfolio.ui

import app.tryfolio.engine.Netz
import app.tryfolio.engine.NetzTestHilfe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Small network image: many subsidiaries do not crowd out the few suppliers.
class Fassung079MiniNetzTest {

    @Test fun suppliersRemainBesideManySubsidiaries() {
        val h = NetzTestHilfe
        val toechter = (1..20).map { h.edgeOf("A", Netz.Art.TOCHTER, "T$it") }
        val zul = (1..4).map { h.edgeOf("Z$it", Netz.Art.LIEFERT, "A") }
        val g = h.networkOf(*(toechter + zul).toTypedArray())
        val sichtbar = toechter.map { it.nach } + zul.map { it.von }
        val ids = miniSelection(g, "A", sichtbar, NetzTestHilfe.HEUTE)
        assertEquals("A", ids.first())
        assertEquals(9, ids.size)
        assertEquals(4, ids.count { it.startsWith("Z") })
        assertEquals(4, ids.count { it.startsWith("T") })
    }

    @Test fun singleGroupFillsUpToEight() {
        val h = NetzTestHilfe
        val toechter = (1..20).map { h.edgeOf("A", Netz.Art.TOCHTER, "T$it") }
        val g = h.networkOf(*toechter.toTypedArray())
        val ids = miniSelection(g, "A", toechter.map { it.nach }, NetzTestHilfe.HEUTE)
        assertEquals(9, ids.size)
        assertTrue(ids.drop(1).all { it.startsWith("T") })
    }
}
