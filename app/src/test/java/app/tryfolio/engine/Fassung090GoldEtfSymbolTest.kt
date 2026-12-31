package app.tryfolio.engine

import app.tryfolio.engine.RohstoffSymbol.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Physically backed gold and silver ETFs/ETCs carry the bar symbol, miner ETFs and stocks do not (0.90).
class Fassung090GoldEtfSymbolTest {
    @Test
    fun goldEtfsGetAu() {
        for (s in listOf("GLD", "IAU", "GLDM", "SGOL", "PHYS", "IGLN.L", "SGLN.L", "EWG2.DE", "4GLD.DE", "GLDA.DE", "gld"))
            assertEquals("$s", Art.GOLD, RohstoffSymbol.kindFor(s))
        assertEquals("Au", RohstoffSymbol.elementSymbol(Art.GOLD))
    }

    @Test
    fun silverEtfsGetAg() {
        for (s in listOf("SLV", "SIVR", "PSLV", "8PSB.DE", "XAD6.DE")) assertEquals("$s", Art.SILBER, RohstoffSymbol.kindFor(s))
        assertEquals("Ag", RohstoffSymbol.elementSymbol(Art.SILBER))
    }

    @Test
    fun minerEtfsAndStocksStayWithoutBar() {
        for (s in listOf("GDX", "GDXJ", "SIL", "SILJ", "NEM", "GOLD", "AAPL")) assertNull("$s", RohstoffSymbol.kindFor(s))
    }
}
