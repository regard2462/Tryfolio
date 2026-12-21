package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Scale [0.77]: expected earnings increase from P/E and expected P/E (metric GEWINNE_STEIGEN, also with a high P/E
// today) and severe warning signs from the 8-K filings.
class Fassung077BullBearTest {

    private val jetzt = 1_800_000_000_000L

    private fun pointOf(f: BullBear.Fakten, k: BullBear.Kennzahl) = BullBear.evaluate(f, emptyList(), jetzt).firstOrNull { it.kennzahl == k }

    @Test fun highPeWithLowForwardPeCountsFor() {
        val p = pointOf(BullBear.Fakten(kgv = 40.0, kgvErwartet = 25.0), BullBear.Kennzahl.GEWINNE_STEIGEN)!!
        assertEquals(BullBear.Seite.BULL, p.seite)
        assertEquals(1.0, p.gewicht, 0.0)
        assertEquals(60.0, p.werte[2], 1e-9)
    }

    @Test fun thresholdIsAt25PercentEarnings() {
        // P/E 40 to 32: earnings +25 %; just below that the point is missing
        assertTrue(pointOf(BullBear.Fakten(kgv = 40.0, kgvErwartet = 32.0), BullBear.Kennzahl.GEWINNE_STEIGEN) != null)
        assertEquals(null, pointOf(BullBear.Fakten(kgv = 40.0, kgvErwartet = 33.0), BullBear.Kennzahl.GEWINNE_STEIGEN))
        assertEquals(null, pointOf(BullBear.Fakten(kgv = 0.0, kgvErwartet = 10.0), BullBear.Kennzahl.GEWINNE_STEIGEN))
        assertEquals(null, pointOf(BullBear.Fakten(kgv = 40.0, kgvErwartet = 0.0), BullBear.Kennzahl.GEWINNE_STEIGEN))
    }

    @Test fun textNamesPercentOrTripled() {
        val de = De.bbMetric("GEWINNE_STEIGEN", listOf("40,0", "25,0", "+60 %"))
        assertEquals("Analysten erwarten +60 % Gewinn in zwölf Monaten (KGV 40,0 → erwartet 25,0)", de)
        assertTrue(De.bbMetric("GEWINNE_STEIGEN", listOf("80,0", "8,0", "")).contains("mehr als verdreifachten Gewinn"))
        assertEquals("Analysts expect +60% earnings in twelve months (P/E 40.0 → forward 25.0)", En.bbMetric("GEWINNE_STEIGEN", listOf("40.0", "25.0", "+60%")))
        assertTrue(En.bbMetric("GEWINNE_STEIGEN", listOf("80.0", "8.0", "")).contains("more than triple"))
        // One sentence per statement: the line for lowly valued carries a different figure and stays on its own
        assertFalse(De.bbMetric("BEWERTUNG_NIEDRIG", listOf("9,0")).contains("Gewinn"))
    }

    @Test fun severeWarningSignsAreOnePointAgainst() {
        val p = pointOf(BullBear.Fakten(warnzeichen = 2), BullBear.Kennzahl.WARNZEICHEN)!!
        assertEquals(BullBear.Seite.BEAR, p.seite)
        assertEquals(2.0, p.gewicht, 0.0)
        assertEquals(null, pointOf(BullBear.Fakten(warnzeichen = 0), BullBear.Kennzahl.WARNZEICHEN))
        assertEquals(null, pointOf(BullBear.Fakten(), BullBear.Kennzahl.WARNZEICHEN))
        val mit = BullBear.balanceScale(BullBear.evaluate(BullBear.Fakten(umsatzWachstum = 0.2, warnzeichen = 1), emptyList(), jetzt))!!
        val ohne = BullBear.balanceScale(BullBear.evaluate(BullBear.Fakten(umsatzWachstum = 0.2), emptyList(), jetzt))!!
        assertTrue(mit.wert < ohne.wert)
        assertTrue(De.bbMetric("WARNZEICHEN", listOf("1")).startsWith("Ein schweres"))
    }
}
