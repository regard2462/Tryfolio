package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

// Fallback for the German curve: if the Bundesbank's daily curve is missing, the monthly value of the ten-year German government bond
// from the ECB dataset applies as a flat curve. Invented values, no network.
class Fassung0112BundErsatzTest {
    private val heute = LocalDate.of(2026, 12, 1).toEpochDay()
    private val monat = Marktkurven.monatsKurve(LaenderMarkt.Rendite(YearMonth.of(2026, 11), 2.65))!!
    private val alt = Marktkurven.monatsKurve(LaenderMarkt.Rendite(YearMonth.of(2026, 6), 2.4))!!
    private val tages = Marktkurven.Vergleich(Marktkurven.Kurve(heute, listOf(Marktkurven.Punkt(730, 2.0), Marktkurven.Punkt(3650, 2.8))))

    @Test fun monatswertAlsFlacheKurveWennDieBundesbankFehlt() {
        val z = Marktkurven.Zinskurven(laender = mapOf("DE" to monat))
        val k = Anleihen.kurve(z, Anleihen.Aussteller.DE, heute)
        assertNotNull(k)
        assertEquals(2.65, k!!.wert(Marktkurven.ZEHN_JAHRE)!!, 1e-9)
        assertEquals(1, k.punkte.size)
    }

    @Test fun dieBundesbankKurveHatVorrang() {
        val z = Marktkurven.Zinskurven(deutschland = tages, laender = mapOf("DE" to monat))
        assertEquals(tages.heute, Anleihen.kurve(z, Anleihen.Aussteller.DE, heute))
    }

    @Test fun einAlterMonatswertGiltAlsFehlend() {
        val z = Marktkurven.Zinskurven(laender = mapOf("DE" to alt))
        assertNull(Anleihen.kurve(z, Anleihen.Aussteller.DE, heute))
        assertNull(Anleihen.kurve(Marktkurven.Zinskurven(), Anleihen.Aussteller.DE, heute))
    }

    @Test fun dieEuroKurveWirdNieAlsDeutschlandGezeigt() {
        val z = Marktkurven.Zinskurven(euro = tages)
        assertNull(Anleihen.kurve(z, Anleihen.Aussteller.DE, heute))
        assertEquals(tages.heute, Anleihen.kurve(z, Anleihen.Aussteller.EU, heute))
    }
}
