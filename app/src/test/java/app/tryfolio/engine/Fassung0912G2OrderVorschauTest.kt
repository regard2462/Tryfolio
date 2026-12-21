package app.tryfolio.engine

import app.tryfolio.data.Position
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.DepotDurchschau085.GruppeAnteil
import app.tryfolio.engine.DepotDurchschau085.Stamm
import app.tryfolio.engine.OrderVorschau0912.Posten
import app.tryfolio.i18n.OrderVorschau0912Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Agent G2, 09.12.: before/after calculation in the order sheet.
class Fassung0912G2OrderVorschauTest {

    private fun vp(sym: String, qty: Double, preis: Double) =
        ValuedPosition(Position(sym, sym, sym, qty, preis, 0L), preis, preis)

    @Test fun weightAfterBuy() {
        // Portfolio 10,000 (7,000 securities, 3,000 balance), position 1,000, purchase for 1,000 plus 1 euro fee
        val g = OrderVorschau0912.weightOf(10_000.0, 1_000.0, 1_000.0, kauf = true)!!
        assertEquals(10.0, g.vorher, 1e-9)
        assertEquals(2_000.0 / 9_999.0 * 100.0, g.nachher, 1e-9)
        assertTrue(g.aenderung > 9.0)
    }

    @Test fun weightAfterSellAndNewPosition() {
        val v = OrderVorschau0912.weightOf(10_000.0, 2_000.0, 500.0, kauf = false)!!
        assertEquals(20.0, v.vorher, 1e-9)
        assertEquals(1_500.0 / 9_999.0 * 100.0, v.nachher, 1e-9)
        // Everything sold: afterwards 0, never negative, even if the proceeds slightly exceed the position
        assertEquals(0.0, OrderVorschau0912.weightOf(10_000.0, 500.0, 600.0, kauf = false)!!.nachher, 1e-9)
        // New position: before 0
        assertEquals(0.0, OrderVorschau0912.weightOf(10_000.0, 0.0, 1_000.0, kauf = true)!!.vorher, 1e-9)
    }

    @Test fun weightWithoutValidInput() {
        assertNull(OrderVorschau0912.weightOf(0.0, 0.0, 100.0, true))
        assertNull(OrderVorschau0912.weightOf(10_000.0, 0.0, 0.0, true))
        assertNull(OrderVorschau0912.weightOf(10_000.0, 0.0, Double.NaN, true))
        assertNull(OrderVorschau0912.weightOf(1.0, 0.0, 100.0, true))
    }

    @Test fun yieldAfterBuy() {
        // A: 6,000 with 2 %, B: 4,000 with 0 %; purchase of B for 2,000 (pays 3 %)
        val posten = listOf(Posten("A", 6_000.0, 2.0), Posten("B", 4_000.0, 3.0))
        val r = OrderVorschau0912.portfolioReturn(posten, "B", 3.0, 2_000.0, kauf = true)!!
        assertEquals((6_000 * 2.0 + 4_000 * 3.0) / 10_000.0, r.vorher, 1e-9)
        assertEquals((6_000 * 2.0 + 6_000 * 3.0) / 12_000.0, r.nachher, 1e-9)
        assertTrue(r.nachher > r.vorher)
    }

    @Test fun yieldAfterSellAndNewStock() {
        val posten = listOf(Posten("A", 6_000.0, 2.0), Posten("B", 4_000.0, 3.0))
        val v = OrderVorschau0912.portfolioReturn(posten, "B", 3.0, 4_000.0, kauf = false)!!
        assertEquals(2.0, v.nachher, 1e-9)
        // New security in the portfolio: before only the yield of the others
        val n = OrderVorschau0912.portfolioReturn(posten.take(1), "C", 4.0, 1_000.0, kauf = true)!!
        assertEquals(2.0, n.vorher, 1e-9)
        assertEquals((6_000 * 2.0 + 1_000 * 4.0) / 7_000.0, n.nachher, 1e-9)
    }

    @Test fun yieldOnlyWithDividendAndKnownValues() {
        val posten = listOf(Posten("A", 6_000.0, 2.0))
        assertNull(OrderVorschau0912.portfolioReturn(posten, "B", 0.0, 1_000.0, true))
        // Unknown yield counts neither in the numerator nor in the denominator
        val mitLuecke = listOf(Posten("A", 6_000.0, 2.0), Posten("X", 50_000.0, null))
        val r = OrderVorschau0912.portfolioReturn(mitLuecke, "B", 4.0, 6_000.0, true)!!
        assertEquals(2.0, r.vorher, 1e-9)
        assertEquals(3.0, r.nachher, 1e-9)
    }

    @Test fun ownGroupAndLargestGroup() {
        val vor = listOf(GruppeAnteil("Technologie", 22.0), GruppeAnteil("Banken", 30.0), GruppeAnteil("", 48.0, istSonstige = true))
        val nach = listOf(GruppeAnteil("Technologie", 27.0), GruppeAnteil("Banken", 28.5), GruppeAnteil("", 44.5, istSonstige = true))
        val a = OrderVorschau0912.groupAllocation(vor, nach)
        // Own group: the one with the largest change; the largest one (banks) is a different one and changes
        assertEquals("Technologie", a.eigene!!.name)
        assertEquals(22.0, a.eigene!!.vorher, 1e-9)
        assertEquals(27.0, a.eigene!!.nachher, 1e-9)
        assertEquals("Banken", a.groesste!!.name)
    }

    @Test fun largestGroupOnlyIfDifferentAndChanged() {
        // The own group is also the largest: no second row
        val a = OrderVorschau0912.groupAllocation(
            listOf(GruppeAnteil("Technologie", 30.0), GruppeAnteil("Banken", 20.0)),
            listOf(GruppeAnteil("Technologie", 36.0), GruppeAnteil("Banken", 20.0)),
        )
        assertEquals("Technologie", a.eigene!!.name)
        assertNull(a.groesste)
        // The largest group does not change (same value to one decimal): no second row
        val b = OrderVorschau0912.groupAllocation(
            listOf(GruppeAnteil("Technologie", 10.0), GruppeAnteil("Banken", 40.0)),
            listOf(GruppeAnteil("Technologie", 15.0), GruppeAnteil("Banken", 40.02)),
        )
        assertEquals("Technologie", b.eigene!!.name)
        assertNull(b.groesste)
    }

    @Test fun unchangedRowsAreDropped() {
        val a = OrderVorschau0912.groupAllocation(listOf(GruppeAnteil("Technologie", 30.0)), listOf(GruppeAnteil("Technologie", 30.04)))
        assertNull(a.eigene)
        assertNull(a.groesste)
        assertNull(OrderVorschau0912.groupAllocation(emptyList(), emptyList()).eigene)
        assertTrue(OrderVorschau0912.isSameAs(0.31, 0.314, 2))
        assertFalse(OrderVorschau0912.isSameAs(0.31, 0.32, 2))
        assertTrue(OrderVorschau0912.isSameAs(10.01, 10.04, 1))
    }

    @Test fun newGroupStartsFromZero() {
        val a = OrderVorschau0912.groupAllocation(
            listOf(GruppeAnteil("Technologie", 30.0)),
            listOf(GruppeAnteil("Technologie", 28.0), GruppeAnteil("Energie", 8.0)),
        )
        assertEquals("Energie", a.eigene!!.name)
        assertEquals(0.0, a.eigene!!.vorher, 1e-9)
    }

    @Test fun lookThroughBasedOnWholePortfolio() {
        val stamm = mapOf(
            "AAA" to Stamm("AAA", "Alpha Inc.", land = "USA", branche = "Technologie"),
            "BBB" to Stamm("BBB", "Beta AG", land = "Deutschland", branche = "Banken"),
        )
        // Portfolio: 3 securities of 1,000 each and 7,000 balance = 10,000; purchase of 500 in Alpha
        val vorher = listOf(vp("AAA", 10.0, 100.0), vp("BBB", 10.0, 100.0), vp("CCC", 10.0, 100.0))
        val nachher = listOf(vp("AAA", 15.0, 100.0), vp("BBB", 10.0, 100.0), vp("CCC", 10.0, 100.0))
        val v = DepotDurchschau085.calculate(vorher, emptyMap(), stammNachSymbol = stamm)
        val n = DepotDurchschau085.calculate(nachher, emptyMap(), stammNachSymbol = stamm)
        val d = OrderVorschau0912.lookThroughLines(v, n, 10_000.0, 9_999.0)
        // Technology 1,000 / 10,000 = 10 % to 1,500 / 9,999 = 15.0 %: like "Anteil am Depot" (share of portfolio)
        assertEquals("Technologie", d.branche.eigene!!.name)
        assertEquals(10.0, d.branche.eigene!!.vorher, 1e-9)
        assertEquals(1_500.0 / 9_999.0 * 100.0, d.branche.eigene!!.nachher, 1e-9)
        // Banks (1,000) is not the largest group after the order and does not change to one decimal
        assertNull(d.branche.groesste)
        assertEquals("USA", d.land.eigene!!.name)
        assertFalse(d.ohneEtfBestand)
    }

    @Test fun clusterOnlyWhenNewOrGrown() {
        val stamm = mapOf("AAA" to Stamm("AAA", "Alpha Inc.", land = "USA", branche = "Technologie"))
        val liste = (1..8).map { vp("S$it", 10.0, 100.0) } + vp("AAA", 30.0, 100.0)
        val v = DepotDurchschau085.calculate(liste, emptyMap(), stammNachSymbol = stamm)
        val gleich = OrderVorschau0912.lookThroughLines(v, v, 10_000.0, 10_000.0)
        assertNull(gleich.klumpen)
        assertNull(gleich.branche.eigene)
        val mehr = (1..8).map { vp("S$it", 10.0, 100.0) } + vp("AAA", 60.0, 100.0)
        val n = DepotDurchschau085.calculate(mehr, emptyMap(), stammNachSymbol = stamm)
        val d = OrderVorschau0912.lookThroughLines(v, n, 10_000.0, 12_999.0)
        assertNotNull(d.klumpen)
    }

    @Test fun textsOfBothLanguagesMatch() {
        assertEquals(OrderVorschau0912Texte.keyOf(true), OrderVorschau0912Texte.keyOf(false))
        assertEquals("1 → 2", OrderVorschau0912Texte.text(true, "wechsel", "1", "2"))
        assertEquals("1 → 2", OrderVorschau0912Texte.text(false, "wechsel", "1", "2"))
    }
}
