package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung085LogoRahmenTest {
    private val weiss = 0xFFFFFFFF.toInt()
    private val schwarz = 0xFF000000.toInt()

    // white area 100 x 100 with black mark from x0..x1, y0..y1
    private fun platte(x0: Int, y0: Int, x1: Int, y1: Int, n: Int = 100) =
        IntArray(n * n) { i -> val x = i % n; val y = i / n; if (x in x0..x1 && y in y0..y1) schwarz else weiss }

    @Test
    fun kleinesZeichenWirdGross() {
        // like the Apple logo: mark 40 x 47 on 100 pixels
        val r = LogoFreistellen.plattenRahmen(platte(30, 24, 69, 70), 100, 100)
        assertNotNull(r)
        val (px, b, h) = r!!
        assertEquals(b, h)
        assertTrue(47.0 / b in 0.58..0.66)
        // edge stays area, center is mark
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
        // outside the template is the edge color
        assertEquals(weiss, px[0])
    }

    // Deutsche Bank: white area, blue frame around white center with blue stroke. After removing the area, the rest is
    // the mark (frame and stroke stay opaque, the center is dropped), it must not be peeled away as a badge.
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

    // white lettering with ring letters (o) on teal area: the hole in the ring becomes transparent, the lettering stays.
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

    // frame with stroke on white area (Deutsche Bank): the white center inside the frame becomes transparent, frame and stroke stay.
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
