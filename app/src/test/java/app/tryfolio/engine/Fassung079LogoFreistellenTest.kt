package app.tryfolio.engine

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import app.tryfolio.data.Settings
import app.tryfolio.data.SettingsStore
import app.tryfolio.data.TresorLesen
import app.tryfolio.data.TresorSpeicher
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.ui.LogoAnzeige
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 0.79: removing the background of single-colour logos (flood fill from the edge) and the defaults of the logo display.
class Fassung079LogoFreistellenTest {

    private val weiss = 0xFFFFFFFF.toInt()
    private val schwarz = 0xFF000000.toInt()

    private class LeererTresor : TresorSpeicher {
        override var verfuegbar = true
        override fun readFrom(name: String): TresorLesen = TresorLesen.Leer
        override fun writeOut(name: String, wert: String?) {}
    }

    private class SpeicherStore : DataStore<Preferences> {
        private val stand = MutableStateFlow<Preferences>(emptyPreferences())
        override val data: Flow<Preferences> = stand
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(stand.value).also { stand.value = it }
    }

    // 20 by 20: white border of 4 pixels, inside a black square (mark), optionally with a white hole.
    private fun pictureOf(loch: Boolean = false): IntArray {
        val px = IntArray(400) { weiss }
        for (y in 4..15) for (x in 4..15) px[y * 20 + x] = schwarz
        if (loch) for (y in 8..11) for (x in 8..11) px[y * 20 + x] = weiss
        return px
    }

    @Test fun borderBecomesTransparentGlyphStays() {
        val aus = LogoFreistellen.cutOutBackground(pictureOf(), 20, 20)
        assertEquals(0, aus[0] ushr 24)
        assertEquals(0, aus[2 * 20 + 2] ushr 24)
        assertEquals(0, aus[19 * 20 + 19] ushr 24)
        assertEquals(schwarz, aus[5 * 20 + 5])
        assertEquals(schwarz, aus[10 * 20 + 4])
    }

    @Test fun whiteHoleInGlyphStays() {
        val aus = LogoFreistellen.cutOutBackground(pictureOf(loch = true), 20, 20)
        assertEquals(0, aus[0] ushr 24)
        assertEquals(weiss, aus[9 * 20 + 9])
        assertEquals(schwarz, aus[6 * 20 + 6])
    }

    @Test fun similarColorsWithinToleranceBelongToBackground() {
        val px = pictureOf()
        // almost white edge (deviation 20 per channel) remains surface
        for (i in px.indices) if (px[i] == weiss) px[i] = 0xFFEBEBEB.toInt()
        val aus = LogoFreistellen.cutOutBackground(px, 20, 20)
        assertEquals(0, aus[0] ushr 24)
        assertEquals(schwarz, aus[10 * 20 + 10])
    }

    @Test fun unevenBorderStaysUnchanged() {
        val px = pictureOf()
        // left half of the edge dark grey: no uniform edge
        for (y in 0 until 20) for (x in 0 until 4) px[y * 20 + x] = 0xFF404040.toInt()
        for (y in 0 until 20) for (x in 4 until 10) if (y < 4 || y > 15) px[y * 20 + x] = 0xFF404040.toInt()
        val kopie = px.copyOf()
        assertNull(LogoFreistellen.edgeColor(px, 20, 20))
        val aus = LogoFreistellen.cutOutBackground(px, 20, 20)
        assertTrue(kopie.contentEquals(aus))
    }

    @Test fun gradientStaysUnchanged() {
        val px = IntArray(400) { i -> val x = i % 20; val g = x * 12; (0xFF shl 24) or (g shl 16) or (g shl 8) or g }
        val kopie = px.copyOf()
        assertTrue(kopie.contentEquals(LogoFreistellen.cutOutBackground(px, 20, 20)))
    }

    @Test fun transparentRoundedCornersAreAllowed() {
        val px = pictureOf()
        for ((x, y) in listOf(0 to 0, 19 to 0, 0 to 19, 19 to 19, 1 to 0, 0 to 1)) px[y * 20 + x] = 0
        assertNotNull(LogoFreistellen.edgeColor(px, 20, 20))
        val aus = LogoFreistellen.cutOutBackground(px, 20, 20)
        assertEquals(0, aus[10] ushr 24)
        assertEquals(schwarz, aus[10 * 20 + 10])
    }

    @Test fun edgeIsSoftened() {
        val px = pictureOf()
        // A pixel at distance 30 (between half and full tolerance) becomes partially transparent
        px[3 * 20 + 10] = 0xFFE1E1E1.toInt()
        val aus = LogoFreistellen.cutOutBackground(px, 20, 20)
        val a = aus[3 * 20 + 10] ushr 24
        assertTrue(a in 1..254)
    }

    @Test fun singleColorImageStays() {
        val px = IntArray(400) { weiss }
        assertTrue(px.contentEquals(LogoFreistellen.cutOutBackground(px, 20, 20)))
    }

    @Test fun downscalingKeepsAspectRatio() {
        val px = IntArray(400 * 200) { schwarz }
        val (aus, b, h) = LogoFreistellen.downscaleBitmap(px, 400, 200, 100)
        assertEquals(100, b); assertEquals(50, h)
        assertEquals(b * h, aus.size)
        assertEquals(schwarz, aus[0])
    }

    @Test fun defaultsMatchTheLastReleasedVersion() {
        val s = Settings()
        assertTrue(s.logosFarbig); assertTrue(s.logoRund); assertFalse(s.trennlinien)
        assertFalse(s.logoHintergrundEntfernen)
        assertTrue(LogoAnzeige.farbig); assertTrue(LogoAnzeige.rund); assertFalse(LogoAnzeige.trennlinien)
        assertFalse(LogoAnzeige.hintergrundEntfernen)
        // Circle, mark at 0.68 on the surface, logos with their own surface enlarged by 1.14
        assertEquals(0.5f, LogoDarstellung.cornerFraction(s.logoRund), 0f)
        assertEquals(0.68f, LogoDarstellung.ZEICHEN_AUF_FLAECHE, 0f)
        assertEquals(1.14f, LogoDarstellung.FLAECHE_VERGROESSERUNG, 0f)
    }

    @Test fun settingIsSavedAndLoaded() = runBlocking {
        val ds = SpeicherStore()
        val store = SettingsStore(ds, LeererTresor())
        assertFalse(store.flow.first().logoHintergrundEntfernen)
        store.update { it.copy(logoHintergrundEntfernen = true) }
        val neu = SettingsStore(ds, LeererTresor()).flow.first()
        assertTrue(neu.logoHintergrundEntfernen)
        assertTrue(neu.logosFarbig); assertTrue(neu.logoRund)
        store.update { it.copy(logoHintergrundEntfernen = false) }
        assertFalse(SettingsStore(ds, LeererTresor()).flow.first().logoHintergrundEntfernen)
    }

    @Test fun textsFitInBothLanguages() {
        for (s in listOf(De, En)) {
            listOf(s.logoHintergrund, s.hintergrundBehalten, s.hintergrundEntfernen).forEach {
                assertTrue(it.isNotBlank())
                listOf("—", "…").forEach { z -> assertFalse(it.contains(z)) }
            }
        }
        assertEquals("Logo background", En.logoHintergrund)
        assertEquals("Keep", En.hintergrundBehalten)
        assertEquals("Remove", En.hintergrundEntfernen)
        assertEquals("Behalten", De.hintergrundBehalten)
        assertEquals("Entfernen", De.hintergrundEntfernen)
    }

    @Test fun croppingRemovesEmptyBorder() {
        // 10 x 10 transparent, mark 4 x 2 at x 3..6, y 5..6
        val px = IntArray(100)
        for (y in 5..6) for (x in 3..6) px[y * 10 + x] = 0xFF000000.toInt()
        val (aus, b, h) = LogoFreistellen.trimCard(px, 10, 10, luft = 0.0)
        org.junit.Assert.assertEquals(4, b)
        org.junit.Assert.assertEquals(2, h)
        org.junit.Assert.assertTrue(aus.all { it == 0xFF000000.toInt() })
        val leer = IntArray(16)
        org.junit.Assert.assertEquals(4, LogoFreistellen.trimCard(leer, 4, 4).second)
    }
    @Test fun blackWhiteMakesDarkAreaBlackAndGlyphWhite() {
        val blau = 0xFF1E3A6E.toInt(); val hellblau = 0xFF7FB2E5.toInt()
        val aus = LogoFreistellen.blackAndWhite(intArrayOf(blau, hellblau), blau)
        assertEquals(0xFF000000.toInt(), aus[0])
        assertEquals(0xFFFFFFFF.toInt(), aus[1])
    }

    @Test fun blackWhiteMakesLightAreaWhiteAndGlyphBlack() {
        val gelb = 0xFFFFD400.toInt(); val weiss = 0xFFFFFFFF.toInt(); val halb = 0x80C80000.toInt()
        val aus = LogoFreistellen.blackAndWhite(intArrayOf(gelb, weiss, halb), gelb)
        assertEquals(0xFFFFFFFF.toInt(), aus[0])
        // a lighter mark also stands out, opacity stays
        assertEquals(0xFF000000.toInt(), aus[1])
        assertEquals(0x80, aus[2] ushr 24)
        assertTrue((aus[2] and 0xFF) < 64)
    }
    @Test fun glyphWithLargeWhitePartGetsDarkArea() {
        // white a with an orange arc, otherwise transparent
        val weiss = 0xFFFFFFFF.toInt(); val orange = 0xFFFF9900.toInt()
        val px = IntArray(100) { i -> when { i < 40 -> weiss; i < 70 -> orange; else -> 0 } }
        assertEquals(app.tryfolio.ui.ZEICHEN_HELL, app.tryfolio.ui.LogoLooks.detectCutout(px)!!.background)
        // only multicoloured stays multicoloured
        val bunt = IntArray(100) { i -> if (i < 60) orange else 0 }
        assertEquals(app.tryfolio.ui.ZEICHEN_BUNT, app.tryfolio.ui.LogoLooks.detectCutout(bunt)!!.background)
    }
    // Helpers for the mask tests: 60 x 60, disc with radius 26 around the centre
    private val g = 60
    private fun isInsideDisc(x: Int, y: Int, r: Int = 26) = (x - 30) * (x - 30) + (y - 30) * (y - 30) <= r * r
    private fun inkPixel(m: IntArray, x: Int, y: Int) = (m[y * g + x] ushr 24) > 128

    @Test fun maskCoinWithWhiteGlyphShowsOnlyGlyph() {
        val rot = 0xFFD64035.toInt(); val weiss = 0xFFFFFFFF.toInt()
        // red disc, white bar in the middle
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            when { !isInsideDisc(x, y) -> 0; x in 24..36 && y in 15..45 -> weiss; else -> rot } }
        val m = LogoFreistellen.inkMask(px, g, g, null)
        assertTrue(inkPixel(m, 30, 30))
        assertFalse(inkPixel(m, 30, 8))
    }

    @Test fun maskKnockedOutGlyphBecomesInk() {
        val gruen = 0xFF1FB15AL.toInt()
        // green disc with two transparent bars as the mark
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            when { !isInsideDisc(x, y) -> 0; (x in 18..22 || x in 34..38) && y in 20..40 -> 0; else -> gruen } }
        val m = LogoFreistellen.inkMask(px, g, g, null)
        assertTrue(inkPixel(m, 20, 30))
        assertFalse(inkPixel(m, 28, 30))
        assertFalse(inkPixel(m, 30, 8))
    }

    @Test fun maskRingStaysRing() {
        val gruen = 0xFF81B4A1L.toInt()
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            if (isInsideDisc(x, y) && !isInsideDisc(x, y, 14)) gruen else 0 }
        val m = LogoFreistellen.inkMask(px, g, g, null)
        assertTrue(inkPixel(m, 30, 8))
        assertFalse(inkPixel(m, 30, 30))
    }

    @Test fun maskMultiPartLetteringStays() {
        val schwarz = 0xFF000000.toInt()
        // three letter blocks with inner space
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            val lx = x % 20
            if (y in 20..40 && lx in 2..17 && !(lx in 7..12 && y in 26..34)) schwarz else 0 }
        val m = LogoFreistellen.inkMask(px, g, g, null)
        assertTrue(inkPixel(m, 4, 30))
        assertFalse(inkPixel(m, 10, 30))
    }

    @Test fun maskWithAreaRemovesBackgroundAndInteriors() {
        val blau = 0xFF0044C9.toInt(); val weiss = 0xFFFFFFFF.toInt()
        // blue surface with a white O (inner space blue again)
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            if (isInsideDisc(x, y, 18) && !isInsideDisc(x, y, 10)) weiss else blau }
        val m = LogoFreistellen.inkMask(px, g, g, blau)
        assertTrue(inkPixel(m, 30, 15))
        assertFalse(inkPixel(m, 30, 30))
        assertFalse(inkPixel(m, 2, 2))
    }

    // Party sign: blue disc with a white letter on a white background
    @Test fun symbolOnWhiteIsSimple() {
        val blau = 0xFF1A4FA0.toInt()
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            if (isInsideDisc(x, y, 22) && !(x in 26..33 && y in 18..42)) blau else weiss }
        assertTrue(LogoFreistellen.isSimpleSymbol(px, g, g))
    }

    @Test fun symbolWithoutBackgroundIsSimple() {
        val orange = 0xFFF7931A.toInt()
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            if (isInsideDisc(x, y, 24)) (if (x in 27..32 && y in 20..40) weiss else orange) else 0 }
        assertTrue(LogoFreistellen.isSimpleSymbol(px, g, g))
    }

    // Category tile: white mark on an orange field
    @Test fun glyphOnColoredTileIsSymbol() {
        val orange = 0xFFF7931A.toInt()
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            if (x in 22..37 && y in 15..45) weiss else orange }
        assertTrue(LogoFreistellen.isSimpleSymbol(px, g, g))
    }

    // Striped flag: edge not uniform
    @Test fun stripedFlagIsNoSymbol() {
        val blau = 0xFF0057B7.toInt(); val gelb = 0xFFFFD700.toInt()
        val px = IntArray(g * g) { if (it / g < g / 2) blau else gelb }
        assertFalse(LogoFreistellen.isSimpleSymbol(px, g, g))
    }

    @Test fun verticalTricolorIsNoSymbol() {
        val farben = intArrayOf(0xFF002395.toInt(), weiss, 0xFFED2939.toInt())
        val px = IntArray(g * g) { farben[(it % g) * 3 / g] }
        assertFalse(LogoFreistellen.isSimpleSymbol(px, g, g))
    }

    // Tile with a softly fading edge (gradient into white), inside a green field with a white mark
    @Test fun symbolWithSoftFringeIsSimple() {
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            val r = minOf(x, y, g - 1 - x, g - 1 - y)
            if (r < 6) {
                val t = r / 6.0
                val rr = (255 - (255 - 0x76) * t).toInt(); val gg = (255 - (255 - 0xB9) * t).toInt(); val bb = (255 - 255 * t).toInt()
                (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
            } else if (x in 20..39 && y in 22..37) weiss else 0xFF76B900.toInt() }
        assertTrue(LogoFreistellen.isSimpleSymbol(px, g, g))
    }

    // The soft fringe is dropped, the ground is the green field; the mask contains only the white mark
    @Test fun symbolWithFringeBecomesGlyph() {
        val gruen = 0xFF76B900.toInt()
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            val r = minOf(x, y, g - 1 - x, g - 1 - y)
            // fading unevenly into white
            val s = (r * 2 + (x + y) % 5) .coerceAtMost(14)
            if (r < 6) (0xFF shl 24) or ((255 - (255 - 0x76) * s / 14) shl 16) or ((255 - (255 - 0xB9) * s / 14) shl 8) or (255 - 255 * s / 14)
            else if (x in 20..39 && y in 22..37) weiss else gruen }
        assertNull(LogoFreistellen.edgeColor(px, g, g))
        val t = LogoFreistellen.symbolParts(px, g, g)
        assertTrue(t.breite < g)
        assertNotNull(t.grund)
        val m = LogoFreistellen.glyphByLightness(t.px)
        fun opaquePixels(x: Int, y: Int) = (m[(y - 7) * t.breite + (x - 7)] ushr 24) > 128
        assertTrue(opaquePixels(30, 30))
        assertFalse(opaquePixels(10, 10))
    }

    // Tile with a colour gradient: the white mark is the smaller brightness group, the gradient is dropped entirely
    @Test fun glyphByBrightnessSeparatesGradient() {
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            if (x in 20..39 && y in 22..37) weiss
            else { val b = 120 + x * 2; (0xFF shl 24) or (20 shl 16) or ((40 + y) shl 8) or b } }
        val m = LogoFreistellen.glyphByLightness(px)
        assertTrue((m[30 * g + 30] ushr 24) > 200)
        assertTrue((m[5 * g + 5] ushr 24) < 30)
        assertTrue((m[55 * g + 55] ushr 24) < 30)
    }

    // Yellow surface, white ring, green chevron (three tones): white is paper, everything coloured is ink
    @Test fun multipleHuesBecomeInk() {
        val gelb = 0xFFFFC94A.toInt(); val gruen = 0xFF007A5E.toInt()
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            if (x >= 50 || y >= 50) gruen else if (x in 15..40 && y in 15..40) weiss else gelb }
        assertTrue(LogoFreistellen.hasMultipleHues(px))
        val m = LogoFreistellen.glyphByLightness(px)
        assertTrue((m[5 * g + 5] ushr 24) > 200)
        assertTrue((m[55 * g + 55] ushr 24) > 200)
        assertTrue((m[30 * g + 30] ushr 24) < 30)
        val sw = LogoFreistellen.monochromeByLightness(px)
        assertEquals(0, sw[5 * g + 5] and 0xFF)
        assertEquals(255, sw[30 * g + 30] and 0xFF)
    }

    // A gradient in one tone with a white mark counts as one hue
    @Test fun singleToneGradientIsOneHue() {
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            if (x in 20..39 && y in 22..37) weiss
            else (0xFF shl 24) or ((20 + x) shl 16) or ((40 + y) shl 8) or (150 + x) }
        assertFalse(LogoFreistellen.hasMultipleHues(px))
    }

    // Photo: many hues, even against a white background
    @Test fun photoIsNoSymbol() {
        val px = IntArray(g * g) { val x = it % g; val y = it / g
            if (x < 6 || y < 6 || x > g - 7 || y > g - 7) weiss
            else (0xFF shl 24) or ((x * 4 + y) % 256 shl 16) or ((y * 3 + x * 2) % 256 shl 8) or ((x * y) % 256) }
        assertFalse(LogoFreistellen.isSimpleSymbol(px, g, g))
    }

    // A wide image (flag format) never counts as a symbol
    @Test fun wideImageIsNoSymbol() {
        val b = 90; val h = 60
        val px = IntArray(b * h) { val x = it % b; val y = it / b
            if ((x - 45) * (x - 45) + (y - 30) * (y - 30) < 300) 0xFFBC002D.toInt() else weiss }
        assertFalse(LogoFreistellen.isSimpleSymbol(px, b, h))
    }
}
