package app.tryfolio.engine

import app.tryfolio.engine.HeatmapBeschriftung.Masse
import app.tryfolio.engine.HeatmapBeschriftung.Stufe
import app.tryfolio.engine.HeatmapBeschriftung.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung068HeatmapTest {
    private val masse = Masse(
        kuerzelGross = Text(30f, 17f), kuerzelKlein = Text(24f, 13f),
        prozent = listOf(Text(40f, 14f), Text(32f, 14f)), name = Text(80f, 34f), nameWort = 60f,
    )
    private val innen = 8f

    @Test fun tickerWithoutExchangeSuffix() {
        assertEquals("SAP", HeatmapBeschriftung.tickerOf("SAP.DE"))
        assertEquals("BRK", HeatmapBeschriftung.tickerOf("BRK-B"))
        assertEquals("AAPL", HeatmapBeschriftung.tickerOf("AAPL"))
        assertEquals("0700", HeatmapBeschriftung.tickerOf("0700.HK"))
    }

    @Test fun neverNameWithoutZoom() {
        val w = HeatmapBeschriftung.pickFrom(100f, 60f, innen, masse, false)
        assertEquals(Stufe.KUERZEL_PROZENT, w.stufe)
        assertEquals(0, w.prozent)
    }

    @Test fun nameWithZoom() {
        val w = HeatmapBeschriftung.pickFrom(100f, 60f, innen, masse, true)
        assertEquals(Stufe.NAME_PROZENT, w.stufe)
        assertEquals(0, w.prozent)
    }

    @Test fun nameTooTall() {
        val w = HeatmapBeschriftung.pickFrom(100f, 40f, innen, masse, true)
        assertEquals(Stufe.KUERZEL_PROZENT, w.stufe)
        assertEquals(0, w.prozent)
    }

    @Test fun percentWithOneDecimal() {
        val w = HeatmapBeschriftung.pickFrom(44f, 40f, innen, masse, false)
        assertEquals(Stufe.KUERZEL_PROZENT, w.stufe)
        assertEquals(1, w.prozent)
    }

    @Test fun onlySmallTicker() {
        val w = HeatmapBeschriftung.pickFrom(36f, 40f, innen, masse, false)
        assertEquals(Stufe.KUERZEL, w.stufe)
    }

    @Test fun tooSmallForEverything() {
        val w = HeatmapBeschriftung.pickFrom(30f, 18f, innen, masse, false)
        assertEquals(Stufe.NICHTS, w.stufe)
    }

    @Test fun tickerStaysWithoutName() {
        val w = HeatmapBeschriftung.pickFrom(100f, 60f, innen, masse.copy(name = null), true)
        assertEquals(Stufe.KUERZEL_PROZENT, w.stufe)
    }

    @Test fun tooWideWordIsNotSplit() {
        val w = HeatmapBeschriftung.pickFrom(100f, 60f, innen, masse.copy(nameWort = 95f), true)
        assertEquals(Stufe.KUERZEL_PROZENT, w.stufe)
    }

    @Test fun withoutPercentOnlySmallTicker() {
        val w = HeatmapBeschriftung.pickFrom(100f, 60f, innen, masse.copy(prozent = emptyList()), true)
        assertEquals(Stufe.KUERZEL, w.stufe)
    }

    @Test fun shareIntensity() {
        assertEquals(0f, HeatmapBeschriftung.shareOf(null, 3.0), 1e-4f)
        assertEquals(0f, HeatmapBeschriftung.shareOf(0.01, 3.0), 1e-4f)
        assertEquals(1f, HeatmapBeschriftung.shareOf(3.0, 3.0), 1e-4f)
        assertEquals(-0.65f, HeatmapBeschriftung.shareOf(-1.5, 3.0), 1e-4f)
        assertEquals(1f, HeatmapBeschriftung.shareOf(30.0, 3.0), 1e-4f)
    }

    @Test fun blendEdges() {
        val von = 0xFF336699.toInt()
        val nach = 0xFFCC9933.toInt()
        assertEquals(von, HeatmapBeschriftung.blendColors(von, nach, 0f))
        assertEquals(nach, HeatmapBeschriftung.blendColors(von, nach, 1f))
    }

    @Test fun blendMiddleIsGrey() {
        val c = HeatmapBeschriftung.blendColors(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f)
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        assertEquals(r.toDouble(), g.toDouble(), 1.0)
        assertEquals(g.toDouble(), b.toDouble(), 1.0)
        assertTrue(r > 0x50)
        assertTrue(r < 0xB0)
        assertEquals(0xFF, (c ushr 24) and 255)
    }

    @Test fun colorByChange() {
        val hoch = 0xFF22AA55.toInt()
        val runter = 0xFFCC3344.toInt()
        val neutral = 0xFF2E2F30.toInt()
        assertEquals(neutral, HeatmapBeschriftung.colorFor(null, 3.0, hoch, runter, neutral))
        assertEquals(hoch, HeatmapBeschriftung.colorFor(5.0, 3.0, hoch, runter, neutral))
        assertEquals(runter, HeatmapBeschriftung.colorFor(-5.0, 3.0, hoch, runter, neutral))
    }

    @Test fun heatmapWidgetTarget() {
        for (q in listOf("MARKT", "DEPOT", "WATCHLIST", "SP500", "NIKKEI225")) {
            val ziel = app.tryfolio.data.WidgetZiel.heatmapFor(q, 5)
            assertEquals(ziel, app.tryfolio.data.WidgetZiel.verify(ziel))
        }
        assertEquals(null, app.tryfolio.data.WidgetZiel.verify("heatmap/DAX/9"))
        assertEquals(null, app.tryfolio.data.WidgetZiel.verify("heatmap/../0"))
    }

    @Test fun fontColor() {
        assertTrue(HeatmapBeschriftung.usesDarkText(0xFFFFFFFF.toInt()))
        assertFalse(HeatmapBeschriftung.usesDarkText(0xFF000000.toInt()))
        assertFalse(HeatmapBeschriftung.usesDarkText(0xFF2E2F30.toInt()))
        assertTrue(HeatmapBeschriftung.usesDarkText(0xFFB5B7BA.toInt()))
    }
}
