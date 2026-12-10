package app.tryfolio.engine

import app.tryfolio.engine.LogoAufloesung
import app.tryfolio.ui.LogoFeld
import app.tryfolio.ui.LogoLooks
import app.tryfolio.ui.LogoPixel
import app.tryfolio.ui.tinteFeld
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Maske fuer Schwarz-weiss ohne Hintergrund mit erfundenen Bildern: ein Logo darf nie unsichtbar enden.
class Fassung086LogoMaskeTest {
    private fun bild(w: Int, h: Int, f: (Int, Int) -> Int): LogoPixel {
        val px = IntArray(w * h) { f(it % w, it / w) }
        return object : LogoPixel {
            override val breite = w
            override val hoehe = h
            override fun verkleinert(n: Int): IntArray? = IntArray(n * n) { i -> px[((i / n) * h / n) * w + (i % n) * w / n] }
            override fun feld(maxKante: Int): LogoFeld? = LogoFeld(w, h, px)
        }
    }

    private val schwarz = 0xFF000000.toInt()
    private val weiss = 0xFFFFFFFF.toInt()

    private fun deckung(m: LogoFeld) = LogoAufloesung.sichtbarerAnteil(m.px)

    @Test fun fassung086SchwarzesVollzeichenAufDurchsichtigemGrund() {
        // Dicker schwarzer Block mit kleiner Kerbe, durchsichtig ringsum
        val b = bild(100, 100) { x, y -> if (x in 20..79 && y in 15..84 && !(x in 50..59 && y in 15..30)) schwarz else 0 }
        val m = tinteFeld(b, LogoLooks.analyze(b))
        assertNotNull(m)
        assertTrue(deckung(m!!) >= LogoAufloesung.MASKE_MIN)
    }

    @Test fun fassung086SchwarzerRingAufDurchsichtigemGrund() {
        val b = bild(100, 100) { x, y -> val dx = x - 50; val dy = y - 50; val d = dx * dx + dy * dy; if (d in 1000..2000) schwarz else 0 }
        val m = tinteFeld(b, LogoLooks.analyze(b))
        assertNotNull(m)
        assertTrue(deckung(m!!) >= LogoAufloesung.MASKE_MIN)
    }

    @Test fun fassung086WeissesZeichenAufDurchsichtigemGrund() {
        val b = bild(100, 100) { x, y -> if (x in 25..74 && y in 40..60) weiss else 0 }
        val m = tinteFeld(b, LogoLooks.analyze(b))
        assertNotNull(m)
        assertTrue(deckung(m!!) >= LogoAufloesung.MASKE_MIN)
    }

    @Test fun fassung086LeeresBildGibtKeineMaske() {
        val b = bild(100, 100) { _, _ -> 0 }
        assertNull(tinteFeld(b, LogoLooks.analyze(b)))
    }

    @Test fun fassung086MaskeNieNahezuLeer() {
        // Egal welche Maske herauskommt: entweder keine oder eine mit sichtbarem Anteil
        val bilder = listOf(
            bild(100, 100) { x, y -> if (x in 10..89 && y in 10..89) 0xFF1428A0.toInt() else 0 },
            bild(100, 100) { x, y -> if (x in 10..89 && y in 10..89) (if (x in 40..60 && y in 40..60) weiss else schwarz) else 0 },
            bild(100, 100) { _, _ -> schwarz },
        )
        for (b in bilder) {
            val m = tinteFeld(b, LogoLooks.analyze(b))
            if (m != null) assertTrue(deckung(m) >= LogoAufloesung.MASKE_MIN)
        }
    }
}
