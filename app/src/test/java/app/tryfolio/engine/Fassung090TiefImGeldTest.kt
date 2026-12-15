package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.90] Tief im Geld: Call mit Basispreis unter 70 % des Kurses, Put mit Basispreis ueber 130 %.
class Fassung090TiefImGeldTest {
    @Test fun schwellenSindBenannt() {
        assertEquals(0.70, Optionsanalyse.TIEF_IM_GELD_CALL, 0.0)
        assertEquals(1.30, Optionsanalyse.TIEF_IM_GELD_PUT, 0.0)
    }

    @Test fun callGrenze() {
        assertTrue(Optionsanalyse.tiefImGeld(true, 69.99, 100.0))
        assertFalse(Optionsanalyse.tiefImGeld(true, 70.0, 100.0))
        assertFalse(Optionsanalyse.tiefImGeld(true, 70.01, 100.0))
        assertFalse(Optionsanalyse.tiefImGeld(true, 100.0, 100.0))
        // Weit aus dem Geld (Call ueber dem Kurs) ist nicht tief im Geld
        assertFalse(Optionsanalyse.tiefImGeld(true, 150.0, 100.0))
    }

    @Test fun putGrenze() {
        assertTrue(Optionsanalyse.tiefImGeld(false, 130.01, 100.0))
        assertFalse(Optionsanalyse.tiefImGeld(false, 130.0, 100.0))
        assertFalse(Optionsanalyse.tiefImGeld(false, 129.99, 100.0))
        assertFalse(Optionsanalyse.tiefImGeld(false, 60.0, 100.0))
    }

    @Test fun ungueltigeWerteSindNichtTief() {
        assertFalse(Optionsanalyse.tiefImGeld(true, 10.0, 0.0))
        assertFalse(Optionsanalyse.tiefImGeld(true, 10.0, Double.NaN))
        assertFalse(Optionsanalyse.tiefImGeld(false, Double.NaN, 100.0))
        assertFalse(Optionsanalyse.tiefImGeld(true, 0.0, 100.0))
    }
}
