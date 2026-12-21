package app.tryfolio.engine

import app.tryfolio.engine.LogoAufloesung.Eignung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// selection of the logo source by pixel size, cache keys and reading the size from the bytes (invented data).
class Fassung086LogoAufloesungTest {
    private fun png(b: Int, h: Int): ByteArray {
        val k = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13,
            'I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte())
        fun be(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
        return k + be(b) + be(h) + ByteArray(8)
    }

    private fun jpeg(b: Int, h: Int): ByteArray {
        val kopf = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 4, 0, 0)
        val sof = byteArrayOf(0xFF.toByte(), 0xC0.toByte(), 0, 11, 8, (h shr 8).toByte(), h.toByte(), (b shr 8).toByte(), b.toByte(), 3, 1, 0x22, 0)
        return kopf + sof + ByteArray(12)
    }

    @Test fun fassung086Eignung() {
        // display 48 dp at density 2.5: 120 pixels; good from 72, stopgap from 42
        val noetig = LogoAufloesung.noetigePixel(48, 2.5f)
        assertEquals(120, noetig)
        assertEquals(Eignung.ZU_KLEIN, LogoAufloesung.eignung(16, noetig))
        assertEquals(Eignung.ZU_KLEIN, LogoAufloesung.eignung(41, noetig))
        assertEquals(Eignung.NOTFALL, LogoAufloesung.eignung(42, noetig))
        assertEquals(Eignung.NOTFALL, LogoAufloesung.eignung(71, noetig))
        assertEquals(Eignung.GUT, LogoAufloesung.eignung(72, noetig))
        assertEquals(Eignung.GUT, LogoAufloesung.eignung(250, noetig))
        // a 100-pixel image is still good in the header at density 3 (144 pixels), a 64-pixel image only a stopgap
        assertEquals(Eignung.GUT, LogoAufloesung.eignung(100, LogoAufloesung.noetigePixel(48, 3f)))
        assertEquals(Eignung.NOTFALL, LogoAufloesung.eignung(64, LogoAufloesung.noetigePixel(48, 3f)))
        // list tile 36 dp at density 2.0: 72 pixels, a 64 image is good
        assertEquals(Eignung.GUT, LogoAufloesung.eignung(64, LogoAufloesung.noetigePixel(36, 2f)))
    }

    @Test fun fassung086NoetigeGrenzen() {
        // never more than is decoded, never below 1
        assertEquals(LogoAufloesung.DECODE_KANTE, LogoAufloesung.noetigePixel(120, 4f))
        assertEquals(1, LogoAufloesung.noetigePixel(0, 3f))
    }

    @Test fun fassung086KleinesSymbolWirdUebersprungen() {
        val noetig = LogoAufloesung.noetigePixel(48, 2.5f)
        // first source 16 pixels, second 200: the second wins
        assertEquals("b", LogoAufloesung.auswahl(listOf("a" to 16, "b" to 200), noetig))
        // first source good: it stays even if the second is larger
        assertEquals("a", LogoAufloesung.auswahl(listOf("a" to 140, "b" to 250), noetig))
        // unknown size counts as good
        assertEquals("a", LogoAufloesung.auswahl(listOf("a" to null, "b" to 250), noetig))
    }

    @Test fun fassung086NotloesungUndErsatz() {
        val noetig = LogoAufloesung.noetigePixel(48, 2.5f)
        // no source good: the largest stopgap
        assertEquals("b", LogoAufloesung.auswahl(listOf("a" to 50, "b" to 70, "c" to 16), noetig))
        // tie: the one named earlier
        assertEquals("a", LogoAufloesung.auswahl(listOf("a" to 60, "b" to 60), noetig))
        // everything too small: no image, the letter field stays
        assertNull(LogoAufloesung.auswahl(listOf("a" to 16, "b" to 32, "c" to 40), noetig))
        assertNull(LogoAufloesung.auswahl(emptyList(), noetig))
    }

    @Test fun fassung086SchluesselTraegtDieGroesse() {
        val a = LogoAufloesung.schluessel("https://x.test/a.png")
        val b = LogoAufloesung.schluessel("https://x.test/a.png", 32)
        assertNotEquals(a, b)
        assertEquals("https://x.test/a.png@256", a)
        assertNotEquals(LogoAufloesung.schluessel("https://x.test/a.png"), LogoAufloesung.schluessel("https://x.test/b.png"))
    }

    @Test fun fassung086GroesseAusDenBytes() {
        assertEquals(16 to 16, BildMasse.lesen(png(16, 16)))
        assertEquals(250 to 120, BildMasse.lesen(png(250, 120)))
        assertEquals(300 to 200, BildMasse.lesen(jpeg(300, 200)))
        assertEquals(LogoAufloesung.kante(250, 120), 250)
        // truncated, empty, unknown or zero dimension: no size
        assertNull(BildMasse.lesen(ByteArray(0)))
        assertNull(BildMasse.lesen(png(16, 16).copyOf(10)))
        assertNull(BildMasse.lesen(ByteArray(64) { 7 }))
        assertNull(BildMasse.lesen(png(0, 16)))
    }

    @Test fun fassung086GifUndWebp() {
        val gif = "GIF89a".encodeToByteArray() + byteArrayOf(40, 0, 30, 0) + ByteArray(16)
        assertEquals(40 to 30, BildMasse.lesen(gif))
        // WebP VP8X: width and height each minus one in 24 bits
        val webp = "RIFF".encodeToByteArray() + ByteArray(4) + "WEBPVP8X".encodeToByteArray() + ByteArray(8) +
            byteArrayOf(99, 0, 0, 49, 0, 0) + ByteArray(4)
        assertEquals(100 to 50, BildMasse.lesen(webp))
    }

    @Test fun fassung086InhaltsRadiusUndMassstab() {
        val n = 48
        val grund = 0xFF00A8AA.toInt()
        val weiss = 0xFFFFFFFF.toInt()
        fun feld(f: (Int, Int) -> Boolean) = IntArray(n * n) { i -> if (f(i % n, i / n)) weiss else grund }
        // empty area: no content
        assertNull(LogoAufloesung.inhaltsRadius(feld { _, _ -> false }, n, grund))
        // lettering from edge to edge: radius about half the diagonal of the content box
        val breit = LogoAufloesung.inhaltsRadius(feld { _, y -> y in 20..27 }, n, grund)!!
        assertTrue(breit in 0.5f..0.54f)
        assertEquals(0.88f, LogoAufloesung.massstab(breit, 1f, 1.14f), 0.03f)
        // small mark in the middle: magnification stays at the upper limit
        val klein = LogoAufloesung.inhaltsRadius(feld { x, y -> x in 18..29 && y in 18..29 }, n, grund)!!
        assertTrue(klein < 0.2f)
        assertEquals(1.14f, LogoAufloesung.massstab(klein, 1f, 1.14f), 0.0001f)
        // without measurement: upper limit
        assertEquals(1.14f, LogoAufloesung.massstab(null, 1f, 1.14f), 0.0001f)
        // free-standing mark (mark share 0.72) is never enlarged, a mark reaching into the corner shrinks down to 0.7
        assertEquals(1f, LogoAufloesung.massstab(0.5f, 0.72f, 1f), 0.0001f)
        assertEquals(0.7f, LogoAufloesung.massstab(0.71f, 1f, 1f), 0.0001f)
        // transparent background: visible pixels count; a fully filled image stays unmeasured
        val durchsichtig = IntArray(n * n) { i -> if (i % n in 4..43 && i / n in 20..27) weiss else 0 }
        assertTrue(LogoAufloesung.inhaltsRadius(durchsichtig, n, null)!! < 0.5f)
        assertNull(LogoAufloesung.inhaltsRadius(IntArray(n * n) { weiss }, n, null))
        assertNull(LogoAufloesung.inhaltsRadius(IntArray(16), 4, grund))
    }

    @Test fun fassung086SchwarzeFlaecheUmkehren() {
        val n = 48
        val schwarz = 0xFF000000.toInt()
        val weiss = 0xFFFFFFFF.toInt()
        val rot = 0xFFE02020.toInt()
        assertTrue(LogoAufloesung.fastSchwarz(schwarz))
        assertTrue(LogoAufloesung.fastSchwarz(0xFF0A0A0C.toInt()))
        assertEquals(false, LogoAufloesung.fastSchwarz(0xFF1428A0.toInt()))
        assertEquals(false, LogoAufloesung.fastSchwarz(0xFF00A8AA.toInt()))
        val text = IntArray(n * n) { i -> if (i / n in 20..27) weiss else schwarz }
        assertTrue(LogoAufloesung.inhaltUnbunt(text, n, schwarz))
        val bunt = IntArray(n * n) { i -> if (i / n in 20..27) rot else schwarz }
        assertEquals(false, LogoAufloesung.inhaltUnbunt(bunt, n, schwarz))
        assertEquals(false, LogoAufloesung.inhaltUnbunt(IntArray(n * n) { schwarz }, n, schwarz))
    }

    @Test fun fassung086RandfarbeOhneSaum() {
        val n = 48
        val innen = 0xFF00ABAD.toInt()
        val saum = 0xFF25B7B9.toInt()
        // outermost cells lighter (compression fringe), uniform behind them: the uniform color is measured
        val feld = IntArray(n * n) { i -> val x = i % n; val y = i / n; if (x < 2 || y < 2 || x > n - 3 || y > n - 3) saum else innen }
        assertEquals(innen, LogoAufloesung.randfarbe(feld, n))
        // lettering in the middle does not change the edge color
        val mitText = feld.copyOf().also { for (y in 20..27) for (x in 6..41) it[y * n + x] = 0xFFFFFFFF.toInt() }
        assertEquals(innen, LogoAufloesung.randfarbe(mitText, n))
        // transparent edge: no edge color
        assertNull(LogoAufloesung.randfarbe(IntArray(n * n), n))
        assertNull(LogoAufloesung.randfarbe(IntArray(4), 2))
    }

    @Test fun fassung086SaumBeschneidetKeinenInhalt() {
        val n = 48
        val grund = 0xFF00ABAD.toInt()
        val weiss = 0xFFFFFFFF.toInt()
        val mitte = IntArray(n * n) { i -> if (i % n in 12..35 && i / n in 12..35) weiss else grund }
        assertEquals(LogoAufloesung.SAUM, LogoAufloesung.saumFuer(mitte, n, grund), 0.0001f)
        val breit = IntArray(n * n) { i -> if (i % n in 1..46 && i / n in 20..27) weiss else grund }
        assertTrue(LogoAufloesung.saumFuer(breit, n, grund) < 0.02f)
        val kante = IntArray(n * n) { i -> if (i / n in 20..27) weiss else grund }
        assertEquals(0f, LogoAufloesung.saumFuer(kante, n, grund), 0.0001f)
        assertEquals(0f, LogoAufloesung.saumFuer(IntArray(4), 2, grund), 0.0001f)
    }
}
