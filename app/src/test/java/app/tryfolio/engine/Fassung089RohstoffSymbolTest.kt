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
    fun jedesRohstoffKuerzelHatEinSymbol() {
        for (k in ROHSTOFFE) assertNotNull("$k=F ohne Symbol", RohstoffSymbol.art("$k=F"))
        assertEquals(Art.GOLD, RohstoffSymbol.art("gc=f"))
        assertEquals(Art.OEL, RohstoffSymbol.art("CL=F"))
        assertEquals(Art.OEL, RohstoffSymbol.art("BZ=F"))
        assertEquals(Art.ERDGAS, RohstoffSymbol.art("TTF=F"))
    }

    @Test
    fun indexTerminkontrakteBekommenNeutralesZeichen() {
        for (k in listOf("ES", "NQ", "YM", "RTY")) assertEquals(Art.INDEXTERMIN, RohstoffSymbol.art("$k=F"))
    }

    @Test
    fun rohstoffEtcsBekommenDasSymbolIhresSchluessels() {
        assertEquals(Art.GOLD, RohstoffSymbol.art("4GLD.DE"))
        assertEquals(Art.SILBER, RohstoffSymbol.art("8PSB.DE"))
        assertEquals(Art.KORB, RohstoffSymbol.art("XDBC.DE"))
        assertEquals(Art.MINEN, RohstoffSymbol.art("IS0E.DE"))
    }

    @Test
    fun aktienKryptoUndAndereHabenKeins() {
        for (s in listOf("AAPL", "SAP.DE", "NVDA", "BTC-EUR", "ETH-USD", "^GSPC", "EURUSD=X", "EUNL.DE", "XYZ=F", "BOND:US:10Y:A:4"))
            assertNull("$s hat ein Rohstoffsymbol", RohstoffSymbol.art(s))
    }

    @Test
    fun barrenTragenElementkuerzel() {
        val erwartet = mapOf(Art.GOLD to "Au", Art.SILBER to "Ag", Art.PLATIN to "Pt", Art.PALLADIUM to "Pd", Art.ALUMINIUM to "Al")
        for ((a, e) in erwartet) assertEquals(e, RohstoffSymbol.element(a))
        assertNull(RohstoffSymbol.element(Art.KUPFER))
        assertNull(RohstoffSymbol.element(Art.OEL))
        assertNull(RohstoffSymbol.element(Art.URAN))
    }

    @Test
    fun jedeArtHatEineFarbeOhneAmpelTon() {
        for (a in Art.values()) {
            val c = RohstoffSymbol.farbe(a)
            val r = (c shr 16 and 0xFF).toInt(); val g = (c shr 8 and 0xFF).toInt(); val b = (c and 0xFF).toInt()
            assertEquals("Deckend", 0xFF, (c shr 24 and 0xFF).toInt())
            // pure traffic-light green or red stands for the price direction
            assertEquals("$a gruen", false, g > 180 && r < 100 && b < 120)
            assertEquals("$a rot", false, r > 200 && g < 80 && b < 80)
        }
    }
}
