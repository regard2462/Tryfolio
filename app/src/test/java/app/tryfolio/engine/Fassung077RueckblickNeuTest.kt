package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Version 0.77: The bundled measurement of the stock finder review was created with today's weights,
// the note about an earlier weighting (condition in the stock finder view: matchesWeights) is dropped.
class Fassung077RueckblickNeuTest {

    private fun fileOf(): FinderRueckblickMessung.Datei {
        val f = listOf(File("src/main/assets/indikatoren/finder_rueckblick.json"), File("../app/src/main/assets/indikatoren/finder_rueckblick.json")).first { it.exists() }
        assertTrue("Messung fehlt", f.isFile)
        return FinderRueckblickMessung.readFrom(f.readText()).also { assertNotNull(it) }!!
    }

    @Test fun bundledMeasurementCarriesCurrentWeights() {
        val d = fileOf()
        assertEquals(FinderRueckblick.currentWeights(), d.gewichte)
        assertTrue(d.matchesWeights(FinderRueckblick.currentWeights()))
    }

    @Test fun bundledMeasurementIsComplete() {
        val d = fileOf()
        assertTrue(d.stichtage > 100)
        assertTrue(d.werte > 100)
        listOf(3, 6, 12).forEach { assertNotNull("Horizont $it", d.bestHorizon(it)) }
        assertTrue(d.pruefzeit.isNotEmpty())
        assertTrue(d.halten.isNotEmpty())
        assertNotNull(d.haltenHeute)
    }
}
