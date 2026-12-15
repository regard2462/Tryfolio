package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung085LogoRahmenTest {
    private val weiss = 0xFFFFFFFF.toInt()
    private val schwarz = 0xFF000000.toInt()

    // Weisse Flaeche 100 x 100 mit schwarzem Zeichen von x0..x1, y0..y1
    private fun platte(x0: Int, y0: Int, x1: Int, y1: Int, n: Int = 100) =
        IntArray(n * n) { i -> val x = i % n; val y = i / n; if (x in x0..x1 && y in y0..y1) schwarz else weiss }

    @Test
    fun kleinesZeichenWirdGross() {
        // wie das Apple-Logo: Zeichen 40 x 47 auf 100 Pixeln
        val r = LogoFreistellen.plattenRahmen(platte(30, 24, 69, 70), 100, 100)
        assertNotNull(r)
        val (px, b, h) = r!!
        assertEquals(b, h)
        assertTrue(47.0 / b in 0.58..0.66)
        // Rand bleibt Flaeche, Mitte ist Zeichen
        assertEquals(weiss, px[0])
        assertEquals(schwarz, px[(h / 2) * b + b / 2])
    }

    @Test
    fun grossesZeichenBleibt() {
        assertNull(LogoFreistellen.plattenRahmen(platte(10, 10, 89, 89), 100, 100))
    }

    @Test
    fun durchsichtigBleibt() {
        val px = IntArray(100 * 100) { i -> if (i % 100 in 45..55 && i / 100 in 45..55) schwarz else 0 }
        assertNull(LogoFreistellen.plattenRahmen(px, 100, 100))
    }

    @Test
    fun zeichenAmRandWirdMitFlaecheAufgefuellt() {
        val r = LogoFreistellen.plattenRahmen(platte(2, 2, 21, 21), 100, 100)
        assertNotNull(r)
        val (px, b, _) = r!!
        // Ausserhalb der Vorlage steht die Randfarbe
        assertEquals(weiss, px[0])
    }

    // Deutsche Bank: weisse Flaeche, blauer Rahmen um weisse Mitte mit blauem Strich. Nach dem Abziehen der Flaeche ist der Rest
    // das Zeichen (Rahmen und Strich bleiben deckend, die Mitte faellt weg), er darf nicht als Plaettchen weggeschaelt werden.
    @Test
    fun rahmenZeichenAufFlaecheBleibtDeckend() {
        val blau = 0xFF0010ACL.toInt()
        val n = 200
        val px = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val rahmen = x in 50..149 && y in 50..149 && !(x in 66..133 && y in 66..133)
            val strich = x in 70..130 && y in 70..130 && kotlin.math.abs((x - 100) + (y - 100)) <= 4
            if (rahmen || strich) blau else weiss
        }
        val m = LogoFreistellen.tinteMaske(px, n, n, weiss)
        fun a(x: Int, y: Int) = (m[y * n + x] ushr 24) and 0xFF
        assertEquals(255, a(55, 100))
        assertEquals(255, a(100, 100))
        assertEquals(0, a(80, 80))
        assertEquals(0, a(10, 10))
    }

    // Weisser Schriftzug mit Ring-Buchstaben (o) auf teal Flaeche: das Loch im Ring wird durchsichtig, die Schrift bleibt.
    @Test
    fun buchstabenLochWirdDurchsichtig() {
        val teal = 0xFF16687EL.toInt()
        val n = 100
        val px = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val dx = x - 50; val dy = y - 40
            val d2 = dx * dx + dy * dy
            if (d2 in 9..36 || (x in 10..69 && y in 70..89)) weiss else teal
        }
        val aus = LogoFreistellen.freistellen(px, n, n)
        assertEquals(0, aus[0] ushr 24)
        assertEquals(255, aus[40 * n + 55] ushr 24)
        assertEquals(255, aus[80 * n + 30] ushr 24)
        assertEquals(0, aus[40 * n + 50] ushr 24)
    }

    // Rahmen mit Strich auf weisser Flaeche (Deutsche Bank): die weisse Mitte im Rahmen wird durchsichtig, Rahmen und Strich bleiben.
    @Test
    fun rahmenMitteWirdDurchsichtig() {
        val blau = 0xFF0010ACL.toInt()
        val n = 200
        val px = IntArray(n * n) { i ->
            val x = i % n; val y = i / n
            val rahmen = x in 50..149 && y in 50..149 && !(x in 66..133 && y in 66..133)
            val strich = x in 70..130 && y in 70..130 && kotlin.math.abs((x - 100) + (y - 100)) <= 4
            if (rahmen || strich) blau else weiss
        }
        val aus = LogoFreistellen.freistellen(px, n, n)
        assertEquals(255, aus[100 * n + 55] ushr 24)
        assertEquals(255, aus[100 * n + 100] ushr 24)
        assertEquals(0, aus[80 * n + 80] ushr 24)
        assertEquals(0, aus[10 * n + 10] ushr 24)
    }
}
