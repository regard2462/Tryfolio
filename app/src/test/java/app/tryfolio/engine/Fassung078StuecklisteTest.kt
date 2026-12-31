package app.tryfolio.engine

import app.tryfolio.engine.Stueckliste.Posten
import app.tryfolio.i18n.StuecklisteTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 0.78: share list from orders in euros (whole shares with remaining amount, fractional shares).
class Fassung078StuecklisteTest {

    private fun Stueckliste.Ergebnis.pieceCount(k: String) = zeilen.firstOrNull { it.key == k }?.stuecke

    @Test
    fun wholeSharesWithRemainder() {
        val e = Stueckliste.calculateIt(listOf(Posten("A", 120.0, 500.0), Posten("B", 45.0, 300.0), Posten("C", 150.0, 200.0)), false)
        // Rounded down: A 4 (480), B 6 (270), C 1 (150), remainder 100. Gaps: A 20, B 30, C 50; only B is affordable and
        // brings it closer to the target (30 > 22.5)
        assertEquals(4.0, e.pieceCount("A")!!, 1e-9)
        assertEquals(7.0, e.pieceCount("B")!!, 1e-9)
        assertEquals(1.0, e.pieceCount("C")!!, 1e-9)
        assertEquals(1000.0, e.budget, 1e-9)
        assertEquals(1000.0 - 480.0 - 315.0 - 150.0, e.rest, 1e-9)
        assertEquals(e.budget, e.zeilen.sumOf { it.betrag } + e.rest, 1e-9)
    }

    @Test
    fun noShareWithoutBenefit() {
        // 90 EUR for a share at 100: the gap (90) is larger than half a share, but the money is not enough
        val e = Stueckliste.calculateIt(listOf(Posten("A", 100.0, 90.0)), false)
        assertTrue(e.zeilen.isEmpty())
        assertEquals(90.0, e.rest, 1e-9)
        // 240 EUR, share at 100: two shares, the third would be further from the target and not affordable
        val f = Stueckliste.calculateIt(listOf(Posten("A", 100.0, 240.0)), false)
        assertEquals(2.0, f.pieceCount("A")!!, 1e-9)
        assertEquals(40.0, f.rest, 1e-9)
    }

    @Test
    fun rebalancingSaleCoversPurchase() {
        // Sale of 500 desired, whole shares yield only 420; for the purchases 420 remain instead of 500
        val e = Stueckliste.calculateIt(listOf(Posten("V", 140.0, -500.0, bestand = 10.0), Posten("K", 50.0, 300.0), Posten("L", 80.0, 200.0)), false)
        assertEquals(-3.0, e.pieceCount("V")!!, 1e-9)
        assertEquals(420.0, e.budget, 1e-9)
        val gekauft = e.zeilen.filter { it.stuecke > 0 }.sumOf { it.betrag }
        assertTrue(gekauft <= 420.0 + 1e-9)
        assertEquals(420.0, gekauft + e.rest, 1e-9)
        // K 6 (300), L 2 (160) would be 460: one share less where the least is missing (K, gap 0)
        assertEquals(5.0, e.pieceCount("K")!!, 1e-9)
        assertEquals(2.0, e.pieceCount("L")!!, 1e-9)
        assertEquals(10.0, e.rest, 1e-9)
    }

    @Test
    fun sellAtMostTheHolding() {
        val e = Stueckliste.calculateIt(listOf(Posten("V", 10.0, -500.0, bestand = 12.5)), false)
        assertEquals(-12.0, e.pieceCount("V")!!, 1e-9)
        val b = Stueckliste.calculateIt(listOf(Posten("V", 10.0, -500.0, bestand = 12.5)), true)
        assertEquals(-12.5, b.pieceCount("V")!!, 1e-9)
    }

    @Test
    fun fractionalSharesHitExactly() {
        val e = Stueckliste.calculateIt(listOf(Posten("A", 120.0, 500.0), Posten("B", 45.0, 300.0), Posten("V", 80.0, -800.0)), true)
        assertEquals(500.0 / 120.0, e.pieceCount("A")!!, 1e-9)
        assertEquals(300.0 / 45.0, e.pieceCount("B")!!, 1e-9)
        assertEquals(-10.0, e.pieceCount("V")!!, 1e-9)
        assertEquals(0.0, e.rest, 1e-9)
    }

    @Test
    fun basketFromWeights() {
        val e = Stueckliste.basketFromWeights(listOf(Triple("A", 200.0, 60.0), Triple("B", 30.0, 40.0), Triple("X", 0.0, 10.0)), 1_100.0, false)
        // X without a price is dropped, its share (100 EUR) is not invested: A 600, B 400
        assertEquals(3.0, e.pieceCount("A")!!, 1e-9)
        assertEquals(13.0, e.pieceCount("B")!!, 1e-9)
        assertNull(e.pieceCount("X"))
        assertEquals(10.0, e.rest, 1e-9)
        assertTrue(Stueckliste.basketFromWeights(emptyList(), 1000.0, false).zeilen.isEmpty())
        assertTrue(Stueckliste.basketFromWeights(listOf(Triple("A", 10.0, 1.0)), 0.0, false).zeilen.isEmpty())
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(StuecklisteTexte.keyOf(true), StuecklisteTexte.keyOf(false))
        for (k in StuecklisteTexte.keyOf(true)) for (d in listOf(true, false)) {
            val text = StuecklisteTexte.text(d, k, listOf("1", "2"))
            assertTrue(k, text.isNotBlank())
            assertFalse(k, text.contains("{"))
            listOf("—", "–", "…").forEach { assertFalse("$k: $it", text.contains(it)) }
        }
    }
}
