package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

// Version 5.94: warning on increased ongoing fund costs.
class Fassung594TerTest {

    private val tag = 86_400_000L

    @Test fun syncRemembersOnlyRealChanges() {
        val a = DepotCheck.syncTer(null, 0.20, 0L)
        assertEquals(DepotCheck.TerStand(0.20, 0L), a)
        // Rounding noise stays ignored
        assertSame(a, DepotCheck.syncTer(a, 0.203, tag))
        val b = DepotCheck.syncTer(a, 0.25, 10 * tag)
        assertEquals(DepotCheck.TerStand(0.25, 10 * tag, 0.20), b)
        assertEquals(0.20, DepotCheck.risenTerFrom(b, 20 * tag)!!, 0.0)
        // After one year or on a reduction no warning
        assertNull(DepotCheck.risenTerFrom(b, 400 * tag))
        assertNull(DepotCheck.risenTerFrom(DepotCheck.syncTer(b, 0.15, 30 * tag), 31 * tag))
    }

    @Test fun findingInPortfolioCheck() {
        fun etf(name: String, ter: Double, vorher: Double?) = DepotCheck.Wert(name, 1000.0, DepotCheck.Art.ETF, "EUR", null, 0.0, ter, vorher)
        val l = DepotCheck.verify(listOf(etf("Welt", 0.25, 0.20), etf("Europa", 0.10, null)), 0.0, 0.0, 0.0, 0, 0, mitKonto = false)
        val b = l.single { it.regel == DepotCheck.Regel.TER_GESTIEGEN }
        assertEquals("Welt", b.name)
        assertEquals(0.0005, b.anteil, 1e-12)
        assertEquals(DepotCheck.Stufe.ACHTUNG, b.stufe)
        val ohne = DepotCheck.verify(listOf(etf("Europa", 0.10, null)), 0.0, 0.0, 0.0, 0, 0, mitKonto = false)
        assertEquals(0, ohne.count { it.regel == DepotCheck.Regel.TER_GESTIEGEN })
    }
}
