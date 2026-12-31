package app.tryfolio.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung109LogoFlaggeTest {

    private val weiss = 0xFFFFFFFF.toInt()
    private val rot = 0xFFBC002D.toInt()

    // Square field, centered disc with the given share of the side
    private fun testDisc(n: Int, anteil: Double, farbe: Int = rot, feld: Int = weiss, mx: Double = n / 2.0): IntArray {
        val r = n * anteil / 2
        return IntArray(n * n) { i ->
            val x = i % n + 0.5; val y = i / n + 0.5
            if ((x - mx) * (x - mx) + (y - n / 2.0) * (y - n / 2.0) <= r * r) farbe else feld
        }
    }

    @Test fun japanFlagIsNoSymbol() {
        val px = testDisc(100, 0.6)
        assertTrue(LogoFreistellen.isFlagWithDisc(px, 100, 100))
        assertFalse(LogoFreistellen.isSimpleSymbol(px, 100, 100))
    }

    @Test fun smallGlyphOnTileStaysSymbol() {
        val px = testDisc(100, 0.3)
        assertFalse(LogoFreistellen.isFlagWithDisc(px, 100, 100))
        assertTrue(LogoFreistellen.isSimpleSymbol(px, 100, 100))
    }

    @Test fun offCenterDiscAndSquareAreNoDiscFlag() {
        assertFalse(LogoFreistellen.isFlagWithDisc(testDisc(100, 0.6, mx = 70.0), 100, 100))
        val quadrat = IntArray(10_000) { i -> if (i % 100 in 20..79 && i / 100 in 20..79) rot else weiss }
        assertFalse(LogoFreistellen.isFlagWithDisc(quadrat, 100, 100))
        assertFalse(LogoFreistellen.isFlagWithDisc(IntArray(10_000) { weiss }, 100, 100))
    }
}
