package app.tryfolio.engine

import app.tryfolio.engine.NetzAussagen.Typ
import app.tryfolio.engine.NetzTestHilfe.HEUTE
import app.tryfolio.engine.NetzTestHilfe.gw
import app.tryfolio.engine.NetzTestHilfe.edgeOf
import app.tryfolio.engine.NetzTestHilfe.networkOf
import app.tryfolio.engine.NetzTestHilfe.pct
import app.tryfolio.engine.NetzTestHilfe.usd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// "What the network shows": per rule a small graph that triggers it and one that does not.
class Fassung079NetzAussagenTest {

    private fun deriveFrom(g: Netz.Graph, fokus: String? = null) = NetzAussagen.deriveFrom(g, g.knoten.keys, HEUTE, fokus)

    private fun edgeTypes(g: Netz.Graph, fokus: String? = null) = deriveFrom(g, fokus).map { it.typ }

    // 1. Cycle
    @Test fun cycleNamesAmountsOfBothDirections() {
        val g = networkOf(
            edgeOf("N", Netz.Art.HAELT_ANTEIL, "O", usd(30.0)),
            edgeOf("O", Netz.Art.KAUFT, "N", usd(50.0)),
        )
        val a = deriveFrom(g, "N").single { it.typ == Typ.KREISLAUF }
        assertEquals(listOf("N", "O"), a.knoten)
        assertEquals(30e9, a.zahl, 1.0)
        assertEquals(50e9, a.zahl2, 1.0)
        assertFalse(a.gemischt)
        assertFalse(a.bedingt)
        val ohne = networkOf(edgeOf("N", Netz.Art.HAELT_ANTEIL, "O"), edgeOf("N", Netz.Art.HAELT_ANTEIL, "P"))
        assertFalse(Typ.KREISLAUF in edgeTypes(ohne))
    }

    @Test fun cycleInGwAndMixedQuality() {
        val g = networkOf(edgeOf("N", Netz.Art.FINANZIERT, "O", guete = Netz.Guete.B), edgeOf("O", Netz.Art.KAUFT, "N", gw(10.0)))
        val a = deriveFrom(g).single { it.typ == Typ.KREISLAUF }
        assertEquals(0.0, a.zahl2, 0.0)
        assertEquals(10.0, a.zahl3, 1e-9)
        assertTrue(a.gemischt)
    }

    @Test fun announcedCycleIsMarkedAndConditionalStatementStays() {
        val g = networkOf(
            edgeOf("N", Netz.Art.HAELT_ANTEIL, "O", usd(30.0)),
            edgeOf("N", Netz.Art.FINANZIERT, "O", usd(100.0, true), Netz.Status.ABSICHT, bedingt = true),
            edgeOf("O", Netz.Art.KAUFT, "N", gw(10.0), Netz.Status.ABSICHT),
            edgeOf("N", Netz.Art.GARANTIE, "S", usd(105.0, true), bedingt = true),
            edgeOf("O", Netz.Art.KAUFT, "A", usd(1.0)), edgeOf("O", Netz.Art.KAUFT, "B", usd(1.0)), edgeOf("O", Netz.Art.KAUFT, "C", usd(1.0)),
            edgeOf("D", Netz.Art.KAUFT, "O", usd(1.0)), edgeOf("E", Netz.Art.KAUFT, "O", usd(1.0)),
        )
        val a = deriveFrom(g, "N")
        val kreis = a.single { it.typ == Typ.KREISLAUF }
        assertTrue(kreis.bedingt)
        assertEquals(10.0, kreis.zahl3, 1e-9)
        // Conditional amounts are part of the network: the statement about them is always shown
        assertTrue(a.any { it.typ == Typ.BEDINGT })
        // A firm cycle with additionally conditional amounts names the conditional part
        val fest = networkOf(
            edgeOf("N", Netz.Art.HAELT_ANTEIL, "O", usd(30.0)), edgeOf("N", Netz.Art.FINANZIERT, "O", usd(100.0, true), Netz.Status.ABSICHT),
            edgeOf("O", Netz.Art.KAUFT, "N", usd(5.0)),
        )
        val f = deriveFrom(fest, "N").single { it.typ == Typ.KREISLAUF }
        assertFalse(f.bedingt)
        assertEquals(100e9, f.zahl4, 1.0)
    }

    // 2. Customer concentration
    @Test fun concentrationOneCustomerOverTenPercent() {
        val g = networkOf(edgeOf("L", Netz.Art.LIEFERT, "K1", pct(12.0, Netz.Bezug.UMSATZ)), edgeOf("L", Netz.Art.LIEFERT, "K2", pct(3.0, Netz.Bezug.UMSATZ)))
        val a = deriveFrom(g).single { it.typ == Typ.KONZENTRATION }
        assertEquals(listOf("L", "K1", "K2"), a.knoten)
        assertEquals(12.0, a.zahl, 1e-9)
        assertEquals(15.0, a.zahl2, 1e-9)
    }

    @Test fun concentrationNamesTopThreeAndLimits() {
        val k = listOf(12.0, 9.0, 8.0, 7.0).mapIndexed { i, p -> edgeOf("L", Netz.Art.LIEFERT, "K$i", pct(p, Netz.Bezug.UMSATZ)) }
        val a = deriveFrom(networkOf(*k.toTypedArray())).single { it.typ == Typ.KONZENTRATION }
        assertEquals(12.0, a.zahl, 1e-9)
        assertEquals(29.0, a.zahl2, 1e-9)
        assertEquals(4, a.n)
        // Four customers with 7 % each: neither one above 10 % nor three above 30 %
        val klein = (1..4).map { edgeOf("L", Netz.Art.LIEFERT, "K$it", pct(7.0, Netz.Bezug.UMSATZ)) }
        assertFalse(Typ.KONZENTRATION in edgeTypes(networkOf(*klein.toTypedArray())))
        // Exactly 10 % and exactly 30 % are not enough
        val grenze = (1..4).map { edgeOf("L", Netz.Art.LIEFERT, "K$it", pct(10.0, Netz.Bezug.UMSATZ)) }
        assertFalse(Typ.KONZENTRATION in edgeTypes(networkOf(*grenze.toTypedArray())))
        // A group of customers ("3 Kunden") is not a single buyer
        val gruppe = listOf(edgeOf("L", Netz.Art.LIEFERT, "kunden:L:3", pct(45.0, Netz.Bezug.UMSATZ)))
        assertFalse(Typ.KONZENTRATION in edgeTypes(networkOf(*gruppe.toTypedArray())))
        // Shares in the capital do not count
        val kapital = listOf(edgeOf("L", Netz.Art.LIEFERT, "K1", pct(50.0, Netz.Bezug.KAPITAL)))
        assertFalse(Typ.KONZENTRATION in edgeTypes(networkOf(*kapital.toTypedArray())))
    }

    @Test fun concentrationForCloudCustomerAsBuyer() {
        // Microsoft buys cloud from CoreWeave with 67 % of its revenue: the supplier is CoreWeave
        val g = networkOf(edgeOf("M", Netz.Art.RECHENZENTRUM, "C", pct(67.0, Netz.Bezug.UMSATZ)))
        val a = deriveFrom(g).single { it.typ == Typ.KONZENTRATION }
        assertEquals("C", a.knoten[0])
        assertEquals("M", a.knoten[1])
    }

    // 3. Supplier dependence
    @Test fun soleSupplierForKeyComponent() {
        val g = networkOf(
            edgeOf("T", Netz.Art.LIEFERT, "N", teil = "spitzenchips", schluessel = true),
            edgeOf("T", Netz.Art.LIEFERT, "A", teil = "spitzenchips", schluessel = true),
        )
        val a = deriveFrom(g).single { it.typ == Typ.LIEFERANT }
        assertEquals("T", a.knoten[0])
        assertEquals(setOf("N", "A"), a.knoten.drop(1).toSet())
        assertEquals("spitzenchips", a.teil)
        assertEquals(2, a.n)
    }

    @Test fun secondSupplierOrNoKeyComponentNoStatement() {
        val zwei = networkOf(
            edgeOf("T", Netz.Art.LIEFERT, "N", teil = "hbm", schluessel = true),
            edgeOf("S", Netz.Art.LIEFERT, "N", teil = "hbm", schluessel = true),
        )
        assertFalse(Typ.LIEFERANT in edgeTypes(zwei))
        val kein = networkOf(edgeOf("T", Netz.Art.LIEFERT, "N", teil = "montage", schluessel = false))
        assertFalse(Typ.LIEFERANT in edgeTypes(kein))
        // A different part at the same buyer is not a second supplier
        val anders = networkOf(
            edgeOf("T", Netz.Art.LIEFERT, "N", teil = "spitzenchips", schluessel = true),
            edgeOf("S", Netz.Art.LIEFERT, "N", teil = "hbm", schluessel = false),
        )
        assertTrue(Typ.LIEFERANT in edgeTypes(anders))
    }

    // 4. Mutual dependence
    @Test fun mutuallyCustomerAndSupplier() {
        // N supplies C (C pays N) and N buys cloud from C (N pays C)
        val g = networkOf(edgeOf("N", Netz.Art.LIEFERT, "C"), edgeOf("N", Netz.Art.RECHENZENTRUM, "C"))
        val a = deriveFrom(g).single { it.typ == Typ.GEGENSEITIG }
        assertEquals(0.0, a.zahl, 0.0)
        assertEquals(setOf("N", "C"), a.knoten.toSet())
    }

    @Test fun mutualStakes() {
        val g = networkOf(edgeOf("A", Netz.Art.HAELT_ANTEIL, "B"), edgeOf("B", Netz.Art.HAELT_ANTEIL, "A"))
        val a = deriveFrom(g).single { it.typ == Typ.GEGENSEITIG }
        assertEquals(1.0, a.zahl, 0.0)
        // One-sided: no statement
        assertFalse(Typ.GEGENSEITIG in edgeTypes(networkOf(edgeOf("A", Netz.Art.HAELT_ANTEIL, "B"), edgeOf("A", Netz.Art.KAUFT, "B"))))
        // A stake and a purchase in the opposite direction do not count as mutual
        assertFalse(Typ.GEGENSEITIG in edgeTypes(networkOf(edgeOf("A", Netz.Art.HAELT_ANTEIL, "B"), edgeOf("B", Netz.Art.KAUFT, "A"))))
    }

    // 5. Conditional commitments
    @Test fun conditionalAmountsAgainstFirmContracts() {
        val g = networkOf(
            edgeOf("A", Netz.Art.FINANZIERT, "B", usd(100.0, true), Netz.Status.ABSICHT),
            edgeOf("C", Netz.Art.HAELT_ANTEIL, "B", usd(10.0), bedingt = true),
            edgeOf("D", Netz.Art.RECHENZENTRUM, "B", usd(50.0)),
            edgeOf("E", Netz.Art.OPTIONSSCHEIN, "B", Netz.Umfang(160e6, Netz.Einheit.AKTIEN)),
        )
        val a = deriveFrom(g).single { it.typ == Typ.BEDINGT }
        // Counted, not summed: two of three commitments are intended or conditional
        assertEquals(2.0, a.zahl, 0.0)
        assertEquals(3.0, a.zahl2, 0.0)
        assertEquals(1, a.n)
    }

    @Test fun conditionalOnlyWithConditionalAndNoStateFundsOrSubsidiary() {
        val fest = networkOf(edgeOf("A", Netz.Art.KAUFT, "B", usd(10.0)), edgeOf("C", Netz.Art.KAUFT, "B", usd(20.0)))
        assertFalse(Typ.BEDINGT in edgeTypes(fest))
        val nurOptionen = networkOf(edgeOf("A", Netz.Art.OPTIONSSCHEIN, "B"), edgeOf("C", Netz.Art.OPTIONSSCHEIN, "D"))
        val a = deriveFrom(nurOptionen).single { it.typ == Typ.BEDINGT }
        assertEquals(2, a.n)
        val staat = networkOf(edgeOf("S", Netz.Art.STAAT_FINANZIERT, "B", usd(10.0), Netz.Status.ZUGESAGT), edgeOf("S", Netz.Art.STAAT_FINANZIERT, "C", usd(5.0)))
        assertFalse(Typ.BEDINGT in edgeTypes(staat))
    }

    // 6. Cluster
    @Test fun clusterFromFiveConnectedCompanies() {
        val k = (1..5).map { edgeOf("H", Netz.Art.RECHENZENTRUM, "F$it") }
        val a = deriveFrom(networkOf(*k.toTypedArray())).single { it.typ == Typ.KLUMPEN }
        assertEquals("H", a.knoten[0])
        assertEquals(5, a.n)
        // The stock in focus itself is never the cluster
        assertFalse(Typ.KLUMPEN in edgeTypes(networkOf(*k.toTypedArray()), "H"))
        val vier = (1..4).map { edgeOf("H", Netz.Art.RECHENZENTRUM, "F$it") }
        assertFalse(Typ.KLUMPEN in edgeTypes(networkOf(*vier.toTypedArray())))
        // Subsidiaries and competition do not count
        val tochter = (1..6).map { edgeOf("H", Netz.Art.TOCHTER, "F$it") }
        assertFalse(Typ.KLUMPEN in edgeTypes(networkOf(*tochter.toTypedArray())))
    }

    // 7. Control
    @Test fun controlOnlyWithVotingMajority() {
        val g = networkOf(
            edgeOf("Z", Netz.Art.HAELT_ANTEIL, "M", pct(60.8, Netz.Bezug.STIMMEN)),
            edgeOf("P", Netz.Art.HAELT_ANTEIL, "G", pct(27.4, Netz.Bezug.STIMMEN)),
            edgeOf("Q", Netz.Art.HAELT_ANTEIL, "H", pct(50.0, Netz.Bezug.STIMMEN)),
            edgeOf("K", Netz.Art.HAELT_ANTEIL, "Y", pct(80.0, Netz.Bezug.KAPITAL)),
        )
        // More than half of the votes; the blocking minority is German stock corporation law and not a general statement
        val a = deriveFrom(g).filter { it.typ == Typ.KONTROLLE }
        assertEquals(1, a.size)
        assertEquals(listOf("Z", "M"), a[0].knoten)
        assertEquals(60.8, a[0].zahl, 1e-9)
    }

    // 8. Competition
    @Test fun competitorsThatAreCustomerOrSupplier() {
        val g = networkOf(
            edgeOf("A", Netz.Art.KONKURRIERT, "B"), edgeOf("A", Netz.Art.KONKURRIERT, "C"), edgeOf("A", Netz.Art.KONKURRIERT, "D"),
            edgeOf("A", Netz.Art.LIEFERT, "B"),
        )
        val a = deriveFrom(g, "A").single { it.typ == Typ.WETTBEWERB }
        assertEquals(3.0, a.zahl, 0.0)
        assertEquals(1.0, a.zahl2, 0.0)
        assertEquals(setOf("B", "C", "D"), a.knoten.toSet())
        assertFalse(Typ.WETTBEWERB in edgeTypes(networkOf(edgeOf("A", Netz.Art.KAUFT, "B"))))
    }

    // 9. Interlocking directorates
    @Test fun interlockingDirectorates() {
        val g = networkOf(
            edgeOf("P", Netz.Art.MANDAT, "F1", rolle = "Director"), edgeOf("P", Netz.Art.MANDAT, "F2", rolle = "CEO"), edgeOf("Q", Netz.Art.MANDAT, "F3"),
            typen = mapOf("P" to Netz.Typ.PERSON, "Q" to Netz.Typ.PERSON),
        )
        val a = deriveFrom(g).single { it.typ == Typ.MANDATE }
        assertEquals(setOf("F1", "F2"), a.knoten.toSet())
        assertEquals(1.0, a.zahl, 0.0)
        assertEquals(2, a.n)
        // An ended mandate does not count
        val b = networkOf(
            edgeOf("P", Netz.Art.MANDAT, "F1"), edgeOf("P", Netz.Art.MANDAT, "F2", status = Netz.Status.BEENDET),
            typen = mapOf("P" to Netz.Typ.PERSON),
        )
        assertFalse(Typ.MANDATE in edgeTypes(b))
    }

    // 10. State money
    @Test fun stateFundsAndAmountPaidOut() {
        val g = networkOf(
            edgeOf("S", Netz.Art.STAAT_FINANZIERT, "A", usd(8.0), Netz.Status.ZUGESAGT),
            edgeOf("S", Netz.Art.STAAT_FINANZIERT, "B", usd(2.0), Netz.Status.AUSGEZAHLT),
            edgeOf("E", Netz.Art.STAAT_FINANZIERT, "C", Netz.Umfang(5e9, Netz.Einheit.EUR), Netz.Status.ZUGESAGT),
            edgeOf("E", Netz.Art.STAAT_FINANZIERT, "D", usd(9.0), Netz.Status.ZURUECKGEZOGEN),
        )
        val a = deriveFrom(g).single { it.typ == Typ.STAATSGELD }
        assertEquals(10e9, a.zahl, 1.0)
        assertEquals(2e9, a.zahl2, 1.0)
        assertEquals(5e9, a.zahl3, 1.0)
        assertEquals(0.0, a.zahl4, 0.0)
        assertFalse(a.knoten.contains("D"))
        assertFalse(Typ.STAATSGELD in edgeTypes(networkOf(edgeOf("A", Netz.Art.KAUFT, "B", usd(1.0)))))
    }

    // Selection and excerpt
    @Test fun atMostFiveInFixedOrder() {
        val g = NetzTestHilfe.buendel.graph
        val a = NetzAussagen.deriveFrom(g, g.knoten.keys, HEUTE, "NVDA")
        assertTrue(a.size in 2..5)
        assertEquals(a.map { it.typ.ordinal }, a.map { it.typ.ordinal }.sorted())
        assertTrue(a.any { it.typ == Typ.KREISLAUF })
    }

    @Test fun statementsFollowTheVisibleExcerpt() {
        val g = NetzTestHilfe.buendel.graph
        val klein = NetzAussagen.deriveFrom(g, setOf("NVDA", "OPENAI"), HEUTE, "NVDA")
        assertTrue(klein.any { it.typ == Typ.KREISLAUF && it.knoten == listOf("NVDA", "OPENAI") })
        val nur = NetzAussagen.deriveFrom(g, setOf("NVDA"), HEUTE, "NVDA")
        assertTrue(nur.isEmpty())
        val ki = NetzAussagen.deriveFrom(g, setOf("NVDA", "NVDA_A", "NVDA_B"), HEUTE, "NVDA")
        assertTrue(ki.any { it.typ == Typ.KONZENTRATION && it.zahl2 == 36.0 })
        val meta = NetzAussagen.deriveFrom(g, setOf("ZUCKERBERG", "META"), HEUTE, "META")
        assertTrue(meta.any { it.typ == Typ.KONTROLLE && it.zahl2 == 1.0 })
    }

    @Test fun endedEdgesAreNotIncluded() {
        val g = networkOf(
            edgeOf("N", Netz.Art.HAELT_ANTEIL, "O", usd(30.0)),
            edgeOf("O", Netz.Art.KAUFT, "N", usd(50.0), Netz.Status.BEENDET),
        )
        assertTrue(deriveFrom(g).isEmpty())
    }
}
