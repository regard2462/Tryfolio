package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

// Konvexitaet und G-Spread im Anleihenblatt (0.88): Lehrbuchformeln als Gegenprobe.
class Fassung0712AnleihenTest {

    private val tag = LocalDate.of(2026, 12, 7)
    private fun flach(y: Double) = Marktkurven.Kurve(tag.toEpochDay(), listOf(Marktkurven.Punkt(365, y), Marktkurven.Punkt(3650, y)))

    // Nullkuponanleihe mit jaehrlicher Verzinsung: Konvexitaet = n (n + 1) / (1 + y)^2
    @Test
    fun nullkuponKonvexitaet() {
        val a = Anleihen.Anleihe(Anleihen.Aussteller.DE, 10, tag, 0)
        val s = Anleihen.stand(a, tag, flach(4.0))
        assertEquals(110.0 / 1.04 / 1.04, s.konvexitaet, 0.02)
        // modifizierte Duration n / (1 + y)
        assertEquals(10.0 / 1.04, s.duration, 0.01)
    }

    // Par-Anleihe 5 Jahre, 5 % Kupon, Rendite 5 %: Summe t (t + 1) Zahlung_t / (1 + y)^t durch (P (1 + y)^2)
    @Test
    fun parAnleiheKonvexitaet() {
        val a = Anleihen.Anleihe(Anleihen.Aussteller.DE, 5, tag, 5000)
        val s = Anleihen.stand(a, tag, flach(5.0))
        var summe = 0.0
        for (t in 1..5) summe += t * (t + 1) * (if (t < 5) 5.0 else 105.0) / Math.pow(1.05, t.toDouble())
        val erwartet = summe / (100.0 * 1.05 * 1.05)
        assertEquals(100.0, s.preis.voll, 1e-6)
        assertEquals(erwartet, s.konvexitaet, 0.02)
    }

    @Test
    fun gSpreadLinearAufDerKurve() {
        val k = Marktkurven.Kurve(1, listOf(Marktkurven.Punkt(730, 3.0), Marktkurven.Punkt(3650, 4.0)))
        // 1825 Tage: 3,0 + 1,0 * 1095 / 2920 = 3,375
        assertEquals(1.125, Anleihen.gSpread(4.5, 1825, k)!!, 1e-9)
        assertEquals(0.0, Anleihen.gSpread(4.0, 3650, k)!!, 1e-9)
        // ausserhalb der Kurvenpunkte und ohne Kurve kein Wert
        assertNull(Anleihen.gSpread(4.5, 365, k))
        assertNull(Anleihen.gSpread(4.5, 4000, k))
        assertNull(Anleihen.gSpread(4.5, 1825, null))
    }

    @Test
    fun staatskurveJeWaehrung() {
        val heute = tag.toEpochDay()
        val k = Marktkurven.Vergleich(Marktkurven.Kurve(heute, listOf(Marktkurven.Punkt(730, 3.0), Marktkurven.Punkt(3650, 4.0))))
        val alt = Marktkurven.Vergleich(Marktkurven.Kurve(heute - 40, k.heute.punkte))
        val z = Marktkurven.Zinskurven(usa = k, deutschland = alt, laender = mapOf("GB" to k, "CH" to alt))
        assertEquals("US", Anleihen.staatskurve(z, "USD", heute)!!.first)
        assertEquals("GB", Anleihen.staatskurve(z, "gbp", heute)!!.first)
        // veraltete Kurven, unbekannte Waehrung und fehlende Kurven geben nichts
        assertNull(Anleihen.staatskurve(z, "EUR", heute))
        assertNull(Anleihen.staatskurve(z, "CHF", heute))
        assertNull(Anleihen.staatskurve(z, "SEK", heute))
        assertNull(Anleihen.staatskurve(z, "CAD", heute))
        assertNull(Anleihen.staatskurve(null, "USD", heute))
    }

    @Test
    fun eigeneAnleiheHatKonvexitaet() {
        val faellig = LocalDate.of(2031, 12, 7).toEpochDay()
        val a = ImportAnleihen.Anleihe("XS0000000001", "Test", 5.0, faellig, 100.0, "BBB", "EUR", 1)
        val s = ImportAnleihen.stand(a, tag.toEpochDay())
        assertNotNull(s)
        assertEquals(true, s!!.konvexitaet in 15.0..30.0)
    }
}
