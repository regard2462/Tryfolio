package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.80] insider sales, Congress and a single rating change count half, from a lead of two rating changes in full
class Fassung080WaageTest {
    private val jetzt = 1_800_000_000_000L

    private fun weightOf(f: BullBear.Fakten, k: BullBear.Kennzahl) = BullBear.evaluate(f, emptyList(), jetzt).first { it.kennzahl == k }.gewicht

    @Test fun softSignalsCountHalf() {
        assertEquals(0.5, weightOf(BullBear.Fakten(insider = -100), BullBear.Kennzahl.INSIDER_VERKAUFEN), 1e-9)
        assertEquals(1.5, weightOf(BullBear.Fakten(insider = 80), BullBear.Kennzahl.INSIDER_KAUFEN), 1e-9)
        assertEquals(0.5, weightOf(BullBear.Fakten(kongress = 3 to 7), BullBear.Kennzahl.KONGRESS_VERKAUFT), 1e-9)
        assertEquals(0.5, weightOf(BullBear.Fakten(stufen = 0 to 1), BullBear.Kennzahl.STUFEN_AB), 1e-9)
        assertEquals(1.0, weightOf(BullBear.Fakten(stufen = 0 to 2), BullBear.Kennzahl.STUFEN_AB), 1e-9)
        assertEquals(1.0, weightOf(BullBear.Fakten(stufen = 4 to 1), BullBear.Kennzahl.STUFEN_HOCH), 1e-9)
    }

    // case like Alphabet: five strong figures in favor, against it falling quarterly earnings, negative free cash flow and three soft signals
    @Test fun strongNumbersOutweighSoftSignals() {
        val f = BullBear.Fakten(
            umsatzWachstum = 0.25, gewinnWachstum = -0.25, gewinnMarge = 0.5, kasse = 200.0, schulden = 100.0,
            freierCashflow = -150.0, eigenkapitalRendite = 0.44, insider = -100, kongress = 3 to 7, stufen = 0 to 1,
        )
        val w = BullBear.balanceScale(BullBear.evaluate(f, emptyList(), jetzt))!!
        assertTrue("dafuer ${w.dafuer} dagegen ${w.dagegen}", w.dafuer >= w.dagegen)
        assertEquals(4.5, w.dagegen, 1e-9)
    }
}
