package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Test

// Abruf der Anbieterlisten: ohne erkannten Anbieter oder ohne gueltige ISIN geht kein Abruf hinaus.
class EtfAnbieterAbrufTest {

    @Test
    fun andereAnbieterUndUngueltigeIsinOhneAbruf() = runBlocking {
        val a = EtfAnbieterAbruf(MarketApi())
        assertNull(a.bestand("IE00B3RBWM25", "Vanguard FTSE All-World UCITS ETF"))
        assertNull(a.bestand("IE00B3XXRP09", "Xtrackers S&P 500 UCITS ETF", "Xtrackers"))
        assertNull(a.bestand("", "iShares Core MSCI World UCITS ETF"))
        assertNull(a.bestand("kaputt", "Invesco EQQQ NASDAQ-100 UCITS ETF"))
    }
}
