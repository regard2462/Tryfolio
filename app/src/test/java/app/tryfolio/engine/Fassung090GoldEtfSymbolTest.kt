package app.tryfolio.engine

import app.tryfolio.engine.RohstoffSymbol.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Physisch besicherte Gold- und Silber-ETFs/-ETCs tragen das Barrensymbol, Minen-ETFs und Aktien nicht (0.90).
class Fassung090GoldEtfSymbolTest {
    @Test
    fun goldEtfsBekommenAu() {
        for (s in listOf("GLD", "IAU", "GLDM", "SGOL", "PHYS", "IGLN.L", "SGLN.L", "EWG2.DE", "4GLD.DE", "GLDA.DE", "gld"))
            assertEquals("$s", Art.GOLD, RohstoffSymbol.art(s))
        assertEquals("Au", RohstoffSymbol.element(Art.GOLD))
    }

    @Test
    fun silberEtfsBekommenAg() {
        for (s in listOf("SLV", "SIVR", "PSLV", "8PSB.DE", "XAD6.DE")) assertEquals("$s", Art.SILBER, RohstoffSymbol.art(s))
        assertEquals("Ag", RohstoffSymbol.element(Art.SILBER))
    }

    @Test
    fun minenEtfsUndAktienBleibenOhneBarren() {
        for (s in listOf("GDX", "GDXJ", "SIL", "SILJ", "NEM", "GOLD", "AAPL")) assertNull("$s", RohstoffSymbol.art(s))
    }
}
