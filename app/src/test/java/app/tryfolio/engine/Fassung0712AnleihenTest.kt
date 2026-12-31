package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// Convexity and G-spread in the bond sheet (0.88): textbook formulas as cross-check.
class Fassung0712AnleihenTest {

    private val tag = LocalDate.of(2026, 12, 7)
    private fun flatLeaf(y: Double) = Marktkurven.Kurve(tag.toEpochDay(), listOf(Marktkurven.Punkt(365, y), Marktkurven.Punkt(3650, y)))

    // Zero-coupon bond with annual compounding: convexity = n (n + 1) / (1 + y)^2
    @Test
    fun zeroCouponConvexity() {
        val a = Anleihen.Anleihe(Anleihen.Aussteller.DE, 10, tag, 0)
        val s = Anleihen.stateOf(a, tag, flatLeaf(4.0))
        assertEquals(110.0 / 1.04 / 1.04, s.konvexitaet, 0.02)
        // modified duration n / (1 + y)
        assertEquals(10.0 / 1.04, s.duration, 0.01)
    }

    // Par bond 5 years, 5 % coupon, yield 5 %: sum t (t + 1) payment_t / (1 + y)^t divided by (P (1 + y)^2)
    @Test
    fun parBondConvexity() {
        val a = Anleihen.Anleihe(Anleihen.Aussteller.DE, 5, tag, 5000)
        val s = Anleihen.stateOf(a, tag, flatLeaf(5.0))
        var summe = 0.0
        for (t in 1..5) summe += t * (t + 1) * (if (t < 5) 5.0 else 105.0) / Math.pow(1.05, t.toDouble())
        val erwartet = summe / (100.0 * 1.05 * 1.05)
        assertEquals(100.0, s.preis.voll, 1e-6)
        assertEquals(erwartet, s.konvexitaet, 0.02)
    }

    @Test
    fun gSpreadLinearOnCurve() {
        val k = Marktkurven.Kurve(1, listOf(Marktkurven.Punkt(730, 3.0), Marktkurven.Punkt(3650, 4.0)))
        // 1825 days: 3.0 + 1.0 * 1095 / 2920 = 3.375
        assertEquals(1.125, Anleihen.gSpread(4.5, 1825, k)!!, 1e-9)
        assertEquals(0.0, Anleihen.gSpread(4.0, 3650, k)!!, 1e-9)
        // no value outside the curve points and without a curve
        assertNull(Anleihen.gSpread(4.5, 365, k))
        assertNull(Anleihen.gSpread(4.5, 4000, k))
        assertNull(Anleihen.gSpread(4.5, 1825, null))
    }

    @Test
    fun governmentCurvePerCurrency() {
        val heute = tag.toEpochDay()
        val k = Marktkurven.Vergleich(Marktkurven.Kurve(heute, listOf(Marktkurven.Punkt(730, 3.0), Marktkurven.Punkt(3650, 4.0))))
        val alt = Marktkurven.Vergleich(Marktkurven.Kurve(heute - 40, k.heute.punkte))
        val z = Marktkurven.Zinskurven(usa = k, deutschland = alt, laender = mapOf("GB" to k, "CH" to alt))
        assertEquals("US", Anleihen.governmentCurve(z, "USD", heute)!!.first)
        assertEquals("GB", Anleihen.governmentCurve(z, "gbp", heute)!!.first)
        // outdated curves, unknown currency and missing curves give nothing
        assertNull(Anleihen.governmentCurve(z, "EUR", heute))
        assertNull(Anleihen.governmentCurve(z, "CHF", heute))
        assertNull(Anleihen.governmentCurve(z, "SEK", heute))
        assertNull(Anleihen.governmentCurve(z, "CAD", heute))
        assertNull(Anleihen.governmentCurve(null, "USD", heute))
    }

    @Test
    fun ownBondHasConvexity() {
        val faellig = LocalDate.of(2031, 12, 7).toEpochDay()
        val a = ImportAnleihen.Anleihe("XS0000000001", "Test", 5.0, faellig, 100.0, "BBB", "EUR", 1)
        val s = ImportAnleihen.stateOf(a, tag.toEpochDay())
        assertNotNull(s)
        assertEquals(true, s!!.konvexitaet in 15.0..30.0)
    }
}
