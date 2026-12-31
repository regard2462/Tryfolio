package app.tryfolio.engine

import app.tryfolio.engine.RohstoffSymbol.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

// Commodities carry a drawn symbol instead of the letters (0.89), stocks and crypto do not.
class Fassung089RohstoffSymbolTest {

    private val ROHSTOFFE = listOf(
        "GC", "SI", "PL", "PA", "HG", "ALI", "UX", "CL", "BZ", "HO", "RB", "NG", "TTF",
        "ZW", "ZC", "ZS", "ZL", "ZM", "ZO", "ZR", "KC", "CC", "SB", "CT", "OJ", "LE", "HE",
    )

    @Test
    fun everyCommodityTickerHasASymbol() {
        for (k in ROHSTOFFE) assertNotNull("$k=F ohne Symbol", RohstoffSymbol.kindFor("$k=F"))
        assertEquals(Art.GOLD, RohstoffSymbol.kindFor("gc=f"))
        assertEquals(Art.OEL, RohstoffSymbol.kindFor("CL=F"))
        assertEquals(Art.OEL, RohstoffSymbol.kindFor("BZ=F"))
        assertEquals(Art.ERDGAS, RohstoffSymbol.kindFor("TTF=F"))
    }

    @Test
    fun indexFuturesGetNeutralIcon() {
        for (k in listOf("ES", "NQ", "YM", "RTY")) assertEquals(Art.INDEXTERMIN, RohstoffSymbol.kindFor("$k=F"))
    }

    @Test
    fun commodityEtcsGetSymbolOfTheirKey() {
        assertEquals(Art.GOLD, RohstoffSymbol.kindFor("4GLD.DE"))
        assertEquals(Art.SILBER, RohstoffSymbol.kindFor("8PSB.DE"))
        assertEquals(Art.KORB, RohstoffSymbol.kindFor("XDBC.DE"))
        assertEquals(Art.MINEN, RohstoffSymbol.kindFor("IS0E.DE"))
    }

    @Test
    fun stocksCryptoAndOthersHaveNone() {
        for (s in listOf("AAPL", "SAP.DE", "NVDA", "BTC-EUR", "ETH-USD", "^GSPC", "EURUSD=X", "EUNL.DE", "XYZ=F", "BOND:US:10Y:A:4"))
            assertNull("$s hat ein Rohstoffsymbol", RohstoffSymbol.kindFor(s))
    }

    @Test
    fun barsCarryElementSymbol() {
        val erwartet = mapOf(Art.GOLD to "Au", Art.SILBER to "Ag", Art.PLATIN to "Pt", Art.PALLADIUM to "Pd", Art.ALUMINIUM to "Al")
        for ((a, e) in erwartet) assertEquals(e, RohstoffSymbol.elementSymbol(a))
        assertNull(RohstoffSymbol.elementSymbol(Art.KUPFER))
        assertNull(RohstoffSymbol.elementSymbol(Art.OEL))
        assertNull(RohstoffSymbol.elementSymbol(Art.URAN))
    }

    @Test
    fun everyKindHasNonTrafficLightColor() {
        for (a in Art.values()) {
            val c = RohstoffSymbol.colorFor(a)
            val r = (c shr 16 and 0xFF).toInt(); val g = (c shr 8 and 0xFF).toInt(); val b = (c and 0xFF).toInt()
            assertEquals("Deckend", 0xFF, (c shr 24 and 0xFF).toInt())
            // pure traffic-light green or red stands for the price direction
            assertEquals("$a gruen", false, g > 180 && r < 100 && b < 120)
            assertEquals("$a rot", false, r > 200 && g < 80 && b < 80)
        }
    }
}
