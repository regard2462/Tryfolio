package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.ui.StockTool
import app.tryfolio.ui.toolsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Home page and tools (since 5.93): dividends are compactly under finance, not an own tool.
class Fassung593HomeTest {

    @Test
    fun dividendenKeinWerkzeugMehrBeiAktien() {
        val tools = toolsFor(AssetType.STOCK, false, null)
        assertTrue(tools.none { it.name == "DIVIDENDS" })
    }

    @Test
    fun dividendenKeinWerkzeugMehrBeiEtfs() {
        val tools = toolsFor(AssetType.ETF, true, null)
        assertTrue(tools.none { it.name == "DIVIDENDS" })
    }

    @Test
    fun aktienMitPositionBeginnenMitSteuerrechner() {
        val tools = toolsFor(AssetType.STOCK, true, null)
        assertEquals(StockTool.SELL_TAX, tools.first())
        // The review has opened below the chart since 0.77
        assertTrue(tools.none { it == StockTool.LUMP_SUM })
    }
}
