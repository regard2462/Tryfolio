package app.tryfolio.ui

import app.tryfolio.DauerregelnHilfe
import app.tryfolio.data.Position
import app.tryfolio.data.ValuedPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Werkzeuge in der Analyse einer Watchlist als Portfolio.
class Fassung082WatchlistWerkzeugeTest {

    private fun vp(sym: String, qty: Double, preis: Double) =
        ValuedPosition(Position(key = sym, name = sym, symbol = sym, qty = qty, avgPrice = preis, openedAt = 0L), price = preis, prevPrice = preis)

    @Test fun bewertungUndKontoDesGedachtenDepotsTragenDieselbenPositionen() {
        val d = watchlistDepot("Liste", listOf(vp("A", 10.0, 100.0), vp("B", 4.0, 250.0)))
        assertEquals(listOf("A", "B"), d.valuation.positions.map { it.position.symbol })
        assertEquals(d.valuation.positions.map { it.position }, d.account.positions)
        assertEquals(0.0, d.valuation.cash, 0.0)
        assertEquals(2000.0, d.valuation.positions.sumOf { it.value }, 1e-9)
    }

    @Test fun werkzeugeDerPersonenZeilenEnthaltenGewichtungUndDieBisherigen() {
        val tools = personenZeilen().map { it.third }
        assertTrue(PortfolioTool.CHECK in tools)
        assertTrue(PortfolioTool.DIVIDENDS in tools || PortfolioTool.WEALTH in tools)
        assertTrue(PortfolioTool.GRENZE in tools)
        assertTrue(PortfolioTool.FAKTOREN in PERSONEN_ERLAUBT)
        // Nur Werkzeuge, die allein aus Positionen und Werten des fremden Depots rechnen
        assertTrue(PortfolioTool.ROTATION !in PERSONEN_ERLAUBT)
        assertTrue(PortfolioTool.BACKTEST !in PERSONEN_ERLAUBT)
    }

    // Der Tipp auf ein Werkzeug meldet onWerkzeug. Ohne gemerkten Zustand im Aufrufer blieb er ohne Wirkung.
    @Test fun dasBlattDerWatchlistAnalyseHaeltReiterUndWerkzeug() {
        val q = File(DauerregelnHilfe.quellen(), "ui/WatchlistAnalyse.kt").readText()
        assertTrue(q.contains("onWerkzeug = { werkzeug = it }"))
        assertTrue(q.contains("werkzeug = werkzeug"))
        assertTrue(q.contains("LocalFremdesDepot provides depot"))
    }
}
