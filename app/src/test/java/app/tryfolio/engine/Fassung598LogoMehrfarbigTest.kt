package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Redrawn, brand-neutral motif: white area, darker blue frame with gaps in two corners, one edge of the
// frame orange. On a dark background only a white square was left (everything dark colored in one color).
class Fassung598LogoMehrfarbigTest {
    private val weiss = 0xFFFFFFFF.toInt()
    private val blau = 0xFF0A2A5A.toInt()
    private val orange = 0xFFFF7A1A.toInt()
    private val n = 120

    private fun alpha(p: Int) = (p ushr 24) and 0xFF
    private fun lightness(p: Int) = (0.2126 * ((p shr 16) and 0xFF) + 0.7152 * ((p shr 8) and 0xFF) + 0.0722 * (p and 0xFF)) / 255.0

    private fun motifImage(mitOrange: Boolean = true): IntArray = IntArray(n * n) { i ->
        val x = i % n; val y = i / n
        val aussen = x in 30..89 && y in 30..89
        val innen = x in 38..81 && y in 38..81
        val rahmen = aussen && !innen
        // Gaps top left and bottom right
        val luecke = (x in 30..45 && y in 30..37) || (x in 74..89 && y in 82..89)
        val orangeKante = mitOrange && rahmen && !luecke && ((y in 30..37 && x >= 56) || (x in 82..89 && y <= 60))
        if (orangeKante) orange else if (rahmen && !luecke) blau else weiss
    }

    @Test fun frameStaysWithInsideAndOutsideFree() {
        val px = motifImage()
        val frei = LogoFreistellen.cutOutBackground(px, n, n)
        assertEquals(0, alpha(frei[60 * n + 60]))        // Center (white area in the frame) transparent
        assertEquals(0, alpha(frei[5 * n + 5]))          // Outer margin transparent
        assertEquals(255, alpha(frei[60 * n + 33]))      // blue side stays opaque
        assertEquals(blau, frei[60 * n + 33])
        assertEquals(orange, frei[33 * n + 70])          // orange edge stays opaque and unchanged
    }

    @Test fun oldAndNewHoleRuleDrawFrameAlike() {
        val px = motifImage()
        val neu = LogoFreistellen.cutOutBackground(px, n, n)
        val ohneLochregel = LogoFreistellen.cutOutBackground(px, n, n, lochAnteil = 0.0)
        for (i in px.indices) if (px[i] != weiss) assertEquals("Pixel $i", alpha(ohneLochregel[i]), alpha(neu[i]))
    }

    @Test fun blackWhiteMaskKeepsTheFrame() {
        val px = motifImage()
        val maske = LogoFreistellen.inkMask(px, n, n, LogoFreistellen.edgeColor(px, n, n))
        assertTrue(alpha(maske[60 * n + 33]) > 200)
        assertTrue(alpha(maske[33 * n + 70]) > 200)
        assertTrue(alpha(maske[60 * n + 60]) < 20)
    }

    @Test fun darkPartsBecomeLightColorStays() {
        val frei = LogoFreistellen.cutOutBackground(motifImage(), n, n)
        val dunkel = LogoFreistellen.brightenDarkPixels(frei)
        assertNotNull(dunkel)
        assertTrue(lightness(dunkel!![60 * n + 33]) > 0.9)    // blue becomes light
        assertEquals(255, alpha(dunkel[60 * n + 33]))
        assertEquals(orange, dunkel[33 * n + 70])        // orange stays
        assertEquals(0, alpha(dunkel[60 * n + 60]))      // Transparent stays transparent
    }

    @Test fun monochromeDarkGlyphNeedsNoSecondVariant() {
        val frei = LogoFreistellen.cutOutBackground(motifImage(mitOrange = false), n, n)
        assertNull(LogoFreistellen.brightenDarkPixels(frei))
    }

    @Test fun colorOnlyGlyphNeedsNoSecondVariant() {
        val px = IntArray(n * n) { i -> if (i % n in 40..80 && i / n in 40..80) orange else weiss }
        assertNull(LogoFreistellen.brightenDarkPixels(LogoFreistellen.cutOutBackground(px, n, n)))
    }
}
