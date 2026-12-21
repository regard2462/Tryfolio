package app.tryfolio.engine

import app.tryfolio.engine.LogoAufloesung
import app.tryfolio.ui.LogoFeld
import app.tryfolio.ui.LogoLooks
import app.tryfolio.ui.LogoPixel
import app.tryfolio.ui.inkField
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// mask for black-and-white without background with invented images: a logo must never end up invisible.
class Fassung086LogoMaskeTest {
    private fun pictureOf(w: Int, h: Int, f: (Int, Int) -> Int): LogoPixel {
        val px = IntArray(w * h) { f(it % w, it / w) }
        return object : LogoPixel {
            override val breite = w
            override val hoehe = h
            override fun downscaledPixels(n: Int): IntArray? = IntArray(n * n) { i -> px[((i / n) * h / n) * w + (i % n) * w / n] }
            override fun fieldOf(maxKante: Int): LogoFeld? = LogoFeld(w, h, px)
        }
    }

    private val schwarz = 0xFF000000.toInt()
    private val weiss = 0xFFFFFFFF.toInt()

    private fun cashCoverage(m: LogoFeld) = LogoAufloesung.visibleShare(m.px)

    @Test fun version086BlackSolidGlyphOnTransparentBackground() {
        // thick black block with small notch, transparent all around
        val b = pictureOf(100, 100) { x, y -> if (x in 20..79 && y in 15..84 && !(x in 50..59 && y in 15..30)) schwarz else 0 }
        val m = inkField(b, LogoLooks.analyze(b))
        assertNotNull(m)
        assertTrue(cashCoverage(m!!) >= LogoAufloesung.MASKE_MIN)
    }

    @Test fun version086BlackRingOnTransparentBackground() {
        val b = pictureOf(100, 100) { x, y -> val dx = x - 50; val dy = y - 50; val d = dx * dx + dy * dy; if (d in 1000..2000) schwarz else 0 }
        val m = inkField(b, LogoLooks.analyze(b))
        assertNotNull(m)
        assertTrue(cashCoverage(m!!) >= LogoAufloesung.MASKE_MIN)
    }

    @Test fun version086WhiteGlyphOnTransparentBackground() {
        val b = pictureOf(100, 100) { x, y -> if (x in 25..74 && y in 40..60) weiss else 0 }
        val m = inkField(b, LogoLooks.analyze(b))
        assertNotNull(m)
        assertTrue(cashCoverage(m!!) >= LogoAufloesung.MASKE_MIN)
    }

    @Test fun version086EmptyImageGivesNoMask() {
        val b = pictureOf(100, 100) { _, _ -> 0 }
        assertNull(inkField(b, LogoLooks.analyze(b)))
    }

    @Test fun version086MaskNeverAlmostEmpty() {
        // whichever mask comes out: either none or one with a visible share
        val bilder = listOf(
            pictureOf(100, 100) { x, y -> if (x in 10..89 && y in 10..89) 0xFF1428A0.toInt() else 0 },
            pictureOf(100, 100) { x, y -> if (x in 10..89 && y in 10..89) (if (x in 40..60 && y in 40..60) weiss else schwarz) else 0 },
            pictureOf(100, 100) { _, _ -> schwarz },
        )
        for (b in bilder) {
            val m = inkField(b, LogoLooks.analyze(b))
            if (m != null) assertTrue(cashCoverage(m) >= LogoAufloesung.MASKE_MIN)
        }
    }
}
