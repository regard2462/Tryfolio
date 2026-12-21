package app.tryfolio.engine

import app.tryfolio.market.Halter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Analyst houses against the largest holders (5.94) with made-up holdings.
class Fassung594AnalystenHalterTest {

    private fun h(name: String) = Halter.Eintrag(name, 1.0, 1e6, 1e8, 0L, null)

    private val halter = listOf(
        h("Vanguard Group Inc"), h("JPMorgan Chase & Co"), h("Bank of America Corporation"), h("Morgan Stanley"),
        h("Goldman Sachs Group Inc"), h("UBS Group AG"), h("Capital Research Global Investors"),
    )

    @Test
    fun shortNamesAndLegalForms() {
        assertEquals("JPMorgan Chase & Co", AnalystenHalter.fittingOnes("JP Morgan", halter)?.name)
        assertEquals("Bank of America Corporation", AnalystenHalter.fittingOnes("BofA Securities", halter)?.name)
        assertEquals("Goldman Sachs Group Inc", AnalystenHalter.fittingOnes("Goldman Sachs", halter)?.name)
        assertEquals("UBS Group AG", AnalystenHalter.fittingOnes("UBS", halter)?.name)
        assertEquals("Morgan Stanley", AnalystenHalter.fittingOnes("Morgan Stanley", halter)?.name)
    }

    @Test
    fun noWrongMatches() {
        // „Capital One“ is not „Capital Research“, „Stanley“ alone is not Morgan Stanley
        assertNull(AnalystenHalter.fittingOnes("Capital One", halter))
        assertNull(AnalystenHalter.fittingOnes("Stanley Black", halter))
        assertNull(AnalystenHalter.fittingOnes("Wells Fargo", halter))
    }
}
