package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.90] Deep in the money: call with strike below 70 % of the price, put with strike above 130 %.
class Fassung090TiefImGeldTest {
    @Test fun thresholdsAreNamed() {
        assertEquals(0.70, Optionsanalyse.TIEF_IM_GELD_CALL, 0.0)
        assertEquals(1.30, Optionsanalyse.TIEF_IM_GELD_PUT, 0.0)
    }

    @Test fun callLimit() {
        assertTrue(Optionsanalyse.isDeepInTheMoney(true, 69.99, 100.0))
        assertFalse(Optionsanalyse.isDeepInTheMoney(true, 70.0, 100.0))
        assertFalse(Optionsanalyse.isDeepInTheMoney(true, 70.01, 100.0))
        assertFalse(Optionsanalyse.isDeepInTheMoney(true, 100.0, 100.0))
        // Far out of the money (call above the price) is not deep in the money
        assertFalse(Optionsanalyse.isDeepInTheMoney(true, 150.0, 100.0))
    }

    @Test fun putLimit() {
        assertTrue(Optionsanalyse.isDeepInTheMoney(false, 130.01, 100.0))
        assertFalse(Optionsanalyse.isDeepInTheMoney(false, 130.0, 100.0))
        assertFalse(Optionsanalyse.isDeepInTheMoney(false, 129.99, 100.0))
        assertFalse(Optionsanalyse.isDeepInTheMoney(false, 60.0, 100.0))
    }

    @Test fun invalidValuesAreNotDeep() {
        assertFalse(Optionsanalyse.isDeepInTheMoney(true, 10.0, 0.0))
        assertFalse(Optionsanalyse.isDeepInTheMoney(true, 10.0, Double.NaN))
        assertFalse(Optionsanalyse.isDeepInTheMoney(false, Double.NaN, 100.0))
        assertFalse(Optionsanalyse.isDeepInTheMoney(true, 0.0, 100.0))
    }
}
