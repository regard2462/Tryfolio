package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.FinderRueckblickMessung.Stichtag
import app.tryfolio.engine.FinderRueckblickMessung.Wert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Version 0.77 F1: The stock finder's review keeps the weighting of the measurement (old or current) apart.
// Old files without weights or with old ones remain loadable, but count as the earlier weighting; recomputing from
// the points per area with new weights ranks differently than with old ones.
class Fassung077RueckblickGewichteTest {

    private val alt = mapOf(Bereich.BEWERTUNG to 30.0, Bereich.QUALITAET to 20.0, Bereich.ANALYSTEN to 10.0, Bereich.TREND to 20.0)

    private fun fileOf(gewichte: String) =
        """{"stand":"2026-11-01","von":"2012-01-31","bis":"2025-09-30","stichtage":165,"werte":430$gewichte,
            "horizonte":[{"monate":12,"stichtage":165,"top10":0.1,"top20":0.12,"msci":0.1,"spx":0.11,"universum":0.1,
            "mehr":0.02,"mehrSe":0.01,"treffer":0.6,"ic":0.01,"icSe":0.01,"spanne":0.0,"spanneSe":0.0}]}"""

    @Test fun oldFileWithOldWeightsLoadsAndCountsAsEarlier() {
        val d = FinderRueckblickMessung.readFrom(fileOf(""","gewichte":{"BEWERTUNG":30.0,"QUALITAET":20.0,"ANALYSTEN":10.0,"TREND":20.0}"""))
        assertNotNull(d)
        assertEquals(165, d!!.stichtage)
        assertNotNull(d.bestHorizon(12))
        assertFalse(d.matchesWeights(FinderRueckblick.currentWeights()))
        assertTrue(d.matchesWeights(mapOf("BEWERTUNG" to 30.0, "QUALITAET" to 20.0, "ANALYSTEN" to 10.0, "TREND" to 20.0)))
    }

    @Test fun fileWithoutWeightsLoadsAndCountsAsEarlier() {
        val d = FinderRueckblickMessung.readFrom(fileOf(""))
        assertNotNull(d)
        assertTrue(d!!.gewichte.isEmpty())
        assertFalse(d.matchesWeights(FinderRueckblick.currentWeights()))
    }

    @Test fun fileWithCurrentWeightsCountsAsCurrent() {
        val aktuell = FinderRueckblick.currentWeights()
        assertEquals(mapOf("BEWERTUNG" to 25.0, "QUALITAET" to 15.0, "ANALYSTEN" to 10.0, "TREND" to 15.0), aktuell)
        val d = FinderRueckblickMessung.readFrom(fileOf(""","gewichte":{"BEWERTUNG":25.0,"QUALITAET":15.0,"ANALYSTEN":10.0,"TREND":15.0}"""))!!
        assertTrue(d.matchesWeights(aktuell))
        // only the ratio counts
        assertTrue(FinderRueckblickMessung.areWeightsEqual(mapOf("BEWERTUNG" to 50.0, "QUALITAET" to 30.0, "ANALYSTEN" to 20.0, "TREND" to 30.0), aktuell))
        assertFalse(FinderRueckblickMessung.areWeightsEqual(mapOf("BEWERTUNG" to 25.0, "QUALITAET" to 15.0, "ANALYSTEN" to 15.0, "TREND" to 10.0), aktuell))
    }

    @Test fun bundledFileLoadsAndDoesNotYetMatchCurrentWeighting() {
        val f = File("src/main/assets/indikatoren/finder_rueckblick.json")
        if (!f.isFile) return
        val d = FinderRueckblickMessung.readFrom(f.readText())
        assertNotNull(d)
        assertTrue(d!!.stichtage > 0)
        // Until the measurement is rebuilt, it stems from the weighting before 0.77
        if (d.gewichte["BEWERTUNG"] == 30.0) assertFalse(d.matchesWeights(FinderRueckblick.currentWeights()))
    }

    // A: strong in quality and trend, weak with analysts; B the other way round. The old weighting puts A first, the
    // new one (analysts with a larger share of the total) B.
    private val stichtag = Stichtag(
        tag = 20_000L,
        werte = listOf(
            Wert("A", mapOf(Bereich.BEWERTUNG to 50.0, Bereich.QUALITAET to 70.0, Bereich.ANALYSTEN to 10.0, Bereich.TREND to 70.0), mapOf(3 to 0.10)),
            Wert("B", mapOf(Bereich.BEWERTUNG to 50.0, Bereich.QUALITAET to 50.0, Bereich.ANALYSTEN to 80.0, Bereich.TREND to 50.0), mapOf(3 to 0.02)),
        ),
        msci = mapOf(3 to 0.03), spx = mapOf(3 to 0.04), soll = 2,
    )

    @Test fun recomputationWithNewWeightsMatchesFixedExample() {
        val neu = FinderRueckblick.testWeights()
        assertEquals(55.0, Aktienfinder.overallOf(stichtag.werte[0].bereiche, alt), 1e-9)
        assertEquals(53.75, Aktienfinder.overallOf(stichtag.werte[1].bereiche, alt), 1e-9)
        assertEquals(3450.0 / 65.0, Aktienfinder.overallOf(stichtag.werte[0].bereiche, neu), 1e-9)
        assertEquals(3550.0 / 65.0, Aktienfinder.overallOf(stichtag.werte[1].bereiche, neu), 1e-9)
        assertEquals(listOf("A", "B"), FinderRueckblickMessung.sortiert(stichtag, alt).map { it.symbol })
        assertEquals(listOf("B", "A"), FinderRueckblickMessung.sortiert(stichtag, neu).map { it.symbol })
        // Best stock: old weighting yields 10 %, new one 2 %; a separate number per weighting
        assertEquals(0.10, FinderRueckblickMessung.topPicksReturn(stichtag, alt, 1, 3)!!, 1e-12)
        assertEquals(0.02, FinderRueckblickMessung.topPicksReturn(stichtag, neu, 1, 3)!!, 1e-12)
    }

    @Test fun summaryCarriesWeightsOfCalculation() {
        val st = (0 until 3).map { stichtag.copy(tag = 20_000L + it * 31) }
        val d = FinderRueckblickMessung.summarize(st, FinderRueckblick.testWeights(), "2026-11-11", false)
        assertEquals(FinderRueckblick.currentWeights(), d.gewichte)
        assertTrue(d.matchesWeights(FinderRueckblick.currentWeights()))
    }
}
