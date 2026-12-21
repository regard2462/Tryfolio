package app.tryfolio.engine

import app.tryfolio.engine.NetzTestHilfe.HEUTE
import app.tryfolio.engine.NetzTestHilfe.gw
import app.tryfolio.engine.NetzTestHilfe.edgeOf
import app.tryfolio.engine.NetzTestHilfe.networkOf
import app.tryfolio.engine.NetzTestHilfe.usd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Cycles (length 2 to 4, back to the starting company, with a capital and a business edge) and the excerpt of the network.
class Fassung079NetzKreislaufTest {

    @Test fun nvidiaOpenAiNvidia() {
        val g = networkOf(
            edgeOf("N", Netz.Art.HAELT_ANTEIL, "O", usd(30.0)),
            edgeOf("O", Netz.Art.KAUFT, "N", NetzTestHilfe.gw(10.0)),
        )
        val k = NetzKreislauf.suche(g, "N", HEUTE)
        assertEquals(1, k.size)
        assertEquals(listOf("N", "O"), k[0].knoten)
        assertEquals(30e9, k[0].kapitalUsd, 1.0)
        assertEquals(10.0, k[0].handelGw, 1e-9)
        // From the other side the same circle, over all nodes once
        assertEquals(1, NetzKreislauf.allOf(g, setOf("N", "O"), HEUTE).size)
    }

    @Test fun supplyDirectionCounts() {
        // Delivery: the buyer pays the supplier. N invests in O, N supplies O: money flows to O and back
        val g = networkOf(edgeOf("N", Netz.Art.HAELT_ANTEIL, "O"), edgeOf("N", Netz.Art.LIEFERT, "O"))
        assertEquals(1, NetzKreislauf.suche(g, "N", HEUTE).size)
        // Reversed: O supplies N, N invests in O: the money flows from N to O both times, no circle
        val h = networkOf(edgeOf("N", Netz.Art.HAELT_ANTEIL, "O"), edgeOf("O", Netz.Art.LIEFERT, "N"))
        assertEquals(0, NetzKreislauf.suche(h, "N", HEUTE).size)
    }

    @Test fun threeNodeCycleAndLimitAtFour() {
        val drei = networkOf(edgeOf("A", Netz.Art.FINANZIERT, "B"), edgeOf("B", Netz.Art.KAUFT, "C"), edgeOf("C", Netz.Art.KAUFT, "A"))
        assertEquals(listOf("A", "B", "C"), NetzKreislauf.suche(drei, "A", HEUTE).single().knoten)
        val fuenf = networkOf(
            edgeOf("A", Netz.Art.FINANZIERT, "B"), edgeOf("B", Netz.Art.KAUFT, "C"), edgeOf("C", Netz.Art.KAUFT, "D"),
            edgeOf("D", Netz.Art.KAUFT, "E"), edgeOf("E", Netz.Art.KAUFT, "A"),
        )
        assertEquals(0, NetzKreislauf.suche(fuenf, "A", HEUTE).size)
        assertEquals(1, NetzKreislauf.suche(fuenf, "A", HEUTE, maxLaenge = 5).size)
    }

    @Test fun noCycleWithoutCapitalOrBusiness() {
        val nurGeschaeft = networkOf(edgeOf("A", Netz.Art.KAUFT, "B"), edgeOf("B", Netz.Art.KAUFT, "A"))
        assertEquals(0, NetzKreislauf.suche(nurGeschaeft, "A", HEUTE).size)
        val nurKapital = networkOf(edgeOf("A", Netz.Art.HAELT_ANTEIL, "B"), edgeOf("B", Netz.Art.HAELT_ANTEIL, "A"))
        assertEquals(0, NetzKreislauf.suche(nurKapital, "A", HEUTE).size)
    }

    @Test fun endedSubsidiaryCompetitionMandateAndStateFundsDoNotCount() {
        val beendet = networkOf(edgeOf("A", Netz.Art.HAELT_ANTEIL, "B"), edgeOf("B", Netz.Art.KAUFT, "A", status = Netz.Status.BEENDET))
        assertEquals(0, NetzKreislauf.suche(beendet, "A", HEUTE).size)
        // An overdue maintenance date is not an end of contract: the cycle stays
        val ueberfaellig = networkOf(edgeOf("A", Netz.Art.HAELT_ANTEIL, "B"), edgeOf("B", Netz.Art.KAUFT, "A", ablauf = "2026-01-01"))
        assertEquals(1, NetzKreislauf.suche(ueberfaellig, "A", HEUTE).size)
        val sonst = networkOf(
            edgeOf("A", Netz.Art.TOCHTER, "B"), edgeOf("B", Netz.Art.KONKURRIERT, "A"), edgeOf("B", Netz.Art.MANDAT, "A"),
            edgeOf("B", Netz.Art.STAAT_FINANZIERT, "A"), edgeOf("A", Netz.Art.KAUFT, "B"),
        )
        assertEquals(0, NetzKreislauf.suche(sonst, "A", HEUTE).size)
    }

    @Test fun parallelEdgesCountOnceWithLargestFirmAmount() {
        val g = networkOf(
            edgeOf("N", Netz.Art.FINANZIERT, "O", usd(100.0, true), Netz.Status.ABSICHT, bedingt = true),
            edgeOf("N", Netz.Art.HAELT_ANTEIL, "O", usd(30.0)),
            edgeOf("O", Netz.Art.KAUFT, "N", usd(5.0)),
        )
        val k = NetzKreislauf.suche(g, "N", HEUTE).single()
        assertEquals(2, k.schritte.first { it.first().von == "N" }.size)
        assertEquals(30e9, k.kapitalUsd, 1.0)
        assertEquals(100e9, k.kapitalBedingtUsd, 1.0)
        assertEquals(5e9, k.handelUsd, 1.0)
        assertFalse(k.angekuendigt)
    }

    @Test fun onlyLettersOfIntentAreAnAnnouncedCycle() {
        val g = networkOf(
            edgeOf("N", Netz.Art.FINANZIERT, "O", usd(100.0, true), Netz.Status.ABSICHT, bedingt = true),
            edgeOf("O", Netz.Art.KAUFT, "N", gw(10.0), Netz.Status.ABSICHT),
        )
        val k = NetzKreislauf.suche(g, "N", HEUTE).single()
        assertTrue(k.angekuendigt)
        assertEquals(0.0, k.kapitalUsd, 0.0)
        assertEquals(100e9, k.kapitalBedingtUsd, 1.0)
        assertEquals(10.0, k.handelGw, 1e-9)
        // Firm stake, but the opposite direction only announced: also announced
        val h = networkOf(edgeOf("N", Netz.Art.HAELT_ANTEIL, "O", usd(30.0)), edgeOf("O", Netz.Art.KAUFT, "N", gw(10.0), Netz.Status.ABSICHT))
        assertTrue(NetzKreislauf.suche(h, "N", HEUTE).single().angekuendigt)
        assertEquals(30e9, NetzKreislauf.suche(h, "N", HEUTE).single().kapitalUsd, 1.0)
    }

    @Test fun bundleNvidiaOpenAiAndAmazonAnthropicFormCycles() {
        val g = NetzTestHilfe.buendel.graph
        val nv = NetzKreislauf.suche(g, "NVDA", HEUTE)
        assertTrue(nv.any { it.knoten == listOf("NVDA", "OPENAI") })
        assertTrue(nv.any { it.knoten == listOf("NVDA", "ANTHROPIC") })
        val amzn = NetzKreislauf.suche(g, "AMZN", HEUTE)
        assertTrue(amzn.any { it.knoten == listOf("AMZN", "ANTHROPIC") })
        assertTrue(NetzKreislauf.allOf(g, g.knoten.keys, HEUTE).size >= 5)
    }

    // ------------------------------------------------------------ Excerpt

    private val stern = networkOf(
        edgeOf("M", Netz.Art.LIEFERT, "A", usd(1.0)), edgeOf("M", Netz.Art.LIEFERT, "B", usd(5.0)), edgeOf("M", Netz.Art.KONKURRIERT, "C"),
        edgeOf("A", Netz.Art.LIEFERT, "X"), edgeOf("A", Netz.Art.LIEFERT, "Y"), edgeOf("B", Netz.Art.HAELT_ANTEIL, "Z"),
    )

    @Test fun startWithNeighborsMostImportantFirst() {
        val a = NetzAusschnitt.start(stern, "M", NetzAusschnitt.ALLE, HEUTE)
        assertEquals(setOf("M", "A", "B", "C"), a.sichtbar)
        assertEquals(listOf("B", "A", "C"), NetzAusschnitt.neighborsOf(stern, "M", NetzAusschnitt.ALLE, HEUTE))
        val klein = NetzAusschnitt.start(stern, "M", NetzAusschnitt.ALLE, HEUTE, maxNeu = 2)
        assertEquals(setOf("M", "B", "A"), klein.sichtbar)
        assertEquals(listOf("C"), klein.rest(stern, "M", NetzAusschnitt.ALLE, HEUTE))
    }

    @Test fun expandAndUndo() {
        val a = NetzAusschnitt.start(stern, "M", NetzAusschnitt.ALLE, HEUTE)
        val b = a.expandGraph(stern, "A", NetzAusschnitt.ALLE, HEUTE)
        assertEquals(setOf("M", "A", "B", "C", "X", "Y"), b.sichtbar)
        assertEquals(1, b.schritte.size)
        val c = b.expandGraph(stern, "B", NetzAusschnitt.ALLE, HEUTE)
        assertEquals(setOf("M", "A", "B", "C", "X", "Y", "Z"), c.sichtbar)
        // Nothing new: the same excerpt
        assertTrue(c.expandGraph(stern, "B", NetzAusschnitt.ALLE, HEUTE) === c)
        // An invisible node does not expand
        assertTrue(a.expandGraph(stern, "X", NetzAusschnitt.ALLE, HEUTE) === a)
        // Back undoes the last expansion, then the one before, then it is over
        val z1 = c.navigateBack()!!
        assertEquals(b.sichtbar, z1.sichtbar)
        val z2 = z1.navigateBack()!!
        assertEquals(a.sichtbar, z2.sichtbar)
        assertEquals(null, z2.navigateBack())
    }

    @Test fun maxNewIsCappedAndRestLoadedLater() {
        val kanten = (1..20).map { edgeOf("M", Netz.Art.LIEFERT, "N$it", usd(it.toDouble())) }
        val g = networkOf(*kanten.toTypedArray())
        val a = NetzAusschnitt.start(g, "M", NetzAusschnitt.ALLE, HEUTE, maxNeu = 5)
        assertEquals(6, a.sichtbar.size)
        val b = a.expandGraph(g, "M", NetzAusschnitt.ALLE, HEUTE, maxNeu = 5)
        assertEquals(11, b.sichtbar.size)
        assertEquals(10, b.rest(g, "M", NetzAusschnitt.ALLE, HEUTE).size)
        // The most important ones (largest amount) came first
        assertTrue("N20" in a.sichtbar && "N16" in a.sichtbar && "N15" !in a.sichtbar)
    }

    @Test fun filterRestrictsNeighbors() {
        val nur = setOf(Netz.Gruppe.BETEILIGUNG)
        assertEquals(listOf("Z"), NetzAusschnitt.neighborsOf(stern, "B", nur, HEUTE))
        assertEquals(emptyList<String>(), NetzAusschnitt.neighborsOf(stern, "M", nur, HEUTE))
        assertEquals(listOf("C"), NetzAusschnitt.neighborsOf(stern, "M", setOf(Netz.Gruppe.WETTBEWERB), HEUTE))
    }

    @Test fun startFromListUsesSeveralNodes() {
        val a = NetzAusschnitt.eventFromList("M", listOf("A", "X"))
        assertEquals(setOf("M", "A", "X"), a.sichtbar)
        assertEquals("M", a.start)
    }

    @Test fun endedEdgesLeadToNoNeighbors() {
        val g = networkOf(edgeOf("M", Netz.Art.LIEFERT, "A"), edgeOf("M", Netz.Art.LIEFERT, "B", status = Netz.Status.BEENDET))
        assertEquals(listOf("A"), NetzAusschnitt.neighborsOf(g, "M", NetzAusschnitt.ALLE, HEUTE))
    }

    @Test fun supplierCustomerRoles() {
        val g = networkOf(
            edgeOf("S", Netz.Art.LIEFERT, "F"), edgeOf("F", Netz.Art.KAUFT, "S2"), edgeOf("F", Netz.Art.RECHENZENTRUM, "C"),
            edgeOf("F", Netz.Art.LIEFERT, "K"), edgeOf("K2", Netz.Art.KAUFT, "F"), edgeOf("F", Netz.Art.LIZENZ, "L"), edgeOf("F", Netz.Art.HAELT_ANTEIL, "H"),
        )
        assertEquals(setOf("S", "S2", "C"), g.supplierEdges("F").map { it.oppositeEnd("F") }.toSet())
        assertEquals(setOf("K", "K2"), g.customerEdges("F").map { it.oppositeEnd("F") }.toSet())
        assertEquals(setOf("L", "H"), g.capitalEdges("F").map { it.oppositeEnd("F") }.toSet())
    }
}
