package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.96: deselect and reselect lines in the strategy lab.
class Fassung596LaborTest {

    // Dummy without meaning; only the rule is counted
    private fun reportOf(regel: StrategieLabor.Regel): StrategieLabor.Bericht {
        val e = StrategieLabor.Ergebnis(
            endwert = 10_000.0, renditeJahr = null, maxRueckgang = 0.0, trades = 0, treffer = null, imMarkt = 1.0,
            verlauf = listOf(0L to 10_000.0, 1L to 10_000.0), renditen = emptyList(), sharpe = 0.0, jahre = 1.0,
        )
        return StrategieLabor.Bericht(regel, e, e, e)
    }

    // Toggling twice gives the initial set, other rules stay untouched
    @Test
    fun toggleOffAndOnAgain() {
        val a = StrategieLabor.REGELN.first()
        val andere = StrategieLabor.REGELN.last()
        val einmal = StrategieLabor.toggleIt(setOf(andere), a)
        assertEquals(setOf(a, andere), einmal)
        assertEquals(setOf(andere), StrategieLabor.toggleIt(einmal, a))
    }

    // Order of the list stays, hidden ones drop out; all gone or none
    @Test
    fun visibleFollowsTheList() {
        val liste = StrategieLabor.REGELN.map { reportOf(it) }
        val weg = StrategieLabor.REGELN.take(2).toSet()
        assertEquals(liste.drop(2), StrategieLabor.visibleReports(liste, weg))
        assertTrue(StrategieLabor.visibleReports(liste, StrategieLabor.REGELN.toSet()).isEmpty())
        assertEquals(liste, StrategieLabor.visibleReports(liste, emptySet()))
    }
}
