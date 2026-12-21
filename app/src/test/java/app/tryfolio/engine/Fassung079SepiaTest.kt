package app.tryfolio.engine

import app.tryfolio.data.Appearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// Sepia appearance and light globe: theme selection and contrast values of the colours, purely computational.
class Fassung079SepiaTest {

    private fun mind(grenze: Double, a: Int, b: Int, name: String) {
        val k = Erscheinung.contrastRatio(a, b)
        assertTrue("$name: Kontrast $k unter $grenze", k >= grenze)
    }

    @Test
    fun themeSelection() {
        for (system in listOf(false, true)) {
            assertTrue(Erscheinung.isDark(Appearance.DARK, system))
            assertFalse(Erscheinung.isDark(Appearance.LIGHT, system))
            assertFalse(Erscheinung.isDark(Appearance.SEPIA, system))
        }
        assertTrue(Erscheinung.isDark(Appearance.SYSTEM, true))
        assertFalse(Erscheinung.isDark(Appearance.SYSTEM, false))
        assertTrue(Erscheinung.isSepia(Appearance.SEPIA))
        for (a in listOf(Appearance.SYSTEM, Appearance.LIGHT, Appearance.DARK)) assertFalse(Erscheinung.isSepia(a))
        assertEquals(4, Appearance.entries.size)
        assertEquals(Appearance.SEPIA, Appearance.valueOf("SEPIA"))
    }

    @Test
    fun contrastCalculation() {
        assertEquals(21.0, Erscheinung.contrastRatio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 1e-9)
        assertEquals(1.0, Erscheinung.contrastRatio(0xFF336699.toInt(), 0xFF336699.toInt()), 1e-9)
    }

    @Test
    fun signalColorsLightOnWhiteAndSurface() {
        for (grund in listOf(Erscheinung.HELL_GRUND, Erscheinung.HELL_FLAECHE)) {
            mind(4.5, Erscheinung.HELL_GRUEN, grund, "Gruen hell")
            mind(4.5, Erscheinung.HELL_ROT, grund, "Rot hell")
            mind(4.5, Erscheinung.HELL_LINK, grund, "Link hell")
            mind(4.5, Erscheinung.HELL_WARN, grund, "Warn hell")
            mind(4.5, Erscheinung.HELL_TEXT2, grund, "Zweitschrift hell")
        }
        mind(3.0, Erscheinung.HELL_RAND, Erscheinung.HELL_GRUND, "Rand hell")
    }

    @Test
    fun signalColorsSepiaOnPaperAndSurface() {
        for (grund in listOf(Erscheinung.SEPIA_GRUND, Erscheinung.SEPIA_FLAECHE)) {
            mind(4.5, Erscheinung.SEPIA_GRUEN, grund, "Gruen Sepia")
            mind(4.5, Erscheinung.SEPIA_ROT, grund, "Rot Sepia")
            mind(4.5, Erscheinung.SEPIA_LINK, grund, "Link Sepia")
            mind(4.5, Erscheinung.SEPIA_WARN, grund, "Warn Sepia")
            mind(4.5, Erscheinung.SEPIA_TEXT2, grund, "Zweitschrift Sepia")
            mind(7.0, Erscheinung.SEPIA_TEXT, grund, "Schrift Sepia")
            mind(7.0, Erscheinung.SEPIA_AKZENT, grund, "Akzent Sepia")
        }
        mind(3.0, Erscheinung.SEPIA_RAND, Erscheinung.SEPIA_GRUND, "Rand Sepia")
        // Paper tone and surfaces stay distinguishable but calm
        val papier = Erscheinung.contrastRatio(Erscheinung.SEPIA_GRUND, Erscheinung.SEPIA_FLAECHE)
        assertTrue(papier > 1.05 && papier < 1.5)
        // Green and red differ clearly in hue in the sepia design, not only in brightness
        val g = Erscheinung.SEPIA_GRUEN; val r = Erscheinung.SEPIA_ROT
        assertTrue(((g shr 8) and 0xFF) > ((g shr 16) and 0xFF))
        assertTrue(((r shr 16) and 0xFF) > ((r shr 8) and 0xFF))
    }

    @Test
    fun globePaletteSelection() {
        assertSame(GlobusPalette.DUNKEL, GlobusPalette.von(dunkel = true, sepia = false))
        assertSame(GlobusPalette.DUNKEL, GlobusPalette.von(dunkel = true, sepia = true))
        assertSame(GlobusPalette.HELL, GlobusPalette.von(dunkel = false, sepia = false))
        assertSame(GlobusPalette.SEPIA, GlobusPalette.von(dunkel = false, sepia = true))
        // Dark stays as it was
        assertEquals(GlobusFarbe.HINTERGRUND, GlobusPalette.DUNKEL.hintergrund)
        assertEquals(GlobusFarbe.KUGEL, GlobusPalette.DUNKEL.kugel)
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusPalette.DUNKEL.ohneDaten)
    }

    @Test
    fun lightGlobeIsBrightAndReadable() {
        for ((name, p) in listOf("hell" to GlobusPalette.HELL, "sepia" to GlobusPalette.SEPIA)) {
            // Ocean and ground light
            assertTrue("$name Ozean", Erscheinung.relativeLuminance(p.kugel) > 0.5)
            assertTrue("$name Grund", Erscheinung.relativeLuminance(p.hintergrund) > 0.6)
            // Labelling on ocean and land, points without comparison on the ocean
            mind(4.5, p.schrift, p.kugel, "$name Schrift auf Ozean")
            mind(4.5, p.schrift, p.ohneDaten, "$name Schrift auf Land")
            mind(3.0, p.punktOhne, p.kugel, "$name Punkt auf Ozean")
            mind(4.5, p.ladeSchrift, p.hintergrund, "$name Ladeschrift")
            // Borders stand out from the land, land from the ocean
            mind(2.0, p.grenze, p.ohneDaten, "$name Grenze")
            mind(1.1, p.ohneDaten, p.kugel, "$name Land gegen Ozean")
            // Text and outline are opposites
            assertTrue(Erscheinung.relativeLuminance(p.schriftRand) > Erscheinung.relativeLuminance(p.schrift))
        }
        // Dark: white text with a dark outline
        assertTrue(Erscheinung.relativeLuminance(GlobusPalette.DUNKEL.schrift) > Erscheinung.relativeLuminance(GlobusPalette.DUNKEL.schriftRand))
    }

    @Test
    fun countryColorsFollowThePalette() {
        val up = Erscheinung.HELL_GRUEN; val down = Erscheinung.HELL_ROT; val neutral = 0xFFB7791F.toInt()
        // Without a value: colour for land without data from the palette; without a palette as before
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusFarbe.colorFor(GlobusModus.BOERSE, null, up, down, neutral))
        assertEquals(GlobusPalette.HELL.ohneDaten, GlobusFarbe.colorFor(GlobusModus.BOERSE, null, up, down, neutral, GlobusPalette.HELL))
        assertEquals(GlobusPalette.SEPIA.ohneDaten, GlobusFarbe.colorFor(GlobusModus.BOERSE, Double.NaN, up, down, neutral, GlobusPalette.SEPIA))
        // Strong rise: on the light globe the signal colour, clearly different from the ocean and from land without data
        val stark = GlobusFarbe.colorFor(GlobusModus.BOERSE, 10.0, up, down, neutral, GlobusPalette.HELL)
        assertEquals(up, stark)
        mind(3.0, stark, GlobusPalette.HELL.kugel, "Gruen auf Ozean")
        // A small value stands out from land without data
        val klein = GlobusFarbe.colorFor(GlobusModus.BOERSE, 0.0, up, down, neutral, GlobusPalette.HELL)
        assertNotEquals(GlobusPalette.HELL.ohneDaten, klein)
        // Trading: closed exchange in the zero colour of the palette
        assertEquals(GlobusPalette.SEPIA.nullwert, GlobusFarbe.tradeOf(false, up, GlobusPalette.SEPIA))
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusFarbe.tradeOf(null, up))
        // Chokepoint without comparison in the point colour of the palette
        assertEquals(GlobusPalette.HELL.punktOhne, GlobusFarbe.bottleneckColor(null, up, down, GlobusPalette.HELL))
        assertEquals(GlobusFarbe.PUNKT_OHNE, GlobusFarbe.bottleneckColor(null, up, down))
        // Portfolio share without a share: land without data
        assertEquals(GlobusPalette.SEPIA.ohneDaten, GlobusFarbe.shareOf(null, neutral, GlobusPalette.SEPIA))
    }
}
