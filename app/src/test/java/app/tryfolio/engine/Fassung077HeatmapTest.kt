package app.tryfolio.engine

import app.tryfolio.engine.HeatmapBeschriftung.Masse
import app.tryfolio.engine.HeatmapBeschriftung.Stufe
import app.tryfolio.engine.HeatmapBeschriftung.Text
import org.junit.Assert.assertEquals
import org.junit.Test

// Equally large tiles are labeled the same, independent of the length of the ticker.
class Fassung077HeatmapTest {
    private val innen = 8f
    private val bezug = Masse(
        kuerzelGross = Text(1f, 17f), kuerzelKlein = Text(1f, 13f), prozent = listOf(Text(40f, 14f), Text(32f, 14f)),
        bezugGross = 40f, bezugKlein = 30f, bezugProzent = 40f,
    )

    private fun dimensionsOf(gross: Float, klein: Float, prozent: List<Float> = listOf(40f, 32f)) =
        bezug.copy(kuerzelGross = Text(gross, 17f), kuerzelKlein = Text(klein, 13f), prozent = prozent.map { Text(it, 14f) })

    @Test fun shortAndLongTickerSameTile() {
        for (breite in listOf(20f, 30f, 38f, 45f, 48f, 52f, 60f, 80f)) {
            val kurz = HeatmapBeschriftung.pickFrom(breite, 50f, innen, dimensionsOf(10f, 8f), false)
            val lang = HeatmapBeschriftung.pickFrom(breite, 50f, innen, dimensionsOf(40f, 30f), false)
            assertEquals("Breite $breite", lang, kurz)
        }
    }

    @Test fun shortTickerNeedsSpaceOfTypical() {
        // 44 wide: inside 36, "V" (10) fits, AMZN (40) and the percentage do not
        assertEquals(Stufe.KUERZEL, HeatmapBeschriftung.pickFrom(44f, 50f, innen, dimensionsOf(10f, 8f), false).stufe)
        // 36 wide: inside 28, even the small reference ticker (30) does not fit
        assertEquals(Stufe.NICHTS, HeatmapBeschriftung.pickFrom(36f, 50f, innen, dimensionsOf(10f, 8f), false).stufe)
    }

    @Test fun asBeforeWithoutReference() {
        val m = Masse(Text(10f, 17f), Text(8f, 13f), listOf(Text(40f, 14f)))
        assertEquals(Stufe.KUERZEL_PROZENT, HeatmapBeschriftung.pickFrom(50f, 50f, innen, m, false).stufe)
        assertEquals(Stufe.NICHTS, HeatmapBeschriftung.pickFrom(15f, 50f, innen, m, false).stufe)
    }

    @Test fun percentAppearsOnlyWhenTypicalFits() {
        // Percentage "+3,1 %" is narrow (20), the usual one (40) does not fit: ticker only
        val schmal = dimensionsOf(40f, 30f, listOf(20f))
        val w = HeatmapBeschriftung.pickFrom(45f, 50f, innen, schmal, false)
        assertEquals(Stufe.KUERZEL, w.stufe)
        // same tile with the usual number: likewise
        assertEquals(Stufe.KUERZEL, HeatmapBeschriftung.pickFrom(45f, 50f, innen, dimensionsOf(40f, 30f, listOf(40f, 32f)), false).stufe)
    }

    @Test fun widerNumberFallsBackToOneDecimal() {
        // "-12,34 %" (55) does not fit, "-12,3 %" (45) and the reference measure (40) do
        val m = dimensionsOf(40f, 30f, listOf(55f, 45f))
        val w = HeatmapBeschriftung.pickFrom(60f, 50f, innen, m, false)
        assertEquals(Stufe.KUERZEL_PROZENT, w.stufe)
        assertEquals(1, w.prozent)
    }
}
