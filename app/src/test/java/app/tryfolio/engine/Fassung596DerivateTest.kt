package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

// Version 5.96: display form of the derivatives card in all eight combinations of geladen, mitDaten, erwartet.
class Fassung596DerivateTest {

    @Test
    fun loadsWithoutExpectation() {
        assertEquals(DerivateAnzeige.Zeigen.NUR_ZEILE, DerivateAnzeige.showIt(false, false, false))
    }

    @Test
    fun loadsWithExpectation() {
        assertEquals(DerivateAnzeige.Zeigen.PLATZHALTER, DerivateAnzeige.showIt(false, false, true))
    }

    @Test
    fun dataWhileLoadingWithoutExpectation() {
        assertEquals(DerivateAnzeige.Zeigen.BALKEN, DerivateAnzeige.showIt(false, true, false))
    }

    @Test
    fun dataWhileLoadingWithExpectation() {
        assertEquals(DerivateAnzeige.Zeigen.BALKEN, DerivateAnzeige.showIt(false, true, true))
    }

    @Test
    fun loadedNoDataWithoutExpectation() {
        assertEquals(DerivateAnzeige.Zeigen.NUR_ZEILE, DerivateAnzeige.showIt(true, false, false))
    }

    @Test
    fun loadedNoDataWithExpectation() {
        assertEquals(DerivateAnzeige.Zeigen.NUR_ZEILE, DerivateAnzeige.showIt(true, false, true))
    }

    @Test
    fun loadedWithDataWithoutExpectation() {
        assertEquals(DerivateAnzeige.Zeigen.BALKEN, DerivateAnzeige.showIt(true, true, false))
    }

    @Test
    fun loadedWithDataWithExpectation() {
        assertEquals(DerivateAnzeige.Zeigen.BALKEN, DerivateAnzeige.showIt(true, true, true))
    }
}
