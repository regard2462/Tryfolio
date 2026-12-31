package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

// Sankey diagrams (5.94): layout, portfolio, sales and income statement with made-up values.
class Fassung594SankeyTest {

    @Test
    fun layoutWithSameScale() {
        val d = Sankey.Diagramm(
            listOf(Sankey.Knoten("a", 0), Sankey.Knoten("b", 0), Sankey.Knoten("m", 1), Sankey.Knoten("x", 2)),
            listOf(Sankey.Fluss("a", "m", 30.0), Sankey.Fluss("b", "m", 10.0), Sankey.Fluss("m", "x", 40.0)),
        )
        val l = Sankey.arrange(d, 300f, 110f, 8f, 10f)
        val p = l.plaetze.associateBy { it.knoten.id }
        // Column 0: 100 px for 40, so 2.5 px per unit
        assertEquals(75f, p.getValue("a").h, 1e-3f)
        assertEquals(100f, p.getValue("m").h, 1e-3f)
        assertEquals(292f, p.getValue("x").x, 1e-3f)
        // Bands join at the target without gaps
        val zu = l.baender.filter { it.nach.knoten.id == "m" }.sortedBy { it.z0 }
        assertEquals(zu[0].z1, zu[1].z0, 1e-3f)
    }

    @Test
    fun portfolioBalances() {
        val b = Performanceanalyse.Bilanz(1000.0, 500.0, 100.0, -50.0, 20.0, 30.0, 5.0, 10.0, 15.0, 1360.0)
        val d = Sankey.portfolioOf(b)
        val ein = d.fluesse.filter { it.nach == Sankey.DEPOT }.sumOf { it.wert }
        val aus = d.fluesse.filter { it.von == Sankey.DEPOT }.sumOf { it.wert }
        assertEquals(ein, aus, 1e-9)
        assertEquals(50.0, d.fluesse.first { it.nach == Sankey.KURSVERLUSTE }.wert, 1e-9)
        // Tax refund 15 EUR and reversed dividend 30 EUR: left and right respectively, both sides equal
        val e = Sankey.portfolioOf(b.copy(steuern = -15.0, dividenden = -30.0, ende = 1330.0))
        assertEquals(e.fluesse.filter { it.nach == Sankey.DEPOT }.sumOf { it.wert }, e.fluesse.filter { it.von == Sankey.DEPOT }.sumOf { it.wert }, 1e-9)
        assertEquals(15.0, e.fluesse.first { it.von == Sankey.ERSTATTUNGEN }.wert, 1e-9)
        assertEquals(30.0, e.fluesse.first { it.nach == Sankey.KORREKTUREN }.wert, 1e-9)
        assertTrue(e.fluesse.all { it.wert >= 0 })
    }

    @Test
    fun salesOf() {
        fun t(s: String, r: Double, ts: Long = 10) = Transaction(id = s + r, ts = ts, type = TxType.SELL, title = s, symbol = s, realized = r)
        val d = Sankey.salesOf(listOf(t("A", 100.0), t("B", -30.0), t("A", 20.0), t("C", 5.0, ts = 99)), 0, 50)
        assertEquals(120.0, d.fluesse.first { it.von == "A" }.wert, 1e-9)
        assertEquals(30.0, d.fluesse.first { Sankey.symbolFor(it.nach) == "B" }.wert, 1e-9)
        assertEquals(90.0, d.fluesse.first { it.nach == Sankey.NETTO_PLUS }.wert, 1e-9)
        assertTrue(Sankey.salesOf(emptyList(), 0, 50).leer)
    }

    @Test
    fun incomeStatementWithProfitAndLoss() {
        val g = Sankey.Guv("2025-12-31", "USD", 100.0, 40.0, 60.0, 10.0, 15.0, null, 30.0, 5.0, 20.0)
        val d = Sankey.incomeStatementFlow(g)
        val f = d.fluesse.associate { (it.von + ">" + it.nach) to it.wert }
        assertEquals(5.0, f.getValue("brutto>sonstige"), 1e-9)
        assertEquals(5.0, f.getValue("betrieb>zinsenSonstiges"), 1e-9)
        assertEquals(20.0, f.getValue("betrieb>netto"), 1e-9)
        // SAP 2025 (bn EUR): operating profit 9.62, taxes 2.944, net profit 7.161, so 0.485 interest and other income
        val sap = Sankey.incomeStatementFlow(g.copy(umsatz = 36.8, herstellkosten = 9.99, brutto = 26.81, forschung = 6.63, verwaltung = 10.51, betrieb = 9.62, steuer = 2.944, netto = 7.161))
        val s = sap.fluesse.filter { it.wert > 0 }
        assertEquals(2.944, s.filter { it.nach == Sankey.STEUER }.sumOf { it.wert }, 1e-9)
        assertEquals(7.161, s.filter { it.nach == Sankey.NETTO }.sumOf { it.wert }, 1e-9)
        assertEquals(0.485, s.filter { it.von == Sankey.FINANZERTRAG }.sumOf { it.wert }, 1e-9)
        val verlust = Sankey.incomeStatementFlow(g.copy(betrieb = -20.0, netto = -25.0))
        // Costs 80 = gross profit 60 plus loss 20
        assertEquals(20.0, verlust.fluesse.filter { it.von == Sankey.BETRIEBSVERLUST }.sumOf { it.wert }, 1e-9)
    }

    // Insurers report only the total revenue: without cost of goods sold and operating profit there is no chart (otherwise a block revenue equals gross)
    @Test
    fun incomeStatementWithoutCostStructureIsEmpty() {
        val g = Sankey.Guv("2025-12-31", "EUR", 13.11e9, null, null, null, null, null, null, null, 548e6)
        assertTrue(Sankey.incomeStatementFlow(g).leer)
        // with operating profit the chart stays
        assertFalse(Sankey.incomeStatementFlow(g.copy(betrieb = 1.0e9)).leer)
    }
}
