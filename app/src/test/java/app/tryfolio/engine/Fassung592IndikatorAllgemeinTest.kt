package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

// Version 5.92: general track record of the indicators over many securities.
class Fassung592IndikatorAllgemeinTest {
    private fun b(signale: Int, richtig: Int, vergleich: Double?) =
        IndikatorTreffer.Bilanz("rsi", signale, richtig, if (signale > 0) richtig.toDouble() / signale else null, vergleich, IndikatorTreffer.Stufe.GERING, 0L)

    @Test fun summaryWeightedBySignals() {
        val e = IndikatorAllgemein.summarize(listOf(b(100, 60, 0.5), b(300, 150, 0.6)))!!
        assertEquals(400, e.signale)
        assertEquals(210, e.richtig)
        assertEquals(0.525, e.treffer, 1e-9)
        // (0,5 * 100 + 0,6 * 300) / 400
        assertEquals(0.575, e.vergleich, 1e-9)
    }

    @Test fun nothingWithoutSignals() {
        assertNull(IndikatorAllgemein.summarize(listOf(b(0, 0, null))))
        assertNull(IndikatorAllgemein.summarize(emptyList()))
    }

    @Test fun fileReadAndWrite() {
        val d = IndikatorAllgemein.Datei("2026-10-28", 159, 1950, 20, mapOf("rsi" to IndikatorAllgemein.Eintrag(10, 6, 0.6, 0.5)))
        val zurueck = IndikatorAllgemein.readFrom(IndikatorAllgemein.writeOut(d))
        assertNotNull(zurueck)
        assertEquals(d, zurueck)
    }
}
