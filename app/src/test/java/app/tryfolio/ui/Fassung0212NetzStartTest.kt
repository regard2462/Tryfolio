package app.tryfolio.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86 review 2: the start view of the network shows the starting company with neighbours instead of a single node.
class Fassung0212NetzStartTest {
    private var n = 0
    private fun k(x: Float, y: Float, start: Boolean = false) = NetzStart.Kasten("k${n++}", x, y, 120f, 60f, start)

    @Test fun keineKaestenKeineAnsicht() {
        assertNull(NetzStart.ansicht(emptyList(), 1000f, 1800f, 72f, 0.8f))
    }

    @Test fun kleinesNetzStehtGanzDa() {
        val a = NetzStart.ansicht(listOf(k(0f, 0f, true), k(300f, 0f), k(-300f, 200f)), 1000f, 1800f, 72f, 0.8f)!!
        assertEquals(1f, a.skala, 1e-6f)
        // The box of all boxes (x from -360 to 360, y from -30 to 230) is in the middle of the area
        assertEquals(500f, a.versatzX, 1e-3f)
        assertEquals(800f, a.versatzY, 1e-3f)
    }

    @Test fun weitesNetzZeigtDieNaechstenNachbarnInLesbarerGroesse() {
        // Starting company in the middle, six neighbours at 600 pixels distance, others very far away
        val start = k(0f, 0f, true)
        val nah = listOf(k(600f, 0f), k(-600f, 0f), k(0f, 700f), k(0f, -700f), k(500f, 500f), k(-500f, -500f))
        val fern = listOf(k(6000f, 0f), k(-6000f, 3000f), k(0f, 9000f))
        val a = NetzStart.ansicht(listOf(start) + nah + fern, 1000f, 1800f, 72f, 0.8f)!!
        assertTrue("Skala ${a.skala}", a.skala >= NetzStart.MINDEST)
        // The starting company and one neighbour are in view
        fun sichtbar(x: Float, y: Float) = x * a.skala + a.versatzX in 0f..1000f && y * a.skala + a.versatzY in 0f..1800f
        assertTrue(sichtbar(0f, 0f))
        assertTrue(sichtbar(600f, 0f))
        assertTrue(sichtbar(0f, 700f))
        // Starting company in the middle, shown boxes including margin entirely in view
        assertEquals(500f, a.versatzX, 1e-3f)
        assertEquals(900f, a.versatzY, 1e-3f)
        for (kk in listOf(start) + nah.take(6)) {
            assertTrue((kk.x - kk.b / 2f) * a.skala + a.versatzX >= 0f && (kk.x + kk.b / 2f) * a.skala + a.versatzX <= 1000f)
            assertTrue((kk.y - kk.h / 2f) * a.skala + a.versatzY >= 0f && (kk.y + kk.h / 2f) * a.skala + a.versatzY <= 1800f)
        }
    }

    @Test fun liegtAuchDerNaechsteNachbarWeitWegStehtDieAusgangsfirmaAlleinInDerMitte() {
        val start = k(0f, 0f, true)
        val a = NetzStart.ansicht(listOf(start, k(4000f, 0f), k(0f, 5000f)), 1000f, 1800f, 72f, 0.8f)!!
        assertEquals(1f, a.skala, 1e-6f)
        assertEquals(500f, a.versatzX, 1e-3f)
        assertEquals(900f, a.versatzY, 1e-3f)
    }

    @Test fun einseitigesNetzWirdAlsBoxZentriertOhneAnschnitt() {
        // Neighbours only left of the starting company: the box of all shown boxes is in the middle
        val start = k(0f, 0f, true)
        val l = listOf(k(-900f, -300f), k(-700f, 400f), k(-1100f, 0f))
        val fern = listOf(k(-9000f, 0f))
        val a = NetzStart.ansicht(listOf(start) + l + fern, 1000f, 1800f, 72f, 0.8f)!!
        assertTrue(a.skala >= NetzStart.MINDEST && a.skala <= 1f)
        val gezeigt = listOf(start) + l
        val links = gezeigt.minOf { it.x - it.b / 2f } * a.skala + a.versatzX
        val rechts = gezeigt.maxOf { it.x + it.b / 2f } * a.skala + a.versatzX
        assertEquals(1000f, links + rechts, 1e-2f)
        assertTrue(links >= 0f && rechts <= 1000f)
        // No box cut off, not even the distant one
        val fl = -9000f * a.skala + a.versatzX
        assertTrue(fl + 60f * a.skala <= 0f)
    }

    @Test fun passtDieBoxBeiMindestskalaNichtEntfallenDieFernstenNachbarn() {
        val start = k(0f, 0f, true)
        val nah = listOf(k(500f, 0f), k(-500f, 0f))
        val fern = listOf(k(1500f, 0f), k(-1500f, 0f))
        val a = NetzStart.ansicht(listOf(start) + nah + fern, 1000f, 1800f, 72f, 0.8f)!!
        assertTrue(a.skala >= NetzStart.MINDEST)
        for (kk in listOf(start) + nah) {
            assertTrue((kk.x - kk.b / 2f) * a.skala + a.versatzX >= 0f && (kk.x + kk.b / 2f) * a.skala + a.versatzX <= 1000f)
        }
    }
}
