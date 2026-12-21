package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.HebelSimulator
import app.tryfolio.i18n.HebelGrenzeTexte
import app.tryfolio.i18n.I18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Leverage simulator: slider from -3 to 5 in steps of 0.25 instead of eight levels.
class Fassung078HebelReglerTest {

    // All positions of the track and their leverages
    private val hebelAllePositionen = (0..HEBEL_POS_SCHRITTE).map { leverageAtPosition(it * HEBEL_SCHRITT) }

    @Test
    fun trackHasGridWithoutZero() {
        assertEquals(HEBEL_POS_SCHRITTE + 1, hebelAllePositionen.size)
        assertEquals(-3.0, hebelAllePositionen.first(), 0.0)
        assertEquals(5.0, hebelAllePositionen.last(), 0.0)
        assertTrue(hebelAllePositionen.none { it == 0.0 })
        // Between -1 and 1 there is nothing, otherwise the track rises in steps of 0.25
        assertTrue(hebelAllePositionen.none { it > -1.0 && it < 1.0 })
        assertEquals(hebelAllePositionen.size, hebelAllePositionen.toSet().size)
        hebelAllePositionen.zipWithNext().forEach { (a, b) ->
            assertEquals(if (a == -1.0) 2.0 else HEBEL_SCHRITT, b - a, 1e-12)
        }
        assertTrue(hebelAllePositionen.contains(2.25))
        assertTrue(hebelAllePositionen.containsAll(HebelSimulator.HEBEL))
    }

    @Test
    fun positionAndLeverageAreReversible() {
        hebelAllePositionen.forEachIndexed { i, h ->
            assertEquals(i * HEBEL_SCHRITT, leveragePosition(h), 1e-12)
            assertEquals(h, leverageAtPosition(leveragePosition(h)), 1e-12)
        }
        assertEquals(HebelSimulator.HEBEL_STANDARD, leverageAtPosition(leveragePosition(HebelSimulator.HEBEL_STANDARD)), 0.0)
    }

    @Test
    fun zeroIsNotSelectable() {
        assertEquals(1.0, snapLeverage(0.0), 0.0)
        assertEquals(1.0, snapLeverage(0.4), 0.0)
        assertEquals(1.0, snapLeverage(0.9), 0.0)
        assertEquals(-1.0, snapLeverage(-0.1), 0.0)
        assertEquals(-1.0, snapLeverage(-0.9), 0.0)
        assertEquals(2.25, snapLeverage(2.3), 0.0)
        assertEquals(2.5, snapLeverage(2.4), 0.0)
        assertEquals(5.0, snapLeverage(9.0), 0.0)
        assertEquals(-3.0, snapLeverage(-7.0), 0.0)
        assertEquals(2.0, snapLeverage(Double.NaN), 0.0)
    }

    @Test
    fun leverageValuesAreReadable() {
        val alt = I18n.lang
        try {
            I18n.lang = Lang.DE
            assertEquals("2", leverageNumberText(2.0))
            assertEquals("2,25", leverageNumberText(2.25))
            assertEquals("2,5", leverageNumberText(2.5))
            assertEquals("−0,75", leverageNumberText(-0.75))
            assertEquals("−3", leverageNumberText(-3.0))
            assertEquals("Aus 1.000 € mit Hebel 2,25", HebelGrenzeTexte.text(true, "h.kern.titel", listOf("1.000 €", leverageNumberText(2.25))))
            assertEquals("2,25×", HebelGrenzeTexte.text(true, "h.mal", listOf(leverageNumberText(2.25))))
            I18n.lang = Lang.EN
            assertEquals("2.25", leverageNumberText(2.25))
            assertEquals("From 1,000 € with leverage 2.5", HebelGrenzeTexte.text(false, "h.kern.titel", listOf("1,000 €", leverageNumberText(2.5))))
        } finally {
            I18n.lang = alt
        }
    }

    @Test
    fun fractionalLeverageResultBetweenNeighbours() {
        // One year of daily prices with small ups and downs on a rising trend; with such low volatility the return rises
        // in the range 2 to 2.5 with the leverage (with strong volatility the peak of the curve lies below that already)
        val tag = 86_400_000L
        val reihe = (0..400).map { i -> i * tag to 100.0 * (1.0 + 0.0006 * i) * (1.0 + 0.002 * if (i % 2 == 0) 1 else -1) }
        val a = HebelSimulator.Annahmen(aufschlag = 0.5, kosten = 0.75, zinsFest = 3.0)
        val zwei = HebelSimulator.calculateIt(reihe, 2.0, a)!!
        val mitte = HebelSimulator.calculateIt(reihe, 2.25, a)!!
        val zweiFuenf = HebelSimulator.calculateIt(reihe, 2.5, a)!!
        assertEquals(2.25, mitte.hebel, 0.0)
        assertTrue(mitte.renditeMit > zwei.renditeMit && mitte.renditeMit < zweiFuenf.renditeMit)
        assertTrue(mitte.endMit > zwei.endMit && mitte.endMit < zweiFuenf.endMit)
        assertNotEquals(zwei.rueckgangMit, mitte.rueckgangMit, 0.0)
        assertTrue(mitte.rueckgangMit > zwei.rueckgangMit && mitte.rueckgangMit < zweiFuenf.rueckgangMit)
        // Negative fractional leverages calculate too: a short on a rising price loses
        assertTrue(HebelSimulator.calculateIt(reihe, -1.5, a)!!.renditeMit < 0)
    }

    @Test
    fun curveRunsGaplessAcrossZero() {
        val tag = 86_400_000L
        val reihe = (0..400).map { i -> i * tag to 100.0 * (1.0 + 0.0006 * i) * (1.0 + 0.002 * if (i % 2 == 0) 1 else -1) }
        val a = HebelSimulator.Annahmen(aufschlag = 0.5, kosten = 0.75, zinsFest = 3.0)
        val k = HebelSimulator.curveFor(reihe, a)
        assertEquals(33, k.size)
        assertEquals(-3.0, k.first().first, 0.0)
        assertEquals(5.0, k.last().first, 0.0)
        k.zipWithNext().forEach { (p, q) -> assertEquals(HEBEL_SCHRITT, q.first - p.first, 1e-12) }
        listOf(-0.5, 0.0, 0.5).forEach { h ->
            val p = k.first { it.first == h }
            assertEquals(HebelSimulator.calculateIt(reihe, h, a)!!.renditeMit, p.second, 1e-12)
        }
        // Leverage 0 only yields the interest minus costs, which is less than leverage 0.5 with a rising price
        assertTrue(k.first { it.first == 0.5 }.second > k.first { it.first == 0.0 }.second)
    }
}
