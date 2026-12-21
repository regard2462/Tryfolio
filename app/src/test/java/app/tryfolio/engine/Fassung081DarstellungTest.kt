package app.tryfolio.engine

import app.tryfolio.i18n.FinderZufallTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

// Version 0.81, display package: share of random portfolios after costs (interpolation between the steps), swiping between
// periods in the statistics (intermediate values of the circles, limiting, target on release) and classification per valuation model.
class Fassung081DarstellungTest {

    // ---- random portfolios: share after costs ----

    private val stufen = listOf(0.0, 0.1, 0.2, 0.3, 0.4) // 0, 25, 50, 75, 100 percent

    @Test fun shareBelowAtTheSteps() {
        assertEquals(0.0, Zufallsdepots.shareUnder(stufen, 0.0), 1e-12)
        assertEquals(0.25, Zufallsdepots.shareUnder(stufen, 0.1), 1e-12)
        assertEquals(0.5, Zufallsdepots.shareUnder(stufen, 0.2), 1e-12)
        assertEquals(0.75, Zufallsdepots.shareUnder(stufen, 0.3), 1e-12)
        assertEquals(1.0, Zufallsdepots.shareUnder(stufen, 0.4), 1e-12)
    }

    @Test fun shareBelowLinearBetweenSteps() {
        assertEquals(0.125, Zufallsdepots.shareUnder(stufen, 0.05), 1e-12)
        assertEquals(0.625, Zufallsdepots.shareUnder(stufen, 0.25), 1e-12)
        // uneven spacing: step 2 is twice as wide
        val ungleich = listOf(0.0, 0.1, 0.3, 0.4, 0.5)
        assertEquals(0.375, Zufallsdepots.shareUnder(ungleich, 0.2), 1e-12)
    }

    @Test fun shareBelowOutsideAndEdgeCases() {
        assertEquals(0.0, Zufallsdepots.shareUnder(stufen, -1.0), 0.0)
        assertEquals(1.0, Zufallsdepots.shareUnder(stufen, 9.0), 0.0)
        assertEquals(0.0, Zufallsdepots.shareUnder(listOf(0.1), 0.5), 0.0)
        // equal step values (flat spot): no division by zero, the share is at the upper end of the flat spot
        val flach = listOf(0.0, 0.1, 0.1, 0.1, 0.4)
        val a = Zufallsdepots.shareUnder(flach, 0.1)
        assertTrue(a in 0.0..1.0)
        assertTrue(Zufallsdepots.shareUnder(flach, 0.2) in 0.75..1.0)
        // monotonically increasing in value
        var vorher = 0.0
        for (i in 0..100) {
            val x = Zufallsdepots.shareUnder(stufen, i * 0.005)
            assertTrue(x >= vorher - 1e-12)
            vorher = x
        }
    }

    private fun distributionOf(besserAlsNetto: Double? = null, auswahlNetto: Double? = null) = Zufallsdepots.Verteilung(
        1000, 20, 78, 166, 0.13, 0.9, List(21) { 0.05 + it * 0.005 }, auswahlNetto, besserAlsNetto,
    )

    @Test fun netShareTakesFieldOrInsertion() {
        // field in the file: applies unchanged
        assertEquals(0.77, distributionOf(besserAlsNetto = 0.77, auswahlNetto = 0.12).netPercentile()!!, 0.0)
        // field missing: interpolation from the steps (return 0.10 is at step 10 of 20)
        assertEquals(0.5, distributionOf().netPercentile(0.10)!!, 1e-12)
        assertEquals(0.5, distributionOf(auswahlNetto = 0.10).netPercentile()!!, 1e-12)
        // neither field nor value
        assertNull(distributionOf().netPercentile())
    }

    @Test fun distributionWithCostsComputesNetShareFromSingleValues() {
        val monate = List(24) { List(50) { 0.001 * it } }
        val brutto = List(24) { 0.0245 }
        val netto = List(24) { 0.0245 - 0.01 }
        val v = Zufallsdepots.distributionOf(monate, brutto, 20, nettoMonate = netto)!!
        assertEquals(1.0245.pow(12) - 1, v.auswahl, 1e-12)
        assertEquals(1.0145.pow(12) - 1, v.auswahlNetto!!, 1e-12)
        // after costs fewer random portfolios lie below
        assertTrue(v.besserAlsNetto!! < v.besserAls)
        // without costs the fields stay empty
        val ohne = Zufallsdepots.distributionOf(monate, brutto, 20)!!
        assertNull(ohne.auswahlNetto)
        assertNull(ohne.besserAlsNetto)
        // unequal length of the net months is ignored
        assertNull(Zufallsdepots.distributionOf(monate, brutto, 20, nettoMonate = netto.take(5))!!.auswahlNetto)
    }

    @Test fun insertionIsCloseToExactShare() {
        // exact share from the individual values against the interpolation from only 21 steps: a few points of deviation
        val monate = List(36) { List(80) { i -> 0.0005 * i } }
        val netto = List(36) { 0.0215 }
        val v = Zufallsdepots.distributionOf(monate, List(36) { 0.0225 }, 20, nettoMonate = netto)!!
        val genaehert = Zufallsdepots.shareUnder(v.quantile, v.auswahlNetto!!)
        assertEquals(v.besserAlsNetto!!, genaehert, 0.06)
    }

    @Test fun bundledFileParsesAndNetShareIsBelowGross() {
        val datei = listOf(File("src/main/assets/indikatoren/finder_rueckblick.json"), File("app/src/main/assets/indikatoren/finder_rueckblick.json")).firstOrNull { it.exists() } ?: return
        val d = FinderRueckblickMessung.readFrom(datei.readText())
        assertNotNull(d)
        val z = d!!.zufall
        assertNotNull(z)
        // the file is from before 0.81: the new fields are missing and are null
        assertNull(z!!.besserAlsNetto)
        val netto = d.strategie!!.top20Netto
        val anteil = z.netPercentile(netto)!!
        assertTrue(anteil in 0.0..1.0)
        assertTrue(anteil <= z.besserAls + 1e-9)
        assertTrue(d.von.take(4).toInt() < d.bis.take(4).toInt())
    }

    @Test fun oldFileWithoutNewFieldsStaysReadable() {
        val json = """{"stand":"2026-11-12","stichtage":166,"zufall":{"anzahl":1000,"groesse":20,"startwert":78,"monate":166,"auswahl":0.13,"besserAls":0.92,"quantile":[0.05,0.1,0.2]}}"""
        val d = FinderRueckblickMessung.readFrom(json)
        assertNotNull(d)
        assertNull(d!!.zufall!!.auswahlNetto)
        assertNull(d.zufall!!.besserAlsNetto)
    }

    @Test fun randomTextsAreBilingualWithoutDashAndEllipsis() {
        assertEquals(FinderZufallTexte.keyOf(true), FinderZufallTexte.keyOf(false))
        for (de in listOf(true, false)) {
            val kern = FinderZufallTexte.text(de, "kern", listOf("85 %", "1.000", "20"))
            assertTrue(kern.contains("85 %") && kern.contains("1.000") && kern.contains("20"))
            assertFalse(kern.contains("{"))
            assertTrue(FinderZufallTexte.text(de, "kopf", listOf("2012", "2025")).contains("2012"))
            // no more rating "better than x percent of all portfolios"
            assertFalse(FinderZufallTexte.text(de, "kern").lowercase().contains("besser als"))
        }
        assertTrue(FinderZufallTexte.text(true, "kern").contains("Statistisch nicht gesichert"))
    }

    // ---- statistics: swiping between periods ----

    private fun nodeOf(vararg p: Pair<String, Double>) = p.map { Statistics.Node(it.first, it.second) }

    @Test fun offsetAtEndsAndInMiddle() {
        val a = Statistics.Bubble(Statistics.Node("A", 100.0), 0.0, 0.0, 1.0)
        val b = Statistics.Bubble(Statistics.Node("A", 50.0), 2.0, 4.0, 0.5)
        assertEquals(1.0, Statistics.shiftedSeries(a, b, 0.0)!!.r, 1e-12)
        assertEquals(0.5, Statistics.shiftedSeries(a, b, 1.0)!!.r, 1e-12)
        val m = Statistics.shiftedSeries(a, b, 0.5)!!
        assertEquals(0.75, m.r, 1e-12)
        assertEquals(1.0, m.x, 1e-12)
        assertEquals(2.0, m.y, 1e-12)
        // proportional to the distance: a quarter of the way
        assertEquals(0.875, Statistics.shiftedSeries(a, b, 0.25)!!.r, 1e-12)
    }

    @Test fun categoriesInOnlyOneMonthGrowFromOrShrinkToZero() {
        val da = Statistics.Bubble(Statistics.Node("NEU", 10.0), 1.0, 1.0, 0.8)
        // only in the neighbor: grows from zero at its place
        assertEquals(0.0, Statistics.shiftedSeries(null, da, 0.0)!!.r, 1e-12)
        assertEquals(0.4, Statistics.shiftedSeries(null, da, 0.5)!!.r, 1e-12)
        assertEquals(0.8, Statistics.shiftedSeries(null, da, 1.0)!!.r, 1e-12)
        assertEquals(1.0, Statistics.shiftedSeries(null, da, 0.5)!!.x, 1e-12)
        // only in the shown month: shrinks to zero
        assertEquals(0.8, Statistics.shiftedSeries(da, null, 0.0)!!.r, 1e-12)
        assertEquals(0.4, Statistics.shiftedSeries(da, null, 0.5)!!.r, 1e-12)
        assertEquals(0.0, Statistics.shiftedSeries(da, null, 1.0)!!.r, 1e-12)
        // in neither: nothing
        assertNull(Statistics.shiftedSeries(null, null, 0.5))
        // progress outside 0 to 1 (spring) never allows a negative radius
        assertEquals(0.0, Statistics.shiftedSeries(da, null, 1.3)!!.r, 0.0)
        assertEquals(0.8, Statistics.shiftedSeries(null, da, 1.3)!!.r, 1e-12)
    }

    @Test fun fullOffsetMatchesNeighborPacking() {
        val jetzt = Statistics.pack(nodeOf("A" to 100.0, "B" to 50.0, "C" to 20.0))
        val nachbar = Statistics.pack(nodeOf("A" to 80.0, "C" to 60.0, "D" to 10.0), reihenfolge = jetzt.map { it.node.id })
        val ids = (jetzt.map { it.node.id } + nachbar.map { it.node.id }).toSet()
        for (id in ids) {
            val bas = jetzt.firstOrNull { it.node.id == id }
            val zie = nachbar.firstOrNull { it.node.id == id }
            val ende = Statistics.shiftedSeries(bas, zie, 1.0)!!
            assertEquals(zie?.r ?: 0.0, ende.r, 1e-12)
            val anfang = Statistics.shiftedSeries(bas, zie, 0.0)!!
            assertEquals(bas?.r ?: 0.0, anfang.r, 1e-12)
        }
    }

    @Test fun clampingWithoutNeighborsAndAtStops() {
        assertEquals(0.4, Statistics.limited(0.4, true, true), 0.0)
        assertEquals(-0.4, Statistics.limited(-0.4, true, true), 0.0)
        // no next period: forward the offset stays at zero
        assertEquals(0.0, Statistics.limited(0.4, true, false), 0.0)
        assertEquals(-0.4, Statistics.limited(-0.4, true, false), 0.0)
        // no previous one: backward zero
        assertEquals(0.0, Statistics.limited(-0.4, false, true), 0.0)
        // never beyond a whole width
        assertEquals(1.0, Statistics.limited(1.7, true, true), 0.0)
        assertEquals(-1.0, Statistics.limited(-1.7, true, true), 0.0)
        assertEquals(0.0, Statistics.limited(0.0, true, true), 0.0)
    }

    @Test fun targetOnRelease() {
        // short way without momentum: back
        assertEquals(0, Statistics.swipeDestination(0.1, 0.0, true, true))
        assertEquals(0, Statistics.swipeDestination(-0.2, 0.0, true, true))
        // a third of the way: switch
        assertEquals(1, Statistics.swipeDestination(0.31, 0.0, true, true))
        assertEquals(-1, Statistics.swipeDestination(-0.31, 0.0, true, true))
        // short way but fast swipe in the direction: switch
        assertEquals(1, Statistics.swipeDestination(0.1, 3.0, true, true))
        assertEquals(-1, Statistics.swipeDestination(-0.1, -3.0, true, true))
        // long way but the finger flings back: back
        assertEquals(0, Statistics.swipeDestination(0.4, -3.0, true, true))
        // without neighbors never a switch
        assertEquals(0, Statistics.swipeDestination(0.9, 0.0, true, false))
        assertEquals(0, Statistics.swipeDestination(-0.9, 0.0, false, true))
        // result matches Statistics.wechsel at the edges
        assertEquals(0, Statistics.changeOver(0, Statistics.swipeDestination(-0.9, 0.0, false, true), 5))
    }

    // ---- valuation models: classification per model ----

    @Test fun marginAndClassificationPerModel() {
        // value 200, price 100: price is 50 percent below the value
        assertEquals(50.0, Bewertungsmodelle.safetyMarginPerModel(200.0, 100.0)!!, 1e-12)
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 200.0, 100.0))
        // value 100, price 100: margin 0, fair
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 100.0, 100.0))
        // value 80, price 100: margin -25 is on the limit, fair; just below overvalued (symmetric to +25)
        assertEquals(-25.0, Bewertungsmodelle.safetyMarginPerModel(80.0, 100.0)!!, 1e-12)
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.EPV, 80.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.EPV, 79.0, 100.0))
        // close to the thresholds: from 25 percent undervalued, down to minus 25 fair
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 134.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 132.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 91.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 88.0, 100.0))
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 75.0, 100.0))
        // without price and with value up to zero
        assertNull(Bewertungsmodelle.safetyMarginPerModel(100.0, null))
        assertNull(Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 100.0, 0.0))
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 0.0, 100.0))
    }

    @Test fun netNetIsAFloorNotAVerdict() {
        assertFalse(Bewertungsmodelle.Modell.NETNET.gesamt)
        assertNull(Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.NETNET, 4.0, 313.0))
    }
}
